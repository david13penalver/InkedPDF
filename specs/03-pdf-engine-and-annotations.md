# 03 — PDF Engine, Two-Column Selection, Cropping & Annotations Spec

## 1. MuPDF Integration (`MuPdfEngineAdapter`)

InkedPDF uses **MuPDF (Fitz JNI)** as its sole PDF engine because it handles all four core responsibilities natively on-device:
1. High-accuracy page rendering (including vector math fonts, LaTeX Type 1/CFF/TrueType fonts, and embedded figures).
2. Structured text extraction (`StructuredText` / `stext`) with character-level quads and line/block grouping.
3. Content ink bounding-box calculation for auto margin cropping.
4. Native creation, modification, deletion, and incremental saving of standard PDF `/Highlight` and `/Ink` annotations.

### 1.1 Native Lifecycle & Threading Rules
- All MuPDF `Document`, `Page`, and `PDFAnnotation` operations execute on a dedicated single-threaded native dispatcher.
- Every native `Page`, `Pixmap`, `StructuredText`, and `PDFAnnotation` object is explicitly `.destroy()`ed in `try/finally` blocks to prevent native C heap leaks on the 4 GB RAM tablet.
- Never hold native MuPDF pointers inside Compose UI state or `:domain` models.

## 2. Canonical Coordinate System & Transformations

To guarantee that highlights and ink drawings align accurately across **zoom levels, auto-crop ON/OFF states, portrait/landscape rotations, Linux viewers, and macOS Preview/Zotero**, InkedPDF enforces a strict coordinate pipeline:

### 2.1 Coordinate Spaces
1. **PDF Page Space (`PdfPoint` / `PdfRect`):**
   - Canonical displayed page coordinate space in PDF points (`72 pt = 1 inch`), matching MuPDF's page coordinate system (origin at top-left of the displayed page after applying page `/Rotate` and `/CropBox`, transformed to native PDF bottom-left coordinates by MuPDF internally when writing annotations).
   - **Rule:** Every persisted highlight `Quad` and ink `InkPath` is stored exclusively in this space.
2. **Visible Crop Window (`CropBox`):**
   - A `PdfRect` strictly inside `[0, 0, pageWidthPt, pageHeightPt]`.
   - When auto-crop is **OFF**, `CropBox == fullPageRect`.
   - When auto-crop is **ON**, `CropBox == detectedContentRect` (clamped with safety padding).
3. **Screen Viewport Space (`ScreenPoint`):**
   - Pixel coordinates inside the Compose `ReaderCanvas` where the rendered page sits.

### 2.2 Deterministic Transform (`ViewportTransform`)
Given:
- `cropBox`: visible `PdfRect` (width `cw`, height `ch`, origin `(cx, cy)`)
- `fitScale`: `min(viewportWidthPx / cw, viewportHeightPx / ch)`
- `effectiveScale`: `fitScale * userZoom`
- `originPx`: top-left pixel offset of the cropped page on screen (centering + `panOffsetPx`)

Forward transform (**PDF → Screen**, used to render overlays):
$$x_{\text{screen}} = \text{origin}_x + (x_{\text{pdf}} - c_x) \cdot \text{effectiveScale}$$
$$y_{\text{screen}} = \text{origin}_y + (y_{\text{pdf}} - c_y) \cdot \text{effectiveScale}$$

Inverse transform (**Screen → PDF**, used for touch/stylus hit-testing, text selection, and ink capture):
$$x_{\text{pdf}} = c_x + \frac{x_{\text{screen}} - \text{origin}_x}{\text{effectiveScale}}$$
$$y_{\text{pdf}} = c_y + \frac{y_{\text{screen}} - \text{origin}_y}{\text{effectiveScale}}$$

**Invariant:** Toggling auto-crop or changing zoom only changes `cropBox`, `effectiveScale`, and `originPx`. It **never** mutates stored annotation coordinates.

## 3. Standard Embedded PDF Annotations (Cross-Viewer Compatibility)

