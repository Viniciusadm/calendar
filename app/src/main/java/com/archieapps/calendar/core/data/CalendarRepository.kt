package com.archieapps.calendar.core.data

import android.content.Context
import com.archieapps.calendar.core.net.AccessCode
import com.archieapps.calendar.core.net.ApiResult
import com.archieapps.calendar.core.net.CalendarApi
import com.archieapps.calendar.core.net.Connectivity
import com.archieapps.calendar.core.net.CategoryDto
import com.archieapps.calendar.core.net.EventDto
import com.archieapps.calendar.core.net.OccurrenceDto
import com.archieapps.calendar.core.net.ProjectionDetailDto
import com.archieapps.calendar.core.net.TaskSummaryDto
import com.archieapps.calendar.core.outbox.OutboxDesk
import com.archieapps.calendar.core.outbox.FlushReport
import com.archieapps.calendar.core.outbox.OutboxFlusher
import com.archieapps.calendar.core.outbox.OutboxKind
import com.archieapps.calendar.core.outbox.LOCAL_PREFIX
import com.archieapps.calendar.core.outbox.OutboxLane
import com.archieapps.calendar.core.outbox.OutboxWorker
import com.archieapps.calendar.core.store.Settings
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

sealed interface RefreshOutcome {
    data class Fresh(val received: Int = 0) : RefreshOutcome
    data object Skipped : RefreshOutcome
    data object Offline : RefreshOutcome
    data object Unauthorized : RefreshOutcome
    data class Failed(val message: String, val gated: Boolean = false) : RefreshOutcome
}

data class CachedList(
    val rows: List<CachedRow> = emptyList(),
    val page: Int = 1,
    val lastPage: Int = 1,
    val total: Int = 0,
    val truncated: Boolean = false,
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    val syncedAt: Long? = null,
)

data class TaskQuery(
    val filter: String,
    val query: String? = null,
    val categories: String? = null,
    val priorities: String? = null,
) {
    fun signature(): String = QuerySignature.of(
        QuerySignature.TASKS,
        mapOf(
            "filter" to filter,
            "q" to query,
            "categories" to categories,
            "priorities" to priorities,
        ),
    )

    fun summarySignature(): String = QuerySignature.of(
        QuerySignature.TASK_SUMMARY,
        mapOf("q" to query, "categories" to categories, "priorities" to priorities),
    )
}

data class WindowQuery(
    val start: String,
    val end: String,
    val natures: String? = null,
    val recurringTasks: String? = null,
    val noPriorityTasks: String? = null,
    val route: String = QuerySignature.WINDOW,
) {
    fun signature(): String = QuerySignature.of(
        route,
        mapOf(
            "start" to start,
            "end" to end,
            "natures" to natures,
            "recurringTasks" to recurringTasks,
            "noPriorityTasks" to noPriorityTasks,
        ),
    )
}

data class AgendaQuery(
    val from: String,
    val query: String? = null,
    val categories: String? = null,
    val kinds: String? = null,
    val natures: String? = null,
    val noPriorityTasks: String? = null,
) {
    fun signature(): String = QuerySignature.of(
        QuerySignature.AGENDA,
        mapOf(
            "from" to from,
            "q" to query,
            "categories" to categories,
            "kinds" to kinds,
            "natures" to natures,
            "noPriorityTasks" to noPriorityTasks,
        ),
    )
}

