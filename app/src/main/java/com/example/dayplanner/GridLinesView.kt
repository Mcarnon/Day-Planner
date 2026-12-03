package com.example.dayplanner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** 只画 7 天的纵向分隔线，不显示小时刻度 */
class GridLinesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density

    var hourHeight: Float = dp(56f)
        set(value) {
            field = value
            invalidate()
        }

    var columnCount: Int = 7
        set(value) {
            field = value
            invalidate()
        }

    var nodeMinutes: List<Int> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.grid_line)
        strokeWidth = 0.5f * density
    }
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x664C7DF0
        strokeWidth = 1.2f * density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        for (column in 1 until columnCount) {
            val x = w * column / columnCount
            canvas.drawLine(x, 0f, x, h, linePaint)
        }
        nodeMinutes.forEach { minute ->
            val y = minute / 60f * hourHeight
            if (y <= h) canvas.drawLine(0f, y, w, y, nodePaint)
        }
    }

    private fun dp(value: Float): Float = value * density
}
