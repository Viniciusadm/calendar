package com.archieapps.calendar.core.outbox

import com.archieapps.calendar.core.data.OutboxItem
import com.archieapps.calendar.core.data.OutboxState
import com.archieapps.calendar.core.net.AccessCode
import com.archieapps.calendar.core.net.ApiResult
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OutboxFlusherTest {
    private val outbox = FakeOutboxDao()
    private val patches = FakePatchDao()
    private val occurrences = FakeOccurrenceDao()

    private val day = LocalDate.of(2026, 8, 23)

    @Before
    fun unlock() {
        AccessCode.today = { day }
        AccessCode.remember("12345678")
    }

    @After
    fun reset() {
        AccessCode.forget()
        AccessCode.today = LocalDate::now
    }

    private fun flusher(
        online: Boolean = true,
        answer: (SubmitCall) -> ApiResult<JsonObject>,
    ): Pair<OutboxFlusher, FakeSubmitter> {
        val submitter = FakeSubmitter(answer)

        return OutboxFlusher(submitter, outbox, patches, occurrences) { online } to submitter
    }

    private suspend fun queue(
        kind: OutboxKind,
        method: String = "PATCH",
        path: String = "/api/calendar/occurrences/event:1:2026-08-23/completion",
        targetId: String? = null,
        localEventId: Int? = null,
    ): Long = outbox.insert(
        OutboxItem(
            kind = kind.name,
            method = method,
            path = path,
            clientToken = "token",
            targetId = targetId,
            localEventId = localEventId,
            label = "envio",
            createdAt = 1,
        )
    )

    @Test
    fun `a sent item leaves the queue and releases its patch`() = runTest {
        val id = queue(OutboxKind.Completion)
        val (flusher, submitter) = flusher { ApiResult.Ok(JsonObject(emptyMap())) }

        val report = flusher.drain(OutboxLane.Free)

        assertEquals(1, report.sent)
        assertTrue(outbox.items.isEmpty())
        assertEquals(listOf(id), patches.released)
        assertEquals(1, submitter.calls.size)
        assertEquals(1, occurrences.staleCalls)
    }

    @Test
    fun `the gated lane never touches the network without the code`() = runTest {
        AccessCode.forget()
        queue(OutboxKind.DeleteEvent, method = "DELETE", path = "/api/calendar/events/9")

        val (flusher, submitter) = flusher { ApiResult.Ok(JsonObject(emptyMap())) }

        val report = flusher.drain(OutboxLane.Gated)

        assertTrue(report.needsCode)
        assertEquals(0, submitter.calls.size)
        assertEquals(OutboxState.PENDING, outbox.items.single().state)
        assertEquals(0, outbox.items.single().attempts)
    }

    @Test
    fun `a gated refusal forgets the code and stops after the first item`() = runTest {
        queue(OutboxKind.DeleteEvent, method = "DELETE", path = "/api/calendar/events/9")
        queue(OutboxKind.DeleteEvent, method = "DELETE", path = "/api/calendar/events/10")

        val (flusher, submitter) = flusher {
            ApiResult.Failure("Código inválido", gated = true, status = 400)
        }

        val report = flusher.drain(OutboxLane.Gated)

        assertTrue(report.needsCode)
        assertEquals(1, submitter.calls.size)
        assertFalse(AccessCode.present)
        assertEquals(2, outbox.items.size)
        assertTrue(outbox.items.all { it.state == OutboxState.PENDING })
    }

    @Test
    fun `being offline parks the queue untouched`() = runTest {
        queue(OutboxKind.Completion)

        val (flusher, submitter) = flusher { ApiResult.Failure("Sem conexão", offline = true) }

        val report = flusher.drain(OutboxLane.Free)

        assertTrue(report.stalled)
        assertEquals(0, report.sent)
        assertEquals(1, submitter.calls.size)
        assertEquals(0, outbox.items.single().attempts)
        assertEquals(0, occurrences.staleCalls)
    }

    @Test
    fun `a server error keeps the item and counts an attempt`() = runTest {
        queue(OutboxKind.Completion)

        val (flusher, _) = flusher { ApiResult.Failure("Erro interno", status = 500) }

        flusher.drain(OutboxLane.Free)

        assertEquals(1, outbox.items.single().attempts)
        assertEquals(OutboxState.PENDING, outbox.items.single().state)
    }

    @Test
    fun `a rejected item is kept as failed with its reason`() = runTest {
        queue(OutboxKind.Completion)

        val (flusher, _) = flusher { ApiResult.Failure("Este evento não é uma tarefa.", status = 422) }

        val report = flusher.drain(OutboxLane.Free)

        assertEquals(1, report.dead)
        assertEquals(OutboxState.FAILED, outbox.items.single().state)
        assertEquals("Este evento não é uma tarefa.", outbox.items.single().lastError)
    }

    @Test
    fun `a created event hands its real id to the writes waiting on it`() = runTest {
        queue(
            kind = OutboxKind.CreateEvent,
            method = "POST",
            path = "/api/calendar/events",
            targetId = "-1",
        )
        val dependent = queue(
            kind = OutboxKind.UpdateEvent,
            method = "PUT",
            path = "/api/calendar/events/-1",
            targetId = "-1",
            localEventId = -1,
        )

        val (flusher, _) = flusher { call ->
            if (call.method == "POST") {
                ApiResult.Ok(Json.parseToJsonElement("""{"success":true,"body":{"id":77}}""") as JsonObject)
            } else {
                ApiResult.Ok(JsonObject(emptyMap()))
            }
        }

        val report = flusher.drain(OutboxLane.Gated)

        assertEquals(2, report.sent)
        assertTrue(outbox.items.isEmpty())
        assertTrue(patches.released.contains(dependent))
    }

    @Test
    fun `a creation that dies takes its dependents with it`() = runTest {
        queue(
            kind = OutboxKind.CreateEvent,
            method = "POST",
            path = "/api/calendar/events",
            targetId = "-1",
        )
        queue(
            kind = OutboxKind.UpdateEvent,
            method = "PUT",
            path = "/api/calendar/events/-1",
            targetId = "-1",
            localEventId = -1,
        )

        val (flusher, submitter) = flusher { ApiResult.Failure("Regra de recorrência inválida.", status = 422) }

        val report = flusher.drain(OutboxLane.Gated)

        assertEquals(1, report.dead)
        assertEquals(1, submitter.calls.size)
        assertEquals(2, outbox.items.size)
        assertTrue(outbox.items.all { it.state == OutboxState.FAILED })
    }

    @Test
    fun `a confirmed completion is written into the cached row before the patch goes away`() = runTest {
        occurrences.payloads["event:1:2026-08-23"] =
            """{"id":"event:1:2026-08-23","completed":false,"title":"Treino"}"""

        outbox.insert(
            OutboxItem(
                kind = OutboxKind.Completion.name,
                method = "PATCH",
                path = "/api/calendar/occurrences/event:1:2026-08-23/completion",
                payload = """{"completed":true}""",
                clientToken = "token",
                targetId = "event:1:2026-08-23",
                label = "Concluir tarefa",
                createdAt = 1,
            )
        )

        val (flusher, _) = flusher { ApiResult.Ok(JsonObject(emptyMap())) }

        flusher.drain(OutboxLane.Free)

        assertTrue(occurrences.payloads.getValue("event:1:2026-08-23").contains("\"completed\":true"))
    }

    @Test
    fun `without a network the gated lane parks instead of asking for the code`() = runTest {
        AccessCode.forget()
        queue(OutboxKind.CreateEvent, method = "POST", path = "/api/calendar/events", targetId = "-1")

        val (flusher, submitter) = flusher(online = false) { ApiResult.Ok(JsonObject(emptyMap())) }

        val report = flusher.drain(OutboxLane.Gated)

        assertTrue(report.stalled)
        assertFalse(report.needsCode)
        assertTrue(submitter.calls.isEmpty())
        assertEquals(OutboxState.PENDING, outbox.items.single().state)
    }

    @Test
    fun `nothing queued means no network call at all`() = runTest {
        val (flusher, submitter) = flusher { ApiResult.Ok(JsonObject(emptyMap())) }

        val report = flusher.drain(OutboxLane.Free)

        assertEquals(0, report.sent)
        assertFalse(report.needsCode)
        assertTrue(submitter.calls.isEmpty())
        assertNull(outbox.items.firstOrNull())
    }
}
