# 11 — Domain Test Coverage & Automated Quality Gate Specification

## 1. Problem Statement & Baseline

Following the enablement of JaCoCo on the pure-Kotlin `:domain` module, the baseline coverage measured by `./gradlew :domain:test :domain:jacocoTestReport` is:

| Metric | Covered / Total | Baseline Coverage |
| --- | --- | --- |
| **Line** | `665 / 1,006` | **66.1%** |
| **Instruction** | `4,484 / 7,567` | **59.3%** |
| **Branch** | `257 / 414` | **62.1%** |

### Root Causes of the Coverage Gap

1. **Untested Use Cases in `:domain` (0% direct coverage):** Six of the eight domain use cases are currently exercised only indirectly via `:app` ViewModel tests rather than direct `:domain` tests:
   - `ManageAnnotationsUseCase` (`0 / 88` lines, `0 / 726` instructions, `0 / 24` branches)
   - `ComputeAutoCropUseCase` (`0 / 15` lines, `0 / 2` branches)
   - `RenderPageUseCase` (`0 / 14` lines)
   - `SelectTextUseCase` (`0 / 13` lines)
   - `LibraryUseCase` (`0 / 11` lines, `0 / 4` branches)
   - `ComputeReadingPanelsUseCase` (`0 / 11` lines, `0 / 4` branches)
   - Additionally, `OpenDocumentUseCase` (`68.6%` line / `50.0%` branch) and `SaveDocumentUseCase` (`87.0%` line / `50.0%` branch) leave error, clamping, and conflict-recovery branches untested.
2. **Domain Model & History Gaps:**
   - `AnnotationHistory` (`61.1%` line / `40.6%` branch) misses undo/redo stack capping, empty stack guards, redo invalidation, and ink/recolor command paths.
   - `PdfRect` (`45.0%` branch), `Quad` (`45.5%` line), `ViewportTransform` (`77.3%` line / `50.0%` branch), and `PageNumber` (`33.3%` line / `50.0%` branch) miss geometric edge-case branches.
   - Value types, enums, and DTOs (`InkColor`, `StrokeWidth`, `ToolMode`, `SortOrder`, `AppSettings`, `OutlineItem`, `PageMetrics`, `FolderEntry`, `FolderRef`, `RecentDocument`, `StorageEntry`, `InkAnnotation`, `AnnotationCommand.*`, `DocumentId`, `SessionId`, `AnnotationId`) have `0%` direct coverage in `:domain`.
3. **Engine Branch Gaps:**
   - `TextSelectionEngine` (`73.9%` line / `56.9%` branch)
   - `AutoCropCalculator` (`86.1%` line / `75.0%` branch)
   - `PageLayoutAnalyzer` (`98.4%` line / `82.7%` branch)
   - `ReadingPanelPlanner` (`97.2%` line / `78.6%` branch)
   - `StrokeSimplifier` (`96.0%` line / `90.0%` branch)
4. **Port Default-Argument Stubs:**
   - `PdfEnginePort$DefaultImpls`, `DocumentStoragePort$DefaultImpls`, and `ReadingStatePort$DefaultImpls` (`0%` line) are never invoked via their default-parameter overloads in `:domain` tests.

---

## 2. Coverage Targets & Automated Quality Gate

### 2.1 Mandatory Thresholds

The `:domain` module MUST meet or exceed **95.0%** on every coverage dimension, with **100%** as the target wherever reachable in Kotlin `2.2.21` bytecode:

| Metric | Mandatory Gate (Build Fails Below) | Stretch Goal |
| --- | --- | --- |
| **Line Coverage** | **≥ 95.0%** | **100%** |
| **Instruction Coverage** | **≥ 95.0%** | **100%** |
| **Branch Coverage** | **≥ 95.0%** | **100%** |

### 2.2 Gradle Enforcement (`domain/build.gradle.kts`)

