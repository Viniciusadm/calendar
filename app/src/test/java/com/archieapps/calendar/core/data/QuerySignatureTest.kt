package com.archieapps.calendar.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class QuerySignatureTest {
    @Test
    fun `the order of the parameters does not change the key`() {
        val first = QuerySignature.of("tasks", mapOf("filter" to "today", "q" to "gym"))
        val second = QuerySignature.of("tasks", mapOf("q" to "gym", "filter" to "today"))

        assertEquals(first, second)
    }

    @Test
    fun `blank and null parameters are dropped`() {
        assertEquals(
            QuerySignature.of("tasks", mapOf("filter" to "today")),
            QuerySignature.of("tasks", mapOf("filter" to "today", "q" to null, "categories" to "")),
        )
    }

    @Test
    fun `a route with no parameters keeps its bare name`() {
        assertEquals("tasks", QuerySignature.of("tasks", mapOf("q" to null)))
    }

    @Test
    fun `different values give different keys`() {
        assertNotEquals(
            QuerySignature.of("tasks", mapOf("filter" to "today")),
            QuerySignature.of("tasks", mapOf("filter" to "overdue")),
        )
    }

    @Test
    fun `the same parameters on different routes do not collide`() {
        assertNotEquals(
            QuerySignature.of(QuerySignature.WINDOW, mapOf("start" to "2026-08-01")),
            QuerySignature.of(QuerySignature.DAY_FILL, mapOf("start" to "2026-08-01")),
        )
    }

    @Test
    fun `task queries with the same filters share a signature`() {
        val key = TaskQuery(filter = "today", categories = "1,2")

        assertEquals(key.signature(), TaskQuery(filter = "today", categories = "1,2").signature())
        assertNotEquals(key.signature(), key.summarySignature())
    }
}
