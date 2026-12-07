# 02 — Architecture Specification

## 1. Architectural Style

InkedPDF runs entirely on-device as a single Android application structured using:
- **MVVM (Model–View–ViewModel)** in the presentation layer (Jetpack Compose + `StateFlow`).
- **Ports & Adapters (Hexagonal Architecture)** for the application core ("backend") and infrastructure integrations.

This guarantees that the core reading, coordinate math, two-column selection logic, cropping heuristics, and annotation workflows are **100% pure Kotlin**, fast to test on the JVM, and decoupled from both Android framework APIs and MuPDF native bindings.

```
┌──────────────────────────────────────────────────────────────────────┐
│                       :app (Presentation - MVVM)                     │
│  Jetpack Compose Screens  ──►  ViewModels (StateFlow<UiState>)       │
│  Compose Canvas Overlay   ◄──  UI Events / Tool State                │
└───────────────────────────────────┬──────────────────────────────────┘
                                    │ calls Inbound Ports (Use Cases)
                                    ▼
┌──────────────────────────────────────────────────────────────────────┐
│                     :domain (Pure Kotlin Core)                       │
│  Inbound Ports (Use Cases)  │  Entities & Value Objects              │
│  - OpenDocumentUseCase      │  - PdfPoint, PdfRect, Quad             │
│  - RenderPageUseCase        │  - HighlightAnnotation, InkAnnotation  │
│  - SelectTextUseCase        │  - PageTextLayout, ColumnBlock         │
│  - AddHighlightUseCase      │  - CropBox, ViewportTransform          │
│  - AddInkStrokeUseCase      │                                        │
│  - ComputeAutoCropUseCase   │  Outbound Ports (Interfaces)           │
│  - SaveDocumentUseCase      │  - PdfEnginePort                       │
│                             │  - DocumentStoragePort                 │
│                             │  - ReadingStatePort                    │
│                             │  - PreferencesPort                     │
└───────────────────────────────────┬──────────────────────────────────┘
                                    │ implemented by
                                    ▼
┌──────────────────────────────────────────────────────────────────────┐
│                   :adapters (Infrastructure Layer)                   │
│  MuPdfEngineAdapter     (MuPDF Fitz JNI, bitmap LRU cache, stext)    │
│  LocalStorageAdapter    (Android 11 SAF / Direct Local File)         │
│  RoomReadingStateAdapter(SQLite via Room + KSP)                      │
│  DataStorePrefsAdapter  (Jetpack DataStore Preferences)              │
└──────────────────────────────────────────────────────────────────────┘
```

## 2. Gradle Module Structure

A lean 3-module setup enforces strict dependency inversion at compile time without multi-module bloat:

| Module | Type | Allowed Dependencies | Responsibility |
| --- | --- | --- | --- |
| `:domain` | Pure Kotlin (`kotlin("jvm")`) | Kotlin stdlib, `kotlinx-coroutines-core` | Domain models, coordinate math, 2-column selection engine, crop calculation, undo/redo logic, inbound use cases, outbound port interfaces. **Zero Android imports.** |
| `:adapters` | Android Library (`com.android.library`) | `:domain`, MuPDF AAR/JNI, Room, DataStore, AndroidX DocumentFile | Concrete implementations of all outbound ports, native resource lifecycle management, atomic file writing, bitmap cache. |
| `:app` | Android Application (`com.android.application`) | `:domain`, `:adapters`, Jetpack Compose, Lifecycle/ViewModel, DI wiring | Compose UI screens, E-ink theme, `Canvas` overlay, `ViewModel`s, Activity/Navigation, DI composition root. |

## 3. Core Domain Model (`:domain`)

All spatial coordinates in `:domain` are strictly expressed in **PDF page space (unrotated or canonical display page points, top-left origin in logical domain coordinates mapped cleanly at the MuPDF boundary)**. Screen pixels never enter the domain layer.

### 3.1 Geometry & Coordinate Value Objects
- `PdfPoint(val x: Float, val y: Float)` — point in canonical page coordinate space (PDF points, `1 pt = 1/72 inch`).
- `PdfSize(val width: Float, val height: Float)` — page dimensions in points.
- `PdfRect(val left: Float, val top: Float, val right: Float, val bottom: Float)` — axis-aligned bounding box in page coordinates.
- `Quad(val ul: PdfPoint, val ur: PdfPoint, val ll: PdfPoint, val lr: PdfPoint)` — exact four-corner quadrilateral for PDF `/Highlight` `QuadPoints` (supports rotated or slightly skewed text).
- `CropBox(val rect: PdfRect, val isAutoDetected: Boolean)` — visible sub-rectangle of the page in page coordinates.
- `ViewportTransform` — pure deterministic math mapping `PdfPoint <-> ScreenPoint` given `pageSize`, `cropBox`, `zoomScale`, `panOffset`, and `viewportPx`.

