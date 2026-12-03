package com.example.dayplanner

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.example.dayplanner.databinding.DialogCycleBinding
import com.example.dayplanner.databinding.DialogEditEventBinding
import com.example.dayplanner.databinding.DialogTimeBinding
import com.example.dayplanner.databinding.PageCalendarBinding
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class ViewMode { WEEK, MONTH }

private data class ReminderPreset(val minutes: Int, val label: String)

class MainActivity : AppCompatActivity() {

    private lateinit var binding: PageCalendarBinding

    private val allTasks = mutableListOf<Task>()

    private lateinit var monthDayAdapter: MonthDayAdapter
    private val monthCells = mutableListOf<MonthCell>()

    private var viewMode: ViewMode = ViewMode.WEEK
    private var weekDateKey: String = ""
    private var monthDateKey: String = ""
    private var selectedDateKey: String = ""

    private var cycles: List<ScheduleCycle> = emptyList()
    private var cycleMap: Map<Long, ScheduleCycle> = emptyMap()
    private var timeNodes: List<Int> = emptyList()

    private var didInitialScroll = false
    private var currentWeekDays: List<Pair<String, Calendar>> = emptyList()
    private var timelineHeightPx: Int = 0

    private var visibleTimeSheet: DialogTimeBinding? = null

    private val reminderPresets = listOf(
        ReminderPreset(0, "准时"),
        ReminderPreset(5, "提前 5 分钟"),
        ReminderPreset(10, "提前 10 分钟"),
        ReminderPreset(15, "提前 15 分钟"),
        ReminderPreset(30, "提前 30 分钟"),
        ReminderPreset(60, "提前 1 小时"),
        ReminderPreset(120, "提前 2 小时"),
        ReminderPreset(1440, "提前 1 天")
    )
    private val reminderLabels: List<String> =
        listOf("不提醒") + reminderPresets.map { it.label } + listOf("自定义…")

    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val shortDateFormat = SimpleDateFormat("M月d日", Locale.getDefault())
    private val monthTitleFormat = SimpleDateFormat("yyyy年M月", Locale.getDefault())
    private val numericDateFormat = SimpleDateFormat("yyyy/M/d", Locale.getDefault())

