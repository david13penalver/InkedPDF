package com.inkedpdf.ui.library

import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.ReadingStatePort
import com.inkedpdf.domain.usecase.LibraryUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `toggling sort order re-sorts entries in memory with zero extra storage queries`() = runTest {
        val storage = CountingStoragePort(
            entriesByUri = mutableMapOf(
                "content://root" to listOf(
                    StorageEntry.Folder("SubB", "content://root/subb", true, 100L),
                    StorageEntry.Folder("SubA", "content://root/suba", true, 200L),
                    StorageEntry.PdfFile(DocumentId("1"), "alpha.pdf", "content://root/alpha", true, 1000L, 500L),
                    StorageEntry.PdfFile(DocumentId("2"), "beta.pdf", "content://root/beta", true, 5000L, 600L),
                ),
            ),
        )
        val vm = LibraryViewModel(LibraryUseCase(storage, EmptyReadingStatePort()))
        vm.openRootFolder(FolderEntry("r1", "Papers", "content://root", true, 0L))
        advanceUntilIdle()

        assertEquals(1, storage.listCalls)
        assertEquals(listOf("SubA", "SubB", "alpha.pdf", "beta.pdf"), vm.uiState.value.currentEntries.map { it.displayName })

        vm.toggleSortOrder()
        advanceUntilIdle()

        assertEquals("Sort toggle must NOT re-query storage", 1, storage.listCalls)
        assertEquals(listOf("SubA", "SubB", "beta.pdf", "alpha.pdf"), vm.uiState.value.currentEntries.map { it.displayName })
    }

    @Test
    fun `navigating back to cached folder renders immediately without loading state then applies background refresh`() = runTest {
        val initialRootEntries = listOf(
            StorageEntry.Folder("Sub", "content://root/sub", true, 100L),
            StorageEntry.PdfFile(DocumentId("1"), "old.pdf", "content://root/old", true, 1000L, 500L),
        )
        val refreshedRootEntries = initialRootEntries + StorageEntry.PdfFile(
            DocumentId("2"),
            "new_synced.pdf",
            "content://root/new",
            true,
            2000L,
            700L,
        )

        val storage = CountingStoragePort(
            entriesByUri = mutableMapOf(
                "content://root" to initialRootEntries,
                "content://root/sub" to emptyList(),
            ),
        )
        val vm = LibraryViewModel(LibraryUseCase(storage, EmptyReadingStatePort()))

        // 1. Open root (cache miss -> populates cache)
        vm.openRootFolder(FolderEntry("r1", "Papers", "content://root", true, 0L))
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.currentEntries.size)

        // 2. Open subfolder
        vm.openSubfolder(StorageEntry.Folder("Sub", "content://root/sub", true, 100L))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.currentEntries.isEmpty())

        // 3. Simulate a newly synced file in root and pause next root fetch
        val refreshGate = CompletableDeferred<Unit>()
        storage.entriesByUri["content://root"] = refreshedRootEntries
        storage.gates["content://root"] = refreshGate

        // 4. Navigate up -> must show cached entries IMMEDIATELY with isLoading == false
        vm.navigateUp()
        runCurrent()
        assertFalse("Cached folder must not flash loading state", vm.uiState.value.isLoading)
        assertEquals(listOf("Sub", "old.pdf"), vm.uiState.value.currentEntries.map { it.displayName })

        // 5. Complete quiet background refresh -> newly synced file appears
        refreshGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("Sub", "new_synced.pdf", "old.pdf"), vm.uiState.value.currentEntries.map { it.displayName })
    }

    @Test
    fun `rapid folder switch cancels stale load so final folder entries always win`() = runTest {
        val slowGate = CompletableDeferred<Unit>()
        val storage = CountingStoragePort(
            entriesByUri = mutableMapOf(
                "content://slow" to listOf(StorageEntry.PdfFile(DocumentId("s"), "stale.pdf", "content://slow/s", true, 1L, 1L)),
                "content://fast" to listOf(StorageEntry.PdfFile(DocumentId("f"), "winner.pdf", "content://fast/f", true, 2L, 2L)),
            ),
            gates = mutableMapOf("content://slow" to slowGate),
        )
        val vm = LibraryViewModel(LibraryUseCase(storage, EmptyReadingStatePort()))

        vm.openRootFolder(FolderEntry("slow", "Slow", "content://slow", true, 0L))
        runCurrent()
        vm.openRootFolder(FolderEntry("fast", "Fast", "content://fast", true, 0L))
        advanceUntilIdle()

        slowGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("winner.pdf"), vm.uiState.value.currentEntries.map { it.displayName })
    }

    private class CountingStoragePort(
        val entriesByUri: MutableMap<String, List<StorageEntry>>,
        val gates: MutableMap<String, CompletableDeferred<Unit>> = mutableMapOf(),
    ) : DocumentStoragePort {
        var listCalls = 0
        override fun observeRootFolders(): Flow<List<FolderEntry>> = MutableStateFlow(emptyList())
        override suspend fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean) = error("unused")
        override suspend fun removeRootFolder(folderId: String) = Unit
        override suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder): List<StorageEntry> {
            listCalls++
            gates[folderRef.uriOrPath]?.await()
            val raw = entriesByUri[folderRef.uriOrPath].orEmpty()
            return sortStorageEntries(raw, sortOrder)
        }
        override suspend fun prepareLocalFile(documentRef: DocumentRef) = error("unused")
        override fun createStagingOutputPath(documentId: DocumentId) = "/tmp/s.pdf"
        override suspend fun commitSavedFile(
            documentRef: DocumentRef,
            modifiedTempFile: String,
            expectedLastModifiedMs: Long,
            expectedSizeBytes: Long,
            resolution: ConflictResolution?,
        ) = error("unused")
    }

    private class EmptyReadingStatePort : ReadingStatePort {
        override suspend fun getState(documentId: DocumentId): ReadingState? = null
        override suspend fun upsertState(state: ReadingState) = Unit
        override fun observeRecentDocuments(limit: Int): Flow<List<RecentDocument>> = MutableStateFlow(emptyList())
    }
}