### 3.2 Document & Layout Models
- `DocumentId(val value: String)` — stable identifier (URI or canonical path hash).
- `DocumentHandle(val id: DocumentId, val displayName: String, val pageCount: Int, val lastModifiedEpochMs: Long)`
- `PageNumber(val index: Int)` — zero-based page index value class.
- `TextChar(val char: Char, val quad: Quad, val bbox: PdfRect)`
- `TextLine(val text: String, val bbox: PdfRect, val chars: List<TextChar>)`
- `TextBlock(val id: Int, val bbox: PdfRect, val lines: List<TextLine>, val columnSpan: ColumnSpan)`
  - `enum class ColumnSpan { LEFT_COLUMN, RIGHT_COLUMN, FULL_WIDTH, UNKNOWN }`
- `PageTextLayout(val page: PageNumber, val pageSize: PdfSize, val blocks: List<TextBlock>)`

### 3.3 Annotation Models
- `AnnotationId(val value: String)` — maps to MuPDF annotation reference / index + stable session UUID.
- `HighlightColor` — enum of Kaleido 3–tuned presets (`YELLOW`, `GREEN`, `BLUE`, `PINK`, `ORANGE`) storing RGB float triples `(r, g, b)` written to PDF `/C`.
- `InkColor` — enum of high-contrast pen colors (`BLACK`, `RED`, `BLUE`, `GREEN`).
- `StrokeWidth` — preset widths in PDF points (`THIN = 1.2f`, `MEDIUM = 2.2f`, `THICK = 3.8f`).
- `HighlightAnnotation(val id: AnnotationId, val page: PageNumber, val quads: List<Quad>, val color: HighlightColor, val extractedText: String)`
- `InkPath(val points: List<PdfPoint>)`
- `InkAnnotation(val id: AnnotationId, val page: PageNumber, val paths: List<InkPath>, val color: InkColor, val strokeWidthPt: Float)`
- `PageAnnotation` — sealed interface uniting `HighlightAnnotation` and `InkAnnotation`.

### 3.4 Undo / Redo Command Model
- Pure domain `AnnotationHistory` managing reversible commands (`AddHighlight`, `DeleteHighlight`, `RecolorHighlight`, `AddInk`, `DeleteInk`) per open session.

## 4. Outbound Ports (`:domain`)

```kotlin
interface PdfEnginePort {
    suspend fun open(documentRef: DocumentRef): Result<OpenSession>
    suspend fun close(sessionId: SessionId)

    suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber): PageMetrics
    suspend fun renderPage(
        sessionId: SessionId,
        page: PageNumber,
        cropBox: CropBox?,
        targetWidthPx: Int,
        targetHeightPx: Int,
        renderAnnotations: Boolean = true
    ): RenderedPageBitmap // opaque wrapper holding width, height, and pixel buffer handle

    suspend fun extractPageText(sessionId: SessionId, page: PageNumber): PageTextLayout
    suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber): PdfRect?
    suspend fun getOutline(sessionId: SessionId): List<OutlineItem>

    suspend fun getAnnotations(sessionId: SessionId, page: PageNumber): List<PageAnnotation>
    suspend fun addHighlight(sessionId: SessionId, page: PageNumber, quads: List<Quad>, color: HighlightColor): HighlightAnnotation
    suspend fun updateHighlightColor(sessionId: SessionId, page: PageNumber, id: AnnotationId, color: HighlightColor)
    suspend fun addInk(sessionId: SessionId, page: PageNumber, paths: List<InkPath>, color: InkColor, strokeWidthPt: Float): InkAnnotation
    suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId)

    suspend fun saveIncremental(sessionId: SessionId, outputPath: String): Result<Unit>
    suspend fun saveFull(sessionId: SessionId, outputPath: String): Result<Unit>
}

interface DocumentStoragePort {
    suspend fun listRootFolders(): List<FolderEntry>
    suspend fun addRootFolder(uriOrPath: String): Result<FolderEntry>
    suspend fun removeRootFolder(folderId: String)
    suspend fun listEntries(folderRef: FolderRef): List<StorageEntry> // Folders + PDFs
    suspend fun prepareLocalFile(documentRef: DocumentRef): Result<LocalWorkingCopy>
    suspend fun commitSavedFile(documentRef: DocumentRef, modifiedTempFile: String, expectedLastModifiedMs: Long): CommitResult
}

interface ReadingStatePort {
    suspend fun getState(documentId: DocumentId): ReadingState?
    suspend fun upsertState(state: ReadingState) // lastPage, autoCropEnabled, zoomPreset, lastOpenedMs
    fun observeRecentDocuments(limit: Int): Flow<List<RecentDocument>>
}

interface PreferencesPort {
    fun observeSettings(): Flow<AppSettings>
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings)
}
```

