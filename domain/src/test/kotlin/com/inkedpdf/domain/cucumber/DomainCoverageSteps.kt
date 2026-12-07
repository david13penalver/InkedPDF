package com.inkedpdf.domain.cucumber

import com.inkedpdf.domain.FakeDocumentStoragePort
import com.inkedpdf.domain.FakePdfEnginePort
import com.inkedpdf.domain.engine.PanelKind
import com.inkedpdf.domain.engine.ReadingPanel
import com.inkedpdf.domain.engine.YInterval
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.usecase.*
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*

class DomainCoverageSteps {

    private lateinit var engine: FakePdfEnginePort
    private lateinit var storage: FakeDocumentStoragePort
    private lateinit var manageUseCase: ManageAnnotationsUseCase
    private lateinit var history: AnnotationHistory
    private val sessionId = SessionId("bdd-sess")
    private val page0 = PageNumber(0)

    private lateinit var openSession: OpenSession
    private lateinit var docRef: DocumentRef
    private lateinit var firstSaveResult: CommitResult
    private lateinit var recoverySaveResult: CommitResult

    private lateinit var cropBox: CropBox
    private lateinit var plannedPanels: List<ReadingPanel>

    private fun line(text: String, l: Float, t: Float, r: Float, b: Float): TextLine {
        val cw = (r - l) / text.length.coerceAtLeast(1)
        val chars = text.mapIndexed { idx, ch ->
            val rect = PdfRect(l + idx * cw, t, l + (idx + 1) * cw, b)
            TextChar(ch, Quad.fromRect(rect), rect)
        }
        return TextLine(text, PdfRect(l, t, r, b), chars)
    }

    @Given("an open domain PDF annotation session")
    fun openAnnotationSession() {
        engine = FakePdfEnginePort()
        manageUseCase = ManageAnnotationsUseCase(engine)
        history = AnnotationHistory()
    }

    @When("I add a yellow highlight, recolor it to green, and draw an ink stroke")
    fun addRecolorAndInk() = runBlocking {
        val quad = Quad.fromRect(PdfRect(40f, 100f, 200f, 115f))
        val hl = manageUseCase.addHighlight(sessionId, page0, listOf(quad), HighlightColor.YELLOW, "key claim", 0.42f, history)
        manageUseCase.recolorHighlight(sessionId, hl, HighlightColor.GREEN, 0.42f, history)
        val stroke = InkPath(listOf(PdfPoint(50f, 200f), PdfPoint(100f, 220f), PdfPoint(150f, 200f)))
        manageUseCase.addInk(sessionId, page0, listOf(stroke), InkColor.RED, 2.2f, history)
    }

    @When("I undo all three annotation operations and redo two of them")
    fun undoThreeRedoTwo() = runBlocking {
        repeat(3) { assertNotNull(manageUseCase.undo(sessionId, 0.42f, history)) }
        assertTrue(manageUseCase.getAnnotations(sessionId, page0).isEmpty())
        repeat(2) { assertNotNull(manageUseCase.redo(sessionId, 0.42f, history)) }
    }

    @Then("the PDF page contains only the green highlight annotation")
    fun verifyOnlyGreenHighlight() = runBlocking {
        val annotations = manageUseCase.getAnnotations(sessionId, page0)
        assertEquals(1, annotations.size)
        val hl = annotations.single() as HighlightAnnotation
        assertEquals(HighlightColor.GREEN, hl.color)
    }

    @Given("a modified PDF session whose backing file was updated externally")
    fun modifiedSessionWithExternalUpdate() {
        engine = FakePdfEnginePort()
        storage = FakeDocumentStoragePort()
        docRef = DocumentRef(DocumentId("doc-bdd"), "/sync/paper.pdf", "paper.pdf", isSafUri = false)
        openSession = OpenSession(
            sessionId = sessionId,
            handle = DocumentHandle(docRef.id, "paper.pdf", pageCount = 8, lastModifiedEpochMs = 1000L),
            localWorkingPath = "/sync/paper.pdf",
            sourceLastModifiedEpochMs = 1000L,
            sourceSizeBytes = 4096L,
        )
        storage.commitResult = CommitResult.ConflictDetected(2000L, 5000L)
    }

    @When("I save the document normally and then confirm overwrite recovery")
    fun saveConflictAndRecover() = runBlocking {
        val saveUseCase = SaveDocumentUseCase(engine, storage)
        firstSaveResult = saveUseCase.save(openSession, docRef)
        storage.commitResult = CommitResult.Success("/sync/paper.pdf", 2500L, 5200L)
        recoverySaveResult = saveUseCase.save(openSession, docRef, ConflictResolution.OVERWRITE_EXTERNAL)
    }

    @Then("the first save reports ConflictDetected and the recovery save succeeds")
    fun verifyConflictThenSuccess() {
        assertTrue(firstSaveResult is CommitResult.ConflictDetected)
        assertTrue(recoverySaveResult is CommitResult.Success)
    }

    @Given("a scientific paper page with a single-column abstract, two-column body, and full-width figure")
    fun scientificPageLayout() {
        engine = FakePdfEnginePort()
        val blocks = listOf(
            TextBlock(1, PdfRect(54f, 60f, 558f, 100f), listOf(line("Abstract paragraph spanning single column", 54f, 70f, 558f, 88f))),
            TextBlock(
                2,
                PdfRect(54f, 140f, 290f, 340f),
                (0..5).map { i -> line("Left body $i", 54f, 140f + i * 28f, 290f, 154f + i * 28f) },
            ),
            TextBlock(
                3,
                PdfRect(322f, 140f, 558f, 340f),
                (0..5).map { i -> line("Right body $i", 322f, 140f + i * 28f, 558f, 154f + i * 28f) },
            ),
            TextBlock(4, PdfRect(54f, 480f, 558f, 496f), listOf(line("Figure 1: Full-width comparison chart.", 54f, 480f, 558f, 496f))),
        )
        engine.pageTextLayout = PageTextLayout(page0, PdfSize(612f, 792f), blocks)
        engine.detectedBounds = PdfRect(50f, 56f, 562f, 730f)
        engine.gutterCrossingBands = listOf(YInterval(360f, 475f))
    }

    @When("I compute auto-crop bounds and Smart Column Flow reading panels through domain use cases")
    fun computeCropAndPanelsThroughUseCases() = runBlocking {
        val selectUseCase = SelectTextUseCase(engine)
        val cropUseCase = ComputeAutoCropUseCase(engine)
        val panelUseCase = ComputeReadingPanelsUseCase(engine)

        val analyzed = selectUseCase.analyzePage(sessionId, page0)
        cropBox = cropUseCase.getCropBox(sessionId, page0, PdfSize(612f, 792f), autoCropEnabled = true)
        plannedPanels = panelUseCase.planPanels(sessionId, page0, analyzed, cropBox.rect, 960, 1280)
    }

    @Then("auto-crop bounds are auto-detected and panels preserve reading order across columns and figures")
    fun verifyCropAndPanelOrder() {
        assertTrue(cropBox.isAutoDetected)
        val kinds = plannedPanels.map { it.kind }
        assertTrue(PanelKind.FULL_WIDTH in kinds)
        assertTrue(PanelKind.LEFT_COLUMN in kinds)
        assertTrue(PanelKind.RIGHT_COLUMN in kinds)
        assertEquals(PanelKind.FULL_WIDTH, kinds.first())
    }
}
