package com.archieapps.calendar.core.outbox

import com.archieapps.calendar.core.data.OutboxItem
import com.archieapps.calendar.core.data.OutboxState
import com.archieapps.calendar.core.net.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxPolicyTest {
    private fun item(
        id: Long,
        kind: OutboxKind,
        state: String = OutboxState.PENDING,
    ): OutboxItem = OutboxItem(
        id = id,
        kind = kind.name,
        method = "PATCH",
        path = "/api/calendar/occurrences/event:1:2026-08-23/completion",
        clientToken = "token-$id",
        label = "envio $id",
        createdAt = id,
        state = state,
    )

    @Test
    fun `the free lane carries only the ungated write`() {
        val queue = OutboxPolicy.queue(
            listOf(
                item(1, OutboxKind.CreateEvent),
                item(2, OutboxKind.Completion),
                item(3, OutboxKind.DeleteEvent),
            ),
            OutboxLane.Free,
        )

        assertEquals(listOf(2L), queue.map { it.id })
    }

    @Test
    fun `a gated item at the head does not block a later completion`() {
        val queue = OutboxPolicy.queue(
            listOf(item(1, OutboxKind.CreateEvent), item(2, OutboxKind.Completion)),
            OutboxLane.Free,
        )

        assertEquals(listOf(2L), queue.map { it.id })
    }

    @Test
    fun `each lane drains in the order it was queued`() {
        val queue = OutboxPolicy.queue(
            listOf(
                item(3, OutboxKind.UpdateEvent),
                item(1, OutboxKind.CreateEvent),
                item(2, OutboxKind.DeleteEvent),
            ),
            OutboxLane.Gated,
        )

        assertEquals(listOf(1L, 2L, 3L), queue.map { it.id })
    }

    @Test
    fun `a failed item is not queued again on its own`() {
        val queue = OutboxPolicy.queue(
            listOf(item(1, OutboxKind.Completion, state = OutboxState.FAILED)),
            OutboxLane.Free,
        )

        assertTrue(queue.isEmpty())
    }

    @Test
    fun `a gated refusal asks for the code and never retries by itself`() {
        val verdict = OutboxPolicy.verdict(
            ApiResult.Failure("Código inválido", gated = true, status = 400),
            attempts = 0,
        )

        assertEquals(Verdict.NeedsCode, verdict)
        assertTrue(OutboxPolicy.stopsTheLane(verdict))
    }

    @Test
    fun `a lost session stops everything`() {
        val verdict = OutboxPolicy.verdict(
            ApiResult.Failure("Sessão expirada.", unauthorized = true, status = 401),
            attempts = 0,
        )

        assertEquals(Verdict.SessionLost, verdict)
        assertTrue(OutboxPolicy.stopsTheLane(verdict))
    }

    @Test
    fun `being offline parks the lane without spending an attempt`() {
        val verdict = OutboxPolicy.verdict(ApiResult.Failure("Sem conexão", offline = true), attempts = 3)

        assertEquals(Verdict.Offline, verdict)
        assertTrue(OutboxPolicy.stopsTheLane(verdict))
    }

    @Test
    fun `a server error is worth retrying`() {
        assertEquals(
            Verdict.Retry,
            OutboxPolicy.verdict(ApiResult.Failure("Erro interno", status = 500), attempts = 0),
        )
    }

    @Test
    fun `too many requests is worth retrying`() {
        assertEquals(
            Verdict.Retry,
            OutboxPolicy.verdict(ApiResult.Failure("Muitas ações seguidas.", status = 429), attempts = 0),
        )
    }

    @Test
    fun `a rejected payload dies instead of looping`() {
        val verdict = OutboxPolicy.verdict(ApiResult.Failure("Data inválida.", status = 422), attempts = 0)

        assertEquals(Verdict.Dead("Data inválida."), verdict)
        assertFalse(OutboxPolicy.stopsTheLane(verdict))
    }

    @Test
    fun `retries stop at the cap`() {
        assertEquals(
            Verdict.Dead("Erro interno"),
            OutboxPolicy.verdict(
                ApiResult.Failure("Erro interno", status = 500),
                attempts = OutboxPolicy.MAX_ATTEMPTS - 1,
            ),
        )
    }
}
