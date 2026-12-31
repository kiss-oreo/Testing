#!/usr/bin/env python3
"""Audit a published local-GGUF AAR without exposing model or prompt text.

Usage: audit_local_model.py MODEL_AAR [MERGED_ANDROID_MANIFEST]

The scan is intentionally limited to known content-logging formats. It is an
additional privacy gate, not a substitute for source review or phone tests.
"""

from __future__ import annotations

import io
import sys
import zipfile
from pathlib import Path
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
FORBIDDEN_PERMISSIONS = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_NETWORK_STATE",
    "android.permission.CHANGE_WIFI_STATE",
    "android.permission.GET_ACCOUNTS",
    "android.permission.USE_CREDENTIALS",
    "android.permission.AUTHENTICATE_ACCOUNTS",
    "com.google.android.gms.permission.AD_ID",
}

# Unguarded formats wrote user/system/assistant text in reviewed GGUF wrappers.
# Keep this list content-free: only labels and archive entry names are reported.
PROMPT_LOG_FORMATS = {
    b"Formatted and added": "formatted chat message log",
    b"System prompt received": "raw system prompt log",
    b"User prompt received": "raw user prompt log",
    b"token: `%s`": "prompt token text log",
    b"cached: `%s`": "generated token text log",
    b"doCompletion: prompt": "native completion prompt log",
    b"launchCompletion: completion": "Kotlin completion parameter log",
    b"Prompt: %.100s": "truncated prompt log",
    b"prompt='%s'": "native prompt log",
}

# The pinned llama.cpp source contains these debug dumps behind tokenizer debug
# defines or a nonzero batch-debug argument. They are reported separately because
# the app installs a no-op llama_log_set callback before loading. If that public
# hook is absent, their presence is a privacy failure instead of being waived.
ARCHITECTURE_MARKERS = {
    "qwen2": b"qwen2",
    "qwen3.5": b"qwen35",
}

FILE_LOADER_SYMBOL = b"llama_model_load_from_file_ptr"
WRAPPER_COMPLETE_SYMBOL = b"Java_dev_ffmpegkit_llama_LlamaJNI_nativeComplete"

REVIEWED_DEBUG_LOG_FORMATS = {
    b"FF: (%ld %ld %ld) '%s'": "tokenizer raw-text debug log",
    b"FL: (%ld %ld) '%s'": "tokenizer raw-text debug log",
    b"FR: (%ld %ld) '%s'": "tokenizer raw-text debug log",
    b"RR: (%ld %ld) '%s'": "tokenizer raw-text debug log",
    b"TT: (%ld %ld %ld) '%s'": "tokenizer raw-text debug log",
    b"Grammar triggered on token": "generated-token grammar log",
    b"Grammar still awaiting trigger": "generated-token grammar log",
    b"id = %6d (%16s)": "batch token-piece debug log",
}


def permissions(manifest_bytes: bytes, source: str) -> set[str]:
    root = ET.fromstring(manifest_bytes)
    return {
        node.attrib.get(ANDROID + "name", "")
        for node in root.findall("uses-permission")
    }


def report_notice(message: str) -> None:
    # Workflow commands are escaped so a malformed entry cannot inject commands.
    message = message.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print("::notice title=Local model audit::" + message)


def report_error(message: str) -> None:
    message = message.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print("::error title=Local model privacy::" + message)


def scan_bytes(
    data: bytes,
    entry: str,
    findings: list[str],
    reviewed_findings: list[str],
) -> None:
    for needle, label in PROMPT_LOG_FORMATS.items():
        if needle in data:
            findings.append(f"{label} in {entry}")
    for needle, label in REVIEWED_DEBUG_LOG_FORMATS.items():
        if needle in data:
            reviewed_findings.append(f"{label} in {entry}")


