package com.inkedpdf.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.usecase.LibraryUseCase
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

class LibraryViewModel(
    private val libraryUseCase: LibraryUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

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
        _uiState.update { it.copy(sortOrder = next) }
        val current = _uiState.value.breadcrumbs.lastOrNull() ?: return
        loadFolder(current.folderRef, _uiState.value.breadcrumbs)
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
            _uiState.update { it.copy(breadcrumbs = emptyList(), currentEntries = emptyList()) }
            return true
        }
        val parentCrumbs = crumbs.dropLast(1)
        loadFolder(parentCrumbs.last().folderRef, parentCrumbs)
        return true
    }

    fun navigateToRoots() {
        _uiState.update { it.copy(breadcrumbs = emptyList(), currentEntries = emptyList()) }
    }

    private fun loadFolder(folderRef: FolderRef, breadcrumbs: List<FolderBreadcrumb>) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, breadcrumbs = breadcrumbs) }
            val entries = libraryUseCase.listEntries(folderRef, _uiState.value.sortOrder)
            _uiState.update { it.copy(isLoading = false, currentEntries = entries) }
        }
    }
}
