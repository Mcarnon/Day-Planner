package com.example.dayplanner

import java.util.Locale

object TimeUtils {
    const val DAY_END = 24 * 60

    fun format(minute: Int): String {
        if (minute >= DAY_END) return "24:00"
        val hour = minute / 60
        val min = minute % 60
        return String.format(Locale.getDefault(), "%02d:%02d", hour, min)
    }
}
