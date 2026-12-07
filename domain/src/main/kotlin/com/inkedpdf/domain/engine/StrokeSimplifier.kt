package com.inkedpdf.domain.engine

import com.inkedpdf.domain.model.InkPath
import com.inkedpdf.domain.model.PdfPoint
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Ramer-Douglas-Peucker stroke simplifier preserving handwriting corners, arrows, and circles.
 */
object StrokeSimplifier {

    const val DEFAULT_EPSILON_PT = 0.35f

    fun simplify(path: InkPath, epsilonPt: Float = DEFAULT_EPSILON_PT): InkPath {
        val pts = path.points
        if (pts.size <= 2) return path
        val simplified = rdp(pts, 0, pts.lastIndex, epsilonPt)
        return InkPath(simplified)
    }

    private fun rdp(points: List<PdfPoint>, startIdx: Int, endIdx: Int, epsilon: Float): List<PdfPoint> {
        var maxDist = 0f
        var splitIdx = startIdx

        val start = points[startIdx]
        val end = points[endIdx]

        for (i in (startIdx + 1) until endIdx) {
            val d = perpendicularDistance(points[i], start, end)
            if (d > maxDist) {
                maxDist = d
                splitIdx = i
            }
        }

        return if (maxDist > epsilon) {
            val left = rdp(points, startIdx, splitIdx, epsilon)
            val right = rdp(points, splitIdx, endIdx, epsilon)
            left.dropLast(1) + right
        } else {
            listOf(start, end)
        }
    }

    private fun perpendicularDistance(p: PdfPoint, a: PdfPoint, b: PdfPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len < 1e-6f) {
            return hypot(p.x - a.x, p.y - a.y)
        }
        return abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / len
    }
}
