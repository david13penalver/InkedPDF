# 01 — Product Requirements Specification

## 1. Vision & Scope

**InkedPDF** is a minimal, fast, private Android application for reading scientific papers on a **Bigme InkNote Color Lite** (Kaleido 3 color E-ink, Android 11) and marking them up with standard embedded PDF highlights and freehand ink annotations.

Files are synchronized to the tablet's local storage by an external third-party Google Drive sync application. InkedPDF never accesses the network, never authenticates with Google Drive, and keeps all data strictly on-device.

## 2. Target Device Profile & Constraints

| Constraint | Value | Architectural / UX Impact |
| --- | --- | --- |
| **Hardware** | Bigme InkNote Color Lite (`INKNOTE_COLOR_L_R_6.6.2`) | Optimize for 10.3" E-ink ergonomics and portrait/landscape reading. |
| **OS** | Android 11 (API 30) | `minSdk = 30`, `targetSdk = 34` (or latest compatible); adhere to Android 11 Scoped Storage / SAF / optional All Files Access rules. |
| **RAM** | 4 GB total (shared with OS & sync apps) | Strict bitmap memory budget (LRU cache with low cap, recycle/release off-screen bitmaps, cap zoom tile resolution). |
| **Storage** | 64 GB | Avoid duplicating entire PDF libraries inside app-private storage; operate cleanly on synced local folders. |
| **Display** | Kaleido 3 Color E-Ink | Zero animations, high-contrast black/white UI, vivid/tuned highlight & ink colors that remain legible on 150 PPI color CFA filter layer. |
| **Input** | Stylus + Capacitive Touch + Hardware Buttons | Must support highlighting with **either stylus or finger**, plus freehand drawing, without colliding with page turns. |

## 3. Core User Workflows

### 3.1 Local Library & Folder Navigation
- User selects one or more local root folders (e.g., their Drive-synced `Papers/` folder).
- Browse subfolders and PDF files sorted by name or last modified date, plus a **Recent Papers** quick list showing last-read page progress.
- Open any PDF directly from the library or via an Android `ACTION_VIEW` intent from a file manager.

### 3.2 Reading Scientific Papers (Paginated)
- **Strict pagination:** Each page fits cleanly in the viewport (no continuous inertial vertical scrolling).
- **Auto Margin Cropping:**
  - Automatically computes the content ink bounding box to trim generous academic margins (IEEE, ACM, arXiv, Springer, Nature).
  - **Mandatory disable toggle:** One-tap toggle in the reader bar (persisted per document, plus a global default) so the user can immediately fall back to the uncropped page if cropping misbehaves on a given paper (e.g., edge figures, marginal notes, noisy scans).
- **Zoom & Pan:** Pinch-to-zoom (or explicit zoom presets such as Fit Page / Fit Width / Column Zoom) with crisp re-rendering on settle and an instant Reset Zoom action.
- **Navigation:**
  - Dedicated on-screen Previous / Next page buttons.
  - Hardware key support (Volume Up/Down, Bluetooth page turner keys).
  - Non-conflicting page-turn gesture (see `04-ui-ux-and-eink-design.md`).
  - Page scrubber / "Go to page" jump and PDF Table of Contents (outline) drawer.

### 3.3 Text Highlighting (Stylus or Finger)
- User can highlight text using **either the stylus or a finger**.
- Selecting across lines in a **two-column scientific paper** respects column boundaries and natural reading order, while properly handling full-width abstracts, titles, spanning tables/figures, and single-column figures/tables.
- Multiple Kaleido 3–tuned highlight colors (e.g., Yellow, Green, Cyan/Blue, Pink/Magenta, Orange).
- Tap an existing highlight to change its color, view/copy extracted text, or delete it.
- Highlights are persisted directly inside the PDF as standard `/Highlight` annotations (`QuadPoints`) in PDF page coordinates so they render identically across zoom levels, cropping states, Linux viewers (Okular, Evince, Zathura, Zotero), and macOS viewers (Preview, Skim, Zotero).

### 3.4 Freehand Drawing (`/Ink`)
- User can switch to **Draw Mode** to handwrite margin notes, draw arrows, circle equations/figures, or underline freehand.
- Configurable ink color (Kaleido 3–tuned high-contrast pen palette: Black, Red, Blue, Green) and stroke thickness (Thin / Medium / Thick).
- **Eraser tool:** Tap or swipe over an ink stroke to delete the whole ink annotation cleanly.
- **Undo / Redo:** Session-level undo/redo stack for both highlights and ink strokes.
- Saved directly inside the PDF as standard vector `/Ink` annotations (`InkList`) in PDF page coordinates so drawings remain crisp at any zoom level on desktop viewers.

### 3.5 Annotations Review
- Side drawer listing all highlights and ink annotations in the current paper grouped by page.
- Tap any entry to jump directly to that page.
- Optional "Copy all highlights as Markdown" / local `.md` export for personal note-taking workflows (optional, post-MVP).

## 4. Non-Functional Requirements

- **Privacy:** No `INTERNET` permission in `AndroidManifest.xml` (compile-time guarantee of zero network access).
- **Performance:**
  - Page turn latency target: `< 150 ms` for adjacent pre-cached pages.
  - Real-time ink/highlight feedback: immediate Compose `Canvas` overlay updates without blocking on full PDF page re-render.
  - Peak heap + native bitmap memory strictly bounded for 4 GB RAM devices (no OOM on 100+ page / 50+ MB figure-heavy papers).
- **Data Integrity:**
  - Never corrupt a user's PDF even if the app crashes or the external Drive sync app runs concurrently.
  - Detect external file modification before overwriting.
- **Accessibility / Ergonomics:**
  - Zero animations, zero Material ripples, large hit targets (`>= 48dp`), high contrast.

## 5. Explicit Non-Goals (Out of Scope)

- **No Google Drive API / OAuth / Cloud Sync:** Handled externally by the user's sync app.
- **No OCR engine:** Assumed papers have an embedded text layer (scanned PDFs without text still support freehand `/Ink` drawing and viewing).
- **No continuous vertical scroll mode** (at least in v1; pagination is the core paradigm).
- **No PDF text editing, page reordering, or form filling.**
- **No proprietary Bigme refresh SDK integration** (rely on clean static rendering compatible with Bigme's built-in HD/Regal E-ink modes).
