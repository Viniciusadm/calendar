package com.archieapps.calendar.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.archieapps.calendar.design.FieldText
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.Stroke
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X

private val searchShape = RoundedCornerShape(Space.lg)

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalChronicle.current

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = FieldText.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.brand),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(searchShape)
                    .background(colors.surface)
                    .border(Stroke.hairline, colors.hairline, searchShape)
                    .padding(start = Space.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(icon = Lucide.Search, tint = colors.slate)

                Box(Modifier.weight(1f).padding(horizontal = Space.md)) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = FieldText, color = colors.slate)
                    }

                    inner()
                }

                if (value.isNotEmpty()) {
                    ClearTarget { onValueChange("") }
                }
            }
        },
    )
}

@Composable
private fun ClearTarget(onClear: () -> Unit) {
    val colors = LocalChronicle.current

    IconButton(
        onClick = onClear,
        modifier = Modifier.size(48.dp).semantics { contentDescription = "Limpar busca" },
    ) {
        Glyph(icon = Lucide.X, tint = colors.slate)
    }
}
