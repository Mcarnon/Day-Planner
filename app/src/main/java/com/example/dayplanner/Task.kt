package com.example.dayplanner

enum class RepeatMode(val label: String) {
    NONE("仅一次"),
    DAILY("每天"),
    WEEKLY("每周");

    companion object {
        val labels: Array<String> = entries.map { it.label }.toTypedArray()

        fun fromLabel(label: String): RepeatMode =
            entries.firstOrNull { it.label == label } ?: NONE
    }
}

data class Task(
    val id: Long,
    val content: String,
    val startMinute: Int,
    val endMinute: Int,
    val firstDateKey: String,
    val repeatMode: RepeatMode,
    val cycleId: Long? = null,
    /** 提前多少分钟提醒；负数表示不提醒，0 表示准时提醒 */
    val reminderLeadMinutes: Int = REMINDER_OFF
) {
    val timeRangeText: String
        get() = "${TimeUtils.format(startMinute)} - ${TimeUtils.format(endMinute)}"

    /** 通知里使用的紧凑时间范围，例如 09:00-10:30 */
    val notificationTimeText: String
        get() = "${TimeUtils.format(startMinute)}-${TimeUtils.format(endMinute)}"

    val hasReminder: Boolean
        get() = reminderLeadMinutes >= 0

    /** 事件是否出现在某一天；重复事件由所选周期提供起止日期 */
    fun occursOn(dateKey: String, cycle: ScheduleCycle?): Boolean {
        // 首次日期之前不算出现，避免重复事件“提前”跑到首次日期之前
        if (dateKey < firstDateKey) return false
        // 事件首次日期本身总是显示；周期只约束之后的重复
        if (dateKey == firstDateKey) return true
        if (repeatMode == RepeatMode.NONE) return false
        if (cycle == null) {
            return when (repeatMode) {
                RepeatMode.DAILY -> true
                RepeatMode.WEEKLY -> DateUtils.daysBetween(firstDateKey, dateKey) % 7 == 0
                RepeatMode.NONE -> false
            }
        }
        // 周期不包含首次日期时不允许向外重复，只保留首次日期
        if (!cycle.contains(firstDateKey)) return dateKey == firstDateKey
        if (firstDateKey > cycle.endKey) return false
        val start = maxOf(firstDateKey, cycle.startKey)
        if (dateKey < start || dateKey > cycle.endKey) return false
        return when (repeatMode) {
            RepeatMode.DAILY -> true
            RepeatMode.WEEKLY -> DateUtils.daysBetween(firstDateKey, dateKey) % 7 == 0
            RepeatMode.NONE -> false
        }
    }

    companion object {
        const val REMINDER_OFF = -1
    }
}
