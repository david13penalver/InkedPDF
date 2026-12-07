package com.inkedpdf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkedpdf.adapters.AdaptersBundle
import com.inkedpdf.domain.model.DocumentId
import com.inkedpdf.domain.model.DocumentRef
import com.inkedpdf.ui.library.LibraryScreen
import com.inkedpdf.ui.library.LibraryViewModel
import com.inkedpdf.ui.reader.HardwareKeyAction
import com.inkedpdf.ui.reader.HardwarePaginationKey
import com.inkedpdf.ui.reader.ReaderInputArbiter
import com.inkedpdf.ui.reader.ReaderScreen
import com.inkedpdf.ui.reader.ReaderViewModel
import com.inkedpdf.ui.settings.SettingsScreen
import com.inkedpdf.ui.settings.SettingsViewModel
import com.inkedpdf.ui.theme.InkedPdfTheme

private enum class AppRoute {
    LIBRARY,
    READER,
    SETTINGS,
}

class MainActivity : ComponentActivity() {

    private var activeReaderViewModel: ReaderViewModel? = null
    private var currentRoute: AppRoute = AppRoute.LIBRARY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as InkedPdfApplication).container
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
                LibraryViewModel::class.java -> LibraryViewModel(container.libraryUseCase) as T
                ReaderViewModel::class.java -> ReaderViewModel(
                    openDocumentUseCase = container.openDocumentUseCase,
                    renderPageUseCase = container.renderPageUseCase,
                    selectTextUseCase = container.selectTextUseCase,
                    manageAnnotationsUseCase = container.manageAnnotationsUseCase,
                    computeAutoCropUseCase = container.computeAutoCropUseCase,
                    computeReadingPanelsUseCase = container.computeReadingPanelsUseCase,
                    saveDocumentUseCase = container.saveDocumentUseCase,
                    preferencesPort = container.preferencesPort,
                ) as T
                SettingsViewModel::class.java -> SettingsViewModel(container.preferencesPort) as T
                else -> error("Unknown ViewModel: $modelClass")
            }
        }

        val initialIntentDoc = extractIntentDocument(intent)

        setContent {
            InkedPdfTheme {
                val libraryVm: LibraryViewModel = viewModel(factory = factory)
                val readerVm: ReaderViewModel = viewModel(factory = factory)
                val settingsVm: SettingsViewModel = viewModel(factory = factory)
                activeReaderViewModel = readerVm

                var routeName by rememberSaveable {
                    mutableStateOf((if (initialIntentDoc != null) AppRoute.READER else AppRoute.LIBRARY).name)
                }
                var route = AppRoute.valueOf(routeName)
                fun navigateTo(target: AppRoute) {
                    routeName = target.name
                    route = target
                }
                currentRoute = route

                LaunchedEffect(initialIntentDoc) {
                    if (initialIntentDoc != null) {
                        readerVm.open(initialIntentDoc)
                    }
                }

                val folderPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree(),
                ) { uri ->
                    if (uri != null) {
                        val name = AdaptersBundle.resolveSafDisplayName(
                            this@MainActivity,
                            uri,
                            isTree = true,
                            fallback = "Synced Folder",
                        )
                        libraryVm.addRootFolder(uri.toString(), name, isSafUri = true)
                    }
                }

                when (route) {
                    AppRoute.LIBRARY -> {
                        val libState by libraryVm.uiState.collectAsState()
                        LibraryScreen(
                            state = libState,
                            onSelectTab = libraryVm::selectTab,
                            onToggleSort = libraryVm::toggleSortOrder,
                            onPickSafFolder = { folderPicker.launch(null) },
                            onOpenSettings = { navigateTo(AppRoute.SETTINGS) },
                            onOpenRootFolder = libraryVm::openRootFolder,
                            onRemoveRootFolder = libraryVm::removeRootFolder,
                            onOpenSubfolder = libraryVm::openSubfolder,
                            onNavigateUp = { libraryVm.navigateUp() },
                            onNavigateToRoots = libraryVm::navigateToRoots,
                            onOpenDocument = { ref ->
                                readerVm.open(ref)
                                navigateTo(AppRoute.READER)
                            },
                        )
                    }
                    AppRoute.READER -> {
                        val readerState by readerVm.uiState.collectAsState()
                        ReaderScreen(
                            state = readerState,
                            onBack = {
                                readerVm.onAppBackgrounded()
                                navigateTo(AppRoute.LIBRARY)
                            },
                            onToggleAutoCrop = readerVm::toggleAutoCrop,
                            onToggleViewMode = readerVm::toggleViewMode,
                            onUndo = readerVm::undo,
                            onRedo = readerVm::redo,
                            onSaveNow = { readerVm.saveNow() },
                            onResolveConflict = { readerVm.saveNow(it) },
                            onDismissConflict = readerVm::dismissConflictPrompt,
                            onSetToolMode = readerVm::setToolMode,
                            onSetHighlightColor = readerVm::setHighlightColor,
                            onSetInkColor = readerVm::setInkColor,
                            onSetStrokeWidth = readerVm::setStrokeWidth,
                            onToggleFingerDrawing = readerVm::toggleFingerDrawing,
                            onResetZoom = readerVm::resetZoom,
                            onPrevPage = readerVm::prevPage,
                            onNextPage = readerVm::nextPage,
                            onJumpToPage = readerVm::jumpToPage,
                            onViewportChanged = readerVm::setViewportSize,
                            onHighlightPreview = readerVm::updateHighlightPreview,
                            onHighlightCommit = readerVm::commitHighlightScreenDrag,
                            onInkPreview = readerVm::updateInkPreview,
                            onInkCommit = readerVm::commitInkScreenStroke,
                            onEraseAlong = readerVm::eraseAlongScreenPoints,
                            onTapAt = readerVm::tapAtScreenPoint,
                            onClearPreviews = readerVm::clearPreviews,
                            onZoomPanDelta = readerVm::applyZoomAndPan,
                            onZoomPanSettled = readerVm::onZoomPanSettled,
                            onRecolorHighlight = readerVm::recolorSelectedHighlight,
                            onDeleteSelectedHighlight = readerVm::deleteSelectedHighlight,
                            onDismissSelectedHighlight = readerVm::dismissSelectedHighlight,
                            onLoadAllAnnotations = readerVm::loadAllAnnotationsSummary,
                            onDismissError = readerVm::dismissError,
                            buildHighlightsMarkdown = readerVm::buildHighlightsMarkdown,
                        )
                    }
                    AppRoute.SETTINGS -> {
                        val settings by settingsVm.settings.collectAsState()
                        SettingsScreen(
                            settings = settings,
                            hasAllFilesAccess = Environment.isExternalStorageManager(),
                            onRequestAllFilesAccess = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:$packageName"),
                                )
                                runCatching { startActivity(intent) }
                            },
                            onToggleDefaultAutoCrop = settingsVm::setDefaultAutoCrop,
                            onSelectDefaultViewMode = settingsVm::setDefaultViewMode,
                            onToggleAllowFingerDrawing = settingsVm::setAllowFingerDrawing,
                            onToggleTwoFingerSwipe = settingsVm::setTwoFingerSwipePagination,
                            onToggleHardwareKeys = settingsVm::setHardwareKeyPagination,
                            onSelectDefaultTool = settingsVm::setDefaultTool,
                            onAdjustHighlightOpacity = settingsVm::setHighlightOpacity,
                            onBack = { navigateTo(AppRoute.LIBRARY) },
                        )
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            activeReaderViewModel?.onAppBackgrounded()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val readerVm = activeReaderViewModel
        if (currentRoute == AppRoute.READER && readerVm != null) {
            val mapped = when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> HardwarePaginationKey.VOLUME_DOWN
                KeyEvent.KEYCODE_VOLUME_UP -> HardwarePaginationKey.VOLUME_UP
                KeyEvent.KEYCODE_PAGE_DOWN -> HardwarePaginationKey.PAGE_DOWN
                KeyEvent.KEYCODE_PAGE_UP -> HardwarePaginationKey.PAGE_UP
                else -> HardwarePaginationKey.OTHER
            }
            val enabled = readerVm.uiState.value.hardwareKeyPagination
            when (ReaderInputArbiter.mapHardwareKey(mapped, enabled)) {
                HardwareKeyAction.NEXT_PAGE -> {
                    readerVm.nextPage()
                    return true
                }
                HardwareKeyAction.PREV_PAGE -> {
                    readerVm.prevPage()
                    return true
                }
                HardwareKeyAction.NONE -> Unit
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun extractIntentDocument(intent: Intent?): DocumentRef? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        val isFile = uri.scheme.equals("file", ignoreCase = true)
        val uriOrPath = if (isFile) uri.path ?: return null else uri.toString()
        val displayName = if (isFile) {
            java.io.File(uriOrPath).name
        } else {
            AdaptersBundle.resolveSafDisplayName(this, uri, isTree = false, fallback = "document.pdf")
        }
        val idPrefix = if (isFile) "file:" else "saf:"
        return DocumentRef(
            id = DocumentId(idPrefix + AdaptersBundle.sha256Hex(uriOrPath)),
            uriOrPath = uriOrPath,
            displayName = displayName,
            isSafUri = !isFile,
        )
    }
}
