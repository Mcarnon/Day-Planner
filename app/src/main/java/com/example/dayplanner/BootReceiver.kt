package com.example.dayplanner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 开机、App 更新、系统时间/时区变化后，用本地保存的事件重新安排提醒。
 * AlarmManager 里的闹钟在重启后会全部清空，所以必须在这里补排。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                val tasks = TaskStore.getTasks(context)
                val cycles = CycleStore.getCycles(context).associateBy { it.id }
                ReminderScheduler.scheduleAll(context, tasks, cycles)
            }
        }
    }
}
