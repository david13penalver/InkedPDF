<p align="center">
  <img src="docs/logo.svg" alt="InkedPDF logo" width="128" height="128" />
</p>

<h1 align="center">InkedPDF</h1>

<p align="center">
  <strong>A lightweight, 100% offline Android PDF reader &amp; scientific paper annotator built for Kaleido 3 color E-ink tablets.</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Version-v0.1.0-000000?style=flat-square" alt="Version v0.1.0" />
  <img src="https://img.shields.io/badge/Android-API%2030%2B%20(Android%2011%2B)-000000?style=flat-square&logo=android&logoColor=white" alt="Android API 30+" />
  <img src="https://img.shields.io/badge/Kotlin-2.2.21-000000?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.2.21" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-000000?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/PDF%20Engine-MuPDF%201.28.5-000000?style=flat-square" alt="MuPDF 1.28.5" />
  <img src="https://img.shields.io/badge/Internet%20Permission-None-0A7E07?style=flat-square" alt="No Internet Permission" />
  <img src="https://img.shields.io/badge/Tests-97%20passing-0A7E07?style=flat-square" alt="97 passing tests" />
  <img src="https://img.shields.io/badge/Domain%20Line%20Coverage-99.2%25-0A7E07?style=flat-square" alt="Domain Line Coverage 99.2%" />
  <img src="https://img.shields.io/badge/License-AGPL--3.0-D90429?style=flat-square" alt="License AGPL-3.0" />
</p>

<p align="center">
  <a href="#screenshots">Screenshots</a> ·
  <a href="#features">Features</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#testing--coverage">Testing &amp; Coverage</a> ·
  <a href="#target-hardware">Target Hardware</a> ·
  <a href="#installation--development">Installation &amp; Development</a> ·
  <a href="#specifications">Specifications</a>
</p>

---

InkedPDF is designed from the ground up for reading and marking up academic papers on **Kaleido 3 color E-ink devices** (starting with the **Bigme InkNote Color Lite**). It eliminates animations, cloud lock-in, and awkward two-column pinch-zooming while writing **standard PDF `/Highlight` and `/Ink` annotations** straight back into your PDF files—so every highlight and handwritten note shows up cleanly in Linux viewers and macOS Preview / Zotero.

---

## Screenshots

Because Kaleido 3 E-ink displays render color and contrast differently in person than in a raw Android framebuffer capture, each view below is shown side-by-side: the **device screenshot** on the left and a **mobile photo of the real Bigme InkNote Color Lite E-ink screen** on the right.

### Full Page View (Auto-Cropped & Annotated)

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/example-page.jpg" alt="InkedPDF Full Page View device screenshot" width="380" /><br />
      <sub><strong>Device Screenshot</strong> — Full Page View with crisp black-and-white E-ink chrome, highlights, and stylus strokes</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/example-page-eink.jpg" alt="InkedPDF Full Page View photographed on Bigme InkNote Color Lite Kaleido 3 screen" width="380" /><br />
      <sub><strong>Real Kaleido 3 E-Ink Screen</strong> — Bigme InkNote Color Lite showing natural Kaleido 3 color &amp; paper-like contrast</sub>
    </td>
  </tr>
</table>

### Smart Column Flow View (Abstracts, Two-Column Prose & Full-Width Figures)

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/example-column.jpg" alt="InkedPDF Smart Column Flow device screenshot" width="380" /><br />
      <sub><strong>Device Screenshot</strong> — Smart Column Flow zooming seamlessly onto column segments, single-column abstracts, and wide figures</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/example-column-eink.jpg" alt="InkedPDF Smart Column Flow photographed on Bigme InkNote Color Lite Kaleido 3 screen" width="380" /><br />
      <sub><strong>Real Kaleido 3 E-Ink Screen</strong> — Bigme InkNote Color Lite reading a zoomed column panel without horizontal panning</sub>
    </td>
  </tr>
</table>

---

## Features

