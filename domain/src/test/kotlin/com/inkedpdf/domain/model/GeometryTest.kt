package com.inkedpdf.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    @Test
    fun `viewport transform round-trips accurately across zoom and crop states`() {
        val pageSize = PdfSize(width = 612f, height = 792f)
        val crop = CropBox(PdfRect(54f, 60f, 558f, 732f), isAutoDetected = true)
        val transform = ViewportTransform.create(
            pageSize = pageSize,
            cropBox = crop,
            viewportWidthPx = 1404,
            viewportHeightPx = 1872,
            userZoom = 2.0f,
            panOffsetX = 120f,
            panOffsetY = -80f,
        )

        val original = PdfPoint(300f, 410f)
        val screen = transform.pdfToScreen(original)
        val restored = transform.screenToPdf(screen)

        assertEquals(original.x, restored.x, 1e-3f)
        assertEquals(original.y, restored.y, 1e-3f)
    }

    @Test
    fun `annotation history tracks undo, redo, and id remapping`() {
        val history = AnnotationHistory()
        val id1 = AnnotationId("a1")
        val ann = HighlightAnnotation(
            id = id1,
            page = PageNumber(0),
            quads = listOf(Quad.fromRect(PdfRect(10f, 10f, 50f, 20f))),
            color = HighlightColor.YELLOW,
            extractedText = "hello",
        )
        history.record(AnnotationCommand.AddHighlight(ann))
        assertTrue(history.canUndo)

        val id2 = AnnotationId("a2")
        history.remapId(id1, id2)
        val popped = history.popUndo() as AnnotationCommand.AddHighlight
        assertEquals(id2, popped.annotation.id)
        assertTrue(history.canRedo)
    }
}
