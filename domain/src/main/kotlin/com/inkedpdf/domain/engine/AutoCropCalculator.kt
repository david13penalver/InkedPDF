package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.CropBox
import com.inkedpdf.domain.model.PageNumber
import com.inkedpdf.domain.model.PdfRect
import com.inkedpdf.domain.model.PdfSize

/**
 * Computes safe auto-margin crop boxes with odd/even binding memory and <25% sparse fallback.
 */
class AutoCropCalculator(
    private val paddingPt: Float = 12f,
    private val minContentAreaRatio: Float = 0.25f,
) {
    private val evenBoxes = mutableListOf<PdfRect>()
    private val oddBoxes = mutableListOf<PdfRect>()

    fun computeCropBox(
        page: PageNumber,
        pageSize: PdfSize,
        detectedBounds: PdfRect?,
        autoCropEnabled: Boolean,
    ): CropBox {
        val fullPage = PdfRect.fromSize(pageSize)
        if (!autoCropEnabled) {
            return CropBox(fullPage, isAutoDetected = false)
        }

        val isEven = page.index % 2 == 0
        val parityHistory = if (isEven) evenBoxes else oddBoxes

        if (detectedBounds == null || detectedBounds.isEmpty() || fullPage.area <= 0f) {
            return fallbackOrFull(parityHistory, fullPage)
        }

        val clampedDetected = detectedBounds.clampTo(fullPage)
        val areaRatio = clampedDetected.area / fullPage.area
        if (areaRatio < minContentAreaRatio) {
            return fallbackOrFull(parityHistory, fullPage)
        }

        val padded = clampedDetected.expand(paddingPt).clampTo(fullPage)
        parityHistory.add(padded)
        return CropBox(padded, isAutoDetected = true)
    }

    private fun fallbackOrFull(history: List<PdfRect>, fullPage: PdfRect): CropBox {
        if (history.isEmpty()) {
            return CropBox(fullPage, isAutoDetected = false)
        }
        val medianLeft = median(history.map { it.left })
        val medianTop = median(history.map { it.top })
        val medianRight = median(history.map { it.right })
        val medianBottom = median(history.map { it.bottom })
        val candidate = PdfRect(medianLeft, medianTop, medianRight, medianBottom).clampTo(fullPage)
        return if (candidate.isEmpty()) {
            CropBox(fullPage, isAutoDetected = false)
        } else {
            CropBox(candidate, isAutoDetected = true)
        }
    }

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5f
    }

    fun reset() {
        evenBoxes.clear()
        oddBoxes.clear()
    }
}
