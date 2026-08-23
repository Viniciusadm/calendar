package com.archieapps.calendar.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface OccurrenceDao {
    @Query(
        "SELECT o.* FROM occurrence o " +
            "INNER JOIN query_slice s ON s.occurrenceId = o.id " +
            "WHERE s.signature = :signature ORDER BY s.position"
    )
    fun slice(signature: String): Flow<List<CachedOccurrence>>

    @Query("SELECT * FROM query_meta WHERE signature = :signature")
    fun meta(signature: String): Flow<QueryMeta?>

    @Query("SELECT COUNT(*) FROM query_slice WHERE signature = :signature")
    suspend fun sliceSize(signature: String): Int

    @Query("SELECT * FROM query_meta WHERE signature = :signature")
    suspend fun metaOnce(signature: String): QueryMeta?

    @Upsert
    suspend fun upsert(rows: List<CachedOccurrence>)

    @Upsert
    suspend fun upsertMeta(meta: QueryMeta)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun link(slices: List<QuerySlice>)

    @Query("DELETE FROM query_slice WHERE signature = :signature")
    suspend fun unlink(signature: String)

    @Query("DELETE FROM query_meta WHERE signature LIKE :prefix")
    suspend fun forgetMeta(prefix: String)

    @Query("UPDATE query_meta SET stale = 1")
    suspend fun markEverythingStale()

    @Query("DELETE FROM occurrence WHERE requiresCode = 1")
    suspend fun dropProtected()

    @Query("SELECT payload FROM occurrence WHERE id = :id")
    suspend fun payloadOf(id: String): String?

    @Query("UPDATE occurrence SET payload = :payload WHERE id = :id")
    suspend fun restamp(id: String, payload: String)

    @Query(
        "DELETE FROM occurrence WHERE id NOT IN (SELECT occurrenceId FROM query_slice) " +
            "AND id NOT IN (SELECT occurrenceId FROM occurrence_patch)"
    )
    suspend fun pruneOrphans()

    @Transaction
    suspend fun replace(signature: String, rows: List<CachedOccurrence>, meta: QueryMeta) {
        unlink(signature)
        upsert(rows)
        link(rows.mapIndexed { index, row -> QuerySlice(signature, row.id, index) })
        upsertMeta(meta)
        pruneOrphans()
    }

    @Transaction
    suspend fun append(signature: String, rows: List<CachedOccurrence>, meta: QueryMeta) {
        val offset = sliceSize(signature)

        upsert(rows)
        link(rows.mapIndexed { index, row -> QuerySlice(signature, row.id, offset + index) })
        upsertMeta(meta)
    }
}

@Dao
interface PatchDao {
    @Query("SELECT * FROM occurrence_patch")
    fun occurrencePatches(): Flow<List<OccurrencePatch>>

    @Query("SELECT * FROM series_patch")
    fun seriesPatches(): Flow<List<SeriesPatch>>

    @Query("SELECT * FROM pending_event")
    fun pendingEvents(): Flow<List<PendingEvent>>

    @Query("SELECT * FROM occurrence_patch WHERE occurrenceId = :occurrenceId")
    suspend fun occurrencePatch(occurrenceId: String): OccurrencePatch?

    @Upsert
    suspend fun upsert(patch: OccurrencePatch)

    @Upsert
    suspend fun upsert(patch: SeriesPatch)

    @Upsert
    suspend fun upsert(pending: PendingEvent)

    @Query("DELETE FROM occurrence_patch WHERE outboxId = :outboxId")
    suspend fun dropOccurrencePatch(outboxId: Long)

    @Query("DELETE FROM series_patch WHERE outboxId = :outboxId")
    suspend fun dropSeriesPatch(outboxId: Long)

    @Query("DELETE FROM pending_event WHERE outboxId = :outboxId")
    suspend fun dropPendingEvent(outboxId: Long)

    @Query("SELECT MIN(localId) FROM pending_event")
    suspend fun lowestLocalId(): Int?

    @Query("SELECT * FROM pending_event WHERE localId = :localId")
    suspend fun pendingEvent(localId: Int): PendingEvent?

    @Transaction
    suspend fun release(outboxId: Long) {
        dropOccurrencePatch(outboxId)
        dropSeriesPatch(outboxId)
        dropPendingEvent(outboxId)
    }
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category ORDER BY position, id")
    fun all(): Flow<List<CachedCategory>>

    @Transaction
    suspend fun replace(rows: List<CachedCategory>) {
        clear()
        upsert(rows)
    }

    @Upsert
    suspend fun upsert(rows: List<CachedCategory>)

    @Query("DELETE FROM category")
    suspend fun clear()

    @Query("UPDATE category SET position = :position WHERE id = :id")
    suspend fun reposition(id: Int, position: Int)
}

@Dao
interface EventDao {
    @Query("SELECT * FROM event WHERE id = :id")
    fun one(id: Int): Flow<CachedEvent?>

    @Query("SELECT * FROM event WHERE id = :id")
    suspend fun once(id: Int): CachedEvent?

    @Upsert
    suspend fun upsert(event: CachedEvent)

    @Query("DELETE FROM event WHERE requiresCode = 1")
    suspend fun dropProtected()
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM document WHERE key = :key")
    fun one(key: String): Flow<CachedDocument?>

    @Query("SELECT * FROM document WHERE key = :key")
    suspend fun once(key: String): CachedDocument?

    @Upsert
    suspend fun upsert(document: CachedDocument)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox ORDER BY id")
    fun all(): Flow<List<OutboxItem>>

    @Query("SELECT * FROM outbox WHERE state = :state ORDER BY id")
    suspend fun byState(state: String): List<OutboxItem>

    @Query("SELECT * FROM outbox WHERE id = :id")
    suspend fun one(id: Long): OutboxItem?

    @Insert
    suspend fun insert(item: OutboxItem): Long

    @Upsert
    suspend fun upsert(item: OutboxItem)

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE outbox SET path = :path, localEventId = NULL WHERE id = :id")
    suspend fun rewritePath(id: Long, path: String)

    @Query("UPDATE outbox SET state = :state WHERE state = :from")
    suspend fun moveAll(from: String, state: String)

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun size(): Int

    @Query(
        "SELECT * FROM outbox WHERE targetId = :targetId AND kind = :kind AND state = :state " +
            "ORDER BY id LIMIT 1"
    )
    suspend fun waitingFor(targetId: String, kind: String, state: String): OutboxItem?

    @Query("UPDATE outbox SET payload = :payload, attempts = 0, lastError = NULL, state = :state WHERE id = :id")
    suspend fun restate(id: Long, payload: String?, state: String)

    @Query("UPDATE outbox SET state = :state, lastError = :message WHERE localEventId = :localEventId")
    suspend fun killDependents(localEventId: Int, state: String, message: String)

    @Query("UPDATE outbox SET attempts = :attempts, lastError = :message WHERE id = :id")
    suspend fun retryLater(id: Long, attempts: Int, message: String)

    @Query("UPDATE outbox SET state = :state, lastError = :message WHERE id = :id")
    suspend fun mark(id: Long, state: String, message: String?)
}