1. Pin JaCoCo to a Kotlin `2.2`–compatible release (`jacoco { toolVersion = "0.8.13" }` or latest compatible with Gradle `8.13` / JDK 17) so compiler-generated Kotlin synthetic bytecode is filtered accurately.
2. Configure `tasks.jacocoTestCoverageVerification` with three explicit `LINE`, `INSTRUCTION`, and `BRANCH` minimum ratio rules (`minimum = "0.95".toBigDecimal()`).
3. Wire `tasks.check { dependsOn(tasks.jacocoTestCoverageVerification) }` so `./gradlew :domain:check` automatically enforces the 95% gate on every local run and CI build.
4. **Strict Anti-Gaming Rule:** No production classes, engines, use cases, models, or ports in `:domain` may be excluded from JaCoCo verification to inflate percentages.

---

## 3. Package-by-Package Test Plan (Strict TDD)

All new tests MUST follow `specs/06-testing-strategy.md` (pure JVM JUnit 4 + `kotlinx-coroutines-test` + Cucumber-JVM `.feature` scenarios, zero Android framework dependencies).

### 3.1 `com.inkedpdf.domain.usecase` (Target: 100% Line / Instruction / Branch)

- **`ManageAnnotationsUseCaseTest`**
  - Add, recolor, and delete `/Highlight` annotations; add and delete `/Ink` annotations.
  - Undo and redo for all 5 `AnnotationCommand` variants (`AddHighlight`, `DeleteHighlight`, `RecolorHighlight`, `AddInk`, `DeleteInk`).
  - No-op behavior when calling `undo()` or `redo()` on empty stacks.
  - Redo stack invalidation when a new mutation is pushed after an undo.
  - Dirty flag transitions and propagation of engine failures.
- **`OpenDocumentUseCaseTest`**
  - Fresh document open with no prior `ReadingState`.
  - Restoration of persisted `ReadingState` (page index, auto-crop toggle, column flow toggle).
  - Out-of-bounds saved page index clamping (`< 0` and `>= pageCount`).
  - Outline extraction and error propagation when storage or engine fails to open.
- **`SaveDocumentUseCaseTest`**
  - Clean save updating persisted timestamp/metadata and clearing dirty state.
  - External modification conflict (`CommitResult.ConflictDetected`) and recovery / save-as-copy / force-overwrite paths.
  - Storage or MuPDF serialization failure (`CommitResult.Failure`) preserving dirty state.
- **`LibraryUseCaseTest`**
  - Listing subfolders and PDFs under both `SortOrder.NAME_ASC` and `SortOrder.MODIFIED_DESC`.
  - Adding, listing, and removing pinned `FolderRef` bookmarks.
  - Fetching recent documents and handling empty directories cleanly.
- **`ComputeAutoCropUseCaseTest`**
  - Auto-crop enabled vs. disabled bypass (returns full page rect when disabled).
  - Blank / degenerate page content fallback to full page rect.
- **`ComputeReadingPanelsUseCaseTest`**
  - Column flow enabled vs. disabled (single full-page panel when disabled).
  - Mixed scientific page with single-column abstract, two-column body, and full-width figure/table.
  - Empty / image-only page fallback.
- **`RenderPageUseCaseTest`**
  - Full-page, auto-cropped, and column-panel viewport rendering delegation with exact DPI/scale pass-through.
- **`SelectTextUseCaseTest`**
  - Column-aware selection delegation returning expected `Quad` list, plus empty selection when dragging outside text bounds.

### 3.2 `com.inkedpdf.domain.engine` (Target: 98%–100% Line / Instruction / Branch)

- **`TextSelectionEngineTest` (expand existing suite)**
  - Reversed drag direction (bottom-right to top-left and right-to-left on same line).
  - Empty/blank page with zero text blocks or empty lines.
  - Tap/drag outside all text blocks (no hit).
  - Single-character selection and multi-line selection within one column.
  - Cross-column drag clamping to the starting column vs. full-width abstract/caption blocks.
