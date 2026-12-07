package com.inkedpdf

import android.app.Application
import android.content.Context
import com.inkedpdf.adapters.AdaptersBundle
import com.inkedpdf.adapters.pdf.MuPdfEngineAdapter
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.PdfEnginePort
import com.inkedpdf.domain.port.PreferencesPort
import com.inkedpdf.domain.port.ReadingStatePort
import com.inkedpdf.domain.usecase.*

class AppContainer(context: Context) {
    private val adapters = AdaptersBundle(context)

    val pdfEngine: MuPdfEngineAdapter get() = adapters.pdfEngine
    val pdfEnginePort: PdfEnginePort get() = adapters.pdfEngine
    val readingStatePort: ReadingStatePort get() = adapters.readingStatePort
    val storagePort: DocumentStoragePort get() = adapters.storagePort
    val preferencesPort: PreferencesPort get() = adapters.preferencesPort

    val libraryUseCase = LibraryUseCase(storagePort, readingStatePort)
    val openDocumentUseCase = OpenDocumentUseCase(storagePort, pdfEnginePort, readingStatePort, preferencesPort)
    val renderPageUseCase = RenderPageUseCase(pdfEnginePort)
    val selectTextUseCase = SelectTextUseCase(pdfEnginePort)
    val manageAnnotationsUseCase = ManageAnnotationsUseCase(pdfEnginePort)
    val computeAutoCropUseCase = ComputeAutoCropUseCase(pdfEnginePort)
    val computeReadingPanelsUseCase = ComputeReadingPanelsUseCase(pdfEnginePort)
    val saveDocumentUseCase = SaveDocumentUseCase(pdfEnginePort, storagePort)
}

class InkedPdfApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized && level >= TRIM_MEMORY_RUNNING_LOW) {
            container.pdfEngine.trimMemory()
        }
    }
}
