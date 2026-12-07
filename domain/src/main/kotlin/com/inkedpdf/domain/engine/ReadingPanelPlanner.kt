package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.ColumnSpan
import com.inkedpdf.domain.model.PdfRect
import kotlin.math.max
import kotlin.math.min

data class YInterval(
    val top: Float,
    val bottom: Float,
)

enum class PanelKind {
    FULL_WIDTH,
    LEFT_COLUMN,
    RIGHT_COLUMN,
}

data class ReadingPanel(
    val index: Int,
    val rect: PdfRect,
    val kind: PanelKind,
)

/**
 * Plans ordered, viewport-sized [ReadingPanel]s for Smart Column Flow mode (Spec 09),
 * keeping single-column abstracts and full-width tables/figures/images intact while
 * zooming two-column prose bands cleanly in reading order.
 */
object ReadingPanelPlanner {

    private const val FULL_WIDTH_MERGE_GAP_PT = 18f
    private const val BAND_PADDING_PT = 8f
    private const val COLUMN_GUTTER_PAD_PT = 4f
    private const val OVERLAP_RATIO = 0.08f

    fun plan(
        analyzed: AnalyzedPage,
        baseBox: PdfRect,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
        visualFullWidthBands: List<YInterval> = emptyList(),
    ): List<ReadingPanel> {
        val vw = viewportWidthPx.coerceAtLeast(1).toFloat()
        val vh = viewportHeightPx.coerceAtLeast(1).toFloat()
        val viewportAspect = vh / vw

        if (!analyzed.isTwoColumn || analyzed.gutterX == null) {
            return sliceVerticalBand(
                left = baseBox.left,
                right = baseBox.right,
                top = baseBox.top,
                bottom = baseBox.bottom,
                viewportAspect = viewportAspect,
                kind = PanelKind.FULL_WIDTH,
                startIndex = 0,
            )
        }

        val gutterX = analyzed.gutterX
        val rawFullIntervals = buildList {
            analyzed.orderedLines
                .filter { it.columnSpan == ColumnSpan.FULL_WIDTH }
                .forEach { line ->
                    val b = line.line.bbox
                    if (b.bottom > baseBox.top && b.top < baseBox.bottom) {
                        add(YInterval(b.top, b.bottom))
                    }
                }
            visualFullWidthBands.forEach { band ->
                if (band.bottom > baseBox.top && band.top < baseBox.bottom) {
                    add(band)
                }
            }
        }

        val mergedFullBands = mergeIntervals(rawFullIntervals, FULL_WIDTH_MERGE_GAP_PT).mapNotNull { iv ->
            val t = max(baseBox.top, iv.top - BAND_PADDING_PT)
            val b = min(baseBox.bottom, iv.bottom + BAND_PADDING_PT)
            if (b - t > 2f) YInterval(t, b) else null
        }

        if (mergedFullBands.isEmpty()) {
            val panels = mutableListOf<ReadingPanel>()
            appendTwoColumnSegment(
                panels = panels,
                baseBox = baseBox,
                gutterX = gutterX,
                segTop = baseBox.top,
                segBottom = baseBox.bottom,
                viewportAspect = viewportAspect,
                analyzed = analyzed,
            )
            return panels.ifEmpty {
                listOf(ReadingPanel(0, baseBox, PanelKind.FULL_WIDTH))
            }
        }

        val panels = mutableListOf<ReadingPanel>()
        var cursorY = baseBox.top

        for (fw in mergedFullBands) {
            if (fw.top > cursorY + 4f) {
                appendTwoColumnSegment(
                    panels = panels,
                    baseBox = baseBox,
                    gutterX = gutterX,
                    segTop = cursorY,
                    segBottom = fw.top,
                    viewportAspect = viewportAspect,
                    analyzed = analyzed,
                )
            }
            val fwPanels = sliceVerticalBand(
                left = baseBox.left,
                right = baseBox.right,
                top = fw.top,
                bottom = fw.bottom,
                viewportAspect = viewportAspect,
                kind = PanelKind.FULL_WIDTH,
                startIndex = panels.size,
            )
            panels.addAll(fwPanels)
            cursorY = max(cursorY, fw.bottom)
        }

        if (baseBox.bottom > cursorY + 4f) {
            appendTwoColumnSegment(
                panels = panels,
                baseBox = baseBox,
                gutterX = gutterX,
                segTop = cursorY,
                segBottom = baseBox.bottom,
                viewportAspect = viewportAspect,
                analyzed = analyzed,
            )
        }

        return panels.ifEmpty {
            listOf(ReadingPanel(0, baseBox, PanelKind.FULL_WIDTH))
        }
    }

