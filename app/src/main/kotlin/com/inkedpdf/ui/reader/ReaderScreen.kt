package com.inkedpdf.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkedpdf.domain.model.*
import com.inkedpdf.ui.components.EInkButton
import com.inkedpdf.ui.components.EInkColorSwatch
import com.inkedpdf.ui.components.EInkDivider
import com.inkedpdf.ui.theme.EInkColors

@Composable
fun ReaderScreen(
    state: ReaderUiState,
    onBack: () -> Unit,
    onToggleAutoCrop: () -> Unit,
    onToggleViewMode: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSaveNow: () -> Unit,
    onResolveConflict: (ConflictResolution) -> Unit,
    onDismissConflict: () -> Unit,
    onSetToolMode: (ToolMode) -> Unit,
    onSetHighlightColor: (HighlightColor) -> Unit,
    onSetInkColor: (InkColor) -> Unit,
    onSetStrokeWidth: (StrokeWidth) -> Unit,
    onToggleFingerDrawing: () -> Unit,
    onResetZoom: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onViewportChanged: (Int, Int) -> Unit,
    onHighlightPreview: (ScreenPoint, ScreenPoint) -> Unit,
    onHighlightCommit: (ScreenPoint, ScreenPoint) -> Unit,
    onInkPreview: (List<ScreenPoint>) -> Unit,
    onInkCommit: (List<ScreenPoint>) -> Unit,
    onEraseAlong: (List<ScreenPoint>) -> Unit,
    onTapAt: (ScreenPoint) -> Unit,
    onClearPreviews: () -> Unit,
    onZoomPanDelta: (Float, Float, Float) -> Unit,
    onZoomPanSettled: () -> Unit,
    onRecolorHighlight: (HighlightColor) -> Unit,
    onDeleteSelectedHighlight: () -> Unit,
    onDismissSelectedHighlight: () -> Unit,
    onLoadAllAnnotations: () -> Unit,
    onDismissError: () -> Unit = {},
    buildHighlightsMarkdown: () -> String,
) {
    var showDrawer by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EInkColors.Background)
            .systemBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (state.isChromeVisible) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    EInkButton(text = "←", onClick = onBack, minHeight = 40.dp)
                    Text(
                        text = state.documentTitle,
                        color = EInkColors.Foreground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    EInkButton(
                        text = if (state.autoCropEnabled) "Crop: ON" else "Crop: OFF",
                        selected = state.autoCropEnabled,
                        onClick = onToggleAutoCrop,
                        minHeight = 40.dp,
                        fontSize = 13.sp,
                    )
                    EInkButton(
                        text = if (state.viewMode == ReadingViewMode.COLUMN_FLOW) "View: Col" else "View: Page",
                        selected = state.viewMode == ReadingViewMode.COLUMN_FLOW,
                        onClick = onToggleViewMode,
                        minHeight = 40.dp,
                        fontSize = 13.sp,
                    )
                    EInkButton(
                        text = "Undo",
                        enabled = state.canUndo,
                        onClick = onUndo,
                        minHeight = 40.dp,
                        fontSize = 13.sp,
                    )
                    EInkButton(
                        text = "Redo",
                        enabled = state.canRedo,
                        onClick = onRedo,
                        minHeight = 40.dp,
                        fontSize = 13.sp,
                    )
                    EInkButton(
                        text = "≡",
                        onClick = {
                            onLoadAllAnnotations()
                            showDrawer = true
                        },
                        minHeight = 40.dp,
                    )
                    EInkButton(
                        text = state.saveStatusText,
                        selected = state.hasUnsavedChanges,
                        onClick = onSaveNow,
                        minHeight = 40.dp,
                        fontSize = 13.sp,
                    )
                }
                EInkDivider()

                // Compact Tool Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    EInkButton(
                        text = "Highlight",
                        selected = state.toolMode == ToolMode.HIGHLIGHT,
                        onClick = { onSetToolMode(ToolMode.HIGHLIGHT) },
                        minHeight = 38.dp,
                        fontSize = 13.sp,
                    )
                    EInkButton(
                        text = "Draw",
                        selected = state.toolMode == ToolMode.DRAW,
                        onClick = { onSetToolMode(ToolMode.DRAW) },
                        minHeight = 38.dp,
                        fontSize = 13.sp,
                    )
                    EInkButton(
                        text = "Erase",
                        selected = state.toolMode == ToolMode.ERASE,
                        onClick = { onSetToolMode(ToolMode.ERASE) },
                        minHeight = 38.dp,
                        fontSize = 13.sp,
                    )
                    EInkButton(
                        text = "Pan",
                        selected = state.toolMode == ToolMode.PAN,
                        onClick = { onSetToolMode(ToolMode.PAN) },
                        minHeight = 38.dp,
                        fontSize = 13.sp,
                    )

                    Spacer(Modifier.width(6.dp))

                    when (state.toolMode) {
                        ToolMode.HIGHLIGHT -> {
                            HighlightColor.entries.forEach { hc ->
                                EInkColorSwatch(
                                    color = Color(hc.argbHex),
                                    selected = state.highlightColor == hc,
                                    contentDescription = hc.displayName,
                                    onClick = { onSetHighlightColor(hc) },
                                )
                            }
                        }
                        ToolMode.DRAW -> {
                            InkColor.entries.forEach { ic ->
                                EInkColorSwatch(
                                    color = Color(ic.argbHex),
                                    selected = state.inkColor == ic,
                                    contentDescription = ic.displayName,
                                    onClick = { onSetInkColor(ic) },
                                )
                            }
                            StrokeWidth.entries.forEach { sw ->
                                EInkButton(
                                    text = sw.displayName,
                                    selected = state.strokeWidth == sw,
                                    onClick = { onSetStrokeWidth(sw) },
                                    minHeight = 36.dp,
                                    fontSize = 12.sp,
                                )
                            }
                            EInkButton(
                                text = if (state.allowFingerDrawing) "Finger: ON" else "Stylus Only",
                                selected = state.allowFingerDrawing,
                                onClick = onToggleFingerDrawing,
                                minHeight = 36.dp,
                                fontSize = 12.sp,
                            )
                        }
                        else -> Unit
                    }

                    if (state.userZoom > 1.01f) {
                        EInkButton(
                            text = "Fit 100%",
                            onClick = onResetZoom,
                            minHeight = 36.dp,
                            fontSize = 12.sp,
                        )
                    }
                }
                EInkDivider()
            }

            // Main PDF Canvas
            Box(modifier = Modifier.weight(1f)) {
                ReaderCanvas(
                    state = state,
                    onViewportChanged = onViewportChanged,
                    onHighlightPreview = onHighlightPreview,
                    onHighlightCommit = onHighlightCommit,
                    onInkPreview = onInkPreview,
                    onInkCommit = onInkCommit,
                    onEraseAlong = onEraseAlong,
                    onTapAt = onTapAt,
                    onClearPreviews = onClearPreviews,
                    onZoomPanDelta = onZoomPanDelta,
                    onZoomPanSettled = onZoomPanSettled,
                    onTwoFingerSwipeNext = onNextPage,
                    onTwoFingerSwipePrev = onPrevPage,
                    onRecolorHighlight = onRecolorHighlight,
                    onDeleteSelectedHighlight = onDeleteSelectedHighlight,
                    onDismissSelectedHighlight = onDismissSelectedHighlight,
                )

                val canPrev = state.currentPageIndex > 0 ||
                    (state.viewMode == ReadingViewMode.COLUMN_FLOW && state.currentPanelIndex > 0)
                val canNext = state.currentPageIndex < state.totalPages - 1 ||
                    (state.viewMode == ReadingViewMode.COLUMN_FLOW && state.currentPanelIndex < state.panels.lastIndex)
                // Always-available corner pagination buttons in Focus Mode (chrome hidden)
                if (!state.isChromeVisible) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        EInkButton(
                            text = "◀",
                            enabled = canPrev,
                            onClick = onPrevPage,
                        )
                        EInkButton(
                            text = "▶",
                            enabled = canNext,
                            onClick = onNextPage,
                        )
                    }
                }
            }

            if (state.isChromeVisible) {
                EInkDivider()
                val canPrev = state.currentPageIndex > 0 ||
                    (state.viewMode == ReadingViewMode.COLUMN_FLOW && state.currentPanelIndex > 0)
                val canNext = state.currentPageIndex < state.totalPages - 1 ||
                    (state.viewMode == ReadingViewMode.COLUMN_FLOW && state.currentPanelIndex < state.panels.lastIndex)
                // Bottom Pagination Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    EInkButton(
                        text = "◀ Prev",
                        enabled = canPrev,
                        onClick = onPrevPage,
                        minHeight = 48.dp,
                    )
                    Box(
                        modifier = Modifier
                            .border(1.dp, EInkColors.Foreground)
                            .clickable { showJumpDialog = true }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        val zoomPct = (state.userZoom * 100).toInt()
                        val panelTag = if (state.viewMode == ReadingViewMode.COLUMN_FLOW && state.panels.isNotEmpty()) {
                            "  [${state.currentPanelIndex + 1}/${state.panels.size}]"
                        } else {
                            ""
                        }
                        Text(
                            text = "Page ${state.currentPageIndex + 1} / ${state.totalPages.coerceAtLeast(1)}$panelTag  ($zoomPct%)",
                            color = EInkColors.Foreground,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    EInkButton(
                        text = "Next ▶",
                        enabled = canNext,
                        onClick = onNextPage,
                        minHeight = 48.dp,
                    )
                }
            }
        }

        if (showDrawer) {
            ReaderSideDrawer(
                outline = state.outline,
                annotations = state.allDocumentAnnotations,
                buildHighlightsMarkdown = buildHighlightsMarkdown,
                onJumpToPage = { idx ->
                    onJumpToPage(idx)
                    showDrawer = false
                },
                onClose = { showDrawer = false },
            )
        }

        if (showJumpDialog) {
            PageJumpDialog(
                currentOneBased = state.currentPageIndex + 1,
                totalPages = state.totalPages.coerceAtLeast(1),
                onConfirm = { oneBased ->
                    onJumpToPage((oneBased - 1).coerceIn(0, (state.totalPages - 1).coerceAtLeast(0)))
                    showJumpDialog = false
                },
                onDismiss = { showJumpDialog = false },
            )
        }

        if (state.conflictPrompt != null) {
            ConflictDialog(
                onResolve = onResolveConflict,
                onDismiss = onDismissConflict,
            )
        }

        if (state.errorMessage != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 72.dp, start = 16.dp, end = 16.dp)
                    .background(EInkColors.Background)
                    .border(2.dp, EInkColors.Foreground)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = state.errorMessage,
                    color = EInkColors.Foreground,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false),
                )
                EInkButton(text = "✕", onClick = onDismissError, minHeight = 34.dp)
            }
        }
    }
}

