package com.archieapps.calendar.feature.tasks

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.archieapps.calendar.core.net.TaskSummaryDto
import com.archieapps.calendar.design.EntryMeta
import com.archieapps.calendar.design.Eyebrow
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.MonthTitle
import com.archieapps.calendar.design.SheetTitle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.Stroke
import com.archieapps.calendar.design.components.CircleButton
import com.archieapps.calendar.design.components.OfflineNote
import com.archieapps.calendar.design.TokenSuccess
import com.archieapps.calendar.design.components.SearchField
import com.archieapps.calendar.design.components.TextAction
import com.archieapps.calendar.feature.calendar.CalendarEntry
import com.archieapps.calendar.feature.calendar.TaskAction
import com.composables.icons.lucide.ListFilter
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X
import java.time.LocalDate

private const val prefetchRows = 4

@Composable
fun TasksScreen(
    state: TaskListState,
    onFilter: (TaskFilter) -> Unit,
    onQuery: (String) -> Unit,
    onSubmitQuery: () -> Unit,
    onClearFilters: () -> Unit,
    onOpenFilters: () -> Unit,
    onQuickAdd: (String) -> Unit,
    onDetailedAdd: () -> Unit,
    onOpen: (CalendarEntry) -> Unit,
    onToggle: (CalendarEntry) -> Unit,
    onActionFailed: (TaskAction) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onRetryTail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalChronicle.current
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val today = LocalDate.now()

    var searching by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }

    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1

            info.totalItemsCount > 0 && last >= info.totalItemsCount - 1 - prefetchRows
        }.collect { near -> if (near) onLoadMore() }
    }

    LaunchedEffect(state.resetTick) {
        if (state.resetTick > 0) listState.scrollToItem(0)
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = Space.lg)) {
            Spacer(Modifier.height(Space.xl))

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Tarefas", style = MonthTitle, color = colors.ink)

                Spacer(Modifier.weight(1f))

                CircleButton(
                    icon = if (searching) Lucide.X else Lucide.Search,
                    label = if (searching) "Fechar busca" else "Buscar tarefa",
                    onClick = {
                        searching = !searching

                        if (!searching && state.query.isNotBlank()) onQuery("")
                    },
                    diameter = 40,
                )

                Spacer(Modifier.width(Space.sm))

                CircleButton(
                    icon = Lucide.ListFilter,
                    label = if (state.activeFilterCount > 0) "Filtros ativos" else "Filtros",
                    onClick = onOpenFilters,
                    diameter = 40,
                    tint = if (state.activeFilterCount > 0) colors.brand else null,
                )
            }

            Spacer(Modifier.height(Space.sm))

            DayProgress(state.summary)

            Text(
                text = summaryLine(state.summary),
                style = EntryMeta,
                color = colors.slate,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )

            if (searching) {
                Spacer(Modifier.height(Space.lg))

                SearchField(
                    value = state.draftQuery,
                    onValueChange = onQuery,
                    placeholder = "Buscar tarefa",
                    onSearch = onSubmitQuery,
                )
            }

            Spacer(Modifier.height(Space.lg))

            FilterTabs(selected = state.filter, countOf = state::countOf, onFilter = onFilter)

            Spacer(Modifier.height(Space.md))
        }

        if (state.loading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(Stroke.hairline),
                color = colors.brand,
                trackColor = colors.hairline,
            )
        } else {
            Spacer(Modifier.height(Stroke.hairline))
        }

        OfflineNote(
            visible = state.offline && state.rows.isNotEmpty(),
            syncedAt = state.syncedAt,
            horizontal = Space.lg,
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = Space.lg,
                end = Space.lg,
                top = Space.xs,
                bottom = Space.sm,
            ),
        ) {
            item(key = "quickAdd", contentType = "quickAdd") {
                QuickAdd(
                    draft = draft,
                    expanded = adding,
                    onExpand = { adding = true },
                    onDraft = { draft = it },
                    onSubmit = {
                        if (draft.isNotBlank()) {
                            onQuickAdd(draft)
                            draft = ""
                            adding = false
                            focus.clearFocus()
                        }
                    },
                    onDetailed = {
                        adding = false
                        focus.clearFocus()
                        onDetailedAdd()
                    },
                )
            }

            state.error?.let { message ->
                item(key = "error", contentType = "error") {
                    Column(Modifier.padding(top = Space.lg)) {
                        Text(message, style = EntryMeta, color = colors.ink)
                        TextAction("Tentar de novo", onRetry, colors.brand, style = Eyebrow)
                    }
                }
            }

            if (state.empty && !adding) {
                item(key = "empty", contentType = "empty") {
                    TasksEmpty(
                        filter = state.filter,
                        filtered = state.activeFilterCount > 0,
                        onClearFilters = onClearFilters,
                    )
                }
            }

            items(state.rows, key = { it.id }, contentType = { "task" }) { entry ->
                TaskRowItem(
                    entry = entry,
                    today = today,
                    onOpen = { onOpen(entry) },
                    onToggle = { onToggle(entry) },
                    onActionFailed = onActionFailed,
                )
            }

            item(key = "tail", contentType = "tail") {
                TasksTail(state = state, onRetryTail = onRetryTail, onOpenFilters = onOpenFilters)
            }
        }
    }
}

