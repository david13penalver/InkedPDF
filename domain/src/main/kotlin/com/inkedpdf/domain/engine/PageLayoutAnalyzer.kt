package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class AnalyzedLine(
    val lineIndex: Int,
    val line: TextLine,
    val columnSpan: ColumnSpan,
)

data class AnalyzedPage(
    val page: PageNumber,
    val pageSize: PdfSize,
    val isTwoColumn: Boolean,
    val gutterX: Float?,
    val orderedLines: List<AnalyzedLine>,
)

/**
 * Deterministic scientific paper layout analyzer supporting two-column IEEE/ACM/arXiv
 * layouts, full-width abstracts/titles, full-width spanning tables/figures, single-column
 * embedded figures/captions, and single-column preprints.
 */
object PageLayoutAnalyzer {

    private const val GUTTER_MIN_WIDTH_PT = 8f
    private const val GUTTER_TOLERANCE_PT = 4f
    private const val WIDE_LINE_RATIO = 0.58f

    fun analyze(layout: PageTextLayout): AnalyzedPage {
        val allLines = layout.blocks.flatMap { it.lines }.filter { it.chars.isNotEmpty() }
        if (allLines.isEmpty()) {
            return AnalyzedPage(layout.page, layout.pageSize, isTwoColumn = false, gutterX = null, orderedLines = emptyList())
        }

        val pageW = layout.pageSize.width.coerceAtLeast(1f)
        val pageH = layout.pageSize.height.coerceAtLeast(1f)

        // Exclude running headers/footers (top/bottom 5%) for gutter detection only.
        val bodyLines = allLines.filter { line ->
            val cy = line.bbox.centerY
            cy >= pageH * 0.05f && cy <= pageH * 0.95f
        }.ifEmpty { allLines }

        val contentMinX = bodyLines.minOf { it.bbox.left }
        val contentMaxX = bodyLines.maxOf { it.bbox.right }
        val contentWidth = (contentMaxX - contentMinX).coerceAtLeast(1f)

        val gutterX = detectGutter(bodyLines, contentMinX, contentMaxX, contentWidth)
        val isTwoCol = gutterX != null

        if (!isTwoCol) {
            val sorted = sortLinesReadingRowOrder(allLines).mapIndexed { idx, line ->
                AnalyzedLine(idx, line, ColumnSpan.FULL_WIDTH)
            }
            return AnalyzedPage(layout.page, layout.pageSize, isTwoColumn = false, gutterX = null, orderedLines = sorted)
        }

        // Detect horizontal bands where >= 3 disjoint segments appear on the same Y row
        // (characteristic of full-width spanning multi-column tables).
        val multiCellRowIndices = findMultiCellTableLineIndices(allLines, gutterX!!)

        val tagged = allLines.mapIndexed { idx, line ->
            val span = when {
                idx in multiCellRowIndices -> ColumnSpan.FULL_WIDTH
                line.bbox.left < gutterX - GUTTER_TOLERANCE_PT &&
                    line.bbox.right > gutterX + GUTTER_TOLERANCE_PT -> ColumnSpan.FULL_WIDTH
                line.bbox.right <= gutterX + GUTTER_TOLERANCE_PT -> ColumnSpan.LEFT_COLUMN
                line.bbox.left >= gutterX - GUTTER_TOLERANCE_PT -> ColumnSpan.RIGHT_COLUMN
                else -> ColumnSpan.FULL_WIDTH
            }
            line to span
        }.sortedWith(compareBy<Pair<TextLine, ColumnSpan>> { it.first.bbox.top }.thenBy { it.first.bbox.left })

        // Partition vertically at FULL_WIDTH items so full-width titles/abstracts/tables/figures
        // cleanly separate two-column prose bands above and below them.
        val ordered = mutableListOf<AnalyzedLine>()
        val twoColBuffer = mutableListOf<Pair<TextLine, ColumnSpan>>()
        val fullWidthBuffer = mutableListOf<TextLine>()

        fun flushTwoCol() {
            if (twoColBuffer.isEmpty()) return
            val lefts = twoColBuffer.filter { it.second == ColumnSpan.LEFT_COLUMN }
                .map { it.first }
                .sortedWith(compareBy<TextLine> { it.bbox.top }.thenBy { it.bbox.left })
            val rights = twoColBuffer.filter { it.second == ColumnSpan.RIGHT_COLUMN }
                .map { it.first }
                .sortedWith(compareBy<TextLine> { it.bbox.top }.thenBy { it.bbox.left })
            lefts.forEach { ordered += AnalyzedLine(ordered.size, it, ColumnSpan.LEFT_COLUMN) }
            rights.forEach { ordered += AnalyzedLine(ordered.size, it, ColumnSpan.RIGHT_COLUMN) }
            twoColBuffer.clear()
        }

        fun flushFullWidth() {
            if (fullWidthBuffer.isEmpty()) return
            sortLinesReadingRowOrder(fullWidthBuffer).forEach {
                ordered += AnalyzedLine(ordered.size, it, ColumnSpan.FULL_WIDTH)
            }
            fullWidthBuffer.clear()
        }

        for ((line, span) in tagged) {
            if (span == ColumnSpan.FULL_WIDTH) {
                // Only flush two-column buffer if this full-width item lies below existing two-col items
                // (or doesn't vertically interleave purely with a single side).
                flushTwoCol()
                fullWidthBuffer += line
            } else {
                flushFullWidth()
                twoColBuffer += (line to span)
            }
        }
        flushFullWidth()
        flushTwoCol()

        return AnalyzedPage(
            page = layout.page,
            pageSize = layout.pageSize,
            isTwoColumn = true,
            gutterX = gutterX,
            orderedLines = ordered,
        )
    }

