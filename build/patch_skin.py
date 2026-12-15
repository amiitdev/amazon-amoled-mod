#!/usr/bin/env python3
"""Force AMOLED colours into the server-driven 'config chrome' skin.

Amazon ships chrome colours (app bar, search bar, toasts, bottom tabs) from a
remote skin config. These getters are the single choke point for that palette,
so overriding their bodies repaints native chrome without touching the payload.
"""
import pathlib
import re

SKIN = pathlib.Path(
    "/tmp/opencode/amazon/full/smali_classes7/com/amazon/mShop/configchrome/"
    "ConfigChromeGeneratedSkin.smali"
)

INT_GETTERS = {
    "getAppBarBackgroundColor": 0xFF000000,
    "getAppBarTextColor": 0xFFFFFFFF,
    "getAppBarTextColorV2": 0xFFFFFFFF,
    "getSearchBarBackgroundColor": 0xFF000000,
    "getSearchBarTextColor": 0xFFFFFFFF,
    "getSearchBarHintTextColor": 0xFF8A8F94,
    "getSearchBarBorderColor": 0xFF262626,
    "getSearchIconColor": 0xFFFFFFFF,
    "getSubnavTextColor": 0xFFFFFFFF,
    "getTopNavBottomBorderColor": 0xFF1F1F1F,
    "getGlowToasterBackgroundColor": 0xFF141414,
    "getGlowToasterTextColor": 0xFFFFFFFF,
    "getSelectedTabIndicatorColor": 0xFFFF9900,
    "getSelectedBottomTabIconColor": 0xFFFF9900,
    "getDarkModeSelectedTabIndicatorColor": 0xFFFF9900,
    "getDarkModeSelectedBottomTabIconColor": 0xFFFF9900,
    "getUnselectedBottomTabIconColor": 0xFF8A8F94,
    "getLensIconColor": 0xFFFFFFFF,
    "getVoiceIconColor": 0xFFFFFFFF,
}

DRAWABLE_GETTERS = [
    "getActionBarBackgroundDrawable",
    "getAppBarBackgroundDrawable",
    "getStatusBarBackgroundDrawable",
    "getModalTopBarBackground",
]

# Getters that must follow the user's selected accent at runtime.
DYNAMIC_ACCENT_GETTERS = [
    "getSelectedTabIndicatorColor",
    "getSelectedBottomTabIconColor",
    "getDarkModeSelectedTabIndicatorColor",
    "getDarkModeSelectedBottomTabIconColor",
]


def patch_dynamic_accent(text: str, name: str) -> tuple[str, bool]:
    pat = re.compile(
        r"\.method public %s\(\)I\n(.*?)\n\.end method" % re.escape(name), re.S
    )
    m = pat.search(text)
    if not m:
        print(f"  !! accent getter missing: {name}")
        return text, False
    if "AMOLED_DYN" in m.group(1):
        return text, False
    body = (
        f".method public {name}()I\n"
        f"    .locals 1\n\n"
        f"    # AMOLED_DYN (follows the accent chosen in the AMOLED Theme app)\n"
        f"    iget-object v0, p0, Lcom/amazon/mShop/skin/SkySkinConfig;->APP_CONTEXT:Landroid/content/Context;\n\n"
        f"    invoke-static {{v0}}, Lcom/amazon/theme/AmoledTheme;->accent(Landroid/content/Context;)I\n\n"
        f"    move-result v0\n\n"
        f"    return v0\n"
        f".end method"
    )
    return text[: m.start()] + body + text[m.end():], True



def signed32(v: int) -> int:
    return v - (1 << 32) if v >= (1 << 31) else v


def lit(v: int) -> str:
    s = signed32(v)
    return str(s)


def patch_int(text: str, name: str, value: int) -> tuple[str, bool]:
    pat = re.compile(
        r"\.method public %s\(\)I\n(.*?)\n\.end method" % re.escape(name), re.S
    )
    m = pat.search(text)
    if not m:
        print(f"  !! int getter missing: {name}")
        return text, False
    if "AMOLED_SKIN" in m.group(1):
        return text, False
    body = (
        f".method public {name}()I\n"
        f"    .locals 1\n\n"
        f"    # AMOLED_SKIN\n"
        f"    const v0, {lit(value)}\n\n"
        f"    return v0\n"
        f".end method"
    )
    return text[: m.start()] + body + text[m.end():], True


def patch_drawable(text: str, name: str) -> tuple[str, bool]:
    pat = re.compile(
        r"\.method public %s\(\)Landroid/graphics/drawable/Drawable;\n(.*?)\n\.end method"
        % re.escape(name),
        re.S,
    )
    m = pat.search(text)
    if not m:
        print(f"  -- drawable getter not found (skipped): {name}")
        return text, False
    if "AMOLED_SKIN" in m.group(1):
        return text, False
    body = (
        f".method public {name}()Landroid/graphics/drawable/Drawable;\n"
        f"    .locals 2\n\n"
        f"    # AMOLED_SKIN\n"
        f"    new-instance v0, Landroid/graphics/drawable/ColorDrawable;\n\n"
        f"    const v1, {lit(0xFF000000)}\n\n"
        f"    invoke-direct {{v0, v1}}, Landroid/graphics/drawable/ColorDrawable;-><init>(I)V\n\n"
        f"    return-object v0\n"
        f".end method"
    )
    return text[: m.start()] + body + text[m.end():], True


def main() -> None:
    if not SKIN.exists():
        raise SystemExit(f"missing {SKIN}")
    text = SKIN.read_text()
    n = 0
    for name, value in INT_GETTERS.items():
        if name in DYNAMIC_ACCENT_GETTERS:
            text, ok = patch_dynamic_accent(text, name)
            n += int(ok)
            continue
        text, ok = patch_int(text, name, value)
        n += int(ok)
    for name in DRAWABLE_GETTERS:
        text, ok = patch_drawable(text, name)
        n += int(ok)
    SKIN.write_text(text)
    print(f"skin: {n} getter(s) overridden")


if __name__ == "__main__":
    main()
