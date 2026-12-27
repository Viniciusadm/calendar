package com.archieapps.calendar.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.archieapps.calendar.design.EntryTitle
import com.archieapps.calendar.design.FieldText
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.Stroke
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide

private val groupShape = RoundedCornerShape(Space.lg)
private val rowHeight = 56.dp

@Composable
fun OptionGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalChronicle.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(groupShape)
            .background(colors.surface)
            .border(Stroke.hairline, colors.hairline, groupShape),
        content = content,
    )
}

@Composable
fun OptionRow(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dot: Color? = null,
    open: Boolean? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = LocalChronicle.current

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { if (open != null) stateDescription = if (open) "Aberto" else "Fechado" }
                .heightIn(min = rowHeight)
                .padding(horizontal = Space.lg, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(icon = icon, tint = colors.slate, size = 20.dp)
            Spacer(Modifier.width(Space.md))
            Text(label, style = EntryTitle, color = colors.slate)
            Spacer(Modifier.width(Space.md))

            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dot != null) {
                    Box(Modifier.size(Space.sm).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(Space.sm))
                }

                Text(value, style = FieldText, color = colors.ink, textAlign = TextAlign.End)
            }

            Spacer(Modifier.width(Space.sm))

            Glyph(
                icon = when (open) {
                    null -> Lucide.ChevronRight
                    true -> Lucide.ChevronUp
                    false -> Lucide.ChevronDown
                },
                tint = colors.slate,
            )
        }

        AnimatedVisibility(visible = open == true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.lg, end = Space.lg, top = Space.xs, bottom = Space.lg),
                content = content,
            )
        }
    }
}
