# 04 — UI/UX & Kaleido 3 E-Ink Design Specification

## 1. E-Ink Visual & Motion Rules

Jetpack Compose defaults assume 60–120 Hz OLED screens. InkedPDF explicitly overrides them to eliminate ghosting, flicker, and washed-out UI on the **Bigme InkNote Color Lite (Kaleido 3)**.

### 1.1 Zero Animations Policy
- **No Material ripples:** Override `LocalIndication` with a custom `NoRippleIndication` (or instant solid inversion/border highlight on press).
- **No transition animations:** Disable Compose Navigation slide/fade transitions (`EnterTransition.None`, `ExitTransition.None`), `AnimatedVisibility` fades, and `animate*AsState` interpolations.
- **No overscroll stretch / fling inertia:** Override `LocalOverscrollConfiguration` to `null` (or AndroidX `LocalOverscrollFactory` no-op).
- **Instant page flips:** Switching pages swaps the rendered page bitmap in a single frame—no horizontal pager sliding animation.
- **No indeterminate spinners:** Use static text status indicators (e.g., `"Saving…"`, `"Loading page…"`) instead of spinning progress indicators that force continuous E-ink refreshes.

### 1.2 High-Contrast Chrome Palette
All UI chrome uses pure black-and-white contrast with explicit borders instead of elevation shadows or gray surface tints:

| Role | Hex | Usage |
| --- | --- | --- |
| **Background / Surface** | `#FFFFFF` | App background, toolbars, drawers, dialogs |
| **Primary Foreground** | `#000000` | Text, icons, active borders (`2dp`), dividers (`1.5dp`) |
| **Selected / Active State** | Fill `#000000`, Content `#FFFFFF` | Active tool button (Highlight / Draw / Erase), active tab |
| **Secondary / Subtle Border** | `#444444` | Inactive button outlines (`1dp`), secondary labels |
| **Disabled State** | `#888888` | Disabled undo/redo or first/last page buttons |

### 1.3 Kaleido 3 Tuned Annotation Palettes
Kaleido 3 displays 4,096 colors at ~150 PPI through a Color Filter Array (CFA), which significantly desaturates pastel shades. Standard desktop pastel yellows/blues look nearly invisible on E-ink, whereas overly dark highlights obscure text.

**Highlight Palette (drawn with Multiply blend / ~0.40–0.45 alpha):**
| Name | RGB Hex | PDF `/C` Floats | Purpose |
| --- | --- | --- | --- |
| **Vivid Yellow** (Default) | `#FFE600` | `[1.00, 0.90, 0.00]` | Main takeaways / key claims |
| **Vivid Green** | `#4ADE4A` | `[0.29, 0.87, 0.29]` | Methodology / results / metrics |
| **Vivid Cyan-Blue** | `#38B6FF` | `[0.22, 0.71, 1.00]` | Definitions / references / citations |
| **Vivid Pink-Magenta** | `#FF66B2` | `[1.00, 0.40, 0.70]` | Limitations / critiques / questions |
| **Vivid Orange** | `#FF9900` | `[1.00, 0.60, 0.00]` | Secondary emphasis |

**Freehand Ink Palette (opaque vector strokes):**
| Name | RGB Hex | PDF `/C` Floats |
| --- | --- | --- |
| **Ink Black** | `#000000` | `[0.00, 0.00, 0.00]` |
| **Ink Red** (Default for arrows/circles) | `#D90429` | `[0.85, 0.02, 0.16]` |
| **Ink Blue** | `#0050D8` | `[0.00, 0.31, 0.85]` |
| **Ink Green** | `#007F3D` | `[0.00, 0.50, 0.24]` |

*Note:* Both palettes are designed to look crisp on Kaleido 3 **and** clean/readable on standard Linux and macOS displays.

## 2. Conflict-Free Input & Pagination Ergonomics

A core design requirement is that **both the stylus AND a finger can highlight**, while **pagination never accidentally conflicts with highlighting or drawing**.

### 2.1 Explicit Tool Modes
The reader toolbar provides clear, mutually exclusive single-tap tool modes (with active button inverted `#000000` fill / `#FFFFFF` icon):

1. **`HIGHLIGHT` (Default Mode)**
   - **Stylus drag OR single-finger drag on text:** Highlights text immediately (column-aware, word-snapped) with live overlay preview; commits `/Highlight` on pointer release.
   - **Single tap on an existing highlight:** Opens a compact, non-animated floating popover (`Recolor | Copy Text | Delete`).
   - **Single tap on empty page space:** Toggles chrome visibility (minimal mode) OR does nothing (configurable; **never turns pages by mistake** when highlighting).
2. **`DRAW` (Freehand Ink Mode)**
   - **Stylus drag (or finger drag if "Finger Drawing" is enabled in toolbar/settings):** Draws smooth real-time vector ink strokes for handwritten notes, arrows, circles, and underlines; commits `/Ink` on stroke end (with configurable short merge window or per-stroke annotation).
   - **Palm Rejection (Default ON in Draw mode when stylus is in use):** Option to restrict `DRAW` to `PointerType.Stylus` only while finger gestures pan/zoom, OR allow finger drawing via a quick toggle.
3. **`ERASE` (Stroke / Annotation Eraser Mode)**
   - **Stylus or finger tap/drag:** Any `/Ink` stroke or `/Highlight` intersected by the eraser deletes cleanly (with Undo available).
4. **`PAN / ZOOM` (Hand Mode)**
   - **Single-finger drag:** Pans the zoomed page without triggering highlights or strokes.

