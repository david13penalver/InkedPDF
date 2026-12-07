package com.inkedpdf.domain.usecase

import com.inkedpdf.domain.engine.StrokeSimplifier
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.PdfEnginePort

class ManageAnnotationsUseCase(
    private val pdfEngine: PdfEnginePort,
) {
    suspend fun getAnnotations(sessionId: SessionId, page: PageNumber): List<PageAnnotation> =
        pdfEngine.getAnnotations(sessionId, page)

    suspend fun addHighlight(
        sessionId: SessionId,
        page: PageNumber,
        quads: List<Quad>,
        color: HighlightColor,
        extractedText: String,
        opacity: Float,
        history: AnnotationHistory,
    ): HighlightAnnotation {
        val created = pdfEngine.addHighlight(sessionId, page, quads, color, extractedText, opacity)
        history.record(AnnotationCommand.AddHighlight(created))
        return created
    }

    suspend fun recolorHighlight(
        sessionId: SessionId,
        annotation: HighlightAnnotation,
        newColor: HighlightColor,
        opacity: Float,
        history: AnnotationHistory,
    ): HighlightAnnotation {
        if (annotation.color == newColor) return annotation
        pdfEngine.updateHighlightColor(sessionId, annotation.page, annotation.id, newColor, opacity)
        history.record(
            AnnotationCommand.RecolorHighlight(
                page = annotation.page,
                id = annotation.id,
                oldColor = annotation.color,
                newColor = newColor,
            ),
        )
        return annotation.copy(color = newColor)
    }

    suspend fun addInk(
        sessionId: SessionId,
        page: PageNumber,
        paths: List<InkPath>,
        color: InkColor,
        strokeWidthPt: Float,
        history: AnnotationHistory,
    ): InkAnnotation {
        val simplified = paths.map { StrokeSimplifier.simplify(it) }
        val created = pdfEngine.addInk(sessionId, page, simplified, color, strokeWidthPt)
        history.record(AnnotationCommand.AddInk(created))
        return created
    }

    suspend fun deleteAnnotation(
        sessionId: SessionId,
        annotation: PageAnnotation,
        history: AnnotationHistory,
    ) {
        pdfEngine.deleteAnnotation(sessionId, annotation.page, annotation.id)
        when (annotation) {
            is HighlightAnnotation -> history.record(AnnotationCommand.DeleteHighlight(annotation))
            is InkAnnotation -> history.record(AnnotationCommand.DeleteInk(annotation))
        }
    }

    suspend fun undo(
        sessionId: SessionId,
        opacity: Float,
        history: AnnotationHistory,
    ): PageNumber? {
        val cmd = history.popUndo() ?: return null
        return when (cmd) {
            is AnnotationCommand.AddHighlight -> {
                pdfEngine.deleteAnnotation(sessionId, cmd.annotation.page, cmd.annotation.id)
                cmd.annotation.page
            }
            is AnnotationCommand.DeleteHighlight -> {
                val recreated = pdfEngine.addHighlight(
                    sessionId,
                    cmd.annotation.page,
                    cmd.annotation.quads,
                    cmd.annotation.color,
                    cmd.annotation.extractedText,
                    opacity,
                )
                history.remapId(cmd.annotation.id, recreated.id)
                cmd.annotation.page
            }
            is AnnotationCommand.RecolorHighlight -> {
                pdfEngine.updateHighlightColor(sessionId, cmd.page, cmd.id, cmd.oldColor, opacity)
                cmd.page
            }
            is AnnotationCommand.AddInk -> {
                pdfEngine.deleteAnnotation(sessionId, cmd.annotation.page, cmd.annotation.id)
                cmd.annotation.page
            }
            is AnnotationCommand.DeleteInk -> {
                val recreated = pdfEngine.addInk(
                    sessionId,
                    cmd.annotation.page,
                    cmd.annotation.paths,
                    cmd.annotation.color,
                    cmd.annotation.strokeWidthPt,
                )
                history.remapId(cmd.annotation.id, recreated.id)
                cmd.annotation.page
            }
        }
    }

    suspend fun redo(
        sessionId: SessionId,
        opacity: Float,
        history: AnnotationHistory,
    ): PageNumber? {
        val cmd = history.popRedo() ?: return null
        return when (cmd) {
            is AnnotationCommand.AddHighlight -> {
                val recreated = pdfEngine.addHighlight(
                    sessionId,
                    cmd.annotation.page,
                    cmd.annotation.quads,
                    cmd.annotation.color,
                    cmd.annotation.extractedText,
                    opacity,
                )
                history.remapId(cmd.annotation.id, recreated.id)
                cmd.annotation.page
            }
            is AnnotationCommand.DeleteHighlight -> {
                pdfEngine.deleteAnnotation(sessionId, cmd.annotation.page, cmd.annotation.id)
                cmd.annotation.page
            }
            is AnnotationCommand.RecolorHighlight -> {
                pdfEngine.updateHighlightColor(sessionId, cmd.page, cmd.id, cmd.newColor, opacity)
                cmd.page
            }
            is AnnotationCommand.AddInk -> {
                val recreated = pdfEngine.addInk(
                    sessionId,
                    cmd.annotation.page,
                    cmd.annotation.paths,
                    cmd.annotation.color,
                    cmd.annotation.strokeWidthPt,
                )
                history.remapId(cmd.annotation.id, recreated.id)
                cmd.annotation.page
            }
            is AnnotationCommand.DeleteInk -> {
                pdfEngine.deleteAnnotation(sessionId, cmd.annotation.page, cmd.annotation.id)
                cmd.annotation.page
            }
        }
    }
}
