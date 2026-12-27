package com.archieapps.calendar.design.components

import androidx.compose.material3.CalendarLocale
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.capitalized
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerPopup(
    date: LocalDate,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    from: LocalDate? = null,
) {
    val colors = LocalChronicle.current
    val selectable = remember(from) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                from == null || !utcTimeMillis.toUtcDate().isBefore(from)

            override fun isSelectableYear(year: Int): Boolean = from == null || year >= from.year
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = selectable,
    )
    val palette = DatePickerDefaults.colors(
        containerColor = colors.surface,
        selectedDayContainerColor = colors.brandFill,
        selectedDayContentColor = colors.onBrandFill,
        selectedYearContainerColor = colors.brandFill,
        selectedYearContentColor = colors.onBrandFill,
    )
    val formatter = remember { CapitalizedMonths(DatePickerDefaults.dateFormatter()) }

    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = palette,
        confirmButton = {
            TextAction(
                label = "Escolher",
                onClick = { state.selectedDateMillis?.let { onPick(it.toUtcDate()) } },
                color = colors.brand,
                enabled = state.selectedDateMillis != null,
                horizontal = Space.md,
            )
        },
        dismissButton = { TextAction("Cancelar", onDismiss, colors.slate, horizontal = Space.md) },
    ) {
        DatePicker(
            state = state,
            dateFormatter = formatter,
            colors = palette,
            title = null,
            headline = null,
            showModeToggle = false,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private class CapitalizedMonths(private val base: DatePickerFormatter) : DatePickerFormatter by base {
    override fun formatMonthYear(monthMillis: Long?, locale: CalendarLocale): String? =
        base.formatMonthYear(monthMillis, locale)?.capitalized()
}

private fun Long.toUtcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
