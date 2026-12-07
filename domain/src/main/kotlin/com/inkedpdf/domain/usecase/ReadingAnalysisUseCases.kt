package com.inkedpdf.domain.usecase

import com.inkedpdf.domain.engine.*
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.PdfEnginePort

class SelectTextUseCase(
    private val pdfEngine: PdfEnginePort,
) {
    suspend fun analyzePage(sessionId: SessionId, page: PageNumber): AnalyzedPage {
        val layout = pdfEngine.extractPageText(sessionId, page)
        return PageLayoutAnalyzer.analyze(layout)
    }

    fun select(
        analyzedPage: AnalyzedPage,
        startPdf: PdfPoint,
        endPdf: PdfPoint,
        snapToWords: Boolean = true,
    ): TextSelectionResult? = TextSelectionEngine.selectRange(
        analyzed = analyzedPage,
        start = startPdf,
        end = endPdf,
        snapToWords = snapToWords,
    )
}

class ComputeAutoCropUseCase(
    private val pdfEngine: PdfEnginePort,
    private val calculator: AutoCropCalculator = AutoCropCalculator(),
) {
    suspend fun getCropBox(
        sessionId: SessionId,
        page: PageNumber,
        pageSize: PdfSize,
        autoCropEnabled: Boolean,
    ): CropBox {
        if (!autoCropEnabled) {
            return CropBox(PdfRect.fromSize(pageSize), isAutoDetected = false)
        }
        val detected = pdfEngine.detectContentBounds(sessionId, page)
        return calculator.computeCropBox(
            page = page,
            pageSize = pageSize,
            detectedBounds = detected,
            autoCropEnabled = true,
        )
    }

    fun resetSession() {
        calculator.reset()
    }
}

class ComputeReadingPanelsUseCase(
    private val pdfEngine: PdfEnginePort,
) {
    suspend fun planPanels(
        sessionId: SessionId,
        page: PageNumber,
        analyzedPage: AnalyzedPage,
        baseBox: PdfRect,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
    ): List<ReadingPanel> {
        val visualBands = if (analyzedPage.isTwoColumn && analyzedPage.gutterX != null) {
            pdfEngine.detectGutterCrossingBands(sessionId, page, analyzedPage.gutterX)
        } else {
            emptyList()
        }
        return ReadingPanelPlanner.plan(
            analyzed = analyzedPage,
            baseBox = baseBox,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx,
            visualFullWidthBands = visualBands,
        )
    }
}
