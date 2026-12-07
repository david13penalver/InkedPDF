package com.inkedpdf.domain

import com.inkedpdf.domain.engine.YInterval
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.PdfEnginePort
import com.inkedpdf.domain.port.PreferencesPort
import com.inkedpdf.domain.port.ReadingStatePort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.yield

internal class FakeBitmap(
    override val widthPx: Int = 100,
    override val heightPx: Int = 140,
    override val nativeHandle: Any = Any(),
) : RenderedPageBitmap

internal class FakePdfEnginePort(
    private val suspendBeforeReturn: Boolean = false,
) : PdfEnginePort {
    var openResult: Result<OpenSession>? = null
    var closedSessionIds = mutableListOf<SessionId>()
    var pageMetrics = PageMetrics(PageNumber(0), PdfSize(612f, 792f))
    var lastRenderClip: PdfRect? = null
    var lastRenderAnnotations: Boolean? = null
    var lastRenderedPage: PageNumber? = null
    var pageTextLayout = PageTextLayout(PageNumber(0), PdfSize(612f, 792f), emptyList())
    var detectedBounds: PdfRect? = PdfRect(50f, 50f, 550f, 740f)
    var gutterCrossingBands: List<YInterval> = listOf(YInterval(100f, 200f))
    var detectGutterCalled = false
    var outline: List<OutlineItem> = emptyList()
    var outlineError: Throwable? = null

    val annotationsById = linkedMapOf<AnnotationId, PageAnnotation>()
    var nextIdCounter = 1
    var incrementalResult: Result<Unit> = Result.success(Unit)
    var fullResult: Result<Unit> = Result.success(Unit)
    var integrityValid: Boolean = true
    var deletedIds = mutableListOf<AnnotationId>()
    var updatedColors = mutableListOf<Pair<AnnotationId, HighlightColor>>()

    override suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy): Result<OpenSession> {
        if (suspendBeforeReturn) yield()
        openResult?.let { return it }
        return Result.success(
            OpenSession(
                sessionId = SessionId("sess-1"),
                handle = DocumentHandle(documentRef.id, documentRef.displayName, 10, workingCopy.sourceLastModifiedEpochMs),
                localWorkingPath = workingCopy.localPath,
                sourceLastModifiedEpochMs = workingCopy.sourceLastModifiedEpochMs,
                sourceSizeBytes = workingCopy.sourceSizeBytes,
            ),
        )
    }

    override suspend fun close(sessionId: SessionId) {
        if (suspendBeforeReturn) yield()
        closedSessionIds += sessionId
    }

    override suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber): PageMetrics {
        if (suspendBeforeReturn) yield()
        return pageMetrics
    }

    override suspend fun renderPage(
        sessionId: SessionId,
        page: PageNumber,
        cropBox: CropBox?,
        targetWidthPx: Int,
        targetHeightPx: Int,
        clipNormalized: PdfRect?,
        renderAnnotations: Boolean,
    ): RenderedPageBitmap {
        if (suspendBeforeReturn) yield()
        lastRenderedPage = page
        lastRenderClip = clipNormalized
        lastRenderAnnotations = renderAnnotations
        return FakeBitmap(targetWidthPx, targetHeightPx)
    }

    override suspend fun extractPageText(sessionId: SessionId, page: PageNumber): PageTextLayout {
        if (suspendBeforeReturn) yield()
        return pageTextLayout
    }

    override suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber): PdfRect? {
        if (suspendBeforeReturn) yield()
        return detectedBounds
    }

    override suspend fun detectGutterCrossingBands(
        sessionId: SessionId,
        page: PageNumber,
        gutterX: Float,
    ): List<YInterval> {
        if (suspendBeforeReturn) yield()
        detectGutterCalled = true
        return gutterCrossingBands
    }

    override suspend fun getOutline(sessionId: SessionId): List<OutlineItem> {
        if (suspendBeforeReturn) yield()
        outlineError?.let { throw it }
        return outline
    }

    override suspend fun getAnnotations(sessionId: SessionId, page: PageNumber): List<PageAnnotation> {
        if (suspendBeforeReturn) yield()
        return annotationsById.values.filter { it.page == page }
    }

    override suspend fun addHighlight(
        sessionId: SessionId,
        page: PageNumber,
        quads: List<Quad>,
        color: HighlightColor,
        extractedText: String,
        opacity: Float,
    ): HighlightAnnotation {
        if (suspendBeforeReturn) yield()
        val id = AnnotationId("ann-${nextIdCounter++}")
        val created = HighlightAnnotation(id, page, quads, color, extractedText)
        annotationsById[id] = created
        return created
    }

    override suspend fun updateHighlightColor(
        sessionId: SessionId,
        page: PageNumber,
        id: AnnotationId,
        color: HighlightColor,
        opacity: Float,
    ) {
        if (suspendBeforeReturn) yield()
        updatedColors += id to color
        val existing = annotationsById[id] as? HighlightAnnotation
        if (existing != null) {
            annotationsById[id] = existing.copy(color = color)
        }
    }

    override suspend fun addInk(
        sessionId: SessionId,
        page: PageNumber,
        paths: List<InkPath>,
        color: InkColor,
        strokeWidthPt: Float,
    ): InkAnnotation {
        if (suspendBeforeReturn) yield()
        val id = AnnotationId("ann-${nextIdCounter++}")
        val created = InkAnnotation(id, page, paths, color, strokeWidthPt)
        annotationsById[id] = created
        return created
    }

    override suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId) {
        if (suspendBeforeReturn) yield()
        deletedIds += id
        annotationsById.remove(id)
    }

    override suspend fun saveIncremental(sessionId: SessionId, outputPath: String): Result<Unit> {
        if (suspendBeforeReturn) yield()
        return incrementalResult
    }

    override suspend fun saveFull(sessionId: SessionId, outputPath: String): Result<Unit> {
        if (suspendBeforeReturn) yield()
        return fullResult
    }

    override suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int): Boolean {
        if (suspendBeforeReturn) yield()
        return integrityValid
    }
}

