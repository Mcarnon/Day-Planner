package com.example.dayplanner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/** 在用户设置的日时间节点线左端绘制时间，白色描边保证压在事件色块上也清晰 */
class TimeNodeLabelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var minuteHeight: Float = 1f
        set(value) {
            field = value
            invalidate()
        }

    var nodeMinutes: List<Int> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val textSizePx = 10f * resources.displayMetrics.scaledDensity
    private val x = dp(6f)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_primary)
        textSize = textSizePx
        typeface = Typeface.DEFAULT_BOLD
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.white)
        textSize = textSizePx
        typeface = Typeface.DEFAULT_BOLD
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        nodeMinutes.forEach { minute ->
            val lineY = minute * minuteHeight
            if (lineY < 0f || lineY > height.toFloat()) return@forEach
            val below = lineY + textSizePx + dp(3f)
            val baseline = if (below < height.toFloat()) below else lineY - dp(2f)
            val label = TimeUtils.format(minute)
            canvas.drawText(label, x, baseline, strokePaint)
            canvas.drawText(label, x, baseline, fillPaint)
        }
    }

    private fun dp(value: Float): Float = value * density
}
