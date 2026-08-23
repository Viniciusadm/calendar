package com.archieapps.calendar.core.outbox

import com.archieapps.calendar.core.data.ChronicleDatabase
import com.archieapps.calendar.core.data.OccurrencePatch
import com.archieapps.calendar.core.data.OutboxItem
import com.archieapps.calendar.core.data.OutboxState
import com.archieapps.calendar.core.data.PendingEvent
import com.archieapps.calendar.core.data.SeriesPatch
import com.archieapps.calendar.core.net.OccurrenceDto
import com.archieapps.calendar.core.net.jsonOf
import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

const val LOCAL_PREFIX = "local:"

private const val FIRST_LOCAL_ID = -1

class OutboxDesk(private val db: ChronicleDatabase) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    suspend fun completion(occurrenceId: String, completed: Boolean): Boolean {
        if (occurrenceId.startsWith(LOCAL_PREFIX)) {
            return false
        }

        val body = jsonOf("completed" to completed).toString()
        val waiting = db.outbox().waitingFor(occurrenceId, OutboxKind.Completion.name, OutboxState.PENDING)

        val outboxId = if (waiting != null) {
            db.outbox().restate(waiting.id, body, OutboxState.PENDING)

            waiting.id
        } else {
            db.outbox().insert(
                item(
                    kind = OutboxKind.Completion,
                    method = "PATCH",
                    path = "/api/calendar/occurrences/$occurrenceId/completion",
                    payload = body,
                    targetId = occurrenceId,
                    label = if (completed) "Concluir tarefa" else "Reabrir tarefa",
                )
            )
        }

        db.patches().upsert(OccurrencePatch(occurrenceId, completed = completed, outboxId = outboxId))

        return true
    }

    suspend fun cancelOccurrence(occurrenceId: String): Boolean {
        if (occurrenceId.startsWith(LOCAL_PREFIX)) {
            return false
        }

        val outboxId = db.outbox().insert(
            item(
                kind = OutboxKind.CancelOccurrence,
                method = "DELETE",
                path = "/api/calendar/occurrences/$occurrenceId",
                targetId = occurrenceId,
                label = "Cancelar ocorrência",
            )
        )

        db.patches().upsert(OccurrencePatch(occurrenceId, hidden = true, outboxId = outboxId))

        return true
    }

    suspend fun resetOccurrence(occurrenceId: String): Boolean {
        if (occurrenceId.startsWith(LOCAL_PREFIX)) {
            return false
        }

        val outboxId = db.outbox().insert(
            item(
                kind = OutboxKind.ResetOccurrence,
                method = "PUT",
                path = "/api/calendar/occurrences/$occurrenceId",
                payload = jsonOf("reset" to true).toString(),
                targetId = occurrenceId,
                label = "Restaurar ocorrência",
            )
        )

        db.patches().upsert(OccurrencePatch(occurrenceId, hidden = false, outboxId = outboxId))

        return true
    }

    suspend fun createEvent(payload: JsonObject, color: String?): Boolean {
        val localId = ((db.patches().lowestLocalId() ?: 0) - 1).coerceAtMost(FIRST_LOCAL_ID)
        val preview = preview(localId, payload, color)
        val token = UUID.randomUUID().toString()

        val outboxId = db.outbox().insert(
            item(
                kind = OutboxKind.CreateEvent,
                method = "POST",
                path = "/api/calendar/events",
                payload = payload.withToken(token).toString(),
                targetId = localId.toString(),
                label = "Criar ${preview.natureLabel()} \"${preview.title}\"",
                clientToken = token,
            )
        )

        db.patches().upsert(
            PendingEvent(
                localId = localId,
                date = preview.date,
                nature = preview.nature,
                preview = json.encodeToString(preview),
                outboxId = outboxId,
            )
        )

        return true
    }

    suspend fun updateEvent(eventId: Int, payload: JsonObject, label: String): Boolean {
        val outboxId = db.outbox().insert(
            item(
                kind = OutboxKind.UpdateEvent,
                method = "PUT",
                path = "/api/calendar/events/$eventId",
                payload = payload.toString(),
                targetId = eventId.toString(),
                localEventId = eventId.takeIf { it < 0 },
                label = label,
            )
        )

        db.patches().upsert(SeriesPatch(eventId = eventId, fields = payload.toString(), outboxId = outboxId))

        return true
    }

    suspend fun deleteEvent(eventId: Int, label: String): Boolean {
        val outboxId = db.outbox().insert(
            item(
                kind = OutboxKind.DeleteEvent,
                method = "DELETE",
                path = "/api/calendar/events/$eventId",
                targetId = eventId.toString(),
                localEventId = eventId.takeIf { it < 0 },
                label = label,
            )
        )

        db.patches().upsert(SeriesPatch(eventId = eventId, hidden = true, outboxId = outboxId))

        return true
    }

    suspend fun category(
        kind: OutboxKind,
        method: String,
        path: String,
        payload: JsonObject?,
        query: Map<String, String>,
        label: String,
    ): Boolean {
        val token = UUID.randomUUID().toString()
        val body = if (kind == OutboxKind.CreateCategory) payload?.withToken(token) else payload

        db.outbox().insert(
            item(
                kind = kind,
                method = method,
                path = path,
                payload = body?.toString(),
                query = query.takeIf { it.isNotEmpty() }?.let { map ->
                    jsonOf(*map.map { it.key to (it.value as Any?) }.toTypedArray()).toString()
                },
                label = label,
                clientToken = token,
            )
        )

        return true
    }

    private fun item(
        kind: OutboxKind,
        method: String,
        path: String,
        payload: String? = null,
        query: String? = null,
        targetId: String? = null,
        localEventId: Int? = null,
        label: String,
        clientToken: String = UUID.randomUUID().toString(),
    ): OutboxItem = OutboxItem(
        kind = kind.name,
        method = method,
        path = path,
        query = query,
        payload = payload,
        clientToken = clientToken,
        targetId = targetId,
        localEventId = localEventId,
        label = label,
        createdAt = System.currentTimeMillis(),
    )

    private fun preview(localId: Int, payload: JsonObject, color: String?): OccurrenceDto {
        val date = payload.text("date") ?: LocalDate.now().toString()
        val nature = payload.text("nature") ?: "event"

        return OccurrenceDto(
            id = "$LOCAL_PREFIX$localId:$date",
            kind = "event",
            nature = nature,
            eventId = localId,
            seriesDate = date,
            date = date,
            endDate = date,
            time = payload.text("time"),
            allDay = payload.flag("allDay") ?: true,
            durationMinutes = payload.number("durationMinutes") ?: DAY_MINUTES,
            startsAt = date,
            endsAt = date,
            timezone = "",
            title = payload.text("title").orEmpty(),
            description = payload.text("description"),
            color = color.orEmpty(),
            colorSource = "local",
            priority = payload.text("priority") ?: "none",
            categoryId = payload.number("categoryId"),
            recurring = payload.text("recurrence") != null,
            editable = false,
        )
    }

    private fun JsonObject.withToken(token: String): JsonObject =
        JsonObject(this + ("clientToken" to JsonPrimitive(token)))

    private fun OccurrenceDto.natureLabel(): String = if (nature == "task") "tarefa" else "evento"

    private fun JsonObject.text(key: String): String? =
        get(key)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.number(key: String): Int? = get(key)?.jsonPrimitive?.intOrNull

    private fun JsonObject.flag(key: String): Boolean? = get(key)?.jsonPrimitive?.booleanOrNull

    private companion object {
        const val DAY_MINUTES = 1440
    }
}
