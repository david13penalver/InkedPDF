package com.inkedpdf.adapters.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.inkedpdf.adapters.db.RootFolderDao
import com.inkedpdf.adapters.db.RootFolderEntity
import com.inkedpdf.adapters.db.toDomain
import com.inkedpdf.domain.model.*
import com.inkedpdf.domain.port.DocumentStoragePort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Unified local storage adapter supporting both direct filesystem paths (Android 11 All Files Access)
 * and Storage Access Framework (SAF) tree/document URIs without touching files on read.
 */
class LocalDocumentStorageAdapter(
    private val context: Context,
    private val rootFolderDao: RootFolderDao,
    private val filesystemGateway: DirectFilesystemGateway = DirectFilesystemGateway(
        stagingDir = File(context.cacheDir, "staging"),
    ),
) : DocumentStoragePort {

    private val workCacheDir: File = File(context.cacheDir, "work").apply { mkdirs() }

    override fun observeRootFolders(): Flow<List<FolderEntry>> =
        rootFolderDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun addRootFolder(
        uriOrPath: String,
        displayName: String,
        isSafUri: Boolean,
    ): Result<FolderEntry> = withContext(Dispatchers.IO) {
        runCatching {
            if (isSafUri) {
                val uri = Uri.parse(uriOrPath)
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            }
            val folderId = DirectFilesystemGateway.sha256Hex(uriOrPath).take(24)
            val entity = RootFolderEntity(
                folderId = folderId,
                displayName = displayName,
                uriOrPath = uriOrPath,
                isSafUri = isSafUri,
                addedEpochMs = System.currentTimeMillis(),
            )
            rootFolderDao.upsert(entity)
            entity.toDomain()
        }
    }

    override suspend fun removeRootFolder(folderId: String) {
        withContext(Dispatchers.IO) {
            rootFolderDao.deleteById(folderId)
        }
    }

    override suspend fun listEntries(folderRef: FolderRef, sortOrder: SortOrder): List<StorageEntry> =
        withContext(Dispatchers.IO) {
            if (!folderRef.isSafUri) {
                return@withContext filesystemGateway.listEntries(folderRef.uriOrPath, sortOrder)
            }
            val uri = Uri.parse(folderRef.uriOrPath)
            val docTree = DocumentFile.fromTreeUri(context, uri) ?: return@withContext emptyList()
            val children = docTree.listFiles().filter { !(it.name ?: "").startsWith(".") }

            val folders = children.filter { it.isDirectory }.map { sub ->
                StorageEntry.Folder(
                    displayName = sub.name ?: "Folder",
                    uriOrPath = sub.uri.toString(),
                    isSafUri = true,
                    lastModifiedEpochMs = sub.lastModified(),
                )
            }
            val pdfs = children.filter {
                it.isFile && (it.name?.endsWith(".pdf", ignoreCase = true) == true || it.type == "application/pdf")
            }.map { pdf ->
                val uriStr = pdf.uri.toString()
                StorageEntry.PdfFile(
                    documentId = DocumentId("saf:${DirectFilesystemGateway.sha256Hex(uriStr)}"),
                    displayName = pdf.name ?: "document.pdf",
                    uriOrPath = uriStr,
                    isSafUri = true,
                    lastModifiedEpochMs = pdf.lastModified(),
                    sizeBytes = pdf.length(),
                )
            }

            val sortedFolders = folders.sortedBy { it.displayName.lowercase() }
            val sortedPdfs = when (sortOrder) {
                SortOrder.NAME_ASC -> pdfs.sortedBy { it.displayName.lowercase() }
                SortOrder.MODIFIED_DESC -> pdfs.sortedByDescending { it.lastModifiedEpochMs }
            }
            sortedFolders + sortedPdfs
        }

    override suspend fun prepareLocalFile(documentRef: DocumentRef): Result<LocalWorkingCopy> =
        withContext(Dispatchers.IO) {
            if (!documentRef.isSafUri) {
                return@withContext filesystemGateway.prepareLocalFile(documentRef)
            }
            runCatching {
                val uri = Uri.parse(documentRef.uriOrPath)
                val docFile = DocumentFile.fromSingleUri(context, uri)
                val lastMod = docFile?.lastModified() ?: 0L
                val size = docFile?.length() ?: 0L

                val hash = DirectFilesystemGateway.sha256Hex(documentRef.uriOrPath).take(24)
                val workingFile = File(workCacheDir, "$hash.pdf")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    workingFile.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Unable to open SAF URI: $uri")

                LocalWorkingCopy(
                    localPath = workingFile.absolutePath,
                    sourceLastModifiedEpochMs = lastMod,
                    sourceSizeBytes = size,
                )
            }
        }

    override fun createStagingOutputPath(documentId: DocumentId): String =
        filesystemGateway.createStagingOutputPath(documentId)

    override suspend fun commitSavedFile(
        documentRef: DocumentRef,
        modifiedTempFile: String,
        expectedLastModifiedMs: Long,
        expectedSizeBytes: Long,
        resolution: ConflictResolution?,
    ): CommitResult = withContext(Dispatchers.IO) {
        if (!documentRef.isSafUri) {
            return@withContext filesystemGateway.commitLocalFile(
                documentRef = documentRef,
                modifiedTempFile = modifiedTempFile,
                expectedLastModifiedMs = expectedLastModifiedMs,
                expectedSizeBytes = expectedSizeBytes,
                resolution = resolution,
            )
        }
        commitSafUri(documentRef, modifiedTempFile, expectedLastModifiedMs, expectedSizeBytes, resolution)
    }

    private fun commitSafUri(
        documentRef: DocumentRef,
        modifiedTempFile: String,
        expectedLastModifiedMs: Long,
        expectedSizeBytes: Long,
        resolution: ConflictResolution?,
    ): CommitResult {
        val staged = File(modifiedTempFile)
        val uri = Uri.parse(documentRef.uriOrPath)
        val docFile = DocumentFile.fromSingleUri(context, uri)

        if (resolution == ConflictResolution.DISCARD_AND_RELOAD) {
            staged.delete()
            return CommitResult.Success(
                savedUriOrPath = documentRef.uriOrPath,
                newLastModifiedEpochMs = docFile?.lastModified() ?: 0L,
                newSizeBytes = docFile?.length() ?: 0L,
            )
        }

        if (!staged.exists() || staged.length() <= 0L) {
            return CommitResult.Failure("Staged file missing or empty")
        }

        val curMod = docFile?.lastModified() ?: 0L
        val curSize = docFile?.length() ?: 0L
        if (resolution == null && expectedLastModifiedMs > 0L &&
            (curMod != expectedLastModifiedMs || curSize != expectedSizeBytes)
        ) {
            return CommitResult.ConflictDetected(curMod, curSize)
        }

        if (resolution == ConflictResolution.SAVE_AS_COPY) {
            // Fall back to app documents export dir if parent tree isn't directly writable
            val copyDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "AnnotatedCopies").apply { mkdirs() }
            val base = documentRef.displayName.removeSuffix(".pdf").removeSuffix(".PDF")
            var copyFile = File(copyDir, "${base}_annotated.pdf")
            var idx = 2
            while (copyFile.exists()) {
                copyFile = File(copyDir, "${base}_annotated_$idx.pdf")
                idx++
            }
            staged.copyTo(copyFile, overwrite = true)
            staged.delete()
            return CommitResult.Success(copyFile.absolutePath, copyFile.lastModified(), copyFile.length())
        }

        return runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                staged.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Failed to open SAF output stream for $uri")
            staged.delete()
            val refreshed = DocumentFile.fromSingleUri(context, uri)
            CommitResult.Success(
                savedUriOrPath = documentRef.uriOrPath,
                newLastModifiedEpochMs = refreshed?.lastModified() ?: System.currentTimeMillis(),
                newSizeBytes = refreshed?.length() ?: staged.length(),
            )
        }.getOrElse { err ->
            CommitResult.Failure(err.message ?: "Failed writing to SAF URI", err)
        }
    }
}
