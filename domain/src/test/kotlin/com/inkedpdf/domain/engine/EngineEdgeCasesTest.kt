package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class EngineEdgeCasesTest {

    private fun makeLine(text: String, left: Float, top: Float, right: Float, bottom: Float): TextLine {
        val w = (right - left) / text.length.coerceAtLeast(1)
        val chars = text.mapIndexed { idx, ch ->
            val r = PdfRect(left + idx * w, top, left + (idx + 1) * w, bottom)
            TextChar(ch, Quad.fromRect(r), r)
        }
        return TextLine(text, PdfRect(left, top, right, bottom), chars)
    }

    @Test
    fun `AutoCropCalculator covers zero page area, empty bounds, even and odd parity median, and fallback edge cases`() {
        val calc = AutoCropCalculator(paddingPt = 10f, minContentAreaRatio = 0.25f)
        val size = PdfSize(400f, 600f)

        // autoCropEnabled = false
        val disabled = calc.computeCropBox(PageNumber(0), size, PdfRect(50f, 50f, 350f, 550f), autoCropEnabled = false)
        assertFalse(disabled.isAutoDetected)
        assertEquals(PdfRect.fromSize(size), disabled.rect)

        // Zero-area page size
        val zeroPage = calc.computeCropBox(PageNumber(0), PdfSize(0f, 0f), null, autoCropEnabled = true)
        assertFalse(zeroPage.isAutoDetected)

        // Empty detected bounds with empty history -> full page
        val emptyBounds = calc.computeCropBox(PageNumber(0), size, PdfRect(10f, 10f, 10f, 50f), autoCropEnabled = true)
        assertFalse(emptyBounds.isAutoDetected)

        // Build even-page history of size 2 (tests even median) and odd-page history of size 1 (tests odd median)
        calc.computeCropBox(PageNumber(0), size, PdfRect(40f, 40f, 360f, 560f), autoCropEnabled = true)
        calc.computeCropBox(PageNumber(2), size, PdfRect(60f, 60f, 340f, 540f), autoCropEnabled = true)
        calc.computeCropBox(PageNumber(1), size, PdfRect(50f, 50f, 350f, 550f), autoCropEnabled = true)

        // Sparse bounds (< 25%) on even page -> even-count median fallback
        val evenFallback = calc.computeCropBox(PageNumber(4), size, PdfRect(100f, 100f, 120f, 120f), autoCropEnabled = true)
        assertTrue(evenFallback.isAutoDetected)

        // Null bounds on odd page -> odd-count median fallback
        val oddFallback = calc.computeCropBox(PageNumber(3), size, null, autoCropEnabled = true)
        assertTrue(oddFallback.isAutoDetected)

        // Reset clears both histories
        calc.reset()
        val postReset = calc.computeCropBox(PageNumber(0), size, null, autoCropEnabled = true)
        assertFalse(postReset.isAutoDetected)
    }

    @Test
    fun `StrokeSimplifier covers small point counts, duplicate endpoints, and sharp corner RDP splitting`() {
        assertEquals(0, StrokeSimplifier.simplify(InkPath(emptyList())).points.size)
        assertEquals(1, StrokeSimplifier.simplify(InkPath(listOf(PdfPoint(1f, 2f)))).points.size)
        assertEquals(2, StrokeSimplifier.simplify(InkPath(listOf(PdfPoint(1f, 2f), PdfPoint(3f, 4f)))).points.size)

        // Start == End (len < 1e-6f in perpendicularDistance) with an excursion point in the middle
        val loop = InkPath(listOf(PdfPoint(0f, 0f), PdfPoint(10f, 10f), PdfPoint(0f, 0f)))
        val loopSimplified = StrokeSimplifier.simplify(loop, epsilonPt = 1f)
        assertEquals(3, loopSimplified.points.size)

        // Coincident stationary points all within epsilon collapse to endpoints
        val tinyLoop = InkPath(listOf(PdfPoint(0f, 0f), PdfPoint(0.1f, 0.1f), PdfPoint(0f, 0f)))
        assertEquals(2, StrokeSimplifier.simplify(tinyLoop, epsilonPt = 1f).points.size)
    }

    @Test
    fun `PageLayoutAnalyzer covers empty layout, header-only pages, narrow pages, unbalanced columns, multi-cell tables, and row ordering`() {
        val pageSize = PdfSize(612f, 792f)

        // Empty layout
        val empty = PageLayoutAnalyzer.analyze(PageTextLayout(PageNumber(0), pageSize, emptyList()))
        assertFalse(empty.isTwoColumn)
        assertTrue(empty.orderedLines.isEmpty())

        // Lines strictly in header/footer (<5% Y) fall back to allLines; narrow content < 120f skips gutter
        val headerOnly = PageTextLayout(
            PageNumber(0),
            pageSize,
            listOf(TextBlock(0, PdfRect(20f, 10f, 100f, 22f), listOf(makeLine("Header", 20f, 10f, 100f, 22f)))),
        )
        val analyzedHeader = PageLayoutAnalyzer.analyze(headerOnly)
        assertFalse(analyzedHeader.isTwoColumn)
        assertEquals(1, analyzedHeader.orderedLines.size)

        // < 4 narrow lines -> not two-column
        val threeLines = PageTextLayout(
            PageNumber(0),
            pageSize,
            listOf(
                TextBlock(
                    0,
                    PdfRect(50f, 100f, 550f, 160f),
                    listOf(
                        makeLine("Left", 50f, 100f, 250f, 112f),
                        makeLine("SameRowRight", 350f, 100f, 550f, 112f),
                        makeLine("NextRow", 50f, 140f, 250f, 152f),
                    ),
                ),
            ),
        )
        val analyzedThree = PageLayoutAnalyzer.analyze(threeLines)
        assertFalse(analyzedThree.isTwoColumn)
        assertEquals(listOf("Left", "SameRowRight", "NextRow"), analyzedThree.orderedLines.map { it.line.text })

        // Unbalanced narrow lines: valley exists, >= 4 narrow lines, but all right-of-gutter lines < 2 -> null gutter
        val leftHeavy = PageTextLayout(
            PageNumber(0),
            pageSize,
            listOf(
                TextBlock(
                    0,
                    PdfRect(50f, 100f, 550f, 260f),
                    listOf(
                        makeLine("WideTitleSpanningPage", 50f, 90f, 550f, 104f),
                        makeLine("L1", 50f, 120f, 220f, 132f),
                        makeLine("L2", 50f, 140f, 220f, 152f),
                        makeLine("L3", 50f, 160f, 220f, 172f),
                        makeLine("R1", 390f, 120f, 550f, 132f),
                    ),
                ),
            ),
        )
        assertFalse(PageLayoutAnalyzer.analyze(leftHeavy).isTwoColumn)

        // Two-column page with: trailing FULL_WIDTH title/footer + multi-cell table spanning gutter + 3 cells on one side (not table) + identical top tie-breaks
        val mixedTwoCol = PageTextLayout(
            PageNumber(0),
            pageSize,
            listOf(
                TextBlock(
                    0,
                    PdfRect(40f, 80f, 570f, 650f),
                    listOf(
                        // Left & right column lines sharing exact top = 120f
                        makeLine("Ltop1", 40f, 120f, 280f, 132f),
                        makeLine("Ltop2", 45f, 120f, 275f, 132f),
                        makeLine("Rtop1", 330f, 120f, 570f, 132f),
                        makeLine("Rtop2", 335f, 120f, 565f, 132f),
                        // 3 cells all on the LEFT side (hasRight = false -> should stay LEFT_COLUMN)
                        makeLine("C1", 40f, 200f, 90f, 212f),
                        makeLine("C2", 110f, 200f, 160f, 212f),
                        makeLine("C3", 180f, 200f, 230f, 212f),
                        // 3 cells spanning gutter (hasLeft && hasRight -> FULL_WIDTH)
                        makeLine("T1", 40f, 300f, 150f, 312f),
                        makeLine("T2", 200f, 300f, 290f, 312f),
                        makeLine("T3", 360f, 300f, 540f, 312f),
                        // Lower left + right
                        makeLine("Lbot", 40f, 400f, 280f, 412f),
                        makeLine("Rbot", 330f, 400f, 570f, 412f),
                        // Trailing full-width summary line at very end (covers trailing flushFullWidth)
                        makeLine("TrailingFullWidthCaption", 40f, 500f, 570f, 512f),
                    ),
                ),
            ),
        )
        val analyzedMixed = PageLayoutAnalyzer.analyze(mixedTwoCol)
        assertTrue(analyzedMixed.isTwoColumn)
        assertEquals(ColumnSpan.FULL_WIDTH, analyzedMixed.orderedLines.last().columnSpan)
        assertTrue(analyzedMixed.orderedLines.any { it.line.text == "T2" && it.columnSpan == ColumnSpan.FULL_WIDTH })
    }

    @Test
    fun `TextSelectionEngine covers empty lines, out-of-range misses, reverse drag, same-row join, whitespace-only null, and column inertia`() {
        val pageSize = PdfSize(612f, 792f)
        val emptyAnalyzed = AnalyzedPage(PageNumber(0), pageSize, isTwoColumn = false, gutterX = null, orderedLines = emptyList())
        assertNull(TextSelectionEngine.selectRange(emptyAnalyzed, PdfPoint(10f, 10f), PdfPoint(20f, 20f)))

        val spaceLine = makeLine("   ", 50f, 80f, 90f, 92f)
        val col1Line = makeLine("HelloWorld", 50f, 120f, 200f, 132f)
        val col2SameRow = makeLine("RightCol", 330f, 120f, 450f, 132f)
        val col1NextRow = makeLine("NextLine", 50f, 150f, 160f, 162f)
        val analyzed = AnalyzedPage(
            page = PageNumber(0),
            pageSize = pageSize,
            isTwoColumn = true,
            gutterX = 300f,
            orderedLines = listOf(
                AnalyzedLine(0, spaceLine, ColumnSpan.LEFT_COLUMN),
                AnalyzedLine(1, col1Line, ColumnSpan.LEFT_COLUMN),
                AnalyzedLine(2, col1NextRow, ColumnSpan.LEFT_COLUMN),
                AnalyzedLine(3, col2SameRow, ColumnSpan.RIGHT_COLUMN),
            ),
        )

        // Start > 28pt away from every char -> returns null
        assertNull(TextSelectionEngine.selectRange(analyzed, PdfPoint(580f, 700f), PdfPoint(590f, 700f)))

        // Whitespace-only selection with snapToWords = false -> text.isEmpty() returns null
        assertNull(TextSelectionEngine.selectRange(analyzed, PdfPoint(55f, 86f), PdfPoint(80f, 86f), snapToWords = false))

        // Reverse drag across NextLine -> Col1Line (snapToWords = true), with end outside bbox triggering startHit fallback or distance hit
        val rev = TextSelectionEngine.selectRange(
            analyzed,
            start = PdfPoint(140f, 156f),
            end = PdfPoint(55f, 126f),
            snapToWords = true,
        )
        assertNotNull(rev)
        assertTrue(rev!!.extractedText.contains("\n"))

        // Drag from near col1 to slightly outside col1 (distance search + column inertia against RightCol)
        val endFarAwayFallback = TextSelectionEngine.selectRange(
            analyzed,
            start = PdfPoint(340f, 126f),
            end = PdfPoint(590f, 760f),
            snapToWords = false,
        )
        assertEquals("R", endFarAwayFallback?.extractedText)

        // Start slightly outside char bbox (within 28pt) and end near RightCol while preferredColumn is LEFT_COLUMN
        val nearMiss = TextSelectionEngine.selectRange(
            analyzed,
            start = PdfPoint(155f, 175f), // 13pt below col1NextRow
            end = PdfPoint(318f, 126f),   // within 28pt of RightCol, tests preferredColumn penalty branch
            snapToWords = false,
        )
        assertNotNull(nearMiss)
    }

    @Test
    fun `ReadingPanelPlanner covers single-column slicing, empty two-column fallback, interval merging, and edge bands`() {
        val pageSize = PdfSize(600f, 1400f)
        val fullBox = PdfRect.fromSize(pageSize)

        // Single-column tall page -> multiple FULL_WIDTH panels with overlap
        val singleAnalyzed = AnalyzedPage(PageNumber(0), pageSize, isTwoColumn = false, gutterX = null, orderedLines = emptyList())
        val sliced = ReadingPanelPlanner.plan(singleAnalyzed, fullBox, viewportWidthPx = 600, viewportHeightPx = 500)
        assertTrue(sliced.size >= 3)
        assertTrue(sliced.all { it.kind == PanelKind.FULL_WIDTH })

        // mergeIntervals empty and overlapping cases
        assertTrue(ReadingPanelPlanner.mergeIntervals(emptyList(), 10f).isEmpty())
        val merged = ReadingPanelPlanner.mergeIntervals(
            listOf(YInterval(100f, 200f), YInterval(205f, 250f), YInterval(400f, 450f)),
            maxGapPt = 10f,
        )
        assertEquals(2, merged.size)

        // Two-column with NO full-width bands AND empty orderedLines -> falls back to single FULL_WIDTH panel
        val emptyTwoCol = AnalyzedPage(PageNumber(1), pageSize, isTwoColumn = true, gutterX = 300f, orderedLines = emptyList())
        val fallbackPanels = ReadingPanelPlanner.plan(emptyTwoCol, fullBox, 600, 800)
        assertEquals(1, fallbackPanels.size)
        assertEquals(PanelKind.FULL_WIDTH, fallbackPanels.single().kind)

        // Two-column with top full-width band (fw.top <= cursorY + 4f), bottom full-width band, out-of-bounds visual band, and tiny clipped band
        val lines = listOf(
            AnalyzedLine(0, makeLine("TitleAtTop", 20f, 2f, 580f, 20f), ColumnSpan.FULL_WIDTH),
            AnalyzedLine(1, makeLine("OnlyRightAbove", 320f, 100f, 560f, 120f), ColumnSpan.RIGHT_COLUMN),
            AnalyzedLine(2, makeLine("OnlyLeftBelow", 40f, 300f, 260f, 320f), ColumnSpan.LEFT_COLUMN),
            AnalyzedLine(3, makeLine("BottomFull", 20f, 1380f, 580f, 1398f), ColumnSpan.FULL_WIDTH),
        )
        val analyzed = AnalyzedPage(PageNumber(2), pageSize, isTwoColumn = true, gutterX = 300f, orderedLines = lines)
        val panels = ReadingPanelPlanner.plan(
            analyzed = analyzed,
            baseBox = fullBox,
            viewportWidthPx = 600,
            viewportHeightPx = 800,
            visualFullWidthBands = listOf(
                YInterval(-50f, -10f),     // outside baseBox top
                YInterval(1500f, 1600f),  // outside baseBox bottom
                YInterval(200f, 240f),    // valid middle full-width figure
            ),
        )
        assertTrue(panels.any { it.kind == PanelKind.RIGHT_COLUMN })
        assertTrue(panels.any { it.kind == PanelKind.LEFT_COLUMN })
        assertTrue(panels.any { it.kind == PanelKind.FULL_WIDTH })
    }
}
