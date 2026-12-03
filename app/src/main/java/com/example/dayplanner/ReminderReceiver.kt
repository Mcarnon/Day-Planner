package com.example.dayplanner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 接收提醒闹钟：弹通知，并给重复事件续上下一次提醒 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderScheduler.ACTION_REMIND) return

        val task = ReminderScheduler.taskFrom(intent) ?: return
        val dateKey = ReminderScheduler.dateFrom(intent) ?: return

        ReminderScheduler.showNotification(context, task, dateKey)
        ReminderScheduler.scheduleFollowing(context, task, ReminderScheduler.cycleFrom(intent), dateKey)
    }
}
