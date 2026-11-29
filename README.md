<h1 align="center">Bboard</h1>

<p align="center">
  Morphe patch bundle that transforms Gboard into <strong>Bboard</strong> — adding Custom AI Writing Tools, AI Vocabulary, Keyboard Notes, Long-Press Emoji Keys, Keyboard Watermark, Bboard branding, and curated defaults on top of upstream Gboard Patches.
</p>

<p align="center">
  <a href="https://github.com/Brajesh2022/Gboard-patches/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/Brajesh2022/Gboard-patches?display_name=tag&label=Release&style=for-the-badge"></a>
  <a href="https://github.com/Brajesh2022/Gboard-patches"><img alt="Total downloads" src="https://img.shields.io/github/downloads/Brajesh2022/Gboard-patches/total?label=Downloads&style=for-the-badge"></a>
  <a href="https://morphe.software/add-source?github=Brajesh2022/Gboard-patches"><img alt="Add to Morphe" src="https://img.shields.io/badge/Morphe-Add%20Source-00A8FF?style=for-the-badge"></a>
  <a href="https://github.com/Brajesh2022/Gboard-patches"><img alt="GitHub stars" src="https://img.shields.io/github/stars/Brajesh2022/Gboard-patches?style=social"></a>
</p>

## Overview

**Bboard** is a custom Morphe patch source built on top of [jasonwu1994/Gboard-patches](https://github.com/jasonwu1994/Gboard-patches). Applying this patch bundle to a stock Gboard APK turns it into **Bboard** — complete with the 4-color Bboard shield icon, Material You monochrome icon, one-time curated default settings on fresh install, exclusive productivity and AI tools, and all upstream Gboard enhancements.

- **Target Gboard version:** `18.5.4.993608717-release-arm64-v8a`
- **Coexistence:** Installs cleanly alongside official Gboard when `Package Rename` is enabled (default).
- **Upstream sync:** Regularly synced with `jasonwu1994/Gboard-patches` so you get both Bboard exclusives and the latest upstream features and fixes.

## Included Patches

### Bboard Exclusive Features

Features built specifically for Bboard on top of upstream Gboard Patches.

<details>
  <summary><code>Bboard Branding</code></summary>

  Turns Gboard into **Bboard**: sets the app display name to `Bboard` (coexisting cleanly with `Package Rename`), replaces launcher icons with the 4-color `B` shield icon (including legacy circular mipmaps and Android 13+ Material You monochrome icon), and seeds a sanitized curated preset of default settings once on fresh install. You can also re-apply the preset anytime via **Patches &gt; Backup &amp; Restore &gt; Restore Bboard defaults**.
</details>

<details>
  <summary><code>Custom AI Writing Tools</code></summary>

  Bring your own API key (Gemini, Groq, OpenRouter, or any OpenAI-compatible endpoint) with customizable, reorderable writing prompts directly inside the keyboard. Includes an inline diff highlighter, Undo support, optional thinking control, and a floating Material 3 **AI Vocabulary** sheet with draggable selection handles, floating Cut/Copy/Paste/Select All pill, and seamless integration with Keyboard Notes.
</details>

<details>
  <summary><code>Keyboard Notes</code></summary>

  Adds a persistent, directly editable Material 3 **Notes** panel and floating in-IME note editor right inside the keyboard. Save, pin, search, edit, and insert snippets with one tap without leaving your current app.
</details>

<details>
  <summary><code>Long-Press Emoji Keys</code></summary>

  Customize up to 16 letter keys (`A–L`, `Z–M`) with a primary emoji plus multi-emoji swipe variants. Displays Material You tinted hints in the top-right corner of each keycap and configures easily via an interactive mini-keyboard mapper in settings.
</details>

<details>
  <summary><code>Keyboard Watermark</code></summary>

  Overlays a subtle Spidey or custom imported image watermark over the keyboard with live preview and controls for opacity, scale, X/Y offset, rotation, tint, coverage (keys only or full keyboard), and Blend Modes (Normal, Screen, Overlay, Soft light, Multiply, Glow). Disabled by default in settings until turned on.
</details>

### Project-Built Features

Features designed and built by upstream Gboard Patches rather than simply unlocking an existing Gboard flag.

<details>
  <summary><code>Dictionaries &amp; Predictions</code></summary>

  Choose resource versions for dictionaries, predictions, and input correction.
</details>

<details>
  <summary><code>Clipboard Enhancements</code></summary>

  Lets you enhance clipboard retention time, item count limits, preview lines, countdown and creation-time labels, order index, grid columns, an optional Select All button in clipboard edit mode (with optional pinned-clip exclusion), and optionally render only the first 1,000 characters on each clipboard card.
</details>

<details>
  <summary><code>Web Clipboard</code></summary>

  Hosts a phone-powered Web Clipboard portal that lets desktop browsers sync text, images, and screenshots bidirectionally with Gboard over the same LAN, with a pairing code gate, fullscreen image lightbox viewer, and an optional Quick Settings Tile.

  Preview:

  <img alt="Web Clipboard pairing gate" src="assets/features/web-clipboard/01-pairing-gate.png" width="720">

  <img alt="Web Clipboard conversation view" src="assets/features/web-clipboard/02-conversation-view.png" width="720">

</details>

<details>
  <summary><code>Floating Web Search</code></summary>

  Open a floating web page directly from Gboard to quickly search for the information you need.
</details>

<details>
  <summary><code>Custom Theme</code></summary>

  Import custom ZIP themes and themes from the official Rboard repository.
</details>

<details>
  <summary><code>Frosted Glass</code></summary>

  Adds live background blur and custom-theme transparency to the keyboard. Available on Android 12+ devices that support cross-window blur, with custom themes such as Animal Black.
</details>

<details>
  <summary><code>FTP Server</code></summary>

  Hosts an FTP server on your phone so desktop FTP clients can browse, upload, download, and resume file transfers over the same LAN. It supports anonymous or password-protected access, a configurable control and passive port range, read-only mode, <code>/sdcard</code> or a user-selected folder as the root, live transfer progress, retained partial uploads, and an optional Quick Settings Tile.
</details>

<details>
  <summary><code>Long-Press Editing Shortcuts</code></summary>

  Add Select all, Undo, Copy, Cut, Paste, and Redo long-press shortcuts to English QWERTY and Zhuyin, with configurable shortcut placement and an optional globe-key drag gesture that follows the same physical key positions across supported alphabet layouts.
</details>

<details>
  <summary><code>Toolbar Editing Buttons</code></summary>

  Add Select All, Copy, Cut, Paste, Forward Delete, Paste as plain text, Home, End, Tab, and Left/Right/Up/Down arrow buttons to the menu. Drag them to the top toolbar and use them with different keyboard languages in supported editors.
</details>

<details>
  <summary><code>Shift + Backspace Forward Delete</code></summary>

  Hold Shift and press Backspace to forward-delete characters ahead of the cursor.
</details>

<details>
  <summary><code>Swipeable Custom Top Row</code></summary>

  Lets you swipe the keyboard top row horizontally to open customizable text and JavaScript slots.
</details>

<details>
  <summary><code>Incognito Mode Toggle</code></summary>

  Add an Incognito toggle to the Access Point toolbar and configure clipboard and voice typing availability while Incognito mode is active.
</details>

<details>
  <summary><code>Custom Symbols</code></summary>

  Adds a dedicated symbols tab and a quick access entry from the comma long-press popup.
</details>

<details>
  <summary><code>Simple Calculator</code></summary>

  Adds an optional inline calculator for arithmetic expressions typed in any text field. The result appears in Gboard's suggestion row; tap it to replace the expression, or long-press it to copy the result.
</details>

<details>
  <summary><code>Swipe Down to Dismiss Keyboard</code></summary>

  Swipe down from the suggestions or toolbar to close the keyboard.
</details>

<details>
  <summary><code>G Logo on Spacebar</code></summary>

  Show a built-in icon or your own PNG, WebP, or JPEG on the spacebar. Keep its original colors or choose a single color, adjust its percentage size, and include imported images in settings backups.
</details>

<details>
  <summary><code>Rounded Keyboard Panel</code></summary>

  Customize which corners of the keyboard panel are rounded, and set the top and bottom radii separately.
</details>

<details>
  <summary><code>Latin Globe Key Ignore Interval</code></summary>

  Add an independent English globe key ignore interval override for post-typing language-switch delay.
</details>

<details>
  <summary><code>Emojis, stickers &amp; GIFs Tab Order</code></summary>

  Customize the bottom tab order in Gboard's Emojis, stickers &amp; GIFs panel with drag-and-drop reordering.
</details>

<details>
  <summary><code>Backup &amp; Restore</code></summary>

  Exports all Patches settings to a portable JSON backup and restores only the modules you select, with per-module and per-key results. Also supports exporting/importing Gboard's own personal data (learned words, personal dictionary, custom themes, pinned clipboard items, and settings) as a ZIP archive, restoring Bboard's bundled default preset, and exporting/comparing/restoring Gboard's raw PB/XML flag-store files.
</details>

### Gboard Feature Unlocks

Features already present in Gboard that are exposed by enabling hidden settings, rollout gates, or built-in behavior.

<details>
  <summary><code>Keypress Vibration Intensity Control</code></summary>

  Control keypress vibration intensity instead of duration.
</details>

<details>
  <summary><code>AI Writing Tools</code></summary>

  Enables the <code>Text correction &gt; Writing tools</code> setting with support for all languages.
</details>

<details>
  <summary><code>Advanced Voice Typing</code></summary>

  Enable Advanced Voice Typing with automatic punctuation, Rambler Auto Stop, and separately enable automatic punctuation for Traditional Chinese voice typing, which does not support Advanced Voice Typing.
</details>

<details>
  <summary><code>Enable OCR / Scan Text</code></summary>

  Enable the OCR / Scan Text feature with Latin, Chinese, Japanese, Korean, and Devanagari recognition backends.
</details>

<details>
  <summary><code>English QWERTY Up-Flick Uppercase</code></summary>

  Flick up on the English QWERTY keyboard to toggle uppercase and lowercase.
</details>

<details>
  <summary><code>Enable Inline Autofill Suggestions</code></summary>

  Enables inline autofill suggestions in supported contexts.
</details>

<details>
  <summary><code>Grammar Checker</code></summary>

  Enables the <code>Text correction &gt; Grammar check</code> setting and its related rollout gate.
</details>

<details>
  <summary><code>Inline Suggestions</code></summary>

  Enables the <code>Text correction &gt; Smart Compose</code> setting and its related rollout gate.
</details>

<details>
  <summary><code>Key Shape Selection</code></summary>

  Enables the <code>Key shape</code> option inside theme details without forcing rounded keys by default.
</details>

<details>
  <summary><code>Use Bluetooth Microphone</code></summary>

  Enables the <code>Voice typing &gt; Use Bluetooth microphone</code> setting and its related rollout gate.
</details>

<details>
  <summary><code>Change emoji size</code></summary>

  Enables Gboard's emoji size setting.
</details>

<details>
  <summary><code>Enable cursor trackpad mode</code></summary>

  Enables the long-press-spacebar trackpad, cursor lock mode, and the required scrub-move preference.
</details>

<details>
  <summary><code>Enable split keyboard</code></summary>

  Enables Gboard's split keyboard layout.
</details>

<details>
  <summary><code>Enable accessibility layout</code></summary>

  Enables accessibility layout.
</details>

<details>
  <summary><code>Quick Insert</code></summary>

  Enables the Quick Insert panel and toolbar access point.
</details>

<details>
  <summary><code>Close Proactive Suggestions</code></summary>

  Shows a dismiss button in the proactive suggestions bar.
</details>

<details>
  <summary><code>Clipboard Custom Character Limit</code></summary>

  Lets you set the maximum number of characters stored for each text clipboard item, with Gboard's stock 20,000-character limit as the default.
</details>

<details>
  <summary><code>Access Points menu style</code></summary>

  Lets you switch between the new and legacy Access Points menu styles.
</details>

<details>
  <summary><code>Top Toolbar Item Count</code></summary>

  Lets you customize the top toolbar item count.
</details>

<details>
  <summary><code>Settings Homepage Override</code></summary>

  Lets you switch between the new and legacy Gboard settings homepage styles.
</details>

<details>
  <summary><code>Developer options</code></summary>

  Enable Developer options and the Flag Editor, allowing you to modify flag values.
</details>

<details>
  <summary><code>Package Rename</code></summary>

  Renames the patched package to a configurable package name and optional custom display name so Bboard can be installed alongside the official Gboard app.
</details>

### Taiwan-focused Features

Features tailored to Traditional Chinese and Zhuyin input workflows.

<details>
  <summary><code>Zhuyin Slide Input</code></summary>

  On the Zhuyin keyboard, swipe up or down to enter English letters without switching to another keyboard layout.
</details>

<details>
  <summary><code>Zhuyin Quick Traditional/Simplified Toggle</code></summary>

  Swipe up on the Zhuyin <code>ㄥ</code> key to quickly toggle between Traditional and Simplified Chinese.
</details>

<details>
  <summary><code>Zhuyin Bottom Row Key Sizes</code></summary>

  Adjusts the seven bottom-row slot sizes on the Zhuyin keyboard, including <code>?123</code>, <code>，</code>, the globe key, space, <code>ㄦ</code>, backspace, and the IME action key.
</details>

## Install

Turn stock Gboard into **Bboard** using Morphe:

1. Add this repository as a Morphe source:
   - [Open in Morphe](https://morphe.software/add-source?github=Brajesh2022/Gboard-patches)
   - Or manually add `https://github.com/Brajesh2022/Gboard-patches`
   - *(Alternatively, download the latest `.mpp` bundle directly from [Releases](https://github.com/Brajesh2022/Gboard-patches/releases/latest) or GitHub Actions artifacts and load it in Morphe.)*
2. Select a standalone APK of **Gboard `18.5.4.993608717-release-arm64-v8a`**.
3. Keep the default patches enabled:
   - **`Bboard Branding`** renames the app to **Bboard**, applies the Bboard icons, and seeds the curated default settings once on fresh install.
   - **`Package Rename`** lets Bboard install side-by-side with official Gboard (leave enabled for coexistence, or configure its package option if you prefer a different package ID).
4. Patch, install the generated **Bboard** APK, and enable **Bboard** in **Android Settings → System → Keyboard → On-screen keyboard**.
5. Open **Bboard Settings → Patches** to customize AI keys/prompts, Keyboard Notes, Long-Press Emoji Keys, Keyboard Watermark, and all upstream patches.

## Build

Before running Gradle locally, authenticate to Morphe's GitHub Packages registry with either:

- `gpr.user` and `gpr.key` in `~/.gradle/gradle.properties`
- `GITHUB_ACTOR` and `GITHUB_TOKEN` as environment variables

Run all unit/contract tests and build the Android patch bundle:

```bash
./gradlew :extensions:extension:testDebugUnitTest :patches:test :patches:buildAndroid
```

On Windows PowerShell:

```powershell
.\gradlew.bat :extensions:extension:testDebugUnitTest :patches:test :patches:buildAndroid
```

Regenerate patch metadata:

```bash
./gradlew generatePatchesList
```

Generated outputs:

- `patches/build/libs/patches-*.mpp`
- `patches-list.json`
- `patches-bundle.json`

## Credits & License

- Built on top of **[Gboard Patches](https://github.com/jasonwu1994/Gboard-patches)** by **Jason Wu** (`jasonwu1994`).
- Compatible with **Morphe** (see [NOTICE](NOTICE)).
- Released under the [GNU General Public License v3.0](LICENSE).
