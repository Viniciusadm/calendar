package com.archieapps.calendar.core.data

import com.archieapps.calendar.core.net.OccurrenceDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OccurrenceMergeTest {
    private fun dto(
        id: String,
        eventId: Int? = 1,
        completed: Boolean = false,
        requiresCode: Boolean = false,
        title: String = "Treino",
    ): OccurrenceDto = OccurrenceDto(
        id = id,
        kind = "event",
        nature = "task",
        eventId = eventId,
        seriesDate = "2026-08-23",
        date = "2026-08-23",
        endDate = "2026-08-23",
        startsAt = "2026-08-23",
        endsAt = "2026-08-23",
        timezone = "America/Sao_Paulo",
        title = title,
        color = "blue",
        colorSource = "category",
        completed = completed,
        requiresCode = requiresCode,
    )

    @Test
    fun `a completion patch wins over the cached row`() {
        val rows = OccurrenceMerge.apply(
            rows = listOf(dto("event:1:2026-08-23")),
            previews = emptyList(),
            patches = Patches.of(
                listOf(OccurrencePatch("event:1:2026-08-23", completed = true, outboxId = 7)),
                emptyList(),
            ),
            unlocked = true,
        )

        assertTrue(rows.single().dto.completed)
        assertTrue(rows.single().pending)
    }

    @Test
    fun `a hidden occurrence disappears from the list`() {
        val rows = OccurrenceMerge.apply(
            rows = listOf(dto("event:1:2026-08-23"), dto("event:2:2026-08-23", eventId = 2)),
            previews = emptyList(),
            patches = Patches.of(
                listOf(OccurrencePatch("event:1:2026-08-23", hidden = true, outboxId = 7)),
                emptyList(),
            ),
            unlocked = true,
        )

        assertEquals(listOf("event:2:2026-08-23"), rows.map { it.dto.id })
    }

    @Test
    fun `hiding a series hides every occurrence of it`() {
        val rows = OccurrenceMerge.apply(
            rows = listOf(
                dto("event:1:2026-08-23"),
                dto("event:1:2026-08-24"),
                dto("event:2:2026-08-23", eventId = 2),
            ),
            previews = emptyList(),
            patches = Patches.of(emptyList(), listOf(SeriesPatch(eventId = 1, hidden = true, outboxId = 7))),
            unlocked = true,
        )

        assertEquals(listOf("event:2:2026-08-23"), rows.map { it.dto.id })
    }

    @Test
    fun `a queued edit paints the fields it knows`() {
        val rows = OccurrenceMerge.apply(
            rows = listOf(dto("event:1:2026-08-23")),
            previews = emptyList(),
            patches = Patches.of(
                emptyList(),
                listOf(
                    SeriesPatch(
                        eventId = 1,
                        fields = """{"title":"Treino de perna","priority":"high","categoryId":4}""",
                        outboxId = 7,
                    )
                ),
            ),
            unlocked = true,
        )

        val row = rows.single()

        assertEquals("Treino de perna", row.dto.title)
        assertEquals("high", row.dto.priority)
        assertEquals(4, row.dto.categoryId)
        assertTrue(row.pending)
    }

    @Test
    fun `protected rows stay hidden while the app is locked`() {
        val rows = listOf(dto("event:1:2026-08-23", requiresCode = true), dto("event:2:2026-08-23", eventId = 2))

        assertEquals(
            listOf("event:2:2026-08-23"),
            OccurrenceMerge.apply(rows, emptyList(), Patches(), unlocked = false).map { it.dto.id },
        )

        assertEquals(
            2,
            OccurrenceMerge.apply(rows, emptyList(), Patches(), unlocked = true).size,
        )
    }

    @Test
    fun `previews land at the end marked as pending`() {
        val rows = OccurrenceMerge.apply(
            rows = listOf(dto("event:1:2026-08-23")),
            previews = listOf(dto("local:-1:2026-08-23", eventId = -1, title = "Comprar pão")),
            patches = Patches(),
            unlocked = true,
        )

        assertEquals(listOf("event:1:2026-08-23", "local:-1:2026-08-23"), rows.map { it.dto.id })
        assertFalse(rows.first().pending)
        assertTrue(rows.last().pending)
    }

    @Test
    fun `a preview already served by the server is not duplicated`() {
        val rows = OccurrenceMerge.apply(
            rows = listOf(dto("event:1:2026-08-23")),
            previews = listOf(dto("event:1:2026-08-23")),
            patches = Patches(),
            unlocked = true,
        )

        assertEquals(1, rows.size)
        assertFalse(rows.single().pending)
    }

    @Test
    fun `a row with no patch is not marked pending`() {
        val rows = OccurrenceMerge.apply(
            rows = listOf(dto("event:1:2026-08-23")),
            previews = emptyList(),
            patches = Patches(),
            unlocked = true,
        )

        assertFalse(rows.single().pending)
    }
}
