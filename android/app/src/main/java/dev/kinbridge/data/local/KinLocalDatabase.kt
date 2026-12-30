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
)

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
        VoicePendingEntity::class, ScenePlateCacheEntity::class,
    ],
    version = 2,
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

        fun create(context: Context): KinLocalDatabase =
            Room.databaseBuilder(context.applicationContext, KinLocalDatabase::class.java, "kin_local.db")
                .addMigrations(MIGRATION_1_2)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
