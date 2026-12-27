package com.archieapps.calendar.feature.calendar

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.archieapps.calendar.design.capitalized
import com.archieapps.calendar.design.EntryMeta
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.components.DateStepper
import com.archieapps.calendar.design.components.Pill
import com.archieapps.calendar.design.components.PillRow
import com.archieapps.calendar.design.components.Section
import com.archieapps.calendar.design.components.Stepper
import java.time.LocalDate

@Composable
fun RepeatFields(
    date: LocalDate,
    rule: Recurrence,
    onRule: ((Recurrence) -> Recurrence) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalChronicle.current
    val today = LocalDate.now()
    val detected = presetOf(rule, date, today).let { if (it == RecurrencePreset.Today) RecurrencePreset.Once else it }
    var customizing by remember { mutableStateOf(detected == RecurrencePreset.Custom) }
    val preset = if (customizing) RecurrencePreset.Custom else detected

    Column(modifier = modifier.fillMaxWidth()) {
        PillRow {
            RecurrencePreset.entries.filter { it != RecurrencePreset.Today }.forEach { candidate ->
                Pill(
                    label = candidate.label,
                    selected = preset == candidate,
                    onClick = {
                        customizing = candidate == RecurrencePreset.Custom
                        onRule { current -> candidate.ruleFor(date, current) }
                    },
                )
            }
        }

        if (rule.unit == RepeatUnit.Week && preset != RecurrencePreset.Weekdays) {
            Spacer(Modifier.height(Space.lg))
            Section("nos dias")

            PillRow {
                weekOrder.forEach { day ->
                    Pill(
                        label = weekdayShort(day).capitalized(),
                        selected = day in rule.weekdays,
                        onClick = {
                            onRule { current ->
                                val days = if (day in current.weekdays) {
                                    current.weekdays - day
                                } else {
                                    current.weekdays + day
                                }

                                current.copy(weekdays = days.ifEmpty { setOf(date.dayOfWeek) })
                            }
                        },
                    )
                }
            }
        }

        val unit = rule.unit

        if (unit != null && preset == RecurrencePreset.Custom) {
            Spacer(Modifier.height(Space.lg))
            Section("a cada")

            PillRow {
                RepeatUnit.entries.forEach { choice ->
                    Pill(
                        label = choice.one.capitalized(),
                        selected = unit == choice,
                        onClick = {
                            onRule { current ->
                                current.copy(
                                    unit = choice,
                                    weekdays = if (choice == RepeatUnit.Week) setOf(date.dayOfWeek) else emptySet(),
                                    monthlyMode = MonthlyMode.DayOfMonth,
                                )
                            }
                        },
                    )
                }
            }

            Spacer(Modifier.height(Space.md))

            Stepper(
                value = rule.interval,
                onChange = { value -> onRule { it.copy(interval = value) } },
                unit = if (rule.interval == 1) unit.one else unit.many,
                min = 1,
                max = Recurrence.MAX_INTERVAL,
            )
        }

        if (unit == RepeatUnit.Month) {
            Spacer(Modifier.height(Space.lg))
            Section("no mês")

            PillRow {
                Pill(
                    label = "Todo dia ${date.dayOfMonth}",
                    selected = rule.monthlyMode == MonthlyMode.DayOfMonth,
                    onClick = { onRule { it.copy(monthlyMode = MonthlyMode.DayOfMonth) } },
                )
                Pill(
                    label = "Toda ${ordinalLabel(ordinalOf(date))} ${weekdayName(date.dayOfWeek)}",
                    selected = rule.monthlyMode == MonthlyMode.WeekdayOfMonth,
                    onClick = { onRule { it.copy(monthlyMode = MonthlyMode.WeekdayOfMonth) } },
                )
            }

            if (rule.monthlyMode == MonthlyMode.DayOfMonth && date.dayOfMonth > 28) {
                Spacer(Modifier.height(Space.sm))
                Text(
                    text = "Meses sem o dia ${date.dayOfMonth} são pulados",
                    style = EntryMeta,
                    color = colors.slate,
                )
            }
        }

        if (rule.repeats) {
            Spacer(Modifier.height(Space.lg))
            Section("termina")

            PillRow {
                Pill("Nunca", rule.ending == RepeatEnding.Never, { onRule { it.copy(ending = RepeatEnding.Never) } })
                Pill("Após", rule.ending == RepeatEnding.Count, { onRule { it.copy(ending = RepeatEnding.Count) } })
                Pill("Em uma data", rule.ending == RepeatEnding.Until, { onRule { it.copy(ending = RepeatEnding.Until) } })
            }

            when (rule.ending) {
                RepeatEnding.Count -> {
                    Spacer(Modifier.height(Space.md))
                    Stepper(
                        value = rule.count,
                        onChange = { value -> onRule { it.copy(count = value) } },
                        unit = if (rule.count == 1) "vez" else "vezes",
                        min = 1,
                        max = Recurrence.MAX_COUNT,
                    )
                }

                RepeatEnding.Until -> {
                    Spacer(Modifier.height(Space.md))
                    DateStepper(
                        date = rule.until ?: Recurrence.defaultUntil(date),
                        onPick = { picked -> onRule { it.copy(until = picked) } },
                        months = true,
                    )
                }

                RepeatEnding.Never -> Unit
            }
        }

        if (rule.repeats) {
            Spacer(Modifier.height(Space.md))
            Text(rule.summary(date).capitalized(), style = EntryMeta, color = colors.slate)
        }
    }
}