    private fun detectGutter(
        bodyLines: List<TextLine>,
        minX: Float,
        maxX: Float,
        contentWidth: Float,
    ): Float? {
        if (contentWidth < 120f) return null
        val narrowLines = bodyLines.filter { it.bbox.width <= contentWidth * WIDE_LINE_RATIO }
        if (narrowLines.size < 4) return null

        val bucketCount = contentWidth.toInt().coerceAtLeast(1)
        val counts = IntArray(bucketCount)
        for (line in narrowLines) {
            val startB = ((line.bbox.left - minX).toInt()).coerceIn(0, bucketCount - 1)
            val endB = ((line.bbox.right - minX).toInt()).coerceIn(0, bucketCount - 1)
            for (b in startB..endB) {
                counts[b]++
            }
        }

        val searchStart = (bucketCount * 0.38f).toInt().coerceAtLeast(1)
        val searchEnd = (bucketCount * 0.62f).toInt().coerceAtMost(bucketCount - 2)
        if (searchEnd <= searchStart) return null

        // Find widest contiguous zero-occupancy valley (or minimal occupancy valley) in center band
        var bestStart = -1
        var bestLen = 0
        var curStart = -1
        for (b in searchStart..searchEnd) {
            if (counts[b] == 0) {
                if (curStart == -1) curStart = b
                val len = b - curStart + 1
                if (len > bestLen) {
                    bestLen = len
                    bestStart = curStart
                }
            } else {
                curStart = -1
            }
        }

        if (bestStart == -1 || bestLen < GUTTER_MIN_WIDTH_PT) return null
        val candidateX = minX + bestStart + bestLen * 0.5f

        val leftCount = narrowLines.count { it.bbox.right <= candidateX + GUTTER_TOLERANCE_PT }
        val rightCount = narrowLines.count { it.bbox.left >= candidateX - GUTTER_TOLERANCE_PT }
        return if (leftCount >= 2 && rightCount >= 2) candidateX else null
    }

    private fun findMultiCellTableLineIndices(lines: List<TextLine>, gutterX: Float): Set<Int> {
        val result = mutableSetOf<Int>()
        val indexed = lines.withIndex().sortedBy { it.value.bbox.centerY }
        var i = 0
        while (i < indexed.size) {
            val anchor = indexed[i]
            val rowTolerance = max(4f, anchor.value.bbox.height * 0.6f)
            val rowGroup = mutableListOf(anchor)
            var j = i + 1
            while (j < indexed.size && abs(indexed[j].value.bbox.centerY - anchor.value.bbox.centerY) <= rowTolerance) {
                rowGroup += indexed[j]
                j++
            }
            if (rowGroup.size >= 3) {
                val hasLeft = rowGroup.any { it.value.bbox.centerX < gutterX }
                val hasRight = rowGroup.any { it.value.bbox.centerX > gutterX }
                if (hasLeft && hasRight) {
                    rowGroup.forEach { result += it.index }
                }
            }
            i = j
        }
        return result
    }

    private fun sortLinesReadingRowOrder(lines: List<TextLine>): List<TextLine> {
        if (lines.size <= 1) return lines
        val byY = lines.sortedBy { it.bbox.centerY }
        val rows = mutableListOf<MutableList<TextLine>>()
        for (line in byY) {
            val lastRow = rows.lastOrNull()
            if (lastRow == null) {
                rows += mutableListOf(line)
            } else {
                val avgY = lastRow.map { it.bbox.centerY }.average().toFloat()
                val avgH = lastRow.map { it.bbox.height }.average().toFloat().coerceAtLeast(6f)
                if (abs(line.bbox.centerY - avgY) <= avgH * 0.6f) {
                    lastRow += line
                } else {
                    rows += mutableListOf(line)
                }
            }
        }
        return rows.flatMap { row -> row.sortedBy { it.bbox.left } }
    }
}

