package com.archieapps.calendar.feature.pending

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.archieapps.calendar.design.EntryMeta
import com.archieapps.calendar.design.EntryTitle
import com.archieapps.calendar.design.Eyebrow
import com.archieapps.calendar.design.LocalChronicle
import com.archieapps.calendar.design.MonthTitle
import com.archieapps.calendar.design.Space
import com.archieapps.calendar.design.components.CircleButton
import com.archieapps.calendar.design.components.Hairline
import com.archieapps.calendar.design.components.TextAction
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.Lucide

@Composable
fun PendingScreen(
    state: PendingState,
    onBack: () -> Unit,
    onSendNow: () -> Unit,
    onAskCode: () -> Unit,
    onRetry: (Long) -> Unit,
    onDiscard: (Long) -> Unit,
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

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(icon = Lucide.ChevronLeft, label = "Voltar", onClick = onBack)

            Spacer(Modifier.width(Space.md))

            Text("Envios", style = MonthTitle.copy(fontSize = 24.sp), color = colors.ink)

            Spacer(Modifier.weight(1f))

            if (!state.empty) {
                TextAction(
                    label = if (state.sending) "enviando" else "enviar agora",
                    onClick = onSendNow,
                    color = colors.brand,
                    style = Eyebrow,
                    horizontal = Space.sm,
                )
            }
        }

        Spacer(Modifier.height(Space.lg))

        Hairline()

        Spacer(Modifier.height(Space.lg))

        if (state.empty) {
            Text("Nada esperando para subir.", style = EntryTitle, color = colors.slate)

            Spacer(Modifier.height(Space.sm))

            Text(
                "Tudo que você faz sem rede aparece aqui até chegar no servidor.",
                style = EntryMeta,
                color = colors.slate,
            )

            Spacer(Modifier.height(Space.xxl))

            return@Column
        }

        if (state.waitingForCode > 0 && !state.unlocked) {
            Text(
                "${state.waitingForCode} alteração(ões) esperam o código de acesso.",
                style = EntryMeta,
                color = colors.ink,
            )

            TextAction("Digitar o código", onAskCode, colors.brand, style = Eyebrow)

            Spacer(Modifier.height(Space.lg))
        }

        if (!state.online) {
            Text("Sem conexão agora. A fila sobe sozinha quando voltar.", style = EntryMeta, color = colors.slate)

            Spacer(Modifier.height(Space.lg))
        }

        state.rows.forEachIndexed { index, row ->
            PendingItem(row = row, onRetry = { onRetry(row.id) }, onDiscard = { onDiscard(row.id) })

            if (index < state.rows.lastIndex) Hairline()
        }

        Spacer(Modifier.height(Space.xxl))
    }
}

@Composable
private fun PendingItem(row: PendingRow, onRetry: () -> Unit, onDiscard: () -> Unit) {
    val colors = LocalChronicle.current

    Column(Modifier.fillMaxWidth().padding(vertical = Space.md)) {
        Text(row.label, style = EntryTitle, color = colors.ink)

        Spacer(Modifier.height(Space.xxs))

        Text(row.caption, style = EntryMeta, color = if (row.failed) colors.ink else colors.slate)

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (row.failed) {
                TextAction("Tentar de novo", onRetry, colors.brand, style = Eyebrow)

                Spacer(Modifier.width(Space.md))
            }

            TextAction("Descartar", onDiscard, colors.slate, style = Eyebrow)
        }
    }
}
