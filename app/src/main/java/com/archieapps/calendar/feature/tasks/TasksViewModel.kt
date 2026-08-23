package com.archieapps.calendar.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.calendar.core.data.CachedList
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.data.RefreshOutcome
import com.archieapps.calendar.core.data.TaskQuery
import com.archieapps.calendar.core.net.TaskSummaryDto
import com.archieapps.calendar.core.outbox.FlushReport
import com.archieapps.calendar.feature.calendar.CalendarEntry
import com.archieapps.calendar.feature.calendar.EventDraft
import com.archieapps.calendar.feature.calendar.togglable
import com.archieapps.calendar.feature.calendar.toEntry
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TasksViewModel(
    private val repository: CalendarRepository,
    initialFilter: TaskFilter = TaskFilter.Today,
) : ViewModel() {
    private val _state = MutableStateFlow(TaskListState(filter = initialFilter))
    val state: StateFlow<TaskListState> = _state.asStateFlow()

    private var pageJob: Job? = null
    private var typeJob: Job? = null
    private var generation = 0

    @OptIn(ExperimentalCoroutinesApi::class)
    private val feed = _state
        .map { it.key() }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            combine(repository.observeTasks(key), repository.observeTaskSummary(key)) { list, summary ->
                list to summary
            }
        }

    init {
        viewModelScope.launch {
            feed.collect { (list, summary) -> paint(list, summary) }
        }
    }

    fun enter() {
        reload(settle = false, force = false)
    }

    fun markStale() {
        _state.update { it.copy(stale = true) }
    }

    fun reloadIfStale() {
        if (_state.value.stale) {
            reload(settle = false, force = true)
        }
    }

    fun setFilter(filter: TaskFilter) {
        if (_state.value.filter == filter) {
            return
        }

        _state.update { it.copy(filter = filter, error = null, tailError = null, resetTick = it.resetTick + 1) }
        reload(settle = false, force = false)
    }

    fun onQuery(text: String) {
        _state.update { it.copy(draftQuery = text) }

        typeJob?.cancel()
        typeJob = viewModelScope.launch {
            delay(searchSettleMs)
            commitQuery(text)
        }
    }

    fun submitQuery() {
        typeJob?.cancel()
        commitQuery(_state.value.draftQuery)
    }

    fun toggleCategory(id: Int) {
        _state.update { current ->
            val next = if (current.categoryIds.contains(id)) {
                current.categoryIds - id
            } else {
                current.categoryIds + id
            }

            current.copy(categoryIds = next)
        }

        reload(settle = true, force = false)
    }

    fun togglePriority(slug: String) {
        _state.update { current ->
            val next = if (current.priorities.contains(slug)) {
                current.priorities - slug
            } else {
                current.priorities + slug
            }

            current.copy(priorities = next)
        }

        reload(settle = true, force = false)
    }

    fun clearFilters() {
        typeJob?.cancel()
        _state.update {
            it.copy(draftQuery = "", query = "", categoryIds = emptySet(), priorities = emptySet())
        }
        reload(settle = false, force = false)
    }

    fun openFilters() {
        _state.update { it.copy(filtersOpen = true) }
    }

    fun closeFilters() {
        _state.update { it.copy(filtersOpen = false) }
    }

    fun loadMore() {
        if (!_state.value.canLoadMore || pageJob?.isActive == true) {
            return
        }

        fetch(page = _state.value.page + 1, force = true, settle = false)
    }

    fun retry() {
        reload(settle = false, force = true)
    }

    fun retryTail() {
        _state.update { it.copy(tailError = null) }
        loadMore()
    }

    fun reload(settle: Boolean) {
        reload(settle = settle, force = true)
    }

    fun toggleCompletion(entry: CalendarEntry) {
        if (!entry.togglable()) {
            return
        }

        val target = !entry.completed

        viewModelScope.launch {
            val report = repository.setCompletion(entry.id, target)

            announce(
                report = report,
                notice = if (target) "Concluída." else "Reaberta.",
                undo = TaskUndo(entry.id, UndoKind.Completion, !target, entry.title),
            )
        }
    }

    fun cancelOccurrence(entry: CalendarEntry) {
        if (!entry.recurring) {
            return
        }

        viewModelScope.launch {
            val report = repository.cancelOccurrence(entry.id)

            announce(
                report = report,
                notice = "Ocorrência cancelada.",
                undo = TaskUndo(entry.id, UndoKind.Cancellation, false, entry.title),
            )
        }
    }

    fun deleteSeries(entry: CalendarEntry) {
        val eventId = entry.eventId ?: return

        viewModelScope.launch {
            val report = repository.deleteEvent(eventId, "Remover tarefa \"${entry.title}\"")

            announce(report = report, notice = "Tarefa removida.", undo = null)
        }
    }

    fun quickAdd(title: String) {
        val trimmed = title.trim()

        if (trimmed.isEmpty()) {
            return
        }

        val payload = EventDraft(
            title = trimmed,
            date = LocalDate.now(),
            allDay = true,
            isTask = true,
        ).toPayload()

        viewModelScope.launch {
            val report = repository.createEvent(payload, color = null)

            announce(report = report, notice = "Tarefa criada.", undo = null)
        }
    }

    fun undo() {
        val pending = _state.value.undo ?: return

        _state.update { it.copy(undo = null) }

        viewModelScope.launch {
            val report = when (pending.kind) {
                UndoKind.Completion -> repository.setCompletion(pending.occurrenceId, pending.completed)
                UndoKind.Cancellation -> repository.resetOccurrence(pending.occurrenceId)
            }

            announce(report = report, notice = "Desfeito.", undo = null)
        }
    }

    fun dismissNotice() {
        _state.update { it.copy(notice = null, undo = null) }
    }

    fun codePrompted() {
        _state.update { it.copy(needsCode = false) }
    }

    private fun commitQuery(text: String) {
        val trimmed = text.trim()

        if (_state.value.query == trimmed) {
            return
        }

        _state.update { it.copy(query = trimmed, error = null, tailError = null) }
        reload(settle = false, force = false)
    }

    private fun paint(list: CachedList, summary: TaskSummaryDto?) {
        _state.update { current ->
            current.copy(
                rows = list.rows.map { row -> row.dto.toEntry().copy(pending = row.pending) },
                page = list.page,
                lastPage = list.lastPage,
                total = list.total,
                truncated = list.truncated,
                summary = summary ?: current.summary,
                syncedAt = list.syncedAt,
                error = if (list.rows.isNotEmpty()) null else current.error,
            )
        }
    }

    private fun announce(report: FlushReport?, notice: String, undo: TaskUndo?) {
        if (report == null) {
            return
        }

        _state.update {
            it.copy(
                notice = notice,
                noticeTick = it.noticeTick + 1,
                undo = undo,
                needsCode = it.needsCode || report.needsCode,
                unauthorized = it.unauthorized || report.sessionLost,
                stale = true,
            )
        }

        reloadIfStale()
    }

    private fun reload(settle: Boolean, force: Boolean) {
        generation++
        fetch(page = 1, force = force, settle = settle)
    }

    private fun fetch(page: Int, force: Boolean, settle: Boolean) {
        val token = generation
        val fresh = page == 1

        _state.update {
            if (fresh) {
                it.copy(loading = it.rows.isEmpty(), error = null, tailError = null)
            } else {
                it.copy(appending = true, tailError = null)
            }
        }

        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            if (settle) {
                delay(filterSettleMs)
            }

            val outcome = repository.refreshTasks(_state.value.key(), page = page, force = force)

            if (token != generation) {
                return@launch
            }

            _state.update { current ->
                current.copy(
                    loading = false,
                    appending = false,
                    loadedOn = if (outcome is RefreshOutcome.Fresh) LocalDate.now() else current.loadedOn,
                    stale = outcome !is RefreshOutcome.Fresh && current.stale,
                    offline = outcome is RefreshOutcome.Offline,
                    error = errorFor(outcome, current, fresh),
                    tailError = if (fresh) null else tailErrorFor(outcome),
                    unauthorized = current.unauthorized || outcome is RefreshOutcome.Unauthorized,
                    needsCode = current.needsCode || (outcome as? RefreshOutcome.Failed)?.gated == true,
                )
            }
        }
    }

    private fun errorFor(outcome: RefreshOutcome, current: TaskListState, fresh: Boolean): String? {
        if (!fresh || current.rows.isNotEmpty()) {
            return null
        }

        return when (outcome) {
            is RefreshOutcome.Offline -> "Sem conexão com o servidor."
            is RefreshOutcome.Failed -> outcome.message
            else -> null
        }
    }

    private fun tailErrorFor(outcome: RefreshOutcome): String? = when (outcome) {
        is RefreshOutcome.Offline -> "Sem conexão com o servidor."
        is RefreshOutcome.Failed -> outcome.message
        else -> null
    }
}

private fun TaskListState.key(): TaskQuery = TaskQuery(
    filter = filter.value,
    query = query.ifBlank { null },
    categories = categoriesParam,
    priorities = prioritiesParam,
)

private const val searchSettleMs = 320L

private const val filterSettleMs = 250L
