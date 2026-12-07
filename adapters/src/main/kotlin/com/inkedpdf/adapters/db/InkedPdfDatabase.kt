package com.inkedpdf.adapters.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.inkedpdf.domain.model.DocumentId
import com.inkedpdf.domain.model.FolderEntry
import com.inkedpdf.domain.model.ReadingState
import com.inkedpdf.domain.model.ReadingViewMode
import com.inkedpdf.domain.model.RecentDocument
import com.inkedpdf.domain.port.ReadingStatePort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "reading_state")
data class ReadingStateEntity(
    @PrimaryKey @ColumnInfo(name = "document_id") val documentId: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "uri_or_path") val uriOrPath: String,
    @ColumnInfo(name = "is_saf_uri") val isSafUri: Boolean,
    @ColumnInfo(name = "last_page_index") val lastPageIndex: Int,
    @ColumnInfo(name = "total_pages") val totalPages: Int,
    @ColumnInfo(name = "auto_crop_enabled") val autoCropEnabled: Boolean,
    @ColumnInfo(name = "last_opened_epoch_ms") val lastOpenedEpochMs: Long,
    @ColumnInfo(name = "view_mode", defaultValue = "PAGE") val viewMode: String = ReadingViewMode.PAGE.name,
)

@Entity(tableName = "root_folders")
data class RootFolderEntity(
    @PrimaryKey @ColumnInfo(name = "folder_id") val folderId: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "uri_or_path") val uriOrPath: String,
    @ColumnInfo(name = "is_saf_uri") val isSafUri: Boolean,
    @ColumnInfo(name = "added_epoch_ms") val addedEpochMs: Long,
)

@Dao
interface ReadingStateDao {
    @Query("SELECT * FROM reading_state WHERE document_id = :documentId LIMIT 1")
    suspend fun getById(documentId: String): ReadingStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReadingStateEntity)

    @Query("SELECT * FROM reading_state ORDER BY last_opened_epoch_ms DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ReadingStateEntity>>
}

@Dao
interface RootFolderDao {
    @Query("SELECT * FROM root_folders ORDER BY added_epoch_ms ASC")
    fun observeAll(): Flow<List<RootFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RootFolderEntity)

    @Query("DELETE FROM root_folders WHERE folder_id = :folderId")
    suspend fun deleteById(folderId: String)
}

@Database(
    entities = [ReadingStateEntity::class, RootFolderEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class InkedPdfDatabase : RoomDatabase() {
    abstract fun readingStateDao(): ReadingStateDao
    abstract fun rootFolderDao(): RootFolderDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reading_state ADD COLUMN view_mode TEXT NOT NULL DEFAULT 'PAGE'")
            }
        }

        fun create(context: Context): InkedPdfDatabase =
            Room.databaseBuilder(context.applicationContext, InkedPdfDatabase::class.java, "inkedpdf.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}

class RoomReadingStateAdapter(
    private val dao: ReadingStateDao,
) : ReadingStatePort {
    override suspend fun getState(documentId: DocumentId): ReadingState? =
        dao.getById(documentId.value)?.toDomain()

    override suspend fun upsertState(state: ReadingState) {
        dao.upsert(
            ReadingStateEntity(
                documentId = state.documentId.value,
                displayName = state.displayName,
                uriOrPath = state.uriOrPath,
                isSafUri = state.isSafUri,
                lastPageIndex = state.lastPageIndex,
                totalPages = state.totalPages,
                autoCropEnabled = state.autoCropEnabled,
                lastOpenedEpochMs = state.lastOpenedEpochMs,
                viewMode = state.viewMode.name,
            ),
        )
    }

    override fun observeRecentDocuments(limit: Int): Flow<List<RecentDocument>> =
        dao.observeRecent(limit).map { list ->
            list.map { e ->
                RecentDocument(
                    documentId = DocumentId(e.documentId),
                    displayName = e.displayName,
                    uriOrPath = e.uriOrPath,
                    isSafUri = e.isSafUri,
                    lastPageIndex = e.lastPageIndex,
                    totalPages = e.totalPages,
                    lastOpenedEpochMs = e.lastOpenedEpochMs,
                )
            }
        }

    private fun ReadingStateEntity.toDomain() = ReadingState(
        documentId = DocumentId(documentId),
        displayName = displayName,
        uriOrPath = uriOrPath,
        isSafUri = isSafUri,
        lastPageIndex = lastPageIndex,
        totalPages = totalPages,
        autoCropEnabled = autoCropEnabled,
        lastOpenedEpochMs = lastOpenedEpochMs,
        viewMode = runCatching { ReadingViewMode.valueOf(viewMode) }.getOrDefault(ReadingViewMode.PAGE),
    )
}

fun RootFolderEntity.toDomain() = FolderEntry(
    id = folderId,
    displayName = displayName,
    uriOrPath = uriOrPath,
    isSafUri = isSafUri,
    addedEpochMs = addedEpochMs,
)
