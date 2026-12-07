# InkedPDF

A lightweight, privacy-first Android PDF reader and annotation tool built specifically for reading and marking up scientific papers on **Kaleido 3 color E-ink tablets**—starting with the **Bigme InkNote Color Lite**.

## Key Goals

- **100% On-Device & Private:** Zero cloud backend, zero telemetry, zero Google Drive SDK/OAuth. Works directly with local folders synced by your preferred third-party Google Drive sync app.
- **Built for Kaleido 3 E-Ink:** Zero animations, no Material ripples or scroll inertia, high-contrast black-and-white chrome, paginated navigation, and highlight/ink palettes tuned for Kaleido 3 color reproduction.
- **Scientific Paper Ergonomics:** Column-aware text selection for two-column layouts (including full-width and column-width tables/figures), optional auto margin cropping with an instant per-document disable toggle, and non-conflicting pagination controls.
- **Portable Standard Annotations:** Highlights (`/Highlight` with `QuadPoints`) and freehand drawings (`/Ink` with `InkList`) are embedded directly into the PDF in PDF page coordinates, ensuring pixel-accurate rendering across zoom levels, cropping, Linux PDF viewers, and macOS Preview/Zotero.
- **Clean, Modern Architecture:** Strict **MVVM** (Jetpack Compose) on the presentation layer and **Ports & Adapters (Hexagonal Architecture)** in pure Kotlin for the core domain and adapters, powered by **MuPDF**.

## Target Hardware Profile

| Attribute | Target Specification |
| --- | --- |
| **Device** | Bigme InkNote Color Lite (`INKNOTE_COLOR_L_R_6.6.2`) |
| **Display** | Kaleido 3 Color E-Ink |
| **CPU** | Octa-core 2.3 GHz |
| **RAM / Storage** | 4 GB RAM / 64 GB Storage |
| **OS** | Android 11 (API 30) |
| **Input** | Active Stylus + Capacitive Touch + Hardware Keys |

## Tech Stack

- **Language:** Kotlin 2.x (K2 compiler) + Coroutines / Flow
- **UI Framework:** Jetpack Compose (custom E-ink theme, zero-animation chrome, Compose `Canvas` annotation overlay)
- **Architecture:** MVVM (`:app`) + Ports & Adapters (`:domain` pure Kotlin, `:adapters` Android/MuPDF/Room)
- **PDF Engine:** MuPDF (Fitz JNI) for rendering, structured text (`stext`), and embedded `/Highlight` & `/Ink` annotations
- **Local State:** Room (reading progress, per-document crop settings, folder bookmarks)

## Specifications

All architectural, functional, UX, and testing specifications live in [`specs/`](specs/):

1. [01-product-requirements.md](specs/01-product-requirements.md) — Goals, target device constraints, user workflows, and non-goals.
2. [02-architecture.md](specs/02-architecture.md) — MVVM + Ports & Adapters module boundaries, domain model, port contracts, and 4 GB RAM memory strategy.
3. [03-pdf-engine-and-annotations.md](specs/03-pdf-engine-and-annotations.md) — MuPDF integration, coordinate transforms, embedded `/Highlight` & `/Ink` format, two-column selection rules, and auto margin cropping.
4. [04-ui-ux-and-eink-design.md](specs/04-ui-ux-and-eink-design.md) — Kaleido 3 design system, zero-animation rules, screen layouts, and conflict-free pagination vs. stylus/finger annotation ergonomics.
5. [05-storage-and-sync-safety.md](specs/05-storage-and-sync-safety.md) — Android 11 local folder access, third-party Drive sync coexistence, atomic saves, and conflict detection.
6. [06-testing-strategy.md](specs/06-testing-strategy.md) — Unit tests, two-column scientific PDF test corpus, MuPDF round-trip verification, Compose UI tests, and cross-viewer QA.
7. [07-development-roadmap.md](specs/07-development-roadmap.md) — Phased delivery milestones from scaffold to on-device polish.
8. [08-rotation-stability-and-branding.md](specs/08-rotation-stability-and-branding.md) — Screen rotation stability fix and Kaleido 3–friendly app logo & adaptive icon branding.
9. [09-column-flow-readability.md](specs/09-column-flow-readability.md) — Smart Column Flow mode handling two-column prose, single-column abstracts, and full-width tables/figures/images.
10. [10-directory-loading-optimization.md](specs/10-directory-loading-optimization.md) — Single-query `DocumentsContract` SAF projection, instant in-memory sorting, and stale-while-revalidate folder caching.

## Development & Testing Quickstart

> **Status:** Implemented (Specs 01–07 complete) and verified on JVM + Android 11 (`bigme_inknote_api30`) emulator.

- **Pure JVM Unit & Cucumber-JVM Acceptance Tests (on Linux laptop):**
  ```bash
  ./gradlew :domain:test :adapters:testDebugUnitTest :app:testDebugUnitTest
  ```
- **Build Debug APK:**
  ```bash
  ./gradlew :app:assembleDebug
  ```
- **Android 11 Emulator / Bigme Device Instrumented Tests (MuPDF round-trip & Compose UI):**
  ```bash
  emulator -avd bigme_inknote_api30 &
  ./gradlew connectedDebugAndroidTest
  ./gradlew :app:installDebug
  ```
- **On the Bigme InkNote Color Lite:**
  - Install `app/build/outputs/apk/debug/app-debug.apk` via `adb` (`./gradlew :app:installDebug`) or by copying the APK to your synced folder / USB storage.
  - Use `scrcpy` and `adb logcat -s AndroidRuntime:E` when connected via ADB.
- **Cross-platform PDF verification:**
  - Open annotated PDFs synced back through Drive on Linux (Okular / Evince / Zathura / Zotero) and macOS (Preview / Zotero) to verify highlight placement and vector ink fidelity.

See [specs/06-testing-strategy.md](specs/06-testing-strategy.md) for the full test matrix and environment setup guide.

## License Note

Because MuPDF is distributed under the **AGPL-3.0** license (unless a commercial Artifex license is obtained), InkedPDF assumes personal use or AGPL-compatible open-source distribution.
