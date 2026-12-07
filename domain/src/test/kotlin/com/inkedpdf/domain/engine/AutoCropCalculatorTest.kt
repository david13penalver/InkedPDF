package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.PageNumber
import com.inkedpdf.domain.model.PdfRect
import com.inkedpdf.domain.model.PdfSize
import org.junit.Assert.*
import org.junit.Test

class AutoCropCalculatorTest {
    private val pageSize = PdfSize(612f, 792f)

    @Test
    fun `computes symmetric padded crop box for standard academic margins`() {
        val rawBounds = PdfRect(72f, 72f, 540f, 720f)
        val calc = AutoCropCalculator(paddingPt = 12f)
        val crop = calc.computeCropBox(
            page = PageNumber(0),
            pageSize = pageSize,
            detectedBounds = rawBounds,
            autoCropEnabled = true,
        )

        assertTrue(crop.isAutoDetected)
        assertEquals(60f, crop.rect.left, 0.01f)
        assertEquals(60f, crop.rect.top, 0.01f)
        assertEquals(552f, crop.rect.right, 0.01f)
        assertEquals(732f, crop.rect.bottom, 0.01f)
    }

    @Test
    fun `sparse title page below 25 percent content area falls back to odd or even median or full page`() {
        val calc = AutoCropCalculator(paddingPt = 12f)
        // First even page (index 0) establishes normal binding crop
        calc.computeCropBox(PageNumber(0), pageSize, PdfRect(72f, 72f, 540f, 720f), true)
        // Second even page (index 2) is sparse (< 25% of 612*792 = ~121,176 pt^2)
        val sparse = PdfRect(150f, 150f, 350f, 230f) // area = 16,000 (~3.3%)
        val crop = calc.computeCropBox(PageNumber(2), pageSize, sparse, true)

        // Falls back to established even-page crop box instead of zooming tiny block
        assertEquals(60f, crop.rect.left, 0.01f)
        assertEquals(552f, crop.rect.right, 0.01f)
    }

    @Test
    fun `sparse page with no prior median falls back to full uncropped page`() {
        val calc = AutoCropCalculator(paddingPt = 12f)
        val sparse = PdfRect(200f, 200f, 320f, 250f)
        val crop = calc.computeCropBox(PageNumber(0), pageSize, sparse, true)

        assertFalse(crop.isAutoDetected)
        assertEquals(PdfRect.fromSize(pageSize), crop.rect)
    }

    @Test
    fun `odd and even pages maintain independent asymmetric binding crop boxes`() {
        val calc = AutoCropCalculator(paddingPt = 10f)
        val evenCrop = calc.computeCropBox(PageNumber(0), pageSize, PdfRect(90f, 70f, 560f, 720f), true)
        val oddCrop = calc.computeCropBox(PageNumber(1), pageSize, PdfRect(50f, 70f, 520f, 720f), true)

        assertEquals(80f, evenCrop.rect.left, 0.01f)
        assertEquals(40f, oddCrop.rect.left, 0.01f)
    }

    @Test
    fun `disabling auto crop strictly returns full uncropped page bounds`() {
        val calc = AutoCropCalculator(paddingPt = 12f)
        val crop = calc.computeCropBox(
            page = PageNumber(0),
            pageSize = pageSize,
            detectedBounds = PdfRect(72f, 72f, 540f, 720f),
            autoCropEnabled = false,
        )
        assertFalse(crop.isAutoDetected)
        assertEquals(PdfRect.fromSize(pageSize), crop.rect)
    }
}
