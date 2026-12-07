# 09 — Smart Column Flow Readability Specification

## 1. Goal & Scope

Make dense two-column scientific papers comfortably readable on the **Bigme InkNote Color Lite** (10.3" Kaleido 3 E-ink) **without changing the existing menu/toolbar layout**, by adding a 1-tap **Column Flow** reading mode that automatically zooms to each column in true reading order while preserving full-width presentation for single-column sections (titles, abstracts) and full-width visual objects (tables, images, graphics, figures).

## 2. Reading View Modes

Add a `ReadingViewMode` persisted per document in `ReadingState` (plus global default in `AppSettings`):
- **`PAGE` (Default):** Shows the full page (or cropped page when Auto-Crop is ON) fitted to the viewport.
- **`COLUMN_FLOW`:** Automatically partitions each page into ordered, viewport-sized reading panels (`ReadingPanel`) in natural academic reading order.

A single compact toggle button **`[View: Page]` ↔ `[View: Col]`** is added to the existing reader top bar alongside `[Crop: ON / OFF]`. Existing toolbars, tool strip, and bottom pagination bar remain unchanged.

## 3. Handling Single-Column Regions & Full-Width Objects

Scientific papers frequently mix two-column prose with full-width elements—including **purely graphical objects** (diagrams, plots, photos, table borders) that may contain little or no text across the center gutter.

### 3.1 Combined Text + Visual Ink Band Detection
1. **Text Layout Pass (`PageLayoutAnalyzer`):**
   - Determines `isTwoColumn` and `gutterX`, and identifies `FULL_WIDTH`, `LEFT_COLUMN`, and `RIGHT_COLUMN` text lines (including multi-cell spanning tables, titles, abstracts, and full-width captions).
2. **Visual Gutter-Crossing Ink Scan (`PdfEnginePort.detectGutterCrossingBands`):**
   - Using the fast low-DPI (`~48 DPI`) grayscale pixmap in `MuPdfEngineAdapter`, scan a narrow vertical strip centered on `gutterX` (`[gutterX - 3 pt .. gutterX + 3 pt]`).
   - Any horizontal row with non-white pixels (`luma < 248`) crossing the gutter is flagged as a **full-width visual object row** (catching full-width figures, images, charts, horizontal table rules, and wide equations even when they contain zero text).
   - Merge contiguous visual rows (joining small internal gaps `<= 16 pt`) into full-width visual Y-intervals `[yTop, yBottom]`.
3. **Unified Full-Width Band Merging (`ReadingPanelPlanner` in `:domain`):**
   - Union all `FULL_WIDTH` text line Y-intervals with all visual gutter-crossing Y-intervals.
   - Expand/merge nearby full-width intervals within `<= 18 pt` so a full-width figure and its full-width caption directly beneath it stay together in one cohesive full-width band.

### 3.2 Panel Generation Algorithm (`ReadingPanelPlanner`)
Given `baseBox: PdfRect` (the page's active `CropBox` if Auto-Crop is ON, or full page if OFF), `viewportAspect = viewportHeight / viewportWidth`, and `overlapRatio = 0.08f`:

1. **If `isTwoColumn == false` (Single-Column Page):**
   - Treat the entire `baseBox` as a single `FULL_WIDTH` band.
   - Fit width to `baseBox.width`; if `baseBox.height` exceeds `baseBox.width * viewportAspect`, slice top-to-bottom into paginated vertical panels with `8%` vertical overlap; otherwise emit 1 panel.
2. **If `isTwoColumn == true` (Two-Column Page with `gutterX`):**
   - Partition `[baseBox.top .. baseBox.bottom]` vertically by the merged `FULL_WIDTH` bands into alternating segments:
     - **For each `FULL_WIDTH` band `[y0, y1]` (Abstract, Title, Full-Width Table, Full-Width Figure/Image):**
       - Horizontal span = `[baseBox.left .. baseBox.right]` (shows the entire abstract/table/figure at full width, never slicing a table or chart in half!).
       - Height `h = y1 - y0` (padded by `8 pt`, clamped to `baseBox`).
       - If `h <= bandWidth * viewportAspect`, emit **1 panel** centered/fitted on `[baseBox.left, y0, baseBox.right, y1]`.
       - If taller than one viewport height at full-width scale, slice vertically top-to-bottom with `8%` overlap.
     - **For each `TWO_COLUMN` band `[y0, y1]` between full-width bands:**
       - **Left Column** horizontal span = `[baseBox.left .. gutterX + 4 pt]` (clamped to `baseBox`).
         - Compute viewport slice height `sliceH = colWidth * viewportAspect`.
         - Emit top-to-bottom panels covering `[y0 .. y1]` with `8%` vertical overlap (avoiding tiny trailing slivers by snapping the final slice bottom to `y1`).
       - **Right Column** horizontal span = `[gutterX - 4 pt .. baseBox.right]` (clamped to `baseBox`).
         - Emit top-to-bottom panels covering `[y0 .. y1]` with `8%` vertical overlap.
3. **Panel Ordering:**
   - Bands are emitted strictly top-to-bottom; within each two-column band, all Left Column panels come before Right Column panels.
   - Example on a classic IEEE page with Title/Abstract at top, 2-column body, and a full-width Table at bottom:
     `Panel 1: Title + Abstract (Full Width)` → `Panel 2: Left Col Top` → `Panel 3: Left Col Bottom` → `Panel 4: Right Col Top` → `Panel 5: Right Col Bottom` → `Panel 6: Full-Width Table`.

## 4. Navigation, Rendering & Coordinate Invariance

- **Zero Coordinate Drift:** Each `ReadingPanel` is simply a `PdfRect` passed as the active `CropBox` into `ViewportTransform` and `MuPdfEngineAdapter.renderPage(...)`.
  - All `/Highlight` (`QuadPoints`) and `/Ink` (`InkList`) annotations remain stored in canonical PDF page coordinates and align pixel-accurately when switching between `PAGE` and `COLUMN_FLOW` modes or viewing on Linux/macOS.
- **Paginated Panel Stepping (No Scrolling):**
  - **`Next ▶` / Volume Down / Two-Finger Swipe Left:** Advances `panelIndex + 1`; on the last panel of page `P`, advances to `panelIndex = 0` of page `P + 1`.
  - **`◀ Prev` / Volume Up / Two-Finger Swipe Right:** Moves to `panelIndex - 1`; on `panelIndex = 0` of page `P`, moves to the **last panel** of page `P - 1`.
- **Bottom Bar Indicator:**
  - In `PAGE` mode: `Page 3 / 14  (100%)`
  - In `COLUMN_FLOW` mode: `Page 3 / 14  [2/6]  (100%)`
- **4 GB RAM Safety:** Each panel renders strictly at viewport resolution (`<= 1860x2480` on the Bigme) directly from MuPDF for that panel's `PdfRect`, so text is razor-sharp at native 300 DPI without allocating giant zoomed full-page bitmaps.

## 5. Verification Strategy (Strict TDD + Cucumber-JVM)

- **Pure JVM Unit Tests (`ReadingPanelPlannerTest` in `:domain`):**
  - Standard 2-column page with full-width Title + Abstract at top → Panel 1 is full-width abstract, followed by Left Col slices, then Right Col slices.
  - 2-column page with a **full-width graphic/image** mid-page (detected via visual gutter-crossing band with zero text) → splits 2-column bands above and below, emitting the full-width graphic intact as its own full-width panel.
  - 2-column page with a **full-width spanning table** at bottom → emitted full-width after both columns above it finish.
  - Single-column figure/table inside Left Column → stays inside Left Column panels without forcing a full-width break.
  - Single-column paper (`isTwoColumn == false`) → fits full width cleanly and slices vertically if tall.
  - Panel navigation across page boundaries (`nextPanel` wraps to page `P+1` panel `0`; `prevPanel` wraps to page `P-1` last panel).
- **Cucumber-JVM Acceptance Tests (`domain/src/test/resources/features/09_column_flow_edge_cases.feature`):**
  - Full-width abstract + 2-column body + full-width figure/table panel sequence.
  - Purely visual full-width chart (no text across gutter) stays intact as a full-width panel.
  - Navigating backward from Panel 1 of Page 2 lands on the last panel of Page 1.
- **Instrumented MuPDF Test (`:adapters`):**
  - Verify `detectGutterCrossingBands` detects the full-width vector figure box in `two_col_fullwidth_table_fig.pdf` and produces full-width + column panels cleanly on real MuPDF output.
