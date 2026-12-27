package com.archieapps.calendar.feature.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.archieapps.calendar.design.DayTitle
import com.archieapps.calendar.design.EntryMeta
import com.archieapps.calendar.design.Eyebrow
import com.archieapps.calendar.design.components.ActionButton
import com.archieapps.calendar.design.components.Avatar
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.archieapps.calendar.design.components.SearchButton
import com.archieapps.calendar.design.components.OfflineNote
import com.archieapps.calendar.design.components.TextAction
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.MonthTitle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.Stroke
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import java.time.YearMonth
import java.time.LocalDate
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.abs

private val ptBr: Locale = Locale.forLanguageTag("pt-BR")

@Composable
fun MonthScreen(
    state: CalendarState,
    onSelect: (LocalDate) -> Unit,
    onShowMonth: (YearMonth) -> Unit,
    onPickMonth: () -> Unit,
    onToday: () -> Unit,
    onRetry: () -> Unit,
    onOpenEntry: (CalendarEntry) -> Unit,
    onToggleEntry: (CalendarEntry) -> Unit,
    onAccount: () -> Unit,
    onOpenAgenda: () -> Unit,
    onNew: () -> Unit,
    accountInitial: String,
    accountPhoto: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalChronicle.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.lg),
    ) {
        Spacer(Modifier.height(Space.xl))

        MonthHeader(
            state = state,
            onPickMonth = onPickMonth,
            onToday = onToday,
            onAccount = onAccount,
            onOpenAgenda = onOpenAgenda,
            accountInitial = accountInitial,
            accountPhoto = accountPhoto,
        )

        Spacer(Modifier.height(Space.lg))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(gridShape)
                .background(colors.surface)
                .border(Stroke.hairline, colors.hairline, gridShape)
                .padding(horizontal = Space.xs, vertical = Space.md),
        ) {
            WeekdayStrip()
            Spacer(Modifier.height(Space.xs))
            MonthPager(state = state, onSelect = onSelect, onShowMonth = onShowMonth)
        }

        Spacer(Modifier.height(Space.md))

        if (state.loading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(Stroke.hairline),
                color = colors.brand,
                trackColor = colors.hairline,
            )
        } else {
            Spacer(Modifier.height(Stroke.hairline))
        }

        OfflineNote(visible = state.offline && state.error == null, syncedAt = state.syncedAt)

        state.error?.let { message ->
            Spacer(Modifier.height(Space.lg))
            Text(message, style = EntryMeta, color = colors.ink)
            TextAction("Tentar de novo", onRetry, colors.brand, style = Eyebrow)
        }

        Spacer(Modifier.height(Space.md))

        DayHeadline(date = state.selected, count = state.selectedEntries.size, onNew = onNew)

        Spacer(Modifier.height(Space.sm))

        DayAgenda(
            entries = state.selectedEntries,
            onOpen = onOpenEntry,
            onToggle = onToggleEntry,
        )

        Spacer(Modifier.height(Space.lg))
    }
}

@Composable
private fun MonthHeader(
    state: CalendarState,
    onPickMonth: () -> Unit,
    onToday: () -> Unit,
    onAccount: () -> Unit,
    onOpenAgenda: () -> Unit,
    accountInitial: String,
    accountPhoto: ImageBitmap?,
) {
    val colors = LocalChronicle.current
    val monthName = state.month.month.getDisplayName(JavaTextStyle.FULL, ptBr)
    val isCurrentMonth = state.month == YearMonth.now()

    Row(
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = HeaderMinHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .clip(RoundedCornerShape(Space.sm))
                .clickable(onClick = onPickMonth)
                .semantics { contentDescription = "Escolher mês e ano" }
                .padding(end = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = monthName.replaceFirstChar { it.uppercase(ptBr) }, style = MonthTitle, color = colors.ink, maxLines = 1)
            Spacer(Modifier.width(Space.sm))
            Text(
                text = state.month.year.toString(),
                style = MonthTitle.copy(fontWeight = FontWeight.Normal),
                color = colors.slate,
            )
            Spacer(Modifier.width(Space.sm))
            Chevron(tint = colors.slate)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            if (!isCurrentMonth) {
                TextAction("Hoje", onToday, colors.brand, style = Eyebrow, horizontal = Space.sm)
            }

            SearchButton(label = "Buscar na agenda", onClick = onOpenAgenda, diameter = 40)

            Avatar(
                initial = accountInitial,
                label = "Sua conta",
                photo = accountPhoto,
                diameter = 40,
                onClick = onAccount,
            )
        }
    }
}

@Composable
private fun MonthPager(
    state: CalendarState,
    onSelect: (LocalDate) -> Unit,
    onShowMonth: (YearMonth) -> Unit,
) {
    val pagerState = rememberPagerState(
        initialPage = CalendarBounds.pageOf(state.month),
        pageCount = { CalendarBounds.months },
    )

    LaunchedEffect(pagerState.settledPage) {
        onShowMonth(CalendarBounds.monthAt(pagerState.settledPage))
    }

    LaunchedEffect(state.month) {
        val target = CalendarBounds.pageOf(state.month)

        if (target == pagerState.currentPage) return@LaunchedEffect

        if (abs(target - pagerState.currentPage) > NEARBY_PAGES) pagerState.scrollToPage(target)
        else pagerState.animateScrollToPage(target)
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) { page ->
        MonthGrid(month = CalendarBounds.monthAt(page), state = state, onSelect = onSelect)
    }
}

@Composable
private fun Chevron(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier
            .size(width = ChevronWidth, height = ChevronHeight)
            .drawBehind {
                drawLine(
                    color = tint,
                    start = Offset(0f, 0f),
                    end = Offset(size.width / 2, size.height),
                    strokeWidth = Stroke.nodeRing.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(size.width / 2, size.height),
                    end = Offset(size.width, 0f),
                    strokeWidth = Stroke.nodeRing.toPx(),
                    cap = StrokeCap.Round,
                )
            }
    )
}

private val HeaderMinHeight = 48.dp

private val ChevronWidth = 11.dp

private val ChevronHeight = 6.dp

private const val NEARBY_PAGES = 3

private val gridShape = RoundedCornerShape(20.dp)

@Composable
private fun DayHeadline(date: LocalDate, count: Int, onNew: () -> Unit) {
    val colors = LocalChronicle.current

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = dayHeadline(date).replaceFirstChar { it.uppercase(ptBr) },
            style = DayTitle,
            color = colors.ink,
            modifier = Modifier.weight(1f).semantics { heading() },
        )

        if (count > 0) {
            Text(if (count == 1) "1 item" else "$count itens", style = EntryMeta, color = colors.slate)
        }

        Spacer(Modifier.width(Space.md))

        ActionButton(icon = Lucide.Plus, label = "Novo evento", onClick = onNew)
    }
}

private fun dayHeadline(date: LocalDate): String {
    val weekday = date.dayOfWeek.getDisplayName(JavaTextStyle.FULL, ptBr)
    val month = date.month.getDisplayName(JavaTextStyle.FULL, ptBr)

    return "$weekday, ${date.dayOfMonth} de $month"
}