### 2.2 Guaranteed Non-Conflicting Pagination Controls
Regardless of which tool mode (`HIGHLIGHT`, `DRAW`, `ERASE`, `PAN`) is active, page turns are triggered ONLY by mechanisms that cannot collide with single-pointer highlighting/drawing:

1. **Dedicated On-Screen Pagination Buttons (Always accessible, large `>= 52dp` hit targets):**
   - Bottom navigation bar with crisp `[ < Prev ]` and `[ Next > ]` buttons plus `Page X / N` tap-to-jump button.
   - Optional slim edge buttons (left/right lower corners) that remain visible even when the top toolbar is collapsed in minimalist reading mode.
2. **Hardware Key Mapping (Enabled by default, configurable in Settings):**
   - `KEYCODE_VOLUME_DOWN` / `KEYCODE_PAGE_DOWN` → **Next Page**
   - `KEYCODE_VOLUME_UP` / `KEYCODE_PAGE_UP` → **Previous Page**
   - Supports Bigme physical buttons (if mapped) and external Bluetooth page-turner remotes.
3. **Non-Conflicting Multi-Touch Gesture (Optional, toggleable in Settings):**
   - **Two-finger horizontal swipe** (distinct from single-finger/stylus highlight drag and pinch-to-zoom via clear parallel-vector threshold):
     - Two-finger swipe Left → Next Page
     - Two-finger swipe Right → Previous Page
   - **Two-finger pinch:** Zoom in/out (works in any mode without triggering a highlight or ink stroke, because multi-pointer immediately cancels any accidental single-pointer highlight start within a `40 ms` slop window).

### 2.3 Input Arbitration Matrix

| Gesture / Input | `HIGHLIGHT` Mode | `DRAW` Mode | `ERASE` Mode | `PAN` Mode |
| --- | --- | --- | --- | --- |
| **Stylus Drag** | Select & highlight text | Draw vector ink | Erase hit annotations | Pan (if zoomed) |
| **1-Finger Drag** | Select & highlight text | Draw ink (if finger-draw ON) or Pan (if stylus-only ON) | Erase hit annotations | Pan (if zoomed) |
| **1-Finger Tap on Annotation** | Open annotation popover | Ignored (no accidental popups) | Delete annotation | Open annotation popover |
| **2-Finger Pinch** | Zoom in/out | Zoom in/out | Zoom in/out | Zoom in/out |
| **2-Finger Horizontal Swipe** | Next / Prev page (if enabled) | Next / Prev page (if enabled) | Next / Prev page (if enabled) | Next / Prev page (if enabled) |
| **Prev / Next UI Buttons** | Next / Prev page | Next / Prev page | Next / Prev page | Next / Prev page |
| **Hardware Volume / Page Keys** | Next / Prev page | Next / Prev page | Next / Prev page | Next / Prev page |

## 3. Screen Layouts

### 3.1 Library Screen
- **Top Bar:** App title (`InkedPDF`), `[ + Folder ]`, `[ Sort ]`, `[ Settings ]`.
- **Tabs / Sections:** `Recent` (shows paper title, folder breadcrumb, `Page 4 / 12`, last opened) and `Folders` (clean high-contrast directory tree of user's local synced folders).
- **File Row:** Bold filename, page progress / size / modified timestamp, `1dp` bottom divider. Zero thumbnail bloat (keeps startup instant and RAM low on 4 GB).

### 3.2 Reader Screen
Designed to maximize reading area for dense scientific papers:

```
┌────────────────────────────────────────────────────────────────┐
│ [←] Paper_Title.pdf          [Crop: ON] [Undo][Redo] [≡] [Save]│ ← Top Bar (collapsible)
├────────────────────────────────────────────────────────────────┤
│ [Highlight ▾][Draw ▾][Erase][Pan] │ Color Swatches │ Width/Fit │ ← Compact Tool Strip
├────────────────────────────────────────────────────────────────┤
│                                                                │
│                                                                │
│                 Rendered PDF Page Bitmap                       │
│            + Compose Canvas Live Annotation Overlay            │
│                                                                │
│                                                                │
├────────────────────────────────────────────────────────────────┤
│ [ ◀ Prev ]            Page 3 / 14  (100%)           [ Next ▶ ] │ ← Pagination Bar
└────────────────────────────────────────────────────────────────┘
```

- **Top Bar Highlights:**
  - **`[Crop: ON / OFF]`** is a first-class, always-visible toggle so disabling auto-crop takes 1 tap.
  - **`[≡]` Drawer button** opens a crisp high-contrast side panel with two tabs: **Outline (TOC)** and **Highlights & Ink** (list of all annotated pages/excerpts, tap to jump).
  - **`[Save]` indicator:** Shows clean state (`Saved` vs `Unsaved •`)—auto-saves cleanly on page leave / background / debounce, with manual Save trigger always available.
- **Minimal / Focus Mode:** A single button collapses the top bar + tool strip while optionally keeping compact corner `◀` / `▶` pagination buttons.

### 3.3 Real-Time Overlay Rendering Pipeline
To ensure responsive highlighting and drawing on E-ink:
1. Base layer: `Image(bitmap = pageBitmap)` showing the cached MuPDF render.
2. Overlay layer: Compose `Canvas` aligned identically via `ViewportTransform`:
   - Draws the active in-progress highlight quads (using `BlendMode.Multiply` for crisp black text underneath).
   - Draws active in-progress ink strokes immediately as pointer events arrive (`Path` with smoothed segments).
   - Draws newly committed annotations until the refreshed page bitmap swaps in seamlessly, preventing flicker.
