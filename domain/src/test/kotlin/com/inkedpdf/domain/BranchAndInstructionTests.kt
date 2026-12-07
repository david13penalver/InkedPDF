package com.inkedpdf.domain

import com.inkedpdf.domain.engine.*
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.PdfEnginePort
import com.inkedpdf.domain.usecase.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class BranchAndInstructionTests {

    private fun makeLine(text: String, left: Float, top: Float, right: Float, bottom: Float): TextLine {
        val w = (right - left) / text.length.coerceAtLeast(1)
        val chars = text.mapIndexed { idx, ch ->
            val r = PdfRect(left + idx * w, top, left + (idx + 1) * w, bottom)
            TextChar(ch, Quad.fromRect(r), r)
        }
        return TextLine(text, PdfRect(left, top, right, bottom), chars)
    }

    @Test
    fun `suspend use cases cover COROUTINE_SUSPENDED state-machine transitions via yielding fakes`() = runTest {
        val storage = FakeDocumentStoragePort(suspendBeforeReturn = true)
        val engine = FakePdfEnginePort(suspendBeforeReturn = true)
        val statePort = FakeReadingStatePort(suspendBeforeReturn = true)
        val prefsPort = FakePreferencesPort()

        val libUseCase = LibraryUseCase(storage, statePort)
        val added = libUseCase.addRootFolder("content://tree/p", "P", isSafUri = true).getOrThrow()
        assertEquals("P", added.displayName)
        libUseCase.listEntries(FolderRef(added.id, added.uriOrPath, true))
        libUseCase.removeRootFolder(added.id)

        val docRef = DocumentRef(DocumentId("d-susp"), "/p.pdf", "p.pdf", false)
        val openUseCase = OpenDocumentUseCase(storage, engine, statePort, prefsPort)
        val opened = openUseCase.open(docRef, defaultAutoCrop = true).getOrThrow()
        openUseCase.updateProgress(docRef, 10, PageNumber(1), autoCropEnabled = true)

        val saveUseCase = SaveDocumentUseCase(engine, storage)
        assertTrue(saveUseCase.save(opened.session, docRef) is CommitResult.Success)
        engine.incrementalResult = Result.failure(IllegalStateException("inc"))
        assertTrue(saveUseCase.save(opened.session, docRef) is CommitResult.Success)
        engine.integrityValid = false
        assertTrue(saveUseCase.save(opened.session, docRef) is CommitResult.Failure)

        openUseCase.close(opened.session.sessionId)
    }

    @Test
    fun `Port default overload combinations execute every mask branch`() = runTest {
        val barePdf: PdfEnginePort = object : PdfEnginePort {
            override suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy) = error("unused")
            override suspend fun close(sessionId: SessionId) = Unit
            override suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber) = error("unused")
            override suspend fun renderPage(
                sessionId: SessionId,
                page: PageNumber,
                cropBox: CropBox?,
                targetWidthPx: Int,
                targetHeightPx: Int,
                clipNormalized: PdfRect?,
                renderAnnotations: Boolean,
            ) = FakeBitmap(targetWidthPx, targetHeightPx)
            override suspend fun extractPageText(sessionId: SessionId, page: PageNumber) = error("unused")
            override suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber) = null
            override suspend fun getOutline(sessionId: SessionId) = emptyList<OutlineItem>()
            override suspend fun getAnnotations(sessionId: SessionId, page: PageNumber) = emptyList<PageAnnotation>()
            override suspend fun addHighlight(
                sessionId: SessionId,
                page: PageNumber,
                quads: List<Quad>,
                color: HighlightColor,
                extractedText: String,
                opacity: Float,
            ) = HighlightAnnotation(AnnotationId("1"), page, quads, color, extractedText)
            override suspend fun updateHighlightColor(
                sessionId: SessionId,
                page: PageNumber,
                id: AnnotationId,
                color: HighlightColor,
                opacity: Float,
            ) = Unit
            override suspend fun addInk(sessionId: SessionId, page: PageNumber, paths: List<InkPath>, color: InkColor, strokeWidthPt: Float) = error("unused")
            override suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId) = Unit
            override suspend fun saveIncremental(sessionId: SessionId, outputPath: String) = Result.success(Unit)
            override suspend fun saveFull(sessionId: SessionId, outputPath: String) = Result.success(Unit)
            override suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int) = true
        }
        val sid = SessionId("s")
        val p = PageNumber(0)
        barePdf.renderPage(sid, p, null, 100, 100, clipNormalized = PdfRect(0f, 0f, 1f, 1f))
        barePdf.renderPage(sid, p, null, 100, 100, renderAnnotations = false)
        assertTrue(barePdf.detectGutterCrossingBands(sid, p, 300f).isEmpty())
    }

    @Test
    fun `Domain data class getters are exercised across model types`() {
        val handle = DocumentHandle(DocumentId("d"), "paper.pdf", 5, 123L)
        assertEquals(DocumentId("d"), handle.id)
        assertEquals("paper.pdf", handle.displayName)
        assertEquals(123L, handle.lastModifiedEpochMs)

        val session = OpenSession(SessionId("s"), handle, "/work.pdf", 10L, 20L)
        assertEquals("/work.pdf", session.localWorkingPath)

        val metrics = PageMetrics(PageNumber(0), PdfSize(10f, 20f))
        assertEquals(PageNumber(0), metrics.page)

        val ch = TextChar('x', Quad.fromRect(PdfRect(0f, 0f, 5f, 10f)), PdfRect(0f, 0f, 5f, 10f))
        assertEquals('x', ch.char)
        assertNotNull(ch.quad)
        val tb = TextBlock(7, PdfRect(0f, 0f, 5f, 10f), emptyList())
        assertEquals(7, tb.id)
        assertEquals(5f, tb.bbox.right, 1e-4f)

        val oi = OutlineItem("Ch 1", PageNumber(1), 2)
        assertEquals("Ch 1", oi.title)
        assertEquals(PageNumber(1), oi.page)
        assertEquals(2, oi.level)

        val vt = ViewportTransform.create(PdfSize(600f, 800f), null, 600, 800)
        assertEquals(1f, vt.fitScale, 1e-4f)
        assertEquals(1f, vt.userZoom, 1e-4f)
        assertEquals(0f, vt.originXPx, 1e-4f)
        assertEquals(0f, vt.originYPx, 1e-4f)
        assertEquals(PdfRect(0f, 0f, 600f, 800f), vt.cropBox)

        val rs = ReadingState(DocumentId("d"), "n.pdf", "/n.pdf", true, 1, 5, false, 99L)
        assertEquals("n.pdf", rs.displayName)
        assertEquals("/n.pdf", rs.uriOrPath)
        assertEquals(5, rs.totalPages)
        assertEquals(99L, rs.lastOpenedEpochMs)

        val rd = RecentDocument(DocumentId("d"), "n.pdf", "/n.pdf", true, 1, 5, 99L)
        assertEquals("n.pdf", rd.displayName)
        assertEquals("/n.pdf", rd.uriOrPath)
        assertEquals(true, rd.isSafUri)
        assertEquals(1, rd.lastPageIndex)
        assertEquals(5, rd.totalPages)

        val fr = FolderRef("id1", "/dir", true)
        assertEquals("/dir", fr.uriOrPath)
        assertTrue(fr.isSafUri)
        val fe = FolderEntry("id1", "Dir", "/dir", false, 88L)
        assertFalse(fe.isSafUri)
        val sf = StorageEntry.Folder("Dir", "/dir", true, 77L)
        assertTrue(sf.isSafUri)
        val sp = StorageEntry.PdfFile(DocumentId("d"), "a.pdf", "/a.pdf", false, 66L, 512L)
        assertEquals(DocumentId("d"), sp.documentId)
        assertEquals("a.pdf", sp.displayName)
        assertEquals("/a.pdf", sp.uriOrPath)
        assertFalse(sp.isSafUri)
        assertEquals(66L, sp.lastModifiedEpochMs)

        val cs = CommitResult.Success("/out.pdf", 10L, 20L)
        assertEquals("/out.pdf", cs.savedUriOrPath)
        assertEquals(10L, cs.newLastModifiedEpochMs)
        assertEquals(20L, cs.newSizeBytes)

        val ap = AnalyzedPage(PageNumber(1), PdfSize(10f, 20f), false, null, emptyList())
        assertEquals(PageNumber(1), ap.page)
        assertEquals(PdfSize(10f, 20f), ap.pageSize)
        val rp = ReadingPanel(3, PdfRect(0f, 0f, 10f, 20f), PanelKind.FULL_WIDTH)
        assertEquals(3, rp.index)
    }

    @Test
    fun `Remaining branches in AutoCrop, LayoutAnalyzer, TextSelection, PanelPlanner, and UseCases`() = runTest {
        // AutoCropCalculator: non-null non-empty detectedBounds paired with zero-area pageSize
        val calc = AutoCropCalculator()
        assertFalse(
            calc.computeCropBox(
                PageNumber(0),
                PdfSize(0f, 100f),
                PdfRect(1f, 1f, 5f, 5f),
                autoCropEnabled = true,
            ).isAutoDetected,
        )

        // ComputeReadingPanelsUseCase: isTwoColumn = true with gutterX = null
        val engine = FakePdfEnginePort()
        val panelsUseCase = ComputeReadingPanelsUseCase(engine)
        val brokenTwoCol = AnalyzedPage(PageNumber(0), PdfSize(600f, 800f), isTwoColumn = true, gutterX = null, orderedLines = emptyList())
        val pList = panelsUseCase.planPanels(SessionId("s"), PageNumber(0), brokenTwoCol, PdfRect(0f, 0f, 600f, 800f), 600, 800)
        assertFalse(engine.detectGutterCalled)
        assertEquals(PanelKind.FULL_WIDTH, pList.single().kind)

        // ReadingPanelPlanner: FULL_WIDTH lines outside baseBox and <= 2f clipped height + exact tall slice boundary
        val baseBox = PdfRect(0f, 100f, 600f, 700f)
        val plannerInput = AnalyzedPage(
            page = PageNumber(0),
            pageSize = PdfSize(600f, 800f),
            isTwoColumn = true,
            gutterX = 300f,
            orderedLines = listOf(
                AnalyzedLine(0, makeLine("Above", 20f, 10f, 580f, 50f), ColumnSpan.FULL_WIDTH),
                AnalyzedLine(1, makeLine("Below", 20f, 720f, 580f, 760f), ColumnSpan.FULL_WIDTH),
                AnalyzedLine(2, makeLine("TinyEdge", 20f, 699.5f, 580f, 700f), ColumnSpan.FULL_WIDTH),
                AnalyzedLine(3, makeLine("LeftBody", 40f, 200f, 260f, 220f), ColumnSpan.LEFT_COLUMN),
            ),
        )
        val tinyAndEdgePanels = ReadingPanelPlanner.plan(plannerInput, baseBox, 600, 300)
        assertTrue(tinyAndEdgePanels.isNotEmpty())

        // PageLayoutAnalyzer: empty-chars TextLine filtered out + valley < 8pt + right-heavy unbalanced + multiple valleys + 3 cells right-only
        val narrowValleyPage = PageTextLayout(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            blocks = listOf(
                TextBlock(
                    0,
                    PdfRect(50f, 100f, 550f, 400f),
                    listOf(
                        TextLine("EmptyChars", PdfRect(50f, 90f, 100f, 98f), emptyList()),
                        makeLine("TinyGapA", 50f, 120f, 298f, 132f),
                        makeLine("TinyGapB", 302f, 120f, 550f, 132f), // 4pt valley (< 8pt) and wide lines wait let's keep <= 290 width:
                    ),
                ),
            ),
        )
        assertFalse(PageLayoutAnalyzer.analyze(narrowValleyPage).isTwoColumn)

        val rightHeavyUnbalanced = PageTextLayout(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            blocks = listOf(
                TextBlock(
                    0,
                    PdfRect(50f, 100f, 550f, 300f),
                    listOf(
                        makeLine("L1", 50f, 120f, 220f, 132f),
                        makeLine("R1", 390f, 120f, 550f, 132f),
                        makeLine("R2", 390f, 140f, 550f, 152f),
                        makeLine("R3", 390f, 160f, 550f, 172f),
                    ),
                ),
            ),
        )
        assertFalse(PageLayoutAnalyzer.analyze(rightHeavyUnbalanced).isTwoColumn)

        // Multiple zero-occupancy valleys in center band (one shorter than best, one < 8pt)
        val multiValley = PageTextLayout(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            blocks = listOf(
                TextBlock(
                    0,
                    PdfRect(50f, 100f, 550f, 300f),
                    listOf(
                        makeLine("L1", 50f, 120f, 240f, 132f),
                        makeLine("MidDot", 265f, 120f, 275f, 132f), // leaves valley 241..264 (len 24) and 276..294 (len 19 -> hits len <= bestLen!)
                        makeLine("MidDot2", 295f, 140f, 300f, 152f), // plus valley between 301..303 (<8pt)
                        makeLine("L2", 50f, 160f, 240f, 172f),
                        makeLine("R1", 350f, 120f, 550f, 132f),
                        makeLine("R2", 350f, 140f, 550f, 152f),
                    ),
                ),
            ),
        )
        assertTrue(PageLayoutAnalyzer.analyze(multiValley).isTwoColumn)

        // Two-column page with 3 cells all on the RIGHT side (hasLeft = false)
        val rightOnly3Cells = PageTextLayout(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            blocks = listOf(
                TextBlock(
                    0,
                    PdfRect(50f, 100f, 550f, 300f),
                    listOf(
                        makeLine("L1", 50f, 120f, 240f, 132f),
                        makeLine("L2", 50f, 140f, 240f, 152f),
                        makeLine("R1", 340f, 120f, 550f, 132f),
                        makeLine("R2", 340f, 140f, 550f, 152f),
                        makeLine("C1", 340f, 200f, 390f, 212f),
                        makeLine("C2", 410f, 200f, 460f, 212f),
                        makeLine("C3", 480f, 200f, 550f, 212f),
                    ),
                ),
            ),
        )
        assertTrue(PageLayoutAnalyzer.analyze(rightOnly3Cells).isTwoColumn)

        // TextSelectionEngine: word snapping stopping at whitespace on left & right + FULL_WIDTH preferredColumn / target
        val multiWord = AnalyzedPage(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            isTwoColumn = true,
            gutterX = 300f,
            orderedLines = listOf(
                AnalyzedLine(0, makeLine("foo bar baz", 50f, 100f, 220f, 114f), ColumnSpan.FULL_WIDTH),
            ),
        )
        val snappedMiddleWord = TextSelectionEngine.selectRange(
            multiWord,
            start = PdfPoint(125f, 125f), // slightly below "bar" (within 28pt, tests distance + FULL_WIDTH preferred)
            end = PdfPoint(145f, 125f),
            snapToWords = true,
        )
        assertNotNull(snappedMiddleWord)
        assertTrue(snappedMiddleWord!!.extractedText.contains("bar"))

        // 1) Start/end on whitespace chars (L282, L289) + 2) preferredColumn=LEFT_COLUMN dragging near FULL_WIDTH line (L338)
        val spaceStartEnd = TextSelectionEngine.selectRange(
            multiWord,
            start = PdfPoint(104f, 107f), // space between foo and bar
            end = PdfPoint(168f, 107f),   // space between bar and baz
            snapToWords = true,
        )
        assertEquals("bar", spaceStartEnd?.extractedText)

        val leftPlusFull = AnalyzedPage(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            isTwoColumn = true,
            gutterX = 300f,
            orderedLines = listOf(
                AnalyzedLine(0, makeLine("LeftWord", 50f, 100f, 150f, 114f), ColumnSpan.LEFT_COLUMN),
                AnalyzedLine(1, makeLine("FullCaption", 50f, 140f, 400f, 154f), ColumnSpan.FULL_WIDTH),
            ),
        )
        val crossToFull = TextSelectionEngine.selectRange(
            leftPlusFull,
            start = PdfPoint(80f, 107f),
            end = PdfPoint(200f, 165f), // outside bbox within 28pt of FullCaption -> triggers L338
            snapToWords = false,
        )
        assertNotNull(crossToFull)

        // 4+ narrow lines covering center band completely -> bestStart == -1 (L170)
        val noCenterValley = PageTextLayout(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            blocks = listOf(
                TextBlock(
                    0,
                    PdfRect(50f, 100f, 550f, 300f),
                    listOf(
                        makeLine("L1", 50f, 120f, 220f, 132f),
                        makeLine("L2", 50f, 140f, 220f, 152f),
                        makeLine("MidCover", 180f, 160f, 420f, 172f), // width 240 <= 500*0.58=290, covers center 190..310
                        makeLine("R1", 380f, 120f, 550f, 132f),
                    ),
                ),
            ),
        )
        assertFalse(PageLayoutAnalyzer.analyze(noCenterValley).isTwoColumn)

        // 4 narrow lines leaving only a 4pt valley (< 8pt) -> bestLen < GUTTER_MIN_WIDTH_PT (L170)
        val tooThinValley = PageTextLayout(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            blocks = listOf(
                TextBlock(
                    0,
                    PdfRect(50f, 100f, 550f, 300f),
                    listOf(
                        makeLine("L1", 50f, 120f, 298f, 132f),
                        makeLine("L2", 50f, 140f, 298f, 152f),
                        makeLine("R1", 303f, 120f, 550f, 132f),
                        makeLine("R2", 303f, 140f, 550f, 152f),
                    ),
                ),
            ),
        )
        assertFalse(PageLayoutAnalyzer.analyze(tooThinValley).isTwoColumn)

        // ReadingPanelPlanner L80 (b - t <= 2f clipped interval inside tiny baseBox)
        val tinyBasePanels = ReadingPanelPlanner.plan(
            AnalyzedPage(
                page = PageNumber(0),
                pageSize = PdfSize(600f, 800f),
                isTwoColumn = true,
                gutterX = 300f,
                orderedLines = listOf(AnalyzedLine(0, makeLine("Band", 20f, 100f, 580f, 101.5f), ColumnSpan.FULL_WIDTH)),
            ),
            baseBox = PdfRect(0f, 100f, 600f, 101.5f),
            viewportWidthPx = 600,
            viewportHeightPx = 800,
        )
        assertEquals(1, tinyBasePanels.size)
    }
}
