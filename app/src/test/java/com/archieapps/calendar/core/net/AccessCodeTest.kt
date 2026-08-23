package com.archieapps.calendar.core.net

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessCodeTest {
    private var day = LocalDate.of(2026, 8, 23)

    @After
    fun reset() {
        AccessCode.forget()
        AccessCode.today = LocalDate::now
    }

    @Test
    fun `serves the code on the day it was granted`() {
        pretend()
        AccessCode.remember("12345678")

        assertTrue(AccessCode.present)
        assertEquals("12345678", AccessCode.header())
    }

    @Test
    fun `forgets the code when the day turns`() {
        pretend()
        AccessCode.remember("12345678")

        day = day.plusDays(1)

        assertFalse(AccessCode.present)
        assertNull(AccessCode.header())
    }

    @Test
    fun `refuses a code of the wrong length`() {
        pretend()
        AccessCode.remember("1234")

        assertFalse(AccessCode.present)
        assertNull(AccessCode.header())
    }

    private fun pretend() {
        AccessCode.today = { day }
    }
}
