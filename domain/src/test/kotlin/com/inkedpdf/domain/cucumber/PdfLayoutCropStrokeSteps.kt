package com.inkedpdf.domain.cucumber

import com.inkedpdf.domain.engine.*
import com.inkedpdf.domain.model.*
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.junit.Assert.*

class PdfLayoutCropStrokeSteps {
    private lateinit var analyzedPage: AnalyzedPage
    private var selectionResult: TextSelectionResult? = null
    private lateinit var cropCalculator: AutoCropCalculator
    private var lastCropBox: CropBox? = null
    private lateinit var rawStroke: InkPath
    private lateinit var simplifiedStroke: InkPath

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

    @Given("a two-column scientific page with {int} left lines and {int} right lines")
    fun twoColPage(leftCount: Int, rightCount: Int) {
        val left = (0 until leftCount).map { i -> line("Left column line $i prose", 54f, 140f + i * 16f, 290f, 151f + i * 16f) }
        val right = (0 until rightCount).map { i -> line("Right column line $i prose", 322f, 140f + i * 16f, 558f, 151f + i * 16f) }
        analyzedPage = PageLayoutAnalyzer.analyze(
            PageTextLayout(PageNumber(0), PdfSize(612f, 792f), listOf(block(1, left), block(2, right))),
        )
    }

    @When("I drag-select from PDF point {double}, {double} to {double}, {double}")
    fun dragSelect(sx: Double, sy: Double, ex: Double, ey: Double) {
        selectionResult = TextSelectionEngine.selectRange(
            analyzedPage,
            PdfPoint(sx.toFloat(), sy.toFloat()),
            PdfPoint(ex.toFloat(), ey.toFloat()),
            snapToWords = true,
        )
    }

    @Then("the extracted highlight text contains {string}")
    fun textContains(expected: String) {
        val txt = selectionResult?.extractedText.orEmpty()
        assertTrue("Expected '$expected' in '$txt'", txt.contains(expected))
    }

    @Then("the extracted highlight text does not contain {string}")
    fun textDoesNotContain(unexpected: String) {
        val txt = selectionResult?.extractedText.orEmpty()
        assertFalse("Did not expect '$unexpected' in '$txt'", txt.contains(unexpected))
    }

    @Given("a two-column page containing a 4-column spanning table with two rows")
    fun twoColWithSpanningTable() {
        val left = (0..3).map { i -> line("Left prose $i", 54f, 80f + i * 16f, 290f, 91f + i * 16f) }
        val right = (0..3).map { i -> line("Right prose $i", 322f, 80f + i * 16f, 558f, 91f + i * 16f) }
        val blocks = listOf(
            block(1, left),
            block(2, right),
            block(3, listOf(line("Model A", 60f, 224f, 180f, 236f))),
            block(4, listOf(line("94.2%", 220f, 224f, 285f, 236f))),
            block(5, listOf(line("12 ms", 330f, 224f, 410f, 236f))),
            block(6, listOf(line("Best", 450f, 224f, 530f, 236f))),
            block(7, listOf(line("Model B", 60f, 244f, 180f, 256f))),
            block(8, listOf(line("89.1%", 220f, 244f, 285f, 256f))),
            block(9, listOf(line("18 ms", 330f, 244f, 410f, 256f))),
            block(10, listOf(line("Base", 450f, 244f, 530f, 256f))),
        )
        analyzedPage = PageLayoutAnalyzer.analyze(PageTextLayout(PageNumber(0), PdfSize(612f, 792f), blocks))
    }

    @When("I drag-select across row 1 of the spanning table from left cell to right cell")
    fun dragAcrossTableRow1() {
        selectionResult = TextSelectionEngine.selectRange(
            analyzedPage,
            PdfPoint(65f, 230f),
            PdfPoint(520f, 230f),
            snapToWords = true,
        )
    }

    @Then("the extracted highlight text contains {string}, {string}, {string}, and {string}")
    fun textContainsAllFour(a: String, b: String, c: String, d: String) {
        val txt = selectionResult?.extractedText.orEmpty()
        assertTrue("Missing cells in '$txt'", txt.contains(a) && txt.contains(b) && txt.contains(c) && txt.contains(d))
    }

    @Given("an auto-crop calculator with {double} pt padding")
    fun createCropCalc(pad: Double) {
        cropCalculator = AutoCropCalculator(paddingPt = pad.toFloat())
    }

    @When("page {int} has detected content bounds {double}, {double}, {double}, {double} on a {double} x {double} page with auto-crop {word}")
    fun computePageCrop(pageIdx: Int, l: Double, t: Double, r: Double, b: Double, w: Double, h: Double, enabled: String) {
        lastCropBox = cropCalculator.computeCropBox(
            PageNumber(pageIdx),
            PdfSize(w.toFloat(), h.toFloat()),
            PdfRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()),
            enabled.toBoolean(),
        )
    }

    @When("page {int} has sparse content bounds {double}, {double}, {double}, {double} with auto-crop {word}")
    fun computeSparseCrop(pageIdx: Int, l: Double, t: Double, r: Double, b: Double, enabled: String) {
        lastCropBox = cropCalculator.computeCropBox(
            PageNumber(pageIdx),
            PdfSize(612f, 792f),
            PdfRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()),
            enabled.toBoolean(),
        )
    }

    @Then("page {int} crop box falls back to left {double} and right {double}")
    fun verifyFallbackCrop(pageIdx: Int, expectedLeft: Double, expectedRight: Double) {
        assertNotNull(lastCropBox)
        assertEquals(expectedLeft, lastCropBox!!.rect.left.toDouble(), 0.01)
        assertEquals(expectedRight, lastCropBox!!.rect.right.toDouble(), 0.01)
    }

    @When("page {int} is computed with auto-crop {word}")
    fun recomputeWithToggle(pageIdx: Int, enabled: String) {
        lastCropBox = cropCalculator.computeCropBox(
            PageNumber(pageIdx),
            PdfSize(612f, 792f),
            PdfRect(72f, 72f, 540f, 720f),
            enabled.toBoolean(),
        )
    }

    @Then("page {int} crop box matches full page {double}, {double}, {double}, {double}")
    fun verifyFullPageCrop(pageIdx: Int, l: Double, t: Double, r: Double, b: Double) {
        assertEquals(PdfRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()), lastCropBox?.rect)
        assertFalse(lastCropBox?.isAutoDetected ?: true)
    }

    @Given("a dense freehand arrow stroke of {int} points with tip at {double}, {double}")
    fun denseArrowStroke(count: Int, tipX: Double, tipY: Double) {
        val pts = buildList {
            for (i in 0..50) add(PdfPoint(i * 2f, 0f))
            add(PdfPoint(92.5f, 7.5f))
            add(PdfPoint(85f, 15f))
        }
        assertEquals(count, pts.size)
        rawStroke = InkPath(pts)
    }

    @When("I simplify the stroke with epsilon {double} pt")
    fun simplifyStroke(eps: Double) {
        simplifiedStroke = StrokeSimplifier.simplify(rawStroke, eps.toFloat())
    }

    @Then("the simplified stroke has at most {int} points")
    fun verifySimplifiedCount(maxPts: Int) {
        assertTrue(simplifiedStroke.points.size <= maxPts)
    }

    @Then("the simplified stroke preserves the point {double}, {double}")
    fun verifyPreservedPoint(x: Double, y: Double) {
        assertTrue(simplifiedStroke.points.contains(PdfPoint(x.toFloat(), y.toFloat())))
    }
}
