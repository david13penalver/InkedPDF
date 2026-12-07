package com.inkedpdf.cucumber

import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.*
import com.inkedpdf.domain.usecase.*
import com.inkedpdf.ui.reader.ReaderViewModel
import io.cucumber.java.After
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class RotationEdgeCaseSteps {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var vm: ReaderViewModel
    private lateinit var docRef: DocumentRef

    @Before
    fun setUpMain() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDownMain() {
        Dispatchers.resetMain()
    }

    @Given("an open reader session on page index {int} of a {int}-page paper in portrait {int} by {int}")
    fun openSessionAtPage(pageIdx: Int, totalPages: Int, w: Int, h: Int) {
        docRef = DocumentRef(DocumentId("rot-doc"), "/tmp/rot.pdf", "rot.pdf", isSafUri = false)
        vm = buildVm(totalPages)
        vm.open(docRef)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.setViewportSize(w, h)
        vm.jumpToPage(pageIdx)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @Given("an unsaved ink annotation and an active ink preview stroke")
    fun addUnsavedInkAndPreview() {
        vm.commitInkScreenStroke(listOf(ScreenPoint(100f, 100f), ScreenPoint(220f, 180f)))
        vm.updateInkPreview(listOf(ScreenPoint(300f, 300f), ScreenPoint(340f, 350f)))
        testDispatcher.scheduler.runCurrent()
    }

    @When("the viewport rotates to landscape {int} by {int}")
    fun rotateViewport(w: Int, h: Int) {
        vm.setViewportSize(w, h)
        testDispatcher.scheduler.runCurrent()
    }

    @When("the same document reference is passed to open without forceReload")
    fun reopenSameDoc() {
        vm.open(docRef, forceReload = false)
        testDispatcher.scheduler.runCurrent()
    }

    @Then("the active page index remains {int}")
    fun verifyPageIndex(expected: Int) {
        assertEquals(expected, vm.uiState.value.currentPageIndex)
    }

    @Then("the ink annotation count on the page remains {int}")
    fun verifyInkCount(expected: Int) {
        assertEquals(expected, vm.uiState.value.pageAnnotations.size)
    }

    @Then("unsaved changes and undo availability remain true")
    fun verifyDirtyAndUndo() {
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        assertTrue(vm.uiState.value.canUndo)
    }

    @Then("the transient ink preview is cleared")
    fun verifyPreviewCleared() {
        assertTrue(vm.uiState.value.previewInkPoints.isEmpty())
    }

    @Then("the viewport transform width is {int} and height is {int}")
    fun verifyTransformSize(w: Int, h: Int) {
        assertEquals(w.toFloat(), vm.uiState.value.viewportTransform?.viewportWidthPx ?: 0f, 0.1f)
        assertEquals(h.toFloat(), vm.uiState.value.viewportTransform?.viewportHeightPx ?: 0f, 0.1f)
    }

    private fun buildVm(pages: Int): ReaderViewModel {
        val storage = object : DocumentStoragePort {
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
        val engine = object : PdfEnginePort {
            private val anns = mutableMapOf<Int, MutableList<PageAnnotation>>()
            private var seq = 0
            override suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy) = Result.success(
                OpenSession(SessionId("s1"), DocumentHandle(documentRef.id, documentRef.displayName, pages, 1000L), workingCopy.localPath, 1000L, 500L),
            )
            override suspend fun close(sessionId: SessionId) = Unit
            override suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber) = PageMetrics(page, PdfSize(612f, 792f))
            override suspend fun renderPage(sessionId: SessionId, page: PageNumber, cropBox: CropBox?, targetWidthPx: Int, targetHeightPx: Int, clipNormalized: PdfRect?, renderAnnotations: Boolean) =
                object : RenderedPageBitmap {
                    override val widthPx = targetWidthPx
                    override val heightPx = targetHeightPx
                    override val nativeHandle: Any = Unit
                }
            override suspend fun extractPageText(sessionId: SessionId, page: PageNumber) = PageTextLayout(page, PdfSize(612f, 792f), emptyList())
            override suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber) = PdfRect(54f, 60f, 558f, 732f)
            override suspend fun getOutline(sessionId: SessionId) = emptyList<OutlineItem>()
            override suspend fun getAnnotations(sessionId: SessionId, page: PageNumber) = anns[page.index].orEmpty().toList()
            override suspend fun addHighlight(sessionId: SessionId, page: PageNumber, quads: List<Quad>, color: HighlightColor, extractedText: String, opacity: Float) = error("unused")
            override suspend fun updateHighlightColor(sessionId: SessionId, page: PageNumber, id: AnnotationId, color: HighlightColor, opacity: Float) = Unit
            override suspend fun addInk(sessionId: SessionId, page: PageNumber, paths: List<InkPath>, color: InkColor, strokeWidthPt: Float): InkAnnotation {
                val ink = InkAnnotation(AnnotationId("i${++seq}"), page, paths, color, strokeWidthPt)
                anns.getOrPut(page.index) { mutableListOf() }.add(ink)
                return ink
            }
            override suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId) {
                anns[page.index]?.removeAll { it.id == id }
            }
            override suspend fun saveIncremental(sessionId: SessionId, outputPath: String) = Result.success(Unit)
            override suspend fun saveFull(sessionId: SessionId, outputPath: String) = Result.success(Unit)
            override suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int) = true
        }
        val readingState = object : ReadingStatePort {
            private val map = mutableMapOf<String, ReadingState>()
            override suspend fun getState(documentId: DocumentId) = map[documentId.value]
            override suspend fun upsertState(state: ReadingState) { map[state.documentId.value] = state }
            override fun observeRecentDocuments(limit: Int): Flow<List<RecentDocument>> = MutableStateFlow(emptyList())
        }
        val prefs = object : PreferencesPort {
            private val flow = MutableStateFlow(AppSettings())
            override fun observeSettings(): Flow<AppSettings> = flow
            override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) { flow.value = transform(flow.value) }
        }
        return ReaderViewModel(
            OpenDocumentUseCase(storage, engine, readingState, prefs),
            RenderPageUseCase(engine),
            SelectTextUseCase(engine),
            ManageAnnotationsUseCase(engine),
            ComputeAutoCropUseCase(engine),
            ComputeReadingPanelsUseCase(engine),
            SaveDocumentUseCase(engine, storage),
            prefs,
        )
    }
}
