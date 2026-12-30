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
    @Query("SELECT newestSeq FROM chat_sync_state WHERE sessionId = :session")
    suspend fun cursor(session: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun advance(state: ChatSyncState)

    @Query("SELECT sessionId FROM chat_sync_state ORDER BY rowid DESC LIMIT 1")
    suspend fun activeSession(): String?

    @Query("""SELECT * FROM chat_messages WHERE (sessionId IS NULL AND status != 'CONFIRMED')
        OR NOT EXISTS (SELECT 1 FROM chat_sync_state)
        OR sessionId = (SELECT sessionId FROM chat_sync_state ORDER BY rowid DESC LIMIT 1)
        ORDER BY createdAtMs, sessionSeq""")
    fun observe(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE localId = :localId")
    suspend fun get(localId: String): ChatMessageEntity?

    @Query("SELECT * FROM chat_messages WHERE role = :role AND (sessionSeq = :seq OR clientRequestId = :requestId)")
    suspend fun matching(role: String, seq: Long?, requestId: String?): List<ChatMessageEntity>

    @Query("""SELECT * FROM chat_messages WHERE sessionSeq = :seq AND role = :role
        AND sessionId IS :session LIMIT 1""")
    suspend fun at(seq: Long, role: String, session: String?): ChatMessageEntity?

    @Query("""SELECT clientRequestId FROM chat_messages WHERE sessionId IS :session AND role = 'user'
        AND sessionSeq < :seq ORDER BY sessionSeq DESC LIMIT 1""")
    suspend fun precedingUser(session: String?, seq: Long): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ChatMessageEntity)

    @Query("""
        UPDATE chat_messages SET status = :status, sessionSeq = COALESCE(:seq, sessionSeq), updatedAtMs = :now,
            sessionId = CASE WHEN :status = 'CONFIRMED' THEN COALESCE(sessionId,
                (SELECT sessionId FROM chat_sync_state ORDER BY rowid DESC LIMIT 1)) ELSE sessionId END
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

    @Query("DELETE FROM outbox_queue WHERE clientRequestId = :id AND status = 'QUEUED' AND undoUntilMs > :now")
    suspend fun cancelHeld(id: String, now: Long): Int

    @Query("""UPDATE outbox_queue SET status = 'SENDING' WHERE clientRequestId = :id
        AND status = 'QUEUED' AND nextRetryAtMs <= :now AND (undoUntilMs IS NULL OR undoUntilMs <= :now)""")
    suspend fun claim(id: String, now: Long): Int

    @Query("UPDATE outbox_queue SET status = 'QUEUED' WHERE clientRequestId = :id AND status = 'SENDING'")
    suspend fun recover(id: String): Int

    @Query("""
        SELECT * FROM outbox_queue WHERE status IN ('QUEUED', 'SENDING') AND nextRetryAtMs <= :now
        AND (undoUntilMs IS NULL OR undoUntilMs <= :now)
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
