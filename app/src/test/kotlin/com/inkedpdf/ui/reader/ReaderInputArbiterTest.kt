package com.inkedpdf.ui.reader

import com.inkedpdf.domain.model.ScreenPoint
import com.inkedpdf.domain.model.ToolMode
import org.junit.Assert.*
import org.junit.Test

class ReaderInputArbiterTest {

    @Test
    fun `highlight mode accepts both stylus and single finger drag without triggering page turn`() {
        val stylusArbiter = ReaderInputArbiter()
        val s1 = stylusArbiter.onSinglePointerDown(
            pointerType = InputPointerType.STYLUS,
            point = ScreenPoint(100f, 100f),
            timestampMs = 1000L,
            toolMode = ToolMode.HIGHLIGHT,
            allowFingerDrawing = false,
            isZoomed = false,
        )
        assertEquals(SinglePointerAction.START_HIGHLIGHT, s1)

        val fingerArbiter = ReaderInputArbiter()
        val f1 = fingerArbiter.onSinglePointerDown(
            pointerType = InputPointerType.TOUCH,
            point = ScreenPoint(100f, 100f),
            timestampMs = 1000L,
            toolMode = ToolMode.HIGHLIGHT,
            allowFingerDrawing = false,
            isZoomed = false,
        )
        assertEquals(SinglePointerAction.START_HIGHLIGHT, f1)
        assertEquals(SinglePointerAction.UPDATE_HIGHLIGHT, fingerArbiter.onSinglePointerMove(ScreenPoint(140f, 120f), 1060L))
        assertEquals(PointerReleaseOutcome.CommitHighlight(ScreenPoint(100f, 100f), ScreenPoint(140f, 120f)), fingerArbiter.onSinglePointerUp(ScreenPoint(140f, 120f), 1080L))
    }

    @Test
    fun `draw mode enforces stylus-only palm rejection unless finger drawing is enabled`() {
        val arbiter = ReaderInputArbiter()
        val fingerDenied = arbiter.onSinglePointerDown(
            pointerType = InputPointerType.TOUCH,
            point = ScreenPoint(100f, 100f),
            timestampMs = 1000L,
            toolMode = ToolMode.DRAW,
            allowFingerDrawing = false,
            isZoomed = true,
        )
        assertEquals(SinglePointerAction.START_PAN, fingerDenied)

        val fingerUnzoomed = arbiter.onSinglePointerDown(
            pointerType = InputPointerType.TOUCH,
            point = ScreenPoint(100f, 100f),
            timestampMs = 1000L,
            toolMode = ToolMode.DRAW,
            allowFingerDrawing = false,
            isZoomed = false,
        )
        assertEquals(SinglePointerAction.IGNORED, fingerUnzoomed)

        val stylusAllowed = arbiter.onSinglePointerDown(
            pointerType = InputPointerType.STYLUS,
            point = ScreenPoint(100f, 100f),
            timestampMs = 1000L,
            toolMode = ToolMode.DRAW,
            allowFingerDrawing = false,
            isZoomed = false,
        )
        assertEquals(SinglePointerAction.START_INK, stylusAllowed)

        val fingerEnabled = arbiter.onSinglePointerDown(
            pointerType = InputPointerType.TOUCH,
            point = ScreenPoint(100f, 100f),
            timestampMs = 1000L,
            toolMode = ToolMode.DRAW,
            allowFingerDrawing = true,
            isZoomed = false,
        )
        assertEquals(SinglePointerAction.START_INK, fingerEnabled)
    }

    @Test
    fun `second pointer within 40 ms slop cancels accidental single-pointer highlight or ink`() {
        val arbiter = ReaderInputArbiter()
        arbiter.onSinglePointerDown(
            pointerType = InputPointerType.TOUCH,
            point = ScreenPoint(200f, 200f),
            timestampMs = 1000L,
            toolMode = ToolMode.HIGHLIGHT,
            allowFingerDrawing = true,
            isZoomed = false,
        )
        val multiEvent = arbiter.onMultiPointerStart(timestampMs = 1030L)
        assertTrue(multiEvent.cancelledPendingSingleStroke)
        assertEquals(PointerReleaseOutcome.None, arbiter.onSinglePointerUp(ScreenPoint(210f, 200f), 1045L))
    }

    @Test
    fun `two-finger horizontal swipe classifies next or previous page only when enabled and parallel`() {
        val arbiter = ReaderInputArbiter()
        assertEquals(
            MultiTouchOutcome.PAGE_NEXT,
            arbiter.classifyTwoFingerGesture(dx1 = -140f, dy1 = 10f, dx2 = -130f, dy2 = 5f, zoomRatio = 1.02f, twoFingerSwipeEnabled = true),
        )
        assertEquals(
            MultiTouchOutcome.PAGE_PREV,
            arbiter.classifyTwoFingerGesture(dx1 = 140f, dy1 = -8f, dx2 = 135f, dy2 = 4f, zoomRatio = 0.98f, twoFingerSwipeEnabled = true),
        )
        assertEquals(
            MultiTouchOutcome.ZOOM_OR_PAN,
            arbiter.classifyTwoFingerGesture(dx1 = -140f, dy1 = 10f, dx2 = -130f, dy2 = 5f, zoomRatio = 1.02f, twoFingerSwipeEnabled = false),
        )
        assertEquals(
            MultiTouchOutcome.ZOOM_OR_PAN,
            arbiter.classifyTwoFingerGesture(dx1 = -120f, dy1 = 0f, dx2 = 120f, dy2 = 0f, zoomRatio = 1.45f, twoFingerSwipeEnabled = true),
        )
    }

    @Test
    fun `hardware keys map to pagination only when enabled`() {
        assertEquals(HardwareKeyAction.NEXT_PAGE, ReaderInputArbiter.mapHardwareKey(HardwarePaginationKey.VOLUME_DOWN, enabled = true))
        assertEquals(HardwareKeyAction.NEXT_PAGE, ReaderInputArbiter.mapHardwareKey(HardwarePaginationKey.PAGE_DOWN, enabled = true))
        assertEquals(HardwareKeyAction.PREV_PAGE, ReaderInputArbiter.mapHardwareKey(HardwarePaginationKey.VOLUME_UP, enabled = true))
        assertEquals(HardwareKeyAction.PREV_PAGE, ReaderInputArbiter.mapHardwareKey(HardwarePaginationKey.PAGE_UP, enabled = true))
        assertEquals(HardwareKeyAction.NONE, ReaderInputArbiter.mapHardwareKey(HardwarePaginationKey.VOLUME_DOWN, enabled = false))
    }
}
