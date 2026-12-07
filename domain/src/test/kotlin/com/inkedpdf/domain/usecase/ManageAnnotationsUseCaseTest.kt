package com.inkedpdf.domain.usecase

import com.inkedpdf.domain.FakePdfEnginePort
import com.inkedpdf.domain.model.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ManageAnnotationsUseCaseTest {

    private val sessionId = SessionId("s1")
    private val page0 = PageNumber(0)
    private val sampleQuad = Quad.fromRect(PdfRect(20f, 30f, 120f, 45f))

    @Test
    fun `addHighlight, getAnnotations, and recolorHighlight handle both same-color and new-color paths`() = runTest {
        val engine = FakePdfEnginePort()
        val useCase = ManageAnnotationsUseCase(engine)
        val history = AnnotationHistory()

        val created = useCase.addHighlight(
            sessionId = sessionId,
            page = page0,
            quads = listOf(sampleQuad),
            color = HighlightColor.YELLOW,
            extractedText = "abstract",
            opacity = 0.42f,
            history = history,
        )
        assertEquals(listOf<PageAnnotation>(created), useCase.getAnnotations(sessionId, page0))

        // Same color: early return without recording another command
        val sameColor = useCase.recolorHighlight(sessionId, created, HighlightColor.YELLOW, 0.42f, history)
        assertSame(created, sameColor)
        assertEquals(0, engine.updatedColors.size)

        // New color: updates engine and records RecolorHighlight
        val recolored = useCase.recolorHighlight(sessionId, created, HighlightColor.GREEN, 0.42f, history)
        assertEquals(HighlightColor.GREEN, recolored.color)
        assertEquals(1, engine.updatedColors.size)

        assertEquals(page0, useCase.undo(sessionId, 0.42f, history))
        assertEquals(HighlightColor.YELLOW, engine.updatedColors.last().second)

        assertEquals(page0, useCase.redo(sessionId, 0.42f, history))
        assertEquals(HighlightColor.GREEN, engine.updatedColors.last().second)
    }

    @Test
    fun `addInk simplifies paths and deleteAnnotation plus undo and redo cover all command variants`() = runTest {
        val engine = FakePdfEnginePort()
        val useCase = ManageAnnotationsUseCase(engine)
        val history = AnnotationHistory()

        // Empty stacks return null
        assertNull(useCase.undo(sessionId, 0.42f, history))
        assertNull(useCase.redo(sessionId, 0.42f, history))

        // Add highlight -> undo -> redo
        val h1 = useCase.addHighlight(sessionId, page0, listOf(sampleQuad), HighlightColor.BLUE, "intro", 0.42f, history)
        assertEquals(page0, useCase.undo(sessionId, 0.42f, history))
        assertFalse(engine.annotationsById.containsKey(h1.id))
        assertEquals(page0, useCase.redo(sessionId, 0.42f, history))
        val h1Remapped = engine.annotationsById.values.filterIsInstance<HighlightAnnotation>().single()

        // Delete highlight -> undo (recreates & remaps) -> redo (deletes again)
        useCase.deleteAnnotation(sessionId, h1Remapped, history)
        assertFalse(engine.annotationsById.containsKey(h1Remapped.id))
        assertEquals(page0, useCase.undo(sessionId, 0.42f, history))
        val h1Restored = engine.annotationsById.values.filterIsInstance<HighlightAnnotation>().single()
        assertEquals(HighlightColor.BLUE, h1Restored.color)
        assertEquals(page0, useCase.redo(sessionId, 0.42f, history))
        assertTrue(engine.annotationsById.values.filterIsInstance<HighlightAnnotation>().isEmpty())

        // Add ink with collinear points -> simplified before persisting -> undo -> redo
        val collinearStroke = InkPath(listOf(PdfPoint(0f, 0f), PdfPoint(50f, 0f), PdfPoint(100f, 0f)))
        val ink = useCase.addInk(sessionId, page0, listOf(collinearStroke), InkColor.RED, 2.2f, history)
        assertEquals(2, ink.paths.single().points.size)

        assertEquals(page0, useCase.undo(sessionId, 0.42f, history))
        assertFalse(engine.annotationsById.containsKey(ink.id))
        assertEquals(page0, useCase.redo(sessionId, 0.42f, history))
        val inkRemapped = engine.annotationsById.values.filterIsInstance<InkAnnotation>().single()

        // Delete ink -> undo (recreates & remaps) -> redo (deletes again)
        useCase.deleteAnnotation(sessionId, inkRemapped, history)
        assertTrue(engine.annotationsById.isEmpty())
        assertEquals(page0, useCase.undo(sessionId, 0.42f, history))
        val inkRestored = engine.annotationsById.values.filterIsInstance<InkAnnotation>().single()
        assertEquals(InkColor.RED, inkRestored.color)
        assertEquals(page0, useCase.redo(sessionId, 0.42f, history))
        assertTrue(engine.annotationsById.isEmpty())
    }
}
