package com.inkedpdf.domain.usecase

import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.PdfEnginePort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SaveDocumentUseCaseTest {

    private val docRef = DocumentRef(DocumentId("d1"), "/sync/paper.pdf", "paper.pdf", isSafUri = false)
    private val session = OpenSession(
        sessionId = SessionId("s1"),
        handle = DocumentHandle(DocumentId("d1"), "paper.pdf", pageCount = 6, lastModifiedEpochMs = 1000L),
        localWorkingPath = "/sync/paper.pdf",
        sourceLastModifiedEpochMs = 1000L,
        sourceSizeBytes = 4096L,
    )

    @Test
    fun `falls back to full save when incremental save fails`() = runTest {
        val engine = FakePdfEngine(incrementalFails = true, integrityValid = true)
        val storage = FakeStorage()
        val useCase = SaveDocumentUseCase(engine, storage)

        val result = useCase.save(session, docRef)

        assertTrue(result is CommitResult.Success)
        assertTrue(engine.incrementalCalled)
        assertTrue(engine.fullSaveCalled)
        assertTrue(storage.commitCalled)
    }

    @Test
    fun `aborts commit when staged PDF fails integrity verification`() = runTest {
        val engine = FakePdfEngine(incrementalFails = false, integrityValid = false)
        val storage = FakeStorage()
        val useCase = SaveDocumentUseCase(engine, storage)

        val result = useCase.save(session, docRef)

        assertTrue(result is CommitResult.Failure)
        assertFalse("Must never commit corrupt staged PDF", storage.commitCalled)
    }

    private class FakePdfEngine(
        private val incrementalFails: Boolean,
        private val integrityValid: Boolean,
    ) : PdfEnginePort {
        var incrementalCalled = false
        var fullSaveCalled = false

        override suspend fun saveIncremental(sessionId: SessionId, outputPath: String): Result<Unit> {
            incrementalCalled = true
            return if (incrementalFails) Result.failure(IllegalStateException("cannot incremental")) else Result.success(Unit)
        }

        override suspend fun saveFull(sessionId: SessionId, outputPath: String): Result<Unit> {
            fullSaveCalled = true
            return Result.success(Unit)
        }

        override suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int): Boolean = integrityValid

        override suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy) = error("unused")
        override suspend fun close(sessionId: SessionId) = Unit
        override suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber) = error("unused")
        override suspend fun renderPage(sessionId: SessionId, page: PageNumber, cropBox: CropBox?, targetWidthPx: Int, targetHeightPx: Int, clipNormalized: PdfRect?, renderAnnotations: Boolean) = error("unused")
        override suspend fun extractPageText(sessionId: SessionId, page: PageNumber) = error("unused")
        override suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber): PdfRect? = null
        override suspend fun getOutline(sessionId: SessionId) = emptyList<OutlineItem>()
        override suspend fun getAnnotations(sessionId: SessionId, page: PageNumber) = emptyList<PageAnnotation>()
        override suspend fun addHighlight(sessionId: SessionId, page: PageNumber, quads: List<Quad>, color: HighlightColor, extractedText: String, opacity: Float) = error("unused")
        override suspend fun updateHighlightColor(sessionId: SessionId, page: PageNumber, id: AnnotationId, color: HighlightColor, opacity: Float) = Unit
        override suspend fun addInk(sessionId: SessionId, page: PageNumber, paths: List<InkPath>, color: InkColor, strokeWidthPt: Float) = error("unused")
        override suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId) = Unit
    }

    private class FakeStorage : DocumentStoragePort {
        var commitCalled = false
        override fun observeRootFolders(): Flow<List<FolderEntry>> = MutableStateFlow(emptyList())
        override suspend fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean) = error("unused")
        override suspend fun removeRootFolder(folderId: String) = Unit
        override suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder) = emptyList<StorageEntry>()
        override suspend fun prepareLocalFile(documentRef: DocumentRef) = error("unused")
        override fun createStagingOutputPath(documentId: DocumentId) = "/cache/staging/d1.tmp.pdf"
        override suspend fun commitSavedFile(
            documentRef: DocumentRef,
            modifiedTempFile: String,
            expectedLastModifiedMs: Long,
            expectedSizeBytes: Long,
            resolution: ConflictResolution?,
        ): CommitResult {
            commitCalled = true
            return CommitResult.Success(documentRef.uriOrPath, 2000L, 4096L)
        }
    }
}
