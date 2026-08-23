package com.archieapps.calendar.feature.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.calendar.core.data.AgendaQuery
import com.archieapps.calendar.core.data.CachedList
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.data.RefreshOutcome
import com.archieapps.calendar.feature.calendar.toEntry
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AgendaViewModel(private val repository: CalendarRepository) : ViewModel() {
    private val _state = MutableStateFlow(AgendaState())
    val state: StateFlow<AgendaState> = _state.asStateFlow()

    private var pageJob: Job? = null
    private var typeJob: Job? = null
    private var generation = 0

    @OptIn(ExperimentalCoroutinesApi::class)
    private val feed = _state
        .map { it.filters.key() }
        .distinctUntilChanged()
        .flatMapLatest { key -> repository.observeAgenda(key) }

    init {
        viewModelScope.launch { feed.collect { list -> paint(list) } }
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

    fun onQuery(text: String) {
        _state.update { it.copy(draftQuery = text) }

        typeJob?.cancel()
        typeJob = viewModelScope.launch {
            delay(searchSettleMs)
            change(settle = false) { it.copy(query = text.trim()) }
        }
    }

    fun submitQuery() {
        typeJob?.cancel()
        change(settle = false) { it.copy(query = _state.value.draftQuery.trim()) }
    }

    fun setFrom(date: LocalDate) {
        change(settle = true) { it.copy(from = date) }
    }

    fun anchorToday() {
        setFrom(LocalDate.now())
    }

    fun toggleCategory(id: Int) {
        change(settle = true) { filters ->
            filters.copy(
                categoryIds = if (filters.categoryIds.contains(id)) {
                    filters.categoryIds - id
                } else {
                    filters.categoryIds + id
                },
            )
        }
    }

    fun toggleKind(value: String) {
        change(settle = true) { filters ->
            val next = toggled(filters.kinds, value) ?: return@change filters

            filters.copy(kinds = next)
        }
    }

    fun toggleNature(value: String) {
        change(settle = true) { filters ->
            val next = toggled(filters.natures, value) ?: return@change filters

            filters.copy(natures = next)
        }
    }

    fun clearFilters() {
        typeJob?.cancel()
        _state.update { it.copy(draftQuery = "") }
        change(settle = false) { AgendaFilters() }
    }

    fun openFilters() {
        _state.update { it.copy(filtersOpen = true) }
    }

    fun closeFilters() {
        _state.update { it.copy(filtersOpen = false) }
    }

    fun openMonthPicker() {
        _state.update { it.copy(filtersOpen = false, monthPickerOpen = true) }
    }

    fun closeMonthPicker() {
        _state.update { it.copy(monthPickerOpen = false) }
    }

    fun loadMore() {
        if (!_state.value.canLoadMore || pageJob?.isActive == true) {
            return
        }

        fetch(cursor = _state.value.cursor, settle = false, force = true)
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

    fun dismissNotice() {
        _state.update { it.copy(notice = null) }
    }

    private fun reload(settle: Boolean, force: Boolean) {
        generation++
        _state.update { it.copy(pages = 0) }
        fetch(cursor = null, settle = settle, force = force)
    }

    private fun change(settle: Boolean, transform: (AgendaFilters) -> AgendaFilters) {
        val current = _state.value.filters
        val next = transform(current)

        if (next == current) {
            return
        }

        _state.update {
            it.copy(filters = next, error = null, tailError = null, resetTick = it.resetTick + 1)
        }
        reload(settle = settle, force = false)
    }

    private fun toggled(current: Set<String>, value: String): Set<String>? {
        if (!current.contains(value)) {
            return current + value
        }

        if (current.size == 1) {
            return null
        }

        return current - value
    }

    private fun paint(list: CachedList) {
        _state.update { current ->
            current.copy(
                days = groupEntries(
                    list.rows.map { row -> row.dto.toEntry().copy(pending = row.pending) },
                    LocalDate.now(),
                ),
                seen = list.rows.mapTo(mutableSetOf()) { it.dto.id },
                cursor = list.nextCursor,
                hasMore = list.hasMore && !agendaExhausted(
                    pages = current.pages,
                    nextCursor = list.nextCursor,
                    previousCursor = null,
                    received = list.rows.size,
                ),
                syncedAt = list.syncedAt,
                error = if (list.rows.isNotEmpty()) null else current.error,
            )
        }
    }

    private fun fetch(cursor: String?, settle: Boolean, force: Boolean) {
        val token = generation
        val fresh = cursor == null

        _state.update {
            if (fresh) {
                it.copy(loading = it.days.isEmpty(), appending = false, error = null, tailError = null)
            } else {
                it.copy(appending = true, tailError = null)
            }
        }

        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            if (settle) {
                delay(filterSettleMs)
            }

            val previous = _state.value.cursor
            val outcome = repository.refreshAgenda(_state.value.filters.key(), cursor = cursor, force = force)

            if (token != generation) {
                return@launch
            }

            _state.update { current ->
                val received = (outcome as? RefreshOutcome.Fresh)?.received ?: 0
                val pages = if (outcome is RefreshOutcome.Fresh) current.pages + 1 else current.pages

                current.copy(
                    loading = false,
                    appending = false,
                    pages = pages,
                    hasMore = current.hasMore && !agendaExhausted(pages, current.cursor, previous, received),
                    loadedOn = if (outcome is RefreshOutcome.Fresh) LocalDate.now() else current.loadedOn,
                    stale = outcome !is RefreshOutcome.Fresh && current.stale,
                    offline = outcome is RefreshOutcome.Offline,
                    error = errorFor(outcome, current, fresh),
                    tailError = if (fresh) null else tailErrorFor(outcome),
                    unauthorized = current.unauthorized || outcome is RefreshOutcome.Unauthorized,
                )
            }
        }
    }

    private fun errorFor(outcome: RefreshOutcome, current: AgendaState, fresh: Boolean): String? {
        if (!fresh || current.days.isNotEmpty()) {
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

private fun AgendaFilters.key(): AgendaQuery = AgendaQuery(
    from = from.toString(),
    query = queryParam,
    categories = categoriesParam,
    kinds = kindsParam,
    natures = naturesParam,
    noPriorityTasks = IDLE_NEVER,
)

private const val searchSettleMs = 320L

private const val filterSettleMs = 250L

private const val IDLE_NEVER = "never"