internal class FakeDocumentStoragePort(
    private val suspendBeforeReturn: Boolean = false,
) : DocumentStoragePort {
    val foldersFlow = MutableStateFlow<List<FolderEntry>>(emptyList())
    var entriesToReturn: List<StorageEntry> = emptyList()
    var lastSortOrder: SortOrder? = null
    var prepareResult: Result<LocalWorkingCopy> = Result.success(
        LocalWorkingCopy("/cache/work.pdf", 1000L, 2048L),
    )
    var commitResult: CommitResult = CommitResult.Success("/docs/paper.pdf", 2000L, 2048L)
    var lastCommitResolution: ConflictResolution? = null
    var removedFolderIds = mutableListOf<String>()

    override fun observeRootFolders(): Flow<List<FolderEntry>> = foldersFlow

    override suspend fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean): Result<FolderEntry> {
        if (suspendBeforeReturn) yield()
        val entry = FolderEntry("folder-${foldersFlow.value.size + 1}", displayName, uriOrPath, isSafUri, 1234L)
        foldersFlow.value = foldersFlow.value + entry
        return Result.success(entry)
    }

    override suspend fun removeRootFolder(folderId: String) {
        if (suspendBeforeReturn) yield()
        removedFolderIds += folderId
        foldersFlow.value = foldersFlow.value.filterNot { it.id == folderId }
    }

    override suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder): List<StorageEntry> {
        if (suspendBeforeReturn) yield()
        lastSortOrder = sortOrder
        return entriesToReturn
    }

    override suspend fun prepareLocalFile(documentRef: DocumentRef): Result<LocalWorkingCopy> {
        if (suspendBeforeReturn) yield()
        return prepareResult
    }

    override fun createStagingOutputPath(documentId: DocumentId): String = "/cache/staging/${documentId.value}.tmp.pdf"

    override suspend fun commitSavedFile(
        documentRef: DocumentRef,
        modifiedTempFile: String,
        expectedLastModifiedMs: Long,
        expectedSizeBytes: Long,
        resolution: ConflictResolution?,
    ): CommitResult {
        if (suspendBeforeReturn) yield()
        lastCommitResolution = resolution
        return commitResult
    }
}

internal class FakeReadingStatePort(
    private val suspendBeforeReturn: Boolean = false,
) : ReadingStatePort {
    val states = mutableMapOf<DocumentId, ReadingState>()
    val recentFlow = MutableStateFlow<List<RecentDocument>>(emptyList())
    var lastObservedLimit: Int? = null

    override suspend fun getState(documentId: DocumentId): ReadingState? {
        if (suspendBeforeReturn) yield()
        return states[documentId]
    }

    override suspend fun upsertState(state: ReadingState) {
        if (suspendBeforeReturn) yield()
        states[state.documentId] = state
    }

    override fun observeRecentDocuments(limit: Int): Flow<List<RecentDocument>> {
        lastObservedLimit = limit
        return recentFlow
    }
}

internal class FakePreferencesPort : PreferencesPort {
    val settingsFlow = MutableStateFlow(AppSettings())

    override fun observeSettings(): Flow<AppSettings> = settingsFlow

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsFlow.value = transform(settingsFlow.value)
    }
}
