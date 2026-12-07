package com.inkedpdf.cucumber

import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.ReadingStatePort
import com.inkedpdf.domain.usecase.LibraryUseCase
import com.inkedpdf.ui.library.LibraryViewModel
import com.inkedpdf.ui.library.sortStorageEntries
import io.cucumber.java.After
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class DirectoryLoadingSteps {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var vm: LibraryViewModel
    private lateinit var storage: FakeCountingStorage
    private val rootEntry = FolderEntry("root", "Papers", "content://root", isSafUri = true, addedEpochMs = 0L)
    private var pendingRefreshGate: CompletableDeferred<Unit>? = null

    @Before
    fun setUpMain() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDownMain() {
        Dispatchers.resetMain()
    }

    @Given("a synced root folder with 2 subfolders and 2 PDFs")
    fun setupRootFolder() {
        storage = FakeCountingStorage(
            entriesByUri = mutableMapOf(
                "content://root" to listOf(
                    StorageEntry.Folder("ZetaDir", "content://root/ZetaDir", true, 100L),
                    StorageEntry.Folder("AlphaDir", "content://root/AlphaDir", true, 200L),
                    StorageEntry.PdfFile(DocumentId("a"), "a_paper.pdf", "content://root/a", true, 1000L, 500L),
                    StorageEntry.PdfFile(DocumentId("b"), "b_paper.pdf", "content://root/b", true, 5000L, 600L),
                ),
            ),
        )
        vm = LibraryViewModel(LibraryUseCase(storage, FakeEmptyReadingState()))
        pendingRefreshGate = null
    }

    @Given("a subfolder {string} under the root folder")
    fun setupSubfolder(name: String) {
        storage.entriesByUri["content://root/$name"] = emptyList()
    }

    @When("I open the root folder")
    fun openRoot() {
        vm.openRootFolder(rootEntry)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @When("I open the root folder and then open subfolder {string}")
    fun openRootThenSub(name: String) {
        vm.openRootFolder(rootEntry)
        testDispatcher.scheduler.advanceUntilIdle()
        val sub = vm.uiState.value.currentEntries.filterIsInstance<StorageEntry.Folder>().first { it.displayName == name }
        vm.openSubfolder(sub)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @When("I toggle the library sort order")
    fun toggleSort() {
        vm.toggleSortOrder()
        testDispatcher.scheduler.runCurrent()
    }

    @When("a newly synced PDF {string} is added to the root folder while refresh is pending")
    fun addSyncedPdfBehindGate(pdfName: String) {
        val updated = storage.entriesByUri["content://root"].orEmpty() +
            StorageEntry.PdfFile(DocumentId("c"), pdfName, "content://root/$pdfName", true, 9000L, 800L)
        storage.entriesByUri["content://root"] = updated
        val gate = CompletableDeferred<Unit>()
        pendingRefreshGate = gate
        storage.gates["content://root"] = gate
    }

    @When("I navigate up to the root folder")
    fun navigateUp() {
        vm.navigateUp()
        testDispatcher.scheduler.runCurrent()
    }

    @When("the background folder refresh completes")
    fun completeRefresh() {
        pendingRefreshGate?.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @Then("storage listEntries was called {int} time")
    @Then("storage listEntries was still called {int} time")
    fun verifyListCalls(expected: Int) {
        assertEquals(expected, storage.listCalls)
    }

    @Then("loading indicator is false immediately")
    fun verifyNotLoading() {
        assertFalse(vm.uiState.value.isLoading)
    }

    @Then("the visible entry names are {string}, {string}, {string}, {string}")
    fun verifyFourNames(n1: String, n2: String, n3: String, n4: String) {
        assertEquals(listOf(n1, n2, n3, n4), vm.uiState.value.currentEntries.map { it.displayName })
    }

    @Then("the visible entry names are {string}, {string}, {string}, {string}, {string}")
    fun verifyFiveNames(n1: String, n2: String, n3: String, n4: String, n5: String) {
        assertEquals(listOf(n1, n2, n3, n4, n5), vm.uiState.value.currentEntries.map { it.displayName })
    }

    private class FakeCountingStorage(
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
            return sortStorageEntries(entriesByUri[folderRef.uriOrPath].orEmpty(), sortOrder)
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

    private class FakeEmptyReadingState : ReadingStatePort {
        override suspend fun getState(documentId: DocumentId): ReadingState? = null
        override suspend fun upsertState(state: ReadingState) = Unit
        override fun observeRecentDocuments(limit: Int): Flow<List<RecentDocument>> = MutableStateFlow(emptyList())
    }
}