@Composable
private fun ReaderSideDrawer(
    outline: List<OutlineItem>,
    annotations: List<PageAnnotation>,
    buildHighlightsMarkdown: () -> String,
    onJumpToPage: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var tab by remember { mutableStateOf(0) } // 0 = Outline, 1 = Annotations
    val clipboard = LocalClipboardManager.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66000000))
            .clickable(onClick = onClose),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 380.dp)
                .fillMaxWidth(0.82f)
                .align(Alignment.CenterEnd)
                .background(EInkColors.Background)
                .border(2.dp, EInkColors.Foreground)
                .clickable(enabled = false) {}
                .padding(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EInkButton(
                    text = "Outline",
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    modifier = Modifier.weight(1f),
                )
                EInkButton(
                    text = "Notes (${annotations.size})",
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    modifier = Modifier.weight(1f),
                )
                EInkButton(text = "✕", onClick = onClose)
            }
            Spacer(Modifier.height(8.dp))
            EInkDivider()

            if (tab == 0) {
                val flatOutline = remember(outline) { flattenOutline(outline) }
                if (flatOutline.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No PDF outline available", color = EInkColors.SecondaryBorder)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(flatOutline) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToPage(item.page.index) }
                                    .padding(start = (item.level * 12).dp, top = 10.dp, bottom = 10.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    color = EInkColors.Foreground,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "p.${item.page.oneBased}",
                                    color = EInkColors.SecondaryBorder,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            EInkDivider()
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    EInkButton(
                        text = "Copy Markdown",
                        onClick = { clipboard.setText(AnnotatedString(buildHighlightsMarkdown())) },
                        minHeight = 36.dp,
                        fontSize = 12.sp,
                    )
                }
                if (annotations.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No highlights or ink drawings yet", color = EInkColors.SecondaryBorder)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(annotations, key = { it.id.value + "_" + it.page.index }) { ann ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToPage(ann.page.index) }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "p.${ann.page.oneBased}",
                                    color = EInkColors.Foreground,
                                    fontWeight = FontWeight.Bold,
                                )
                                when (ann) {
                                    is HighlightAnnotation -> Text(
                                        text = "[${ann.color.displayName}] ${ann.extractedText.ifBlank { "Highlight" }}",
                                        color = EInkColors.Foreground,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    is InkAnnotation -> Text(
                                        text = "[Ink • ${ann.color.displayName}] ${ann.paths.size} stroke(s)",
                                        color = EInkColors.SecondaryBorder,
                                    )
                                }
                            }
                            EInkDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageJumpDialog(
    currentOneBased: Int,
    totalPages: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(currentOneBased.toString()) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66000000))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .background(EInkColors.Background)
                .border(2.dp, EInkColors.Foreground)
                .clickable(enabled = false) {}
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Go to Page (1–$totalPages)", color = EInkColors.Foreground, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter(Char::isDigit) },
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EInkButton(text = "Cancel", onClick = onDismiss, modifier = Modifier.weight(1f))
                EInkButton(
                    text = "Go",
                    selected = true,
                    onClick = { onConfirm(text.toIntOrNull() ?: currentOneBased) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ConflictDialog(
    onResolve: (ConflictResolution) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 400.dp)
                .background(EInkColors.Background)
                .border(2.dp, EInkColors.Foreground)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "External Sync Conflict Detected",
                color = EInkColors.Foreground,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "This PDF was modified externally (for example by your Drive sync app) while open. Choose how to proceed safely:",
                color = EInkColors.SecondaryBorder,
                fontSize = 14.sp,
            )
            EInkButton(
                text = "Save as Copy (*_annotated.pdf)",
                selected = true,
                onClick = { onResolve(ConflictResolution.SAVE_AS_COPY) },
                modifier = Modifier.fillMaxWidth(),
            )
            EInkButton(
                text = "Overwrite External File",
                onClick = { onResolve(ConflictResolution.OVERWRITE_EXTERNAL) },
                modifier = Modifier.fillMaxWidth(),
            )
            EInkButton(
                text = "Discard My Changes & Reload",
                onClick = { onResolve(ConflictResolution.DISCARD_AND_RELOAD) },
                modifier = Modifier.fillMaxWidth(),
            )
            EInkButton(
                text = "Cancel",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun flattenOutline(items: List<OutlineItem>): List<OutlineItem> = buildList {
    for (item in items) {
        add(item)
        addAll(flattenOutline(item.children))
    }
}
