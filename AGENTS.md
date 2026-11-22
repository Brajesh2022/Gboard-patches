# AGENTS.md — Bboard (`Brajesh2022/Gboard-patches`)

> **STOP — MANDATORY ENVIRONMENT CHECK FIRST**
>
> Before starting any task, check whether you are running inside **Termux** on Android (for example, `$PREFIX` contains `com.termux` or your working path starts with `/data/data/com.termux/`).
>
> - **If you are NOT on Termux:** **STOP and ask the user how they want to proceed before running builds, git commands, or artifact delivery.** The workflow below is tuned specifically for Termux + GitHub Actions CI + `/sdcard/Download/` delivery, and will change on desktop/Linux/macOS/Windows (e.g., whether to run Gradle locally vs CI, where to output `.mpp` files, and whether notifications are available).
> - **If you ARE on Termux:** Proceed autonomously using the exact workflow and conventions below.

---

## 1. Project Overview

This repository is the private custom fork **`Brajesh2022/Gboard-patches`** (upstream: `jasonwu1994/Gboard-patches`), which builds a **single Morphe `.mpp` patch bundle** (`patches-4.3.0.mpp`) targeting **Gboard `18.5.4.993608717-release-arm64-v8a`**.

### Repository Structure
- `patches/` — Kotlin Morphe Patcher 2.x patches (`resourcePatch`, `bytecodePatch`, `GboardPatchRegistry.kt`, bundled resources under `patches/src/main/resources/`, product catalog, and contract tests).
- `extensions/extension/` — Java Android runtime extension compiled into DEX and embedded into the patched APK (Material 3 in-IME UI, Direct-Boot-safe settings, and Robolectric unit tests under `extensions/extension/src/test/`).
- `.github/workflows/build-custom-mpp.yml` — Primary CI workflow that runs all extension unit tests, patch contract tests, and builds the `.mpp` artifact (`gboard-custom-ai-patches-mpp`).
- `.github/workflows/sync-upstream.yml` — Upstream sync workflow from `jasonwu1994/Gboard-patches`.

### Custom Features Built on Top of Upstream (All Merged in `main`)
1. **Custom AI Writing Tools & AI Vocabulary** (`extensions/.../customaiwriter/`, `patches/.../customaiwriter/`):
   - Multi-provider AI writing prompts (Gemini, Groq, OpenRouter, custom OpenAI-compatible endpoints), inline diff highlighter, draggable tools settings UI.
   - Floating Material 3 **AI Vocabulary** sheet (`CustomAiVocabularySheet`) with unclipped draggable teardrop selection handles (`HandleForwardingFrameLayout`), floating `Cut | Copy | Paste | Select all` action pill, single-line horizontal panning, magnifier loupe, and nested `NotesInputConnectionRouter` snapshot/restore so suggestions, selection replacement, and Undo stay inside Notes when opened from Notes.
