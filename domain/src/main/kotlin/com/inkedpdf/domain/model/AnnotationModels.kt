package com.inkedpdf.domain.model

@JvmInline
value class AnnotationId(val value: String)

/**
 * Kaleido 3 E-ink tuned highlight palette (Spec 04 §1.3).
 */
enum class HighlightColor(
    val displayName: String,
    val r: Float,
    val g: Float,
    val b: Float,
    val argbHex: Long,
) {
    YELLOW("Yellow", 1.00f, 0.90f, 0.00f, 0xFFFFE600),
    GREEN("Green", 0.29f, 0.87f, 0.29f, 0xFF4ADE4A),
    BLUE("Cyan-Blue", 0.22f, 0.71f, 1.00f, 0xFF38B6FF),
    PINK("Pink-Magenta", 1.00f, 0.40f, 0.70f, 0xFFFF66B2),
    ORANGE("Orange", 1.00f, 0.60f, 0.00f, 0xFFFF9900),
}

/**
 * Kaleido 3 E-ink high-contrast ink pen palette (Spec 04 §1.3).
 */
enum class InkColor(
    val displayName: String,
    val r: Float,
    val g: Float,
    val b: Float,
    val argbHex: Long,
) {
    BLACK("Black", 0.00f, 0.00f, 0.00f, 0xFF000000),
    RED("Red", 0.85f, 0.02f, 0.16f, 0xFFD90429),
    BLUE("Blue", 0.00f, 0.31f, 0.85f, 0xFF0050D8),
    GREEN("Green", 0.00f, 0.50f, 0.24f, 0xFF007F3D),
}

enum class StrokeWidth(
    val displayName: String,
    val widthPt: Float,
) {
    THIN("Thin", 1.2f),
    MEDIUM("Medium", 2.2f),
    THICK("Thick", 3.8f),
}

data class InkPath(
    val points: List<PdfPoint>,
)

sealed interface PageAnnotation {
    val id: AnnotationId
    val page: PageNumber
}

data class HighlightAnnotation(
    override val id: AnnotationId,
    override val page: PageNumber,
    val quads: List<Quad>,
    val color: HighlightColor,
    val extractedText: String,
) : PageAnnotation

data class InkAnnotation(
    override val id: AnnotationId,
    override val page: PageNumber,
    val paths: List<InkPath>,
    val color: InkColor,
    val strokeWidthPt: Float,
) : PageAnnotation

sealed interface AnnotationCommand {
    data class AddHighlight(val annotation: HighlightAnnotation) : AnnotationCommand
    data class DeleteHighlight(val annotation: HighlightAnnotation) : AnnotationCommand
    data class RecolorHighlight(
        val page: PageNumber,
        val id: AnnotationId,
        val oldColor: HighlightColor,
        val newColor: HighlightColor,
    ) : AnnotationCommand

    data class AddInk(val annotation: InkAnnotation) : AnnotationCommand
    data class DeleteInk(val annotation: InkAnnotation) : AnnotationCommand
}

/**
 * Pure domain undo/redo history stack for an open reading session.
 */
class AnnotationHistory(private val maxEntries: Int = 100) {
    private val undoStack = ArrayDeque<AnnotationCommand>()
    private val redoStack = ArrayDeque<AnnotationCommand>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun record(command: AnnotationCommand) {
        if (undoStack.size >= maxEntries) {
            undoStack.removeFirst()
        }
        undoStack.addLast(command)
        redoStack.clear()
    }

    /** Replaces the tracked AnnotationId when an annotation is recreated during undo/redo. */
    fun remapId(oldId: AnnotationId, newId: AnnotationId) {
        if (oldId == newId) return
        remapInQueue(undoStack, oldId, newId)
        remapInQueue(redoStack, oldId, newId)
    }

    fun popUndo(): AnnotationCommand? {
        val cmd = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(cmd)
        return cmd
    }

    fun popRedo(): AnnotationCommand? {
        val cmd = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(cmd)
        return cmd
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    private fun remapInQueue(queue: ArrayDeque<AnnotationCommand>, oldId: AnnotationId, newId: AnnotationId) {
        for (i in queue.indices) {
            queue[i] = when (val c = queue[i]) {
                is AnnotationCommand.AddHighlight ->
                    if (c.annotation.id == oldId) c.copy(annotation = c.annotation.copy(id = newId)) else c
                is AnnotationCommand.DeleteHighlight ->
                    if (c.annotation.id == oldId) c.copy(annotation = c.annotation.copy(id = newId)) else c
                is AnnotationCommand.RecolorHighlight ->
                    if (c.id == oldId) c.copy(id = newId) else c
                is AnnotationCommand.AddInk ->
                    if (c.annotation.id == oldId) c.copy(annotation = c.annotation.copy(id = newId)) else c
                is AnnotationCommand.DeleteInk ->
                    if (c.annotation.id == oldId) c.copy(annotation = c.annotation.copy(id = newId)) else c
            }
        }
    }
}
