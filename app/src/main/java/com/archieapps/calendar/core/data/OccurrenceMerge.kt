package com.archieapps.calendar.core.data

import com.archieapps.calendar.core.net.OccurrenceDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

data class CachedRow(val dto: OccurrenceDto, val pending: Boolean)

data class Patches(
    val occurrences: Map<String, OccurrencePatch> = emptyMap(),
    val series: Map<Int, SeriesPatch> = emptyMap(),
) {
    companion object {
        fun of(occurrences: List<OccurrencePatch>, series: List<SeriesPatch>): Patches = Patches(
            occurrences = occurrences.associateBy { it.occurrenceId },
            series = series.associateBy { it.eventId },
        )
    }
}

object OccurrenceMerge {
    fun apply(
        rows: List<OccurrenceDto>,
        previews: List<OccurrenceDto>,
        patches: Patches,
        unlocked: Boolean,
    ): List<CachedRow> {
        val merged = rows.mapNotNull { row -> row.merge(patches, unlocked) }

        if (previews.isEmpty()) {
            return merged
        }

        val known = merged.mapTo(mutableSetOf()) { it.dto.id }

        return merged + previews.filterNot { known.contains(it.id) }.map { CachedRow(it, pending = true) }
    }

    private fun OccurrenceDto.merge(patches: Patches, unlocked: Boolean): CachedRow? {
        if (requiresCode && !unlocked) {
            return null
        }

        val series = eventId?.let { patches.series[it] }

        if (series?.hidden == true) {
            return null
        }

        val patch = patches.occurrences[id]

        if (patch?.hidden == true) {
            return null
        }

        val edited = series?.fields?.let { withFields(it) } ?: this
        val settled = patch?.completed?.let { edited.copy(completed = it) } ?: edited

        return CachedRow(settled, pending = patch != null || series != null)
    }

    private fun OccurrenceDto.withFields(raw: String): OccurrenceDto {
        val fields = runCatching { Json.parseToJsonElement(raw) as JsonObject }.getOrNull() ?: return this

        return copy(
            title = fields.text("title") ?: title,
            color = fields.text("color") ?: color,
            colorToken = fields.text("colorToken") ?: colorToken,
            priority = fields.text("priority") ?: priority,
            categoryId = fields.number("categoryId") ?: categoryId,
            description = fields.text("description") ?: description,
            requiresCode = fields.flag("requiresCode") ?: requiresCode,
        )
    }

    private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.contentOrNull

    private fun JsonObject.number(key: String): Int? = get(key)?.jsonPrimitive?.intOrNull

    private fun JsonObject.flag(key: String): Boolean? = get(key)?.jsonPrimitive?.booleanOrNull
}