2. **Keyboard Notes** (`extensions/.../keyboardnotes/`, `patches/.../keyboardnotes/`):
   - Pure in-IME floating Material 3 Note Editor (`GboardInImeNoteSheet`) + saved notes panel (`GboardNotesPanelView`) powered by `NotesInputConnectionRouter` and `InImeEditText`.
   - Layered via `TYPE_APPLICATION_MEDIA` (below Gboard's IME window so long-press popups draw on top) with live keyboard-height tracking above expanded Emoji/expression panels.
3. **Long-Press Emoji Keys (`A–M`)** (`extensions/.../longpressemoji/`, `patches/.../longpressemoji/`):
   - 16 customizable keys (`A–L`, `Z–M`) with `base` + multi-emoji swipe `variants`, ZWJ-safe grapheme parsing, Material You tonal top-right keycap hints (`HintOverlayView` with layout-aware edge insets for wide keys like `L`), stock long-press template cloning for accent-less keys, and an interactive Material 3 mini-keyboard Settings mapper.
4. **Bboard Branding & Bundled Default Settings Preset** (`extensions/.../bboard/`, `patches/.../bboardbranding/`, `patches/src/main/resources/bboard/`):
   - Standalone `default = true` patch (`featureId = "bboard_branding"`): sets app name to **`Bboard`** (coexisting order-independently with upstream `Package Rename`), replaces launcher icons with the Google Product Sans 4-color **`B`** on the real Gboard shield (+ legacy circular mipmaps + Android 13+ Material You monochrome vector), and seeds 14 sanitized default setting modules once on fresh install via `GboardBboardDefaultSettingsSeeder` (plus a one-tap **Restore Bboard defaults** action in *Settings → Backup & Restore*).

---

## 2. Communication & Engineering Style

- Communicate concisely in English or Hinglish when natural for the user.
- Work autonomously once a task is clear; fix minor blockers without repeatedly asking.
- **UI/UX Bar:** Ship authentic Google Material 3 / Material You ("what a Google employee would ship") — clean vector iconography, proper elevation/spacing/touch targets, zero emojis in UI chrome, zero AI slop.
- **Keep upstream syncs clean:** Isolate new custom features in dedicated packages/patches with minimal edits to upstream files. Never break upstream contract tests (e.g., `GboardPackageRenamePatchContractTest`).

---

## 3. Git, Remotes & PR Workflow

- **Remotes (CRITICAL — do not mix them up):**
  - `fork` → `https://github.com/Brajesh2022/Gboard-patches.git` (**ALWAYS push and create PRs here**)
  - `origin` → `https://github.com/jasonwu1994/Gboard-patches.git` (**UPSTREAM — NEVER push or open PRs here**)
- Always run `gh auth setup-git` before Git operations that need GitHub credentials.
- Always create a feature branch (`feat/...`, `fix/...`, `docs/...`) off up-to-date `fork/main` before committing.
- Commit identity:
  ```bash
  git config user.name "Brajesh"
  git config user.email "138358890+Brajesh2022@users.noreply.github.com"
  ```
- Create PRs non-interactively targeting our fork explicitly:
  ```bash
  gh pr create -R Brajesh2022/Gboard-patches --base main --head <branch> --fill
  ```
- Merge PRs only after user confirmation or explicit request (`gh pr merge <num> -R Brajesh2022/Gboard-patches --merge`).

---

## 4. Termux Build, CI & Artifact Delivery Workflow

- **NEVER run local Gradle / Android builds in Termux.** Native Android tooling (`aapt2`, Robolectric, JVM memory/native libs) fails in Termux. GitHub Actions handles compilation, tests, and `.mpp` packaging.
- **Run fast static pre-push checks in Termux before committing** (Python/grep):
  - Direct Boot storage regex check (see §5).
  - XML well-formedness & `en` + `zh-Hant` dual-locale parity for `gboard_settings_text.xml`.
  - JSON validity & secret-free check for any bundled assets.
  - Product catalog sorted order, `consumer_files` existence, and LF-normalized SHA-256 verification.
- **Monitor GitHub Actions (`build-custom-mpp.yml`) safely:**
  - **NEVER use long-lived `gh run watch` in Termux** — mobile TCP connections silently stall.
  - Push to `fork`, then use a one-shot timer (`schedule`, ~240–330s) and short `gh run list` / `gh run view --json status,conclusion` checks.
  - On failure, inspect `gh run view <run_id> -R Brajesh2022/Gboard-patches --log-failed | tail -n 120`, fix all errors together, and push.
- **Download and deliver the `.mpp` artifact to the user's phone:**
  - Always use `${TMPDIR:-/data/data/com.termux/files/usr/tmp}/mpp_dl` (never `/tmp`), with a 1x retry for transient Azure Blob 503/timeouts:
    ```bash
    DL_DIR="${TMPDIR:-/data/data/com.termux/files/usr/tmp}/mpp_dl"
    rm -rf "$DL_DIR" && mkdir -p "$DL_DIR"
    gh run download <run_id> -R Brajesh2022/Gboard-patches -n gboard-custom-ai-patches-mpp -D "$DL_DIR" \
      || (sleep 3 && gh run download <run_id> -R Brajesh2022/Gboard-patches -n gboard-custom-ai-patches-mpp -D "$DL_DIR")
    cp -f "$DL_DIR"/patches-*.mpp /sdcard/Download/
    ls -lh /sdcard/Download/patches-*.mpp
    ```
- **Notifications:** `notify` is pre-installed in PATH (`notify "<subject>" "<body>"`). Call it directly (do NOT test `which notify` or `--help`) on task completion, errors/stalls needing input, before/after destructive actions, and whenever delivering PR URLs or `.mpp` builds.

---

## 5. Mandatory Repo Architecture Contracts & Gotchas

Violating any of these will fail CI (`./gradlew :extensions:extension:testDebugUnitTest :patches:test :patches:buildAndroid`):

1. **Direct Boot Storage (`GboardSettingsAccessArchitectureTest`):**
   - Never call `getSharedPreferences(` or `GboardPatchesSettings.preferences(` in new extension classes.
   - Always use `GboardPatchesSettings.readRuntimeSetting(...)` or `GboardPatchesSettings.preferencesOrNull(...)`.
2. **Bilingual Settings Strings (`extensions/extension/src/main/settings-text/gboard_settings_text.xml`):**
   - Every `<string>` must include both `<translation locale="en">` and `<translation locale="zh-Hant">`.
3. **Settings Search Index Snapshot (`GboardSettingsSearchIndexSnapshotTest`):**
   - `GboardSettingsSearchIndexCrawler` reflectively enables every `FEATURE_*` constant in `GboardPatchesFeatureAvailability`.
   - Whenever you add/modify a Settings page or row, update `extensions/extension/src/main/java/dev/jason/gboardpatches/extension/settings/search/GboardSettingsSearchIndexData.java` to match the exact crawled entries.
4. **Product Catalog & SHA-256 (`GboardPortProductCatalogContractTest`):**
   - Adding a public patch requires updating:
     - `patches/src/main/resources/gboard/gboard-port-product-catalog.json` (both `feature_id` list and each feature's `consumer_files` MUST be strictly sorted alphabetically, and every listed consumer file must exist).
     - `patches/src/main/resources/gboard/gboard-port-product-catalog.sha256` (LF-normalized UTF-8 SHA-256 of the JSON — note the filename is `.sha256`, **not** `.json.sha256`).
     - `EXPECTED_MIGRATION_SCOPES` in `patches/src/test/kotlin/dev/jason/gboardpatches/patches/gboard/registry/GboardPortProductCatalogContractTest.kt`.
5. **Manifest `<provider>` Restriction (`GboardPackageRenameResourcePatch`):**
   - `applyGboardPackageRename` rejects any unrecognized manifest attribute containing `com.google.android.inputmethod.latin`. Avoid adding new `<provider>` entries; prefer lazy initialization hooks (e.g., `GboardBboardDefaultSettingsSeeder` hooked from `GboardPatchesSettings`).
6. **Public Resource IDs in Morphe Patcher 2.x:**
   - Any new string/drawable/mipmap referenced from `AndroidManifest.xml` or adaptive icon XMLs must be registered via `PublicXmlManager(this["res/values/public.xml"])` (`createPublicId`), and never leave an orphan `public.xml` entry without a matching resource definition.
7. **Backup & Restore Modules (`GboardPatchesBackupManager`):**
   - Currently registers 18 modules; adding a new module requires updating `GboardPatchesBackupManagerTest`. Never bundle secrets, tokens, passwords, or personal notes in `patches/src/main/resources/bboard/bboard_default_settings.json`.
8. **In-IME Overlay Sheets (`GboardInImeNoteSheet`, `CustomAiVocabularySheet`):**
   - Use `TYPE_APPLICATION_MEDIA` (with `TYPE_APPLICATION_PANEL` fallback) so Gboard's long-press popups always draw on top.
   - Track Gboard's live top via `OnGlobalLayoutListener` + `OnLayoutChangeListener` so sheets glide above expanded Emoji/expression panels.
   - Always snapshot & restore nested in-IME text routes via `NotesInputConnectionRouter.snapshotActiveField()` / `restoreActiveField(...)`.
   - Disable `clipChildren` / `clipToPadding` on compact single-line `InImeEditText` containers and forward overhanging teardrop handle touches via `InImeEditText.isPointOnSelectionHandle(...)`.
9. **Robolectric Unit Tests on `InImeEditText`:**
   - Tests that call `setSelection(...)` after layout on `InImeEditText` must attach the view to a Robolectric Activity window (`Robolectric.buildActivity(android.app.Activity.class).setup()`, `setContentView(...)`, `visible()`), otherwise Android's `Editor` throws NPE without `AttachInfo`.
