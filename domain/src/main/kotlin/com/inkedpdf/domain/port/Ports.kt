package com.inkedpdf.domain.port

import com.inkedpdf.domain.model.*
import kotlinx.coroutines.flow.Flow

interface PdfEnginePort {
    suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy): Result<OpenSession>
    suspend fun close(sessionId: SessionId)

    suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber): PageMetrics
    suspend fun renderPage(
        sessionId: SessionId,
        page: PageNumber,
        cropBox: CropBox?,
        targetWidthPx: Int,
        targetHeightPx: Int,
        clipNormalized: PdfRect? = null,
        renderAnnotations: Boolean = true,
    ): RenderedPageBitmap

    suspend fun extractPageText(sessionId: SessionId, page: PageNumber): PageTextLayout
    suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber): PdfRect?
    suspend fun detectGutterCrossingBands(
        sessionId: SessionId,
        page: PageNumber,
        gutterX: Float,
    ): List<com.inkedpdf.domain.engine.YInterval> = emptyList()
    suspend fun getOutline(sessionId: SessionId): List<OutlineItem>

    suspend fun getAnnotations(sessionId: SessionId, page: PageNumber): List<PageAnnotation>
    suspend fun addHighlight(
        sessionId: SessionId,
        page: PageNumber,
        quads: List<Quad>,
        color: HighlightColor,
        extractedText: String,
        opacity: Float = 0.42f,
    ): HighlightAnnotation

    suspend fun updateHighlightColor(
        sessionId: SessionId,
        page: PageNumber,
        id: AnnotationId,
        color: HighlightColor,
        opacity: Float = 0.42f,
    )

    suspend fun addInk(
        sessionId: SessionId,
        page: PageNumber,
        paths: List<InkPath>,
        color: InkColor,
        strokeWidthPt: Float,
    ): InkAnnotation

    suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId)

    suspend fun saveIncremental(sessionId: SessionId, outputPath: String): Result<Unit>
    suspend fun saveFull(sessionId: SessionId, outputPath: String): Result<Unit>
    suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int): Boolean
}

interface DocumentStoragePort {
    fun observeRootFolders(): Flow<List<FolderEntry>>
    suspend fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean): Result<FolderEntry>
    suspend fun removeRootFolder(folderId: String)
    suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder = SortOrder.NAME_ASC): List<StorageEntry>

    suspend fun prepareLocalFile(documentRef: DocumentRef): Result<LocalWorkingCopy>
    fun createStagingOutputPath(documentId: DocumentId): String
    suspend fun commitSavedFile(
        documentRef: DocumentRef,
        modifiedTempFile: String,
        expectedLastModifiedMs: Long,
        expectedSizeBytes: Long,
        resolution: ConflictResolution? = null,
    ): CommitResult
}

interface ReadingStatePort {
    suspend fun getState(documentId: DocumentId): ReadingState?
    suspend fun upsertState(state: ReadingState)
    fun observeRecentDocuments(limit: Int = 20): Flow<List<RecentDocument>>
}

interface PreferencesPort {
    fun observeSettings(): Flow<AppSettings>
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings)
}
