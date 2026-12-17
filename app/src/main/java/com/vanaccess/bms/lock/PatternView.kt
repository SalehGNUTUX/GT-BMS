// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.lock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/** Nine dots joined with a finger; [onDone] gets the pattern as digits ("0124"). */
class PatternView(context: Context) : View(context) {
    var onDone: ((String) -> Unit)? = null
    private val dp = resources.displayMetrics.density
    private var path = listOf<Int>()
    private var fx = -1f; private var fy = -1f
    private var wrong = false
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5 * dp; strokeCap = Paint.Cap.ROUND }
    private val clear = Runnable { path = emptyList(); wrong = false; invalidate() }

    fun reset(error: Boolean = false) {
        removeCallbacks(clear)
        if (error) { wrong = true; invalidate(); postDelayed(clear, 700) } else clear.run()
    }

    override fun onMeasure(w: Int, h: Int) {
        val side = minOf(resolveSize((270 * dp).toInt(), w), (270 * dp).toInt())
        setMeasuredDimension(side, side)
    }

    private fun x(i: Int) = width * (i % 3 * 2 + 1) / 6f
    private fun y(i: Int) = height * (i / 3 * 2 + 1) / 6f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return true
        fun at(px: Float, py: Float) {
            val d = (0..8).firstOrNull { hypot(px - x(it), py - y(it)) < width / 9f } ?: return
            val next = LockRules.extend(path, d)
            if (next.size != path.size) { path = next; performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); reset(); at(e.x, e.y) }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.historySize) at(e.getHistoricalX(i), e.getHistoricalY(i))
            MotionEvent.ACTION_UP -> { fx = -1f; at(e.x, e.y); invalidate(); if (path.isNotEmpty()) onDone?.invoke(path.joinToString("")); return true }
            MotionEvent.ACTION_CANCEL -> { fx = -1f; reset(); return true }
        }
        at(e.x, e.y); fx = e.x; fy = e.y
        invalidate()
        return true
    }

    override fun onDraw(c: Canvas) {
        val col = Color.parseColor(if (wrong) "#F0544F" else "#4DA3FF")
        line.color = col
        for (i in 1 until path.size) c.drawLine(x(path[i - 1]), y(path[i - 1]), x(path[i]), y(path[i]), line)
        if (fx >= 0 && path.isNotEmpty()) c.drawLine(x(path.last()), y(path.last()), fx, fy, line)
        for (i in 0..8) {
            val on = i in path
            if (on) { dot.color = col; dot.alpha = 0x40; c.drawCircle(x(i), y(i), 22 * dp, dot) }
            dot.color = if (on) col else Color.parseColor("#9BA3B8"); dot.alpha = 0xFF
            c.drawCircle(x(i), y(i), (if (on) 9 else 7) * dp, dot)
        }
    }

    override fun onDetachedFromWindow() { removeCallbacks(clear); super.onDetachedFromWindow() }
}
