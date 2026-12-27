package com.archieapps.calendar.feature.calendar

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeInputTest {
    private fun type(keys: String): String = keys.fold("") { digits, key -> TimeInput.accept(digits, digits + key) }

    @Test
    fun `four digits become a time`() {
        assertEquals("19:30", TimeInput.complete(type("1930")))
    }

    @Test
    fun `an hour that starts above two gains a leading zero`() {
        assertEquals("09", type("9"))
        assertEquals("09:30", TimeInput.complete(type("930")))
    }

    @Test
    fun `impossible digits and extra digits are ignored`() {
        assertEquals("2", type("29"))
        assertEquals("19", type("197"))
        assertEquals("1930", type("19305"))
    }

    @Test
    fun `separators are dropped from pasted text`() {
        assertEquals("1930", TimeInput.accept("", "19:30"))
    }

    @Test
    fun `deleting is always allowed`() {
        assertEquals("930", TimeInput.accept("1930", "930"))
        assertEquals("", TimeInput.accept("1", ""))
    }

    @Test
    fun `a partial time is completed and an invalid one is refused`() {
        assertEquals("01:00", TimeInput.complete("1"))
        assertEquals("19:00", TimeInput.complete("19"))
        assertEquals("19:30", TimeInput.complete("193"))
        assertEquals(null, TimeInput.complete("930"))
        assertEquals(null, TimeInput.complete(""))
    }
}
