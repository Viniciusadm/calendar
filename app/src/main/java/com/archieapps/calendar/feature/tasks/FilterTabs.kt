package com.archieapps.calendar.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.archieapps.calendar.design.capitalized
import com.archieapps.calendar.design.CountNumeral
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.Stroke
import com.archieapps.calendar.design.TabLabel

private val trackShape = RoundedCornerShape(Space.lg)
private val tabShape = RoundedCornerShape(Space.md)

@Composable
fun FilterTabs(
    selected: TaskFilter,
    countOf: (TaskFilter) -> Int?,
    onFilter: (TaskFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalChronicle.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(colors.surface)
            .border(Stroke.hairline, colors.hairline, trackShape)
            .padding(Space.xs),
    ) {
        TaskFilter.entries.forEach { filter ->
            val active = filter == selected
            val count = countOf(filter)
            val late = filter == TaskFilter.Overdue && (count ?: 0) > 0

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(tabShape)
                    .background(if (active) colors.brandSoft else Color.Transparent)
                    .selectable(selected = active, role = Role.Tab, onClick = { onFilter(filter) })
                    .padding(vertical = Space.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = count?.toString() ?: "–",
                    style = CountNumeral,
                    color = when {
                        late -> colors.destructive
                        active -> colors.onBrandSoft
                        else -> colors.ink
                    },
                )

                Text(
                    text = filter.label.capitalized(),
                    style = TabLabel,
                    color = if (active) colors.onBrandSoft else colors.slate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
