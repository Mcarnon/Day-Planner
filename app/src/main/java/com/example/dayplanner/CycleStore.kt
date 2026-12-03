package com.example.dayplanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 保存用户定义的多个重复周期 */
object CycleStore {
    private const val PREFS = "day_planner_prefs"
    private const val KEY_CYCLES = "schedule_cycles"

    fun getCycles(context: Context): List<ScheduleCycle> {
        val raw = prefs(context).getString(KEY_CYCLES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val id = obj.optLong("id", 0L)
                val name = obj.optString("name", "").trim()
                val start = obj.optString("start", "")
                val end = obj.optString("end", "")
                if (id == 0L || name.isEmpty() || start.isEmpty() || end.isEmpty() || start > end) {
                    null
                } else {
                    ScheduleCycle(id, name, start, end)
                }
            }.sortedBy { it.startKey }
        }.getOrDefault(emptyList())
    }

    fun saveCycles(context: Context, cycles: List<ScheduleCycle>) {
        val array = JSONArray()
        cycles.forEach { cycle ->
            array.put(
                JSONObject()
                    .put("id", cycle.id)
                    .put("name", cycle.name)
                    .put("start", cycle.startKey)
                    .put("end", cycle.endKey)
            )
        }
        prefs(context).edit().putString(KEY_CYCLES, array.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
