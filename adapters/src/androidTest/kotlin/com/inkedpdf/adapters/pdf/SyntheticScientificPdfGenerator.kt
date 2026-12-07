package com.inkedpdf.adapters.pdf

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Deterministic minimal PDF 1.7 generator producing clean, valid xref PDFs
 * (supporting MuPDF incremental saves) for the 6 scientific paper test fixtures.
 */
object SyntheticScientificPdfGenerator {

    data class PdfPageSpec(
        val mediaBox: FloatArray = floatArrayOf(0f, 0f, 612f, 792f),
        val cropBox: FloatArray? = null,
        val rotate: Int = 0,
        val contentStream: String,
    )

    fun writePdf(target: File, pages: List<PdfPageSpec>) {
        target.parentFile?.mkdirs()
        val bytes = buildPdfBytes(pages)
        target.writeBytes(bytes)
    }

    fun generateTwoColStandard(target: File) {
        val sb = StringBuilder()
        sb.append(textLine(72f, 740f, 16f, "A Lightweight E-Ink Architecture for Scientific Papers"))
        sb.append(textLine(72f, 710f, 10f, "Abstract: Reading two-column papers on Kaleido 3 displays requires accurate"))
        sb.append(textLine(72f, 696f, 10f, "column-aware text selection and standard embedded PDF annotations."))
        for (i in 0..14) {
            val y = 650f - i * 18f
            sb.append(textLine(54f, y, 10f, "Left column sentence $i discusses MuPDF rendering."))
            sb.append(textLine(322f, y, 10f, "Right column sentence $i evaluates E-ink latency."))
        }
        writePdf(target, listOf(PdfPageSpec(contentStream = sb.toString())))
    }

    fun generateTwoColFullWidthTableFig(target: File) {
        val sb = StringBuilder()
        // Full-width top figure box + caption
        sb.append("0.2 w 54 660 504 70 re S\n")
        sb.append(textLine(54f, 642f, 10f, "Figure 1: End-to-end architecture spanning the full width of the page."))
        for (i in 0..7) {
            val y = 600f - i * 18f
            sb.append(textLine(54f, y, 10f, "Left body $i explains layout analysis."))
            sb.append(textLine(322f, y, 10f, "Right body $i describes crop heuristics."))
        }
        // Full-width spanning table caption + 2 rows x 4 columns
        sb.append(textLine(54f, 220f, 10f, "Table 1: Benchmark results across standard scientific viewers."))
        sb.append(textLine(60f, 195f, 10f, "ModelA"))
        sb.append(textLine(210f, 195f, 10f, "94.2%"))
        sb.append(textLine(335f, 195f, 10f, "12ms"))
        sb.append(textLine(465f, 195f, 10f, "Best"))
        sb.append(textLine(60f, 175f, 10f, "ModelB"))
        sb.append(textLine(210f, 175f, 10f, "89.1%"))
        sb.append(textLine(335f, 175f, 10f, "18ms"))
        sb.append(textLine(465f, 175f, 10f, "Base"))
        writePdf(target, listOf(PdfPageSpec(contentStream = sb.toString())))
    }

    fun generateTwoColSingleColTableFig(target: File) {
        val sb = StringBuilder()
        for (i in 0..4) {
            val y = 710f - i * 18f
            sb.append(textLine(54f, y, 10f, "Left intro line $i before figure."))
        }
        sb.append("0.5 w 54 520 230 70 re S\n")
        sb.append(textLine(54f, 504f, 9f, "Fig. 1: Left column embedded chart."))
        for (i in 0..10) {
            val y = 710f - i * 18f
            sb.append(textLine(322f, y, 10f, "Right column paragraph line $i continues."))
        }
        writePdf(target, listOf(PdfPageSpec(contentStream = sb.toString())))
    }

