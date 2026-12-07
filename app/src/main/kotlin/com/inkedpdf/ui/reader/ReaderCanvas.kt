package com.inkedpdf.ui.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkedpdf.adapters.pdf.AndroidRenderedBitmap
import com.inkedpdf.domain.model.*
import com.inkedpdf.ui.components.EInkButton
import com.inkedpdf.ui.components.EInkColorSwatch
import com.inkedpdf.ui.theme.EInkColors
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun ReaderCanvas(
    state: ReaderUiState,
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
    onTwoFingerSwipeNext: () -> Unit,
    onTwoFingerSwipePrev: () -> Unit,
    onRecolorHighlight: (HighlightColor) -> Unit,
    onDeleteSelectedHighlight: () -> Unit,
    onDismissSelectedHighlight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestState by rememberUpdatedState(state)
    val arbiter = remember { ReaderInputArbiter() }
    val clipboard = LocalClipboardManager.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EInkColors.Background)
            .onSizeChanged { size -> onViewportChanged(size.width, size.height) }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val downEvent = awaitPointerEvent(PointerEventPass.Main)
                        val firstDown = downEvent.changes.firstOrNull { it.pressed && !it.previousPressed }
                            ?: continue

                        val s = latestState
                        val pointerType = when (firstDown.type) {
                            PointerType.Stylus, PointerType.Eraser -> InputPointerType.STYLUS
                            PointerType.Mouse -> InputPointerType.MOUSE
                            else -> InputPointerType.TOUCH
                        }
                        val downScreen = ScreenPoint(firstDown.position.x, firstDown.position.y)
                        val downTime = firstDown.uptimeMillis
                        val action = arbiter.onSinglePointerDown(
                            pointerType = pointerType,
                            point = downScreen,
                            timestampMs = downTime,
                            toolMode = s.toolMode,
                            allowFingerDrawing = s.allowFingerDrawing,
                            isZoomed = s.userZoom > 1.01f,
                        )
                        firstDown.consume()

                        var inMultiTouch = false
                        var multiStartDist = 0f
                        var multiAccumScale = 1f
                        var multiStartP1: Offset? = null
                        var multiStartP2: Offset? = null
                        var multiLastP1: Offset? = null
                        var multiLastP2: Offset? = null
                        var prevSinglePos = firstDown.position
                        val liveInk = mutableListOf(downScreen)

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                val upPos = event.changes.firstOrNull()?.position ?: prevSinglePos
                                val upTime = event.changes.firstOrNull()?.uptimeMillis ?: System.currentTimeMillis()
                                if (inMultiTouch) {
                                    val p1Start = multiStartP1
                                    val p2Start = multiStartP2
                                    val p1End = multiLastP1
                                    val p2End = multiLastP2
                                    if (p1Start != null && p2Start != null && p1End != null && p2End != null) {
                                        when (
                                            arbiter.classifyTwoFingerGesture(
                                                dx1 = p1End.x - p1Start.x,
                                                dy1 = p1End.y - p1Start.y,
                                                dx2 = p2End.x - p2Start.x,
                                                dy2 = p2End.y - p2Start.y,
                                                zoomRatio = multiAccumScale,
                                                twoFingerSwipeEnabled = latestState.twoFingerSwipePagination,
                                            )
                                        ) {
                                            MultiTouchOutcome.PAGE_NEXT -> onTwoFingerSwipeNext()
                                            MultiTouchOutcome.PAGE_PREV -> onTwoFingerSwipePrev()
                                            MultiTouchOutcome.ZOOM_OR_PAN -> onZoomPanSettled()
                                        }
                                    } else {
                                        onZoomPanSettled()
                                    }
                                } else {
                                    when (val outcome = arbiter.onSinglePointerUp(ScreenPoint(upPos.x, upPos.y), upTime)) {
                                        is PointerReleaseOutcome.CommitHighlight ->
                                            onHighlightCommit(outcome.start, outcome.end)
                                        is PointerReleaseOutcome.CommitInk ->
                                            onInkCommit(outcome.points)
                                        is PointerReleaseOutcome.EraseAlong ->
                                            onEraseAlong(outcome.points)
                                        is PointerReleaseOutcome.TapAt ->
                                            onTapAt(outcome.point)
                                        PointerReleaseOutcome.None -> Unit
                                    }
                                }
                                onClearPreviews()
                                break
                            }

                            if (pressed.size >= 2) {
                                val p1 = pressed[0].position
                                val p2 = pressed[1].position
                                if (!inMultiTouch) {
                                    inMultiTouch = true
                                    arbiter.onMultiPointerStart(pressed[1].uptimeMillis)
                                    onClearPreviews()
                                    multiStartP1 = p1
                                    multiStartP2 = p2
                                    multiLastP1 = p1
                                    multiLastP2 = p2
                                    multiStartDist = hypot(p2.x - p1.x, p2.y - p1.y).coerceAtLeast(1f)
                                    multiAccumScale = 1f
                                } else {
                                    val prev1 = multiLastP1 ?: p1
                                    val prev2 = multiLastP2 ?: p2
                                    val prevDist = hypot(prev2.x - prev1.x, prev2.y - prev1.y).coerceAtLeast(1f)
                                    val newDist = hypot(p2.x - p1.x, p2.y - p1.y).coerceAtLeast(1f)
                                    val zoomDelta = newDist / prevDist
                                    multiAccumScale = newDist / multiStartDist
                                    val panDelta = ((p1 + p2) * 0.5f) - ((prev1 + prev2) * 0.5f)
                                    onZoomPanDelta(zoomDelta, panDelta.x, panDelta.y)
                                    multiLastP1 = p1
                                    multiLastP2 = p2
                                }
                                pressed.forEach { it.consume() }
                            } else if (!inMultiTouch) {
                                val change = pressed[0]
                                val pos = change.position
                                val sp = ScreenPoint(pos.x, pos.y)
                                when (arbiter.onSinglePointerMove(sp, change.uptimeMillis)) {
                                    SinglePointerAction.UPDATE_HIGHLIGHT -> {
                                        onHighlightPreview(downScreen, sp)
                                    }
                                    SinglePointerAction.UPDATE_INK -> {
                                        liveInk.add(sp)
                                        onInkPreview(liveInk.toList())
                                    }
                                    SinglePointerAction.UPDATE_PAN -> {
                                        val delta = pos - prevSinglePos
                                        onZoomPanDelta(1f, delta.x, delta.y)
                                    }
                                    SinglePointerAction.UPDATE_ERASE -> Unit
                                    else -> Unit
                                }
                                prevSinglePos = pos
                                change.consume()
                            }
                        }
                    }
                }
            },
    ) {
        val transform = state.viewportTransform
        val bitmapHandle = (state.pageBitmap as? AndroidRenderedBitmap)?.bitmap

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (bitmapHandle != null && !bitmapHandle.isRecycled && transform != null) {
                drawImage(
                    image = bitmapHandle.asImageBitmap(),
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(bitmapHandle.width, bitmapHandle.height),
                    dstOffset = IntOffset(transform.originXPx.roundToInt(), transform.originYPx.roundToInt()),
                    dstSize = IntSize(
                        transform.renderedWidthPx.roundToInt().coerceAtLeast(1),
                        transform.renderedHeightPx.roundToInt().coerceAtLeast(1),
                    ),
                )
            }

            if (transform != null && state.previewHighlightQuads.isNotEmpty()) {
                val color = Color(state.highlightColor.argbHex).copy(alpha = state.highlightOpacity)
                for (q in state.previewHighlightQuads) {
                    val r = q.boundingRect()
                    val tl = transform.pdfToScreen(PdfPoint(r.left, r.top))
                    val br = transform.pdfToScreen(PdfPoint(r.right, r.bottom))
                    drawRect(
                        color = color,
                        topLeft = Offset(tl.x, tl.y),
                        size = Size((br.x - tl.x).coerceAtLeast(1f), (br.y - tl.y).coerceAtLeast(1f)),
                        blendMode = BlendMode.Multiply,
                    )
                }
            }

            if (state.previewInkPoints.size >= 2) {
                val path = Path().apply {
                    moveTo(state.previewInkPoints.first().x, state.previewInkPoints.first().y)
                    for (i in 1 until state.previewInkPoints.size) {
                        lineTo(state.previewInkPoints[i].x, state.previewInkPoints[i].y)
                    }
                }
                val strokePx = (state.strokeWidth.widthPt * (transform?.effectiveScale ?: 1f)).coerceAtLeast(2f)
                drawPath(
                    path = path,
                    color = Color(state.inkColor.argbHex),
                    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }

        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(EInkColors.Background)
                    .border(1.5.dp, EInkColors.Foreground)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text("Loading page…", color = EInkColors.Foreground, fontWeight = FontWeight.Bold)
            }
        }

        val selected = state.selectedHighlight
        if (selected != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .background(EInkColors.Background)
                    .border(2.dp, EInkColors.Foreground)
                    .padding(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selected.extractedText.isNotBlank()) {
                        Text(
                            text = selected.extractedText.take(120),
                            color = EInkColors.Foreground,
                            fontSize = 13.sp,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HighlightColor.entries.forEach { hc ->
                            EInkColorSwatch(
                                color = Color(hc.argbHex),
                                selected = selected.color == hc,
                                contentDescription = hc.displayName,
                                onClick = { onRecolorHighlight(hc) },
                            )
                        }
                        EInkButton(
                            text = "Copy",
                            onClick = {
                                if (selected.extractedText.isNotBlank()) {
                                    clipboard.setText(AnnotatedString(selected.extractedText))
                                }
                                onDismissSelectedHighlight()
                            },
                            minHeight = 36.dp,
                        )
                        EInkButton(
                            text = "Delete",
                            onClick = onDeleteSelectedHighlight,
                            minHeight = 36.dp,
                        )
                        EInkButton(
                            text = "✕",
                            onClick = onDismissSelectedHighlight,
                            minHeight = 36.dp,
                        )
                    }
                }
            }
        }
    }
}
