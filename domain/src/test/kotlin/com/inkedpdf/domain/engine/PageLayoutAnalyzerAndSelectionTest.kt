package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class PageLayoutAnalyzerAndSelectionTest {

    private fun makeLine(
        text: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ): TextLine {
        val len = text.length.coerceAtLeast(1)
        val charW = (right - left) / len
        val chars = text.mapIndexed { idx, ch ->
            val cl = left + idx * charW
            val cr = cl + charW
            val rect = PdfRect(cl, top, cr, bottom)
            TextChar(char = ch, quad = Quad.fromRect(rect), bbox = rect)
        }
        return TextLine(text = text, bbox = PdfRect(left, top, right, bottom), chars = chars)
    }

    private fun makeBlock(id: Int, lines: List<TextLine>): TextBlock {
        val union = lines.map { it.bbox }.reduce { acc, r -> acc.union(r) }
        return TextBlock(id = id, bbox = union, lines = lines)
    }

    private fun buildStandardTwoColPage(): PageTextLayout {
        // Page: 612 x 792 pt. Left col: 54..290, Gutter: 290..322, Right col: 322..558
        val leftLines = (0..12).map { i ->
            val y = 140f + i * 16f
            makeLine("Left column line $i text", 54f, y, 290f, y + 11f)
        }
        val rightLines = (0..12).map { i ->
            val y = 140f + i * 16f
            makeLine("Right column line $i text", 322f, y, 558f, y + 11f)
        }
        return PageTextLayout(
            page = PageNumber(0),
            pageSize = PdfSize(612f, 792f),
            blocks = listOf(makeBlock(1, leftLines), makeBlock(2, rightLines)),
        )
    }

    @Test
    fun `pure two-column IEEE body never leaks from column 1 into column 2 when dragging down`() {
        val layout = buildStandardTwoColPage()
        val analyzed = PageLayoutAnalyzer.analyze(layout)

        assertTrue(analyzed.isTwoColumn)
        val selection = TextSelectionEngine.selectRange(
            analyzed = analyzed,
            start = PdfPoint(80f, 145f),
            end = PdfPoint(260f, 305f),
            snapToWords = true,
        )
        assertNotNull(selection)
        val text = selection!!.extractedText
        assertTrue(text.contains("Left column line 0"))
        assertTrue(text.contains("Left column line 10"))
        assertFalse("Must not leak into right column: $text", text.contains("Right column"))
    }

    @Test
    fun `cross-column drag from bottom of column 1 to top of column 2 selects exact reading order`() {
        val layout = buildStandardTwoColPage()
        val analyzed = PageLayoutAnalyzer.analyze(layout)

        val selection = TextSelectionEngine.selectRange(
            analyzed = analyzed,
            start = PdfPoint(60f, 322f), // line 11 of left col
            end = PdfPoint(505f, 160f),  // past "1" on line 1 of right col
            snapToWords = true,
        )!!
        val lines = selection.extractedText.lines()
        assertTrue(lines.first().contains("Left column line 11"))
        assertTrue(lines.any { it.contains("Left column line 12") })
        assertTrue(lines.any { it.contains("Right column line 0") })
        assertTrue(lines.last().contains("Right column line 1"))
    }

    @Test
    fun `full-width title and abstract above two-column body preserves full-width then left then right order`() {
        val title = makeBlock(
            1,
            listOf(
                makeLine("A Novel Method for E-Ink Paper Reading", 72f, 60f, 540f, 80f),
                makeLine("Abstract: This paper presents an efficient", 72f, 95f, 540f, 108f),
                makeLine("architecture for scientific PDF markup.", 72f, 110f, 540f, 123f),
            ),
        )
        val leftBody = makeBlock(
            2,
            (0..6).map { i -> makeLine("Left intro line $i content", 54f, 150f + i * 16f, 290f, 161f + i * 16f) },
        )
        val rightBody = makeBlock(
            3,
            (0..6).map { i -> makeLine("Right method line $i content", 322f, 150f + i * 16f, 558f, 161f + i * 16f) },
        )
        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(title, leftBody, rightBody)),
        )

        val selection = TextSelectionEngine.selectRange(
            analyzed = analyzed,
            start = PdfPoint(75f, 100f), // inside Abstract
            end = PdfPoint(230f, 170f),  // past "1" inside Left col line 1
            snapToWords = true,
        )!!
        assertTrue(selection.extractedText.contains("Abstract: This paper presents an efficient"))
        assertTrue(selection.extractedText.contains("Left intro line 1"))
        assertFalse(selection.extractedText.contains("Right method"))
    }

    @Test
    fun `full-width spanning table follows row order left-to-right rather than splitting columns`() {
        // Top two-column body
        val leftTop = makeBlock(1, (0..4).map { i -> makeLine("Left top $i", 54f, 80f + i * 16f, 290f, 91f + i * 16f) })
        val rightTop = makeBlock(2, (0..4).map { i -> makeLine("Right top $i", 322f, 80f + i * 16f, 558f, 91f + i * 16f) })

        // Full-width spanning table at bottom (y = 220..280) with side-by-side cells on the SAME row Y
        val tableCaption = makeBlock(3, listOf(makeLine("Table 1: Benchmark comparison across datasets.", 54f, 200f, 558f, 212f)))
        val row1Col1 = makeBlock(4, listOf(makeLine("Model A", 60f, 224f, 180f, 236f)))
        val row1Col2 = makeBlock(5, listOf(makeLine("94.2%", 220f, 224f, 285f, 236f)))
        val row1Col3 = makeBlock(6, listOf(makeLine("12 ms", 330f, 224f, 410f, 236f)))
        val row1Col4 = makeBlock(7, listOf(makeLine("Best", 450f, 224f, 530f, 236f)))

        val row2Col1 = makeBlock(8, listOf(makeLine("Model B", 60f, 244f, 180f, 256f)))
        val row2Col2 = makeBlock(9, listOf(makeLine("89.1%", 220f, 244f, 285f, 256f)))
        val row2Col3 = makeBlock(10, listOf(makeLine("18 ms", 330f, 244f, 410f, 256f)))
        val row2Col4 = makeBlock(11, listOf(makeLine("Base", 450f, 244f, 530f, 256f)))

        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(
                PageNumber(0),
                PdfSize(612f, 792f),
                listOf(leftTop, rightTop, tableCaption, row1Col1, row1Col2, row1Col3, row1Col4, row2Col1, row2Col2, row2Col3, row2Col4),
            ),
        )
        assertTrue(analyzed.isTwoColumn)

        val tableSelection = TextSelectionEngine.selectRange(
            analyzed = analyzed,
            start = PdfPoint(65f, 230f),  // Model A
            end = PdfPoint(520f, 230f),   // Best (same row, right side)
            snapToWords = true,
        )!!
        val selected = tableSelection.extractedText
        assertTrue("Row 1 should include all row 1 cells: $selected", selected.contains("Model A") && selected.contains("94.2%") && selected.contains("12 ms") && selected.contains("Best"))
        assertFalse("Row 1 drag must not pull Row 2 cells in between: $selected", selected.contains("Model B"))
    }

    @Test
    fun `full-width spanning figure caption mid-page splits two-column bands cleanly`() {
        val leftAbove = makeBlock(1, (0..3).map { i -> makeLine("Above left $i", 54f, 80f + i * 16f, 290f, 91f + i * 16f) })
        val rightAbove = makeBlock(2, (0..3).map { i -> makeLine("Above right $i", 322f, 80f + i * 16f, 558f, 91f + i * 16f) })
        val figCaption = makeBlock(3, listOf(makeLine("Figure 2: System overview across the full width of the page.", 54f, 260f, 558f, 272f)))
        val leftBelow = makeBlock(4, (0..3).map { i -> makeLine("Below left $i", 54f, 300f + i * 16f, 290f, 311f + i * 16f) })
        val rightBelow = makeBlock(5, (0..3).map { i -> makeLine("Below right $i", 322f, 300f + i * 16f, 558f, 311f + i * 16f) })

        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(leftAbove, rightAbove, figCaption, leftBelow, rightBelow)),
        )
        val sel = TextSelectionEngine.selectRange(
            analyzed = analyzed,
            start = PdfPoint(60f, 305f),
            end = PdfPoint(250f, 355f),
            snapToWords = true,
        )!!
        assertTrue(sel.extractedText.contains("Below left 0"))
        assertFalse(sel.extractedText.contains("Below right"))
        assertFalse(sel.extractedText.contains("Above right"))
    }

    @Test
    fun `single-column figure caption inside left column stays confined to left column`() {
        val leftProse = makeBlock(1, (0..4).map { i -> makeLine("Left prose $i", 54f, 80f + i * 16f, 290f, 91f + i * 16f) })
        val leftFigCaption = makeBlock(2, listOf(makeLine("Fig. 1: Left column chart.", 54f, 220f, 288f, 232f)))
        val rightProse = makeBlock(3, (0..8).map { i -> makeLine("Right prose $i", 322f, 80f + i * 16f, 558f, 91f + i * 16f) })

        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(leftProse, leftFigCaption, rightProse)),
        )
        assertTrue(analyzed.isTwoColumn)

        val sel = TextSelectionEngine.selectRange(
            analyzed = analyzed,
            start = PdfPoint(60f, 148f),
            end = PdfPoint(250f, 226f),
            snapToWords = true,
        )!!
        assertTrue(sel.extractedText.contains("Fig. 1: Left column chart."))
        assertFalse(sel.extractedText.contains("Right prose"))
    }

    @Test
    fun `running headers and footers do not break gutter detection`() {
        val header = makeBlock(0, listOf(makeLine("IEEE TRANSACTIONS ON E-INK SYSTEMS, VOL. 12", 54f, 18f, 558f, 28f)))
        val footer = makeBlock(99, listOf(makeLine("Authorized licensed use limited to Bigme reader.", 54f, 765f, 558f, 775f)))
        val body = buildStandardTwoColPage()

        val analyzed = PageLayoutAnalyzer.analyze(
            body.copy(blocks = listOf(header) + body.blocks + listOf(footer)),
        )
        assertTrue("Running header/footer must not break two-column detection", analyzed.isTwoColumn)
    }

    @Test
    fun `single-column Springer or arXiv preprint is never falsely split into two columns`() {
        val lines = (0..18).map { i ->
            val y = 90f + i * 18f
            makeLine("Single column scientific prose sentence number $i with wide line width.", 72f, y, 540f, y + 11f)
        }
        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(makeBlock(1, lines))),
        )
        assertFalse("Single column page must not be classified as two-column", analyzed.isTwoColumn)
    }

    @Test
    fun `word-boundary snapping expands partial drag inside words to whole words`() {
        val line = makeLine("quantum entanglement experiment", 72f, 100f, 380f, 114f)
        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(makeBlock(1, listOf(line)))),
        )
        // Drag inside "entanglement" (from ~char 11 to ~char 16)
        val charW = (380f - 72f) / "quantum entanglement experiment".length
        val sel = TextSelectionEngine.selectRange(
            analyzed = analyzed,
            start = PdfPoint(72f + 11f * charW, 107f),
            end = PdfPoint(72f + 16f * charW, 107f),
            snapToWords = true,
        )!!
        assertEquals("entanglement", sel.extractedText)
        assertEquals(1, sel.quads.size)
    }
}
