package com.inkedpdf.adapters.storage

import com.inkedpdf.domain.model.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Pure filesystem gateway handling local synced directories, outside-sync staging,
 * conflict detection, and atomic file replacement.
 */
class DirectFilesystemGateway(
    private val stagingDir: File,
) {
    fun createStagingOutputPath(documentId: DocumentId): String {
        stagingDir.mkdirs()
        val safeName = sha256Hex(documentId.value).take(24)
        return File(stagingDir, "$safeName.tmp.pdf").absolutePath
    }

    fun prepareLocalFile(documentRef: DocumentRef): Result<LocalWorkingCopy> = runCatching {
        val file = File(documentRef.uriOrPath)
        require(file.exists() && file.isFile) { "File does not exist: ${documentRef.uriOrPath}" }
        LocalWorkingCopy(
            localPath = file.absolutePath,
            sourceLastModifiedEpochMs = file.lastModified(),
            sourceSizeBytes = file.length(),
        )
    }

    fun listEntries(folderPath: String, sortOrder: SortOrder): List<StorageEntry> {
        val dir = File(folderPath)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val children = dir.listFiles().orEmpty().filter { !it.name.startsWith(".") }

        val folders = children.filter { it.isDirectory }.map { sub ->
            StorageEntry.Folder(
                displayName = sub.name,
                uriOrPath = sub.absolutePath,
                isSafUri = false,
                lastModifiedEpochMs = sub.lastModified(),
            )
        }
        val pdfs = children.filter { it.isFile && it.extension.equals("pdf", ignoreCase = true) }.map { pdf ->
            StorageEntry.PdfFile(
                documentId = DocumentId("file:${sha256Hex(pdf.absolutePath)}"),
                displayName = pdf.name,
                uriOrPath = pdf.absolutePath,
                isSafUri = false,
                lastModifiedEpochMs = pdf.lastModified(),
                sizeBytes = pdf.length(),
            )
        }

        val sortedFolders = folders.sortedBy { it.displayName.lowercase() }
        val sortedPdfs = when (sortOrder) {
            SortOrder.NAME_ASC -> pdfs.sortedBy { it.displayName.lowercase() }
            SortOrder.MODIFIED_DESC -> pdfs.sortedByDescending { it.lastModifiedEpochMs }
        }
        return sortedFolders + sortedPdfs
    }

    fun commitLocalFile(
        documentRef: DocumentRef,
        modifiedTempFile: String,
        expectedLastModifiedMs: Long,
        expectedSizeBytes: Long,
        resolution: ConflictResolution?,
    ): CommitResult {
        val staged = File(modifiedTempFile)
        val target = File(documentRef.uriOrPath)

        if (resolution == ConflictResolution.DISCARD_AND_RELOAD) {
            staged.delete()
            return CommitResult.Success(
                savedUriOrPath = target.absolutePath,
                newLastModifiedEpochMs = target.lastModified(),
                newSizeBytes = target.length(),
            )
        }

        if (!staged.exists() || staged.length() <= 0L) {
            return CommitResult.Failure("Staged file missing or empty: $modifiedTempFile")
        }

        if (resolution == null && target.exists()) {
            val curMod = target.lastModified()
            val curSize = target.length()
            if (curMod != expectedLastModifiedMs || curSize != expectedSizeBytes) {
                return CommitResult.ConflictDetected(
                    externalLastModifiedEpochMs = curMod,
                    externalSizeBytes = curSize,
                )
            }
        }

        val destination = if (resolution == ConflictResolution.SAVE_AS_COPY) {
            uniqueAnnotatedSibling(target)
        } else {
            target
        }

        return runCatching {
            destination.parentFile?.mkdirs()
            val atomicSameDirTmp = File(destination.parentFile, ".${destination.name}.inkedtmp")
            staged.copyTo(atomicSameDirTmp, overwrite = true)
            try {
                Files.move(
                    atomicSameDirTmp.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(
                    atomicSameDirTmp.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            staged.delete()
            CommitResult.Success(
                savedUriOrPath = destination.absolutePath,
                newLastModifiedEpochMs = destination.lastModified(),
                newSizeBytes = destination.length(),
            )
        }.getOrElse { err ->
            CommitResult.Failure(err.message ?: "Failed to commit local file", err)
        }
    }

    private fun uniqueAnnotatedSibling(target: File): File {
        val parent = target.parentFile ?: File(".")
        val base = target.nameWithoutExtension
        val ext = target.extension.ifEmpty { "pdf" }
        var candidate = File(parent, "${base}_annotated.$ext")
        var counter = 2
        while (candidate.exists()) {
            candidate = File(parent, "${base}_annotated_$counter.$ext")
            counter++
        }
        return candidate
    }

    companion object {
        fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
