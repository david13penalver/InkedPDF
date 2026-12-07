package com.inkedpdf.ui.reader

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.inkedpdf.domain.model.ToolMode
import com.inkedpdf.ui.theme.InkedPdfTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun paginationButtonsCropToggleAndHighlightDragDoNotConfuseInputs() {
        var currentState by mutableStateOf(
            ReaderUiState(
                documentTitle = "paper.pdf",
                currentPageIndex = 0,
                totalPages = 4,
                autoCropEnabled = true,
                toolMode = ToolMode.HIGHLIGHT,
            ),
        )
        var highlightCommits = 0

        composeRule.setContent {
            InkedPdfTheme {
                var state by remember { mutableStateOf(currentState) }
                ReaderScreen(
                    state = state,
                    onBack = {},
                    onToggleAutoCrop = { state = state.copy(autoCropEnabled = !state.autoCropEnabled) },
                    onToggleViewMode = {},
                    onUndo = {},
                    onRedo = {},
                    onSaveNow = {},
                    onResolveConflict = {},
                    onDismissConflict = {},
                    onSetToolMode = { state = state.copy(toolMode = it) },
                    onSetHighlightColor = { state = state.copy(highlightColor = it) },
                    onSetInkColor = { state = state.copy(inkColor = it) },
                    onSetStrokeWidth = { state = state.copy(strokeWidth = it) },
                    onToggleFingerDrawing = { state = state.copy(allowFingerDrawing = !state.allowFingerDrawing) },
                    onResetZoom = {},
                    onPrevPage = {
                        state = state.copy(currentPageIndex = (state.currentPageIndex - 1).coerceAtLeast(0))
                    },
                    onNextPage = {
                        state = state.copy(currentPageIndex = (state.currentPageIndex + 1).coerceAtMost(state.totalPages - 1))
                    },
                    onJumpToPage = { state = state.copy(currentPageIndex = it) },
                    onViewportChanged = { _, _ -> },
                    onHighlightPreview = { _, _ -> },
                    onHighlightCommit = { _, _ -> highlightCommits++ },
                    onInkPreview = {},
                    onInkCommit = {},
                    onEraseAlong = {},
                    onTapAt = {},
                    onClearPreviews = {},
                    onZoomPanDelta = { _, _, _ -> },
                    onZoomPanSettled = {},
                    onRecolorHighlight = {},
                    onDeleteSelectedHighlight = {},
                    onDismissSelectedHighlight = {},
                    onLoadAllAnnotations = {},
                    buildHighlightsMarkdown = { "" },
                )
            }
        }

        // Initial page 1 / 4 & Crop ON
        composeRule.onNodeWithText("Page 1 / 4  (100%)").assertIsDisplayed()
        composeRule.onNodeWithText("Crop: ON").assertIsDisplayed()

        // Dragging on the canvas in HIGHLIGHT mode commits highlight and does NOT turn page
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = centerX * 0.4f, endX = centerX * 1.4f, durationMillis = 150)
        }
        composeRule.waitForIdle()
        assertEquals(1, highlightCommits)
        composeRule.onNodeWithText("Page 1 / 4  (100%)").assertIsDisplayed()

        // Explicit pagination buttons turn pages cleanly
        composeRule.onNodeWithText("Next ▶").performClick()
        composeRule.onNodeWithText("Page 2 / 4  (100%)").assertIsDisplayed()

        composeRule.onNodeWithText("◀ Prev").performClick()
        composeRule.onNodeWithText("Page 1 / 4  (100%)").assertIsDisplayed()

        // Toggle Auto-Crop OFF
        composeRule.onNodeWithText("Crop: ON").performClick()
        composeRule.onNodeWithText("Crop: OFF").assertIsDisplayed()

        // Verify View toggle exists without breaking existing bar
        composeRule.onNodeWithText("View: Page").assertIsDisplayed()

        // Switch to Draw mode & toggle finger drawing
        composeRule.onNodeWithText("Draw").performClick()
        composeRule.onNodeWithText("Stylus Only").assertIsDisplayed()
        composeRule.onNodeWithText("Stylus Only").performClick()
        composeRule.onNodeWithText("Finger: ON").assertIsDisplayed()
    }
}
