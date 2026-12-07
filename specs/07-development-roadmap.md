# 07 — Development Roadmap

This roadmap breaks implementation into clean, testable vertical slices so the app can be deployed and tested on the **Bigme InkNote Color Lite** early and iteratively.

---

## Phase 0 — Project Scaffold & Tooling
- Initialize Gradle Kotlin DSL project (`settings.gradle.kts`, `gradle/libs.versions.toml`) with 3 modules: `:domain`, `:adapters`, `:app`.
- Configure Kotlin 2.x (K2), Jetpack Compose BOM, KSP, Room, DataStore, Koin, and MuPDF Android dependency.
- Enforce zero `INTERNET` permission in `AndroidManifest.xml`.
- Set up E-ink Compose Theme (`NoRippleIndication`, zero transition animations, `#000000`/`#FFFFFF` high-contrast tokens).
- Create the synthetic scientific PDF fixture generator & test corpus (`two_col_standard.pdf`, `two_col_fullwidth_table_fig.pdf`, `two_col_singlecol_table_fig.pdf`, `rotated_and_cropbox.pdf`, etc.).
- **Exit Criteria:** `./gradlew :domain:test` passes; empty high-contrast E-ink shell installs and launches on the Bigme tablet via `adb`.

## Phase 1 — Local Library, MuPDF Rendering & Conflict-Free Pagination
- Implement `DocumentStoragePort` (`DirectFileStorageAdapter` + SAF fallback) and Room `ReadingStatePort`.
- Implement `LibraryScreen` (root folders, subfolder navigation, recent papers).
- Implement `MuPdfEngineAdapter` page opening, single-threaded native dispatcher, bounded 3-page LRU bitmap cache, and pre-fetching (`page - 1`, `page + 1`).
- Implement `ReaderScreen` with strict paginated rendering, dedicated `[◀ Prev]` / `[Next ▶]` buttons, hardware key navigation, and optional two-finger swipe pagination.
- **Exit Criteria:** Can browse synced local Google Drive folders, open real scientific papers on the Bigme tablet, flip pages instantaneously with zero ghosting, and resume at the last-read page.

## Phase 2 — Two-Column Text Extraction & Embedded `/Highlight` Annotations
- Implement `ViewportTransform` in `:domain` with full unit test coverage.
- Implement `PageLayoutAnalyzer` (gutter detection, `LEFT_COLUMN` / `RIGHT_COLUMN` / `FULL_WIDTH` classification, spanning table/figure handling, reading-order linearization) and `TextSelectionEngine` with comprehensive two-column unit tests.
- Wire MuPDF `stext` extraction and `/Highlight` (`QuadPoints` + `/AP` appearance stream) creation, recoloring, deletion, and incremental atomic save.
- Implement `HIGHLIGHT` mode supporting **both stylus and finger drag** with real-time Compose `Canvas` preview and tap-to-edit popover.
- Implement conflict detection before saving to synced local folders.
- **Exit Criteria:** Highlights created on 2-column papers with full-width/column-width figures & tables save cleanly, sync via Drive, and align pixel-accurately in Linux and macOS Preview/Zotero.

## Phase 3 — Auto Margin Cropping (With Toggle), Zoom & Pan
- Implement low-DPI content ink bounding-box detection in `MuPdfEngineAdapter` + odd/even margin stabilization and safety fallbacks in `:domain`.
- Add the one-tap `[Crop: ON / OFF]` toggle in the reader top bar, persisted per document in Room.
- Implement two-finger pinch zoom, `PAN` mode, viewport-clipped high-DPI tile rendering (protecting the 4 GB RAM budget), and verify highlight coordinate invariance across crop ON/OFF and all zoom levels.
- **Exit Criteria:** Auto-crop enlarges dense academic text reliably, disabling it restores full page in 1 tap, and highlights stay locked to the exact words across all zoom/crop states.

## Phase 4 — Freehand `/Ink` Drawing, Eraser & Undo/Redo
- Implement `DRAW` mode with low-latency Compose `Canvas` stroke rendering, Kaleido 3 ink palette (Black, Red, Blue, Green), and stroke widths (Thin / Medium / Thick).
- Implement RDP stroke simplification in `:domain` and MuPDF `/Ink` (`InkList` + `/AP`) persistence.
- Implement `ERASE` mode (tap/swipe stroke & highlight deletion) and session `AnnotationHistory` (`Undo` / `Redo`).
- Add palm rejection toggle (stylus-only vs. finger drawing in `DRAW` mode).
- **Exit Criteria:** Handwritten notes, arrows, and circles draw smoothly on the Bigme tablet, persist as crisp vector `/Ink` annotations, and render cleanly on Linux and macOS viewers.

## Phase 5 — Outline / Annotations Drawer, Profiling & Polish
- Implement side drawer with **PDF Outline (TOC)** and **Highlights & Ink** summary list (tap to jump, optional Markdown export of highlights).
- Run 4 GB RAM stress profiling (`dumpsys meminfo`) on large figure-heavy PDFs.
- Complete full cross-viewer QA pass (Bigme InkNote Color Lite ↔ Linux laptop ↔ Mac Mini) and third-party Drive sync coexistence verification.
