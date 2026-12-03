package com.example.dayplanner

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Calendar

/**
 * 负责给事件安排“开始前提醒”。
 *
 * 每当天提醒触发一次（[ReminderReceiver]），通知里只放事件内容与时间范围，
 * 重复事件会在触发后自动安排下一次，因此一次只需要挂一个闹钟。
 */
object ReminderScheduler {

    const val CHANNEL_ID = "event_reminders_v2"
    const val ACTION_REMIND = "com.example.dayplanner.action.REMIND"
    const val EXTRA_OPEN_DATE = "com.example.dayplanner.extra.OPEN_DATE"

    private const val LEGACY_CHANNEL_ID = "event_reminders"
    private const val PREFS = "day_planner_reminders"
    private const val KEY_SCHEDULED_CODES = "scheduled_codes"
    private const val MAX_SCAN_DAYS = 400

    private const val EXTRA_TASK_ID = "task_id"
    private const val EXTRA_CONTENT = "content"
    private const val EXTRA_START_MINUTE = "start_minute"
    private const val EXTRA_END_MINUTE = "end_minute"
    private const val EXTRA_FIRST_DATE = "first_date"
    private const val EXTRA_REPEAT_MODE = "repeat_mode"
    private const val EXTRA_CYCLE_ID = "cycle_id"
    private const val EXTRA_CYCLE_START = "cycle_start"
    private const val EXTRA_CYCLE_END = "cycle_end"
    private const val EXTRA_LEAD_MINUTES = "lead_minutes"
    private const val EXTRA_OCCURRENCE_DATE = "occurrence_date"

    private data class Occurrence(val dateKey: String, val triggerAtMillis: Long)

    /** 创建高优先级通知渠道；重复调用无副作用 */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // 旧渠道不会自动继承新设置，换成 v2 后用新渠道保证横幅、声音和震动生效
        manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val channel = NotificationChannel(
            CHANNEL_ID,
            "事件提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "日程开始前的提醒，会以顶部横幅弹出"
            setSound(soundUri, audioAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 250, 250)
            enableLights(true)
            lightColor = 0xFF4C7DF0.toInt()
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    /** 按当前事件列表重新安排所有提醒（先清掉旧闹钟，避免重复） */
    fun scheduleAll(
        context: Context,
        tasks: List<Task>,
        cycles: Map<Long, ScheduleCycle>
    ) {
        ensureChannel(context)
        cancelAll(context)
        val now = System.currentTimeMillis()
        tasks.forEach { task ->
            if (!task.hasReminder) return@forEach
            val cycle = task.cycleId?.let { cycles[it] }
            val occurrence = nextOccurrence(task, cycle, now) ?: return@forEach
            schedule(context, task, cycle, occurrence)
        }
    }

    /**
     * 通知触发后，为重复事件安排下一次。
     * 一次性事件不会走到这里。
     */
    fun scheduleFollowing(
        context: Context,
        task: Task,
        cycle: ScheduleCycle?,
        firedDateKey: String
    ) {
        if (!task.hasReminder || task.repeatMode == RepeatMode.NONE) return
        val occurrence = nextOccurrenceAfter(task, cycle, firedDateKey, System.currentTimeMillis())
            ?: return
        schedule(context, task, cycle, occurrence)
    }

    /**
     * 弹出高优先级通知：标题是事件内容，正文是“开始时间-结束时间”。
     * 渠道为高重要性时，系统会以顶部横幅（悬浮通知）展示。
     */
    @SuppressLint("MissingPermission")
    fun showNotification(context: Context, task: Task, dateKey: String): Boolean {
        ensureChannel(context)
        if (!canPostNotifications(context)) return false

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DATE, dateKey)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            task.id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val vibration = longArrayOf(0, 250, 250, 250)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(task.content)
            .setContentText(task.notificationTimeText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(task.notificationTimeText))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setSound(soundUri)
            .setVibrate(vibration)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setTicker(task.content)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .build()

        NotificationManagerCompat.from(context).notify(task.id.hashCode(), notification)
        return true
    }

    /** 立即发一条测试提醒，用来确认通知权限和顶部横幅是否正常 */
    fun showTestNotification(context: Context): Boolean {
        val now = Calendar.getInstance()
        val start = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val end = (start + 60).coerceAtMost(TimeUtils.DAY_END)
        val task = Task(
            id = -1L,
            content = "测试提醒",
            startMinute = start,
            endMinute = end,
            firstDateKey = DateUtils.key(now),
            repeatMode = RepeatMode.NONE,
            reminderLeadMinutes = 0
        )
        return showNotification(context, task, task.firstDateKey)
    }

    fun taskFrom(intent: Intent): Task? {
        val content = intent.getStringExtra(EXTRA_CONTENT) ?: return null
        val firstDate = intent.getStringExtra(EXTRA_FIRST_DATE) ?: return null
        val repeat = RepeatMode.entries.firstOrNull {
            it.name == intent.getStringExtra(EXTRA_REPEAT_MODE)
        } ?: RepeatMode.NONE
        val cycleId = intent.getLongExtra(EXTRA_CYCLE_ID, -1L).takeIf { it >= 0L }
        return Task(
            id = intent.getLongExtra(EXTRA_TASK_ID, 0L),
            content = content,
            startMinute = intent.getIntExtra(EXTRA_START_MINUTE, 0),
            endMinute = intent.getIntExtra(EXTRA_END_MINUTE, 0),
            firstDateKey = firstDate,
            repeatMode = repeat,
            cycleId = cycleId,
            reminderLeadMinutes = intent.getIntExtra(
                EXTRA_LEAD_MINUTES,
                Task.REMINDER_OFF
            )
        )
    }

