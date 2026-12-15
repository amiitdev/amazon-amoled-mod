# Amazon App — AMOLED Dark Theme Mod

Reverse-engineered and re-built `com.amazon.mShop.android.shopping` **32.12.4.100**
(versionCode 1241319416, Amazon India) as a dark/AMOLED themed APK with five
switchable accent colours.

| item | path |
|---|---|
| Modded APK | [amazon-amoled-32.12.4.100.apk](https://github.com/amiitdev/amazon-amoled-mod/releases/download/v1.0/amazon-amoled-32.12.4.100.apk) (v1.0 release asset) |
| Untouched original (rollback) | `~/amazon-original-32.12.4.100.apk` (not distributed) |
| Build sources | this repository (`build/`, `build_apk.sh`) |
| Working tree (decoded 835 MB) | `/tmp/opencode/amazon/full` (local only) |

## Download

The signed APK is attached to the [v1.0 release](https://github.com/amiitdev/amazon-amoled-mod/releases/latest) as a release asset — GitHub rejects files over 100 MB in a normal commit, so it is not stored in git. The untouched original is not distributed; keep your own copy if you want to roll back.

---

## 1. What was found (reverse-engineering notes)

The Amazon app is **not** a normal resource-themed Android app, so a plain
"swap colors.xml" mod does nothing. Three findings drove the design:

1. **The storefront is a WebView.** `uiautomator` on the live app shows exactly one
   `android.webkit.WebView` hosting `https://www.amazon.in/gp/gw/ajax/mshop.html`;
   the product list, PDP, search results and promos are all *server-rendered HTML*
   (MASH). No local resource or smali edit can restyle that HTML.
2. **There is no shipped dark theme.** `res/values-night/` contains only 22
   widget-ingress colours. `com.amazon.mShop.chrome.UiRenderingMode` is a
   two-value enum (`LightMode`, `DarkMode`) used only for the bottom tab bar, and
   `BottomTabsBarV2.isDarkModeEnabledByPageType()` enables dark tabs for exactly
   one page type (`"al-companion-experience"`). The app ignores system night mode.
3. **Native chrome is server-driven.** App bar, search bar, toasts and tab colours
   arrive as a remote "config chrome" skin (`ConfigChromeGeneratedSkin` →
   `SkinConfigData`), so overriding those getters is the only way to repaint
   native chrome. The mobile web CSS has **zero** `prefers-color-scheme` rules
   (verified via DevTools), so the platform's algorithmic darkening cannot work.

## 2. How the theme works

```
WebView page load
   └─ *WebViewClient.onPageFinished*  (5 classes patched)
        └─ com.amazon.theme.AmoledTheme.inject(WebView)   [classes13.dex]
             └─ assets/amoled/theme.js  → evaluateJavascript()
                  ├─ read computed styles of every node
                  ├─ light surfaces  → #000000 / #0A0A0A / #101010 (pure-black AMOLED)
                  ├─ dark text       → #EDEDED / #C7CBCF
                  ├─ teal/blue links → chosen accent
                  ├─ amber CTAs      → chosen accent + black label
                  ├─ light gradients → flattened to black
                  ├─ mix-blend-mode  → normal  (see "invisible content" below)
                  └─ MutationObserver keeps late-loaded content themed

Native screens (no WebView)
   └─ NativeDark  (Application.ActivityLifecycleCallbacks from classes13.dex)
        ├─ per-view pass: light backgrounds → black, dark labels → light
        └─ hue-preserving window inversion for custom-canvas screens
```

Two bugs found while testing on-device and their fixes, both worth knowing if this
is ever rebuilt:

- **Invisible content (black on black).** Amazon paints thumbnails with
  `mix-blend-mode: multiply` so their white background merges into the white card.
  Against a black card, multiply collapses the whole image *and* the label to
  black. The engine now forces `mix-blend-mode: normal` on media and on any other
  blended node, which brought the carousels back.
- **Rule conflict.** An earlier version accent-coloured an amber tile and then
  flattened its gradient to black, leaving black text on a black tile. The engine
  now makes exactly one background decision per element and derives the text
  colour from that decision.

Native screens without any patchable palette (the "Shop by category" menu and the
sign-in flow) are drawn with a custom Canvas and their classes are not in the APK
at all, so they are handled by a `RenderEffect` colour matrix (`invert` +
`hue-rotate(180°)`) applied to the top fragment's view. Photographs and WebViews
receive the same effect locally, which cancels it out and keeps their true colours.
Scope matters: the effect is applied to the *fragment* view, not the container —
inverting the container also flipped the app bar and sub-nav to white.


Native layer:

| patch | effect |
|---|---|
| `BottomTabsBarV2.isDarkModeEnabledByPageType()` → `const true` | forces the bottom bar into its dark palette |
| 23 `ConfigChromeGeneratedSkin` getters overridden | app bar, search bar, hint text, icons, toast, borders → black/white |
| 4 of those getters call `AmoledTheme.accent()` | native tab indicator/icon follow the chosen colour |
| `colors.xml`: `background_default`, `dark_background`, `bottom_tabs_dark_mode_background` → `#FF000000`; `gray_text`/`dark_text` → light | native surfaces + text |
| `AmazonTheme`, `AmazonTheme.NoActionBar`: `android:forceDarkAllowed=true` | lets the platform auto-darken remaining native views on API 29+ |
| `AndroidManifest.xml`: new exported activity | adds the "AMOLED Theme" launcher icon |
| `classes13.dex` appended | ships `AmoledTheme` + `ThemeChooserActivity` |

`classes13.dex` matters: Android stops scanning secondary dex files at the first
gap (`classes2 … classesN`), so the class **must** land in the next free slot —
`classes14.dex` silently produced `ClassNotFoundException` at runtime.

## 3. The five accents

Chosen from the extra **"AMOLED Theme"** launcher icon (stored in
`SharedPreferences` → applies on the next page load, no rebuild):

| name | hex |
|---|---|
| Amazon Amber (default) | `#FF9900` |
| Cyber Cyan | `#00E5FF` |
| Emerald Green | `#00E676` |
| Ultra Violet | `#B388FF` |
| Crimson Red | `#FF1744` |

## 4. Rebuilding

```bash
cd /tmp/opencode/amazon      # decoded tree must exist
~/amazon-amoled-mod/build_apk.sh
```
Needs `apktool.jar`, JDK 21, `$HOME/Android/Sdk/platforms/android-36/android.jar`
and `build-tools/36.0.0/d8`. Steps: compile the dex → patch smali/resources/skin
(idempotent) → `apktool b` → append `classes13.dex` → `zipalign` → `apksigner`
(keystore `amoled.keystore`, pass `amoled123`).

`build/cdp.py` is the DevTools driver used to iterate the CSS on the real device:
`adb forward tcp:9222 localabstract:webview_devtools_remote_$(adb shell pidof com.amazon.mShop.android.shopping)`
then `python3 build/cdp.py <url-fragment> @build/theme.js`.

## 5. Install / rollback

```bash
adb uninstall com.amazon.mShop.android.shopping
adb install ~/amazon-amoled-32.12.4.100.apk
# rollback:
adb uninstall com.amazon.mShop.android.shopping
adb install ~/amazon-original-32.12.4.100.apk
```

## 6. Known limitations

- **Signature changed** (`CN=AMOLED Theme`). Play Store updates will fail, and
  anything tied to Amazon's signing certificate (Google sign-in SHA-1, some DRM)
  may refuse. Amazon account sign-in UI loads, but a full login/checkout run was
  not verified.
- **Ad creatives stay bright.** Full-bleed promo art is a shipped image; inverting
  it would wreck the photo, so it keeps its own colours.
- **Inverted native screens show slight hue drift.** Menus and the sign-in flow go
  through the colour matrix, so a photo or a yellow button can come out slightly
  off (e.g. the amber "Create account" button renders dark brown). Text stays
  readable.
- Product thumbnails keep their baked-in white mats (the white is inside the JPEG).
- The theme re-runs on every page finish; on very large pages (7k+ nodes) it costs
  a few hundred ms once per navigation.

---

## 7. Follow-up fixes

### White search-suggestion page
Tapping the search bar opened a pure-white recent-suggestions panel. It is a
separate MASH WebView (`https://www.amazon.in/autocomplete`) hosted by
`ISSWebViewClient`. That client **overrides `onPageFinished` without calling
`super`**, so the hook installed in the base `MASHWebViewClient` never ran and the
page kept Amazon's white CSS. `patch_smali.py` now hooks **every**
`onPageFinished` override (22 hooks total), so no WebViewClient can bypass the
theme. Double injection is safe — `theme.js` flags processed nodes with
`__amoledDone`.

### Two white "Search with photo / camera" cards
Those cards are native ISS views (`ISSCameraIngressListView`), not WebView
content, so neither the CSS engine nor the view-repaint pass reached them. Their
shipped drawables (`iss_vs_shape*.xml`) hardcode `#ffffffff` fills and the
layouts hardcode `amznBlack` labels. `patch_resources.py` now rewrites those
shapes to `#ff0a0a0a` / `#ff000000` with dark strokes and switches the labels to
the already-lightened `dark_text` colour. Verified on device: both cards render
black with light text.

### Theme applies instantly, without a restart
`AmoledTheme.setIndex()` now calls `AmoledTheme.refresh()` and
`NativeDark.refresh()` immediately. AmoledTheme keeps weak references to live
WebViews and asks each one to run `window.__amoledUpdate(newAccent, hue)`,
which recolours in-place the elements marked as accent backgrounds/links plus
the Settings row dot. NativeDark keeps live activities and re-accent the Theme
button and re-runs the view darkening pass. The chooser closes itself after a
selection so the change is visible at once.

### No white flash while a page loads
The theme used to be injected only in `onPageFinished`, so Amazon's white HTML
painted for seconds (sometimes minutes) first. `patch_smali.py` now also hooks
35 `onPageStarted` overrides; `AmoledTheme.prepare()` sets the WebView
background to black and puts a black `ColorDrawable` on the WebView's own
overlay. `inject()` removes the cover as soon as the dark CSS is applied, with
a 12-second safety valve in case a page never finishes loading. Verified on
device: at 2s and 6s after launch the content area was already black.

### Theme entry inside the app's Settings
Settings is server-rendered MASH HTML, so Amazon's own page can never gain a
Theme row. Two client-side entry points were added:

- `AmoledTheme.Bridge` (`window.AmoledBridge`) is attached to every WebView and
  opens `ThemeChooserActivity` natively. `theme.js` injects an **AMOLED Theme**
  row at the top of the Settings page (detected from the page URL/title/text),
  showing the current accent with a swatch and a chevron.
- A small native **Theme** button (accent dot + label) is pinned on **every**
  screen by `NativeDark.addThemeButton()`. This is the reliable fallback: some
  Amazon screens (Shop by category, possibly Settings) are custom-Canvas native
  views with no WebView, so HTML injection cannot reach them. The button opens
  the same chooser and is skipped inside our own theme activity to avoid recursion.

The chooser used to have its own launcher icon, which made the launcher show
two "apps" for the one package (uninstalling either removed both). `patch_manifest.py`
now strips its MAIN/LAUNCHER filter, so there is a single **Amazon AMOLED** icon;
the chooser is opened from the in-app Theme button or Settings row. Verified with
`cmd package query-activities -c android.intent.category.LAUNCHER` — only one
enabled entry remains.

### Distinct identity from the Play Store build
The mod is signed with `amoled.keystore` (`CN=AMOLED Theme`), so Play Store
updates fail against this install — that is intentional. The launcher label was
also changed from **Amazon Shopping** to **Amazon AMOLED** (`app_label` in
`res/values/strings.xml`, applied by `patch_resources.py`) so the two are easy to
tell apart. Rollback is unchanged: uninstall, then install
`~/amazon-original-32.12.4.100.apk`.
