package com.inkedpdf.adapters.storage

import com.inkedpdf.domain.model.DocumentId
import com.inkedpdf.domain.model.SortOrder
import com.inkedpdf.domain.model.StorageEntry

data class SafDocumentRow(
    val documentId: String,
    val displayName: String,
    val mimeType: String?,
    val lastModifiedEpochMs: Long,
    val sizeBytes: Long,
    val childUriString: String,
)

/**
 * Pure row mapper & sorter for single-query SAF DocumentsContract cursor results.
 */
object SafRowMapper {
    const val MIME_TYPE_DIR = "vnd.android.document/directory"
    private const val MIME_TYPE_PDF = "application/pdf"

    fun mapAndSort(rows: List<SafDocumentRow>, sortOrder: SortOrder): List<StorageEntry> {
        val folders = ArrayList<StorageEntry.Folder>()
        val pdfs = ArrayList<StorageEntry.PdfFile>()

        for (row in rows) {
            val name = row.displayName
            if (name.isBlank() || name.startsWith(".")) continue

            if (row.mimeType == MIME_TYPE_DIR) {
                folders += StorageEntry.Folder(
                    displayName = name,
                    uriOrPath = row.childUriString,
                    isSafUri = true,
                    lastModifiedEpochMs = row.lastModifiedEpochMs,
                )
            } else if (row.mimeType.equals(MIME_TYPE_PDF, ignoreCase = true) ||
                name.endsWith(".pdf", ignoreCase = true)
            ) {
                pdfs += StorageEntry.PdfFile(
                    documentId = DocumentId("saf:${DirectFilesystemGateway.sha256Hex(row.childUriString)}"),
                    displayName = name,
                    uriOrPath = row.childUriString,
                    isSafUri = true,
                    lastModifiedEpochMs = row.lastModifiedEpochMs,
                    sizeBytes = row.sizeBytes,
                )
            }
        }

        folders.sortBy { it.displayName.lowercase() }
        when (sortOrder) {
            SortOrder.NAME_ASC -> pdfs.sortBy { it.displayName.lowercase() }
            SortOrder.MODIFIED_DESC -> pdfs.sortByDescending { it.lastModifiedEpochMs }
        }
        return folders + pdfs
    }
}
