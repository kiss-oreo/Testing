#!/usr/bin/env python3
"""Fail CI if a merged app manifest requests forbidden permissions or backup."""

from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
FORBIDDEN = {
    "android.permission.INTERNET",
    "android.permission.GET_ACCOUNTS",
    "android.permission.USE_CREDENTIALS",
    "android.permission.AUTHENTICATE_ACCOUNTS",
    "com.google.android.gms.permission.AD_ID",
}


def merged_manifests() -> list[Path]:
    roots = [
        Path("app/build/intermediates/merged_manifests"),
        Path("app/build/intermediates/merged_manifest"),
    ]
    found = [
        path
        for root in roots
        if root.exists()
        for path in root.rglob("AndroidManifest.xml")
    ]
    if not found:
        found = [
            path
            for path in Path("app/build/intermediates").rglob("AndroidManifest.xml")
            if "merged" in str(path)
        ]
    return sorted(set(found))


def main() -> int:
    manifests = merged_manifests()
    if not manifests:
        print("ERROR: no merged AndroidManifest.xml was found; run an assemble task first.")
        return 1

    failed = False
    for path in manifests:
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as error:
            print(f"ERROR: cannot parse {path}: {error}")
            failed = True
            continue

        permissions = {
            node.attrib.get(ANDROID + "name", "")
            for node in root.findall("uses-permission")
        }
        forbidden = sorted(permissions & FORBIDDEN)
        if forbidden:
            print(f"ERROR: {path} requests forbidden permissions: {forbidden}")
            failed = True

        application = root.find("application")
        if application is None or application.attrib.get(ANDROID + "allowBackup") != "false":
            print(f"ERROR: {path} does not explicitly disable Android backup.")
            failed = True

        print(f"Checked merged manifest: {path}")
        print(f"  permissions: {sorted(permissions) or 'none'}")

    if failed:
        return 1
    print("Merged-manifest privacy checks passed: no forbidden permissions; backup disabled.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
