package com.example.dayplanner

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

object
DateUtils {
    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val shortFormat = SimpleDateFormat("M月d日", Locale.getDefault())

    fun key(cal: Calendar): String = dateKeyFormat.format(cal.time)

    fun parse(key: String): Calendar {
        val cal = Calendar.getInstance()
        runCatching { dateKeyFormat.parse(key) }.getOrNull()?.let { cal.time = it }
        return cal
    }

    fun addDays(key: String, days: Int): String {
        val cal = parse(key)
        cal.add(Calendar.DAY_OF_MONTH, days)
        return key(cal)
    }

    fun daysBetween(fromKey: String, toKey: String): Int {
        val from = parse(fromKey).apply {
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val to = parse(toKey).apply {
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return Math.round((to.timeInMillis - from.timeInMillis) / 86_400_000.0).toInt()
    }

    fun shortLabel(key: String): String = shortFormat.format(parse(key).time)

    fun weekStart(key: String): String {
        val cal = parse(key)
        val offsetFromMonday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
        cal.add(Calendar.DAY_OF_MONTH, -offsetFromMonday)
        return key(cal)
    }
}
