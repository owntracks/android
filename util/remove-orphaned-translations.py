#!/usr/bin/env python3
"""Find, and with --fix remove, translated strings whose key no longer exists in the default locale.

Android lint reports these as ExtraTranslation. The default locale's names are collected from every
values/*.xml file, as strings are not all in strings.xml. Removal is textual, so the rest of each
translated file keeps its formatting.
"""

import argparse
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

RES_DIR = Path(__file__).resolve().parent.parent / "project" / "app" / "src" / "main" / "res"
TRANSLATABLE_TAGS = ("string", "plurals", "string-array")

# A whole translatable element, including any comment directly above it and its trailing newline.
ELEMENT = re.compile(
    r'(?P<lead>^[ \t]*(?:<!--(?:(?!-->).)*-->\s*\n[ \t]*)?)'
    r'<(?P<tag>string|plurals|string-array)\b[^>]*\bname="(?P<name>[^"]+)"'
    r'(?:[^>]*/>|[^>]*>.*?</(?P=tag)>)[ \t]*\n?',
    re.S | re.M,
)


def default_names() -> set[str]:
    names: set[str] = set()
    for path in sorted((RES_DIR / "values").glob("*.xml")):
        for element in ET.parse(path).getroot():
            if element.tag in TRANSLATABLE_TAGS and "name" in element.attrib:
                names.add(element.attrib["name"])
    return names


def orphans_in(text: str, known: set[str]) -> list[re.Match[str]]:
    return [m for m in ELEMENT.finditer(text) if m.group("name") not in known]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fix", action="store_true", help="remove the orphaned translations")
    args = parser.parse_args()

    known = default_names()
    total = 0
    for path in sorted(RES_DIR.glob("values-*/*.xml")):
        text = path.read_text(encoding="utf-8")
        orphans = orphans_in(text, known)
        if not orphans:
            continue
        total += len(orphans)
        print(f"{path.relative_to(RES_DIR)}: {', '.join(m.group('name') for m in orphans)}")
        if args.fix:
            fixed = ELEMENT.sub(lambda m: "" if m.group("name") not in known else m.group(0), text)
            ET.fromstring(fixed.encode("utf-8"))  # still well-formed
            path.write_text(fixed, encoding="utf-8")
    print(f"{total} orphaned translations{' removed' if args.fix else ''}")
    if total and not args.fix:
        sys.exit(1)


if __name__ == "__main__":
    main()