def scan_aar(
    aar_path: Path,
) -> tuple[set[str], list[str], list[str], list[str], bool, set[str], set[str]]:
    permissions_found: set[str] = set()
    findings: list[str] = []
    reviewed_findings: list[str] = []
    native_entries: list[str] = []
    notice_entries: list[str] = []
    architecture_markers_found: set[str] = set()
    native_symbols_found: set[str] = set()
    logging_hook_available = False

    with zipfile.ZipFile(aar_path) as aar:
        names = aar.namelist()
        if "AndroidManifest.xml" not in names:
            raise ValueError("AAR has no AndroidManifest.xml")
        permissions_found |= permissions(aar.read("AndroidManifest.xml"), "AAR manifest")

        for name in names:
            if name.endswith(".so"):
                native_entries.append(name)
                native_bytes = aar.read(name)
                scan_bytes(native_bytes, name, findings, reviewed_findings)
                if name.endswith("libllama.so"):
                    logging_hook_available |= b"llama_log_set" in native_bytes
                    if b"llama_log_set" not in native_bytes:
                        findings.append("public native logging-disable hook is unavailable")
                    for architecture, marker in ARCHITECTURE_MARKERS.items():
                        if marker in native_bytes:
                            architecture_markers_found.add(architecture)
                    if FILE_LOADER_SYMBOL in native_bytes:
                        native_symbols_found.add("FILE*_loader")
                    else:
                        findings.append("pinned FILE* model loader is unavailable")
                if name.endswith("libllama_jni.so"):
                    if WRAPPER_COMPLETE_SYMBOL in native_bytes:
                        native_symbols_found.add("wrapper_inference")
                    else:
                        findings.append("wrapper inference entry point is unavailable")
            elif name.endswith("NOTICE") or name.endswith("NOTICES.txt"):
                notice_entries.append(name)

        if "classes.jar" in names:
            with zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as classes:
                for name in classes.namelist():
                    if not name.endswith("/"):
                        scan_bytes(
                            classes.read(name),
                            "classes.jar!" + name,
                            findings,
                            reviewed_findings,
                        )

    for architecture in ARCHITECTURE_MARKERS:
        if architecture not in architecture_markers_found:
            findings.append(f"bundled llama.cpp is missing {architecture} architecture support")
    if reviewed_findings and not logging_hook_available:
        findings.append("content-dump signatures require the unavailable logging-disable hook")
    return (
        permissions_found,
        findings,
        native_entries + notice_entries,
        reviewed_findings,
        logging_hook_available,
        architecture_markers_found,
        native_symbols_found,
    )


def main() -> int:
    if len(sys.argv) not in (2, 3):
        print("usage: audit_local_model.py MODEL_AAR [MERGED_ANDROID_MANIFEST]", file=sys.stderr)
        return 2

    aar_path = Path(sys.argv[1])
    if not aar_path.is_file():
        report_error(f"published AAR not found: {aar_path}")
        return 1

    try:
        (
            aar_permissions,
            findings,
            packaged_entries,
            reviewed_findings,
            logging_hook_available,
            architecture_markers_found,
            native_symbols_found,
        ) = scan_aar(aar_path)
    except (OSError, ValueError, ET.ParseError, zipfile.BadZipFile) as error:
        report_error(f"cannot inspect published AAR: {type(error).__name__}: {error}")
        return 1

    all_permissions = set(aar_permissions)
    if len(sys.argv) == 3:
        merged_path = Path(sys.argv[2])
        try:
            all_permissions |= permissions(merged_path.read_bytes(), "merged manifest")
            report_notice(f"merged manifest: {merged_path}")
        except (OSError, ET.ParseError) as error:
            report_error(f"cannot inspect merged manifest: {error}")
            return 1

    report_notice("permissions: " + (", ".join(sorted(all_permissions)) or "none"))
    report_notice(
        "packaged native/license entries: "
        + (", ".join(packaged_entries) or "none found")
    )
    if logging_hook_available:
        report_notice("public llama_log_set hook found; app installs a no-op callback before load")
    report_notice(
        "bundled architecture markers: "
        + (", ".join(sorted(architecture_markers_found)) or "none found")
    )
    report_notice(
        "required native symbols: "
        + (", ".join(sorted(native_symbols_found)) or "none found")
    )
    for finding in reviewed_findings:
        report_notice("reviewed guarded debug signature: " + finding)

    forbidden = sorted(all_permissions & FORBIDDEN_PERMISSIONS)
    if forbidden:
        findings.append("forbidden offline/privacy permissions: " + ", ".join(forbidden))

    for finding in findings:
        report_error(finding)

    if findings:
        return 1

    report_notice("no unguarded prompt-text log formats or forbidden permissions found")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
