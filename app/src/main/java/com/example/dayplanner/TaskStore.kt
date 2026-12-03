package com.example.dayplanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 事件的本地持久化；和周期共用同一个 SharedPreferences 文件 */
object TaskStore {
    private const val PREFS = "day_planner_prefs"
    private const val KEY_TASKS = "tasks"
    private const val MAX_REMINDER_MINUTES = 10_080

    private val dateKeyPattern = Regex("""\d{4}-\d{2}-\d{2}""")

    fun getTasks(context: Context): List<Task> {
        val raw = prefs(context).getString(KEY_TASKS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val id = obj.optLong("id", 0L)
                val content = obj.optString("content", "").trim()
                val start = obj.optInt("start", -1)
                val end = obj.optInt("end", -1)
                val firstDate = obj.optString("firstDate", "")
                val repeat = RepeatMode.entries.firstOrNull {
                    it.name == obj.optString("repeatMode", "")
                } ?: RepeatMode.NONE
                val cycleId = obj.optLong("cycleId", -1L).takeIf { it >= 0L }
                val reminder = obj.optInt("reminderLeadMinutes", Task.REMINDER_OFF)
                    .coerceIn(Task.REMINDER_OFF, MAX_REMINDER_MINUTES)

                val valid = id != 0L &&
                    content.isNotEmpty() &&
                    start in 0 until TimeUtils.DAY_END &&
                    end in 0..TimeUtils.DAY_END &&
                    end > start &&
                    dateKeyPattern.matches(firstDate)
                if (!valid) return@mapNotNull null

                Task(
                    id = id,
                    content = content,
                    startMinute = start,
                    endMinute = end,
                    firstDateKey = firstDate,
                    repeatMode = repeat,
                    cycleId = cycleId,
                    reminderLeadMinutes = reminder
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveTasks(context: Context, tasks: List<Task>) {
        val array = JSONArray()
        tasks.forEach { task ->
            array.put(
                JSONObject()
                    .put("id", task.id)
                    .put("content", task.content)
                    .put("start", task.startMinute)
                    .put("end", task.endMinute)
                    .put("firstDate", task.firstDateKey)
                    .put("repeatMode", task.repeatMode.name)
                    .put("cycleId", task.cycleId ?: -1L)
                    .put("reminderLeadMinutes", task.reminderLeadMinutes)
            )
        }
        prefs(context).edit().putString(KEY_TASKS, array.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
