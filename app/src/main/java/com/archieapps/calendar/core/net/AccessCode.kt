package com.archieapps.calendar.core.net

import java.time.LocalDate

object AccessCode {
    const val HEADER = "code"

    const val LENGTH = 8

    internal var today: () -> LocalDate = LocalDate::now

    @Volatile
    private var granted: Grant? = null

    val present: Boolean
        get() = fresh() != null

    fun header(): String? = fresh()?.code

    fun remember(value: String) {
        granted = value.takeIf { it.length == LENGTH }?.let { Grant(it, today()) }
    }

    fun forget() {
        granted = null
    }

    fun pairs(): List<Pair<Int, Int>> {
        val digits = (0..9).shuffled()

        return (0 until 10 step 2).map { digits[it] to digits[it + 1] }
    }

    private fun fresh(): Grant? {
        val current = granted ?: return null

        if (current.day == today()) {
            return current
        }

        granted = null

        return null
    }

    private data class Grant(val code: String, val day: LocalDate)
}