    fun cycleFrom(intent: Intent): ScheduleCycle? {
        val start = intent.getStringExtra(EXTRA_CYCLE_START).orEmpty()
        val end = intent.getStringExtra(EXTRA_CYCLE_END).orEmpty()
        if (start.isEmpty() || end.isEmpty() || start > end) return null
        return ScheduleCycle(
            id = intent.getLongExtra(EXTRA_CYCLE_ID, 0L),
            name = "",
            startKey = start,
            endKey = end
        )
    }

    fun dateFrom(intent: Intent): String? = intent.getStringExtra(EXTRA_OCCURRENCE_DATE)

    // ---------------------------------------------------------------- 内部实现

    private fun nextOccurrence(
        task: Task,
        cycle: ScheduleCycle?,
        now: Long
    ): Occurrence? {
        val firstDate = task.firstDateKey
        // 只出现一次的事件，或周期不包含首次日期时，最多只提醒首次日期
        if (task.repeatMode == RepeatMode.NONE ||
            (cycle != null && !cycle.contains(firstDate))
        ) {
            return occurrenceFor(task, cycle, firstDate, now)
        }

        val today = DateUtils.key(Calendar.getInstance())
        var cursor = if (today > firstDate) today else firstDate
        repeat(MAX_SCAN_DAYS) {
            if (cycle != null && cursor > cycle.endKey) return null
            occurrenceFor(task, cycle, cursor, now)?.let { return it }
            cursor = DateUtils.addDays(cursor, 1)
        }
        return null
    }

    private fun nextOccurrenceAfter(
        task: Task,
        cycle: ScheduleCycle?,
        afterDateKey: String,
        now: Long
    ): Occurrence? {
        var cursor = DateUtils.addDays(afterDateKey, 1)
        repeat(MAX_SCAN_DAYS) {
            if (cycle != null && cursor > cycle.endKey) return null
            occurrenceFor(task, cycle, cursor, now)?.let { return it }
            cursor = DateUtils.addDays(cursor, 1)
        }
        return null
    }

    private fun occurrenceFor(
        task: Task,
        cycle: ScheduleCycle?,
        dateKey: String,
        now: Long
    ): Occurrence? {
        if (!task.occursOn(dateKey, cycle)) return null
        val startAt = startMillis(dateKey, task.startMinute)
        val triggerAt = startAt - task.reminderLeadMinutes * 60_000L
        if (triggerAt <= now + 1_000L) return null
        return Occurrence(dateKey, triggerAt)
    }

    private fun startMillis(dateKey: String, startMinute: Int): Long {
        val cal = DateUtils.parse(dateKey)
        cal.set(Calendar.HOUR_OF_DAY, startMinute / 60)
        cal.set(Calendar.MINUTE, startMinute % 60)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun schedule(
        context: Context,
        task: Task,
        cycle: ScheduleCycle?,
        occurrence: Occurrence
    ) {
        val code = task.id.hashCode()
        val intent = receiverIntent(context).apply {
            putExtra(EXTRA_TASK_ID, task.id)
            putExtra(EXTRA_CONTENT, task.content)
            putExtra(EXTRA_START_MINUTE, task.startMinute)
            putExtra(EXTRA_END_MINUTE, task.endMinute)
            putExtra(EXTRA_FIRST_DATE, task.firstDateKey)
            putExtra(EXTRA_REPEAT_MODE, task.repeatMode.name)
            putExtra(EXTRA_CYCLE_ID, cycle?.id ?: -1L)
            putExtra(EXTRA_CYCLE_START, cycle?.startKey.orEmpty())
            putExtra(EXTRA_CYCLE_END, cycle?.endKey.orEmpty())
            putExtra(EXTRA_LEAD_MINUTES, task.reminderLeadMinutes)
            putExtra(EXTRA_OCCURRENCE_DATE, occurrence.dateKey)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
        if (canExact) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    occurrence.triggerAtMillis,
                    pendingIntent
                )
                rememberCode(context, code)
                return
            } catch (_: SecurityException) {
                // 权限被系统收回时退回到非精确闹钟，提醒仍会到达，只是可能晚一点
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            occurrence.triggerAtMillis,
            pendingIntent
        )
        rememberCode(context, code)
    }

    private fun cancelAll(context: Context) {
        val prefs = prefs(context)
        val codes = prefs.getStringSet(KEY_SCHEDULED_CODES, emptySet())?.toList().orEmpty()
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        codes.forEach { raw ->
            val code = raw.toIntOrNull() ?: return@forEach
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                code,
                receiverIntent(context),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            ) ?: return@forEach
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        prefs.edit().remove(KEY_SCHEDULED_CODES).apply()
    }

    private fun rememberCode(context: Context, code: Int) {
        val prefs = prefs(context)
        val codes = prefs.getStringSet(KEY_SCHEDULED_CODES, emptySet())
            ?.toMutableSet()
            ?: mutableSetOf()
        if (codes.add(code.toString())) {
            prefs.edit().putStringSet(KEY_SCHEDULED_CODES, codes).apply()
        }
    }

    private fun receiverIntent(context: Context): Intent =
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun canPostNotifications(context: Context): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return true
    }
}
