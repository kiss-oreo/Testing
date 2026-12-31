#!/usr/bin/env python3
"""Emit useful Gradle failures as GitHub annotations without hiding the exit code."""

import re
import sys


PATTERN = re.compile(
    r"(^e: |error:|FAILURE:|What went wrong|Execution failed|FAILED|"
    r"ComparisonFailure|AssertionError|Caused by:)"
)


def main() -> None:
    with open(sys.argv[1], encoding="utf-8", errors="replace") as log:
        lines = [line.rstrip("\r\n") for line in log]
    selected = [line for line in lines if PATTERN.search(line)][:40]
    if not selected:
        selected = lines[-30:]
    for line in selected:
        safe = line.replace("%", "%25").replace("\r", "%0D")
        print(f"::error::{safe}")


if __name__ == "__main__":
    main()
