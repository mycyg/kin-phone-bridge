package dev.kinbridge.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "cached_snapshots")
data class CachedSnapshotEntity(
    @PrimaryKey val domain: String,
    val jsonPayload: String,
    val fetchedAtMs: Long,
    val etag: String?,
    val rev: Long,
    val source: String,
)

@Entity(
    tableName = "chat_messages",
    indices = [Index("sessionSeq"), Index("clientRequestId"), Index("createdAtMs")],
)
data class ChatMessageEntity(
    @PrimaryKey val localId: String,
    val sessionSeq: Long?,
    val clientRequestId: String?,
    val role: String,
    val text: String,
    val status: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    /** Where the host keeps it. */
    val messageId: String? = null,
    val sessionId: String? = null,
    /** The names of what she reached for, a line each; only the stream tells them. */
    val tools: String? = null,
    val kind: String? = null,
    val blocksJson: String? = null,
    val attachmentsJson: String? = null,
    val lastFrameSeq: Long? = null,
)

@Entity(tableName = "chat_sync_state")
data class ChatSyncState(@PrimaryKey val sessionId: String, val newestSeq: Long)

@Entity(tableName = "outbox_queue")
data class OutboxItemEntity(
    @PrimaryKey val clientRequestId: String,
    val kind: String,
    val endpoint: String,
    val payloadJson: String,
    val expectedGeneration: Int?,
    val expectedSeatRev: Int?,
    val attemptCount: Int,
    val lastError: String?,
    val status: String,
    val createdAtMs: Long,
    val nextRetryAtMs: Long,
    val undoUntilMs: Long? = null,
    val expectedRevision: Long? = null,
    val operationId: String? = null,
)

@Entity(tableName = "voice_pending_recordings")
data class VoicePendingEntity(
    @PrimaryKey val id: String,
    val filePath: String,
    val durationMs: Long,
    val status: String,
    val createdAtMs: Long,
)

@Entity(tableName = "scene_plate_cache")
data class ScenePlateCacheEntity(
    @PrimaryKey val cacheKey: String,
    val sceneId: String,
    val layer: String,
    val tier: String,
    val etag: String?,
    val filePath: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val complete: Boolean,
    val lastUsedAtMs: Long,
)

/**
 * Persist wire values only. Never store Shutter (悄悄话) turns or resolved
 * `@kin-ref:` strings in any table, including drafts and snapshot payloads.
 */
@Database(
    entities = [
        CachedSnapshotEntity::class, ChatMessageEntity::class, OutboxItemEntity::class,
        VoicePendingEntity::class, ScenePlateCacheEntity::class, ChatSyncState::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class KinLocalDatabase : RoomDatabase() {
    abstract fun snapshotDao(): SnapshotDao
    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun outboxDao(): OutboxDao
    abstract fun voicePendingDao(): VoicePendingDao
    abstract fun scenePlateCacheDao(): ScenePlateCacheDao

    companion object {
        // Both Int and Long use SQLite INTEGER, so existing rows need no rewrite.
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = Unit
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (column in listOf("messageId", "sessionId", "tools")) db.execSQL("ALTER TABLE chat_messages ADD COLUMN $column TEXT")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (column in listOf("kind TEXT", "blocksJson TEXT", "attachmentsJson TEXT", "lastFrameSeq INTEGER"))
                    db.execSQL("ALTER TABLE chat_messages ADD COLUMN $column")
                for (column in listOf("undoUntilMs INTEGER", "expectedRevision INTEGER", "operationId TEXT"))
                    db.execSQL("ALTER TABLE outbox_queue ADD COLUMN $column")
                db.execSQL("CREATE TABLE chat_sync_state (sessionId TEXT NOT NULL PRIMARY KEY, newestSeq INTEGER NOT NULL)")
            }
        }

        fun create(context: Context): KinLocalDatabase =
            Room.databaseBuilder(context.applicationContext, KinLocalDatabase::class.java, "kin_local.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
