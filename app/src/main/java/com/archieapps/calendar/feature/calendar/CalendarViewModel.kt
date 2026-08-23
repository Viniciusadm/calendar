package com.archieapps.calendar.feature.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.calendar.core.data.CachedList
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.data.QuerySignature
import com.archieapps.calendar.core.data.RefreshOutcome
import com.archieapps.calendar.core.data.WindowQuery
import com.archieapps.calendar.core.net.AccessCode
import com.archieapps.calendar.core.net.ApiResult
import com.archieapps.calendar.core.net.CalendarApi
import com.archieapps.calendar.core.net.CategoryDto
import com.archieapps.calendar.core.net.ProjectionDetailDto
import com.archieapps.calendar.core.outbox.FlushReport
import com.archieapps.calendar.core.outbox.OutboxLane
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CalendarState(
    val month: YearMonth = YearMonth.now(),
    val selected: LocalDate = LocalDate.now(),
    val months: Map<YearMonth, Map<LocalDate, List<CalendarEntry>>> = emptyMap(),
    val categories: List<CategoryDto> = emptyList(),
    val loading: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val draft: EventDraft? = null,
    val focused: CalendarEntry? = null,
    val focusedDetail: DetailState = DetailState.Absent,
    val writeTick: Int = 0,
    val unauthorized: Boolean = false,
    val unlocked: Boolean = false,
    val unlocking: Boolean = false,
    val unlockError: String? = null,
    val askCode: Boolean = false,
    val expandRecurringTasks: Boolean = false,
    val dayFill: Map<LocalDate, List<CalendarEntry>> = emptyMap(),
    val offline: Boolean = false,
    val syncedAt: Long? = null,
    val queued: Int = 0,
) {
    fun entriesFor(month: YearMonth): Map<LocalDate, List<CalendarEntry>> = months[month].orEmpty()

    val selectedEntries: List<CalendarEntry>
        get() {
            val grid = entriesFor(month)[selected].orEmpty()
            val extra = dayFill[selected].orEmpty()

            if (extra.isEmpty()) {
                return grid
            }

            val known = grid.mapTo(mutableSetOf()) { it.id }

            return (grid + extra.filterNot { known.contains(it.id) })
                .sortedWith(compareBy({ it.allDay.not() }, { it.clock ?: "" }, { it.title }))
        }
}

fun LocalDate.carriedInto(month: YearMonth): LocalDate {
    val today = LocalDate.now()

    if (month == YearMonth.from(today)) return today

    return month.atDay(dayOfMonth.coerceAtMost(month.lengthOfMonth()))
}

fun YearMonth.gridStart(): LocalDate =
    atDay(1).with(TemporalAdjusters.previousOrSame(WeekStart.firstDay))

fun YearMonth.gridDays(): List<LocalDate> {
    val start = gridStart()

    return (0 until 42).map { start.plusDays(it.toLong()) }
}

