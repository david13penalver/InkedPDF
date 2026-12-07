# 08 — Rotation Stability & App Branding Specification

## 1. Screen Rotation & Configuration-Change Stability

### 1.1 Problem Statement (Observed on Bigme InkNote Color Lite)
When rotating the tablet between portrait (`1860x2480`) and landscape (`2480x1860`), InkedPDF exits the open PDF and returns to the Library screen (or risks interrupting active reading/editing sessions).

### 1.2 Root Causes Identified
1. **Ephemeral Navigation State:** `MainActivity` stores `route` (`LIBRARY` / `READER` / `SETTINGS`) with `remember`, which is discarded on Activity recreation during orientation changes, resetting the UI to `AppRoute.LIBRARY`.
2. **Unnecessary Background Save on Rotation:** `MainActivity.onStop()` triggers `readerViewModel.onAppBackgrounded()` unconditionally, even when `isChangingConfigurations` is `true`.
3. **Duplicate `ACTION_VIEW` Re-Open on Recreation:** `LaunchedEffect(initialIntentDoc)` re-invokes `readerVm.open(initialIntentDoc)` after Activity recreation, which would close the active session and discard unsaved in-memory state.
4. **In-Progress Gesture/Preview Cleanup on Viewport Resize:** Rotating while a highlight/ink preview or zoomed pan offset is active needs a clean viewport recalculation without leaving stale coordinates or crashing on recycled/mismatched bitmaps.

### 1.3 Functional Requirements
- **Zero-Exit Rotation:** Rotating the device in `LIBRARY`, `READER`, or `SETTINGS` must keep the user on the exact same screen, open document, page index, tool mode, zoom/crop toggle, annotations, undo/redo history, and unsaved dirty state.
- **Flicker-Free E-Ink Configuration Handling:**
  - Declare `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize"` on `MainActivity` in `AndroidManifest.xml` so E-ink displays do not suffer full Activity teardown/recreation flicker on rotation.
  - **Defense in Depth:** Also persist `route` with `rememberSaveable` (surviving any Activity recreation such as font-scale/DPI/process-lifecycle changes).
- **Safe Lifecycle Guards:**
  - In `MainActivity.onStop()`, only invoke `activeReaderViewModel?.onAppBackgrounded()` when `!isChangingConfigurations`.
  - In `ReaderViewModel.open(documentRef)`, make opening idempotent if `currentDocRef?.id == documentRef.id && currentSession != null` (unless an explicit `forceReload = true` is requested, e.g., after `DISCARD_AND_RELOAD`).
- **Clean Viewport Re-Layout on Orientation Change:**
  - When `ReaderViewModel.setViewportSize(widthPx, heightPx)` detects a dimension change (e.g., portrait ↔ landscape):
    - Clear any transient `previewHighlightQuads` and `previewInkPoints`.
    - Recalculate `ViewportTransform` immediately using the new viewport dimensions, clamping `panOffsetX/Y` cleanly.
    - Re-render the current page bitmap at the new aspect ratio and refresh adjacent page pre-fetch.

### 1.4 Verification Requirements (Strict TDD + Cucumber-JVM)
- **Unit Tests (`:app`):**
  - `ReaderViewModel` idempotent `open()` does not reset page index, annotations, or dirty state when called again with the same `DocumentId` during an active session.
  - `ReaderViewModel.setViewportSize()` switching `1860x2480` → `2480x1860` preserves current page, crop toggle, annotations, and dirty state while clearing transient previews and updating `ViewportTransform`.
  - `MainActivity` / route persistence test confirming `AppRoute.READER` survives configuration recreation.
- **Cucumber-JVM Edge-Case Acceptance Tests (`app/src/test/resources/features/08_rotation_and_branding_edge_cases.feature`):**
  - Rotating from portrait to landscape with unsaved annotations preserves page, annotations, undo stack, and dirty state.
  - Re-receiving the same `DocumentRef` after configuration change does not close or reset the open paper.
- **On-Device / Instrumented Verification:**
  - Rotate the Bigme InkNote Color Lite repeatedly while a PDF is open (both zoomed and unzoomed, with unsaved highlights/ink) and verify zero exit, zero crash, and crisp re-rendering.

---

## 2. App Logo & Launcher Icon Branding

### 2.1 Visual Identity (Kaleido 3 & Monochrome E-Ink Friendly)
InkedPDF's icon must look crisp on both **Kaleido 3 color E-ink** (150 PPI color CFA / 300 PPI monochrome) and standard Android/desktop launchers without relying on gradients or subtle shadows:

- **Background Layer (`ic_launcher_background.xml`):** Solid pure white (`#FFFFFF`) with a subtle crisp inner frame (safe inside Android adaptive icon 66dp–72dp safe zone).
- **Foreground Layer (`ic_launcher_foreground.xml`):** Pure vector drawable (`108dp x 108dp` viewport, centered within `66dp` safe zone):
  - **Academic Paper Silhouette:** Bold `#000000` stroked rounded-sharp document page with folded top-right corner (`2.5dp`–`3dp` visual stroke weight).
  - **Two-Column Scientific Layout Cue:** Clean black horizontal text bars arranged in two columns inside the page.
  - **Kaleido 3 Highlight Accent:** A vivid `#FFE600` (InkedPDF Yellow) highlight bar behind key lines in Column 1 (high contrast on Kaleido 3 and legible light tint on monochrome).
  - **Stylus / Ink Nib Accent:** A sharp diagonal `#000000` stylus/fountain pen nib with a vivid `#D90429` (InkedPDF Red) or `#0050D8` accent ring touching the highlighted line.

### 2.2 Technical Deliverables
- `app/src/main/res/drawable/ic_launcher_background.xml` (Vector background)
- `app/src/main/res/drawable/ic_launcher_foreground.xml` (Vector foreground)
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` & `ic_launcher_round.xml` (Android Adaptive Icons — natively supported across 100% of `minSdk = 30` devices)
- `app/src/main/res/drawable/ic_inkedpdf_mark.xml` (Compact 24–28dp vector brand mark displayed next to `"InkedPDF"` in the `LibraryScreen` top bar)
- Wire `android:icon="@mipmap/ic_launcher"` and `android:roundIcon="@mipmap/ic_launcher_round"` in `app/src/main/AndroidManifest.xml`.
