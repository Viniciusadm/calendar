package com.archieapps.calendar.feature.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.archieapps.calendar.core.action.TaskActions
import com.archieapps.calendar.core.net.CategoryDto
import com.archieapps.calendar.design.ButtonLabel
import com.archieapps.calendar.design.DayTitle
import com.archieapps.calendar.design.EntryMeta
import com.archieapps.calendar.design.EntryTitle
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.SheetTitle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.capitalized
import com.archieapps.calendar.design.colorFromToken
import com.archieapps.calendar.design.components.CircleButton
import com.archieapps.calendar.design.components.DatePickerPopup
import com.archieapps.calendar.design.components.HairlineField
import com.archieapps.calendar.design.components.OptionGroup
import com.archieapps.calendar.design.components.OptionRow
import com.archieapps.calendar.design.components.Pill
import com.archieapps.calendar.design.components.PillRow
import com.archieapps.calendar.design.components.Section
import com.archieapps.calendar.design.components.TextAction
import com.archieapps.calendar.feature.categories.pillLabel
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.CalendarCheck
import com.composables.icons.lucide.CalendarDays
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Flag
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.Tag
import com.composables.icons.lucide.X
import java.time.LocalDate

private val durations = listOf(15 to "15 min", 30 to "30 min", 60 to "1 h", 90 to "1 h 30", 120 to "2 h")

private val priorities = listOf("none" to "Nenhuma", "low" to "Baixa", "medium" to "Média", "high" to "Alta")

private enum class Panel { Time, Repeat, Reminder, Category, Priority, Action }

private enum class Picking { Date, DueDate }

