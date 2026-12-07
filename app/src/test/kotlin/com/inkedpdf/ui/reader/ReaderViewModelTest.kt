package com.inkedpdf.ui.reader

import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.*
import com.inkedpdf.domain.usecase.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `page navigation clamps safely to zero and last page without overshooting`() = runTest {
        val vm = createViewModel(pageCount = 3)
        vm.open(DocumentRef(DocumentId("d1"), "/tmp/a.pdf", "a.pdf", false))
        advanceUntilIdle()

        assertEquals(0, vm.uiState.value.currentPageIndex)
        vm.prevPage()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.currentPageIndex)

        vm.nextPage()
        vm.nextPage()
        vm.nextPage() // past end
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.currentPageIndex)
    }

    @Test
    fun `one-tap auto-crop toggle updates state and persists per document in ReadingStatePort`() = runTest {
        val readingStatePort = InMemoryReadingStatePort()
        val vm = createViewModel(pageCount = 4, readingStatePort = readingStatePort)
        vm.open(DocumentRef(DocumentId("d1"), "/tmp/a.pdf", "a.pdf", false))
        advanceUntilIdle()

        assertTrue(vm.uiState.value.autoCropEnabled)
        vm.toggleAutoCrop()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.autoCropEnabled)
        assertEquals(false, readingStatePort.getState(DocumentId("d1"))?.autoCropEnabled)
    }

    @Test
    fun `adding ink marks dirty, undo reverts it, and save clears dirty flag`() = runTest {
        val vm = createViewModel(pageCount = 2)
        vm.open(DocumentRef(DocumentId("d1"), "/tmp/a.pdf", "a.pdf", false))
        advanceUntilIdle()

        vm.setViewportSize(1404, 1872)
        advanceUntilIdle()

        vm.commitInkScreenStroke(listOf(ScreenPoint(100f, 100f), ScreenPoint(200f, 150f)))
        runCurrent()
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        assertTrue(vm.uiState.value.canUndo)
        assertEquals(1, vm.uiState.value.pageAnnotations.size)

        vm.undo()
        runCurrent()
        assertFalse(vm.uiState.value.canUndo)
        assertTrue(vm.uiState.value.canRedo)
        assertEquals(0, vm.uiState.value.pageAnnotations.size)

        vm.redo()
        runCurrent()
        assertEquals(1, vm.uiState.value.pageAnnotations.size)

        vm.saveNow()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasUnsavedChanges)
    }

    @Test
    fun `re-opening the same document without forceReload is idempotent and preserves session state`() = runTest {
        val docRef = DocumentRef(DocumentId("d1"), "/tmp/a.pdf", "a.pdf", false)
        val vm = createViewModel(pageCount = 5)
        vm.open(docRef)
        advanceUntilIdle()

        vm.setViewportSize(1860, 2480)
        vm.nextPage()
        vm.nextPage()
        advanceUntilIdle()
        vm.commitInkScreenStroke(listOf(ScreenPoint(100f, 100f), ScreenPoint(220f, 160f)))
        runCurrent()

        assertEquals(2, vm.uiState.value.currentPageIndex)
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        assertTrue(vm.uiState.value.canUndo)

        // Simulate Activity config change calling open() again with the same intent DocumentRef
        vm.open(docRef, forceReload = false)
        runCurrent()

        assertEquals(2, vm.uiState.value.currentPageIndex)
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        assertTrue(vm.uiState.value.canUndo)
        assertEquals(1, vm.uiState.value.pageAnnotations.size)

        // Explicit forceReload resets the session
        vm.open(docRef, forceReload = true)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasUnsavedChanges)
        assertFalse(vm.uiState.value.canUndo)
    }

    @Test
    fun `viewport rotation from portrait to landscape clears previews and preserves page, crop, and annotations`() = runTest {
        val vm = createViewModel(pageCount = 4)
        vm.open(DocumentRef(DocumentId("d1"), "/tmp/a.pdf", "a.pdf", false))
        advanceUntilIdle()

        vm.setViewportSize(1860, 2480)
        vm.nextPage()
        vm.toggleAutoCrop()
        advanceUntilIdle()
        vm.commitInkScreenStroke(listOf(ScreenPoint(120f, 120f), ScreenPoint(200f, 180f)))
        runCurrent()
        vm.updateInkPreview(listOf(ScreenPoint(300f, 300f), ScreenPoint(350f, 340f)))

        assertEquals(1, vm.uiState.value.currentPageIndex)
        assertFalse(vm.uiState.value.autoCropEnabled)
        assertEquals(2, vm.uiState.value.previewInkPoints.size)

        // Rotate to landscape
        vm.setViewportSize(2480, 1860)
        runCurrent()

        assertEquals(1, vm.uiState.value.currentPageIndex)
        assertFalse(vm.uiState.value.autoCropEnabled)
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        assertEquals(1, vm.uiState.value.pageAnnotations.size)
        assertTrue("Transient preview must clear on rotation", vm.uiState.value.previewInkPoints.isEmpty())
        assertEquals(2480f, vm.uiState.value.viewportTransform?.viewportWidthPx ?: 0f, 0.1f)
        assertEquals(1860f, vm.uiState.value.viewportTransform?.viewportHeightPx ?: 0f, 0.1f)
    }

    private fun createViewModel(
        pageCount: Int,
        readingStatePort: InMemoryReadingStatePort = InMemoryReadingStatePort(),
    ): ReaderViewModel {
        val storage = FakeStoragePort()
        val pdfEngine = FakePdfEnginePort(pageCount)
        val prefs = FakePreferencesPort()
        return ReaderViewModel(
            openDocumentUseCase = OpenDocumentUseCase(storage, pdfEngine, readingStatePort, prefs),
            renderPageUseCase = RenderPageUseCase(pdfEngine),
            selectTextUseCase = SelectTextUseCase(pdfEngine),
            manageAnnotationsUseCase = ManageAnnotationsUseCase(pdfEngine),
            computeAutoCropUseCase = ComputeAutoCropUseCase(pdfEngine),
            saveDocumentUseCase = SaveDocumentUseCase(pdfEngine, storage),
            preferencesPort = prefs,
        )
    }

    private class InMemoryReadingStatePort : ReadingStatePort {
        private val map = mutableMapOf<String, ReadingState>()
        override suspend fun getState(documentId: DocumentId) = map[documentId.value]
        override suspend fun upsertState(state: ReadingState) { map[state.documentId.value] = state }
        override fun observeRecentDocuments(limit: Int): Flow<List<RecentDocument>> = MutableStateFlow(emptyList())
    }

    private class FakePreferencesPort : PreferencesPort {
        private val flow = MutableStateFlow(AppSettings())
        override fun observeSettings(): Flow<AppSettings> = flow
        override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
            flow.value = transform(flow.value)
        }
    }

    private class FakeStoragePort : DocumentStoragePort {
        override fun observeRootFolders(): Flow<List<FolderEntry>> = MutableStateFlow(emptyList())
        override suspend fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean) = error("unused")
        override suspend fun removeRootFolder(folderId: String) = Unit
        override suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder) = emptyList<StorageEntry>()
        override suspend fun prepareLocalFile(documentRef: DocumentRef) =
            Result.success(LocalWorkingCopy(documentRef.uriOrPath, 1000L, 500L))
        override fun createStagingOutputPath(documentId: DocumentId) = "/tmp/staging.pdf"
        override suspend fun commitSavedFile(
            documentRef: DocumentRef,
            modifiedTempFile: String,
            expectedLastModifiedMs: Long,
            expectedSizeBytes: Long,
            resolution: ConflictResolution?,
        ) = CommitResult.Success(documentRef.uriOrPath, 2000L, 600L)
    }

    private class FakePdfEnginePort(private val pages: Int) : PdfEnginePort {
        private val annotationsByPage = mutableMapOf<Int, MutableList<PageAnnotation>>()
        private var seq = 0

        override suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy) = Result.success(
            OpenSession(
                sessionId = SessionId("s1"),
                handle = DocumentHandle(documentRef.id, documentRef.displayName, pages, 1000L),
                localWorkingPath = workingCopy.localPath,
                sourceLastModifiedEpochMs = 1000L,
                sourceSizeBytes = 500L,
            ),
        )
        override suspend fun close(sessionId: SessionId) = Unit
        override suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber) =
            PageMetrics(page, PdfSize(612f, 792f))
        override suspend fun renderPage(
            sessionId: SessionId,
            page: PageNumber,
            cropBox: CropBox?,
            targetWidthPx: Int,
            targetHeightPx: Int,
            clipNormalized: PdfRect?,
            renderAnnotations: Boolean,
        ): RenderedPageBitmap = object : RenderedPageBitmap {
            override val widthPx: Int = targetWidthPx
            override val heightPx: Int = targetHeightPx
            override val nativeHandle: Any = Unit
        }
        override suspend fun extractPageText(sessionId: SessionId, page: PageNumber) =
            PageTextLayout(page, PdfSize(612f, 792f), emptyList())
        override suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber) =
            PdfRect(54f, 60f, 558f, 732f)
        override suspend fun getOutline(sessionId: SessionId) = emptyList<OutlineItem>()
        override suspend fun getAnnotations(sessionId: SessionId, page: PageNumber) =
            annotationsByPage[page.index].orEmpty().toList()
        override suspend fun addHighlight(sessionId: SessionId, page: PageNumber, quads: List<Quad>, color: HighlightColor, extractedText: String, opacity: Float): HighlightAnnotation {
            val ann = HighlightAnnotation(AnnotationId("h${++seq}"), page, quads, color, extractedText)
            annotationsByPage.getOrPut(page.index) { mutableListOf() }.add(ann)
            return ann
        }
        override suspend fun updateHighlightColor(sessionId: SessionId, page: PageNumber, id: AnnotationId, color: HighlightColor, opacity: Float) = Unit
        override suspend fun addInk(sessionId: SessionId, page: PageNumber, paths: List<InkPath>, color: InkColor, strokeWidthPt: Float): InkAnnotation {
            val ann = InkAnnotation(AnnotationId("i${++seq}"), page, paths, color, strokeWidthPt)
            annotationsByPage.getOrPut(page.index) { mutableListOf() }.add(ann)
            return ann
        }
        override suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId) {
            annotationsByPage[page.index]?.removeAll { it.id == id }
        }
        override suspend fun saveIncremental(sessionId: SessionId, outputPath: String) = Result.success(Unit)
        override suspend fun saveFull(sessionId: SessionId, outputPath: String) = Result.success(Unit)
        override suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int) = true
    }
}
