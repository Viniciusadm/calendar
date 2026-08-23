package com.archieapps.calendar.core.outbox

import com.archieapps.calendar.core.data.CachedOccurrence
import com.archieapps.calendar.core.data.OccurrenceDao
import com.archieapps.calendar.core.data.OccurrencePatch
import com.archieapps.calendar.core.data.OutboxDao
import com.archieapps.calendar.core.data.OutboxItem
import com.archieapps.calendar.core.data.PatchDao
import com.archieapps.calendar.core.data.PendingEvent
import com.archieapps.calendar.core.data.QueryMeta
import com.archieapps.calendar.core.data.QuerySlice
import com.archieapps.calendar.core.data.SeriesPatch
import com.archieapps.calendar.core.net.ApiResult
import com.archieapps.calendar.core.net.Submitter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonObject

data class SubmitCall(val method: String, val path: String)

class FakeSubmitter(
    private val answer: (SubmitCall) -> ApiResult<JsonObject> = { ApiResult.Ok(JsonObject(emptyMap())) },
) : Submitter {
    val calls = mutableListOf<SubmitCall>()

    override suspend fun submit(
        method: String,
        path: String,
        query: Map<String, String>,
        payload: JsonObject?,
    ): ApiResult<JsonObject> {
        val call = SubmitCall(method, path)

        calls += call

        return answer(call)
    }
}

class FakeOutboxDao : OutboxDao {
    val items = mutableListOf<OutboxItem>()

    private var nextId = 1L

    override fun all(): Flow<List<OutboxItem>> = flowOf(items.toList())

    override suspend fun byState(state: String): List<OutboxItem> =
        items.filter { it.state == state }.sortedBy { it.id }

    override suspend fun one(id: Long): OutboxItem? = items.firstOrNull { it.id == id }

    override suspend fun insert(item: OutboxItem): Long {
        val id = nextId++

        items += item.copy(id = id)

        return id
    }

    override suspend fun upsert(item: OutboxItem) {
        replace(item.id) { item }
    }

    override suspend fun delete(id: Long) {
        items.removeAll { it.id == id }
    }

    override suspend fun rewritePath(id: Long, path: String) {
        replace(id) { it.copy(path = path, localEventId = null) }
    }

    override suspend fun moveAll(from: String, state: String) {
        items.replaceAll { if (it.state == from) it.copy(state = state) else it }
    }

    override suspend fun size(): Int = items.size

    override suspend fun waitingFor(targetId: String, kind: String, state: String): OutboxItem? =
        items.firstOrNull { it.targetId == targetId && it.kind == kind && it.state == state }

    override suspend fun restate(id: Long, payload: String?, state: String) {
        replace(id) { it.copy(payload = payload, attempts = 0, lastError = null, state = state) }
    }

    override suspend fun killDependents(localEventId: Int, state: String, message: String) {
        items.replaceAll {
            if (it.localEventId == localEventId) it.copy(state = state, lastError = message) else it
        }
    }

    override suspend fun retryLater(id: Long, attempts: Int, message: String) {
        replace(id) { it.copy(attempts = attempts, lastError = message) }
    }

    override suspend fun mark(id: Long, state: String, message: String?) {
        replace(id) { it.copy(state = state, lastError = message) }
    }

    private fun replace(id: Long, transform: (OutboxItem) -> OutboxItem) {
        val index = items.indexOfFirst { it.id == id }

        if (index >= 0) {
            items[index] = transform(items[index])
        }
    }
}

class FakePatchDao : PatchDao {
    val released = mutableListOf<Long>()

    override fun occurrencePatches(): Flow<List<OccurrencePatch>> = flowOf(emptyList())

    override fun seriesPatches(): Flow<List<SeriesPatch>> = flowOf(emptyList())

    override fun pendingEvents(): Flow<List<PendingEvent>> = flowOf(emptyList())

    override suspend fun occurrencePatch(occurrenceId: String): OccurrencePatch? = null

    override suspend fun upsert(patch: OccurrencePatch) = Unit

    override suspend fun upsert(patch: SeriesPatch) = Unit

    override suspend fun upsert(pending: PendingEvent) = Unit

    override suspend fun dropOccurrencePatch(outboxId: Long) = Unit

    override suspend fun dropSeriesPatch(outboxId: Long) = Unit

    override suspend fun dropPendingEvent(outboxId: Long) = Unit

    override suspend fun lowestLocalId(): Int? = null

    override suspend fun pendingEvent(localId: Int): PendingEvent? = null

    override suspend fun release(outboxId: Long) {
        released += outboxId
    }
}

class FakeOccurrenceDao : OccurrenceDao {
    var staleCalls = 0

    val payloads = mutableMapOf<String, String>()

    override fun slice(signature: String): Flow<List<CachedOccurrence>> = flowOf(emptyList())

    override fun meta(signature: String): Flow<QueryMeta?> = flowOf(null)

    override suspend fun sliceSize(signature: String): Int = 0

    override suspend fun metaOnce(signature: String): QueryMeta? = null

    override suspend fun upsert(rows: List<CachedOccurrence>) = Unit

    override suspend fun upsertMeta(meta: QueryMeta) = Unit

    override suspend fun link(slices: List<QuerySlice>) = Unit

    override suspend fun unlink(signature: String) = Unit

    override suspend fun forgetMeta(prefix: String) = Unit

    override suspend fun markEverythingStale() {
        staleCalls++
    }

    override suspend fun dropProtected() = Unit

    override suspend fun payloadOf(id: String): String? = payloads[id]

    override suspend fun restamp(id: String, payload: String) {
        payloads[id] = payload
    }

    override suspend fun pruneOrphans() = Unit
}