@Composable
fun EventEditor(
    draft: EventDraft,
    categories: List<CategoryDto>,
    saving: Boolean,
    onChange: ((EventDraft) -> EventDraft) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalChronicle.current
    val focus = LocalFocusManager.current
    val titleFocus = remember { FocusRequester() }
    val initial = remember { draft }

    var open by remember { mutableStateOf<Panel?>(null) }
    var picking by remember { mutableStateOf<Picking?>(null) }
    var extras by remember { mutableStateOf(initial.hasExtras) }
    var leaving by remember { mutableStateOf(false) }

    val toggle: (Panel) -> Unit = { panel ->
        focus.clearFocus()
        open = if (open == panel) null else panel
    }

    val leave: () -> Unit = {
        if (draft == initial) onCancel() else leaving = true
    }

    BackHandler(onBack = leave)

    LaunchedEffect(Unit) {
        if (!initial.isEditing) titleFocus.requestFocus()
    }

    Surface(modifier = modifier.fillMaxSize(), color = colors.ground) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            EditorBar(
                title = editorTitle(draft),
                saving = saving,
                canSave = draft.canSave && !saving,
                onLeave = leave,
                onSave = onSave,
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.lg),
            ) {
                Spacer(Modifier.height(Space.sm))

                PillRow {
                    Pill("Evento", !draft.isTask, { onChange { it.copy(isTask = false) } })
                    Pill("Tarefa", draft.isTask, { onChange { it.copy(isTask = true) } })
                }

                Spacer(Modifier.height(Space.xl))

                HairlineField(
                    value = draft.title,
                    onValueChange = { value -> onChange { it.copy(title = value) } },
                    label = "",
                    placeholder = if (draft.isTask) "O que precisa ser feito?" else "O que vai acontecer?",
                    textStyle = SheetTitle,
                    imeAction = ImeAction.Done,
                    onImeAction = { focus.clearFocus() },
                    focusRequester = titleFocus,
                )

                Spacer(Modifier.height(Space.xl))

                OptionGroup {
                    OptionRow(
                        icon = Lucide.CalendarDays,
                        label = "Data",
                        value = dateValue(draft.date),
                        onClick = {
                            focus.clearFocus()
                            picking = Picking.Date
                        },
                    )

                    OptionRow(
                        icon = Lucide.Clock,
                        label = "Horário",
                        value = timeValue(draft),
                        open = open == Panel.Time,
                        onClick = { toggle(Panel.Time) },
                    ) {
                        TimePanel(draft = draft, onChange = onChange)
                    }

                    OptionRow(
                        icon = Lucide.Repeat,
                        label = "Repetir",
                        value = draft.recurrence.compact(draft.date).capitalized(),
                        open = open == Panel.Repeat,
                        onClick = { toggle(Panel.Repeat) },
                    ) {
                        RepeatFields(
                            date = draft.date,
                            rule = draft.recurrence,
                            onRule = { transform -> onChange { it.withRecurrence(transform) } },
                        )
                    }

                    OptionRow(
                        icon = Lucide.Bell,
                        label = "Lembrete",
                        value = draft.reminderMinutes?.let(::reminderLabel) ?: "Nenhum",
                        open = open == Panel.Reminder,
                        onClick = { toggle(Panel.Reminder) },
                    ) {
                        PillRow {
                            reminderChoices.forEach { (label, minutes) ->
                                Pill(label, draft.reminderMinutes == minutes, {
                                    onChange { it.copy(reminderMinutes = minutes) }
                                    open = null
                                })
                            }
                        }
                    }

                    if (categories.isNotEmpty()) {
                        val category = categories.firstOrNull { it.id == draft.categoryId }

                        OptionRow(
                            icon = Lucide.Tag,
                            label = "Categoria",
                            value = category?.pillLabel() ?: "Nenhuma",
                            dot = category?.let { colorFromToken(it.color) },
                            open = open == Panel.Category,
                            onClick = { toggle(Panel.Category) },
                        ) {
                            PillRow {
                                categories.forEach { choice ->
                                    Pill(
                                        label = choice.pillLabel(),
                                        selected = draft.categoryId == choice.id,
                                        onClick = {
                                            onChange { it.copy(categoryId = choice.id) }
                                            open = null
                                        },
                                        dot = colorFromToken(choice.color),
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(Space.sm))

                TextAction(
                    label = if (extras) "Menos opções" else "Mais opções",
                    onClick = { extras = !extras },
                    color = colors.brand,
                )

                if (extras) {
                    Spacer(Modifier.height(Space.sm))

                    HairlineField(
                        value = draft.description,
                        onValueChange = { value -> onChange { it.copy(description = value) } },
                        label = "Detalhes",
                        placeholder = "Opcional",
                    )

                    Spacer(Modifier.height(Space.lg))

                    OptionGroup {
                        OptionRow(
                            icon = Lucide.Flag,
                            label = "Prioridade",
                            value = priorities.firstOrNull { it.first == draft.priority }?.second ?: "Nenhuma",
                            open = open == Panel.Priority,
                            onClick = { toggle(Panel.Priority) },
                        ) {
                            PillRow {
                                priorities.forEach { (value, label) ->
                                    Pill(label, draft.priority == value, {
                                        onChange { it.copy(priority = value) }
                                        open = null
                                    })
                                }
                            }
                        }

                        if (draft.isTask) {
                            OptionRow(
                                icon = Lucide.CalendarCheck,
                                label = "Prazo",
                                value = if (draft.hasDeadline) deadlineCaption(draft) else "No mesmo dia",
                                onClick = {
                                    focus.clearFocus()
                                    picking = Picking.DueDate
                                },
                            )

                            OptionRow(
                                icon = Lucide.ExternalLink,
                                label = "Ação",
                                value = actionValue(draft),
                                open = open == Panel.Action,
                                onClick = { toggle(Panel.Action) },
                            ) {
                                ActionPanel(draft = draft, onChange = onChange)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(Space.lg))
            }
        }
    }

    picking?.let { target ->
        DatePickerPopup(
            date = if (target == Picking.Date) draft.date else draft.dueDate,
            from = if (target == Picking.Date) null else draft.date,
            onPick = { picked ->
                picking = null
                onChange { if (target == Picking.Date) it.onDate(picked) else it.onDueDate(picked) }
            },
            onDismiss = { picking = null },
        )
    }

    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            containerColor = colors.surface,
            title = { Text("Descartar alterações?", style = DayTitle, color = colors.ink) },
            text = { Text("O que você preencheu não será salvo.", style = EntryTitle, color = colors.slate) },
            confirmButton = {
                TextAction("Descartar", onCancel, colors.destructive, horizontal = Space.md)
            },
            dismissButton = {
                TextAction("Continuar editando", { leaving = false }, colors.brand, horizontal = Space.md)
            },
        )
    }
}

@Composable
private fun EditorBar(
    title: String,
    saving: Boolean,
    canSave: Boolean,
    onLeave: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = LocalChronicle.current

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleButton(icon = Lucide.X, label = "Fechar", onClick = onLeave)

        Spacer(Modifier.width(Space.md))

        Text(
            text = title,
            style = SheetTitle,
            color = colors.ink,
            modifier = Modifier.weight(1f).semantics { heading() },
        )

        Button(
            onClick = onSave,
            enabled = canSave,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.brandFill,
                contentColor = colors.onBrandFill,
                disabledContainerColor = colors.muted,
                disabledContentColor = colors.slate,
            ),
        ) {
            Text(if (saving) "Salvando…" else "Salvar", style = ButtonLabel)
        }
    }
}

@Composable
private fun TimePanel(draft: EventDraft, onChange: ((EventDraft) -> EventDraft) -> Unit) {
    PillRow {
        Pill("Dia inteiro", draft.allDay, { onChange { it.copy(allDay = true) } })
        Pill("Com horário", !draft.allDay, { onChange { it.copy(allDay = false) } })
    }

    if (!draft.allDay) {
        Spacer(Modifier.height(Space.lg))

        TimeField(time = draft.time, onTime = { value -> onChange { it.copy(time = value) } })

        Spacer(Modifier.height(Space.lg))
        Section("Duração")

        PillRow {
            durations.forEach { (minutes, label) ->
                Pill(label, draft.durationMinutes == minutes, { onChange { it.copy(durationMinutes = minutes) } })
            }
        }
    }
}

@Composable
private fun ActionPanel(draft: EventDraft, onChange: ((EventDraft) -> EventDraft) -> Unit) {
    val context = LocalContext.current
    var pickingApp by remember { mutableStateOf(false) }

    if (pickingApp) {
        AppPickerDialog(
            onPick = { app ->
                pickingApp = false
                onChange { it.copy(actionTarget = app.packageName) }
            },
            onDismiss = { pickingApp = false },
        )
    }

    PillRow {
        Pill("Nenhuma", draft.actionType == null, {
            onChange { it.copy(actionType = null, actionTarget = "", actionLabel = "") }
        })
        Pill("Abrir link", draft.actionType == ActionKind.Link, {
            if (draft.actionType != ActionKind.Link) {
                onChange { it.copy(actionType = ActionKind.Link, actionTarget = "") }
            }
        })
        Pill("Abrir aplicativo", draft.actionType == ActionKind.App, {
            if (draft.actionType != ActionKind.App) {
                onChange { it.copy(actionType = ActionKind.App, actionTarget = "") }
            }
        })
    }

    if (draft.actionType == null) {
        return
    }

    Spacer(Modifier.height(Space.lg))

    if (draft.actionType == ActionKind.App) {
        val chosen = draft.actionTarget.takeIf { it.isNotBlank() }

        PillRow {
            Pill(
                label = chosen?.let { TaskActions.appLabel(context, it) ?: it } ?: "Escolher aplicativo",
                selected = chosen != null,
                onClick = { pickingApp = true },
            )
        }
    } else {
        HairlineField(
            value = draft.actionTarget,
            onValueChange = { value -> onChange { it.copy(actionTarget = value) } },
            label = "Link",
            placeholder = "https://…",
            keyboardType = KeyboardType.Uri,
        )
    }

    Spacer(Modifier.height(Space.lg))

    HairlineField(
        value = draft.actionLabel,
        onValueChange = { value -> onChange { it.copy(actionLabel = value) } },
        label = "Nome do botão",
        placeholder = "Opcional",
    )

    if (draft.actionTarget.isBlank()) {
        Spacer(Modifier.height(Space.sm))
        Text(
            text = "Preencha o destino para poder salvar.",
            style = EntryMeta,
            color = LocalChronicle.current.slate,
        )
    }
}

private val EventDraft.hasExtras: Boolean
    get() = description.isNotBlank() || priority != "none" || hasDeadline || actionType != null

private fun editorTitle(draft: EventDraft): String = when {
    draft.isEditing && draft.isTask -> "Editar tarefa"
    draft.isEditing -> "Editar evento"
    draft.isTask -> "Nova tarefa"
    else -> "Novo evento"
}

private fun dateValue(date: LocalDate): String {
    val today = LocalDate.now()

    return when (date) {
        today, today.plusDays(1) -> "${relativeDays(date, today)}, ${date.dayOfMonth} ${monthName(date)}"
        else -> shortDate(date, today)
    }.capitalized()
}

private fun timeValue(draft: EventDraft): String {
    if (draft.allDay) {
        return "Dia inteiro"
    }

    val length = durations.firstOrNull { it.first == draft.durationMinutes }?.second ?: "${draft.durationMinutes} min"

    return "${draft.time} · $length"
}

private fun actionValue(draft: EventDraft): String = when (draft.actionType) {
    ActionKind.Link -> "Abrir link"
    ActionKind.App -> "Abrir aplicativo"
    else -> "Nenhuma"
}

private fun deadlineCaption(draft: EventDraft): String {
    val days = draft.dueOffsetDays

    if (!draft.recurrence.repeats) {
        return shortDate(draft.dueDate).capitalized()
    }

    return if (days == 1) "1 dia depois" else "$days dias depois"
}