- **Built for Kaleido 3 Color E-Ink:** Zero animations, no Material ripples or scroll inertia, high-contrast `#FFFFFF` / `#000000` chrome, and highlight/ink palettes tuned specifically for Kaleido 3 color reproduction.
- **Smart Column Flow for Scientific Papers:** Automatically reads two-column papers in natural reading order while keeping **single-column elements** (title, authors, abstract) and **full-width objects** (wide tables, figures, equations, images) intact without splitting them awkwardly.
- **Auto Margin Cropping:** Automatically trims whitespace margins around page content, with an instant one-tap per-document toggle when full margins are needed.
- **Conflict-Free Stylus & Touch Ergonomics:** Dedicated tap/button pagination controls and active stylus vs. touch input arbitration prevent accidental page turns while highlighting or writing, and keep your reading spot across screen rotations.
- **Standard Embedded PDF Annotations:** Writes portable PDF `/Highlight` (`QuadPoints`) and `/Ink` (`InkList`) annotations in PDF page coordinates using compressed MuPDF saves (`garbage=3,compress`), compatible with **Okular, Evince, Zathura, Zotero, and macOS Preview**.
- **100% Offline & Zero Tracking:** Declares **no `android.permission.INTERNET`**. Works with local folders synced by any third-party Drive / Syncthing / Nextcloud client, with atomic temp-file writes and external modification conflict detection.
- **Fast Large-Folder Browsing:** Uses a single-query `DocumentsContract` SAF projection with in-memory sorting and stale-while-revalidate caching so large paper directories open immediately.

---

## Architecture

InkedPDF separates pure Kotlin business rules from Android and MuPDF internals using **MVVM** in `:app` and **Ports & Adapters (Hexagonal Architecture)** across `:domain` and `:adapters`:

```mermaid
flowchart LR
    APP[":app<br/>Jetpack Compose E-Ink UI<br/>MVVM ViewModels &amp; Input Arbiter"]
    DOMAIN[":domain (Pure Kotlin JVM)<br/>Entities, Ports, Use Cases<br/>Layout, Crop, Column Flow &amp; Stroke Engines"]
    ADAPTERS[":adapters (Android Library)<br/>MuPDF Fitz 1.28.5 JNI<br/>SAF Storage, Room DB, DataStore"]

    APP --> DOMAIN
    ADAPTERS --> DOMAIN
    APP -. "wired via AdaptersBundle" .-> ADAPTERS
```

| Module | Tech Stack | Responsibility |
| --- | --- | --- |
| **`:domain`** | Pure Kotlin JVM + Coroutines | Domain models, PDF/storage/state ports, auto-crop calculator, 2-column layout & Smart Column Flow planner, Douglas-Peucker stroke simplifier, atomic save use case |
| **`:adapters`** | MuPDF Fitz `1.28.5`, Android SAF (`DocumentsContract`), Room `2.7.2`, DataStore `1.1.7` | Page rendering, structured text (`stext`) extraction, `/Highlight` & `/Ink` serialization, atomic SAF writes, reading progress & folder cache persistence |
| **`:app`** | Jetpack Compose (BOM `2025.05.00`), Material 3 (E-ink overrides), Lifecycle ViewModels | Library browser, E-ink Reader screen, floating toolbars, stylus/finger arbitration, rotation-safe state preservation |

---

## Testing & Coverage

Every module is verified with unit tests, **Cucumber-JVM (`.feature`)** BDD acceptance scenarios, and Android 11 instrumented tests (including a 6-fixture synthetic scientific PDF corpus for MuPDF round-trip checks).

### Automated Test Breakdown

| Module | Unit &amp; BDD Tests (JVM) | Android 11 Instrumented Tests | Focus Areas |
| --- | --- | --- | --- |
| **`:domain`** | **61 passed** (46 JUnit + 15 Cucumber scenarios) | — | Geometry, models, ports, auto-crop bounds, 2-column selection, Smart Column Flow panels, stroke simplification, annotation history, all domain use cases |
| **`:adapters`** | **6 passed** (JUnit) | **7 passed** (`MuPdfRoundTripInstrumentedTest`) | Single-query SAF row mapping, atomic sync-safe writes, MuPDF rendering, `/Highlight` &amp; `/Ink` save/reload fidelity across 6 PDF fixtures |
| **`:app`** | **22 passed** (14 JUnit + 8 Cucumber scenarios) | **1 passed** (`ReaderScreenUiTest`) | Library sorting &amp; caching, stylus vs. finger arbitration, rotation state stability, E-ink Compose UI |
| **Total** | **89 JVM tests** | **8 instrumented tests** | **97 automated tests passing** |

### Measured `:domain` JaCoCo Coverage

Measured across the entire `:domain` module with **zero class exclusions**, enforced by an automated **≥ 95.0%** Gradle JaCoCo gate (`./gradlew :domain:check :domain:jacocoTestReport`):

