#!/usr/bin/env python3
"""Inject AMOLED theme hooks into the decoded Amazon smali tree."""
import re
import sys
import pathlib

ROOT = pathlib.Path("/tmp/opencode/amazon/full")
HOOK = "    invoke-static {p1}, Lcom/amazon/theme/AmoledTheme;->inject(Landroid/webkit/WebView;)V\n"
PREPARE = "    invoke-static {%s}, Lcom/amazon/theme/AmoledTheme;->prepare(Landroid/webkit/WebView;)V\n"

TARGETS = [
    "smali_classes6/com/amazon/mobile/mash/MASHWebViewClient.smali",
    "smali_classes5/com/amazon/mShop/web/MShopWebViewClient.smali",
    "smali_classes5/com/amazon/mShop/webview/ConfigurableWebViewClient.smali",
    "smali_classes6/com/amazon/mobile/mash/MASHWebFragment.smali",
    "smali_classes7/com/amazon/mShop/mash/canary/CanaryWebViewClient.smali",
]

SIG = ".method public onPageFinished(Landroid/webkit/WebView;Ljava/lang/String;)V"


def patch_onpage(path: pathlib.Path) -> bool:
    text = path.read_text()
    if "Lcom/amazon/theme/AmoledTheme;->inject" in text:
        print(f"  already patched: {path.name}")
        return False
    idx = text.find(SIG)
    if idx < 0:
        print(f"  !! signature missing: {path}")
        return False
    end = text.find("\n\n", idx)
    head = text[idx:end]
    m = re.search(r"\n    \.locals (\d+)", head)
    if not m:
        print(f"  !! no .locals: {path}")
        return False
    locals_n = int(m.group(1))
    new_head = head.replace(
        f"\n    .locals {locals_n}",
        f"\n    .locals {locals_n + 1}\n\n" + HOOK.rstrip("\n"),
        1,
    )
    path.write_text(text[:idx] + new_head + text[end:])
    print(f"  patched onPageFinished -> {path}")
    return True


def patch_dark_mode_by_page_type() -> None:
    """Force BottomTabsBarV2.isDarkModeEnabledByPageType() to return true,
    which switches the native bottom navigation to its dark palette."""
    p = ROOT / "smali_classes9/com/amazon/mShop/rendering/BottomTabsBarV2.smali"
    text = p.read_text()
    if "AMOLED_FORCED_DARK" in text:
        print("  already patched: BottomTabsBarV2")
        return
    m = re.search(
        r"\.method private isDarkModeEnabledByPageType\(Ljava/lang/String;\)Z\n(.*?)\n\.end method",
        text,
        re.S,
    )
    if not m:
        print("  !! isDarkModeEnabledByPageType not found")
        return
    body = (
        ".method private isDarkModeEnabledByPageType(Ljava/lang/String;)Z\n"
        "    .locals 1\n\n"
        "    # AMOLED_FORCED_DARK\n"
        "    const/4 v0, 0x1\n\n"
        "    return v0\n"
        ".end method"
    )
    text = text[: m.start()] + body + text[m.end():]
    p.write_text(text)
    print("  patched isDarkModeEnabledByPageType -> constant true")


def patch_all_webview_finishes() -> int:
    """Hook every onPageFinished override, not just the five known clients.

    Several WebViewClients override onPageFinished without calling super, so a
    hook placed only in the base class is silently skipped. The search-box
    suggestions use ISSWebViewClient, which does exactly that - its page stayed
    white. Hooking each override directly is idempotent: theme.js marks the DOM
    it has already processed, so a double injection is harmless.
    """
    header = re.compile(
        r"\.method [^\n]* onPageFinished\(Landroid/webkit/WebView;Ljava/lang/String;\)V[^\n]*\n")
    count = 0
    for path in ROOT.rglob("*.smali"):
        text = path.read_text(errors="ignore")
        if "Lcom/amazon/theme/AmoledTheme;->inject" in text:
            continue
        matches = list(header.finditer(text))
        if not matches:
            continue
        out = text
        added = 0
        for m in reversed(matches):
            lm = re.search(r"\.locals (\d+)", out[m.end():m.end() + 300])
            if not lm:
                print(f"  !! no .locals near onPageFinished: {path}")
                continue
            pos = m.end() + lm.end()
            out = out[:pos] + "\n\n" + HOOK.rstrip("\n") + "\n" + out[pos:]
            added += 1
        if added:
            path.write_text(out)
            count += added
            print(f"  patched {added} onPageFinished -> {path.relative_to(ROOT)}")
    return count


def patch_all_webview_starts() -> int:
    """Cover WebViews with black at onPageStarted, before Amazon's white HTML
    paints. inject() removes the cover once the dark CSS is applied.
    """
    header = re.compile(
        r"\.method [^\n]* onPageStarted\(Landroid/webkit/WebView;Ljava/lang/String;"
        r"(?:Landroid/graphics/Bitmap;)?\)V[^\n]*\n")
    count = 0
    for path in ROOT.rglob("*.smali"):
        text = path.read_text(errors="ignore")
        if "AmoledTheme;->prepare" in text:
            continue
        out = text
        added = 0
        for m in reversed(list(header.finditer(out))):
            h = m.group(0)
            if " abstract " in h or " native " in h:
                continue
            lm = re.search(r"\.locals (\d+)", out[m.end():m.end() + 300])
            if not lm:
                continue
            pos = m.end() + lm.end()
            reg = "p0" if " static " in h else "p1"
            out = out[:pos] + "\n\n" + (PREPARE % reg).rstrip("\n") + "\n" + out[pos:]
            added += 1
        if added:
            path.write_text(out)
            count += added
            print(f"  patched {added} onPageStarted -> {path.relative_to(ROOT)}")
    return count


def main() -> int:
    print("patching WebView page-start hooks:")
    patch_all_webview_starts()
    print("patching WebView page-finish hooks:")
    n = 0
    for rel in TARGETS:
        f = ROOT / rel
        if not f.exists():
            print(f"  !! missing {rel}")
            continue
        n += int(patch_onpage(f))
    n += patch_all_webview_finishes()
    print("patching native chrome:")
    patch_dark_mode_by_page_type()
    print(f"done, {n} hook(s) added")
    return 0


if __name__ == "__main__":
    sys.exit(main())
