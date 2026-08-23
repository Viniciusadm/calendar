package com.archieapps.calendar.core.sync

import com.archieapps.calendar.core.data.CachedDocument
import com.archieapps.calendar.core.data.ChronicleDatabase
import com.archieapps.calendar.core.net.ApiResult
import com.archieapps.calendar.core.net.CalendarApi
import kotlinx.serialization.json.Json

sealed interface GateOutcome {
    data object Unchanged : GateOutcome
    data class Changed(val domains: Set<String>) : GateOutcome
    data object Offline : GateOutcome
    data class Failed(val message: String) : GateOutcome
}

val watchedDomains: Set<String> = setOf(
    "events",
    "occurrences",
    "reminders",
    "categories",
    "items",
    "checks",
    "people",
    "episodes",
    "questions",
    "answers",
)

fun touchedDomains(previous: Map<String, String>, current: Map<String, String>): Set<String> =
    current.keys
        .filter { watchedDomains.contains(it) && previous[it] != current[it] }
        .toSet()

class SyncGate(
    private val api: CalendarApi,
    private val db: ChronicleDatabase,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun check(): GateOutcome {
        val result = api.syncState()

        if (result is ApiResult.Failure) {
            return if (result.offline) GateOutcome.Offline else GateOutcome.Failed(result.message)
        }

        val state = (result as ApiResult.Ok).value
        val previous = stored()
        val touched = touchedDomains(previous, state.domains)

        db.documents().upsert(
            CachedDocument(
                key = KEY,
                fetchedAt = System.currentTimeMillis(),
                payload = json.encodeToString(state.domains),
            )
        )

        if (previous.isEmpty()) {
            return GateOutcome.Changed(watchedDomains)
        }

        return if (touched.isEmpty()) GateOutcome.Unchanged else GateOutcome.Changed(touched)
    }

    private suspend fun stored(): Map<String, String> {
        val document = db.documents().once(KEY) ?: return emptyMap()

        return runCatching { json.decodeFromString<Map<String, String>>(document.payload) }
            .getOrDefault(emptyMap())
    }

    private companion object {
        const val KEY = "sync-domains"
    }
}
