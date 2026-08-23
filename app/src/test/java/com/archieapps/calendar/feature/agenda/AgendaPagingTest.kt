package com.archieapps.calendar.feature.agenda

import androidx.compose.ui.graphics.Color
import com.archieapps.calendar.feature.calendar.Agency
import com.archieapps.calendar.feature.calendar.CalendarEntry
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgendaPagingTest {
    private val today = LocalDate.of(2026, 8, 21)

    private fun entry(id: String, date: LocalDate, title: String = "Item"): CalendarEntry =
        CalendarEntry(
            id = id,
            eventId = id.substringAfter(':').substringBefore(':').toIntOrNull(),
            title = title,
            date = date,
            clock = null,
            allDay = true,
            color = Color.Unspecified,
            agency = Agency.Mine,
            kind = "event",
            nature = "event",
            completed = false,
            isTask = false,
            categoryName = null,
            note = null,
            description = null,
            endTime = null,
            durationMinutes = 1440,
            priority = "none",
            completedOn = null,
            overridden = false,
            remindersMuted = false,
            recurring = false,
            recurrenceRule = null,
            recurrenceEndsAt = null,
            dueDate = null,
            overdue = false,
            bucket = null,
            streak = null,
            editable = true,
            action = null,
        )

    @Test
    fun `entries group by date preserving server order`() {
        val days = groupEntries(
            listOf(
                entry("event:1:2026-08-21", today),
                entry("event:2:2026-08-21", today),
                entry("event:3:2026-08-23", today.plusDays(2)),
            ),
            today,
        )

        assertEquals(listOf(today, today.plusDays(2)), days.map { it.date })
        assertEquals(2, days.first().entries.size)
        assertEquals(listOf("event:1:2026-08-21", "event:2:2026-08-21"), days.first().entries.map { it.id })
    }

    @Test
    fun `a null cursor ends the list`() {
        assertTrue(agendaExhausted(pages = 1, nextCursor = null, previousCursor = "c1", received = 5))
    }

    @Test
    fun `an empty page repeating the same cursor ends the list`() {
        assertTrue(agendaExhausted(pages = 2, nextCursor = "c1", previousCursor = "c1", received = 0))
    }

    @Test
    fun `an empty page with a new cursor keeps paging`() {
        assertFalse(agendaExhausted(pages = 2, nextCursor = "c2", previousCursor = "c1", received = 0))
    }

    @Test
    fun `a page with rows keeps paging even on the same cursor`() {
        assertFalse(agendaExhausted(pages = 2, nextCursor = "c1", previousCursor = "c1", received = 3))
    }

    @Test
    fun `the page cap stops the list`() {
        assertTrue(agendaExhausted(pages = agendaMaxPages, nextCursor = "c1", previousCursor = "c0", received = 3))
    }

    @Test
    fun `relative captions exist only near today`() {
        assertEquals("hoje", dayCaption(today, today).second)
        assertEquals("amanhã", dayCaption(today.plusDays(1), today).second)
        assertNull(dayCaption(today.plusDays(30), today).second)
        assertEquals("qua, 26 ago", dayCaption(today.plusDays(5), today).first)
    }
}
