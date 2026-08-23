package com.archieapps.calendar.feature.pending

import com.archieapps.calendar.core.data.OutboxItem
import com.archieapps.calendar.core.data.OutboxState
import com.archieapps.calendar.core.outbox.OutboxKind
import com.archieapps.calendar.core.outbox.OutboxLane

data class PendingRow(
    val id: Long,
    val label: String,
    val caption: String,
    val failed: Boolean,
)

data class PendingState(
    val rows: List<PendingRow> = emptyList(),
    val unlocked: Boolean = false,
    val online: Boolean = true,
    val sending: Boolean = false,
    val notice: String? = null,
    val askCode: Boolean = false,
    val unlocking: Boolean = false,
    val unlockError: String? = null,
) {
    val waitingForCode: Int get() = rows.count { it.caption == WAITING_FOR_CODE }

    val empty: Boolean get() = rows.isEmpty()
}

const val WAITING_FOR_CODE = "aguardando o código de acesso"

fun OutboxItem.toRow(unlocked: Boolean, online: Boolean): PendingRow {
    val gated = OutboxKind.of(kind)?.lane == OutboxLane.Gated

    return PendingRow(
        id = id,
        label = label,
        caption = when {
            state == OutboxState.FAILED -> lastError ?: "não foi aceito pelo servidor"
            gated && !unlocked -> WAITING_FOR_CODE
            !online -> "aguardando conexão"
            attempts > 0 -> "tentando de novo (${attempts}ª tentativa)"
            else -> "na fila"
        },
        failed = state == OutboxState.FAILED,
    )
}
