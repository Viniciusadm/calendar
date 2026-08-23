package com.archieapps.calendar.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncGateTest {
    @Test
    fun `an unchanged fingerprint map touches nothing`() {
        val map = mapOf("events" to "a", "categories" to "b")

        assertTrue(touchedDomains(map, map).isEmpty())
    }

    @Test
    fun `only the domains that moved are reported`() {
        val previous = mapOf("events" to "a", "categories" to "b", "people" to "c")
        val current = mapOf("events" to "a", "categories" to "z", "people" to "c")

        assertEquals(setOf("categories"), touchedDomains(previous, current))
    }

    @Test
    fun `the projection sources count as watched domains`() {
        val previous = mapOf("people" to "a", "episodes" to "b", "questions" to "c", "answers" to "d")
        val current = mapOf("people" to "z", "episodes" to "b", "questions" to "y", "answers" to "d")

        assertEquals(setOf("people", "questions"), touchedDomains(previous, current))
    }

    @Test
    fun `domains the app does not read are ignored`() {
        val previous = mapOf("events" to "a", "goals" to "b")
        val current = mapOf("events" to "a", "goals" to "z")

        assertTrue(touchedDomains(previous, current).isEmpty())
    }

    @Test
    fun `a domain seen for the first time counts as touched`() {
        assertEquals(setOf("events"), touchedDomains(emptyMap(), mapOf("events" to "a")))
    }
}
