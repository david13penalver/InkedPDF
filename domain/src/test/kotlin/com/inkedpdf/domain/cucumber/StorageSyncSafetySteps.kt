package com.inkedpdf.domain.cucumber

import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.PdfEnginePort
import com.inkedpdf.domain.usecase.SaveDocumentUseCase
import io.cucumber.java.After
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import java.io.File
import java.nio.file.Files

class StorageSyncSafetySteps {
    private var tempRoot: File? = null
    private lateinit var syncedFile: File
    private lateinit var stagingFile: File
    private lateinit var docRef: DocumentRef
    private lateinit var session: OpenSession
    private var incrementalFails = false
    private var integrityValid = true
    private var fullSaveCalled = false
    private var lastCommitResult: CommitResult? = null

    @After
    fun cleanupTemp() {
        tempRoot?.deleteRecursively()
        tempRoot = null
    }

    @Given("a synced PDF file on disk with original bytes {string}")
    fun createSyncedFile(content: String) {
        val dir = Files.createTempDirectory("inked_cucumber_sync").toFile()
        tempRoot = dir
        val syncDir = File(dir, "drive_sync").apply { mkdirs() }
        val cacheDir = File(dir, "cache_staging").apply { mkdirs() }
        syncedFile = File(syncDir, "paper.pdf").apply {
            writeText(content)
            setLastModified(1_000_000L)
        }
        stagingFile = File(cacheDir, "paper.tmp.pdf")
        docRef = DocumentRef(DocumentId("d1"), syncedFile.absolutePath, syncedFile.name, isSafUri = false)
        session = OpenSession(
            sessionId = SessionId("s1"),
            handle = DocumentHandle(docRef.id, docRef.displayName, pageCount = 8, lastModifiedEpochMs = syncedFile.lastModified()),
            localWorkingPath = syncedFile.absolutePath,
            sourceLastModifiedEpochMs = syncedFile.lastModified(),
            sourceSizeBytes = syncedFile.length(),
        )
        incrementalFails = false
        integrityValid = true
        fullSaveCalled = false
        lastCommitResult = null
    }

    @Given("a PDF engine where incremental save fails but full save succeeds with valid integrity")
    fun engineIncrementalFails() {
        incrementalFails = true
        integrityValid = true
    }

    @Given("a PDF engine that produces a corrupt staged file failing integrity check")
    fun engineCorruptStaged() {
        incrementalFails = false
        integrityValid = false
    }

    @Given("an open reading session captured before an external sync updated the file to {string}")
    fun simulateExternalSync(remoteContent: String) {
        syncedFile.writeText(remoteContent)
        syncedFile.setLastModified(2_500_000L)
    }

    @When("I save annotations to the document without conflict resolution")
    fun saveWithoutResolution() = runBlocking {
        lastCommitResult = buildUseCase().save(session, docRef, resolution = null)
    }

    @When("I re-save annotations resolving the conflict with SAVE_AS_COPY")
    fun saveWithCopyResolution() = runBlocking {
        lastCommitResult = buildUseCase().save(session, docRef, resolution = ConflictResolution.SAVE_AS_COPY)
    }

    @Then("the save commit succeeds")
    fun verifyCommitSuccess() {
        assertTrue("Expected Success, got $lastCommitResult", lastCommitResult is CommitResult.Success)
    }

    @Then("full save fallback was invoked")
    fun verifyFullSaveInvoked() {
        assertTrue(fullSaveCalled)
    }

    @Then("the synced file on disk now contains {string}")
    fun verifySyncedContent(expected: String) {
        assertEquals(expected, syncedFile.readText())
    }

    @Then("the save commit fails with an integrity error")
    fun verifyIntegrityFailure() {
        assertTrue("Expected Failure, got $lastCommitResult", lastCommitResult is CommitResult.Failure)
    }

    @Then("the synced file on disk still contains {string}")
    fun verifySyncedUnchanged(expected: String) {
        assertEquals(expected, syncedFile.readText())
    }

    @Then("a sync conflict is detected")
    fun verifyConflictDetected() {
        assertTrue("Expected ConflictDetected, got $lastCommitResult", lastCommitResult is CommitResult.ConflictDetected)
    }

    @Then("the save commit succeeds as a new annotated copy")
    fun verifyCopyCreated() {
        val success = lastCommitResult as? CommitResult.Success
        assertNotNull(success)
        val copyFile = File(success!!.savedUriOrPath)
        assertTrue(copyFile.exists())
        assertTrue(copyFile.name.contains("paper_annotated"))
        assertEquals("PDF_ANNOTATED", copyFile.readText())
    }

    private fun buildUseCase(): SaveDocumentUseCase {
        val engine = object : PdfEnginePort {
            override suspend fun saveIncremental(sessionId: SessionId, outputPath: String): Result<Unit> {
                if (incrementalFails) return Result.failure(IllegalStateException("incremental unsupported"))
                File(outputPath).writeText("PDF_ANNOTATED")
                return Result.success(Unit)
            }

            override suspend fun saveFull(sessionId: SessionId, outputPath: String): Result<Unit> {
                fullSaveCalled = true
                File(outputPath).writeText("PDF_ANNOTATED")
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

        val storage = object : DocumentStoragePort {
            override fun observeRootFolders(): Flow<List<FolderEntry>> = MutableStateFlow(emptyList())
            override suspend fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean) = error("unused")
            override suspend fun removeRootFolder(folderId: String) = Unit
            override suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder) = emptyList<StorageEntry>()
            override suspend fun prepareLocalFile(documentRef: DocumentRef) = error("unused")
            override fun createStagingOutputPath(documentId: DocumentId) = stagingFile.absolutePath
            override suspend fun commitSavedFile(
                documentRef: DocumentRef,
                modifiedTempFile: String,
                expectedLastModifiedMs: Long,
                expectedSizeBytes: Long,
                resolution: ConflictResolution?,
            ): CommitResult {
                val staged = File(modifiedTempFile)
                val target = File(documentRef.uriOrPath)
                if (resolution == null && (target.lastModified() != expectedLastModifiedMs || target.length() != expectedSizeBytes)) {
                    return CommitResult.ConflictDetected(target.lastModified(), target.length())
                }
                val dest = if (resolution == ConflictResolution.SAVE_AS_COPY) {
                    File(target.parentFile, "${target.nameWithoutExtension}_annotated.pdf")
                } else {
                    target
                }
                staged.copyTo(dest, overwrite = true)
                return CommitResult.Success(dest.absolutePath, dest.lastModified(), dest.length())
            }
        }
        return SaveDocumentUseCase(engine, storage)
    }
}
