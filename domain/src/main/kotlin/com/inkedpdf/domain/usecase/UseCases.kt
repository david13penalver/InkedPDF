package com.inkedpdf.domain.usecase

import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.PdfEnginePort
import com.inkedpdf.domain.port.PreferencesPort
import com.inkedpdf.domain.port.ReadingStatePort
import kotlinx.coroutines.flow.Flow

class LibraryUseCase(
    private val storagePort: DocumentStoragePort,
    private val readingStatePort: ReadingStatePort,
) {
    fun observeRootFolders(): Flow<List<FolderEntry>> = storagePort.observeRootFolders()

    fun observeRecentDocuments(limit: Int = 20): Flow<List<RecentDocument>> =
        readingStatePort.observeRecentDocuments(limit)

    suspend fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean): Result<FolderEntry> =
        storagePort.addRootFolder(uriOrPath, displayName, isSafUri)

    suspend fun removeRootFolder(folderId: String) = storagePort.removeRootFolder(folderId)

    suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder = SortOrder.NAME_ASC): List<StorageEntry> =
        storagePort.listEntries(folderRef, sortOrder)
}

class OpenDocumentUseCase(
    private val storagePort: DocumentStoragePort,
    private val pdfEngine: PdfEnginePort,
    private val readingStatePort: ReadingStatePort,
    private val preferencesPort: PreferencesPort,
) {
    data class OpenedDocument(
        val session: OpenSession,
        val initialPage: PageNumber,
        val autoCropEnabled: Boolean,
        val viewMode: ReadingViewMode,
        val outline: List<OutlineItem>,
    )

    suspend fun open(
        documentRef: DocumentRef,
        defaultAutoCrop: Boolean,
        defaultViewMode: ReadingViewMode = ReadingViewMode.PAGE,
    ): Result<OpenedDocument> {
        val workingCopyResult = storagePort.prepareLocalFile(documentRef)
        val workingCopy = workingCopyResult.getOrElse { return Result.failure(it) }

        val sessionResult = pdfEngine.open(documentRef, workingCopy)
        val session = sessionResult.getOrElse { return Result.failure(it) }

        val savedState = readingStatePort.getState(documentRef.id)
        val maxPageIdx = (session.handle.pageCount - 1).coerceAtLeast(0)
        val initialIdx = (savedState?.lastPageIndex ?: 0).coerceIn(0, maxPageIdx)
        val autoCrop = savedState?.autoCropEnabled ?: defaultAutoCrop
        val viewMode = savedState?.viewMode ?: defaultViewMode

        // Record opening in Room only (never touches PDF file on disk!)
        readingStatePort.upsertState(
            ReadingState(
                documentId = documentRef.id,
                displayName = documentRef.displayName,
                uriOrPath = documentRef.uriOrPath,
                isSafUri = documentRef.isSafUri,
                lastPageIndex = initialIdx,
                totalPages = session.handle.pageCount,
                autoCropEnabled = autoCrop,
                lastOpenedEpochMs = System.currentTimeMillis(),
                viewMode = viewMode,
            ),
        )

        val outline = runCatching { pdfEngine.getOutline(session.sessionId) }.getOrDefault(emptyList())
        return Result.success(
            OpenedDocument(
                session = session,
                initialPage = PageNumber(initialIdx),
                autoCropEnabled = autoCrop,
                viewMode = viewMode,
                outline = outline,
            ),
        )
    }

    suspend fun updateProgress(
        documentRef: DocumentRef,
        totalPages: Int,
        currentPage: PageNumber,
        autoCropEnabled: Boolean,
        viewMode: ReadingViewMode = ReadingViewMode.PAGE,
    ) {
        readingStatePort.upsertState(
            ReadingState(
                documentId = documentRef.id,
                displayName = documentRef.displayName,
                uriOrPath = documentRef.uriOrPath,
                isSafUri = documentRef.isSafUri,
                lastPageIndex = currentPage.index,
                totalPages = totalPages,
                autoCropEnabled = autoCropEnabled,
                lastOpenedEpochMs = System.currentTimeMillis(),
                viewMode = viewMode,
            ),
        )
    }

    suspend fun close(sessionId: SessionId) {
        pdfEngine.close(sessionId)
    }
}

class RenderPageUseCase(
    private val pdfEngine: PdfEnginePort,
) {
    suspend fun getMetrics(sessionId: SessionId, page: PageNumber): PageMetrics =
        pdfEngine.getPageMetrics(sessionId, page)

    suspend fun render(
        sessionId: SessionId,
        page: PageNumber,
        cropBox: CropBox?,
        targetWidthPx: Int,
        targetHeightPx: Int,
        clipNormalized: PdfRect? = null,
    ): RenderedPageBitmap = pdfEngine.renderPage(
        sessionId = sessionId,
        page = page,
        cropBox = cropBox,
        targetWidthPx = targetWidthPx,
        targetHeightPx = targetHeightPx,
        clipNormalized = clipNormalized,
        renderAnnotations = true,
    )
}

class SaveDocumentUseCase(
    private val pdfEngine: PdfEnginePort,
    private val storagePort: DocumentStoragePort,
) {
    suspend fun save(
        session: OpenSession,
        documentRef: DocumentRef,
        resolution: ConflictResolution? = null,
    ): CommitResult {
        val stagingPath = storagePort.createStagingOutputPath(documentRef.id)
        val incrementalResult = pdfEngine.saveIncremental(session.sessionId, stagingPath)
        val saveOutcome = if (incrementalResult.isSuccess) {
            incrementalResult
        } else {
            pdfEngine.saveFull(session.sessionId, stagingPath)
        }

        if (saveOutcome.isFailure) {
            return CommitResult.Failure(
                message = saveOutcome.exceptionOrNull()?.message ?: "Failed to serialize PDF",
                cause = saveOutcome.exceptionOrNull(),
            )
        }

        val valid = pdfEngine.verifyPdfIntegrity(stagingPath, session.handle.pageCount)
        if (!valid) {
            return CommitResult.Failure("Staged PDF failed integrity verification")
        }

        return storagePort.commitSavedFile(
            documentRef = documentRef,
            modifiedTempFile = stagingPath,
            expectedLastModifiedMs = session.sourceLastModifiedEpochMs,
            expectedSizeBytes = session.sourceSizeBytes,
            resolution = resolution,
        )
    }
}