class CalendarViewModel(
    private val repository: CalendarRepository,
    private val api: CalendarApi,
) : ViewModel() {
    private val _state = MutableStateFlow(CalendarState())
    val state: StateFlow<CalendarState> = _state.asStateFlow()

    private val anchor = MutableStateFlow(AnchorKey(YearMonth.now(), expanded = false))

    private val selection = MutableStateFlow(LocalDate.now())

    private var loadJob: Job? = null

    private var detailJob: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private val grid = anchor.flatMapLatest { key ->
        val span = (-PREFETCH_RADIUS..PREFETCH_RADIUS).map { key.month.plusMonths(it.toLong()) }

        combine(
            span.map { month ->
                repository.observeWindow(windowOf(month, key.expanded)).map { month to it }
            }
        ) { pages -> pages.toList() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val fill = selection.flatMapLatest { date ->
        repository.observeWindow(dayWindowOf(date)).map { list -> date to list }
    }

    init {
        _state.update { it.copy(unlocked = AccessCode.present) }

        viewModelScope.launch { grid.collect { pages -> paint(pages) } }
        viewModelScope.launch { fill.collect { (date, list) -> paintFill(date, list) } }
        viewModelScope.launch {
            repository.observeActiveCategories().collect { rows -> _state.update { it.copy(categories = rows) } }
        }
        viewModelScope.launch {
            repository.observeOutbox().collect { items -> _state.update { it.copy(queued = items.size) } }
        }

        ensure(_state.value.month, settle = false)
        refreshCategories()
    }

    fun askForCode() = _state.update { it.copy(askCode = true, unlockError = null) }

    fun dismissCodePrompt() = _state.update { it.copy(askCode = false, unlockError = null) }

    fun submitCode(code: String) {
        _state.update { it.copy(unlocking = true, unlockError = null) }

        viewModelScope.launch {
            when (val result = api.validateCode(code)) {
                is ApiResult.Ok -> {
                    AccessCode.remember(code)
                    _state.update { it.copy(unlocking = false, unlocked = true, askCode = false) }

                    val report = repository.flush(OutboxLane.Gated)

                    if (report.touched) {
                        _state.update { it.copy(writeTick = it.writeTick + 1) }
                    }

                    ensure(_state.value.month, force = true, settle = false)
                }

                is ApiResult.Failure ->
                    _state.update { it.copy(unlocking = false, unlockError = result.message) }
            }
        }
    }

    fun lock() {
        AccessCode.forget()
        _state.update { it.copy(unlocked = false, unlockError = null) }

        viewModelScope.launch {
            repository.onLocked()
            ensure(_state.value.month, force = true, settle = false)
        }
    }

    fun select(date: LocalDate) {
        _state.update { it.copy(selected = date) }
        fillDay(date)
    }

    fun setExpandRecurringTasks(expand: Boolean) {
        if (_state.value.expandRecurringTasks == expand) {
            return
        }

        _state.update { it.copy(expandRecurringTasks = expand, dayFill = emptyMap()) }
        anchor.value = anchor.value.copy(expanded = expand)
        ensure(_state.value.month, force = true, settle = false)
    }

    fun showMonth(month: YearMonth) = goTo(month, settle = true)

    fun jumpTo(month: YearMonth) = goTo(month, settle = false)

    private fun goTo(month: YearMonth, settle: Boolean) {
        val target = CalendarBounds.clamp(month)

        if (_state.value.month == target) return

        _state.update { it.copy(month = target, selected = it.selected.carriedInto(target)) }
        ensure(target, settle = settle)
    }

    fun today() {
        val now = LocalDate.now()

        _state.update { it.copy(selected = now, month = YearMonth.from(now)) }
        ensure(YearMonth.from(now), settle = false)
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun reload() = ensure(_state.value.month, force = true, settle = false)

    private fun ensure(month: YearMonth, force: Boolean = false, settle: Boolean = true) {
        anchor.value = anchor.value.copy(month = month)
        selection.value = _state.value.selected

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (settle) delay(SETTLE_MS)

            val expanded = _state.value.expandRecurringTasks

            if (!refresh(month, expanded, force, visible = true)) return@launch

            (1..PREFETCH_RADIUS).forEach { step ->
                refresh(month.plusMonths(step.toLong()), expanded, force, visible = false)
                refresh(month.minusMonths(step.toLong()), expanded, force, visible = false)
            }

            fillDay(_state.value.selected)
        }
    }

    private suspend fun refresh(
        month: YearMonth,
        expanded: Boolean,
        force: Boolean,
        visible: Boolean,
    ): Boolean {
        if (!CalendarBounds.has(month)) return true

        if (visible) {
            _state.update { it.copy(loading = it.months[month].isNullOrEmpty(), error = null) }
        }

        val outcome = repository.refreshWindow(windowOf(month, expanded), force = force)

        if (!visible) return outcome !is RefreshOutcome.Unauthorized

        _state.update { current ->
            current.copy(
                loading = false,
                offline = outcome is RefreshOutcome.Offline,
                error = when {
                    current.months[month].isNullOrEmpty() && outcome is RefreshOutcome.Offline ->
                        "Sem conexão com o servidor."

                    current.months[month].isNullOrEmpty() && outcome is RefreshOutcome.Failed ->
                        outcome.message

                    else -> null
                },
                unauthorized = current.unauthorized || outcome is RefreshOutcome.Unauthorized,
            )
        }

        return outcome !is RefreshOutcome.Unauthorized
    }

    private fun fillDay(date: LocalDate) {
        val snapshot = _state.value

        selection.value = date

        if (snapshot.expandRecurringTasks || date == LocalDate.now()) {
            return
        }

        viewModelScope.launch {
            delay(DAY_SETTLE_MS)
            repository.refreshWindow(dayWindowOf(date), force = false)
        }
    }

    fun refreshCategories() {
        viewModelScope.launch { repository.refreshCategories() }
    }

    fun focus(entry: CalendarEntry?) {
        detailJob?.cancel()

        if (entry == null) {
            _state.update { it.copy(focused = null, focusedDetail = DetailState.Absent) }

            return
        }

        _state.update { it.copy(focused = entry, focusedDetail = DetailState.Loading) }

        detailJob = viewModelScope.launch { watch(entry) }
    }

    private suspend fun watch(entry: CalendarEntry) {
        val eventId = entry.eventId

        if (eventId == null) {
            repository.refreshOccurrenceDetail(entry.id)

            repository.observeOccurrenceDetail(entry.id).collect { detail ->
                if (_state.value.focused?.id != entry.id) return@collect

                _state.update { it.copy(focusedDetail = detail.state(entry.date)) }
            }

            return
        }

        repository.refreshEvent(eventId)

        repository.observeEvent(eventId).collect { event ->
            if (_state.value.focused?.id != entry.id) return@collect

            _state.update {
                it.copy(focusedDetail = event?.let { dto -> DetailState.Ready(dto.toDetail()) } ?: DetailState.Absent)
            }
        }
    }

    fun newEvent() {
        openDraft(isTask = false)
    }

    fun newTask() {
        openDraft(isTask = true)
    }

    private fun openDraft(isTask: Boolean) {
        val snapshot = _state.value
        val fallback = snapshot.categories.firstOrNull { it.isDefault }?.id
        val anchorDay = if (isTask) LocalDate.now() else snapshot.selected

        _state.update {
            it.copy(
                draft = EventDraft.forDay(anchorDay, fallback).copy(isTask = isTask),
                focused = null,
                focusedDetail = DetailState.Absent,
            )
        }
    }

    fun editFocused() {
        val entry = _state.value.focused ?: return
        val eventId = entry.eventId ?: return

        _state.update { it.copy(focused = null, focusedDetail = DetailState.Absent, saving = true) }

        viewModelScope.launch {
            repository.refreshEvent(eventId)

            val event = repository.observeEvent(eventId).first()

            _state.update { current ->
                event
                    ?.let { current.copy(draft = EventDraft.from(it), saving = false) }
                    ?: current.copy(saving = false, error = "Não foi possível abrir esta linha offline.")
            }
        }
    }

    fun updateDraft(transform: (EventDraft) -> EventDraft) {
        _state.update { current -> current.draft?.let { current.copy(draft = transform(it)) } ?: current }
    }

    fun closeDraft() = _state.update { it.copy(draft = null) }

    fun saveDraft() {
        val draft = _state.value.draft ?: return
        if (!draft.canSave) return

        _state.update { it.copy(saving = true, error = null) }

        viewModelScope.launch {
            val payload = draft.toPayload()
            val label = labelFor(draft)
            val eventId = draft.eventId

            val report = if (eventId == null) {
                repository.createEvent(payload, colorOf(draft))
            } else {
                repository.updateEvent(eventId, payload, label)
            }

            finish(report, label) {
                _state.update {
                    it.copy(draft = null, selected = draft.date, month = YearMonth.from(draft.date))
                }
            }
        }
    }

    fun toggleCompletion(entry: CalendarEntry) {
        if (!entry.togglable()) return

        viewModelScope.launch {
            finish(
                repository.setCompletion(entry.id, !entry.completed),
                if (entry.completed) "Reaberto." else "Concluído.",
            )
        }
    }

    fun cancelFocusedOccurrence() {
        val entry = _state.value.focused ?: return

        _state.update { it.copy(saving = true, focused = null, focusedDetail = DetailState.Absent) }

        viewModelScope.launch {
            finish(repository.cancelOccurrence(entry.id), "Ocorrência removida.")
        }
    }

    fun deleteFocusedSeries() {
        val entry = _state.value.focused ?: return
        val eventId = entry.eventId ?: return

        _state.update { it.copy(saving = true, focused = null, focusedDetail = DetailState.Absent) }

        viewModelScope.launch {
            finish(repository.deleteEvent(eventId, "Remover \"${entry.title}\""), "Evento removido.")
        }
    }

    private fun finish(report: FlushReport?, success: String, onOk: () -> Unit = {}) {
        if (report == null) {
            _state.update { it.copy(saving = false) }

            return
        }

        onOk()

        _state.update {
            it.copy(
                saving = false,
                notice = success,
                writeTick = it.writeTick + 1,
                askCode = it.askCode || report.needsCode,
                unauthorized = it.unauthorized || report.sessionLost,
            )
        }

        ensure(_state.value.month, force = true, settle = false)
    }

    private fun labelFor(draft: EventDraft): String = when {
        draft.isTask && draft.isEditing -> "Tarefa atualizada."
        draft.isTask -> "Tarefa criada."
        draft.isEditing -> "Evento atualizado."
        else -> "Evento criado."
    }

    private fun colorOf(draft: EventDraft): String? =
        _state.value.categories.firstOrNull { it.id == draft.categoryId }?.let { it.colorToken ?: it.color }

    private fun paint(pages: List<Pair<YearMonth, CachedList>>) {
        _state.update { current ->
            val cache = current.months.toMutableMap()

            pages.forEach { (month, list) ->
                val byDate = list.rows
                    .map { row -> row.dto.toEntry().copy(pending = row.pending) }
                    .groupBy { entry -> entry.date }

                cache[month] = month.gridDays()
                    .mapNotNull { day -> byDate[day]?.let { day to it } }
                    .toMap()
            }

            current.copy(
                months = cache,
                syncedAt = pages.firstOrNull { it.first == current.month }?.second?.syncedAt ?: current.syncedAt,
                error = if (cache[current.month].isNullOrEmpty()) current.error else null,
            )
        }
    }

    private fun paintFill(date: LocalDate, list: CachedList) {
        val recurring = list.rows
            .filter { it.dto.recurring && it.dto.nature == TASK_NATURE }
            .map { row -> row.dto.toEntry().copy(pending = row.pending) }

        _state.update { it.copy(dayFill = it.dayFill + (date to recurring)) }
    }

    private fun windowOf(month: YearMonth, expanded: Boolean): WindowQuery {
        val start = month.gridStart()

        return WindowQuery(
            start = start.toString(),
            end = start.plusDays(41).toString(),
            recurringTasks = if (expanded) null else IDLE_TODAY,
            noPriorityTasks = IDLE_TODAY,
        )
    }

    private fun dayWindowOf(date: LocalDate): WindowQuery = WindowQuery(
        start = date.toString(),
        end = date.toString(),
        natures = TASK_NATURE,
        recurringTasks = "window",
        noPriorityTasks = IDLE_TODAY,
        route = QuerySignature.DAY_FILL,
    )

    private fun ProjectionDetailDto?.state(date: LocalDate): DetailState =
        this?.let { DetailState.Ready(it.toDetail(date)) } ?: DetailState.Absent

    private data class AnchorKey(val month: YearMonth, val expanded: Boolean)
}

private const val IDLE_TODAY = "today"

private const val TASK_NATURE = "task"

private const val DAY_SETTLE_MS = 220L

private const val PREFETCH_RADIUS = 2

private const val SETTLE_MS = 250L
