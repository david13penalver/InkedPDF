package com.inkedpdf.ui.reader

import com.inkedpdf.domain.model.ScreenPoint
import com.inkedpdf.domain.model.ToolMode
import kotlin.math.abs

enum class InputPointerType {
    STYLUS,
    TOUCH,
    MOUSE,
}

enum class SinglePointerAction {
    START_HIGHLIGHT,
    UPDATE_HIGHLIGHT,
    START_INK,
    UPDATE_INK,
    START_ERASE,
    UPDATE_ERASE,
    START_PAN,
    UPDATE_PAN,
    IGNORED,
}

sealed interface PointerReleaseOutcome {
    data object None : PointerReleaseOutcome
    data class CommitHighlight(val start: ScreenPoint, val end: ScreenPoint) : PointerReleaseOutcome
    data class CommitInk(val points: List<ScreenPoint>) : PointerReleaseOutcome
    data class TapAt(val point: ScreenPoint) : PointerReleaseOutcome
    data class EraseAlong(val points: List<ScreenPoint>) : PointerReleaseOutcome
}

data class MultiTouchStartResult(
    val cancelledPendingSingleStroke: Boolean,
)

enum class MultiTouchOutcome {
    ZOOM_OR_PAN,
    PAGE_NEXT,
    PAGE_PREV,
}

enum class HardwarePaginationKey {
    VOLUME_UP,
    VOLUME_DOWN,
    PAGE_UP,
    PAGE_DOWN,
    OTHER,
}

enum class HardwareKeyAction {
    NEXT_PAGE,
    PREV_PAGE,
    NONE,
}

/**
 * Deterministic input arbiter enforcing Spec 04 §2.3 Input Arbitration Matrix:
 * - Both stylus and 1-finger drag highlight in HIGHLIGHT mode (never turning pages by mistake).
 * - Stylus-only palm rejection in DRAW mode unless allowFingerDrawing is enabled.
 * - Multi-pointer arrival within [MULTI_TOUCH_SLOP_MS] cancels any accidental single-pointer stroke.
 */
class ReaderInputArbiter {
    private var activeTool: ToolMode = ToolMode.HIGHLIGHT
    private var activeAction: SinglePointerAction = SinglePointerAction.IGNORED
    private var downTimeMs: Long = 0L
    private var startPoint: ScreenPoint? = null
    private val strokePoints = mutableListOf<ScreenPoint>()
    private var maxMovePx: Float = 0f
    private var cancelledByMultiTouch: Boolean = false

    fun onSinglePointerDown(
        pointerType: InputPointerType,
        point: ScreenPoint,
        timestampMs: Long,
        toolMode: ToolMode,
        allowFingerDrawing: Boolean,
        isZoomed: Boolean,
    ): SinglePointerAction {
        activeTool = toolMode
        downTimeMs = timestampMs
        startPoint = point
        strokePoints.clear()
        strokePoints.add(point)
        maxMovePx = 0f
        cancelledByMultiTouch = false

        activeAction = when (toolMode) {
            ToolMode.HIGHLIGHT -> SinglePointerAction.START_HIGHLIGHT
            ToolMode.DRAW -> {
                val canDraw = pointerType == InputPointerType.STYLUS || allowFingerDrawing
                when {
                    canDraw -> SinglePointerAction.START_INK
                    isZoomed -> SinglePointerAction.START_PAN
                    else -> SinglePointerAction.IGNORED
                }
            }
            ToolMode.ERASE -> SinglePointerAction.START_ERASE
            ToolMode.PAN -> if (isZoomed) SinglePointerAction.START_PAN else SinglePointerAction.IGNORED
        }
        return activeAction
    }

    fun onSinglePointerMove(point: ScreenPoint, timestampMs: Long): SinglePointerAction {
        if (cancelledByMultiTouch || activeAction == SinglePointerAction.IGNORED) {
            return SinglePointerAction.IGNORED
        }
        val origin = startPoint ?: point
        val dist = kotlin.math.hypot(point.x - origin.x, point.y - origin.y)
        if (dist > maxMovePx) maxMovePx = dist
        strokePoints.add(point)

        return when (activeAction) {
            SinglePointerAction.START_HIGHLIGHT, SinglePointerAction.UPDATE_HIGHLIGHT -> {
                activeAction = SinglePointerAction.UPDATE_HIGHLIGHT
                SinglePointerAction.UPDATE_HIGHLIGHT
            }
            SinglePointerAction.START_INK, SinglePointerAction.UPDATE_INK -> {
                activeAction = SinglePointerAction.UPDATE_INK
                SinglePointerAction.UPDATE_INK
            }
            SinglePointerAction.START_ERASE, SinglePointerAction.UPDATE_ERASE -> {
                activeAction = SinglePointerAction.UPDATE_ERASE
                SinglePointerAction.UPDATE_ERASE
            }
            SinglePointerAction.START_PAN, SinglePointerAction.UPDATE_PAN -> {
                activeAction = SinglePointerAction.UPDATE_PAN
                SinglePointerAction.UPDATE_PAN
            }
            SinglePointerAction.IGNORED -> SinglePointerAction.IGNORED
        }
    }

