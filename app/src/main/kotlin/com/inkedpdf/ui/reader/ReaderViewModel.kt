package com.inkedpdf.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.inkedpdf.domain.engine.AnalyzedPage
import com.inkedpdf.domain.engine.ReadingPanel
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.PreferencesPort
import com.inkedpdf.domain.usecase.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.hypot

data class ReaderUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val documentTitle: String = "",
    val currentPageIndex: Int = 0,
    val totalPages: Int = 0,
    val autoCropEnabled: Boolean = true,
    val viewMode: ReadingViewMode = ReadingViewMode.PAGE,
    val panels: List<ReadingPanel> = emptyList(),
    val currentPanelIndex: Int = 0,
    val toolMode: ToolMode = ToolMode.HIGHLIGHT,
    val highlightColor: HighlightColor = HighlightColor.YELLOW,
    val inkColor: InkColor = InkColor.RED,
    val strokeWidth: StrokeWidth = StrokeWidth.MEDIUM,
    val allowFingerDrawing: Boolean = false,
    val twoFingerSwipePagination: Boolean = true,
    val hardwareKeyPagination: Boolean = true,
    val highlightOpacity: Float = 0.42f,
    val userZoom: Float = 1f,
    val panOffsetX: Float = 0f,
    val panOffsetY: Float = 0f,
    val isChromeVisible: Boolean = true,
    val pageBitmap: RenderedPageBitmap? = null,
    val pageSize: PdfSize = PdfSize(612f, 792f),
    val activeCropBox: CropBox? = null,
    val viewportTransform: ViewportTransform? = null,
    val pageAnnotations: List<PageAnnotation> = emptyList(),
    val previewHighlightQuads: List<Quad> = emptyList(),
    val previewInkPoints: List<ScreenPoint> = emptyList(),
    val selectedHighlight: HighlightAnnotation? = null,
    val outline: List<OutlineItem> = emptyList(),
    val allDocumentAnnotations: List<PageAnnotation> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val isSaving: Boolean = false,
    val saveStatusText: String = "Saved",
    val conflictPrompt: CommitResult.ConflictDetected? = null,
)