All annotations must conform to **ISO 32000-1 (PDF 1.7)** so they render and behave natively on Linux (Okular, Evince, Zathura, Zotero, Firefox) and macOS (Preview, Skim, Zotero).

### 3.1 Text Highlights (`/Highlight`)
- Created via MuPDF `PDFPage.createAnnotation(PDFAnnotation.TYPE_HIGHLIGHT)`.
- Geometry written as standard `QuadPoints` (one quad per selected text line segment, ordered per PDF spec / MuPDF `setQuadPoints`).
- Color written to `/C` as normalized RGB floats `[r, g, b]` using the Kaleido 3 palette.
- Opacity (`/CA`) set conservatively (e.g., `0.40–0.50` or multiply blend mode via MuPDF appearance stream) so underlying black text remains razor-sharp on Kaleido 3 and desktop monitors.
- **Appearance Stream (`/AP`) MUST be generated** (`annot.update()` in MuPDF): macOS Preview and several Linux PDF viewers rely heavily on the embedded appearance stream to display consistent highlight opacity and color.
- Metadata fields populated:
  - `/M` (modification date)
  - `/Contents` (optional; leave empty unless user adds a note, to avoid cluttering desktop viewers with fake note icons, OR make configurable).

### 3.2 Freehand Drawings (`/Ink`)
- Created via MuPDF `PDFPage.createAnnotation(PDFAnnotation.TYPE_INK)`.
- Vector paths stored in `/InkList` (array of stroke coordinate lists in PDF points).
- Stroke simplification: apply light **Ramer–Douglas–Peucker (RDP)** simplification (epsilon `~0.35 pt`) in `:domain` before saving to keep PDF file size tiny and curves clean while preserving handwriting legibility (handwritten text, arrows, circles).
- Border width written to `/BS` (`W = strokeWidthPt`), color written to `/C`, opacity `/CA = 1.0`.
- **Appearance Stream (`/AP`) generated** via `annot.update()` so arrows, circles, and handwritten notes appear crisply on Linux and macOS at any zoom level.

### 3.3 Saving Strategy
- Default save uses **MuPDF incremental update** (`save(path, "incremental")`):
  - Appends only changed annotation objects to the end of the PDF.
  - Very fast on mobile storage, preserves original PDF streams/bookmarks/digital structure, and minimizes risk.
- Fallback to full clean save (`"garbage=3,deflate"`) only when incremental save is impossible (e.g., broken xref table or repaired PDF).
- See `05-storage-and-sync-safety.md` for atomic write and external sync safety.

## 4. Two-Column Scientific Paper Text Selection

Scientific papers (IEEE, ACM, NeurIPS, ICML, arXiv, Springer, Nature) commonly combine:
- Full-width headers (title, authors, abstract).
- Two-column body prose.
- Full-width spanning tables and figures (often placed at top or bottom of a page, with full-width captions).
- Column-width tables, figures, equations, and captions embedded inside either the left or right column.
- Footnotes (column-width or full-width) and running headers/footers.

Naive geometric bounding-box selection fails badly on these layouts (dragging down the left column accidentally highlights across the right column).

### 4.1 Column & Layout Analysis Algorithm (`:domain`)
Given raw `StructuredText` lines/blocks extracted by MuPDF (`stext`), `:domain` executes a deterministic layout pass (`PageLayoutAnalyzer`):

1. **Page Gutter Detection:**
   - Filter out obvious running headers/footers (top/bottom 5% strips) for gutter detection only.
   - Compute horizontal projection profile (histogram of line X-intervals across page width `[0..pageWidth]`).
   - Look for a clear vertical whitespace valley (gutter) near the center band (`0.42..0.58` of content width) with minimum width `>= 8 pt` and sufficient text density on both left and right sides.
   - If detected, classify the page as `TWO_COLUMN(gutterX)` (else `SINGLE_COLUMN`).

