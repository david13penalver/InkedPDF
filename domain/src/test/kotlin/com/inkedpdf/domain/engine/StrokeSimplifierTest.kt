package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.InkPath
import com.inkedpdf.domain.model.PdfPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokeSimplifierTest {

    @Test
    fun `simplifies collinear dense stylus points while preserving sharp arrowhead vertex`() {
        // Shaft from (0,0) to (100,0) with 50 collinear points, then sharp turn to (85, 15)
        val points = buildList {
            for (i in 0..50) {
                add(PdfPoint(i * 2f, 0f))
            }
            add(PdfPoint(92.5f, 7.5f))
            add(PdfPoint(85f, 15f))
        }
        val simplified = StrokeSimplifier.simplify(InkPath(points), epsilonPt = 0.35f)

        assertTrue("Expected drastic point reduction, got ${simplified.points.size}", simplified.points.size <= 4)
        assertEquals(PdfPoint(0f, 0f), simplified.points.first())
        assertEquals(PdfPoint(85f, 15f), simplified.points.last())
        assertTrue("Arrowhead tip (100,0) must be preserved", simplified.points.contains(PdfPoint(100f, 0f)))
    }

    @Test
    fun `short two-point or single-point tap strokes are preserved untouched`() {
        val twoPt = InkPath(listOf(PdfPoint(10f, 10f), PdfPoint(12f, 12f)))
        assertEquals(twoPt, StrokeSimplifier.simplify(twoPt))
    }
}