    fun onMultiPointerStart(timestampMs: Long): MultiTouchStartResult {
        val wasStrokePending = activeAction in setOf(
            SinglePointerAction.START_HIGHLIGHT,
            SinglePointerAction.UPDATE_HIGHLIGHT,
            SinglePointerAction.START_INK,
            SinglePointerAction.UPDATE_INK,
        )
        val withinSlop = (timestampMs - downTimeMs) <= MULTI_TOUCH_SLOP_MS || maxMovePx < 24f
        val cancelled = wasStrokePending && withinSlop
        if (cancelled || wasStrokePending) {
            cancelledByMultiTouch = true
            activeAction = SinglePointerAction.IGNORED
            strokePoints.clear()
        }
        return MultiTouchStartResult(cancelledPendingSingleStroke = cancelled)
    }

    fun onSinglePointerUp(point: ScreenPoint, timestampMs: Long): PointerReleaseOutcome {
        if (cancelledByMultiTouch || activeAction == SinglePointerAction.IGNORED) {
            reset()
            return PointerReleaseOutcome.None
        }
        val origin = startPoint ?: point
        val dist = kotlin.math.hypot(point.x - origin.x, point.y - origin.y)
        if (dist > maxMovePx) maxMovePx = dist

        val outcome = when (activeAction) {
            SinglePointerAction.START_HIGHLIGHT, SinglePointerAction.UPDATE_HIGHLIGHT -> {
                if (maxMovePx < TAP_SLOP_PX) {
                    PointerReleaseOutcome.TapAt(point)
                } else {
                    PointerReleaseOutcome.CommitHighlight(origin, point)
                }
            }
            SinglePointerAction.START_INK, SinglePointerAction.UPDATE_INK -> {
                if (strokePoints.size >= 2 && maxMovePx >= 2f) {
                    PointerReleaseOutcome.CommitInk(strokePoints.toList())
                } else {
                    PointerReleaseOutcome.None
                }
            }
            SinglePointerAction.START_ERASE, SinglePointerAction.UPDATE_ERASE -> {
                strokePoints.add(point)
                PointerReleaseOutcome.EraseAlong(strokePoints.toList())
            }
            SinglePointerAction.START_PAN, SinglePointerAction.UPDATE_PAN -> {
                if (maxMovePx < TAP_SLOP_PX) PointerReleaseOutcome.TapAt(point) else PointerReleaseOutcome.None
            }
            SinglePointerAction.IGNORED -> PointerReleaseOutcome.None
        }
        reset()
        return outcome
    }

    fun classifyTwoFingerGesture(
        dx1: Float,
        dy1: Float,
        dx2: Float,
        dy2: Float,
        zoomRatio: Float,
        twoFingerSwipeEnabled: Boolean,
    ): MultiTouchOutcome {
        if (!twoFingerSwipeEnabled) return MultiTouchOutcome.ZOOM_OR_PAN
        // Pinch scale change overrides swipe
        if (abs(zoomRatio - 1f) > 0.12f) return MultiTouchOutcome.ZOOM_OR_PAN

        val sameHorizontalDir = (dx1 < 0 && dx2 < 0) || (dx1 > 0 && dx2 > 0)
        if (!sameHorizontalDir) return MultiTouchOutcome.ZOOM_OR_PAN

        val avgDx = (dx1 + dx2) * 0.5f
        val avgDy = (abs(dy1) + abs(dy2)) * 0.5f
        if (abs(avgDx) >= TWO_FINGER_SWIPE_MIN_PX && abs(avgDx) > avgDy * 1.8f) {
            return if (avgDx < 0f) MultiTouchOutcome.PAGE_NEXT else MultiTouchOutcome.PAGE_PREV
        }
        return MultiTouchOutcome.ZOOM_OR_PAN
    }

    private fun reset() {
        activeAction = SinglePointerAction.IGNORED
        startPoint = null
        strokePoints.clear()
        maxMovePx = 0f
        cancelledByMultiTouch = false
    }

    companion object {
        const val MULTI_TOUCH_SLOP_MS = 40L
        const val TAP_SLOP_PX = 10f
        const val TWO_FINGER_SWIPE_MIN_PX = 90f

        fun mapHardwareKey(key: HardwarePaginationKey, enabled: Boolean): HardwareKeyAction {
            if (!enabled) return HardwareKeyAction.NONE
            return when (key) {
                HardwarePaginationKey.VOLUME_DOWN, HardwarePaginationKey.PAGE_DOWN -> HardwareKeyAction.NEXT_PAGE
                HardwarePaginationKey.VOLUME_UP, HardwarePaginationKey.PAGE_UP -> HardwareKeyAction.PREV_PAGE
                HardwarePaginationKey.OTHER -> HardwareKeyAction.NONE
            }
        }
    }
}
