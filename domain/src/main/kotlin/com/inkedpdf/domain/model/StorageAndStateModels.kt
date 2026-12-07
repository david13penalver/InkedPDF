package com.inkedpdf.domain.model

enum class ToolMode {
    HIGHLIGHT,
    DRAW,
    ERASE,
    PAN,
}

enum class ReadingViewMode {
    PAGE,
    COLUMN_FLOW,
}

enum class SortOrder {
    NAME_ASC,
    MODIFIED_DESC,
}

data class ReadingState(
    val documentId: DocumentId,
    val displayName: String,
    val uriOrPath: String,
    val isSafUri: Boolean,
    val lastPageIndex: Int,
    val totalPages: Int,
    val autoCropEnabled: Boolean,
    val lastOpenedEpochMs: Long,
    val viewMode: ReadingViewMode = ReadingViewMode.PAGE,
)

data class RecentDocument(
    val documentId: DocumentId,
    val displayName: String,
    val uriOrPath: String,
    val isSafUri: Boolean,
    val lastPageIndex: Int,
    val totalPages: Int,
    val lastOpenedEpochMs: Long,
)

data class FolderRef(
    val id: String,
    val uriOrPath: String,
    val isSafUri: Boolean,
)

data class FolderEntry(
    val id: String,
    val displayName: String,
    val uriOrPath: String,
    val isSafUri: Boolean,
    val addedEpochMs: Long,
)

sealed interface StorageEntry {
    val displayName: String
    val uriOrPath: String
    val isSafUri: Boolean
    val lastModifiedEpochMs: Long

    data class Folder(
        override val displayName: String,
        override val uriOrPath: String,
        override val isSafUri: Boolean,
        override val lastModifiedEpochMs: Long,
    ) : StorageEntry

    data class PdfFile(
        val documentId: DocumentId,
        override val displayName: String,
        override val uriOrPath: String,
        override val isSafUri: Boolean,
        override val lastModifiedEpochMs: Long,
        val sizeBytes: Long,
    ) : StorageEntry
}

data class LocalWorkingCopy(
    val localPath: String,
    val sourceLastModifiedEpochMs: Long,
    val sourceSizeBytes: Long,
)

enum class ConflictResolution {
    SAVE_AS_COPY,
    OVERWRITE_EXTERNAL,
    DISCARD_AND_RELOAD,
}

sealed interface CommitResult {
    data class Success(
        val savedUriOrPath: String,
        val newLastModifiedEpochMs: Long,
        val newSizeBytes: Long,
    ) : CommitResult

    data class ConflictDetected(
        val externalLastModifiedEpochMs: Long,
        val externalSizeBytes: Long,
    ) : CommitResult

    data class Failure(val message: String, val cause: Throwable? = null) : CommitResult
}

data class AppSettings(
    val defaultAutoCrop: Boolean = true,
    val defaultViewMode: ReadingViewMode = ReadingViewMode.PAGE,
    val defaultTool: ToolMode = ToolMode.HIGHLIGHT,
    val defaultHighlightColor: HighlightColor = HighlightColor.YELLOW,
    val defaultInkColor: InkColor = InkColor.RED,
    val defaultInkWidth: StrokeWidth = StrokeWidth.MEDIUM,
    val allowFingerDrawing: Boolean = false,
    val twoFingerSwipePagination: Boolean = true,
    val hardwareKeyPagination: Boolean = true,
    val highlightOpacity: Float = 0.42f,
)
