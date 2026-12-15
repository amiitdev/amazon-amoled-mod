#!/usr/bin/env python3
"""Keep the theme chooser inside the app instead of on the launcher.

The mod used to ship two launcher icons because ThemeChooserActivity carried a
MAIN/LAUNCHER filter. That made the launcher show two "apps" for one package,
and uninstalling either icon removed both. The chooser is now opened from the
in-app Theme button / Settings row, so it no longer needs a launcher entry.
"""
import pathlib
import re
import sys

MANIFEST = pathlib.Path("/tmp/opencode/amazon/full/AndroidManifest.xml")


def main() -> int:
    text = MANIFEST.read_text()
    pattern = re.compile(
        r'(<activity\b[^>]*android:name="com\.amazon\.theme\.ThemeChooserActivity"[^>]*>)'
        r'(.*?)'
        r'(</activity>)', re.S)
    m = pattern.search(text)
    if not m:
        print("  ThemeChooserActivity not found in manifest")
        return 0
    body = m.group(2)
    if "<intent-filter" not in body:
        print("  chooser already has no launcher filter")
        return 0
    new_body = re.sub(r"\s*<intent-filter\b.*?</intent-filter>", "", body, flags=re.S)
    text = text[:m.start(2)] + new_body + text[m.end(2):]
    MANIFEST.write_text(text)
    print("  removed launcher intent-filter from ThemeChooserActivity")
    return 0


if __name__ == "__main__":
    sys.exit(main())