    private val dayLabels = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    private val coursePalette = intArrayOf(
        0xFF5B8DEF.toInt(),
        0xFF39B98A.toInt(),
        0xFFF2994A.toInt(),
        0xFF9B7BF0.toInt(),
        0xFFEC6E9E.toInt(),
        0xFF2BB3C0.toInt(),
        0xFFE5695E.toInt(),
        0xFF6C7BE0.toInt()
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = PageCalendarBinding.inflate(LayoutInflater.from(this))
        setContentView(binding.root)

        ReminderScheduler.ensureChannel(this)
        requestNotificationPermissionIfNeeded()

        allTasks.clear()
        allTasks.addAll(TaskStore.getTasks(this))

        reloadCycles()
        timeNodes = TimeNodeStore.getNodes(this)
        val today = todayKey()
        weekDateKey = today
        monthDateKey = today
        // 从提醒通知点进来时，直接定位到对应日期
        intent?.getStringExtra(ReminderScheduler.EXTRA_OPEN_DATE)?.let { openDate ->
            weekDateKey = openDate
            monthDateKey = openDate
            selectedDateKey = openDate
        }

        monthDayAdapter = MonthDayAdapter(monthCells, today) { picked ->
            selectedDateKey = picked
            weekDateKey = picked
            monthDateKey = picked
            showWeek()
        }
        binding.rvMonth.layoutManager = GridLayoutManager(this, 7)
        binding.rvMonth.adapter = monthDayAdapter

        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.actionPrev -> {
                    navigate(-1)
                    true
                }
                R.id.actionNext -> {
                    navigate(1)
                    true
                }
                R.id.actionToggleView -> {
                    toggleView()
                    true
                }
                R.id.actionSettings -> {
                    showTimeSettingsSheet()
                    true
                }
                else -> false
            }
        }

        showWeek()
        rescheduleReminders()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val openDate = intent.getStringExtra(ReminderScheduler.EXTRA_OPEN_DATE) ?: return
        weekDateKey = openDate
        monthDateKey = openDate
        selectedDateKey = openDate
        showWeek()
    }

    override fun onResume() {
        super.onResume()
        visibleTimeSheet?.let { renderReminderStatus(it) }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATION_PERMISSION) {
            visibleTimeSheet?.let { renderReminderStatus(it) }
        }
    }

    // ---------------------------------------------------------------- 周期

    private fun reloadCycles() {
        cycles = CycleStore.getCycles(this)
        cycleMap = cycles.associateBy { it.id }
    }

    private fun cycleOf(task: Task): ScheduleCycle? =
        task.cycleId?.let { cycleMap[it] }

    private fun saveCycles(newCycles: List<ScheduleCycle>) {
        cycles = newCycles.sortedBy { it.startKey }
        cycleMap = cycles.associateBy { it.id }
        CycleStore.saveCycles(this, cycles)
    }

    // ---------------------------------------------------------------- 导航

    private fun todayKey(): String = keyFrom(Calendar.getInstance())

    private fun navigate(direction: Int) {
        when (viewMode) {
            ViewMode.WEEK -> {
                val cal = parseDate(weekDateKey)
                cal.add(Calendar.WEEK_OF_YEAR, direction)
                weekDateKey = keyFrom(cal)
                buildWeekGrid(weekDateKey)
            }
            ViewMode.MONTH -> {
                val cal = parseDate(monthDateKey)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.add(Calendar.MONTH, direction)
                monthDateKey = keyFrom(cal)
                buildMonthGrid()
            }
        }
    }

    private fun toggleView() {
        if (viewMode == ViewMode.WEEK) {
            monthDateKey = weekDateKey
            showMonth()
        } else {
            weekDateKey = monthDateKey
            showWeek()
        }
    }

    private fun showWeek() {
        viewMode = ViewMode.WEEK
        binding.layoutWeek.visibility = View.VISIBLE
        binding.layoutMonth.visibility = View.GONE
        binding.toolbar.menu.findItem(R.id.actionToggleView)?.apply {
            setIcon(R.drawable.ic_calendar_month)
            title = "切换到月视图"
        }
        binding.toolbar.menu.findItem(R.id.actionPrev)?.title = "上一周"
        binding.toolbar.menu.findItem(R.id.actionNext)?.title = "下一周"
        buildWeekGrid(weekDateKey)
    }

    private fun showMonth() {
        viewMode = ViewMode.MONTH
        binding.layoutWeek.visibility = View.GONE
        binding.layoutMonth.visibility = View.VISIBLE
        binding.toolbar.menu.findItem(R.id.actionToggleView)?.apply {
            setIcon(R.drawable.ic_view_week)
            title = "切换到周视图"
        }
        binding.toolbar.menu.findItem(R.id.actionPrev)?.title = "上个月"
        binding.toolbar.menu.findItem(R.id.actionNext)?.title = "下个月"
        buildMonthGrid()
    }

    private fun refreshCurrentView() {
        when (viewMode) {
            ViewMode.WEEK -> buildWeekGrid(weekDateKey)
            ViewMode.MONTH -> buildMonthGrid()
        }
    }

    // ---------------------------------------------------------------- 日期工具

    private fun keyFrom(cal: Calendar): String = dateKeyFormat.format(cal.time)

    private fun parseDate(key: String): Calendar {
        val cal = Calendar.getInstance()
        runCatching { dateKeyFormat.parse(key) }.getOrNull()?.let { cal.time = it }
        return cal
    }

    private fun weekRange(anchorKey: String): Pair<String, String> {
        val cal = parseDate(anchorKey)
        val offsetFromMonday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
        cal.add(Calendar.DAY_OF_MONTH, -offsetFromMonday)
        val start = keyFrom(cal)
        cal.add(Calendar.DAY_OF_MONTH, 6)
        return start to keyFrom(cal)
    }

    private fun weekDays(weekStartKey: String): List<Pair<String, Calendar>> {
        val startCal = parseDate(weekStartKey)
        return (0 until 7).map {
            val cal = startCal.clone() as Calendar
            cal.add(Calendar.DAY_OF_MONTH, it)
            keyFrom(cal) to cal
        }
    }

    private fun weekNumber(weekStartKey: String): Int {
        val cal = parseDate(weekStartKey).apply {
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
        }
        return cal.get(Calendar.WEEK_OF_YEAR)
    }

    private fun shortDate(key: String): String = shortDateFormat.format(parseDate(key).time)

    private fun numericDate(key: String): String = numericDateFormat.format(parseDate(key).time)

    private fun eventsForDate(dateKey: String): List<Task> =
        allTasks.filter { it.occursOn(dateKey, cycleOf(it)) }
            .sortedWith(compareBy({ it.startMinute }, { it.endMinute }))

    // ---------------------------------------------------------------- 周视图

    private fun buildWeekGrid(anchorKey: String) {
        val previousScroll = binding.svWeek.scrollY

        val (weekStart, weekEnd) = weekRange(anchorKey)
        val today = todayKey()
        binding.toolbar.title = "第 ${weekNumber(weekStart)} 周"
        binding.toolbar.subtitle = "${shortDate(weekStart)} - ${shortDate(weekEnd)}"

        val days = weekDays(weekStart)
        currentWeekDays = days
        buildWeekDayHeader(days, today)

        val hourHeight = dp(56)
        val totalHeight = hourHeight * 24
        val minuteHeight = hourHeight / 60f
        val dayWidth = (resources.displayMetrics.widthPixels - dp(32)) / 7f

        binding.weekCanvas.layoutParams = binding.weekCanvas.layoutParams.apply {
            height = totalHeight
        }
        binding.weekCanvas.requestLayout()
        timelineHeightPx = totalHeight
        binding.gridLines.hourHeight = hourHeight.toFloat()
        binding.gridLines.columnCount = 7
        binding.gridLines.nodeMinutes = timeNodes
        binding.nodeLabels.minuteHeight = minuteHeight
        binding.nodeLabels.nodeMinutes = timeNodes
        binding.llWeekColumns.removeAllViews()
        val minimapBlocks = mutableListOf<MinimapBlock>()

        days.forEachIndexed { dayIndex, (dayKey, _) ->
            val dayTasks = eventsForDate(dayKey)
            val laidEvents = layoutDayEvents(dayTasks)
            laidEvents.forEach { laid ->
                minimapBlocks.add(
                    MinimapBlock(
                        dayIndex = dayIndex,
                        startMinute = laid.task.startMinute,
                        endMinute = laid.task.endMinute,
                        color = courseColor(laid.task.content),
                        column = laid.column,
                        columns = laid.columns
                    )
                )
            }
            val column = DayColumnView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, totalHeight, 1f)
                onDayTap = {
                    selectedDateKey = dayKey
                    buildWeekDayHeader(days, today)
                    updateSelectedColumnHighlight()
                    showAddEventDialog(dayKey)
                }
            }

            laidEvents.forEach { laid ->
                val columnWidth = dayWidth / laid.columns
                val left = laid.column * columnWidth + dp(1)
                val width = (columnWidth - dp(2)).coerceAtLeast(dp(8f))
                val top = (laid.task.startMinute * minuteHeight).roundToInt()
                val fullHeight = ((laid.task.endMinute - laid.task.startMinute) * minuteHeight).roundToInt()
                val height = max(dp(20), fullHeight).coerceAtMost(totalHeight - top)
                val block = buildEventBlock(laid.task, width.toInt(), height)
                block.layoutParams = FrameLayout.LayoutParams(width.toInt(), height).apply {
                    topMargin = top
                    leftMargin = left.toInt()
                }
                block.setOnClickListener {
                    selectedDateKey = dayKey
                    buildWeekDayHeader(days, today)
                    updateSelectedColumnHighlight()
                    showEditEventDialog(laid.task)
                }
                column.addView(block)
            }
            binding.llWeekColumns.addView(column)
        }
        binding.weekMinimap.setData(
            minimapBlocks,
            days.indexOfFirst { it.first == today }
        )
        updateSelectedColumnHighlight()

        val earliestEvent = days.flatMap { eventsForDate(it.first) }.minOfOrNull { it.startMinute }
        val earliestNode = timeNodes.minOrNull()
        val initialMinute = when {
            earliestEvent == null && earliestNode == null -> 7 * 60
            else -> (minOf(earliestEvent ?: TimeUtils.DAY_END, earliestNode ?: TimeUtils.DAY_END) - 30)
                .coerceAtLeast(0)
        }
        val initialScroll = (initialMinute * minuteHeight).roundToInt()
        val target = when {
            !didInitialScroll -> initialScroll
            previousScroll > 0 -> previousScroll
            else -> initialScroll
        }
        binding.svWeek.post {
            binding.svWeek.scrollTo(0, target)
            updateSelectedColumnHighlight()
            didInitialScroll = true
        }
    }

    private fun updateSelectedColumnHighlight() {
        val highlight = binding.selectedColumnHighlight
        val index = currentWeekDays.indexOfFirst { it.first == selectedDateKey }
        if (index !in 0..6) {
            highlight.visibility = View.GONE
            return
        }
        val available = binding.llWeekColumns.width
        if (available <= 0) {
            binding.llWeekColumns.post { updateSelectedColumnHighlight() }
            return
        }
        val columnWidth = available / 7f
        highlight.layoutParams = FrameLayout.LayoutParams(
            columnWidth.toInt(),
            timelineHeightPx.coerceAtLeast(1)
        ).apply {
            leftMargin = (columnWidth * index).toInt()
        }
        highlight.visibility = View.VISIBLE
    }

    private data class LaidEvent(val task: Task, val column: Int, val columns: Int)

    private fun layoutDayEvents(tasks: List<Task>): List<LaidEvent> {
        if (tasks.isEmpty()) return emptyList()
        val sorted = tasks.sortedWith(compareBy({ it.startMinute }, { it.endMinute }))
        val result = mutableListOf<LaidEvent>()
        var group = mutableListOf<Task>()
        var groupEnd = -1

        fun flushGroup() {
            if (group.isEmpty()) return
            val columns = mutableListOf<MutableList<Task>>()
            group.forEach { task ->
                val target = columns.firstOrNull { it.last().endMinute <= task.startMinute }
                if (target == null) {
                    columns.add(mutableListOf(task))
                } else {
                    target.add(task)
                }
            }
            val count = columns.size
            columns.forEachIndexed { index, columnTasks ->
                columnTasks.forEach { result.add(LaidEvent(it, index, count)) }
            }
            group = mutableListOf()
        }

        sorted.forEach { task ->
            if (group.isEmpty() || task.startMinute < groupEnd) {
                group.add(task)
                groupEnd = max(groupEnd, task.endMinute)
            } else {
                flushGroup()
                group.add(task)
                groupEnd = task.endMinute
            }
        }
        flushGroup()
        return result.sortedBy { it.task.startMinute }
    }

    private fun buildWeekDayHeader(days: List<Pair<String, Calendar>>, today: String) {
        val header = binding.llWeekDayHeader
        header.removeAllViews()

        header.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(50))
            text = ""
            gravity = Gravity.CENTER
            textSize = 9f
            setTextColor(ContextCompat.getColor(context, R.color.text_tertiary))
        })

        days.forEach { (dayKey, cal) ->
            val isToday = dayKey == today
            val isSelected = dayKey == selectedDateKey
            val index = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, dp(50), 1f)
                setOnClickListener {
                    selectedDateKey = dayKey
                    buildWeekDayHeader(days, today)
                    updateSelectedColumnHighlight()
                }
            }

            column.addView(TextView(this).apply {
                text = dayLabels[index].removePrefix("周")
                gravity = Gravity.CENTER
                textSize = 10f
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        when {
                            isSelected -> R.color.md_primary
                            isToday -> R.color.date_today
                            else -> R.color.text_secondary
                        }
                    )
                )
                if (isToday || isSelected) setTypeface(null, Typeface.BOLD)
            })

            val dateView = TextView(this).apply {
                text = cal.get(Calendar.DAY_OF_MONTH).toString()
                gravity = Gravity.CENTER
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply {
                    topMargin = dp(2)
                }
                background = when {
                    isSelected && isToday -> dateCircle(
                        ContextCompat.getColor(this@MainActivity, R.color.md_primary),
                        ContextCompat.getColor(this@MainActivity, R.color.date_today)
                    )
                    isSelected -> dateCircle(
                        ContextCompat.getColor(this@MainActivity, R.color.md_primary)
                    )
                    isToday -> dateCircle(
                        ContextCompat.getColor(this@MainActivity, R.color.date_today)
                    )
                    else -> null
                }
                setTextColor(
                    if (isToday || isSelected) Color.WHITE
                    else ContextCompat.getColor(this@MainActivity, R.color.text_primary)
                )
            }
            column.addView(dateView)
            header.addView(column)
        }
    }

    private fun dateCircle(fillColor: Int, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            if (strokeColor != null) {
                setStroke(dp(2), strokeColor)
            }
        }

    private fun courseColor(content: String): Int =
        coursePalette[Math.floorMod(content.hashCode(), coursePalette.size)]

    private fun buildEventBlock(task: Task, widthPx: Int, heightPx: Int): LinearLayout {
        val color = courseColor(task.content)
        val shape = GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setColor(color)
        }
        // 只有又窄又矮的小色块才省略文字，正常色块一律换行
        val tiny = widthPx < dp(36) || heightPx < dp(40)
        val contentTextSize = if (!tiny && widthPx < dp(54)) 8.5f else 9f
        val scaledDensity = resources.displayMetrics.scaledDensity

        // 用字体度量算一下内容能放几行、时间能不能排成一行
        val contentPaint = Paint().apply {
            textSize = contentTextSize * scaledDensity
            typeface = Typeface.DEFAULT_BOLD
        }
        val contentLineHeight = (
            contentPaint.fontMetrics.descent - contentPaint.fontMetrics.ascent
            ).toInt().coerceAtLeast(1)

        val compactTime = task.notificationTimeText
        val timePaint = Paint().apply { textSize = 7.5f * scaledDensity }
        val timeFitsOneLine = timePaint.measureText(compactTime) <= (widthPx - dp(4)).toFloat()
        val timeLines = if (timeFitsOneLine) 1 else 2
        val timeLineHeight = (
            timePaint.fontMetrics.descent - timePaint.fontMetrics.ascent
            ).toInt().coerceAtLeast(1)
        val timeHeight = timeLines * timeLineHeight
        val contentMaxLines = if (tiny) {
            1
        } else {
            ((heightPx - dp(4) - timeHeight - dp(1)) / contentLineHeight).coerceAtLeast(1)
        }

        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // 内容和时间作为一组整体居中，时间紧贴在内容下面
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(2), dp(2), dp(2))
            background = RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF),
                shape,
                null
            )
        }
        block.addView(TextView(this).apply {
            text = task.content
            gravity = Gravity.CENTER
            textSize = contentTextSize
            includeFontPadding = false
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            maxLines = contentMaxLines
            ellipsize = if (tiny) TextUtils.TruncateAt.END else null
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        })
        if (!tiny) {
            val timeText = if (timeFitsOneLine) {
                compactTime
            } else {
                "${TimeUtils.format(task.startMinute)}\n${TimeUtils.format(task.endMinute)}"
            }
            block.addView(TextView(this).apply {
                text = timeText
                gravity = Gravity.CENTER
                textSize = 7.5f
                includeFontPadding = false
                setTextColor(Color.WHITE)
                alpha = 0.85f
                maxLines = timeLines
                ellipsize = null
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            })
        }
        return block
    }

    // ---------------------------------------------------------------- 月视图

    private fun buildMonthGrid() {
        val anchor = monthDateKey
        val cal = parseDate(anchor)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        binding.toolbar.title = monthTitleFormat.format(cal.time)

        val firstDow = cal.get(Calendar.DAY_OF_WEEK)
        val offset = (firstDow + 5) % 7
        cal.add(Calendar.DAY_OF_MONTH, -offset)

        monthCells.clear()
        val monthNum = parseDate(anchor).get(Calendar.MONTH)
        var monthTotal = 0
        repeat(42) {
            val dkey = keyFrom(cal)
            val inMonth = cal.get(Calendar.MONTH) == monthNum
            val count = eventsForDate(dkey).size
            if (inMonth) monthTotal += count
            monthCells.add(MonthCell(dkey, cal.get(Calendar.DAY_OF_MONTH), inMonth, count))
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        binding.toolbar.subtitle = "本月共 $monthTotal 项日程"
        monthDayAdapter.todayKey = todayKey()
        monthDayAdapter.selectedKey = selectedDateKey
        monthDayAdapter.notifyDataSetChanged()
        binding.rvMonth.post {
            val height = binding.rvMonth.height
            if (height > 0) {
                val target = height / 6
                if (target > 0 && monthDayAdapter.cellHeightPx != target) {
                    monthDayAdapter.cellHeightPx = target
                    monthDayAdapter.notifyDataSetChanged()
                }
            }
        }
    }

    // ---------------------------------------------------------------- 尺寸工具

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    // ---------------------------------------------------------------- 时间设置

    private fun showTimeSettingsSheet() {
        val sheet = DialogTimeBinding.inflate(LayoutInflater.from(this))
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(sheet.root)
        visibleTimeSheet = sheet
        dialog.setOnDismissListener { visibleTimeSheet = null }
        renderCycleList(sheet)
        renderTimeNodes(sheet)
        renderReminderStatus(sheet)

        sheet.btnAddCycle.setOnClickListener {
            showCycleDialog(null) { renderCycleList(sheet) }
        }
        sheet.btnNotificationSettings.setOnClickListener {
            openNotificationSettings()
        }
        sheet.btnExactAlarmSettings.setOnClickListener {
            openExactAlarmSettings()
        }
        sheet.btnTestNotification.setOnClickListener {
            val sent = ReminderScheduler.showTestNotification(this)
            Toast.makeText(
                this,
                if (sent) "已发送测试提醒" else "通知权限未开启，无法发送测试提醒",
                Toast.LENGTH_SHORT
            ).show()
        }
        sheet.btnAddTimeNode.setOnClickListener {
            val minute = readTime(sheet.etNodeHour, sheet.etNodeMinute)
            if (minute == null) {
                Toast.makeText(this, "请输入 00:00 - 23:59 之间的时间", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (timeNodes.contains(minute)) {
                Toast.makeText(this, "这个时间节点已经有了", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            timeNodes = (timeNodes + minute).sorted()
            TimeNodeStore.saveNodes(this, timeNodes)
            sheet.etNodeHour.setText("")
            sheet.etNodeMinute.setText("")
            renderTimeNodes(sheet)
            refreshCurrentView()
        }
        dialog.show()
    }

    private fun renderCycleList(sheet: DialogTimeBinding) {
        sheet.llCycles.removeAllViews()
        cycles.forEach { cycle ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setBackgroundResource(R.drawable.bg_sheet_preview)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(TextView(this).apply {
                text = cycle.name
                textSize = 14f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            titleRow.addView(textButton("编辑") {
                showCycleDialog(cycle) { renderCycleList(sheet) }
            })
            titleRow.addView(textButton("删除", R.color.md_error) {
                confirmDeleteCycle(cycle) { renderCycleList(sheet) }
            })
            card.addView(titleRow)

            card.addView(TextView(this).apply {
                text = "${numericDate(cycle.startKey)} - ${numericDate(cycle.endKey)} · 共 ${cycle.weekCount} 周"
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                setPadding(0, dp(4), 0, 0)
            })
            sheet.llCycles.addView(card)
        }
    }

    private fun renderTimeNodes(sheet: DialogTimeBinding) {
        sheet.llTimeNodes.removeAllViews()
        timeNodes.forEach { minute ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(2), dp(4), dp(2))
            }
            row.addView(TextView(this).apply {
                text = TimeUtils.format(minute)
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(textButton("删除", R.color.md_error) {
                timeNodes = timeNodes.filterNot { it == minute }
                TimeNodeStore.saveNodes(this, timeNodes)
                renderTimeNodes(sheet)
                refreshCurrentView()
            })
            sheet.llTimeNodes.addView(row)
        }
    }

    private fun renderReminderStatus(sheet: DialogTimeBinding) {
        val notificationsOn = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val exactOn = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

        var bannerReady = false
        val bannerText: String
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationManagerCompat.from(this)
                .getNotificationChannel(ReminderScheduler.CHANNEL_ID)
            val channelOff = channel?.importance == NotificationManager.IMPORTANCE_NONE
            val channelLow = channel != null &&
                !channelOff &&
                channel.importance < NotificationManager.IMPORTANCE_HIGH
            bannerReady = notificationsOn && !channelOff && !channelLow
            bannerText = when {
                !notificationsOn -> "悬浮通知：通知权限未开启"
                channelOff -> "悬浮通知：提醒渠道已关闭"
                channelLow -> "悬浮通知：渠道优先级较低，建议在通知设置里调高"
                else -> "悬浮通知：高优先级，系统允许时会顶部弹出"
            }
        } else {
            bannerReady = notificationsOn
            bannerText = if (notificationsOn) {
                "悬浮通知：当前系统不支持通知渠道"
            } else {
                "悬浮通知：通知权限未开启"
            }
        }

        sheet.tvReminderStatus.text = buildString {
            append(if (notificationsOn) "通知权限：已开启" else "通知权限：未开启，提醒不会显示")
            append('\n')
            append(bannerText)
            append('\n')
            append(if (exactOn) "精确提醒：已开启" else "精确提醒：未开启，提醒可能会延迟")
        }
        sheet.tvReminderStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (bannerReady) R.color.text_secondary else R.color.md_error
            )
        )
        sheet.btnExactAlarmSettings.visibility =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !exactOn) View.VISIBLE else View.GONE
    }

    private fun openNotificationSettings() {
        ReminderScheduler.ensureChannel(this)
        val notificationsOn = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (notificationsOn) {
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, ReminderScheduler.CHANNEL_ID)
            } else {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        } else {
            appDetailsIntent()
        }
        runCatching { startActivity(intent) }.onFailure { startActivity(appDetailsIntent()) }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val intent = Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }.onFailure { startActivity(appDetailsIntent()) }
    }

    private fun appDetailsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATION_PERMISSION
            )
        }
    }

    private fun rescheduleReminders() {
        ReminderScheduler.scheduleAll(this, allTasks, cycleMap)
    }

    private fun persistTasks() {
        TaskStore.saveTasks(this, allTasks)
    }

    private fun nextTaskId(): Long {
        var id = System.currentTimeMillis()
        while (allTasks.any { it.id == id }) id++
        return id
    }

    private fun textButton(
        label: String,
        colorRes: Int = R.color.md_primary,
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(this).apply {
        text = label
        textSize = 12f
        minWidth = 0
        minimumWidth = 0
        insetTop = 0
        insetBottom = 0
        backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        setTextColor(ContextCompat.getColor(this@MainActivity, colorRes))
        setOnClickListener { onClick() }
    }

    private fun showCycleDialog(existing: ScheduleCycle?, onSaved: () -> Unit) {
        val editor = DialogCycleBinding.inflate(LayoutInflater.from(this))
        var name = existing?.name ?: ""
        var start = existing?.startKey ?: todayKey()
        var end = existing?.endKey ?: DateUtils.addDays(start, 27)

        editor.etCycleName.setText(name)

        fun refreshUi() {
            editor.btnCycleStart.text = numericDate(start)
            editor.btnCycleEnd.text = numericDate(end)
            val valid = start <= end
            editor.tvCycleHint.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (valid) R.color.text_secondary else R.color.md_error
                )
            )
            editor.tvCycleHint.text =
                if (valid) "共 ${(DateUtils.daysBetween(start, end) / 7) + 1} 周"
                else "结束日期不能早于开始日期"
        }

        refreshUi()

        editor.btnCycleStart.setOnClickListener {
            pickDate(start) { picked ->
                start = picked
                if (end < start) end = start
                refreshUi()
            }
        }
        editor.btnCycleEnd.setOnClickListener {
            pickDate(end) { picked ->
                if (picked < start) {
                    Toast.makeText(this, "结束日期不能早于开始日期", Toast.LENGTH_SHORT).show()
                    return@pickDate
                }
                end = picked
                refreshUi()
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) "添加周期" else "编辑周期")
            .setView(editor.root)
            .setPositiveButton("保存") { _, _ ->
                name = editor.etCycleName.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "请填写周期名称", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (start > end) {
                    Toast.makeText(this, "结束日期不能早于开始日期", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val id = existing?.id ?: System.currentTimeMillis()
                val newCycles = cycles.filterNot { it.id == id } +
                    ScheduleCycle(id, name, start, end)
                saveCycles(newCycles)
                onSaved()
                refreshCurrentView()
                rescheduleReminders()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDeleteCycle(cycle: ScheduleCycle, onChanged: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle("删除周期")
            .setMessage("删除“${cycle.name}”后，引用它的事件会保留，但会变成仅一次。")
            .setPositiveButton("删除") { _, _ ->
                saveCycles(cycles.filterNot { it.id == cycle.id })
                for (index in allTasks.indices) {
                    val task = allTasks[index]
                    if (task.cycleId == cycle.id) {
                        allTasks[index] = task.copy(repeatMode = RepeatMode.NONE, cycleId = null)
                    }
                }
                onChanged()
                refreshCurrentView()
                persistTasks()
                rescheduleReminders()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------------------------------------------------------------- 事件编辑

    private fun showEditEventDialog(task: Task) {
        showEventEditor(task, task.firstDateKey)
    }

    private fun showAddEventDialog(dateKey: String) {
        showEventEditor(null, dateKey)
    }

    private fun showEventEditor(
        existing: Task?,
        initialDateKey: String
    ) {
        val editor = DialogEditEventBinding.inflate(LayoutInflater.from(this))
        val firstDate = existing?.firstDateKey ?: initialDateKey
        var repeatMode = existing?.repeatMode ?: RepeatMode.NONE
        var selectedCycle = existing?.cycleId?.let { cycleMap[it] }
        var reminderLead = existing?.reminderLeadMinutes ?: DEFAULT_REMINDER_LEAD_MINUTES

        editor.etEditContent.setText(existing?.content ?: "")
        existing?.let {
            editor.etStartHour.setText(String.format(Locale.getDefault(), "%02d", it.startMinute / 60))
            editor.etStartMinute.setText(String.format(Locale.getDefault(), "%02d", it.startMinute % 60))
            editor.etEndHour.setText(String.format(Locale.getDefault(), "%02d", (it.endMinute / 60).coerceAtMost(23)))
            editor.etEndMinute.setText(String.format(Locale.getDefault(), "%02d", it.endMinute % 60))
        }

        fun refreshUi() {
            val cycle = selectedCycle
            val start = readTime(editor.etStartHour, editor.etStartMinute)
            val end = readTime(editor.etEndHour, editor.etEndMinute)
            editor.spRepeatMode.setText(repeatMode.label, false)
            editor.layoutCycle.visibility =
                if (repeatMode == RepeatMode.NONE) View.GONE else View.VISIBLE
            editor.spCycle.setText(cycle?.name ?: "不限制", false)
            editor.spReminder.setText(reminderLabel(reminderLead), false)

            val reminderMuted = reminderLead >= 0 &&
                !NotificationManagerCompat.from(this).areNotificationsEnabled()
            editor.tvReminderHint.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (reminderMuted) R.color.md_error else R.color.text_secondary
                )
            )
            editor.tvReminderHint.text = when {
                reminderLead < 0 -> "不发送提醒。"
                reminderMuted -> "系统通知未开启，提醒可能不会显示。"
                reminderLead == 0 -> "在事件开始时发送通知。"
                else -> "在开始前 ${formatLead(reminderLead)} 发送通知。"
            }

            val timeMissing = start == null || end == null
            val timeInvalid = start != null && end != null && end <= start
            val cycleMismatch = repeatMode != RepeatMode.NONE &&
                cycle != null && !cycle.contains(firstDate)
            val invalid = timeMissing || timeInvalid || cycleMismatch

            editor.tvRepeatHint.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (invalid) R.color.md_error else R.color.text_secondary
                )
            )
            editor.tvRepeatHint.text = when {
                timeMissing -> "请输入开始时间和结束时间。"
                timeInvalid -> "结束时间需要晚于开始时间。"
                repeatMode == RepeatMode.NONE ->
                    "仅在 ${shortDate(firstDate)} 显示一次。"
                cycle == null ->
                    "未选择周期，将一直重复；选择周期可以限制重复范围。"
                cycleMismatch ->
                    "该日期不在所选周期内，请选择包含这一天的周期，或改为“不限制”。"
                repeatMode == RepeatMode.DAILY ->
                    "在“${cycle.name}”（${numericDate(cycle.startKey)} - ${numericDate(cycle.endKey)}）内每天重复。"
                else -> {
                    val index = (parseDate(firstDate).get(Calendar.DAY_OF_WEEK) + 5) % 7
                    "在“${cycle.name}”（${numericDate(cycle.startKey)} - ${numericDate(cycle.endKey)}）内每周${dayLabels[index].removePrefix("周")}重复。"
                }
            }
        }

        editor.spRepeatMode.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, RepeatMode.labels)
        )
        editor.spRepeatMode.setOnItemClickListener { _, _, position, _ ->
            repeatMode = RepeatMode.entries[position]
            refreshUi()
        }

        val cycleLabels = mutableListOf("不限制")
        cycleLabels.addAll(cycles.map { it.name })
        editor.spCycle.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, cycleLabels)
        )
        editor.spCycle.setOnItemClickListener { _, _, position, _ ->
            selectedCycle = if (position == 0) null else cycles.getOrNull(position - 1)
            refreshUi()
        }

        editor.spReminder.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, reminderLabels)
        )
        editor.spReminder.setOnItemClickListener { _, _, position, _ ->
            when (position) {
                0 -> {
                    reminderLead = Task.REMINDER_OFF
                    refreshUi()
                }
                reminderLabels.lastIndex -> {
                    showCustomReminderDialog(reminderLead) { picked ->
                        reminderLead = picked
                        refreshUi()
                    }
                }
                else -> {
                    reminderLead = reminderPresets[position - 1].minutes
                    refreshUi()
                }
            }
        }

        val timeWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refreshUi()
        }
        editor.etStartHour.addTextChangedListener(timeWatcher)
        editor.etStartMinute.addTextChangedListener(timeWatcher)
        editor.etEndHour.addTextChangedListener(timeWatcher)
        editor.etEndMinute.addTextChangedListener(timeWatcher)

        refreshUi()

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(
                if (existing == null) "添加事件 · ${shortDate(firstDate)}"
                else "编辑事件 · ${shortDate(firstDate)}"
            )
            .setView(editor.root)
            .setPositiveButton(if (existing == null) "添加" else "保存", null)
            .setNegativeButton("取消", null)

        if (existing != null) {
            builder.setNeutralButton("删除") { _, _ ->
                allTasks.removeAll { it.id == existing.id }
                refreshCurrentView()
                persistTasks()
                rescheduleReminders()
            }
        }

        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val content = editor.etEditContent.text.toString().trim()
                val start = readTime(editor.etStartHour, editor.etStartMinute)
                val end = readTime(editor.etEndHour, editor.etEndMinute)
                if (content.isEmpty()) {
                    Toast.makeText(this, "事件内容不能为空", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (start == null || end == null) {
                    Toast.makeText(this, "请输入开始时间和结束时间", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (end <= start) {
                    Toast.makeText(this, "结束时间需晚于开始时间", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val cycle = selectedCycle
                if (repeatMode != RepeatMode.NONE && cycle != null && !cycle.contains(firstDate)) {
                    Toast.makeText(this, "该日期不在所选周期内", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val cycleId = if (repeatMode == RepeatMode.NONE || cycle == null) null else cycle.id
                if (existing == null) {
                    allTasks.add(
                        Task(
                            id = nextTaskId(),
                            content = content,
                            startMinute = start,
                            endMinute = end,
                            firstDateKey = firstDate,
                            repeatMode = repeatMode,
                            cycleId = cycleId,
                            reminderLeadMinutes = reminderLead
                        )
                    )
                } else {
                    val index = allTasks.indexOfFirst { it.id == existing.id }
                    if (index >= 0) {
                        allTasks[index] = allTasks[index].copy(
                            content = content,
                            startMinute = start,
                            endMinute = end,
                            firstDateKey = firstDate,
                            repeatMode = repeatMode,
                            cycleId = cycleId,
                            reminderLeadMinutes = reminderLead
                        )
                    }
                }
                if (reminderLead >= 0) requestNotificationPermissionIfNeeded()
                refreshCurrentView()
                persistTasks()
                rescheduleReminders()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun reminderLabel(minutes: Int): String {
        if (minutes < 0) return "不提醒"
        reminderPresets.firstOrNull { it.minutes == minutes }?.let { return it.label }
        return "提前 ${formatLead(minutes)}"
    }

    private fun formatLead(minutes: Int): String = when {
        minutes <= 0 -> "准时"
        minutes % 1440 == 0 -> "${minutes / 1440} 天"
        minutes % 60 == 0 -> "${minutes / 60} 小时"
        else -> "$minutes 分钟"
    }

    private fun showCustomReminderDialog(current: Int, onPicked: (Int) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "提前分钟数（0 表示准时）"
            setText(if (current > 0) current.toString() else "")
            setSelectAllOnFocus(true)
            val padding = dp(16)
            setPadding(padding, padding, padding, padding)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("自定义提醒提前时间")
            .setMessage("请输入 0 - 10080 之间的分钟数，0 表示事件开始时提醒。")
            .setView(input)
            .setPositiveButton("确定", null)
            .setNegativeButton("取消") { _, _ -> onPicked(current) }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val minutes = input.text.toString().trim().toIntOrNull()
                if (minutes == null || minutes !in 0..10080) {
                    Toast.makeText(this, "请输入 0 - 10080 之间的分钟数", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                onPicked(minutes)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun readTime(hourField: EditText, minuteField: EditText): Int? {
        val hour = hourField.text.toString().trim().toIntOrNull() ?: return null
        val minute = minuteField.text.toString().trim().toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    // ---------------------------------------------------------------- 选择器

    private fun pickDate(initialKey: String, onPicked: (String) -> Unit) {
        val cal = parseDate(initialKey)
        DatePickerDialog(
            this,
            { _, y, m, d ->
                onPicked(String.format(Locale.getDefault(), "%04d-%02d-%02d", y, m + 1, d))
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    companion object {
        private const val REQUEST_NOTIFICATION_PERMISSION = 1001
        private const val DEFAULT_REMINDER_LEAD_MINUTES = 10
    }

}
