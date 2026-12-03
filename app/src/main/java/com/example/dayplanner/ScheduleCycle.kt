package com.example.dayplanner

data class ScheduleCycle(
    val id: Long,
    val name: String,
    val startKey: String,
    val endKey: String
) {
    fun contains(dateKey: String): Boolean = dateKey in startKey..endKey

    val weekCount: Int
        get() = (DateUtils.daysBetween(startKey, endKey) / 7) + 1
}