class ReaderViewModel(
    private val openDocumentUseCase: OpenDocumentUseCase,
    private val renderPageUseCase: RenderPageUseCase,
    private val selectTextUseCase: SelectTextUseCase,
    private val manageAnnotationsUseCase: ManageAnnotationsUseCase,
    private val computeAutoCropUseCase: ComputeAutoCropUseCase,
    private val computeReadingPanelsUseCase: ComputeReadingPanelsUseCase,
    private val saveDocumentUseCase: SaveDocumentUseCase,
    private val preferencesPort: PreferencesPort,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private val history = AnnotationHistory()
    private var currentDocRef: DocumentRef? = null
    private var currentSession: OpenSession? = null
    private var analyzedPageCache: AnalyzedPage? = null
    private var analyzedPageIndex: Int = -1
    private var viewportW: Int = 0
    private var viewportH: Int = 0
    private var autoSaveJob: Job? = null
    private var prefetchJob: Job? = null
    private var renderJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesPort.observeSettings().collect { settings ->
                _uiState.update { state ->
                    if (currentSession == null) {
                        state.copy(
                            autoCropEnabled = settings.defaultAutoCrop,
                            viewMode = settings.defaultViewMode,
                            toolMode = settings.defaultTool,
                            highlightColor = settings.defaultHighlightColor,
                            inkColor = settings.defaultInkColor,
                            strokeWidth = settings.defaultInkWidth,
                            allowFingerDrawing = settings.allowFingerDrawing,
                            twoFingerSwipePagination = settings.twoFingerSwipePagination,
                            hardwareKeyPagination = settings.hardwareKeyPagination,
                            highlightOpacity = settings.highlightOpacity,
                        )
                    } else {
                        state.copy(
                            twoFingerSwipePagination = settings.twoFingerSwipePagination,
                            hardwareKeyPagination = settings.hardwareKeyPagination,
                            highlightOpacity = settings.highlightOpacity,
                        )
                    }
                }
            }
        }
    }

    fun open(documentRef: DocumentRef, forceReload: Boolean = false) {
        if (!forceReload && currentDocRef?.id == documentRef.id && currentSession != null) {
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, documentTitle = documentRef.displayName) }
            closeSessionInternal()
            val settings = preferencesPort.observeSettings().first()
            val result = openDocumentUseCase.open(documentRef, settings.defaultAutoCrop, settings.defaultViewMode)
            result.fold(
                onSuccess = { opened ->
                    currentDocRef = documentRef
                    currentSession = opened.session
                    history.clear()
                    computeAutoCropUseCase.resetSession()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            documentTitle = opened.session.handle.displayName,
                            currentPageIndex = opened.initialPage.index,
                            totalPages = opened.session.handle.pageCount,
                            autoCropEnabled = opened.autoCropEnabled,
                            viewMode = opened.viewMode,
                            panels = emptyList(),
                            currentPanelIndex = 0,
                            outline = opened.outline,
                            userZoom = 1f,
                            panOffsetX = 0f,
                            panOffsetY = 0f,
                            hasUnsavedChanges = false,
                            canUndo = false,
                            canRedo = false,
                            saveStatusText = "Saved",
                        )
                    }
                    loadCurrentPage()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "Unable to open PDF")
                    }
                },
            )
        }
    }

    fun setViewportSize(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        val changed = widthPx != viewportW || heightPx != viewportH
        viewportW = widthPx
        viewportH = heightPx
        if (changed && currentSession != null) {
            _uiState.update { s ->
                val resetPan = s.userZoom <= 1.01f
                val updatedTransform = ViewportTransform.create(
                    pageSize = s.pageSize,
                    cropBox = s.activeCropBox,
                    viewportWidthPx = widthPx,
                    viewportHeightPx = heightPx,
                    userZoom = s.userZoom,
                    panOffsetX = if (resetPan) 0f else s.panOffsetX,
                    panOffsetY = if (resetPan) 0f else s.panOffsetY,
                )
                s.copy(
                    previewHighlightQuads = emptyList(),
                    previewInkPoints = emptyList(),
                    selectedHighlight = null,
                    panOffsetX = if (resetPan) 0f else s.panOffsetX,
                    panOffsetY = if (resetPan) 0f else s.panOffsetY,
                    viewportTransform = updatedTransform,
                )
            }
            loadCurrentPage()
        }
    }

    fun prevPage() {
        val s = _uiState.value
        if (s.viewMode == ReadingViewMode.COLUMN_FLOW && s.currentPanelIndex > 0) {
            stepPanel(s.currentPanelIndex - 1)
            return
        }
        jumpToPage(s.currentPageIndex - 1, preferLastPanel = s.viewMode == ReadingViewMode.COLUMN_FLOW)
    }

    fun nextPage() {
        val s = _uiState.value
        if (s.viewMode == ReadingViewMode.COLUMN_FLOW && s.currentPanelIndex < s.panels.lastIndex) {
            stepPanel(s.currentPanelIndex + 1)
            return
        }
        jumpToPage(s.currentPageIndex + 1, preferLastPanel = false)
    }

    private fun stepPanel(targetPanelIdx: Int) {
        val panels = _uiState.value.panels
        if (panels.isEmpty()) return
        val clamped = targetPanelIdx.coerceIn(0, panels.lastIndex)
        if (clamped == _uiState.value.currentPanelIndex) return
        _uiState.update {
            it.copy(
                currentPanelIndex = clamped,
                userZoom = 1f,
                panOffsetX = 0f,
                panOffsetY = 0f,
                selectedHighlight = null,
                previewHighlightQuads = emptyList(),
                previewInkPoints = emptyList(),
            )
        }
        loadCurrentPage()
    }

    fun jumpToPage(targetIndex: Int, preferLastPanel: Boolean = false) {
        val session = currentSession ?: return
        val maxIdx = (session.handle.pageCount - 1).coerceAtLeast(0)
        val clamped = targetIndex.coerceIn(0, maxIdx)
        if (clamped == _uiState.value.currentPageIndex) return
        _uiState.update {
            it.copy(
                currentPageIndex = clamped,
                currentPanelIndex = 0,
                panels = emptyList(),
                userZoom = 1f,
                panOffsetX = 0f,
                panOffsetY = 0f,
                selectedHighlight = null,
                previewHighlightQuads = emptyList(),
                previewInkPoints = emptyList(),
            )
        }
        persistProgress()
        loadCurrentPage(preferLastPanel = preferLastPanel)
    }

    fun toggleAutoCrop() {
        val next = !_uiState.value.autoCropEnabled
        _uiState.update {
            it.copy(
                autoCropEnabled = next,
                currentPanelIndex = 0,
                panels = emptyList(),
                userZoom = 1f,
                panOffsetX = 0f,
                panOffsetY = 0f,
                selectedHighlight = null,
            )
        }
        persistProgress()
        loadCurrentPage()
    }

    fun toggleViewMode() {
        val next = if (_uiState.value.viewMode == ReadingViewMode.PAGE) {
            ReadingViewMode.COLUMN_FLOW
        } else {
            ReadingViewMode.PAGE
        }
        _uiState.update {
            it.copy(
                viewMode = next,
                currentPanelIndex = 0,
                panels = emptyList(),
                userZoom = 1f,
                panOffsetX = 0f,
                panOffsetY = 0f,
                selectedHighlight = null,
                previewHighlightQuads = emptyList(),
                previewInkPoints = emptyList(),
            )
        }
        persistProgress()
        loadCurrentPage()
    }

    fun setToolMode(mode: ToolMode) {
        _uiState.update {
            it.copy(
                toolMode = mode,
                selectedHighlight = null,
                previewHighlightQuads = emptyList(),
                previewInkPoints = emptyList(),
            )
        }
    }

    fun setHighlightColor(color: HighlightColor) {
        _uiState.update { it.copy(highlightColor = color) }
    }

    fun setInkColor(color: InkColor) {
        _uiState.update { it.copy(inkColor = color) }
    }

    fun setStrokeWidth(width: StrokeWidth) {
        _uiState.update { it.copy(strokeWidth = width) }
    }

    fun toggleFingerDrawing() {
        _uiState.update { it.copy(allowFingerDrawing = !it.allowFingerDrawing) }
    }

    fun toggleChrome() {
        _uiState.update { it.copy(isChromeVisible = !it.isChromeVisible) }
    }

    fun applyZoomAndPan(zoomFactor: Float, panDeltaX: Float, panDeltaY: Float) {
        val s = _uiState.value
        val newZoom = (s.userZoom * zoomFactor).coerceIn(1f, 5f)
        val newPanX = if (newZoom <= 1.01f) 0f else s.panOffsetX + panDeltaX
        val newPanY = if (newZoom <= 1.01f) 0f else s.panOffsetY + panDeltaY
        val vw = viewportW.coerceAtLeast(1)
        val vh = viewportH.coerceAtLeast(1)
        val transform = ViewportTransform.create(
            pageSize = s.pageSize,
            cropBox = s.activeCropBox,
            viewportWidthPx = vw,
            viewportHeightPx = vh,
            userZoom = newZoom,
            panOffsetX = newPanX,
            panOffsetY = newPanY,
        )
        _uiState.update {
            it.copy(
                userZoom = transform.userZoom,
                panOffsetX = newPanX,
                panOffsetY = newPanY,
                viewportTransform = transform,
            )
        }
    }

    fun onZoomPanSettled() {
        if (_uiState.value.userZoom > 1.25f) {
            loadCurrentPage()
        }
    }

    fun resetZoom() {
        _uiState.update { it.copy(userZoom = 1f, panOffsetX = 0f, panOffsetY = 0f) }
        loadCurrentPage()
    }

    fun updateHighlightPreview(start: ScreenPoint, end: ScreenPoint) {
        val transform = _uiState.value.viewportTransform ?: return
        val startPdf = transform.screenToPdf(start)
        val endPdf = transform.screenToPdf(end)
        viewModelScope.launch {
            val analyzed = ensureAnalyzedPage() ?: return@launch
            val sel = selectTextUseCase.select(analyzed, startPdf, endPdf, snapToWords = true)
            _uiState.update { it.copy(previewHighlightQuads = sel?.quads.orEmpty()) }
        }
    }

    fun updateInkPreview(points: List<ScreenPoint>) {
        _uiState.update { it.copy(previewInkPoints = points) }
    }

    fun clearPreviews() {
        _uiState.update { it.copy(previewHighlightQuads = emptyList(), previewInkPoints = emptyList()) }
    }

    fun commitHighlightScreenDrag(start: ScreenPoint, end: ScreenPoint) {
        val session = currentSession ?: return
        val transform = _uiState.value.viewportTransform ?: return
        val page = PageNumber(_uiState.value.currentPageIndex)
        val startPdf = transform.screenToPdf(start)
        val endPdf = transform.screenToPdf(end)

        viewModelScope.launch {
            val analyzed = ensureAnalyzedPage() ?: return@launch
            val sel = selectTextUseCase.select(analyzed, startPdf, endPdf, snapToWords = true)
            _uiState.update { it.copy(previewHighlightQuads = emptyList()) }
            if (sel == null) return@launch

            manageAnnotationsUseCase.addHighlight(
                sessionId = session.sessionId,
                page = page,
                quads = sel.quads,
                color = _uiState.value.highlightColor,
                extractedText = sel.extractedText,
                opacity = _uiState.value.highlightOpacity,
                history = history,
            )
            onAnnotationMutated()
        }
    }

    fun commitInkScreenStroke(points: List<ScreenPoint>) {
        val session = currentSession ?: return
        val transform = _uiState.value.viewportTransform ?: return
        if (points.size < 2) {
            _uiState.update { it.copy(previewInkPoints = emptyList()) }
            return
        }
        val page = PageNumber(_uiState.value.currentPageIndex)
        val pdfPoints = points.map { transform.screenToPdf(it) }

        viewModelScope.launch {
            _uiState.update { it.copy(previewInkPoints = emptyList()) }
            manageAnnotationsUseCase.addInk(
                sessionId = session.sessionId,
                page = page,
                paths = listOf(InkPath(pdfPoints)),
                color = _uiState.value.inkColor,
                strokeWidthPt = _uiState.value.strokeWidth.widthPt,
                history = history,
            )
            onAnnotationMutated()
        }
    }

    fun eraseAlongScreenPoints(points: List<ScreenPoint>) {
        val session = currentSession ?: return
        val transform = _uiState.value.viewportTransform ?: return
        if (points.isEmpty()) return
        val pdfPoints = points.map { transform.screenToPdf(it) }
        val hitRadiusPt = 14f / transform.userZoom.coerceAtLeast(1f)
        val currentAnns = _uiState.value.pageAnnotations

        val hit = currentAnns.firstOrNull { ann ->
            when (ann) {
                is HighlightAnnotation -> ann.quads.any { q ->
                    val b = q.boundingRect()
                    pdfPoints.any { pt -> b.contains(pt, margin = hitRadiusPt) }
                }
                is InkAnnotation -> ann.paths.any { path ->
                    path.points.any { strokePt ->
                        pdfPoints.any { eraserPt ->
                            hypot(strokePt.x - eraserPt.x, strokePt.y - eraserPt.y) <= hitRadiusPt
                        }
                    }
                }
            }
        } ?: return

        viewModelScope.launch {
            manageAnnotationsUseCase.deleteAnnotation(session.sessionId, hit, history)
            onAnnotationMutated()
        }
    }

    fun tapAtScreenPoint(point: ScreenPoint) {
        val transform = _uiState.value.viewportTransform ?: return
        val pdfPt = transform.screenToPdf(point)
        val hitHighlight = _uiState.value.pageAnnotations
            .filterIsInstance<HighlightAnnotation>()
            .firstOrNull { h -> h.quads.any { it.boundingRect().contains(pdfPt, margin = 6f) } }

        if (hitHighlight != null) {
            _uiState.update { it.copy(selectedHighlight = hitHighlight) }
        } else if (_uiState.value.selectedHighlight != null) {
            _uiState.update { it.copy(selectedHighlight = null) }
        } else {
            toggleChrome()
        }
    }

    fun recolorSelectedHighlight(newColor: HighlightColor) {
        val session = currentSession ?: return
        val selected = _uiState.value.selectedHighlight ?: return
        viewModelScope.launch {
            manageAnnotationsUseCase.recolorHighlight(
                sessionId = session.sessionId,
                annotation = selected,
                newColor = newColor,
                opacity = _uiState.value.highlightOpacity,
                history = history,
            )
            _uiState.update { it.copy(selectedHighlight = null) }
            onAnnotationMutated()
        }
    }

    fun deleteSelectedHighlight() {
        val session = currentSession ?: return
        val selected = _uiState.value.selectedHighlight ?: return
        viewModelScope.launch {
            manageAnnotationsUseCase.deleteAnnotation(session.sessionId, selected, history)
            _uiState.update { it.copy(selectedHighlight = null) }
            onAnnotationMutated()
        }
    }

    fun dismissSelectedHighlight() {
        _uiState.update { it.copy(selectedHighlight = null) }
    }

    fun undo() {
        val session = currentSession ?: return
        viewModelScope.launch {
            val affectedPage = manageAnnotationsUseCase.undo(
                sessionId = session.sessionId,
                opacity = _uiState.value.highlightOpacity,
                history = history,
            ) ?: return@launch
            if (affectedPage.index != _uiState.value.currentPageIndex) {
                _uiState.update { it.copy(currentPageIndex = affectedPage.index) }
            }
            onAnnotationMutated()
        }
    }

    fun redo() {
        val session = currentSession ?: return
        viewModelScope.launch {
            val affectedPage = manageAnnotationsUseCase.redo(
                sessionId = session.sessionId,
                opacity = _uiState.value.highlightOpacity,
                history = history,
            ) ?: return@launch
            if (affectedPage.index != _uiState.value.currentPageIndex) {
                _uiState.update { it.copy(currentPageIndex = affectedPage.index) }
            }
            onAnnotationMutated()
        }
    }

    fun loadAllAnnotationsSummary() {
        val session = currentSession ?: return
        viewModelScope.launch {
            val all = buildList {
                for (p in 0 until session.handle.pageCount) {
                    addAll(manageAnnotationsUseCase.getAnnotations(session.sessionId, PageNumber(p)))
                }
            }
            _uiState.update { it.copy(allDocumentAnnotations = all) }
        }
    }

    fun buildHighlightsMarkdown(): String {
        val title = _uiState.value.documentTitle
        val highlights = _uiState.value.allDocumentAnnotations.filterIsInstance<HighlightAnnotation>()
        if (highlights.isEmpty()) return "# $title\n\n_No highlights yet._"
        return buildString {
            appendLine("# $title")
            appendLine()
            highlights.groupBy { it.page.oneBased }.toSortedMap().forEach { (pageNum, items) ->
                appendLine("## Page $pageNum")
                items.forEach { h ->
                    val text = h.extractedText.ifBlank { "[Highlight]" }.replace("\n", " ")
                    appendLine("- **[${h.color.displayName}]** $text")
                }
                appendLine()
            }
        }
    }

    fun saveNow(resolution: ConflictResolution? = null) {
        val session = currentSession ?: return
        val docRef = currentDocRef ?: return
        if (!_uiState.value.hasUnsavedChanges && resolution == null) return
        autoSaveJob?.cancel()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSaving = true,
                    saveStatusText = "Saving…",
                    conflictPrompt = null,
                    errorMessage = null,
                )
            }
            when (val res = saveDocumentUseCase.save(session, docRef, resolution)) {
                is CommitResult.Success -> {
                    currentSession = session.copy(
                        sourceLastModifiedEpochMs = res.newLastModifiedEpochMs,
                        sourceSizeBytes = res.newSizeBytes,
                    )
                    if (resolution == ConflictResolution.DISCARD_AND_RELOAD) {
                        open(docRef, forceReload = true)
                        return@launch
                    }
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            hasUnsavedChanges = false,
                            saveStatusText = "Saved",
                        )
                    }
                }
                is CommitResult.ConflictDetected -> {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            saveStatusText = "Conflict",
                            conflictPrompt = res,
                        )
                    }
                }
                is CommitResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            saveStatusText = "Save failed",
                            errorMessage = res.message,
                        )
                    }
                }
            }
        }
    }

    fun dismissConflictPrompt() {
        _uiState.update { it.copy(conflictPrompt = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun onAppBackgrounded() {
        if (_uiState.value.hasUnsavedChanges) {
            saveNow()
        }
    }

    private fun onAnnotationMutated() {
        _uiState.update {
            it.copy(
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                hasUnsavedChanges = true,
                saveStatusText = "Unsaved •",
            )
        }
        loadCurrentPage()
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(10_000L)
            saveNow()
        }
    }

    private fun loadCurrentPage(preferLastPanel: Boolean = false) {
        val session = currentSession ?: return
        val page = PageNumber(_uiState.value.currentPageIndex)
        val vw = viewportW.coerceAtLeast(1080)
        val vh = viewportH.coerceAtLeast(1440)

        renderJob?.cancel()
        renderJob = viewModelScope.launch {
            val metrics = renderPageUseCase.getMetrics(session.sessionId, page)
            val baseCropBox = computeAutoCropUseCase.getCropBox(
                sessionId = session.sessionId,
                page = page,
                pageSize = metrics.size,
                autoCropEnabled = _uiState.value.autoCropEnabled,
            )
            val s = _uiState.value
            val (plannedPanels, panelIdx, activeCropBox) = if (s.viewMode == ReadingViewMode.COLUMN_FLOW) {
                val analyzed = ensureAnalyzedPage()
                val planned = if (analyzed != null) {
                    computeReadingPanelsUseCase.planPanels(
                        sessionId = session.sessionId,
                        page = page,
                        analyzedPage = analyzed,
                        baseBox = baseCropBox.rect,
                        viewportWidthPx = vw,
                        viewportHeightPx = vh,
                    )
                } else {
                    emptyList()
                }
                if (planned.isNotEmpty()) {
                    val idx = if (preferLastPanel) planned.lastIndex else s.currentPanelIndex.coerceIn(0, planned.lastIndex)
                    Triple(planned, idx, CropBox(planned[idx].rect, isAutoDetected = true))
                } else {
                    Triple(emptyList(), 0, baseCropBox)
                }
            } else {
                Triple(emptyList(), 0, baseCropBox)
            }

            val transform = ViewportTransform.create(
                pageSize = metrics.size,
                cropBox = activeCropBox,
                viewportWidthPx = vw,
                viewportHeightPx = vh,
                userZoom = s.userZoom,
                panOffsetX = s.panOffsetX,
                panOffsetY = s.panOffsetY,
            )
            val renderW = transform.renderedWidthPx.toInt().coerceIn(1, 2400)
            val renderH = transform.renderedHeightPx.toInt().coerceIn(1, 3200)
            val bitmap = renderPageUseCase.render(
                sessionId = session.sessionId,
                page = page,
                cropBox = activeCropBox,
                targetWidthPx = renderW,
                targetHeightPx = renderH,
            )
            val annots = manageAnnotationsUseCase.getAnnotations(session.sessionId, page)

            _uiState.update {
                it.copy(
                    pageBitmap = bitmap,
                    pageSize = metrics.size,
                    activeCropBox = activeCropBox,
                    panels = plannedPanels,
                    currentPanelIndex = panelIdx,
                    viewportTransform = transform,
                    pageAnnotations = annots,
                )
            }
            scheduleAdjacentPrefetch(session, page.index, vw, vh)
        }
    }

    private fun scheduleAdjacentPrefetch(session: OpenSession, currentIdx: Int, vw: Int, vh: Int) {
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            val neighbors = listOf(currentIdx + 1, currentIdx - 1)
                .filter { it in 0 until session.handle.pageCount }
            for (idx in neighbors) {
                val p = PageNumber(idx)
                val metrics = renderPageUseCase.getMetrics(session.sessionId, p)
                val crop = computeAutoCropUseCase.getCropBox(
                    session.sessionId,
                    p,
                    metrics.size,
                    _uiState.value.autoCropEnabled,
                )
                val t = ViewportTransform.create(metrics.size, crop, vw, vh)
                renderPageUseCase.render(
                    sessionId = session.sessionId,
                    page = p,
                    cropBox = crop,
                    targetWidthPx = t.renderedWidthPx.toInt().coerceIn(1, 2000),
                    targetHeightPx = t.renderedHeightPx.toInt().coerceIn(1, 2600),
                )
            }
        }
    }

    private suspend fun ensureAnalyzedPage(): AnalyzedPage? {
        val session = currentSession ?: return null
        val pageIdx = _uiState.value.currentPageIndex
        if (analyzedPageCache != null && analyzedPageIndex == pageIdx) {
            return analyzedPageCache
        }
        val analyzed = selectTextUseCase.analyzePage(session.sessionId, PageNumber(pageIdx))
        analyzedPageCache = analyzed
        analyzedPageIndex = pageIdx
        return analyzed
    }

    private fun persistProgress() {
        val session = currentSession ?: return
        val docRef = currentDocRef ?: return
        val s = _uiState.value
        viewModelScope.launch {
            openDocumentUseCase.updateProgress(
                documentRef = docRef,
                totalPages = session.handle.pageCount,
                currentPage = PageNumber(s.currentPageIndex),
                autoCropEnabled = s.autoCropEnabled,
                viewMode = s.viewMode,
            )
        }
    }

    private suspend fun closeSessionInternal() {
        autoSaveJob?.cancel()
        prefetchJob?.cancel()
        renderJob?.cancel()
        analyzedPageCache = null
        analyzedPageIndex = -1
        currentSession?.let { openDocumentUseCase.close(it.sessionId) }
        currentSession = null
        currentDocRef = null
    }

    override fun onCleared() {
        autoSaveJob?.cancel()
        prefetchJob?.cancel()
        renderJob?.cancel()
        val session = currentSession
        if (session != null) {
            kotlinx.coroutines.runBlocking {
                openDocumentUseCase.close(session.sessionId)
            }
        }
        super.onCleared()
    }
}
