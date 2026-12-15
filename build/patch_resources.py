#!/usr/bin/env python3
"""AMOLED resource patches for the decoded Amazon APK (native surfaces)."""
import re
import pathlib

VALUES = pathlib.Path("/tmp/opencode/amazon/full/res/values/colors.xml")
STYLES = pathlib.Path("/tmp/opencode/amazon/full/res/values/styles.xml")
STRINGS = pathlib.Path("/tmp/opencode/amazon/full/res/values/strings.xml")
ROOT = pathlib.Path("/tmp/opencode/amazon/full/res")
ACCENT = "#ffff9900"  # Amazon Amber; web accents are switchable at runtime
APP_LABEL = "Amazon AMOLED"  # distinct identity: not the Play Store build

# The two "Search with photo / camera" cards on the search screen are native
# views (ISSCameraIngressListView), not WebView content. Their shapes are shipped
# white with dark labels, so the WebView CSS engine cannot reach them.
ISS_SHAPES = {
    "drawable/iss_vs_shape.xml": (
        ("#ffe8eaed", "#ff101010"), ("#fff6f7f9", "#ff000000"),
        ("#ffa2a6ac", "#ff2a2a2a"),
    ),
    "drawable/iss_vs_shape_redesign.xml": (
        ("#ffffffff", "#ff0a0a0a"),
        ('@color/iss_vs_shape_stroke_color', "#ff2a2a2a"),
    ),
    "drawable/iss_vs_shape_redesign_rufus.xml": (
        ("#ffffffff", "#ff0a0a0a"), ("#ffd5d9d9", "#ff2a2a2a"),
    ),
}
ISS_LAYOUTS = (
    "layout/iss_camera_ingress_container.xml",
    "layout/iss_camera_ingress_container_redesign.xml",
    "layout/iss_camera_ingress_container_rufus.xml",
)

FORCE_DARK_ITEM = '        <item name="android:forceDarkAllowed">true</item>\n'
FORCE_DARK_STYLES = ["AmazonTheme", "AmazonTheme.NoActionBar", "AmazonSemiTransparentNoTitle"]

# name -> new value
PATCHES = {
    "background_default": "#ff000000",
    "dark_background": "#ff000000",
    "bottom_tabs_dark_mode_background": "#ff000000",
    "bottom_tabs_dark_mode_item_selected": ACCENT,
    "gray_text": "#ffb9bdc1",
    "dark_text": "#ffd5d7d9",
}


def patch_styles() -> int:
    """Let the platform auto-darken native views (API 29+ force dark)."""
    if not STYLES.exists():
        return 0
    text = STYLES.read_text()
    changed = 0
    for name in FORCE_DARK_STYLES:
        pat = re.compile(
            r'(<style name="%s"[^>]*>\n)' % re.escape(name), re.S
        )
        m = pat.search(text)
        if not m:
            print(f"  !! style missing: {name}")
            continue
        if "forceDarkAllowed" in text[m.end(): m.end() + 400]:
            continue
        text = text[: m.end()] + FORCE_DARK_ITEM + text[m.end():]
        changed += 1
        print(f"  {name}: forceDarkAllowed=true")
    STYLES.write_text(text)
    return changed


def patch_app_label() -> int:
    """Rename the launcher label so the mod is distinguishable from the stock app.

    The custom signing key already prevents Play Store updates from replacing it.
    """
    if not STRINGS.exists():
        return 0
    text = STRINGS.read_text()
    pat = re.compile(r'(<string name="app_label">)([^<]*)(</string>)')
    m = pat.search(text)
    if not m:
        print("  !! app_label not found")
        return 0
    if m.group(2) == APP_LABEL:
        print(f"  = app_label already {APP_LABEL}")
        return 0
    text = text[:m.start()] + m.group(1) + APP_LABEL + m.group(3) + text[m.end():]
    STRINGS.write_text(text)
    print(f"  app_label: {m.group(2)} -> {APP_LABEL}")
    return 1


def patch_iss_ingress() -> int:
    """Darken the native photo/camera search cards (and their labels)."""
    changed = 0
    for rel, replacements in ISS_SHAPES.items():
        p = ROOT / rel
        if not p.exists():
            print(f"  !! missing {rel}")
            continue
        text = p.read_text()
        for old, new in replacements:
            if old.lower() in text.lower():
                # Preserve the first colour's casing style but force our value.
                text = re.sub(re.escape(old), new, text, flags=re.I)
                changed += 1
        p.write_text(text)
    for rel in ISS_LAYOUTS:
        p = ROOT / rel
        if not p.exists():
            print(f"  !! missing {rel}")
            continue
        text = p.read_text()
        # dark_text is patched to a light grey in colors.xml.
        new, n = re.subn(
            r'android:textColor="(?:@color/amznBlack|#ff0f1111)"',
            'android:textColor="@color/dark_text"', text, flags=re.I)
        if n:
            p.write_text(new)
            changed += n
            print(f"  {rel}: {n} label(s) lightened")
    print(f"{changed} ISS ingress resource change(s)")
    return changed


def main() -> None:
    text = VALUES.read_text()
    changed = 0
    for name, value in PATCHES.items():
        pat = re.compile(r'(<color name="%s">)([^<]*)(</color>)' % re.escape(name))
        m = pat.search(text)
        if not m:
            print(f"  !! not found: {name}")
            continue
        if m.group(2).lower() == value.lower():
            print(f"  = already {name} = {value}")
            continue
        text = text[: m.start()] + m.group(1) + value + m.group(3) + text[m.end():]
        changed += 1
        print(f"  {name}: {m.group(2)} -> {value}")
    VALUES.write_text(text)
    print(f"{changed} color(s) patched")
    n = patch_styles()
    print(f"{n} style(s) patched for force dark")
    patch_app_label()
    patch_iss_ingress()


if __name__ == "__main__":
    main()
