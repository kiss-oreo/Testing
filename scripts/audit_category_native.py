#!/usr/bin/env python3
"""Verify the constrained category native bridge in an APK.

Only symbol names and fixed audit labels are reported. Model prompts, generated
replies, URIs, and filesystem paths are never read into the report.
"""

from __future__ import annotations

import sys
import zipfile
from pathlib import Path


APP_SYMBOLS = {
    "category JNI entry point": b"Java_io_github_kissoreo_paiseledger_data_local_LocalModelManager_nativeCompleteCategory",
    "chat-template lookup": b"llama_model_chat_template",
    "chat-template application": b"llama_chat_apply_template",
    "grammar sampler": b"llama_sampler_init_grammar",
    "grammar sampling": b"llama_sampler_apply",
    "grammar acceptance": b"llama_sampler_accept",
}

LLAMA_SYMBOLS = {
    "chat-template lookup": b"llama_model_chat_template",
    "chat-template application": b"llama_chat_apply_template",
    "grammar sampler": b"llama_sampler_init_grammar",
    "grammar sampling": b"llama_sampler_apply",
    "grammar acceptance": b"llama_sampler_accept",
    "logit access": b"llama_get_logits_ith",
    "prompt tokenization": b"llama_tokenize",
    "decode API": b"llama_decode",
}


def native_entry(apk: zipfile.ZipFile, suffix: str) -> bytes | None:
    for name in apk.namelist():
        if name.endswith(suffix):
            return apk.read(name)
    return None


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: audit_category_native.py APP_APK", file=sys.stderr)
        return 2

    apk_path = Path(sys.argv[1])
    if not apk_path.is_file():
        print("::error title=Category native audit::APK not found")
        return 1

    findings: list[str] = []
    try:
        with zipfile.ZipFile(apk_path) as apk:
            app_library = native_entry(apk, "libpaise_ledger_model.so")
            llama_library = native_entry(apk, "libllama.so")
    except (OSError, zipfile.BadZipFile):
        print("::error title=Category native audit::APK could not be inspected")
        return 1

    if app_library is None:
        findings.append("app native bridge is missing")
    else:
        for label, symbol in APP_SYMBOLS.items():
            if symbol not in app_library:
                findings.append(f"app bridge missing {label}")

    if llama_library is None:
        findings.append("pinned llama library is missing")
    else:
        for label, symbol in LLAMA_SYMBOLS.items():
            if symbol not in llama_library:
                findings.append(f"pinned library missing {label}")

    if findings:
        for finding in findings:
            print(f"::error title=Category native audit::{finding}")
        return 1

    print("::notice title=Category native audit::chat-template and grammar symbols are packaged")
    print("::notice title=Category native audit::no prompt or reply content was inspected")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