    private fun appendTwoColumnSegment(
        panels: MutableList<ReadingPanel>,
        baseBox: PdfRect,
        gutterX: Float,
        segTop: Float,
        segBottom: Float,
        viewportAspect: Float,
        analyzed: AnalyzedPage,
    ) {
        val leftLines = analyzed.orderedLines.filter {
            it.columnSpan == ColumnSpan.LEFT_COLUMN &&
                it.line.bbox.centerY in segTop..segBottom
        }
        val rightLines = analyzed.orderedLines.filter {
            it.columnSpan == ColumnSpan.RIGHT_COLUMN &&
                it.line.bbox.centerY in segTop..segBottom
        }
        if (leftLines.isEmpty() && rightLines.isEmpty()) return

        val leftX0 = baseBox.left
        val leftX1 = (gutterX + COLUMN_GUTTER_PAD_PT).coerceIn(leftX0 + 1f, baseBox.right)
        val rightX0 = (gutterX - COLUMN_GUTTER_PAD_PT).coerceIn(baseBox.left, baseBox.right - 1f)
        val rightX1 = baseBox.right

        if (leftLines.isNotEmpty()) {
            panels.addAll(
                sliceVerticalBand(
                    left = leftX0,
                    right = leftX1,
                    top = segTop,
                    bottom = segBottom,
                    viewportAspect = viewportAspect,
                    kind = PanelKind.LEFT_COLUMN,
                    startIndex = panels.size,
                ),
            )
        }
        if (rightLines.isNotEmpty()) {
            panels.addAll(
                sliceVerticalBand(
                    left = rightX0,
                    right = rightX1,
                    top = segTop,
                    bottom = segBottom,
                    viewportAspect = viewportAspect,
                    kind = PanelKind.RIGHT_COLUMN,
                    startIndex = panels.size,
                ),
            )
        }
    }

    private fun sliceVerticalBand(
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        viewportAspect: Float,
        kind: PanelKind,
        startIndex: Int,
    ): List<ReadingPanel> {
        val bandW = (right - left).coerceAtLeast(1f)
        val bandH = (bottom - top).coerceAtLeast(1f)
        val sliceH = (bandW * viewportAspect).coerceAtLeast(24f)

        if (bandH <= sliceH * 1.05f) {
            return listOf(
                ReadingPanel(
                    index = startIndex,
                    rect = PdfRect(left, top, right, bottom),
                    kind = kind,
                ),
            )
        }

        val step = (sliceH * (1f - OVERLAP_RATIO)).coerceAtLeast(12f)
        val result = mutableListOf<ReadingPanel>()
        var y = top
        while (y < bottom) {
            val endY = (y + sliceH).coerceAtMost(bottom)
            val startY = if (endY >= bottom) (bottom - sliceH).coerceAtLeast(top) else y
            result += ReadingPanel(
                index = startIndex + result.size,
                rect = PdfRect(left, startY, right, endY),
                kind = kind,
            )
            if (endY >= bottom) break
            y += step
        }
        return result
    }

    fun mergeIntervals(intervals: List<YInterval>, maxGapPt: Float): List<YInterval> {
        if (intervals.isEmpty()) return emptyList()
        val sorted = intervals.sortedBy { it.top }
        val merged = mutableListOf(sorted.first())
        for (i in 1 until sorted.size) {
            val prev = merged.last()
            val cur = sorted[i]
            if (cur.top <= prev.bottom + maxGapPt) {
                merged[merged.lastIndex] = YInterval(prev.top, max(prev.bottom, cur.bottom))
            } else {
                merged += cur
            }
        }
        return merged
    }
}
