package com.archieapps.calendar.core.data

object QuerySignature {
    const val TASKS = "tasks"
    const val TASK_SUMMARY = "tasks/summary"
    const val WINDOW = "window"
    const val DAY_FILL = "day-fill"
    const val AGENDA = "agenda"

    fun of(route: String, params: Map<String, String?>): String {
        val body = params.entries
            .filter { !it.value.isNullOrBlank() }
            .sortedBy { it.key }
            .joinToString("&") { "${it.key}=${it.value}" }

        return if (body.isEmpty()) route else "$route?$body"
    }

    fun family(route: String): String = "$route%"
}
