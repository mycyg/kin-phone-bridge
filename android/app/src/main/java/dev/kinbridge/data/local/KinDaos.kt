package dev.kinbridge.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM cached_snapshots WHERE domain = :domain")
    fun observe(domain: String): Flow<CachedSnapshotEntity?>

    @Query("SELECT * FROM cached_snapshots WHERE domain = :domain")
    suspend fun get(domain: String): CachedSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CachedSnapshotEntity)

    @Delete
    suspend fun delete(item: CachedSnapshotEntity)
}

/** Only ordinary chat wire text belongs here. Never write Shutter turns or resolved references. */
@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages ORDER BY createdAtMs, sessionSeq")
    fun observe(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE localId = :localId")
    suspend fun get(localId: String): ChatMessageEntity?

    @Query("SELECT * FROM chat_messages WHERE role = :role AND (sessionSeq = :seq OR clientRequestId = :requestId)")
    suspend fun matching(role: String, seq: Long?, requestId: String?): List<ChatMessageEntity>

    @Query("SELECT MAX(sessionSeq) FROM chat_messages WHERE status = 'CONFIRMED'")
    suspend fun latestConfirmedSeq(): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ChatMessageEntity)

    @Query("""
        UPDATE chat_messages SET status = :status, sessionSeq = COALESCE(:seq, sessionSeq), updatedAtMs = :now
        WHERE clientRequestId = :id AND role = 'user' AND status IN ('PENDING', 'FAILED')
    """)
    suspend fun markUser(id: String, status: String, seq: Long?, now: Long)

    @Delete
    suspend fun delete(item: ChatMessageEntity)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox_queue ORDER BY createdAtMs, rowid")
    fun observe(): Flow<List<OutboxItemEntity>>

    @Query("SELECT * FROM outbox_queue WHERE clientRequestId = :id")
    suspend fun get(id: String): OutboxItemEntity?

    // An interrupted process can leave SENDING rows. Reuse their original id on recovery.
    @Query("""
        SELECT * FROM outbox_queue WHERE status IN ('QUEUED', 'SENDING') AND nextRetryAtMs <= :now
        ORDER BY createdAtMs, rowid
    """)
    suspend fun pending(now: Long): List<OutboxItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: OutboxItemEntity)

    @Update
    suspend fun update(item: OutboxItemEntity)

    @Delete
    suspend fun delete(item: OutboxItemEntity)
}

@Dao
interface VoicePendingDao {
    @Query("SELECT * FROM voice_pending_recordings ORDER BY createdAtMs")
    fun observe(): Flow<List<VoicePendingEntity>>

    @Query("SELECT * FROM voice_pending_recordings WHERE id = :id")
    suspend fun get(id: String): VoicePendingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: VoicePendingEntity)

    @Update
    suspend fun update(item: VoicePendingEntity)

    @Delete
    suspend fun delete(item: VoicePendingEntity)
}

@Dao
interface ScenePlateCacheDao {
    @Query("SELECT * FROM scene_plate_cache WHERE sceneId = :sceneId")
    fun observe(sceneId: String): Flow<List<ScenePlateCacheEntity>>

    @Query("SELECT * FROM scene_plate_cache WHERE cacheKey = :key")
    suspend fun get(key: String): ScenePlateCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ScenePlateCacheEntity)

    @Update
    suspend fun update(item: ScenePlateCacheEntity)

    @Delete
    suspend fun delete(item: ScenePlateCacheEntity)
}