class CalendarRepository(
    private val api: CalendarApi,
    private val db: ChronicleDatabase,
    private val connectivity: Connectivity,
    private val context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val desk = OutboxDesk(db)

    private val flusher =
        OutboxFlusher(api, db.outbox(), db.patches(), db.occurrences()) { connectivity.online }

    fun observeTasks(key: TaskQuery): Flow<CachedList> =
        observe(key.signature()) { pending, today ->
            pending.filter { it.nature == TASK }.filter { entry ->
                when (key.filter) {
                    FILTER_TODAY -> entry.date <= today
                    FILTER_UPCOMING -> entry.date > today
                    else -> false
                }
            }
        }

    fun observeWindow(key: WindowQuery): Flow<CachedList> =
        observe(key.signature()) { pending, _ ->
            pending.filter { it.date >= key.start && it.date <= key.end }
        }

    fun observeAgenda(key: AgendaQuery): Flow<CachedList> =
        observe(key.signature()) { pending, _ -> pending.filter { it.date >= key.from } }

    fun observeTaskSummary(key: TaskQuery): Flow<TaskSummaryDto?> =
        db.documents().one(key.summarySignature()).map { document ->
            document?.let { runCatching { json.decodeFromString<TaskSummaryDto>(it.payload) }.getOrNull() }
        }

    fun observeCategories(): Flow<List<CategoryDto>> =
        db.categories().all().map { rows ->
            rows.mapNotNull { row -> runCatching { json.decodeFromString<CategoryDto>(row.payload) }.getOrNull() }
        }

    fun observeActiveCategories(): Flow<List<CategoryDto>> =
        observeCategories().map { rows -> rows.filter { it.active } }

    fun observeEvent(id: Int): Flow<EventDto?> =
        db.events().one(id).map { cached ->
            cached?.let { runCatching { json.decodeFromString<EventDto>(it.payload) }.getOrNull() }
        }

    fun observeOccurrenceDetail(occurrenceId: String): Flow<ProjectionDetailDto?> =
        db.documents().one(detailKey(occurrenceId)).map { document ->
            document?.let { runCatching { json.decodeFromString<ProjectionDetailDto>(it.payload) }.getOrNull() }
        }

    fun observeOutbox(): Flow<List<OutboxItem>> = db.outbox().all()

    suspend fun refreshTasks(key: TaskQuery, page: Int, force: Boolean): RefreshOutcome {
        val signature = key.signature()

        if (page == 1 && !force && fresh(signature)) {
            return RefreshOutcome.Skipped
        }

        val result = api.tasks(
            filter = key.filter,
            page = page,
            query = key.query,
            categories = key.categories,
            priorities = key.priorities,
        )

        if (result !is ApiResult.Ok) {
            return outcome(result as ApiResult.Failure)
        }

        val info = result.misc?.page
        val meta = QueryMeta(
            signature = signature,
            fetchedAt = System.currentTimeMillis(),
            page = info?.current ?: page,
            lastPage = info?.last ?: page,
            total = info?.total ?: result.value.size,
            truncated = result.misc?.truncated == true,
        )

        store(signature, result.value, meta, replace = page == 1)
        refreshTaskSummary(key)

        return RefreshOutcome.Fresh(result.value.size)
    }

    suspend fun refreshWindow(key: WindowQuery, force: Boolean): RefreshOutcome {
        val signature = key.signature()

        if (!force && fresh(signature)) {
            return RefreshOutcome.Skipped
        }

        val result = api.occurrences(
            start = key.start,
            end = key.end,
            natures = key.natures,
            recurringTasks = key.recurringTasks,
            noPriorityTasks = key.noPriorityTasks,
        )

        if (result !is ApiResult.Ok) {
            return outcome(result as ApiResult.Failure)
        }

        store(
            signature = signature,
            rows = result.value,
            meta = QueryMeta(signature = signature, fetchedAt = System.currentTimeMillis()),
            replace = true,
        )

        return RefreshOutcome.Fresh(result.value.size)
    }

    suspend fun refreshAgenda(key: AgendaQuery, cursor: String?, force: Boolean): RefreshOutcome {
        val signature = key.signature()

        if (cursor == null && !force && fresh(signature)) {
            return RefreshOutcome.Skipped
        }

        val result = api.agenda(
            from = key.from,
            cursor = cursor,
            query = key.query,
            categories = key.categories,
            kinds = key.kinds,
            natures = key.natures,
            noPriorityTasks = key.noPriorityTasks,
        )

        if (result !is ApiResult.Ok) {
            return outcome(result as ApiResult.Failure)
        }

        val meta = QueryMeta(
            signature = signature,
            fetchedAt = System.currentTimeMillis(),
            truncated = result.misc?.truncated == true,
            nextCursor = result.misc?.nextCursor,
            hasMore = result.misc?.hasMore == true,
        )

        store(signature, result.value, meta, replace = cursor == null)

        return RefreshOutcome.Fresh(result.value.size)
    }

    suspend fun refreshCategories(): RefreshOutcome {
        val result = api.categories(includeArchived = true, withCounts = true)

        if (result !is ApiResult.Ok) {
            return outcome(result as ApiResult.Failure)
        }

        db.categories().replace(
            result.value.map { dto ->
                CachedCategory(id = dto.id, position = dto.position, payload = json.encodeToString(dto))
            }
        )

        return RefreshOutcome.Fresh(result.value.size)
    }

    suspend fun refreshEvent(id: Int): RefreshOutcome {
        if (id < 0) {
            return RefreshOutcome.Skipped
        }

        val result = api.event(id)

        if (result !is ApiResult.Ok) {
            return outcome(result as ApiResult.Failure)
        }

        db.events().upsert(
            CachedEvent(
                id = id,
                fetchedAt = System.currentTimeMillis(),
                requiresCode = result.value.requiresCode,
                payload = json.encodeToString(result.value),
            )
        )

        return RefreshOutcome.Fresh(1)
    }

    suspend fun refreshOccurrenceDetail(occurrenceId: String): RefreshOutcome {
        if (occurrenceId.startsWith(LOCAL_PREFIX)) {
            return RefreshOutcome.Skipped
        }

        val result = api.occurrenceDetail(occurrenceId)

        if (result !is ApiResult.Ok) {
            return outcome(result as ApiResult.Failure)
        }

        db.documents().upsert(
            CachedDocument(
                key = detailKey(occurrenceId),
                fetchedAt = System.currentTimeMillis(),
                payload = json.encodeToString(result.value),
            )
        )

        return RefreshOutcome.Fresh(1)
    }

    suspend fun setCompletion(occurrenceId: String, completed: Boolean): FlushReport? =
        send(OutboxLane.Free) { desk.completion(occurrenceId, completed) }

    suspend fun cancelOccurrence(occurrenceId: String): FlushReport? =
        send(OutboxLane.Gated) { desk.cancelOccurrence(occurrenceId) }

    suspend fun resetOccurrence(occurrenceId: String): FlushReport? =
        send(OutboxLane.Gated) { desk.resetOccurrence(occurrenceId) }

    suspend fun createEvent(payload: JsonObject, color: String?): FlushReport? =
        send(OutboxLane.Gated) { desk.createEvent(payload, color) }

    suspend fun updateEvent(eventId: Int, payload: JsonObject, label: String): FlushReport? =
        send(OutboxLane.Gated) { desk.updateEvent(eventId, payload, label) }

    suspend fun deleteEvent(eventId: Int, label: String): FlushReport? =
        send(OutboxLane.Gated) { desk.deleteEvent(eventId, label) }

    suspend fun category(
        kind: OutboxKind,
        method: String,
        path: String,
        payload: JsonObject? = null,
        query: Map<String, String> = emptyMap(),
        label: String,
    ): FlushReport? = send(OutboxLane.Gated) { desk.category(kind, method, path, payload, query, label) }

    suspend fun reorderCategories(orderedIds: List<Int>): FlushReport? {
        orderedIds.forEachIndexed { index, id -> db.categories().reposition(id, index) }

        return category(
            kind = OutboxKind.ReorderCategories,
            method = "POST",
            path = "/api/calendar/categories/reorder",
            payload = buildJsonObject { putJsonArray("orderedIds") { orderedIds.forEach { add(it) } } },
            label = "Reordenar categorias",
        )
    }

    suspend fun flush(lane: OutboxLane): FlushReport {
        val report = flusher.drain(lane)

        if (report.stalled && lane == OutboxLane.Free) {
            kickFree()
        }

        return report
    }

    suspend fun retry(id: Long): FlushReport? {
        val item = db.outbox().one(id) ?: return null

        db.outbox().mark(id, OutboxState.PENDING, null)

        return flush(OutboxKind.of(item.kind)?.lane ?: OutboxLane.Gated)
    }

    suspend fun discard(id: Long) {
        db.patches().release(id)
        db.outbox().delete(id)
        db.occurrences().markEverythingStale()
    }

    suspend fun pendingWrites(): Int = db.outbox().size()

    suspend fun onLocked() {
        db.occurrences().dropProtected()
        db.events().dropProtected()
        db.occurrences().markEverythingStale()
    }

    suspend fun forget() = withContext(Dispatchers.IO) {
        db.clearAllTables()
    }

    private suspend fun send(lane: OutboxLane, enqueue: suspend () -> Boolean): FlushReport? {
        if (!enqueue()) {
            return null
        }

        return flush(lane)
    }

    private fun observe(
        signature: String,
        previews: (List<PendingEvent>, String) -> List<PendingEvent>,
    ): Flow<CachedList> = combine(
        db.occurrences().slice(signature),
        db.occurrences().meta(signature),
        db.patches().occurrencePatches(),
        db.patches().seriesPatches(),
        db.patches().pendingEvents(),
    ) { rows, meta, patches, series, pending ->
        CachedList(
            rows = OccurrenceMerge.apply(
                rows = rows.mapNotNull { it.dto() },
                previews = previews(pending, LocalDate.now().toString()).mapNotNull { it.dto() },
                patches = Patches.of(patches, series),
                unlocked = AccessCode.present,
            ),
            page = meta?.page ?: 1,
            lastPage = meta?.lastPage ?: 1,
            total = meta?.total ?: 0,
            truncated = meta?.truncated == true,
            nextCursor = meta?.nextCursor,
            hasMore = meta?.hasMore == true,
            syncedAt = meta?.fetchedAt,
        )
    }

    private suspend fun store(
        signature: String,
        rows: List<OccurrenceDto>,
        meta: QueryMeta,
        replace: Boolean,
    ) {
        val cached = rows.map { dto ->
            CachedOccurrence(
                id = dto.id,
                eventId = dto.eventId,
                kind = dto.kind,
                nature = dto.nature,
                date = dto.date,
                requiresCode = dto.requiresCode,
                payload = json.encodeToString(dto),
            )
        }

        if (replace) {
            db.occurrences().replace(signature, cached, meta)
        } else {
            db.occurrences().append(signature, cached, meta)
        }
    }

    private suspend fun refreshTaskSummary(key: TaskQuery) {
        val result = api.taskSummary(
            query = key.query,
            categories = key.categories,
            priorities = key.priorities,
        )

        if (result is ApiResult.Ok) {
            db.documents().upsert(
                CachedDocument(
                    key = key.summarySignature(),
                    fetchedAt = System.currentTimeMillis(),
                    payload = json.encodeToString(result.value),
                )
            )
        }
    }

    private suspend fun fresh(signature: String): Boolean {
        val meta = db.occurrences().metaOnce(signature) ?: return false

        return !meta.stale && System.currentTimeMillis() - meta.fetchedAt < FRESH_FOR_MS
    }

    private fun outcome(failure: ApiResult.Failure): RefreshOutcome = when {
        failure.offline -> RefreshOutcome.Offline
        failure.unauthorized -> RefreshOutcome.Unauthorized
        else -> RefreshOutcome.Failed(failure.message, failure.gated)
    }

    private fun kickFree() {
        OutboxWorker.kick(context)
    }

    private fun detailKey(occurrenceId: String): String = "occurrence-detail:$occurrenceId"

    private fun CachedOccurrence.dto(): OccurrenceDto? =
        runCatching { json.decodeFromString<OccurrenceDto>(payload) }.getOrNull()

    private fun PendingEvent.dto(): OccurrenceDto? =
        runCatching { json.decodeFromString<OccurrenceDto>(preview) }.getOrNull()

    companion object {
        const val FILTER_TODAY = "today"
        const val FILTER_UPCOMING = "upcoming"
        const val TASK = "task"

        private const val FRESH_FOR_MS = 60_000L

        fun of(context: Context): CalendarRepository = CalendarRepository(
            api = CalendarApi(Settings(context)),
            db = ChronicleDatabase.get(context),
            connectivity = Connectivity(context),
            context = context.applicationContext,
        )
    }
}