data class TextSelectionResult(
    val quads: List<Quad>,
    val extractedText: String,
)

/**
 * Column-aware text selection over an [AnalyzedPage].
 */
object TextSelectionEngine {

    private const val MAX_HIT_DISTANCE_PT = 28f

    private data class IndexedChar(
        val globalIndex: Int,
        val lineIndex: Int,
        val columnSpan: ColumnSpan,
        val rowTop: Float,
        val rowHeight: Float,
        val textChar: TextChar,
    )

    fun selectRange(
        analyzed: AnalyzedPage,
        start: PdfPoint,
        end: PdfPoint,
        snapToWords: Boolean = true,
    ): TextSelectionResult? {
        val chars = buildList {
            var idx = 0
            for (analyzedLine in analyzed.orderedLines) {
                val line = analyzedLine.line
                for (tc in line.chars) {
                    add(
                        IndexedChar(
                            globalIndex = idx++,
                            lineIndex = analyzedLine.lineIndex,
                            columnSpan = analyzedLine.columnSpan,
                            rowTop = line.bbox.centerY,
                            rowHeight = line.bbox.height.coerceAtLeast(6f),
                            textChar = tc,
                        ),
                    )
                }
            }
        }
        if (chars.isEmpty()) return null

        val startHit = hitTestChar(chars, start) ?: return null
        val endHit = hitTestChar(chars, end, preferredColumn = startHit.columnSpan) ?: startHit

        var minIdx = min(startHit.globalIndex, endHit.globalIndex)
        var maxIdx = max(startHit.globalIndex, endHit.globalIndex)

        if (snapToWords) {
            while (minIdx > 0 &&
                chars[minIdx - 1].lineIndex == chars[minIdx].lineIndex &&
                !chars[minIdx - 1].textChar.char.isWhitespace() &&
                !chars[minIdx].textChar.char.isWhitespace()
            ) {
                minIdx--
            }
            while (maxIdx < chars.lastIndex &&
                chars[maxIdx + 1].lineIndex == chars[maxIdx].lineIndex &&
                !chars[maxIdx + 1].textChar.char.isWhitespace() &&
                !chars[maxIdx].textChar.char.isWhitespace()
            ) {
                maxIdx++
            }
        }

        val selected = chars.subList(minIdx, maxIdx + 1)
        val byLine = selected.groupBy { it.lineIndex }

        val quads = byLine.values.map { lineChars ->
            val rect = lineChars.map { it.textChar.bbox }.reduce { acc, r -> acc.union(r) }
            Quad.fromRect(rect)
        }

        val sb = StringBuilder()
        var prevSample: IndexedChar? = null
        for ((_, lineChars) in byLine) {
            val first = lineChars.first()
            if (prevSample != null) {
                val sameRow = abs(first.rowTop - prevSample.rowTop) <= max(first.rowHeight, prevSample.rowHeight) * 0.6f
                sb.append(if (sameRow) ' ' else '\n')
            }
            lineChars.forEach { sb.append(it.textChar.char) }
            prevSample = first
        }

        val text = sb.toString().trim()
        if (quads.isEmpty() || text.isEmpty()) return null
        return TextSelectionResult(quads = quads, extractedText = text)
    }

    private fun hitTestChar(
        chars: List<IndexedChar>,
        point: PdfPoint,
        preferredColumn: ColumnSpan? = null,
    ): IndexedChar? {
        val containing = chars.firstOrNull { it.textChar.bbox.contains(point, margin = 2f) }
        if (containing != null) return containing

        var best: IndexedChar? = null
        var bestDist = Float.MAX_VALUE
        for (c in chars) {
            val b = c.textChar.bbox
            val cx = point.x.coerceIn(b.left, b.right)
            val cy = point.y.coerceIn(b.top, b.bottom)
            var d = hypot(point.x - cx, point.y - cy)
            if (preferredColumn != null &&
                preferredColumn != ColumnSpan.FULL_WIDTH &&
                c.columnSpan != preferredColumn &&
                c.columnSpan != ColumnSpan.FULL_WIDTH
            ) {
                d += 14f // slight column inertia when dragging near margin edge
            }
            if (d < bestDist) {
                bestDist = d
                best = c
            }
        }
        return if (bestDist <= MAX_HIT_DISTANCE_PT) best else null
    }
}
