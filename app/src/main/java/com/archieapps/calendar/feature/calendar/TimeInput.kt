package com.archieapps.calendar.feature.calendar

object TimeInput {
    private const val LENGTH = 4

    fun accept(previous: String, typed: String): String {
        val digits = typed.filter { it in '0'..'9' }

        if (digits.length <= previous.length) {
            return digits
        }

        val padded = if (digits.first() > '2' && digits.length < LENGTH) "0$digits" else digits

        return if (isPossible(padded)) padded else previous
    }

    fun complete(digits: String): String? {
        if (digits.isEmpty()) {
            return null
        }

        val hour = if (digits.length == 1) "0$digits" else digits.take(2)
        val minute = digits.drop(2).padEnd(2, '0')

        return if (isPossible(hour + minute)) "$hour:$minute" else null
    }

    private fun isPossible(digits: String): Boolean {
        if (digits.length > LENGTH) {
            return false
        }

        val hourFits = if (digits.length == 1) digits <= "2" else digits.take(2) <= "23"

        return hourFits && digits.drop(2).take(1) <= "5"
    }
}
