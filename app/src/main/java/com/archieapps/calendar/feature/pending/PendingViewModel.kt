package com.archieapps.calendar.feature.pending

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.archieapps.calendar.core.data.CalendarRepository
import com.archieapps.calendar.core.net.AccessCode
import com.archieapps.calendar.core.net.ApiResult
import com.archieapps.calendar.core.net.CalendarApi
import com.archieapps.calendar.core.net.Connectivity
import com.archieapps.calendar.core.outbox.FlushReport
import com.archieapps.calendar.core.outbox.OutboxLane
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PendingViewModel(
    private val repository: CalendarRepository,
    private val api: CalendarApi,
    connectivity: Connectivity,
) : ViewModel() {
    private val _state = MutableStateFlow(PendingState(unlocked = AccessCode.present))
    val state: StateFlow<PendingState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(repository.observeOutbox(), connectivity.changes()) { items, online -> items to online }
                .collect { (items, online) ->
                    val unlocked = AccessCode.present

                    _state.update {
                        it.copy(
                            rows = items.map { item -> item.toRow(unlocked, online) },
                            unlocked = unlocked,
                            online = online,
                        )
                    }
                }
        }
    }

    fun sendNow() {
        _state.update { it.copy(sending = true, notice = null) }

        viewModelScope.launch {
            val free = repository.flush(OutboxLane.Free)
            val gated = repository.flush(OutboxLane.Gated)

            _state.update {
                it.copy(
                    sending = false,
                    unlocked = AccessCode.present,
                    askCode = gated.needsCode,
                    notice = noticeFor(free, gated),
                )
            }
        }
    }

    fun retry(id: Long) {
        viewModelScope.launch {
            val report = repository.retry(id)

            _state.update { it.copy(askCode = report?.needsCode == true, unlocked = AccessCode.present) }
        }
    }

    fun discard(id: Long) {
        viewModelScope.launch { repository.discard(id) }
    }

    fun askForCode() = _state.update { it.copy(askCode = true, unlockError = null) }

    fun dismissCodePrompt() = _state.update { it.copy(askCode = false, unlockError = null) }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun submitCode(code: String) {
        _state.update { it.copy(unlocking = true, unlockError = null) }

        viewModelScope.launch {
            when (val result = api.validateCode(code)) {
                is ApiResult.Ok -> {
                    AccessCode.remember(code)
                    _state.update { it.copy(unlocking = false, askCode = false, unlocked = true) }
                    sendNow()
                }

                is ApiResult.Failure ->
                    _state.update { it.copy(unlocking = false, unlockError = result.message) }
            }
        }
    }

    private fun noticeFor(free: FlushReport, gated: FlushReport): String? {
        val sent = free.sent + gated.sent
        val dead = free.dead + gated.dead

        return when {
            dead > 0 && sent > 0 -> "$sent enviado(s), $dead recusado(s) pelo servidor."
            dead > 0 -> "$dead recusado(s) pelo servidor."
            sent > 0 -> "$sent enviado(s)."
            free.stalled || gated.stalled -> "Ainda sem conexão."
            gated.needsCode -> "Precisa do código para enviar o resto."
            else -> null
        }
    }
}
