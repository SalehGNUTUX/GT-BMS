// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.ui.battery

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * A label and its value. Side by side when both fit whole on one line (label at the start,
 * value at the end); otherwise the label on its own line and the value under it. Decided by
 * measuring, so no word is ever cut in the middle and every row follows the same rule.
 */
class LabelValueRow(ctx: Context, private val label: View, private val value: View) : ViewGroup(ctx) {
    private val gap = (12 * ctx.resources.displayMetrics.density).toInt()
    private var stacked = false

    init { addView(label); addView(value) }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        fun at(px: Int) = MeasureSpec.makeMeasureSpec(maxOf(0, px), MeasureSpec.AT_MOST)
        label.measure(free, free); value.measure(free, free)
        stacked = label.measuredWidth + gap + value.measuredWidth > w
        if (!stacked) {
            // The natural width TextView reports can be a few pixels short for mixed Arabic and
            // digits, and the text then wraps inside it. So the value gets all the space the label
            // leaves (text at its end), and the row stacks if either one still needs a second line.
            align(Gravity.END)
            label.measure(at(w - value.measuredWidth - gap), free)
            value.measure(MeasureSpec.makeMeasureSpec(maxOf(0, w - label.measuredWidth - gap), MeasureSpec.EXACTLY), free)
            stacked = lines(label) > 1 || lines(value) > 1
        }
        val h = if (stacked) {
            align(Gravity.START)
            label.measure(at(w), free)
            // The whole width, not "as wide as the text": that width can come out short (see above)
            value.measure(MeasureSpec.makeMeasureSpec(maxOf(0, w), MeasureSpec.EXACTLY), free)
            label.measuredHeight + value.measuredHeight
        } else maxOf(label.measuredHeight, value.measuredHeight)
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), h + paddingTop + paddingBottom)
    }

    private fun align(g: Int) {
        (value as? TextView)?.let { if (it.gravity != (g or Gravity.CENTER_VERTICAL)) it.gravity = g or Gravity.CENTER_VERTICAL }
    }

    private fun lines(v: View) = (v as? TextView)?.layout?.lineCount ?: 1

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val left = paddingLeft; val right = r - l - paddingRight
        fun place(v: View, top: Int, atStart: Boolean) {
            val x = if (atStart == !rtl) left else right - v.measuredWidth
            v.layout(x, top, x + v.measuredWidth, top + v.measuredHeight)
        }
        if (stacked) {
            place(label, paddingTop, true)
            place(value, paddingTop + label.measuredHeight, true)
        } else {
            val h = b - t - paddingTop - paddingBottom
            place(label, paddingTop + (h - label.measuredHeight) / 2, true)
            place(value, paddingTop + (h - value.measuredHeight) / 2, false)
        }
    }
}