## 5. Presentation Layer (MVVM in `:app`)

- **Unidirectional Data Flow (UDF):** Each screen has one `ViewModel` exposing `val uiState: StateFlow<XxxUiState>` and accepting typed `fun onEvent(event: XxxEvent)`.
- **Screens & ViewModels:**
  - `LibraryScreen` + `LibraryViewModel` — root folders, subfolder traversal, recent papers, sorting.
  - `ReaderScreen` + `ReaderViewModel` — active page bitmap, active tool (`HIGHLIGHT`, `DRAW`, `ERASE`, `NAVIGATE`), active color/stroke, live in-progress highlight/ink overlay, crop toggle, zoom state, save/dirty indicator, undo/redo availability, outline & annotations drawer.
  - `SettingsScreen` + `SettingsViewModel` — default auto-crop behavior, hardware key mapping, default tool, Kaleido 3 highlight opacity tuning.
- **No business logic in Composables:** Composables convert touch/stylus pointer coordinates into `ScreenPoint`, send them to the `ViewModel` (or lightweight gesture controller backed by `ViewportTransform`), and render immutable state.

## 6. Memory & Threading Strategy (4 GB RAM Android 11)

Because the Bigme InkNote Color Lite has **4 GB RAM** shared across Android 11 and background sync services, bitmap memory must be strictly controlled:

1. **Single-threaded MuPDF serialization:** MuPDF's `Document` / `Page` native context is **not thread-safe** for concurrent access on the same document handle. `MuPdfEngineAdapter` must serialize native document calls through a dedicated single-thread `CoroutineDispatcher` (e.g., `Executors.newSingleThreadExecutor().asCoroutineDispatcher()`).
2. **Bounded Bitmap LRU Cache:**
   - Cache at most **3 full-screen page bitmaps** at standard fit-to-screen resolution: `page - 1`, `page`, `page + 1` (pre-fetching `page + 1` and `page - 1` at lower priority after the current page finishes rendering).
   - Hard cap cache budget at **~48–64 MB** (using `RGB_565` or `ARGB_8888`; prefer `ARGB_8888` for clean Kaleido 3 color highlights, with a 10.3" page bitmap ~`1404 x 1872 x 4 ≈ 10.5 MB`, so 3 pages ≈ `31.5 MB`).
   - When zoomed (`scale > 1.25f`), render only the **visible viewport region** (clipped tile at screen resolution) rather than allocating a giant `4x` full-page bitmap.
   - Evict and clear cache on `onTrimMemory` / document close.
3. **Overlay Rendering Split:**
   - While the user is actively dragging a highlight or drawing ink strokes, draw the in-progress geometry in a Compose `Canvas` overlay (zero MuPDF re-render).
   - Commit the annotation to MuPDF when the gesture ends, then update/re-render only the current page bitmap asynchronously if needed (or keep committed annotations rendered cleanly by MuPDF on next render while showing instant vector preview).

## 7. Technology Stack & Dependencies

- **Kotlin:** Latest 2.x (K2 compiler)
- **AGP / Gradle:** Latest stable Android Gradle Plugin with Gradle Version Catalog (`gradle/libs.versions.toml`)
- **UI:** Jetpack Compose BOM + minimal Material 3 primitives (custom E-ink theme overriding ripples/animations/shapes)
- **DI:** Koin (lightweight, fast K2 builds, minimal binary overhead) or manual constructor DI; Hilt is an optional alternative if preferred
- **PDF Engine:** MuPDF Android library (`com.artifex.mupdf:fitz` / official MuPDF Android JNI build)
- **Persistence:** Room + KSP (reading state & recent documents), Jetpack DataStore (user preferences)
- **Android SDK:** `minSdk = 30` (Android 11), `compileSdk = 35`, `targetSdk = 35`
- **Manifest Permissions:** Strictly **no `INTERNET` permission**.
