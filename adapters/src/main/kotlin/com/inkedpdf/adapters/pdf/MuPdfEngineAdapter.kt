package com.inkedpdf.adapters.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.util.LruCache
import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Outline
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.Page
import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.StructuredText
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import com.inkedpdf.domain.engine.ReadingPanelPlanner
import com.inkedpdf.domain.engine.YInterval
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.PdfEnginePort
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import com.artifex.mupdf.fitz.Quad as FitzQuad

class AndroidRenderedBitmap(
    val bitmap: Bitmap,
) : RenderedPageBitmap {
    override val widthPx: Int get() = bitmap.width
    override val heightPx: Int get() = bitmap.height
    override val nativeHandle: Any get() = bitmap
}

/**
 * MuPDF Fitz JNI adapter implementing [PdfEnginePort].
 * Serializes all native MuPDF calls on a single dedicated thread and bounds bitmap memory
 * for 4 GB RAM Android 11 tablets.
 */
class MuPdfEngineAdapter(
    maxCacheKb: Int = 56 * 1024,
) : PdfEnginePort {

    private val nativeDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MuPDF-Native").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private class SessionEntry(
        val document: Document,
        val pdfDocument: PDFDocument?,
        val workingCopy: LocalWorkingCopy,
        val pageRevisions: MutableMap<Int, Long> = mutableMapOf(),
    )

    private val sessions = ConcurrentHashMap<SessionId, SessionEntry>()

    private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun trimMemory() {
        bitmapCache.evictAll()
    }

    override suspend fun open(documentRef: DocumentRef, workingCopy: LocalWorkingCopy): Result<OpenSession> =
        withContext(nativeDispatcher) {
            runCatching {
                val doc = Document.openDocument(workingCopy.localPath)
                val pdfDoc = doc as? PDFDocument ?: run {
                    doc.destroy()
                    error("Only PDF documents are supported")
                }
                val pageCount = doc.countPages()
                val sessionId = SessionId(UUID.randomUUID().toString())
                sessions[sessionId] = SessionEntry(doc, pdfDoc, workingCopy)
                OpenSession(
                    sessionId = sessionId,
                    handle = DocumentHandle(
                        id = documentRef.id,
                        displayName = documentRef.displayName,
                        pageCount = pageCount,
                        lastModifiedEpochMs = workingCopy.sourceLastModifiedEpochMs,
                    ),
                    localWorkingPath = workingCopy.localPath,
                    sourceLastModifiedEpochMs = workingCopy.sourceLastModifiedEpochMs,
                    sourceSizeBytes = workingCopy.sourceSizeBytes,
                )
            }
        }

    override suspend fun close(sessionId: SessionId) {
        withContext(nativeDispatcher) {
            sessions.remove(sessionId)?.let { entry ->
                entry.document.destroy()
            }
            bitmapCache.evictAll()
        }
    }

    override suspend fun getPageMetrics(sessionId: SessionId, page: PageNumber): PageMetrics =
        withContext(nativeDispatcher) {
            val entry = requireSession(sessionId)
            val fitzPage = entry.document.loadPage(page.index)
            try {
                val b = fitzPage.bounds
                PageMetrics(page, PdfSize(max(1f, b.x1 - b.x0), max(1f, b.y1 - b.y0)))
            } finally {
                fitzPage.destroy()
            }
        }

    override suspend fun renderPage(
        sessionId: SessionId,
        page: PageNumber,
        cropBox: CropBox?,
        targetWidthPx: Int,
        targetHeightPx: Int,
        clipNormalized: PdfRect?,
        renderAnnotations: Boolean,
    ): RenderedPageBitmap = withContext(nativeDispatcher) {
        val entry = requireSession(sessionId)
        val w = targetWidthPx.coerceIn(1, 4096)
        val h = targetHeightPx.coerceIn(1, 4096)
        val rev = entry.pageRevisions[page.index] ?: 0L
        val cacheKey = buildCacheKey(sessionId, page.index, cropBox, w, h, clipNormalized, renderAnnotations, rev)

        bitmapCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) {
                return@withContext AndroidRenderedBitmap(cached)
            }
        }

        val fitzPage = entry.document.loadPage(page.index)
        try {
            val bounds = fitzPage.bounds
            val pageW = max(1f, bounds.x1 - bounds.x0)
            val pageH = max(1f, bounds.y1 - bounds.y0)
            val baseCrop = (cropBox?.rect ?: PdfRect(0f, 0f, pageW, pageH))
                .clampTo(PdfRect(0f, 0f, pageW, pageH))

            val region = if (clipNormalized != null) {
                PdfRect(
                    left = baseCrop.left + clipNormalized.left.coerceIn(0f, 1f) * baseCrop.width,
                    top = baseCrop.top + clipNormalized.top.coerceIn(0f, 1f) * baseCrop.height,
                    right = baseCrop.left + clipNormalized.right.coerceIn(0f, 1f) * baseCrop.width,
                    bottom = baseCrop.top + clipNormalized.bottom.coerceIn(0f, 1f) * baseCrop.height,
                ).let { if (it.isEmpty()) baseCrop else it }
            } else {
                baseCrop
            }

            val sx = w.toFloat() / region.width.coerceAtLeast(1f)
            val sy = h.toFloat() / region.height.coerceAtLeast(1f)
            val scale = min(sx, sy)
            val renderW = (region.width * scale).toInt().coerceIn(1, w)
            val renderH = (region.height * scale).toInt().coerceIn(1, h)

            val srcLeft = bounds.x0 + region.left
            val srcTop = bounds.y0 + region.top
            val matrix = Matrix(scale, 0f, 0f, scale, -srcLeft * scale, -srcTop * scale)

            val bitmap = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            val device = AndroidDrawDevice(bitmap, 0, 0, 0, 0, renderW, renderH)
            try {
                if (renderAnnotations) {
                    fitzPage.run(device, matrix, null)
                } else {
                    fitzPage.runPageContents(device, matrix, null)
                }
                device.close()
            } finally {
                device.destroy()
            }

            if (clipNormalized == null) {
                bitmapCache.put(cacheKey, bitmap)
            }
            AndroidRenderedBitmap(bitmap)
        } finally {
            fitzPage.destroy()
        }
    }

    override suspend fun extractPageText(sessionId: SessionId, page: PageNumber): PageTextLayout =
        withContext(nativeDispatcher) {
            val entry = requireSession(sessionId)
            val fitzPage = entry.document.loadPage(page.index)
            try {
                val bounds = fitzPage.bounds
                val pageSize = PdfSize(max(1f, bounds.x1 - bounds.x0), max(1f, bounds.y1 - bounds.y0))
                val stext = fitzPage.toStructuredText()
                try {
                    val blocks = stext.blocks.orEmpty().mapIndexedNotNull { blockIdx, block ->
                        convertTextBlock(blockIdx, block, bounds.x0, bounds.y0)
                    }
                    PageTextLayout(page = page, pageSize = pageSize, blocks = blocks)
                } finally {
                    stext.destroy()
                }
            } finally {
                fitzPage.destroy()
            }
        }

    override suspend fun detectContentBounds(sessionId: SessionId, page: PageNumber): PdfRect? =
        withContext(nativeDispatcher) {
            val entry = requireSession(sessionId)
            val fitzPage = entry.document.loadPage(page.index)
            try {
                val bounds = fitzPage.bounds
                val scale = 48f / 72f
                val matrix = Matrix(scale, 0f, 0f, scale, -bounds.x0 * scale, -bounds.y0 * scale)
                val pixmap = fitzPage.toPixmap(matrix, ColorSpace.DeviceGray, false)
                try {
                    val w = pixmap.width
                    val h = pixmap.height
                    val stride = pixmap.stride
                    val samples = pixmap.samples
                    if (w <= 0 || h <= 0 || samples.isEmpty()) return@withContext null

                    val rowInk = IntArray(h)
                    val colInk = IntArray(w)
                    for (y in 0 until h) {
                        val rowOffset = y * stride
                        for (x in 0 until w) {
                            val luma = samples[rowOffset + x].toInt() and 0xFF
                            if (luma < 248) {
                                rowInk[y]++
                                colInk[x]++
                            }
                        }
                    }

                    // Require >= 2 dark pixels per row/col to suppress isolated dust speckles.
                    val minCol = (0 until w).firstOrNull { colInk[it] >= 2 } ?: return@withContext null
                    val maxCol = (w - 1 downTo 0).firstOrNull { colInk[it] >= 2 } ?: return@withContext null
                    val minRow = (0 until h).firstOrNull { rowInk[it] >= 2 } ?: return@withContext null
                    val maxRow = (h - 1 downTo 0).firstOrNull { rowInk[it] >= 2 } ?: return@withContext null

                    PdfRect(
                        left = minCol / scale,
                        top = minRow / scale,
                        right = (maxCol + 1) / scale,
                        bottom = (maxRow + 1) / scale,
                    )
                } finally {
                    pixmap.destroy()
                }
            } finally {
                fitzPage.destroy()
            }
        }

    override suspend fun detectGutterCrossingBands(
        sessionId: SessionId,
        page: PageNumber,
        gutterX: Float,
    ): List<YInterval> = withContext(nativeDispatcher) {
        val entry = requireSession(sessionId)
        val fitzPage = entry.document.loadPage(page.index)
        try {
            val bounds = fitzPage.bounds
            val scale = 48f / 72f
            val matrix = Matrix(scale, 0f, 0f, scale, -bounds.x0 * scale, -bounds.y0 * scale)
            val pixmap = fitzPage.toPixmap(matrix, ColorSpace.DeviceGray, false)
            try {
                val w = pixmap.width
                val h = pixmap.height
                val stride = pixmap.stride
                val samples = pixmap.samples
                if (w <= 0 || h <= 0 || samples.isEmpty()) return@withContext emptyList()

                val stripMinX = ((gutterX - 3f) * scale).toInt().coerceIn(0, w - 1)
                val stripMaxX = ((gutterX + 3f) * scale).toInt().coerceIn(stripMinX, w - 1)
                val rawIntervals = mutableListOf<YInterval>()
                for (y in 0 until h) {
                    val rowOffset = y * stride
                    var hasInk = false
                    for (x in stripMinX..stripMaxX) {
                        val luma = samples[rowOffset + x].toInt() and 0xFF
                        if (luma < 248) {
                            hasInk = true
                            break
                        }
                    }
                    if (hasInk) {
                        rawIntervals += YInterval(y / scale, (y + 1) / scale)
                    }
                }
                ReadingPanelPlanner.mergeIntervals(rawIntervals, maxGapPt = 16f)
            } finally {
                pixmap.destroy()
            }
        } finally {
            fitzPage.destroy()
        }
    }

    override suspend fun getOutline(sessionId: SessionId): List<OutlineItem> =
        withContext(nativeDispatcher) {
            val entry = requireSession(sessionId)
            val outlines = entry.document.loadOutline() ?: return@withContext emptyList()
            outlines.map { convertOutline(entry.document, it, level = 0) }
        }

    override suspend fun getAnnotations(sessionId: SessionId, page: PageNumber): List<PageAnnotation> =
        withContext(nativeDispatcher) {
            val entry = requireSession(sessionId)
            val fitzPage = entry.document.loadPage(page.index)
            try {
                val pdfPage = fitzPage as? PDFPage ?: return@withContext emptyList()
                val bounds = fitzPage.bounds
                val annots = pdfPage.annotations ?: return@withContext emptyList()
                annots.mapIndexedNotNull { idx, annot ->
                    try {
                        val id = AnnotationId(annot.name?.takeIf { it.isNotBlank() } ?: "fitz_${page.index}_$idx")
                        when (annot.type) {
                            PDFAnnotation.TYPE_HIGHLIGHT -> {
                                val quads = annot.quadPoints.orEmpty().map { q ->
                                    fitzQuadToDomain(q, bounds.x0, bounds.y0)
                                }
                                if (quads.isEmpty()) {
                                    null
                                } else {
                                    HighlightAnnotation(
                                        id = id,
                                        page = page,
                                        quads = quads,
                                        color = matchHighlightColor(annot.color),
                                        extractedText = annot.contents.orEmpty(),
                                    )
                                }
                            }
                            PDFAnnotation.TYPE_INK -> {
                                val paths = annot.inkList.orEmpty().mapNotNull { stroke ->
                                    val pts = stroke.orEmpty().map { pt ->
                                        PdfPoint(pt.x - bounds.x0, pt.y - bounds.y0)
                                    }
                                    if (pts.isEmpty()) null else InkPath(pts)
                                }
                                if (paths.isEmpty()) {
                                    null
                                } else {
                                    InkAnnotation(
                                        id = id,
                                        page = page,
                                        paths = paths,
                                        color = matchInkColor(annot.color),
                                        strokeWidthPt = annot.borderWidth.takeIf { it > 0f } ?: StrokeWidth.MEDIUM.widthPt,
                                    )
                                }
                            }
                            else -> null
                        }
                    } finally {
                        annot.destroy()
                    }
                }
            } finally {
                fitzPage.destroy()
            }
        }

    override suspend fun addHighlight(
        sessionId: SessionId,
        page: PageNumber,
        quads: List<Quad>,
        color: HighlightColor,
        extractedText: String,
        opacity: Float,
    ): HighlightAnnotation = withContext(nativeDispatcher) {
        val entry = requireSession(sessionId)
        val fitzPage = entry.document.loadPage(page.index)
        try {
            val pdfPage = fitzPage as? PDFPage ?: error("Page is not a PDFPage")
            val bounds = fitzPage.bounds
            val id = UUID.randomUUID().toString()
            val annot = pdfPage.createAnnotation(PDFAnnotation.TYPE_HIGHLIGHT)
            try {
                annot.name = id
                annot.setQuadPoints(quads.map { domainQuadToFitz(it, bounds.x0, bounds.y0) }.toTypedArray())
                annot.color = floatArrayOf(color.r, color.g, color.b)
                annot.opacity = opacity.coerceIn(0.15f, 0.85f)
                annot.modificationDate = Date()
                annot.update()
            } finally {
                annot.destroy()
            }
            pdfPage.update()
            bumpPageRevision(entry, page.index)
            HighlightAnnotation(
                id = AnnotationId(id),
                page = page,
                quads = quads,
                color = color,
                extractedText = extractedText,
            )
        } finally {
            fitzPage.destroy()
        }
    }

    override suspend fun updateHighlightColor(
        sessionId: SessionId,
        page: PageNumber,
        id: AnnotationId,
        color: HighlightColor,
        opacity: Float,
    ): Unit = withContext(nativeDispatcher) {
        val entry = requireSession(sessionId)
        val fitzPage = entry.document.loadPage(page.index)
        try {
            val pdfPage = fitzPage as? PDFPage ?: return@withContext
            val annots = pdfPage.annotations ?: return@withContext
            annots.forEachIndexed { idx, annot ->
                try {
                    val annotId = annot.name?.takeIf { it.isNotBlank() } ?: "fitz_${page.index}_$idx"
                    if (annotId == id.value && annot.type == PDFAnnotation.TYPE_HIGHLIGHT) {
                        annot.color = floatArrayOf(color.r, color.g, color.b)
                        annot.opacity = opacity.coerceIn(0.15f, 0.85f)
                        annot.modificationDate = Date()
                        annot.update()
                        pdfPage.update()
                        bumpPageRevision(entry, page.index)
                    }
                } finally {
                    annot.destroy()
                }
            }
        } finally {
            fitzPage.destroy()
        }
    }

    override suspend fun addInk(
        sessionId: SessionId,
        page: PageNumber,
        paths: List<InkPath>,
        color: InkColor,
        strokeWidthPt: Float,
    ): InkAnnotation = withContext(nativeDispatcher) {
        val entry = requireSession(sessionId)
        val fitzPage = entry.document.loadPage(page.index)
        try {
            val pdfPage = fitzPage as? PDFPage ?: error("Page is not a PDFPage")
            val bounds = fitzPage.bounds
            val id = UUID.randomUUID().toString()
            val annot = pdfPage.createAnnotation(PDFAnnotation.TYPE_INK)
            try {
                annot.name = id
                val inkList: Array<Array<Point>> = paths.map { stroke ->
                    stroke.points.map { p -> Point(p.x + bounds.x0, p.y + bounds.y0) }.toTypedArray()
                }.toTypedArray()
                annot.setInkList(inkList)
                annot.color = floatArrayOf(color.r, color.g, color.b)
                annot.borderWidth = strokeWidthPt
                annot.opacity = 1.0f
                annot.modificationDate = Date()
                annot.update()
            } finally {
                annot.destroy()
            }
            pdfPage.update()
            bumpPageRevision(entry, page.index)
            InkAnnotation(
                id = AnnotationId(id),
                page = page,
                paths = paths,
                color = color,
                strokeWidthPt = strokeWidthPt,
            )
        } finally {
            fitzPage.destroy()
        }
    }

    override suspend fun deleteAnnotation(sessionId: SessionId, page: PageNumber, id: AnnotationId): Unit =
        withContext(nativeDispatcher) {
            val entry = requireSession(sessionId)
            val fitzPage = entry.document.loadPage(page.index)
            try {
                val pdfPage = fitzPage as? PDFPage ?: return@withContext
                val annots = pdfPage.annotations ?: return@withContext
                annots.forEachIndexed { idx, annot ->
                    try {
                        val annotId = annot.name?.takeIf { it.isNotBlank() } ?: "fitz_${page.index}_$idx"
                        if (annotId == id.value) {
                            pdfPage.deleteAnnotation(annot)
                            pdfPage.update()
                            bumpPageRevision(entry, page.index)
                        }
                    } finally {
                        annot.destroy()
                    }
                }
            } finally {
                fitzPage.destroy()
            }
        }

    override suspend fun saveIncremental(sessionId: SessionId, outputPath: String): Result<Unit> =
        withContext(nativeDispatcher) {
            runCatching {
                val entry = requireSession(sessionId)
                val pdfDoc = entry.pdfDocument ?: error("Not a PDFDocument")
                if (!pdfDoc.canBeSavedIncrementally() || pdfDoc.wasRepaired()) {
                    error("Document cannot be saved incrementally")
                }
                pdfDoc.save(outputPath, "incremental")
            }
        }

    override suspend fun saveFull(sessionId: SessionId, outputPath: String): Result<Unit> =
        withContext(nativeDispatcher) {
            runCatching {
                val entry = requireSession(sessionId)
                val pdfDoc = entry.pdfDocument ?: error("Not a PDFDocument")
                try {
                    pdfDoc.save(outputPath, "garbage=3,compress")
                } catch (_: Exception) {
                    pdfDoc.save(outputPath, "")
                }
            }
        }

    override suspend fun verifyPdfIntegrity(path: String, expectedPageCount: Int): Boolean =
        withContext(nativeDispatcher) {
            runCatching {
                val file = java.io.File(path)
                if (!file.exists() || file.length() <= 0L) return@runCatching false
                val doc = Document.openDocument(path)
                try {
                    doc.countPages() == expectedPageCount
                } finally {
                    doc.destroy()
                }
            }.getOrDefault(false)
        }

    private fun requireSession(sessionId: SessionId): SessionEntry =
        sessions[sessionId] ?: error("Unknown or closed PDF session: ${sessionId.value}")

    private fun bumpPageRevision(entry: SessionEntry, pageIndex: Int) {
        entry.pageRevisions[pageIndex] = (entry.pageRevisions[pageIndex] ?: 0L) + 1L
    }

    private fun buildCacheKey(
        sessionId: SessionId,
        pageIndex: Int,
        cropBox: CropBox?,
        w: Int,
        h: Int,
        clipNormalized: PdfRect?,
        renderAnnotations: Boolean,
        revision: Long,
    ): String {
        val c = cropBox?.rect
        return "${sessionId.value}:$pageIndex:${c?.left}:${c?.top}:${c?.right}:${c?.bottom}:$w:$h:$clipNormalized:$renderAnnotations:$revision"
    }

    private fun convertTextBlock(
        blockIdx: Int,
        block: StructuredText.TextBlock,
        originX: Float,
        originY: Float,
    ): TextBlock? {
        val convertedLines = block.lines.orEmpty().mapNotNull { line ->
            val convertedChars = line.chars.orEmpty().mapNotNull { tc ->
                val textChar = runCatching { Character.toChars(tc.c) }.getOrNull()?.firstOrNull()
                    ?: return@mapNotNull null
                val quad = fitzQuadToDomain(tc.quad, originX, originY)
                TextChar(char = textChar, quad = quad, bbox = quad.boundingRect())
            }
            if (convertedChars.isEmpty()) {
                null
            } else {
                val bbox = fitzRectToDomain(line.bbox, originX, originY)
                TextLine(
                    text = convertedChars.joinToString("") { it.char.toString() },
                    bbox = bbox,
                    chars = convertedChars,
                )
            }
        }
        if (convertedLines.isEmpty()) return null
        return TextBlock(
            id = blockIdx,
            bbox = fitzRectToDomain(block.bbox, originX, originY),
            lines = convertedLines,
        )
    }

    private fun convertOutline(doc: Document, node: Outline, level: Int): OutlineItem {
        val pageIdx = runCatching {
            val loc = node.uri?.let { doc.resolveLink(it) }
            if (loc != null && loc.page >= 0) doc.pageNumberFromLocation(loc) else 0
        }.getOrDefault(0).coerceAtLeast(0)
        val children = node.down.orEmpty().map { convertOutline(doc, it, level + 1) }
        return OutlineItem(
            title = node.title.orEmpty(),
            page = PageNumber(pageIdx),
            level = level,
            children = children,
        )
    }

    private fun fitzRectToDomain(r: Rect, originX: Float, originY: Float): PdfRect =
        PdfRect(r.x0 - originX, r.y0 - originY, r.x1 - originX, r.y1 - originY)

    private fun fitzQuadToDomain(q: FitzQuad, originX: Float, originY: Float): Quad = Quad(
        ul = PdfPoint(q.ul_x - originX, q.ul_y - originY),
        ur = PdfPoint(q.ur_x - originX, q.ur_y - originY),
        ll = PdfPoint(q.ll_x - originX, q.ll_y - originY),
        lr = PdfPoint(q.lr_x - originX, q.lr_y - originY),
    )

    private fun domainQuadToFitz(q: Quad, originX: Float, originY: Float): FitzQuad = FitzQuad(
        q.ul.x + originX,
        q.ul.y + originY,
        q.ur.x + originX,
        q.ur.y + originY,
        q.ll.x + originX,
        q.ll.y + originY,
        q.lr.x + originX,
        q.lr.y + originY,
    )

    private fun matchHighlightColor(rgb: FloatArray?): HighlightColor {
        if (rgb == null || rgb.size < 3) return HighlightColor.YELLOW
        return HighlightColor.entries.minByOrNull { c ->
            abs(c.r - rgb[0]) + abs(c.g - rgb[1]) + abs(c.b - rgb[2])
        } ?: HighlightColor.YELLOW
    }

    private fun matchInkColor(rgb: FloatArray?): InkColor {
        if (rgb == null || rgb.size < 3) return InkColor.RED
        return InkColor.entries.minByOrNull { c ->
            abs(c.r - rgb[0]) + abs(c.g - rgb[1]) + abs(c.b - rgb[2])
        } ?: InkColor.RED
    }
}
