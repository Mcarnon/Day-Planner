package com.example.dayplanner

import android.content.Context

/** 保存用户设置的“日时间节点”，只用于在周视图里画参考线 */
object TimeNodeStore {
    private const val PREFS = "day_planner_prefs"
    private const val KEY_NODES = "time_nodes"

    fun getNodes(context: Context): List<Int> {
        val raw = prefs(context).getString(KEY_NODES, null) ?: return emptyList()
        return raw.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0 until TimeUtils.DAY_END }
            .distinct()
            .sorted()
    }

    fun saveNodes(context: Context, nodes: List<Int>) {
        prefs(context).edit()
            .putString(KEY_NODES, nodes.distinct().sorted().joinToString(","))
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
