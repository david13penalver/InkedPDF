package com.inkedpdf.domain.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Point in canonical PDF displayed page coordinates (points, 1 pt = 1/72 in, top-left origin). */
data class PdfPoint(
    val x: Float,
    val y: Float,
)

/** Page dimensions in canonical PDF points. */
data class PdfSize(
    val width: Float,
    val height: Float,
)

/** Axis-aligned rectangle in canonical PDF page coordinates. */
data class PdfRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
    val area: Float get() = width * height
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun isEmpty(): Boolean = width <= 0f || height <= 0f

    fun contains(point: PdfPoint, margin: Float = 0f): Boolean =
        point.x >= left - margin &&
            point.x <= right + margin &&
            point.y >= top - margin &&
            point.y <= bottom + margin

    fun intersects(other: PdfRect): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top

    fun union(other: PdfRect): PdfRect = PdfRect(
        left = min(left, other.left),
        top = min(top, other.top),
        right = max(right, other.right),
        bottom = max(bottom, other.bottom),
    )

    fun clampTo(bounds: PdfRect): PdfRect {
        val l = left.coerceIn(bounds.left, bounds.right)
        val t = top.coerceIn(bounds.top, bounds.bottom)
        val r = right.coerceIn(l, bounds.right)
        val b = bottom.coerceIn(t, bounds.bottom)
        return PdfRect(l, t, r, b)
    }

    fun expand(padding: Float): PdfRect = PdfRect(
        left = left - padding,
        top = top - padding,
        right = right + padding,
        bottom = bottom + padding,
    )

    companion object {
        fun fromSize(size: PdfSize): PdfRect = PdfRect(0f, 0f, size.width, size.height)
    }
}

/**
 * Four-corner quadrilateral for PDF /Highlight QuadPoints.
 * ul: upper-left, ur: upper-right, ll: lower-left, lr: lower-right (in canonical top-left Y-down coords).
 */
data class Quad(
    val ul: PdfPoint,
    val ur: PdfPoint,
    val ll: PdfPoint,
    val lr: PdfPoint,
) {
    fun boundingRect(): PdfRect = PdfRect(
        left = minOf(ul.x, ur.x, ll.x, lr.x),
        top = minOf(ul.y, ur.y, ll.y, lr.y),
        right = maxOf(ul.x, ur.x, ll.x, lr.x),
        bottom = maxOf(ul.y, ur.y, ll.y, lr.y),
    )

    companion object {
        fun fromRect(rect: PdfRect): Quad = Quad(
            ul = PdfPoint(rect.left, rect.top),
            ur = PdfPoint(rect.right, rect.top),
            ll = PdfPoint(rect.left, rect.bottom),
            lr = PdfPoint(rect.right, rect.bottom),
        )
    }
}

/** Visible sub-rectangle of a PDF page in canonical page coordinates. */
data class CropBox(
    val rect: PdfRect,
    val isAutoDetected: Boolean,
)

/** Point in screen viewport pixel coordinates inside the reader canvas. */
data class ScreenPoint(
    val x: Float,
    val y: Float,
)

/**
 * Deterministic bidirectional transform between canonical PDF page coordinates
 * and screen viewport pixels, invariant under crop and zoom changes.
 */
data class ViewportTransform(
    val cropBox: PdfRect,
    val fitScale: Float,
    val userZoom: Float,
    val originXPx: Float,
    val originYPx: Float,
    val viewportWidthPx: Float,
    val viewportHeightPx: Float,
) {
    val effectiveScale: Float get() = fitScale * userZoom

    val renderedWidthPx: Float get() = cropBox.width * effectiveScale
    val renderedHeightPx: Float get() = cropBox.height * effectiveScale

    fun pdfToScreen(point: PdfPoint): ScreenPoint = ScreenPoint(
        x = originXPx + (point.x - cropBox.left) * effectiveScale,
        y = originYPx + (point.y - cropBox.top) * effectiveScale,
    )

    fun screenToPdf(point: ScreenPoint): PdfPoint {
        val inv = if (abs(effectiveScale) > 1e-6f) 1f / effectiveScale else 1f
        return PdfPoint(
            x = cropBox.left + (point.x - originXPx) * inv,
            y = cropBox.top + (point.y - originYPx) * inv,
        )
    }

    fun pdfRectToScreen(rect: PdfRect): Triple<Float, Float, Pair<Float, Float>> {
        val tl = pdfToScreen(PdfPoint(rect.left, rect.top))
        val br = pdfToScreen(PdfPoint(rect.right, rect.bottom))
        return Triple(tl.x, tl.y, br.x to br.y)
    }

    companion object {
        /**
         * Computes a centered fit-to-viewport transform with clamped pan offsets.
         */
        fun create(
            pageSize: PdfSize,
            cropBox: CropBox?,
            viewportWidthPx: Int,
            viewportHeightPx: Int,
            userZoom: Float = 1f,
            panOffsetX: Float = 0f,
            panOffsetY: Float = 0f,
        ): ViewportTransform {
            val activeCrop = (cropBox?.rect ?: PdfRect.fromSize(pageSize))
                .clampTo(PdfRect.fromSize(pageSize))
            val cw = activeCrop.width.coerceAtLeast(1f)
            val ch = activeCrop.height.coerceAtLeast(1f)
            val vw = viewportWidthPx.coerceAtLeast(1).toFloat()
            val vh = viewportHeightPx.coerceAtLeast(1).toFloat()

            val fitScale = min(vw / cw, vh / ch)
            val zoom = userZoom.coerceIn(1f, 5f)
            val eff = fitScale * zoom
            val contentW = cw * eff
            val contentH = ch * eff

            val baseOriginX = (vw - contentW) * 0.5f
            val baseOriginY = (vh - contentH) * 0.5f

            val maxPanX = max(0f, (contentW - vw) * 0.5f)
            val maxPanY = max(0f, (contentH - vh) * 0.5f)

            val clampedPanX = if (contentW <= vw) 0f else panOffsetX.coerceIn(-maxPanX, maxPanX)
            val clampedPanY = if (contentH <= vh) 0f else panOffsetY.coerceIn(-maxPanY, maxPanY)

            return ViewportTransform(
                cropBox = activeCrop,
                fitScale = fitScale,
                userZoom = zoom,
                originXPx = baseOriginX + clampedPanX,
                originYPx = baseOriginY + clampedPanY,
                viewportWidthPx = vw,
                viewportHeightPx = vh,
            )
        }
    }
}