- **`AutoCropCalculatorTest` (expand existing suite)**
  - Empty content rect, zero-width/zero-height rect, and inverted coordinates.
  - Margin padding clamping against `(0, 0, pageWidth, pageHeight)`.
  - Degenerate tiny-content guard returning full page bounds.
- **`PageLayoutAnalyzerTest` (expand existing suite)**
  - Empty block list and single-column-only pages.
  - Tie-breaking branches in `thenBy` comparators (identical `top` / `left` coordinates).
  - Boundary widths between column-width and full-width figures/tables.
- **`ReadingPanelPlannerTest` (expand existing suite)**
  - Zero-height bands, single-column fallback, panel overlap clamp, and bottom-of-column boundary clamping.
- **`StrokeSimplifierTest` (expand existing suite)**
  - Input lists of size `0`, `1`, and `2`; strictly collinear points; `epsilon <= 0`; duplicate consecutive points.

### 3.3 `com.inkedpdf.domain.model` & `com.inkedpdf.domain.port` (Target: 98%–100% Line / Instruction / Branch)

- **`AnnotationHistoryTest`**
  - Push, undo, redo, clear, `canUndo`, `canRedo`, redo-stack truncation on push, max-capacity eviction, and all 5 `AnnotationCommand` sealed subtypes.
- **`DomainModelsAndGeometryTest`**
  - `PdfRect`: width, height, empty/degenerate checks, intersection, union, contains, normalization/clamping branches.
  - `Quad`: construction, bounding box calculation, equality/copy.
  - `ViewportTransform`: screen ↔ PDF coordinate round-trips, pan/zoom offsets, zero-scale / degenerate guard branches.
  - `PageNumber`: valid `0..N` construction and negative-index validation failure branch.
  - Enums & data/value models: `HighlightColor`, `InkColor`, `StrokeWidth`, `ToolMode`, `SortOrder`, `AppSettings`, `OutlineItem`, `PageMetrics`, `FolderEntry`, `FolderRef`, `RecentDocument`, `StorageEntry.Folder`, `StorageEntry.PdfFile`, `InkAnnotation`, `DocumentId`, `SessionId`, `AnnotationId`, `CommitResult.*`.
- **`PortDefaultImplsTest`**
  - Exercise default-parameter overloads on lightweight fake implementations of `PdfEnginePort`, `DocumentStoragePort`, and `ReadingStatePort` so `$DefaultImpls` stubs are genuinely covered.

---

## 4. Cucumber-JVM Acceptance Scenarios

Add `domain/src/test/resources/features/spec_11_domain_coverage.feature` with step definitions verifying key multi-step domain flows end-to-end:

1. **Full Annotation & Undo/Redo Lifecycle:** Adding a highlight, recoloring it, adding an ink stroke, undoing all three operations, redoing two of them, and deleting an annotation through `ManageAnnotationsUseCase`.
2. **Save Conflict & Recovery Flow:** Detecting an external modification (`ConflictDetected`), preserving dirty state, and completing a recovery save through `SaveDocumentUseCase`.
3. **Mixed Scientific Layout Orchestration:** Computing auto-crop bounds and Smart Column Flow reading panels via `ComputeAutoCropUseCase` and `ComputeReadingPanelsUseCase` on a page containing an abstract, two-column body, and full-width figure.

---

## 5. Verification & Documentation Updates

1. Run the full JVM verification & coverage gate:
   ```bash
   ./gradlew :domain:check :domain:jacocoTestReport :adapters:testDebugUnitTest :app:testDebugUnitTest
   ```
2. Parse `domain/build/reports/jacoco/test/jacocoTestReport.xml` and confirm:
   - `LINE >= 95.0%`
   - `INSTRUCTION >= 95.0%`
   - `BRANCH >= 95.0%`
3. Update `README.md`:
   - Refresh the **Domain Line Coverage** badge, **Tests** badge, and **Testing & Coverage** tables with the newly verified numbers.
   - Add `11-domain-coverage-and-quality-gate.md` to the **Specifications** section.