2. **Block Classification (`ColumnSpan`):**
   - Each text block/line is classified relative to `gutterX`:
     - `LEFT_COLUMN`: `bbox.right <= gutterX + tolerance`
     - `RIGHT_COLUMN`: `bbox.left >= gutterX - tolerance`
     - `FULL_WIDTH`: spans across `gutterX` (e.g., title, abstract, full-width table header/rows, full-width figure caption, wide equation).
   - Special handling for **tables**: if multiple short cells sit side-by-side in a table whose overall bounding box spans the gutter (or sits clearly inside a table region), keep row order left-to-right within the spanning table rather than splitting a full-width table into fake left/right columns!

3. **Reading-Order Linearization:**
   - Partition the page vertically at `FULL_WIDTH` band boundaries (e.g., top spanning figure/title → two-column band → bottom spanning table/footnote).
   - Within each two-column band, order all `LEFT_COLUMN` lines top-to-bottom, followed by all `RIGHT_COLUMN` lines top-to-bottom.
   - Within each `FULL_WIDTH` band (including spanning tables/captions), order lines top-to-bottom, left-to-right.
   - Produce a flat, indexed list of ordered `TextChar`s representing true reading order.

### 4.2 Drag Selection Semantics
- When the user begins dragging at `startPdfPoint` and moves to `endPdfPoint`:
  1. Hit-test the nearest `TextChar` to `startPdfPoint` (within a generous snapping radius, e.g., `12 pt`, preferring the same column/block).
  2. Hit-test the nearest `TextChar` to `endPdfPoint`.
  3. Select the contiguous reading-order range `[min(startIdx, endIdx) .. max(startIdx, endIdx)]`.
  4. **Word snapping (default ON, overridable via handle fine-tune):** Expand start/end to word boundaries so finger highlighting on E-ink is effortless and accurate.
  5. Group selected chars by `TextLine` to emit one clean, merged `Quad` per line (unioning character boxes per line with uniform line height).
- **Result:**
  - Dragging vertically inside Column 1 **never** bleeds into Column 2.
  - Dragging from the bottom of Column 1 to the top of Column 2 smoothly highlights across the column break in natural reading order.
  - Dragging across a full-width abstract, title, or spanning table selects across the full width naturally.
  - Dragging inside a single-column figure caption stays cleanly within that column.

## 5. Auto Margin Cropping (With Mandatory Toggle)

### 5.1 Detection Algorithm
1. Ask MuPDF for the page's visual content bounding box (combining `stext` bounding boxes + display-list drawing/image bounds, or fast low-DPI grayscale raster scan excluding near-white pixels `luminance > 248` so scanned/raster figures and equations are never clipped!).
   - *Design choice:* Using a fast low-DPI (`~36–50 DPI`, tiny `< 150 KB` buffer) pixel-ink bounding-box scan in MuPDF handles **everything** reliably—text, vector plots, LaTeX math symbols, tables, and embedded raster images.
2. Add comfortable symmetric **margin padding** (e.g., `10–14 pt` on each side), clamped to `[0, 0, pageWidth, pageHeight]`.
3. **Stability & Safety Guards:**
   - Ignore isolated 1–2 px dust speckles (require minimum ink density per row/column).
   - Guard against pathological crops: if detected box covers `< 25%` of page area (e.g., title page, blank page, single equation page), fall back to either the document's median odd/even page crop box or full uncropped page so tiny text doesn't get blown up absurdly.
   - Maintain separate cached crop boxes for **odd vs. even pages** (many journals have asymmetric inner/outer binding margins).

### 5.2 User Override & Failure Recovery
- Auto margin cropping can be toggled **ON / OFF** with a single tap directly from the reader top bar (no buried menu).
- State is persisted **per document** in Room (`ReadingState.autoCropEnabled`), defaulting to the user's global preference (`ON` by default).
- Toggling auto-crop updates `ViewportTransform` and re-renders the current page immediately; all highlights and ink drawings remain 100% aligned because they live in canonical PDF page coordinates.