@Composable
private fun DayProgress(summary: TaskSummaryDto?) {
    val day = summary?.day?.takeIf { it.scheduled > 0 } ?: return
    val colors = LocalChronicle.current

    LinearProgressIndicator(
        progress = { (day.completed.toFloat() / day.scheduled).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(6.dp),
        color = TokenSuccess,
        trackColor = colors.muted,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )

    Spacer(Modifier.height(Space.sm))
}

@Composable
private fun TasksEmpty(filter: TaskFilter, filtered: Boolean, onClearFilters: () -> Unit) {
    val colors = LocalChronicle.current

    Box(modifier = Modifier.fillMaxWidth().padding(top = Space.huge), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (filtered) "Nada com esses filtros." else emptyHeadline(filter),
                style = SheetTitle,
                color = colors.ink,
            )

            Spacer(Modifier.height(Space.sm))

            if (filtered) {
                TextAction("Limpar filtros", onClearFilters, colors.brand, style = Eyebrow)
            } else {
                Text(emptyHint(filter), style = EntryMeta, color = colors.slate)
            }
        }
    }
}

@Composable
private fun TasksTail(state: TaskListState, onRetryTail: () -> Unit, onOpenFilters: () -> Unit) {
    val colors = LocalChronicle.current
    val ended = state.rows.size > 6 && state.page >= state.lastPage

    if (state.tailError == null && !state.appending && !state.truncated && !ended) {
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = Space.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            state.tailError != null -> {
                Text(state.tailError, style = EntryMeta, color = colors.ink)
                TextAction("Tentar de novo", onRetryTail, colors.brand, style = Eyebrow)
            }

            state.appending -> Text(
                text = "Carregando mais…",
                style = EntryMeta,
                color = colors.slate,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )

            state.truncated -> {
                Text("Há mais do que cabe numa varredura", style = EntryMeta, color = colors.slate)
                TextAction("Estreitar por filtro", onOpenFilters, colors.brand, style = Eyebrow)
            }

            ended -> Text(
                text = tailLine(state),
                style = Eyebrow,
                color = colors.slate,
            )
        }
    }
}

private fun summaryLine(summary: TaskSummaryDto?): String {
    if (summary == null) {
        return "Carregando…"
    }

    val parts = buildList {
        if (summary.day.scheduled > 0) {
            add("${summary.day.completed} de ${summary.day.scheduled} hoje")
        }
        if (summary.streak.days > 1) {
            add("${summary.streak.days} dias seguidos")
        }
        summary.rate.percent?.let { add("$it% em ${summary.rate.days} dias") }
    }

    return parts.joinToString(" · ").ifBlank { "Sem tarefa marcada para hoje" }
}

private fun emptyHeadline(filter: TaskFilter): String = when (filter) {
    TaskFilter.Today -> "Dia limpo."
    TaskFilter.Upcoming -> "Nada à frente."
    TaskFilter.Overdue -> "Nada atrasado."
    TaskFilter.Done -> "Nada concluído ainda."
}

private fun emptyHint(filter: TaskFilter): String = when (filter) {
    TaskFilter.Overdue -> "Tarefa que repete não entra aqui"
    TaskFilter.Done -> "O que você marcar aparece aqui"
    TaskFilter.Upcoming -> "Toque em nova tarefa para agendar"
    else -> "Toque em nova tarefa para começar"
}

private fun tailLine(state: TaskListState): String =
    if (state.total == 1) "1 tarefa" else "${state.total} tarefas"
