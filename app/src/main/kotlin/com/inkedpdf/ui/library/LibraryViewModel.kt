package com.inkedpdf.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.usecase.LibraryUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryTab {
    RECENT,
    FOLDERS,
}

data class FolderBreadcrumb(
    val displayName: String,
    val folderRef: FolderRef,
)

data class LibraryUiState(
    val activeTab: LibraryTab = LibraryTab.RECENT,
    val sortOrder: SortOrder = SortOrder.NAME_ASC,
    val rootFolders: List<FolderEntry> = emptyList(),
    val recentDocuments: List<RecentDocument> = emptyList(),
    val breadcrumbs: List<FolderBreadcrumb> = emptyList(),
    val currentEntries: List<StorageEntry> = emptyList(),
    val isLoading: Boolean = false,
)

fun sortStorageEntries(entries: List<StorageEntry>, sortOrder: SortOrder): List<StorageEntry> {
    if (entries.isEmpty()) return entries
    val folders = entries.filterIsInstance<StorageEntry.Folder>()
        .sortedBy { it.displayName.lowercase() }
    val pdfs = entries.filterIsInstance<StorageEntry.PdfFile>().let { list ->
        when (sortOrder) {
            SortOrder.NAME_ASC -> list.sortedBy { it.displayName.lowercase() }
            SortOrder.MODIFIED_DESC -> list.sortedByDescending { it.lastModifiedEpochMs }
        }
    }
    return folders + pdfs
}

class LibraryViewModel(
    private val libraryUseCase: LibraryUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val folderCache = object : LinkedHashMap<String, List<StorageEntry>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<StorageEntry>>): Boolean =
            size > MAX_CACHED_FOLDERS
    }
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            libraryUseCase.observeRootFolders().collect { roots ->
                _uiState.update { it.copy(rootFolders = roots) }
            }
        }
        viewModelScope.launch {
            libraryUseCase.observeRecentDocuments(limit = 30).collect { recents ->
                _uiState.update { it.copy(recentDocuments = recents) }
            }
        }
    }

    fun selectTab(tab: LibraryTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun toggleSortOrder() {
        val next = if (_uiState.value.sortOrder == SortOrder.NAME_ASC) {
            SortOrder.MODIFIED_DESC
        } else {
            SortOrder.NAME_ASC
        }
        _uiState.update { state ->
            state.copy(
                sortOrder = next,
                currentEntries = sortStorageEntries(state.currentEntries, next),
            )
        }
    }

    fun addRootFolder(uriOrPath: String, displayName: String, isSafUri: Boolean) {
        viewModelScope.launch {
            libraryUseCase.addRootFolder(uriOrPath, displayName, isSafUri)
            _uiState.update { it.copy(activeTab = LibraryTab.FOLDERS) }
        }
    }

    fun removeRootFolder(folderId: String) {
        viewModelScope.launch {
            libraryUseCase.removeRootFolder(folderId)
        }
    }

    fun openRootFolder(entry: FolderEntry) {
        val ref = FolderRef(entry.id, entry.uriOrPath, entry.isSafUri)
        val crumbs = listOf(FolderBreadcrumb(entry.displayName, ref))
        loadFolder(ref, crumbs)
    }

    fun openSubfolder(folder: StorageEntry.Folder) {
        val ref = FolderRef(folder.uriOrPath, folder.uriOrPath, folder.isSafUri)
        val crumbs = _uiState.value.breadcrumbs + FolderBreadcrumb(folder.displayName, ref)
        loadFolder(ref, crumbs)
    }

    fun navigateUp(): Boolean {
        val crumbs = _uiState.value.breadcrumbs
        if (crumbs.isEmpty()) return false
        if (crumbs.size == 1) {
            loadJob?.cancel()
            _uiState.update { it.copy(breadcrumbs = emptyList(), currentEntries = emptyList(), isLoading = false) }
            return true
        }
        val parentCrumbs = crumbs.dropLast(1)
        loadFolder(parentCrumbs.last().folderRef, parentCrumbs)
        return true
    }

    fun navigateToRoots() {
        loadJob?.cancel()
        _uiState.update { it.copy(breadcrumbs = emptyList(), currentEntries = emptyList(), isLoading = false) }
    }

    private fun loadFolder(folderRef: FolderRef, breadcrumbs: List<FolderBreadcrumb>) {
        loadJob?.cancel()
        val cached = folderCache[folderRef.uriOrPath]
        if (cached != null) {
            _uiState.update { state ->
                state.copy(
                    isLoading = false,
                    breadcrumbs = breadcrumbs,
                    currentEntries = sortStorageEntries(cached, state.sortOrder),
                )
            }
        } else {
            _uiState.update { it.copy(isLoading = true, breadcrumbs = breadcrumbs) }
        }

        loadJob = viewModelScope.launch {
            val entries = libraryUseCase.listEntries(folderRef, _uiState.value.sortOrder)
            folderCache[folderRef.uriOrPath] = entries
            val activeUri = _uiState.value.breadcrumbs.lastOrNull()?.folderRef?.uriOrPath
            if (activeUri == folderRef.uriOrPath) {
                val sorted = sortStorageEntries(entries, _uiState.value.sortOrder)
                _uiState.update { state ->
                    if (state.currentEntries == sorted && !state.isLoading) {
                        state
                    } else {
                        state.copy(isLoading = false, currentEntries = sorted)
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_CACHED_FOLDERS = 24
    }
}
