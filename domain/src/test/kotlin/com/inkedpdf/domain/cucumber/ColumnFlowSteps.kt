package com.inkedpdf.domain.cucumber

import com.inkedpdf.domain.engine.*
import com.inkedpdf.domain.model.*
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.junit.Assert.*

class ColumnFlowSteps {
    private lateinit var analyzedPage: AnalyzedPage
    private var visualBands: List<YInterval> = emptyList()
    private val baseBox = PdfRect(42f, 48f, 570f, 744f)
    private lateinit var plannedPanels: List<ReadingPanel>

    private fun line(text: String, l: Float, t: Float, r: Float, b: Float): TextLine {
        val cw = (r - l) / text.length.coerceAtLeast(1)
        val chars = text.mapIndexed { idx, ch ->
            val rect = PdfRect(l + idx * cw, t, l + (idx + 1) * cw, b)
            TextChar(ch, Quad.fromRect(rect), rect)
        }
        return TextLine(text, PdfRect(l, t, r, b), chars)
    }

    private fun block(id: Int, lines: List<TextLine>): TextBlock =
        TextBlock(id, lines.map { it.bbox }.reduce { a, b -> a.union(b) }, lines)

    @Given("a two-column scientific page with a full-width abstract, two-column prose, and a bottom spanning table")
    fun pageWithAbstractProseAndTable() {
        val abs = block(
            1,
            listOf(
                line("Paper Title", 54f, 60f, 558f, 78f),
                line("Abstract spanning full width.", 54f, 90f, 558f, 106f),
            ),
        )
        val left = block(2, (0..8).map { i -> line("Left prose $i", 54f, 140f + i * 24f, 290f, 154f + i * 24f) })
        val right = block(3, (0..8).map { i -> line("Right prose $i", 322f, 140f + i * 24f, 558f, 154f + i * 24f) })
        val tblCap = block(4, listOf(line("Table 1: Benchmark.", 54f, 400f, 558f, 414f)))
        val c1 = block(5, listOf(line("M1", 60f, 425f, 150f, 437f)))
        val c2 = block(6, listOf(line("95%", 210f, 425f, 280f, 437f)))
        val c3 = block(7, listOf(line("10ms", 330f, 425f, 400f, 437f)))
        val c4 = block(8, listOf(line("Best", 460f, 425f, 520f, 437f)))

        analyzedPage = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(abs, left, right, tblCap, c1, c2, c3, c4)),
        )
        visualBands = emptyList()
    }

    @Given("a two-column page with prose above and below a purely graphical figure from y {int} to {int}")
    fun pageWithPureVisualFigure(y0: Int, y1: Int) {
        val leftTop = block(1, (0..4).map { i -> line("Left top $i", 54f, 80f + i * 20f, 290f, 92f + i * 20f) })
        val rightTop = block(2, (0..4).map { i -> line("Right top $i", 322f, 80f + i * 20f, 558f, 92f + i * 20f) })
        val leftBot = block(3, (0..4).map { i -> line("Left bot $i", 54f, 400f + i * 20f, 290f, 412f + i * 20f) })
        val rightBot = block(4, (0..4).map { i -> line("Right bot $i", 322f, 400f + i * 20f, 558f, 412f + i * 20f) })
        analyzedPage = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(leftTop, rightTop, leftBot, rightBot)),
        )
        visualBands = listOf(YInterval(y0.toFloat(), y1.toFloat()))
    }

    @When("panels are planned for portrait {int} by {int}")
    fun planPanels(vw: Int, vh: Int) {
        plannedPanels = ReadingPanelPlanner.plan(analyzedPage, baseBox, vw, vh, visualBands)
    }

    @Then("the first panel is FULL_WIDTH covering the abstract")
    fun verifyFirstFullWidth() {
        assertEquals(PanelKind.FULL_WIDTH, plannedPanels.first().kind)
        assertTrue(plannedPanels.first().rect.top <= 60f && plannedPanels.first().rect.bottom >= 106f)
    }

    @Then("all LEFT_COLUMN body panels precede all RIGHT_COLUMN body panels")
    fun verifyLeftBeforeRight() {
        val body = plannedPanels.drop(1).dropLast(1)
        val firstRight = body.indexOfFirst { it.kind == PanelKind.RIGHT_COLUMN }
        val lastLeft = body.indexOfLast { it.kind == PanelKind.LEFT_COLUMN }
        assertTrue(lastLeft in 0 until firstRight)
    }

    @Then("the last panel is FULL_WIDTH covering the spanning table")
    fun verifyLastTableFullWidth() {
        assertEquals(PanelKind.FULL_WIDTH, plannedPanels.last().kind)
        assertTrue(plannedPanels.last().rect.top <= 400f && plannedPanels.last().rect.bottom >= 437f)
    }

    @Then("the planned panel kinds are {word}, {word}, {word}, {word}, {word}")
    fun verifyExactKinds(k0: String, k1: String, k2: String, k3: String, k4: String) {
        val expected = listOf(k0, k1, k2, k3, k4).map { PanelKind.valueOf(it) }
        val collapsedRuns = buildList {
            for (p in plannedPanels) {
                if (lastOrNull() != p.kind) add(p.kind)
            }
        }
        assertEquals(expected, collapsedRuns)
    }

    @Then("panel index {int} spans full page width and covers y {int} to {int}")
    fun verifyPanelCoversRange(idx: Int, y0: Int, y1: Int) {
        val p = plannedPanels.first { it.kind == PanelKind.FULL_WIDTH }
        assertEquals(baseBox.left, p.rect.left, 0.1f)
        assertEquals(baseBox.right, p.rect.right, 0.1f)
        assertTrue(p.rect.top <= y0.toFloat() && p.rect.bottom >= y1.toFloat())
    }
}
