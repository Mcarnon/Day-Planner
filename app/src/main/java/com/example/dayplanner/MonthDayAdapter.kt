package com.example.dayplanner

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.dayplanner.databinding.ItemMonthDayBinding

class MonthDayAdapter(
    private val items: MutableList<MonthCell>,
    var todayKey: String,
    private val onClick: (String) -> Unit
) : RecyclerView.Adapter<MonthDayAdapter.ViewHolder>() {

    /** 由页面按可用高度设置，让 6 行月历铺满屏幕 */
    var cellHeightPx: Int = 0

    /** 当前选中的日期，蓝色高亮 */
    var selectedKey: String = ""

    inner class ViewHolder(val binding: ItemMonthDayBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemMonthDayBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val cell = items[position]
        val binding = holder.binding
        val context = binding.root.context
        val density = context.resources.displayMetrics.density
        val rowHeight = if (cellHeightPx > 0) cellHeightPx else (64 * density).toInt()
        binding.root.layoutParams = binding.root.layoutParams.apply {
            height = rowHeight
        }

        binding.tvMonthDayNum.text = cell.dayOfMonth.toString()
        binding.tvMonthDayNum.background = null
        binding.tvMonthDayNum.setTypeface(null, Typeface.NORMAL)
        binding.tvMonthDayNum.setTextColor(
            context.getColor(if (cell.inMonth) R.color.text_primary else R.color.text_tertiary)
        )

        if (!cell.inMonth) {
            binding.root.alpha = 0.45f
            binding.tvMonthCount.visibility = View.INVISIBLE
            binding.root.setOnClickListener(null)
            return
        }

        binding.root.alpha = 1f
        val isToday = cell.dateKey == todayKey
        val isSelected = cell.dateKey == selectedKey
        if (isToday || isSelected) {
            binding.tvMonthDayNum.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(context.getColor(if (isSelected) R.color.md_primary else R.color.date_today))
                if (isSelected && isToday) {
                    setStroke(
                        (2 * context.resources.displayMetrics.density).toInt(),
                        context.getColor(R.color.date_today)
                    )
                }
            }
            binding.tvMonthDayNum.setTextColor(context.getColor(R.color.white))
            binding.tvMonthDayNum.setTypeface(null, Typeface.BOLD)
        }

        if (cell.count <= 0) {
            binding.tvMonthCount.visibility = View.INVISIBLE
        } else {
            binding.tvMonthCount.visibility = View.VISIBLE
            binding.tvMonthCount.text = cell.count.toString()
        }

        binding.root.setOnClickListener { onClick(cell.dateKey) }
    }

    override fun getItemCount(): Int = items.size
}
