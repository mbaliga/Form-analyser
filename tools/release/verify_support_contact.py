#!/usr/bin/env python3
"""Stop a release whose reports of bad AI answers would open a mail to nobody."""

import re
import sys
from pathlib import Path

SUPPORT = Path(__file__).parents[2] / "app-android" / "support.properties"


def support_email(path: Path = SUPPORT) -> str:
    for line in path.read_text().splitlines():
        key, separator, value = line.partition("=")
        if separator and key.strip() == "supportEmail":
            return value.strip()
    return ""


def main() -> int:
    if not re.fullmatch(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+", support_email()):
        print("Set supportEmail in app-android/support.properties before a release.", file=sys.stderr)
        return 1
    print("Support address is set.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
