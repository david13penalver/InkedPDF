package com.inkedpdf.adapters.storage

import com.inkedpdf.domain.model.SortOrder
import com.inkedpdf.domain.model.StorageEntry
import org.junit.Assert.*
import org.junit.Test

class SafRowMapperTest {

    @Test
    fun `maps directories and PDFs, filters hidden and non-PDF entries, and respects sort order`() {
        val rows = listOf(
            SafDocumentRow("d1", ".hidden_dir", SafRowMapper.MIME_TYPE_DIR, 500L, 0L, "content://tree/d1"),
            SafDocumentRow("d2", "ZebraPapers", SafRowMapper.MIME_TYPE_DIR, 100L, 0L, "content://tree/d2"),
            SafDocumentRow("d3", "AlphaPapers", SafRowMapper.MIME_TYPE_DIR, 200L, 0L, "content://tree/d3"),
            SafDocumentRow("f1", "notes.txt", "text/plain", 900L, 128L, "content://tree/f1"),
            SafDocumentRow("f2", ".draft.pdf", "application/pdf", 999L, 1024L, "content://tree/f2"),
            SafDocumentRow("f3", "paper_b.pdf", "application/pdf", 1000L, 2048L, "content://tree/f3"),
            SafDocumentRow("f4", "paper_a.PDF", "application/octet-stream", 5000L, 4096L, "content://tree/f4"),
        )

        val byName = SafRowMapper.mapAndSort(rows, SortOrder.NAME_ASC)
        assertEquals(4, byName.size)
        assertTrue(byName[0] is StorageEntry.Folder && byName[0].displayName == "AlphaPapers")
        assertTrue(byName[1] is StorageEntry.Folder && byName[1].displayName == "ZebraPapers")
        assertTrue(byName[2] is StorageEntry.PdfFile && byName[2].displayName == "paper_a.PDF")
        assertTrue(byName[3] is StorageEntry.PdfFile && byName[3].displayName == "paper_b.pdf")

        val byModified = SafRowMapper.mapAndSort(rows, SortOrder.MODIFIED_DESC)
        assertEquals(listOf("AlphaPapers", "ZebraPapers", "paper_a.PDF", "paper_b.pdf"), byModified.map { it.displayName })

        val rowsReversedTime = listOf(
            SafDocumentRow("f3", "paper_b.pdf", "application/pdf", 9000L, 2048L, "content://tree/f3"),
            SafDocumentRow("f4", "paper_a.pdf", "application/pdf", 1000L, 4096L, "content://tree/f4"),
        )
        val byModDesc = SafRowMapper.mapAndSort(rowsReversedTime, SortOrder.MODIFIED_DESC)
        assertEquals(listOf("paper_b.pdf", "paper_a.pdf"), byModDesc.map { it.displayName })
    }
}
