package com.inkedpdf.adapters.storage

import com.inkedpdf.domain.model.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalDocumentStorageAdapterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `staging output path lives outside watched synced folder`() {
        val cacheDir = tempFolder.newFolder("cache")
        val syncedDir = tempFolder.newFolder("drive_sync")
        val adapter = DirectFilesystemGateway(stagingDir = File(cacheDir, "staging"))

        val stagingPath = adapter.createStagingOutputPath(DocumentId("doc-123"))
        assertFalse(
            "Staging path must not be inside synced folder",
            File(stagingPath).canonicalPath.startsWith(syncedDir.canonicalPath),
        )
        assertTrue(File(stagingPath).parentFile!!.canonicalPath.startsWith(cacheDir.canonicalPath))
    }

    @Test
    fun `opening and preparing a local file never modifies its timestamp or contents`() = runTest {
        val syncedDir = tempFolder.newFolder("drive_sync")
        val target = File(syncedDir, "paper.pdf").apply { writeText("ORIGINAL_PDF_BYTES") }
        val originalModified = target.lastModified()
        val originalSize = target.length()

        val gateway = DirectFilesystemGateway(stagingDir = File(tempFolder.newFolder("cache"), "staging"))
        val docRef = DocumentRef(DocumentId("d1"), target.absolutePath, target.name, isSafUri = false)

        val working = gateway.prepareLocalFile(docRef).getOrThrow()
        assertEquals(originalModified, target.lastModified())
        assertEquals(originalSize, target.length())
        assertEquals("ORIGINAL_PDF_BYTES", target.readText())
        assertEquals(originalModified, working.sourceLastModifiedEpochMs)
        assertEquals(originalSize, working.sourceSizeBytes)
    }

    @Test
    fun `detects external modification conflict and avoids silent overwrite`() = runTest {
        val syncedDir = tempFolder.newFolder("drive_sync")
        val cacheDir = tempFolder.newFolder("cache")
        val target = File(syncedDir, "paper.pdf").apply {
            writeText("V1_ORIGINAL")
            setLastModified(1_000_000L)
        }
        val expectedMod = target.lastModified()
        val expectedSize = target.length()

        // Simulate external Google Drive sync updating the file before InkedPDF saves
        target.writeText("V2_REMOTE_SYNC_UPDATE")
        target.setLastModified(2_000_000L)

        val gateway = DirectFilesystemGateway(stagingDir = File(cacheDir, "staging"))
        val staged = File(gateway.createStagingOutputPath(DocumentId("d1"))).apply {
            writeText("INKED_LOCAL_ANNOTATIONS")
        }
        val docRef = DocumentRef(DocumentId("d1"), target.absolutePath, target.name, isSafUri = false)

        val result = gateway.commitLocalFile(docRef, staged.absolutePath, expectedMod, expectedSize, resolution = null)
        assertTrue("Expected ConflictDetected, got $result", result is CommitResult.ConflictDetected)
        assertEquals("V2_REMOTE_SYNC_UPDATE", target.readText())
    }

    @Test
    fun `conflict resolution SAVE_AS_COPY creates annotated copy leaving external file untouched`() = runTest {
        val syncedDir = tempFolder.newFolder("drive_sync")
        val cacheDir = tempFolder.newFolder("cache")
        val target = File(syncedDir, "paper.pdf").apply { writeText("EXTERNAL_VERSION") }
        val gateway = DirectFilesystemGateway(stagingDir = File(cacheDir, "staging"))
        val staged = File(gateway.createStagingOutputPath(DocumentId("d1"))).apply {
            writeText("LOCAL_ANNOTATED_VERSION")
        }
        val docRef = DocumentRef(DocumentId("d1"), target.absolutePath, target.name, isSafUri = false)

        val result = gateway.commitLocalFile(
            docRef,
            staged.absolutePath,
            expectedLastModifiedMs = 1L,
            expectedSizeBytes = 1L,
            resolution = ConflictResolution.SAVE_AS_COPY,
        )

        assertTrue(result is CommitResult.Success)
        val savedCopy = File((result as CommitResult.Success).savedUriOrPath)
        assertTrue(savedCopy.name.contains("paper_annotated"))
        assertEquals("LOCAL_ANNOTATED_VERSION", savedCopy.readText())
        assertEquals("EXTERNAL_VERSION", target.readText())
    }

    @Test
    fun `conflict resolution OVERWRITE_EXTERNAL and DISCARD_AND_RELOAD behave safely`() = runTest {
        val syncedDir = tempFolder.newFolder("drive_sync")
        val cacheDir = tempFolder.newFolder("cache")
        val target = File(syncedDir, "paper.pdf").apply { writeText("EXTERNAL_VERSION") }
        val gateway = DirectFilesystemGateway(stagingDir = File(cacheDir, "staging"))
        val docRef = DocumentRef(DocumentId("d1"), target.absolutePath, target.name, isSafUri = false)

        val stagedDiscard = File(gateway.createStagingOutputPath(DocumentId("d1"))).apply { writeText("LOCAL_A") }
        val discardRes = gateway.commitLocalFile(docRef, stagedDiscard.absolutePath, 1L, 1L, ConflictResolution.DISCARD_AND_RELOAD)
        assertTrue(discardRes is CommitResult.Success)
        assertEquals("EXTERNAL_VERSION", target.readText())

        val stagedOverwrite = File(gateway.createStagingOutputPath(DocumentId("d1"))).apply { writeText("LOCAL_B") }
        val overwriteRes = gateway.commitLocalFile(docRef, stagedOverwrite.absolutePath, 1L, 1L, ConflictResolution.OVERWRITE_EXTERNAL)
        assertTrue(overwriteRes is CommitResult.Success)
        assertEquals("LOCAL_B", target.readText())
    }
}
