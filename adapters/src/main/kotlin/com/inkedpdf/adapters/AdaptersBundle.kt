package com.inkedpdf.adapters

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.inkedpdf.adapters.db.InkedPdfDatabase
import com.inkedpdf.adapters.db.RoomReadingStateAdapter
import com.inkedpdf.adapters.pdf.MuPdfEngineAdapter
import com.inkedpdf.adapters.prefs.DataStorePreferencesAdapter
import com.inkedpdf.adapters.storage.DirectFilesystemGateway
import com.inkedpdf.adapters.storage.LocalDocumentStorageAdapter
import com.inkedpdf.domain.port.DocumentStoragePort
import com.inkedpdf.domain.port.PreferencesPort
import com.inkedpdf.domain.port.ReadingStatePort
import java.io.File

/**
 * Encapsulates concrete Android/Room/DataStore/MuPDF adapter creation inside :adapters
 * so :app never needs direct compile dependencies on Room or DocumentFile.
 */
class AdaptersBundle(context: Context) {
    private val database: InkedPdfDatabase = InkedPdfDatabase.create(context)

    val pdfEngine: MuPdfEngineAdapter = MuPdfEngineAdapter()
    val readingStatePort: ReadingStatePort = RoomReadingStateAdapter(database.readingStateDao())
    val storagePort: DocumentStoragePort = LocalDocumentStorageAdapter(context, database.rootFolderDao())
    val preferencesPort: PreferencesPort = DataStorePreferencesAdapter(context)

    companion object {
        fun resolveSafDisplayName(context: Context, uri: Uri, isTree: Boolean, fallback: String): String {
            val doc = if (isTree) {
                DocumentFile.fromTreeUri(context, uri)
            } else {
                DocumentFile.fromSingleUri(context, uri)
            }
            return doc?.name ?: fallback
        }

        fun sha256Hex(value: String): String = DirectFilesystemGateway.sha256Hex(value)
    }
}
