package com.archieapps.calendar.core.outbox

import android.util.Log
import com.archieapps.calendar.core.data.OccurrenceDao
import com.archieapps.calendar.core.data.OutboxDao
import com.archieapps.calendar.core.data.OutboxItem
import com.archieapps.calendar.core.data.OutboxState
import com.archieapps.calendar.core.data.PatchDao
import com.archieapps.calendar.core.net.AccessCode
import com.archieapps.calendar.core.net.ApiResult
import com.archieapps.calendar.core.net.Submitter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class FlushReport(
    val sent: Int = 0,
    val stalled: Boolean = false,
    val needsCode: Boolean = false,
    val sessionLost: Boolean = false,
    val dead: Int = 0,
) {
    val touched: Boolean get() = sent > 0 || dead > 0
}

class OutboxFlusher(
    private val api: Submitter,
    private val outbox: OutboxDao,
    private val patches: PatchDao,
    private val occurrences: OccurrenceDao,
    private val online: () -> Boolean = { true },
) {
    suspend fun drain(lane: OutboxLane): FlushReport = gate.withLock { sweep(lane) }

    private suspend fun sweep(lane: OutboxLane): FlushReport {
        val waiting = OutboxPolicy.queue(outbox.byState(OutboxState.PENDING), lane)

        if (waiting.isEmpty()) {
            return FlushReport()
        }

        if (!online()) {
            return FlushReport(stalled = true)
        }

        if (lane == OutboxLane.Gated && !AccessCode.present) {
            return FlushReport(needsCode = true)
        }

        var report = FlushReport()

        for (queued in waiting) {
            val item = outbox.one(queued.id) ?: continue

            if (item.state != OutboxState.PENDING) {
                continue
            }

            val verdict = pass(item)

            report = fold(report, verdict)

            if (OutboxPolicy.stopsTheLane(verdict)) {
                break
            }
        }

        if (report.touched) {
            occurrences.markEverythingStale()
        }

        return report
    }

    private suspend fun pass(item: OutboxItem): Verdict {
        if (item.localEventId != null) {
            outbox.mark(item.id, OutboxState.FAILED, ORPHANED)

            return Verdict.Dead(ORPHANED)
        }

        return when (val result = api.submit(item.method, item.path, item.queryMap(), item.body())) {
            is ApiResult.Ok -> {
                settle(item, result.value)

                Verdict.Sent
            }

            is ApiResult.Failure -> fail(item, result)
        }
    }

    private suspend fun fail(item: OutboxItem, failure: ApiResult.Failure): Verdict {
        val verdict = OutboxPolicy.verdict(failure, item.attempts)

        when (verdict) {
            is Verdict.Retry -> outbox.retryLater(item.id, item.attempts + 1, failure.message)

            is Verdict.NeedsCode -> AccessCode.forget()

            is Verdict.Dead -> {
                outbox.mark(item.id, OutboxState.FAILED, failure.message)
                orphanDependents(item)
            }

            else -> Unit
        }

        Log.w(TAG, "envio ${item.kind} parou em ${item.path}: ${failure.message}")

        return verdict
    }

    private suspend fun settle(item: OutboxItem, response: JsonObject) {
        when (OutboxKind.of(item.kind)) {
            OutboxKind.CreateEvent -> adopt(item, response)
            OutboxKind.Completion -> stamp(item)
            else -> Unit
        }

        patches.release(item.id)
        outbox.delete(item.id)
    }

    private suspend fun stamp(item: OutboxItem) {
        val id = item.targetId ?: return
        val confirmed = item.body()?.get(COMPLETED)?.jsonPrimitive?.booleanOrNull ?: return
        val cached = occurrences.payloadOf(id) ?: return

        val next = runCatching {
            val row = Json.parseToJsonElement(cached) as JsonObject

            JsonObject(row + (COMPLETED to JsonPrimitive(confirmed))).toString()
        }.getOrNull() ?: return

        occurrences.restamp(id, next)
    }

    private suspend fun adopt(item: OutboxItem, response: JsonObject) {
        val localId = item.targetId?.toIntOrNull() ?: return
        val realId = response["body"]?.jsonObject?.get("id")?.jsonPrimitive?.intOrNull ?: return

        outbox.byState(OutboxState.PENDING)
            .filter { it.localEventId == localId }
            .forEach { waiting ->
                outbox.rewritePath(waiting.id, waiting.path.replace(localId.toString(), realId.toString()))
            }
    }

    private suspend fun orphanDependents(item: OutboxItem) {
        if (OutboxKind.of(item.kind) != OutboxKind.CreateEvent) {
            return
        }

        item.targetId?.toIntOrNull()?.let { outbox.killDependents(it, OutboxState.FAILED, ORPHANED) }
    }

    private fun fold(report: FlushReport, verdict: Verdict): FlushReport = when (verdict) {
        is Verdict.Sent -> report.copy(sent = report.sent + 1)
        is Verdict.Retry -> report
        is Verdict.Offline -> report.copy(stalled = true)
        is Verdict.NeedsCode -> report.copy(needsCode = true)
        is Verdict.SessionLost -> report.copy(sessionLost = true)
        is Verdict.Dead -> report.copy(dead = report.dead + 1)
    }

    private fun OutboxItem.queryMap(): Map<String, String> {
        val raw = query ?: return emptyMap()

        return runCatching {
            (Json.parseToJsonElement(raw) as JsonObject).mapValues { it.value.jsonPrimitive.content }
        }.getOrDefault(emptyMap())
    }

    private fun OutboxItem.body(): JsonObject? {
        val raw = payload ?: return null

        return runCatching { Json.parseToJsonElement(raw) as JsonObject }.getOrNull()
    }

    private companion object {
        val gate = Mutex()

        const val TAG = "ChronicleOutbox"

        const val COMPLETED = "completed"

        const val ORPHANED = "A criação desta linha não subiu, então esta alteração foi descartada."
    }
}
