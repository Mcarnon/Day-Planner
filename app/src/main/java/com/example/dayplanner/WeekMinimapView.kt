package com.example.dayplanner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

data class MinimapBlock(
    val dayIndex: Int,
    val startMinute: Int,
    val endMinute: Int,
    val color: Int,
    val column: Int,
    val columns: Int
)

/** 左侧固定的事件缩略条：7 条细车道，用色块映射一周内的事件时间 */
class WeekMinimapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var blocks: List<MinimapBlock> = emptyList()
    private var todayIndex: Int = -1

    private val density = resources.displayMetrics.density
    private val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val todayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x1622A06B
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF7F9FC.toInt()
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.grid_line)
        strokeWidth = 0.5f * density
    }

    fun setData(blocks: List<MinimapBlock>, todayIndex: Int) {
        this.blocks = blocks
        this.todayIndex = todayIndex
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val canvasPadding = dp(3f)
        val laneWidth = (width - canvasPadding * 2) / 7f
        if (todayIndex in 0..6) {
            canvas.drawRect(
                canvasPadding + todayIndex * laneWidth,
                0f,
                canvasPadding + (todayIndex + 1) * laneWidth,
                height.toFloat(),
                todayPaint
            )
        }
        val inset = dp(0.5f)
        val radius = dp(1.2f)
        val total = TimeUtils.DAY_END.toFloat()
        blocks.forEach { block ->
            if (block.dayIndex !in 0..6) return@forEach
            val columns = block.columns.coerceAtLeast(1)
            val slotWidth = laneWidth / columns
            val left = canvasPadding + block.dayIndex * laneWidth +
                block.column * slotWidth + inset
            val right = canvasPadding + block.dayIndex * laneWidth +
                (block.column + 1) * slotWidth - inset
            val top = block.startMinute / total * height
            val bottom = max(top + dp(2f), block.endMinute / total * height)
            blockPaint.color = block.color
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, blockPaint)
        }
        canvas.drawLine(width - 0.5f, 0f, width - 0.5f, height.toFloat(), borderPaint)
    }

    private fun dp(value: Float): Float = value * density
}
