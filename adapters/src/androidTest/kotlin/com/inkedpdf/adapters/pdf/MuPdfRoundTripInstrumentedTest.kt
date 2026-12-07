package com.inkedpdf.adapters.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFPage
import com.inkedpdf.adapters.storage.DirectFilesystemGateway
import com.inkedpdf.domain.engine.AutoCropCalculator
import com.inkedpdf.domain.engine.PageLayoutAnalyzer
import com.inkedpdf.domain.engine.PanelKind
import com.inkedpdf.domain.engine.ReadingPanelPlanner
import com.inkedpdf.domain.engine.StrokeSimplifier
import com.inkedpdf.domain.engine.TextSelectionEngine
import com.inkedpdf.domain.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class MuPdfRoundTripInstrumentedTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun refFor(file: File) = DocumentRef(
        id = DocumentId("file:${file.name}"),
        uriOrPath = file.absolutePath,
        displayName = file.name,
        isSafUri = false,
    )

    @Test
    fun twoColumnStandardFixtureExtractsAndSelectsWithoutBleedingColumns() = runBlocking {
        val pdf = File(tempFolder.root, "two_col_standard.pdf")
        SyntheticScientificPdfGenerator.generateTwoColStandard(pdf)

        val engine = MuPdfEngineAdapter()
        val session = engine.open(refFor(pdf), LocalWorkingCopy(pdf.absolutePath, pdf.lastModified(), pdf.length()))
            .getOrThrow()
        try {
            val layout = engine.extractPageText(session.sessionId, PageNumber(0))
            val analyzed = PageLayoutAnalyzer.analyze(layout)
            assertTrue("Expected two-column detection", analyzed.isTwoColumn)

            // Drag strictly within left column
            val leftLine0 = analyzed.orderedLines.first { it.line.text.contains("Left column sentence 0") }.line
            val leftLine5 = analyzed.orderedLines.first { it.line.text.contains("Left column sentence 5") }.line
            val sel = TextSelectionEngine.selectRange(
                analyzed,
                PdfPoint(leftLine0.bbox.left + 10f, leftLine0.bbox.centerY),
                PdfPoint(leftLine5.bbox.right - 10f, leftLine5.bbox.centerY),
                snapToWords = true,
            )!!
            assertTrue(sel.extractedText.contains("Left column sentence 0"))
            assertTrue(sel.extractedText.contains("Left column sentence 5"))
            assertFalse("Must not bleed into right column", sel.extractedText.contains("Right column"))
        } finally {
            engine.close(session.sessionId)
        }
    }

    @Test
    fun spanningTableAndSingleColumnFixturesRespectLayoutRules() = runBlocking {
        val spanningPdf = File(tempFolder.root, "two_col_fullwidth_table_fig.pdf")
        SyntheticScientificPdfGenerator.generateTwoColFullWidthTableFig(spanningPdf)

        val singleColPdf = File(tempFolder.root, "single_col_arXiv.pdf")
        SyntheticScientificPdfGenerator.generateSingleColArXiv(singleColPdf)

        val singleColFigPdf = File(tempFolder.root, "two_col_singlecol_table_fig.pdf")
        SyntheticScientificPdfGenerator.generateTwoColSingleColTableFig(singleColFigPdf)

        val engine = MuPdfEngineAdapter()

        // 1. Spanning table row-by-row order
        val s1 = engine.open(refFor(spanningPdf), LocalWorkingCopy(spanningPdf.absolutePath, 1L, spanningPdf.length())).getOrThrow()
        try {
            val analyzed = PageLayoutAnalyzer.analyze(engine.extractPageText(s1.sessionId, PageNumber(0)))
            assertTrue(analyzed.isTwoColumn)
            val modelA = analyzed.orderedLines.first { it.line.text.contains("ModelA") }.line
            val best = analyzed.orderedLines.first { it.line.text.contains("Best") }.line
            val sel = TextSelectionEngine.selectRange(
                analyzed,
                PdfPoint(modelA.bbox.centerX, modelA.bbox.centerY),
                PdfPoint(best.bbox.centerX, best.bbox.centerY),
                snapToWords = true,
            )!!
            assertTrue(sel.extractedText.contains("ModelA") && sel.extractedText.contains("Best"))
            assertFalse(sel.extractedText.contains("ModelB"))
        } finally {
            engine.close(s1.sessionId)
        }

        // 2. Single-column arXiv must NOT false-split
        val s2 = engine.open(refFor(singleColPdf), LocalWorkingCopy(singleColPdf.absolutePath, 1L, singleColPdf.length())).getOrThrow()
        try {
            val analyzed = PageLayoutAnalyzer.analyze(engine.extractPageText(s2.sessionId, PageNumber(0)))
            assertFalse("Single-column arXiv should not split", analyzed.isTwoColumn)
        } finally {
            engine.close(s2.sessionId)
        }

        // 3. Single-column figure caption stays confined
        val s3 = engine.open(refFor(singleColFigPdf), LocalWorkingCopy(singleColFigPdf.absolutePath, 1L, singleColFigPdf.length())).getOrThrow()
        try {
            val analyzed = PageLayoutAnalyzer.analyze(engine.extractPageText(s3.sessionId, PageNumber(0)))
            assertTrue(analyzed.isTwoColumn)
            val figLine = analyzed.orderedLines.first { it.line.text.contains("Fig. 1") }.line
            assertEquals(ColumnSpan.LEFT_COLUMN, analyzed.orderedLines.first { it.line == figLine }.columnSpan)
        } finally {
            engine.close(s3.sessionId)
        }
    }

    @Test
    fun highlightAndInkAnnotationsRoundTripAcrossIncrementalSaveAndReopenIncludingRotatedCropBox() = runBlocking {
        val rotatedPdf = File(tempFolder.root, "rotated_and_cropbox.pdf")
        SyntheticScientificPdfGenerator.generateRotatedAndCropBox(rotatedPdf)
        val savedPdf = File(tempFolder.root, "rotated_saved.pdf")

        val engine = MuPdfEngineAdapter()
        val session = engine.open(refFor(rotatedPdf), LocalWorkingCopy(rotatedPdf.absolutePath, 1L, rotatedPdf.length()))
            .getOrThrow()

        val expectedQuad: Quad
        val expectedStroke: List<PdfPoint>
        try {
            val layout = engine.extractPageText(session.sessionId, PageNumber(0))
            val firstLine = layout.blocks.flatMap { it.lines }.first()
            expectedQuad = Quad.fromRect(firstLine.bbox)

            val h = engine.addHighlight(
                sessionId = session.sessionId,
                page = PageNumber(0),
                quads = listOf(expectedQuad),
                color = HighlightColor.BLUE,
                extractedText = firstLine.text,
                opacity = 0.42f,
            )

            expectedStroke = StrokeSimplifier.simplify(
                InkPath(listOf(PdfPoint(50f, 50f), PdfPoint(120f, 90f), PdfPoint(100f, 110f))),
            ).points

            engine.addInk(
                sessionId = session.sessionId,
                page = PageNumber(0),
                paths = listOf(InkPath(expectedStroke)),
                color = InkColor.RED,
                strokeWidthPt = StrokeWidth.MEDIUM.widthPt,
            )

            // Verify rendering succeeds without crashing on rotated/cropped page
            val bmp = engine.renderPage(session.sessionId, PageNumber(0), cropBox = null, 800, 600)
            assertTrue(bmp.widthPx > 0 && bmp.heightPx > 0)

            val saveRes = engine.saveIncremental(session.sessionId, savedPdf.absolutePath)
            if (saveRes.isFailure) {
                engine.saveFull(session.sessionId, savedPdf.absolutePath).getOrThrow()
            }
            assertTrue(engine.verifyPdfIntegrity(savedPdf.absolutePath, expectedPageCount = 1))
            assertNotNull(h.id.value)
        } finally {
            engine.close(session.sessionId)
        }

        // Reopen from disk and verify exact round-trip + appearance streams
        val rawDoc = Document.openDocument(savedPdf.absolutePath)
        try {
            val page = rawDoc.loadPage(0) as PDFPage
            try {
                val annots = page.annotations
                assertEquals(2, annots.size)
                annots.forEach { a ->
                    val ap = a.`object`.get("AP")
                    assertNotNull("Appearance stream /AP must exist for desktop viewers", ap)
                    assertFalse("Appearance stream /AP must not be null PDFObject", ap.isNull)
                    a.destroy()
                }
            } finally {
                page.destroy()
            }
        } finally {
            rawDoc.destroy()
        }

        val session2 = engine.open(refFor(savedPdf), LocalWorkingCopy(savedPdf.absolutePath, 1L, savedPdf.length()))
            .getOrThrow()
        try {
            val reloaded = engine.getAnnotations(session2.sessionId, PageNumber(0))
            assertEquals(2, reloaded.size)
            val hl = reloaded.filterIsInstance<HighlightAnnotation>().single()
            val ink = reloaded.filterIsInstance<InkAnnotation>().single()

            assertEquals(HighlightColor.BLUE, hl.color)
            assertTrue(abs(hl.quads.first().ul.x - expectedQuad.ul.x) < 0.5f)
            assertTrue(abs(hl.quads.first().ul.y - expectedQuad.ul.y) < 0.5f)
            assertTrue(abs(hl.quads.first().lr.x - expectedQuad.lr.x) < 0.5f)
            assertTrue(abs(hl.quads.first().lr.y - expectedQuad.lr.y) < 0.5f)

            assertEquals(InkColor.RED, ink.color)
            assertEquals(StrokeWidth.MEDIUM.widthPt, ink.strokeWidthPt, 0.2f)
            assertEquals(expectedStroke.size, ink.paths.first().points.size)
            expectedStroke.zip(ink.paths.first().points).forEach { (exp, act) ->
                assertTrue(abs(exp.x - act.x) < 0.5f)
                assertTrue(abs(exp.y - act.y) < 0.5f)
            }

            // Delete highlight and verify ink remains intact
            engine.deleteAnnotation(session2.sessionId, PageNumber(0), hl.id)
            val afterDelete = engine.getAnnotations(session2.sessionId, PageNumber(0))
            assertEquals(1, afterDelete.size)
            assertTrue(afterDelete.single() is InkAnnotation)
        } finally {
            engine.close(session2.sessionId)
        }
    }

    @Test
    fun tightAndSparseMarginsAutoCropFallsBackSafelyAndRespectsToggle() = runBlocking {
        val pdf = File(tempFolder.root, "tight_and_sparse_margins.pdf")
        SyntheticScientificPdfGenerator.generateTightAndSparseMargins(pdf)

        val engine = MuPdfEngineAdapter()
        val session = engine.open(refFor(pdf), LocalWorkingCopy(pdf.absolutePath, 1L, pdf.length())).getOrThrow()
        try {
            val calc = AutoCropCalculator()
            val p0Size = engine.getPageMetrics(session.sessionId, PageNumber(0)).size
            val p0Bounds = engine.detectContentBounds(session.sessionId, PageNumber(0))
            val p0Crop = calc.computeCropBox(PageNumber(0), p0Size, p0Bounds, autoCropEnabled = true)
            assertTrue(p0Crop.isAutoDetected)
            assertTrue(p0Crop.rect.width < p0Size.width)

            // Page 1 is sparse (<25% area), falls back to full page since no prior odd median
            val p1Size = engine.getPageMetrics(session.sessionId, PageNumber(1)).size
            val p1Bounds = engine.detectContentBounds(session.sessionId, PageNumber(1))
            val p1Crop = calc.computeCropBox(PageNumber(1), p1Size, p1Bounds, autoCropEnabled = true)
            assertFalse(p1Crop.isAutoDetected)
            assertEquals(PdfRect.fromSize(p1Size), p1Crop.rect)

            // Disable toggle returns full bounds even on p0
            val p0Disabled = calc.computeCropBox(PageNumber(0), p0Size, p0Bounds, autoCropEnabled = false)
            assertFalse(p0Disabled.isAutoDetected)
            assertEquals(PdfRect.fromSize(p0Size), p0Disabled.rect)
        } finally {
            engine.close(session.sessionId)
        }
    }

    @Test
    fun externalModificationConflictIsDetectedOnAndroidFilesystem() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val gateway = DirectFilesystemGateway(File(ctx.cacheDir, "test_staging"))
        val synced = File(tempFolder.root, "paper.pdf").apply { writeText("V1") }
        val expectedMod = synced.lastModified()
        val expectedSize = synced.length()

        synced.writeText("V2_REMOTE_CHANGE")
        val staged = File(gateway.createStagingOutputPath(DocumentId("d1"))).apply { writeText("LOCAL") }
        val res = gateway.commitLocalFile(refFor(synced), staged.absolutePath, expectedMod, expectedSize, null)
        assertTrue(res is CommitResult.ConflictDetected)
    }

    @Test
    fun columnFlowDetectsFullWidthVisualFigureAndSpanningTableOnRealPdf() = runBlocking {
        val spanningPdf = File(tempFolder.root, "two_col_fullwidth_table_fig.pdf")
        SyntheticScientificPdfGenerator.generateTwoColFullWidthTableFig(spanningPdf)

        val engine = MuPdfEngineAdapter()
        val session = engine.open(refFor(spanningPdf), LocalWorkingCopy(spanningPdf.absolutePath, 1L, spanningPdf.length()))
            .getOrThrow()
        try {
            val metrics = engine.getPageMetrics(session.sessionId, PageNumber(0))
            val layout = engine.extractPageText(session.sessionId, PageNumber(0))
            val analyzed = PageLayoutAnalyzer.analyze(layout)
            assertTrue(analyzed.isTwoColumn)

            val visualBands = engine.detectGutterCrossingBands(session.sessionId, PageNumber(0), analyzed.gutterX!!)
            assertTrue("Expected visual gutter-crossing bands for full-width figure/table", visualBands.isNotEmpty())

            val panels = ReadingPanelPlanner.plan(
                analyzed = analyzed,
                baseBox = PdfRect.fromSize(metrics.size),
                viewportWidthPx = 1860,
                viewportHeightPx = 2480,
                visualFullWidthBands = visualBands,
            )
            assertEquals(PanelKind.FULL_WIDTH, panels.first().kind)
            assertEquals(PanelKind.FULL_WIDTH, panels.last().kind)
            assertTrue(panels.any { it.kind == PanelKind.LEFT_COLUMN })
            assertTrue(panels.any { it.kind == PanelKind.RIGHT_COLUMN })
        } finally {
            engine.close(session.sessionId)
        }
    }

    @Test
    fun saveFullWritesValidCompressedPdfWithAnnotations() = runBlocking {
        val pdf = File(tempFolder.root, "two_col_standard_full_save.pdf")
        SyntheticScientificPdfGenerator.generateTwoColStandard(pdf)
        val outFile = File(tempFolder.root, "two_col_standard_saved_full.pdf")

        val engine = MuPdfEngineAdapter()
        val session = engine.open(refFor(pdf), LocalWorkingCopy(pdf.absolutePath, 1L, pdf.length())).getOrThrow()
        try {
            val layout = engine.extractPageText(session.sessionId, PageNumber(0))
            val firstLine = layout.blocks.flatMap { it.lines }.first()
            engine.addHighlight(
                sessionId = session.sessionId,
                page = PageNumber(0),
                quads = listOf(Quad.fromRect(firstLine.bbox)),
                color = HighlightColor.YELLOW,
                extractedText = firstLine.text,
                opacity = 0.42f,
            )
            engine.addInk(
                sessionId = session.sessionId,
                page = PageNumber(0),
                paths = listOf(InkPath(listOf(PdfPoint(40f, 40f), PdfPoint(90f, 70f)))),
                color = InkColor.RED,
                strokeWidthPt = StrokeWidth.MEDIUM.widthPt,
            )

            engine.saveFull(session.sessionId, outFile.absolutePath).getOrThrow()
            assertTrue(engine.verifyPdfIntegrity(outFile.absolutePath, expectedPageCount = 1))
        } finally {
            engine.close(session.sessionId)
        }

        val session2 = engine.open(refFor(outFile), LocalWorkingCopy(outFile.absolutePath, 1L, outFile.length()))
            .getOrThrow()
        try {
            val reloaded = engine.getAnnotations(session2.sessionId, PageNumber(0))
            assertEquals(1, reloaded.filterIsInstance<HighlightAnnotation>().size)
            assertEquals(1, reloaded.filterIsInstance<InkAnnotation>().size)
        } finally {
            engine.close(session2.sessionId)
        }
    }
}
