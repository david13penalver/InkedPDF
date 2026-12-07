package com.inkedpdf.domain.model

@JvmInline
value class DocumentId(val value: String)

@JvmInline
value class SessionId(val value: String)

@JvmInline
value class PageNumber(val index: Int) {
    init {
        require(index >= 0) { "Page index must be non-negative, got $index" }
    }

    val oneBased: Int get() = index + 1
}

/** Reference to a PDF document either on local filesystem or via Android SAF URI. */
data class DocumentRef(
    val id: DocumentId,
    val uriOrPath: String,
    val displayName: String,
    val isSafUri: Boolean,
)

data class DocumentHandle(
    val id: DocumentId,
    val displayName: String,
    val pageCount: Int,
    val lastModifiedEpochMs: Long,
)

data class OpenSession(
    val sessionId: SessionId,
    val handle: DocumentHandle,
    val localWorkingPath: String,
    val sourceLastModifiedEpochMs: Long,
    val sourceSizeBytes: Long,
)

data class PageMetrics(
    val page: PageNumber,
    val size: PdfSize,
)

enum class ColumnSpan {
    LEFT_COLUMN,
    RIGHT_COLUMN,
    FULL_WIDTH,
    UNKNOWN,
}

data class TextChar(
    val char: Char,
    val quad: Quad,
    val bbox: PdfRect,
)

data class TextLine(
    val text: String,
    val bbox: PdfRect,
    val chars: List<TextChar>,
)

data class TextBlock(
    val id: Int,
    val bbox: PdfRect,
    val lines: List<TextLine>,
    val columnSpan: ColumnSpan = ColumnSpan.UNKNOWN,
)

data class PageTextLayout(
    val page: PageNumber,
    val pageSize: PdfSize,
    val blocks: List<TextBlock>,
)

data class OutlineItem(
    val title: String,
    val page: PageNumber,
    val level: Int,
    val children: List<OutlineItem> = emptyList(),
)

/**
 * Platform-neutral rendered page image wrapper so :domain never imports android.graphics.Bitmap.
 * Adapters can subclass or wrap an Android Bitmap via [nativeHandle].
 */
interface RenderedPageBitmap {
    val widthPx: Int
    val heightPx: Int
    val nativeHandle: Any
}
