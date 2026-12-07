package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class ReadingPanelPlannerTest {

    private fun makeLine(text: String, l: Float, t: Float, r: Float, b: Float): TextLine {
        val cw = (r - l) / text.length.coerceAtLeast(1)
        val chars = text.mapIndexed { idx, ch ->
            val rect = PdfRect(l + idx * cw, t, l + (idx + 1) * cw, b)
            TextChar(ch, Quad.fromRect(rect), rect)
        }
        return TextLine(text, PdfRect(l, t, r, b), chars)
    }

    private fun makeBlock(id: Int, lines: List<TextLine>): TextBlock =
        TextBlock(id, lines.map { it.bbox }.reduce { a, b -> a.union(b) }, lines)

    @Test
    fun `two-column page with full-width abstract emits full-width panel first then left then right slices`() {
        val titleAbstract = makeBlock(
            1,
            listOf(
                makeLine("Paper Title Spanning Both Columns", 54f, 60f, 558f, 80f),
                makeLine("Abstract: Single-column summary spanning full width.", 54f, 92f, 558f, 108f),
                makeLine("Second line of abstract across the gutter.", 54f, 112f, 558f, 126f),
            ),
        )
        val leftBody = makeBlock(
            2,
            (0..22).map { i -> makeLine("Left col line $i", 54f, 160f + i * 24f, 290f, 174f + i * 24f) },
        )
        val rightBody = makeBlock(
            3,
            (0..22).map { i -> makeLine("Right col line $i", 322f, 160f + i * 24f, 558f, 174f + i * 24f) },
        )

        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(titleAbstract, leftBody, rightBody)),
        )
        val baseBox = PdfRect(42f, 48f, 570f, 744f)
        // Portrait viewport aspect 1.33 -> colWidth ~264, sliceH ~351
        val panels = ReadingPanelPlanner.plan(
            analyzed = analyzed,
            baseBox = baseBox,
            viewportWidthPx = 1860,
            viewportHeightPx = 2480,
            visualFullWidthBands = emptyList(),
        )

        assertTrue("Expected >= 5 panels, got ${panels.size}", panels.size >= 5)
        assertEquals(PanelKind.FULL_WIDTH, panels.first().kind)
        assertEquals(baseBox.left, panels.first().rect.left, 0.1f)
        assertEquals(baseBox.right, panels.first().rect.right, 0.1f)
        assertTrue(panels.first().rect.bottom >= 126f)

        val bodyPanels = panels.drop(1)
        val firstRightIdx = bodyPanels.indexOfFirst { it.kind == PanelKind.RIGHT_COLUMN }
        val lastLeftIdx = bodyPanels.indexOfLast { it.kind == PanelKind.LEFT_COLUMN }
        assertTrue("All left panels must precede right panels", lastLeftIdx in 0 until firstRightIdx)
        // Ensure vertical overlap between consecutive slices in same column
        assertTrue(bodyPanels[1].rect.top < bodyPanels[0].rect.bottom)
    }

    @Test
    fun `purely visual full-width figure mid-page stays intact as full-width panel splitting two-column bands`() {
        val leftAbove = makeBlock(1, (0..4).map { i -> makeLine("Left above $i", 54f, 80f + i * 20f, 290f, 92f + i * 20f) })
        val rightAbove = makeBlock(2, (0..4).map { i -> makeLine("Right above $i", 322f, 80f + i * 20f, 558f, 92f + i * 20f) })
        // Purely graphical figure at y = 240..360 (no text across gutter!)
        val visualFig = YInterval(top = 240f, bottom = 360f)
        val leftBelow = makeBlock(3, (0..4).map { i -> makeLine("Left below $i", 54f, 400f + i * 20f, 290f, 412f + i * 20f) })
        val rightBelow = makeBlock(4, (0..4).map { i -> makeLine("Right below $i", 322f, 400f + i * 20f, 558f, 412f + i * 20f) })

        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(leftAbove, rightAbove, leftBelow, rightBelow)),
        )
        val baseBox = PdfRect(42f, 60f, 570f, 720f)
        val panels = ReadingPanelPlanner.plan(
            analyzed = analyzed,
            baseBox = baseBox,
            viewportWidthPx = 1860,
            viewportHeightPx = 2480,
            visualFullWidthBands = listOf(visualFig),
        )

        val kinds = panels.map { it.kind }
        assertEquals(
            listOf(
                PanelKind.LEFT_COLUMN,
                PanelKind.RIGHT_COLUMN,
                PanelKind.FULL_WIDTH,
                PanelKind.LEFT_COLUMN,
                PanelKind.RIGHT_COLUMN,
            ),
            kinds,
        )
        val figPanel = panels[2]
        assertEquals(baseBox.left, figPanel.rect.left, 0.1f)
        assertEquals(baseBox.right, figPanel.rect.right, 0.1f)
        assertTrue(figPanel.rect.top <= 240f && figPanel.rect.bottom >= 360f)
    }

    @Test
    fun `full-width spanning table at bottom is emitted intact after both columns above it`() {
        val leftTop = makeBlock(1, (0..4).map { i -> makeLine("Left $i", 54f, 80f + i * 20f, 290f, 92f + i * 20f) })
        val rightTop = makeBlock(2, (0..4).map { i -> makeLine("Right $i", 322f, 80f + i * 20f, 558f, 92f + i * 20f) })
        val tableCaption = makeBlock(3, listOf(makeLine("Table 1: Summary metrics.", 54f, 250f, 558f, 264f)))
        val r1c1 = makeBlock(4, listOf(makeLine("M1", 60f, 276f, 150f, 288f)))
        val r1c2 = makeBlock(5, listOf(makeLine("99%", 200f, 276f, 280f, 288f)))
        val r1c3 = makeBlock(6, listOf(makeLine("10ms", 330f, 276f, 400f, 288f)))
        val r1c4 = makeBlock(7, listOf(makeLine("OK", 460f, 276f, 520f, 288f)))

        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(leftTop, rightTop, tableCaption, r1c1, r1c2, r1c3, r1c4)),
        )
        val panels = ReadingPanelPlanner.plan(
            analyzed = analyzed,
            baseBox = PdfRect(42f, 60f, 570f, 700f),
            viewportWidthPx = 1860,
            viewportHeightPx = 2480,
            visualFullWidthBands = emptyList(),
        )

        assertEquals(PanelKind.LEFT_COLUMN, panels[0].kind)
        assertEquals(PanelKind.RIGHT_COLUMN, panels[1].kind)
        assertEquals(PanelKind.FULL_WIDTH, panels[2].kind)
        assertTrue(panels[2].rect.top <= 250f && panels[2].rect.bottom >= 288f)
    }

    @Test
    fun `single-column figure caption inside left column does not split into full-width panel`() {
        val leftProse = makeBlock(1, (0..4).map { i -> makeLine("Left $i", 54f, 80f + i * 20f, 290f, 92f + i * 20f) })
        val leftCaption = makeBlock(2, listOf(makeLine("Fig. 1: Left only.", 54f, 220f, 285f, 234f)))
        val rightProse = makeBlock(3, (0..7).map { i -> makeLine("Right $i", 322f, 80f + i * 20f, 558f, 92f + i * 20f) })

        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(leftProse, leftCaption, rightProse)),
        )
        val panels = ReadingPanelPlanner.plan(
            analyzed = analyzed,
            baseBox = PdfRect(42f, 60f, 570f, 700f),
            viewportWidthPx = 1860,
            viewportHeightPx = 2480,
            visualFullWidthBands = emptyList(),
        )

        assertFalse(panels.any { it.kind == PanelKind.FULL_WIDTH })
        val firstRight = panels.indexOfFirst { it.kind == PanelKind.RIGHT_COLUMN }
        val lastLeft = panels.indexOfLast { it.kind == PanelKind.LEFT_COLUMN }
        assertTrue("Expected LEFT_COLUMN then RIGHT_COLUMN panels", lastLeft in 0 until firstRight)
    }

    @Test
    fun `single-column paper in landscape viewport fits width and slices vertically with overlap`() {
        val lines = (0..20).map { i ->
            makeLine("Single column academic line $i across full width.", 72f, 80f + i * 28f, 540f, 96f + i * 28f)
        }
        val analyzed = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(makeBlock(1, lines))),
        )
        val baseBox = PdfRect(60f, 60f, 552f, 732f)
        // Landscape viewport: 2480 x 1860 (aspect = 0.75 -> sliceH = 492 * 0.75 = 369 < 672)
        val panels = ReadingPanelPlanner.plan(
            analyzed = analyzed,
            baseBox = baseBox,
            viewportWidthPx = 2480,
            viewportHeightPx = 1860,
            visualFullWidthBands = emptyList(),
        )

        assertTrue("Expected 2 vertical full-width slices in landscape", panels.size >= 2)
        assertTrue(panels.all { it.kind == PanelKind.FULL_WIDTH })
        assertTrue(panels[1].rect.top < panels[0].rect.bottom)
        assertEquals(baseBox.bottom, panels.last().rect.bottom, 0.1f)
    }
}