| Metric | Covered / Total | Coverage | Quality Gate |
| --- | --- | --- | --- |
| **Line Coverage** | `991 / 999` lines | **99.2%** | ≥ 95.0% |
| **Instruction Coverage** | `6,872 / 6,968` instructions | **98.6%** | ≥ 95.0% |
| **Branch Coverage** | `394 / 408` branches | **96.6%** | ≥ 95.0% |

---

## Target Hardware

| Attribute | Target Specification |
| --- | --- |
| **Primary Device** | Bigme InkNote Color Lite (`INKNOTE_COLOR_L_R_6.6.2`) |
| **Display** | Kaleido 3 Color E-Ink (`1860 × 2480` @ 300 dpi) |
| **SoC / RAM** | Octa-core 2.3 GHz · 4 GB RAM · `arm64-v8a` |
| **OS** | Android 11 (API 30 minimum, targets API 35) |
| **Input** | Active Stylus + Capacitive Touch + Page Hardware Keys |

---

## Installation & Development

### Prerequisites

- **JDK 17**
- **Android SDK** with Platform **API 30** (target runtime) and **API 35** (`compileSdk`)

### Build & Install on Device

```bash
# Assemble debug APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug

# Install / update in-place on a connected Bigme tablet or emulator via ADB
./gradlew :app:installDebug
```

### Run Tests & Coverage Locally

```bash
# Run all JVM unit tests, Cucumber-JVM acceptance scenarios, :domain JaCoCo report, and the >=95% coverage gate
./gradlew :domain:check :domain:jacocoTestReport :adapters:testDebugUnitTest :app:testDebugUnitTest

# Open the generated JaCoCo HTML coverage report
xdg-open domain/build/reports/jacoco/test/html/index.html
```

### Run Android 11 Instrumented Tests

> [!NOTE]
> Always run `connectedDebugAndroidTest` against an Android 11 emulator (such as `bigme_inknote_api30`) rather than your personal tablet, because Android Gradle Plugin uninstalls `com.inkedpdf` after instrumented tests finish. Use `./gradlew :app:installDebug` for in-place updates on your tablet.

```bash
emulator -avd bigme_inknote_api30 &
./gradlew :adapters:connectedDebugAndroidTest :app:connectedDebugAndroidTest
```

---

## Specifications

All product, architectural, UX, and testing specifications are documented in [`specs/`](specs/):

1. [01-product-requirements.md](specs/01-product-requirements.md) — Goals, target device constraints, user workflows, and non-goals.
2. [02-architecture.md](specs/02-architecture.md) — MVVM + Ports &amp; Adapters module boundaries, domain model, port contracts, and 4 GB RAM memory strategy.
3. [03-pdf-engine-and-annotations.md](specs/03-pdf-engine-and-annotations.md) — MuPDF integration, coordinate transforms, embedded `/Highlight` &amp; `/Ink` format, two-column selection rules, and auto margin cropping.
4. [04-ui-ux-and-eink-design.md](specs/04-ui-ux-and-eink-design.md) — Kaleido 3 design system, zero-animation rules, screen layouts, and conflict-free pagination vs. stylus/finger ergonomics.
5. [05-storage-and-sync-safety.md](specs/05-storage-and-sync-safety.md) — Android 11 SAF local folder access, third-party Drive sync coexistence, atomic saves, and conflict detection.
6. [06-testing-strategy.md](specs/06-testing-strategy.md) — Strict TDD, Cucumber-JVM BDD rules, synthetic scientific PDF corpus, MuPDF round-trip verification, and Compose UI tests.
7. [07-development-roadmap.md](specs/07-development-roadmap.md) — Phased delivery milestones from scaffold to on-device verification.
8. [08-rotation-stability-and-branding.md](specs/08-rotation-stability-and-branding.md) — Screen rotation state preservation and Kaleido 3 adaptive icon branding.
9. [09-column-flow-readability.md](specs/09-column-flow-readability.md) — Smart Column Flow mode handling two-column prose, single-column abstracts, and full-width tables/figures/images.
10. [10-directory-loading-optimization.md](specs/10-directory-loading-optimization.md) — Single-query `DocumentsContract` SAF projection, instant in-memory sorting, and stale-while-revalidate folder caching.
11. [11-domain-coverage-and-quality-gate.md](specs/11-domain-coverage-and-quality-gate.md) — Automated ≥ 95% `:domain` JaCoCo coverage quality gate across line, instruction, and branch metrics.

---

## License

Because MuPDF (`com.artifex.mupdf:fitz`) is licensed under the **GNU AGPL-3.0** (unless a commercial Artifex license is obtained), InkedPDF is intended for personal use or AGPL-3.0–compatible open-source distribution.
