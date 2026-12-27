package com.archieapps.calendar.feature.calendar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.archieapps.calendar.design.capitalized
import com.archieapps.calendar.design.EntryClock
import com.archieapps.calendar.design.EntryMeta
import com.archieapps.calendar.design.EntryTitle
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.Stroke
import com.archieapps.calendar.design.TokenSuccess
import com.archieapps.calendar.design.components.CheckDisc

private val cardShape = RoundedCornerShape(Space.lg)
private val rowMinHeight = 60.dp
private val markBox = 48.dp
private val markSize = 10.dp

@Composable
fun DayAgenda(
    entries: List<CalendarEntry>,
    onOpen: (CalendarEntry) -> Unit,
    onToggle: (CalendarEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalChronicle.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(colors.surface)
            .border(Stroke.hairline, colors.hairline, cardShape),
    ) {
        if (entries.isEmpty()) {
            Text(
                text = "Nada marcado neste dia",
                style = EntryTitle,
                color = colors.slate,
                modifier = Modifier.padding(Space.lg),
            )
        }

        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                Spacer(
                    Modifier
                        .padding(start = markBox)
                        .fillMaxWidth()
                        .height(Stroke.hairline)
                        .background(colors.hairline),
                )
            }

            AgendaRow(entry = entry, onOpen = { onOpen(entry) }, onToggle = { onToggle(entry) })
        }
    }
}

@Composable
private fun AgendaRow(entry: CalendarEntry, onOpen: () -> Unit, onToggle: () -> Unit) {
    val colors = LocalChronicle.current
    val dim = entry.completed

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .heightIn(min = rowMinHeight)
            .padding(end = Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (entry.togglable()) {
            ToggleMark(entry = entry, onToggle = onToggle)
        } else {
            EntryMark(entry = entry)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) { contentDescription = rowLabel(entry) }
                .padding(vertical = Space.md),
        ) {
            Text(
                text = entry.title,
                style = EntryTitle,
                color = if (dim) colors.slate else colors.ink,
                textDecoration = if (dim) TextDecoration.LineThrough else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val meta = buildList {
                if (entry.agency == Agency.Happened) add("Marco")
                entry.note?.let { add(it.capitalized()) }
                entry.categoryName?.let { add(it) }
            }

            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(Space.xxs))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (entry.togglable()) {
                        Spacer(Modifier.size(Stroke.node).clip(CircleShape).background(entry.color))
                    }

                    Text(meta.joinToString(" · "), style = EntryMeta, color = colors.slate)
                }
            }
        }

        entry.clock?.let { clock ->
            Spacer(Modifier.width(Space.md))
            Text(clock, style = EntryClock, color = if (dim) colors.slate else colors.ink)
        }
    }
}

@Composable
private fun ToggleMark(entry: CalendarEntry, onToggle: () -> Unit) {
    val colors = LocalChronicle.current
    val settled = animateFloatAsState(if (entry.completed) 1f else 0f, label = "settled")
    val press = remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .size(markBox)
            .clip(CircleShape)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics {
                contentDescription = if (entry.completed) "Reabrir ${entry.title}" else "Concluir ${entry.title}"
            },
        contentAlignment = Alignment.Center,
    ) {
        CheckDisc(
            ring = colors.brand,
            fill = TokenSuccess,
            check = colors.ground,
            settled = settled,
            press = press,
            lift = 0f,
        )
    }
}

@Composable
private fun EntryMark(entry: CalendarEntry) {
    Box(modifier = Modifier.size(markBox), contentAlignment = Alignment.Center) {
        Spacer(
            Modifier.size(markSize).drawBehind {
                val ring = Stroke.nodeRing.toPx()
                val color = entry.color.copy(alpha = if (entry.completed) 0.35f else 1f)

                when (entry.agency) {
                    Agency.Mine -> drawCircle(color)
                    Agency.Arrives -> drawCircle(color, (size.minDimension - ring) / 2, style = DrawStroke(ring))
                    Agency.Happened -> drawLine(
                        color = color,
                        start = Offset(0f, center.y),
                        end = Offset(size.width, center.y),
                        strokeWidth = ring * 1.4f,
                    )
                }
            },
        )
    }
}

private fun rowLabel(entry: CalendarEntry): String =
    buildList {
        add(entry.title)
        entry.clock?.let { add(it) }
        if (entry.allDay && entry.agency == Agency.Mine) add("dia inteiro")
        entry.categoryName?.let { add(it) }
        entry.note?.let { add(it) }
        if (entry.completed) add("concluído")
    }.joinToString(", ")