    fun generateSingleColArXiv(target: File) {
        val sb = StringBuilder()
        sb.append(textLine(72f, 720f, 14f, "Single-Column Preprint on Coordinate Invariance"))
        for (i in 0..18) {
            val y = 680f - i * 20f
            sb.append(textLine(72f, y, 11f, "Line $i spans across the full single-column text block without any central gutter."))
        }
        writePdf(target, listOf(PdfPageSpec(contentStream = sb.toString())))
    }

    fun generateRotatedAndCropBox(target: File) {
        val sb = StringBuilder()
        for (i in 0..8) {
            val y = 680f - i * 20f
            sb.append(textLine(90f, y, 11f, "Cropped rotated page line $i for coordinate test."))
        }
        writePdf(
            target,
            listOf(
                PdfPageSpec(
                    mediaBox = floatArrayOf(0f, 0f, 612f, 792f),
                    cropBox = floatArrayOf(36f, 36f, 576f, 756f),
                    rotate = 90,
                    contentStream = sb.toString(),
                ),
            ),
        )
    }

    fun generateTightAndSparseMargins(target: File) {
        // Page 0: standard margins
        val p0 = StringBuilder()
        for (i in 0..20) {
            p0.append(textLine(72f, 700f - i * 26f, 11f, "Normal academic margin content line $i across page."))
        }
        // Page 1: sparse title (<25% ink)
        val p1 = textLine(200f, 450f, 14f, "Sparse Title")
        // Page 2: tight near-edge figure
        val p2 = "1 w 12 12 588 768 re S\n" + textLine(24f, 740f, 11f, "Tight full-bleed diagram page.")
        writePdf(
            target,
            listOf(
                PdfPageSpec(contentStream = p0.toString()),
                PdfPageSpec(contentStream = p1),
                PdfPageSpec(contentStream = p2),
            ),
        )
    }

    private fun textLine(x: Float, y: Float, fontSize: Float, text: String): String {
        val escaped = text
            .replace("\\", "\\\\")
            .replace("(", "\\(")
            .replace(")", "\\)")
        return "BT /F1 $fontSize Tf $x $y Td ($escaped) Tj ET\n"
    }

    private fun buildPdfBytes(pages: List<PdfPageSpec>): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(StandardCharsets.US_ASCII))

        writeAscii("%PDF-1.7\n")
        val offsets = mutableListOf<Int>()

        fun addObj(id: Int, body: String) {
            offsets += out.size()
            writeAscii("$id 0 obj\n$body\nendobj\n")
        }

        // Obj 1: Catalog, Obj 2: Pages, Obj 3: Font F1
        addObj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        val kidsIds = pages.indices.map { 4 + it * 2 }
        addObj(2, "<< /Type /Pages /Kids [${kidsIds.joinToString(" ") { "$it 0 R" }}] /Count ${pages.size} >>")
        addObj(3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")

        pages.forEachIndexed { idx, spec ->
            val pageObjId = 4 + idx * 2
            val contentObjId = pageObjId + 1
            val media = spec.mediaBox.joinToString(" ") { it.toString() }
            val cropPart = spec.cropBox?.let { " /CropBox [${it.joinToString(" ") { v -> v.toString() }}]" } ?: ""
            val rotatePart = if (spec.rotate != 0) " /Rotate ${spec.rotate}" else ""
            addObj(
                pageObjId,
                "<< /Type /Page /Parent 2 0 R /MediaBox [$media]$cropPart$rotatePart /Resources << /Font << /F1 3 0 R >> >> /Contents $contentObjId 0 R >>",
            )
            val streamBytes = spec.contentStream.toByteArray(StandardCharsets.US_ASCII)
            addObj(
                contentObjId,
                "<< /Length ${streamBytes.size} >>\nstream\n${spec.contentStream}endstream",
            )
        }

        val xrefOffset = out.size()
        val totalObjs = offsets.size + 1
        writeAscii("xref\n0 $totalObjs\n")
        writeAscii("0000000000 65535 f \n")
        for (off in offsets) {
            writeAscii(String.format("%010d 00000 n \n", off))
        }
        writeAscii("trailer\n<< /Size $totalObjs /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        return out.toByteArray()
    }
}
