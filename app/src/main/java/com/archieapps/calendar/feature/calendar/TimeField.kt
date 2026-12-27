package com.archieapps.calendar.feature.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.archieapps.calendar.design.SheetTitle
import com.archieapps.calendar.design.components.HairlineField

@Composable
fun TimeField(
    time: String,
    onTime: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    var digits by remember { mutableStateOf("") }
    var original by remember { mutableStateOf(time) }

    HairlineField(
        value = if (editing) digits else time.filter(Char::isDigit).take(4),
        onValueChange = { typed ->
            val next = TimeInput.accept(digits, typed)

            if (editing && next != digits) {
                digits = next
                onTime(TimeInput.complete(next) ?: original)
            }
        },
        label = "Hora",
        placeholder = original,
        textStyle = SheetTitle,
        keyboardType = KeyboardType.Number,
        imeAction = ImeAction.Done,
        visualTransformation = clockMask,
        onImeAction = { focus.clearFocus() },
        modifier = modifier.onFocusChanged { state ->
            if (state.hasFocus && !editing) {
                original = time
                digits = ""
            }

            editing = state.hasFocus
        },
    )
}

private val clockMask = VisualTransformation { text ->
    val digits = text.text
    val masked = if (digits.length > 2) "${digits.take(2)}:${digits.drop(2)}" else digits

    TransformedText(
        AnnotatedString(masked),
        object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = if (offset > 2) offset + 1 else offset

            override fun transformedToOriginal(offset: Int): Int = if (offset > 2) offset - 1 else offset
        },
    )
}
