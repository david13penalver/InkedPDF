package com.inkedpdf.domain.model

import com.inkedpdf.domain.FakeDocumentStoragePort
import com.inkedpdf.domain.FakePdfEnginePort
import com.inkedpdf.domain.FakeReadingStatePort
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.PdfEnginePort
import com.inkedpdf.domain.port.ReadingStatePort
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class DomainModelsAndHistoryTest {

    @Test
    fun `PdfRect covers area, dimensions, contains, intersects, union, clamp, expand, and empty checks`() {
        val r1 = PdfRect(10f, 20f, 50f, 80f)
        assertEquals(40f, r1.width, 1e-4f)
        assertEquals(60f, r1.height, 1e-4f)
        assertEquals(2400f, r1.area, 1e-4f)
        assertEquals(30f, r1.centerX, 1e-4f)
        assertEquals(50f, r1.centerY, 1e-4f)
        assertFalse(r1.isEmpty())

        // Empty checks (zero/inverted width and zero/inverted height)
        assertTrue(PdfRect(10f, 20f, 10f, 80f).isEmpty())
        assertTrue(PdfRect(10f, 20f, 5f, 80f).isEmpty())
        assertTrue(PdfRect(10f, 20f, 50f, 20f).isEmpty())
        assertTrue(PdfRect(10f, 20f, 50f, 15f).isEmpty())

        // contains with default and explicit margin, hitting all 4 boundaries
        assertTrue(r1.contains(PdfPoint(30f, 50f)))
        assertTrue(r1.contains(PdfPoint(8f, 50f), margin = 3f))
        assertFalse(r1.contains(PdfPoint(5f, 50f)))
        assertFalse(r1.contains(PdfPoint(55f, 50f)))
        assertFalse(r1.contains(PdfPoint(30f, 15f)))
        assertFalse(r1.contains(PdfPoint(30f, 85f)))

        // intersects across overlap and all 4 non-overlapping directions
        assertTrue(r1.intersects(PdfRect(40f, 70f, 60f, 90f)))
        assertFalse(r1.intersects(PdfRect(0f, 20f, 10f, 80f)))
        assertFalse(r1.intersects(PdfRect(50f, 20f, 60f, 80f)))
        assertFalse(r1.intersects(PdfRect(10f, 0f, 50f, 20f)))
        assertFalse(r1.intersects(PdfRect(10f, 80f, 50f, 90f)))

        val expanded = r1.expand(5f)
        assertEquals(PdfRect(5f, 15f, 55f, 85f), expanded)
        val bounds = PdfRect.fromSize(PdfSize(45f, 70f))
        assertEquals(PdfRect(5f, 15f, 45f, 70f), expanded.clampTo(bounds))
        assertEquals(PdfRect(5f, 15f, 55f, 85f), r1.union(expanded))
    }

    @Test
    fun `Quad and ViewportTransform cover boundingRect, non-uniform quads, zero scale, and unscrollable vs scrollable clamp`() {
        val quad = Quad(
            ul = PdfPoint(12f, 22f),
            ur = PdfPoint(48f, 20f),
            ll = PdfPoint(10f, 40f),
            lr = PdfPoint(50f, 38f),
        )
        assertEquals(PdfRect(10f, 20f, 50f, 40f), quad.boundingRect())
        assertEquals(12f, quad.ul.x, 1e-4f)
        assertEquals(48f, quad.ur.x, 1e-4f)
        assertEquals(10f, quad.ll.x, 1e-4f)
        assertEquals(50f, quad.lr.x, 1e-4f)

        // Default create with cropBox = null, zoom = 1f (content <= viewport branches)
        val vtFit = ViewportTransform.create(
            pageSize = PdfSize(600f, 800f),
            cropBox = null,
            viewportWidthPx = 1200,
            viewportHeightPx = 1600,
        )
        assertEquals(2.0f, vtFit.effectiveScale, 1e-4f)
        assertEquals(1200f, vtFit.renderedWidthPx, 1e-4f)
        assertEquals(1600f, vtFit.renderedHeightPx, 1e-4f)
        assertEquals(1200f, vtFit.viewportWidthPx, 1e-4f)
        assertEquals(1600f, vtFit.viewportHeightPx, 1e-4f)
        val screenTri = vtFit.pdfRectToScreen(PdfRect(10f, 20f, 30f, 40f))
        assertEquals(20f, screenTri.first, 1e-3f)
        assertEquals(40f, screenTri.second, 1e-3f)
        assertEquals(60f, screenTri.third.first, 1e-3f)
        assertEquals(80f, screenTri.third.second, 1e-3f)

        // Letterboxed width and height separately to cover both <= and > pan clamping branches
        val vtWideContent = ViewportTransform.create(
            pageSize = PdfSize(800f, 200f),
            cropBox = CropBox(PdfRect(0f, 0f, 800f, 200f), false),
            viewportWidthPx = 400,
            viewportHeightPx = 800,
            userZoom = 1.5f,
            panOffsetX = 999f,
            panOffsetY = 999f,
        )
        assertTrue(vtWideContent.renderedWidthPx > vtWideContent.viewportWidthPx)
        assertTrue(vtWideContent.renderedHeightPx <= vtWideContent.viewportHeightPx)

        // Degenerate zero-scale fallback in screenToPdf
        val zeroVt = ViewportTransform(
            cropBox = PdfRect(0f, 0f, 100f, 100f),
            fitScale = 0f,
            userZoom = 1f,
            originXPx = 0f,
            originYPx = 0f,
            viewportWidthPx = 100f,
            viewportHeightPx = 100f,
        )
        assertEquals(PdfPoint(25f, 35f), zeroVt.screenToPdf(ScreenPoint(25f, 35f)))
    }

    @Test
    fun `AnnotationHistory covers capacity eviction, empty pop, clear, and remapId across undo and redo stacks`() {
        val history = AnnotationHistory(maxEntries = 3)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertNull(history.popUndo())
        assertNull(history.popRedo())

        val q = listOf(Quad.fromRect(PdfRect(0f, 0f, 10f, 10f)))
        val p = listOf(InkPath(listOf(PdfPoint(1f, 1f), PdfPoint(5f, 5f))))
        val page = PageNumber(0)

        val h1 = HighlightAnnotation(AnnotationId("h1"), page, q, HighlightColor.YELLOW, "a")
        val h2 = HighlightAnnotation(AnnotationId("h2"), page, q, HighlightColor.GREEN, "b")
        val i1 = InkAnnotation(AnnotationId("i1"), page, p, InkColor.BLACK, 1.2f)
        val i2 = InkAnnotation(AnnotationId("i2"), page, p, InkColor.BLUE, 2.2f)

        // Record 4 commands with maxEntries = 3 -> evicts first (AddHighlight h1)
        history.record(AnnotationCommand.AddHighlight(h1))
        history.record(AnnotationCommand.DeleteHighlight(h2))
        history.record(AnnotationCommand.RecolorHighlight(page, AnnotationId("h2"), HighlightColor.GREEN, HighlightColor.ORANGE))
        history.record(AnnotationCommand.AddInk(i1))

        // Also put DeleteInk into redo stack by recording and popping
        assertEquals(AnnotationCommand.AddInk(i1), history.popUndo())
        assertTrue(history.canRedo)

        // Old == New ID early return
        history.remapId(AnnotationId("h2"), AnnotationId("h2"))

        // Remap matching and non-matching across both stacks (DeleteHighlight, RecolorHighlight, AddInk)
        history.remapId(AnnotationId("h2"), AnnotationId("h2-new"))
        history.remapId(AnnotationId("i1"), AnnotationId("i1-new"))
        history.remapId(AnnotationId("missing"), AnnotationId("unused"))

        val recolorPopped = history.popUndo() as AnnotationCommand.RecolorHighlight
        assertEquals(AnnotationId("h2-new"), recolorPopped.id)
        val deleteHighlightPopped = history.popUndo() as AnnotationCommand.DeleteHighlight
        assertEquals(AnnotationId("h2-new"), deleteHighlightPopped.annotation.id)
        assertFalse(history.canUndo)

        // Redo stack has DeleteHighlight, RecolorHighlight, AddInk(i1-new) (LIFO)
        assertTrue(history.popRedo() is AnnotationCommand.DeleteHighlight)
        assertTrue(history.popRedo() is AnnotationCommand.RecolorHighlight)
        val redoneInk = history.popRedo() as AnnotationCommand.AddInk
        assertEquals(AnnotationId("i1-new"), redoneInk.annotation.id)

        // Test AddHighlight & DeleteInk remapping (match and non-match)
        history.clear()
        history.record(AnnotationCommand.AddHighlight(h1))
        history.record(AnnotationCommand.DeleteInk(i2))
        history.remapId(AnnotationId("h1"), AnnotationId("h1-new"))
        history.remapId(AnnotationId("i2"), AnnotationId("i2-new"))
        history.remapId(AnnotationId("other"), AnnotationId("other-2"))

        val delInk = history.popUndo() as AnnotationCommand.DeleteInk
        assertEquals(AnnotationId("i2-new"), delInk.annotation.id)
        val addHl = history.popUndo() as AnnotationCommand.AddHighlight
        assertEquals(AnnotationId("h1-new"), addHl.annotation.id)

        history.clear()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun `PageNumber, enums, models, and value classes instantiate and validate cleanly`() {
        val validPage = PageNumber(2)
        assertEquals(3, validPage.oneBased)
        try {
            PageNumber(-1)
            fail("Expected IllegalArgumentException for negative page index")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("non-negative"))
        }

        // DocumentModels
        val docId = DocumentId("d1")
        val sessId = SessionId("s1")
        val metrics = PageMetrics(validPage, PdfSize(612f, 792f))
        assertEquals(612f, metrics.size.width, 1e-4f)
        val tc = TextChar('A', Quad.fromRect(PdfRect(0f, 0f, 5f, 10f)), PdfRect(0f, 0f, 5f, 10f))
        val tl = TextLine("A", PdfRect(0f, 0f, 5f, 10f), listOf(tc))
        val tb = TextBlock(1, tl.bbox, listOf(tl))
        assertEquals(ColumnSpan.UNKNOWN, tb.columnSpan)
        val outline = OutlineItem("Intro", PageNumber(0), 0)
        assertTrue(outline.children.isEmpty())
        val layout = PageTextLayout(PageNumber(0), metrics.size, listOf(tb))
        assertEquals("s1", sessId.value)
        assertEquals("d1", docId.value)
        assertEquals(1, layout.blocks.size)

        // AnnotationModels enums & data classes
        HighlightColor.entries.forEach {
            assertTrue(it.displayName.isNotEmpty())
            assertTrue(it.r in 0f..1f && it.g in 0f..1f && it.b in 0f..1f)
            assertTrue(it.argbHex != 0L)
        }
        InkColor.entries.forEach {
            assertTrue(it.displayName.isNotEmpty())
            assertTrue(it.r in 0f..1f && it.g in 0f..1f && it.b in 0f..1f)
            assertTrue(it.argbHex != 0L)
        }
        StrokeWidth.entries.forEach {
            assertTrue(it.displayName.isNotEmpty())
            assertTrue(it.widthPt > 0f)
        }
        assertEquals(4, ToolMode.entries.size)
        assertEquals(2, ReadingViewMode.entries.size)
        assertEquals(2, SortOrder.entries.size)
        assertEquals(3, ConflictResolution.entries.size)

        val settings = AppSettings()
        assertTrue(settings.defaultAutoCrop)
        assertEquals(ReadingViewMode.PAGE, settings.defaultViewMode)
        assertEquals(ToolMode.HIGHLIGHT, settings.defaultTool)
        assertEquals(HighlightColor.YELLOW, settings.defaultHighlightColor)
        assertEquals(InkColor.RED, settings.defaultInkColor)
        assertEquals(StrokeWidth.MEDIUM, settings.defaultInkWidth)
        assertFalse(settings.allowFingerDrawing)
        assertTrue(settings.twoFingerSwipePagination)
        assertTrue(settings.hardwareKeyPagination)
        assertEquals(0.42f, settings.highlightOpacity, 1e-4f)

        val folderEntry = FolderEntry("f1", "Papers", "content://f1", true, 10L)
        val folderRef = FolderRef("f1", "content://f1", true)
        val recent = RecentDocument(docId, "p.pdf", "/p.pdf", false, 1, 5, 20L)
        val folderStorage = StorageEntry.Folder("Sub", "/sub", false, 30L)
        val pdfStorage = StorageEntry.PdfFile(docId, "p.pdf", "/p.pdf", false, 40L, 1024L)
        val rs = ReadingState(docId, "p.pdf", "/p.pdf", false, 0, 5, true, 50L)
        val conflict = CommitResult.ConflictDetected(60L, 2048L)
        val failDefault = CommitResult.Failure("err")
        assertNull(failDefault.cause)
        assertEquals("f1", folderRef.id)
        assertEquals(10L, folderEntry.addedEpochMs)
        assertEquals(20L, recent.lastOpenedEpochMs)
        assertEquals("Sub", folderStorage.displayName)
        assertEquals(1024L, pdfStorage.sizeBytes)
        assertEquals(ReadingViewMode.PAGE, rs.viewMode)
        assertEquals(60L, conflict.externalLastModifiedEpochMs)
        assertEquals(2048L, conflict.externalSizeBytes)
        assertEquals(docId, recent.documentId)
        assertEquals(false, rs.isSafUri)
        assertEquals("/sub", folderStorage.uriOrPath)
        assertEquals(30L, folderStorage.lastModifiedEpochMs)
    }

    @Test
    fun `Port interface default parameter overloads execute cleanly`() = runTest {
        val pdfPort: PdfEnginePort = FakePdfEnginePort()
        val storagePort: DocumentStoragePort = FakeDocumentStoragePort()
        val statePort: ReadingStatePort = FakeReadingStatePort()

        val sid = SessionId("s1")
        val page = PageNumber(0)
        val bmp = pdfPort.renderPage(sid, page, null, 100, 140)
        assertEquals(100, bmp.widthPx)

        // Default implementation of detectGutterCrossingBands on bare anonymous object vs override
        assertTrue(pdfPort.detectGutterCrossingBands(sid, page, 300f).isNotEmpty())
        val baseEngine = object : PdfEnginePort by FakePdfEnginePort() {
            override suspend fun detectGutterCrossingBands(sessionId: SessionId, page: PageNumber, gutterX: Float) =
                super.detectGutterCrossingBands(sessionId, page, gutterX)
        }
        // Explicitly cover interface default emptyList() via delegated implementation when not overridden:
        val barePdfPort: PdfEnginePort = object : PdfEnginePort {
            override suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy) = error("unused")
            override suspend fun close(sessionId: SessionId) = Unit
            override suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber) = error("unused")
            override suspend fun renderPage(sessionId: SessionId, page: PageNumber, cropBox: CropBox?, targetWidthPx: Int, targetHeightPx: Int, clipNormalized: PdfRect?, renderAnnotations: Boolean) = error("unused")
            override suspend fun extractPageText(sessionId: SessionId, page: PageNumber) = error("unused")
            override suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber) = null
            override suspend fun getOutline(sessionId: SessionId) = emptyList<OutlineItem>()
            override suspend fun getAnnotations(sessionId: SessionId, page: PageNumber) = emptyList<PageAnnotation>()
            override suspend fun addHighlight(sessionId: SessionId, page: PageNumber, quads: List<Quad>, color: HighlightColor, extractedText: String, opacity: Float) =
                HighlightAnnotation(AnnotationId("1"), page, quads, color, extractedText)
            override suspend fun updateHighlightColor(sessionId: SessionId, page: PageNumber, id: AnnotationId, color: HighlightColor, opacity: Float) = Unit
            override suspend fun addInk(sessionId: SessionId, page: PageNumber, paths: List<InkPath>, color: InkColor, strokeWidthPt: Float) = error("unused")
            override suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId) = Unit
            override suspend fun saveIncremental(sessionId: SessionId, outputPath: String) = Result.success(Unit)
            override suspend fun saveFull(sessionId: SessionId, outputPath: String) = Result.success(Unit)
            override suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int) = true
        }
        assertTrue(barePdfPort.detectGutterCrossingBands(sid, page, 300f).isEmpty())
        val hl = barePdfPort.addHighlight(sid, page, listOf(Quad.fromRect(PdfRect(0f, 0f, 10f, 10f))), HighlightColor.YELLOW, "hi")
        barePdfPort.updateHighlightColor(sid, page, hl.id, HighlightColor.GREEN)
        assertTrue(storagePort.listEntries(FolderRef("f1", "/f1", false)).isEmpty())
        assertTrue(storagePort.commitSavedFile(DocumentRef(DocumentId("d1"), "/d1", "d1.pdf", false), "/tmp/x.pdf", 0L, 0L) is CommitResult.Success)
        assertTrue(statePort.observeRecentDocuments().first().isEmpty())
        assertTrue(baseEngine.detectGutterCrossingBands(sid, page, 300f).isEmpty())
    }
}
