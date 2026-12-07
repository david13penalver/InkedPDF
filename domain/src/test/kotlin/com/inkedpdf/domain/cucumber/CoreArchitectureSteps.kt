package com.inkedpdf.domain.cucumber

import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.*
import com.inkedpdf.domain.usecase.OpenDocumentUseCase
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*

class CoreArchitectureSteps {
    private var pageSize = PdfSize(612f, 792f)
    private var viewportW = 1404
    private var viewportH = 1872
    private var cropBox: CropBox? = null
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f

    private lateinit var history: AnnotationHistory
    private var lastPoppedHighlight: HighlightAnnotation? = null
    private var undoneCount = 0

    private var fakePageCount = 1
    private var persistedState: ReadingState? = null
    private var openedDoc: OpenDocumentUseCase.OpenedDocument? = null

    @Given("a scientific page of width {double} pt and height {double} pt")
    fun aScientificPage(w: Double, h: Double) {
        pageSize = PdfSize(w.toFloat(), h.toFloat())
    }

    @Given("a viewport of {int} by {int} pixels")
    fun aViewport(w: Int, h: Int) {
        viewportW = w
        viewportH = h
    }

    @When("I toggle auto-crop to {word} with crop rect {double}, {double}, {double}, {double}")
    fun toggleCropWithRect(enabled: String, l: Double, t: Double, r: Double, b: Double) {
        cropBox = if (enabled.toBoolean()) {
            CropBox(PdfRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()), isAutoDetected = true)
        } else {
            null
        }
    }

    @When("I set user zoom to {double} with pan offset {double}, {double}")
    fun setZoomAndPan(z: Double, px: Double, py: Double) {
        zoom = z.toFloat()
        panX = px.toFloat()
        panY = py.toFloat()
    }

    @When("I toggle auto-crop to false and reset zoom to {double}")
    fun disableCropAndResetZoom(z: Double) {
        cropBox = null
        zoom = z.toFloat()
        panX = 0f
        panY = 0f
    }

    @Then("mapping PDF point {double}, {double} to screen and back produces {double}, {double} within {double} pt")
    fun verifyRoundTrip(px: Double, py: Double, ex: Double, ey: Double, tol: Double) {
        val transform = ViewportTransform.create(
            pageSize = pageSize,
            cropBox = cropBox,
            viewportWidthPx = viewportW,
            viewportHeightPx = viewportH,
            userZoom = zoom,
            panOffsetX = panX,
            panOffsetY = panY,
        )
        val screen = transform.pdfToScreen(PdfPoint(px.toFloat(), py.toFloat()))
        val restored = transform.screenToPdf(screen)
        assertEquals(ex, restored.x.toDouble(), tol)
        assertEquals(ey, restored.y.toDouble(), tol)
    }

    @Given("an annotation history with max capacity {int}")
    fun historyWithCapacity(cap: Int) {
        history = AnnotationHistory(maxEntries = cap)
        lastPoppedHighlight = null
        undoneCount = 0
    }

    @When("I record {int} highlight additions {string}, {string}, {string}")
    fun recordThreeHighlights(count: Int, id1: String, id2: String, id3: String) {
        listOf(id1, id2, id3).take(count).forEach { id ->
            history.record(
                AnnotationCommand.AddHighlight(
                    HighlightAnnotation(
                        id = AnnotationId(id),
                        page = PageNumber(0),
                        quads = listOf(Quad.fromRect(PdfRect(10f, 10f, 50f, 20f))),
                        color = HighlightColor.YELLOW,
                        extractedText = id,
                    ),
                ),
            )
        }
    }

    @When("I remap annotation id {string} to {string}")
    fun remapId(oldId: String, newId: String) {
        history.remapId(AnnotationId(oldId), AnnotationId(newId))
    }

    @When("I undo {int} time")
    fun undoTimes(times: Int) {
        repeat(times) {
            val popped = history.popUndo() as? AnnotationCommand.AddHighlight
            if (popped != null) lastPoppedHighlight = popped.annotation
        }
    }

    @Then("the popped undo highlight has id {string}")
    fun verifyPoppedId(expected: String) {
        assertEquals(expected, lastPoppedHighlight?.id?.value)
    }

    @Then("redo is available")
    fun verifyRedoAvailable() {
        assertTrue(history.canRedo)
    }

    @When("I record a new highlight addition {string}")
    fun recordNewHighlight(id: String) {
        history.record(
            AnnotationCommand.AddHighlight(
                HighlightAnnotation(
                    id = AnnotationId(id),
                    page = PageNumber(0),
                    quads = listOf(Quad.fromRect(PdfRect(10f, 10f, 50f, 20f))),
                    color = HighlightColor.GREEN,
                    extractedText = id,
                ),
            ),
        )
    }

    @Then("redo is no longer available")
    fun verifyRedoCleared() {
        assertFalse(history.canRedo)
    }

    @When("I undo all remaining commands")
    fun undoAllRemaining() {
        undoneCount = 0
        while (history.canUndo) {
            if (history.popUndo() != null) undoneCount++
        }
    }

    @Then("total undone commands equals {int}")
    fun verifyUndoneCount(expected: Int) {
        assertEquals(expected, undoneCount)
    }

    @Given("a PDF document with {int} pages")
    fun pdfWithPages(pages: Int) {
        fakePageCount = pages
    }

    @Given("persisted reading state has last page index {int} and autoCropEnabled {word}")
    fun persistedReadingState(lastIdx: Int, autoCrop: String) {
        persistedState = ReadingState(
            documentId = DocumentId("doc-1"),
            displayName = "paper.pdf",
            uriOrPath = "/papers/paper.pdf",
            isSafUri = false,
            lastPageIndex = lastIdx,
            totalPages = fakePageCount,
            autoCropEnabled = autoCrop.toBoolean(),
            lastOpenedEpochMs = 1000L,
        )
    }

    @When("I open the document with defaultAutoCrop {word}")
    fun openDocumentWithDefault(defaultCrop: String) = runBlocking {
        val docRef = DocumentRef(DocumentId("doc-1"), "/papers/paper.pdf", "paper.pdf", false)
        val useCase = OpenDocumentUseCase(
            storagePort = FakeStoragePort(),
            pdfEngine = FakePdfEnginePort(fakePageCount),
            readingStatePort = FakeReadingStatePort(persistedState),
            preferencesPort = FakePreferencesPort(),
        )
        openedDoc = useCase.open(docRef, defaultAutoCrop = defaultCrop.toBoolean()).getOrThrow()
    }

    @Then("the opened initial page index is {int}")
    fun verifyOpenedPageIndex(expected: Int) {
        assertEquals(expected, openedDoc?.initialPage?.index)
    }

    @Then("the opened autoCropEnabled is {word}")
    fun verifyOpenedAutoCrop(expected: String) {
        assertEquals(expected.toBoolean(), openedDoc?.autoCropEnabled)
    }

    private class FakeStoragePort : DocumentStoragePort {
        override fun observeRootFolders(): Flow<List<FolderEntry>> = MutableStateFlow(emptyList())
        override suspend fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean) =
            Result.failure<FolderEntry>(UnsupportedOperationException())
        override suspend fun removeRootFolder(folderId: String) = Unit
        override suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder) = emptyList<StorageEntry>()
        override suspend fun prepareLocalFile(documentRef: DocumentRef) =
            Result.success(LocalWorkingCopy(documentRef.uriOrPath, 1000L, 1024L))
        override fun createStagingOutputPath(documentId: DocumentId) = "/tmp/staging.pdf"
        override suspend fun commitSavedFile(
            documentRef: DocumentRef,
            modifiedTempFile: String,
            expectedLastModifiedMs: Long,
            expectedSizeBytes: Long,
            resolution: ConflictResolution?,
        ) = CommitResult.Success(documentRef.uriOrPath, 2000L, 1024L)
    }

    private class FakePdfEnginePort(private val pages: Int) : PdfEnginePort {
        override suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy) = Result.success(
            OpenSession(
                sessionId = SessionId("s1"),
                handle = DocumentHandle(documentRef.id, documentRef.displayName, pages, workingCopy.sourceLastModifiedEpochMs),
                localWorkingPath = workingCopy.localPath,
                sourceLastModifiedEpochMs = workingCopy.sourceLastModifiedEpochMs,
                sourceSizeBytes = workingCopy.sourceSizeBytes,
            ),
        )
        override suspend fun close(sessionId: SessionId) = Unit
        override suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber) = PageMetrics(page, PdfSize(612f, 792f))
        override suspend fun renderPage(sessionId: SessionId, page: PageNumber, cropBox: CropBox?, targetWidthPx: Int, targetHeightPx: Int, clipNormalized: PdfRect?, renderAnnotations: Boolean): RenderedPageBitmap =
            throw UnsupportedOperationException()
        override suspend fun extractPageText(sessionId: SessionId, page: PageNumber) = PageTextLayout(page, PdfSize(612f, 792f), emptyList())
        override suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber): PdfRect? = null
        override suspend fun getOutline(sessionId: SessionId) = emptyList<OutlineItem>()
        override suspend fun getAnnotations(sessionId: SessionId, page: PageNumber) = emptyList<PageAnnotation>()
        override suspend fun addHighlight(sessionId: SessionId, page: PageNumber, quads: List<Quad>, color: HighlightColor, extractedText: String, opacity: Float) =
            throw UnsupportedOperationException()
        override suspend fun updateHighlightColor(sessionId: SessionId, page: PageNumber, id: AnnotationId, color: HighlightColor, opacity: Float) = Unit
        override suspend fun addInk(sessionId: SessionId, page: PageNumber, paths: List<InkPath>, color: InkColor, strokeWidthPt: Float) =
            throw UnsupportedOperationException()
        override suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId) = Unit
        override suspend fun saveIncremental(sessionId: SessionId, outputPath: String) = Result.success(Unit)
        override suspend fun saveFull(sessionId: SessionId, outputPath: String) = Result.success(Unit)
        override suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int) = true
    }

    private class FakeReadingStatePort(private var state: ReadingState?) : ReadingStatePort {
        override suspend fun getState(documentId: DocumentId) = state
        override suspend fun upsertState(state: ReadingState) { this.state = state }
        override fun observeRecentDocuments(limit: Int): Flow<List<RecentDocument>> = MutableStateFlow(emptyList())
    }

    private class FakePreferencesPort : PreferencesPort {
        override fun observeSettings(): Flow<AppSettings> = MutableStateFlow(AppSettings())
        override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) = Unit
    }
}
