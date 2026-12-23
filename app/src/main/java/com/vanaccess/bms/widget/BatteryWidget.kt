// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.vanaccess.bms.R
import com.vanaccess.bms.data.AppPreferences
import com.vanaccess.bms.ui.MainActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Home-screen widgets in three sizes: level and the details chosen in the settings
 * ([WidgetItems]). Fed by BleService through [AppPreferences.liveSummary] (no polling of its own),
 * and by the charge plan, so the end of a charge stays right away from the battery.
 */
class BatteryWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    companion object {
        /** Push the latest summary to every placed widget. */
        fun refresh(context: Context) {
            val m = AppWidgetManager.getInstance(context) ?: return
            fun each(c: Class<*>, make: (Context) -> RemoteViews) {
                val ids = runCatching { m.getAppWidgetIds(ComponentName(context, c)) }.getOrNull() ?: return
                if (ids.isNotEmpty()) runCatching { val rv = make(context); ids.forEach { m.updateAppWidget(it, rv) } }
            }
            each(BatteryWidget::class.java, ::views)
            each(BatteryWidgetSmall::class.java, ::smallViews)
            each(BatteryWidgetLarge::class.java, ::largeViews)
        }

        /** Draw the Live design's gauge (static) into a bitmap for the widget. */
        fun gaugeBitmap(context: Context, design: String, soc: Int, current: Double): android.graphics.Bitmap {
            val dm = context.resources.displayMetrics
            val view: android.view.View
            val (wDp, hDp) = when (design) {
                "ring" -> {
                    view = com.vanaccess.bms.ui.battery.RingGaugeView(context).apply { level = soc; charging = current > 0.1 }
                    76 to 76
                }
                in com.vanaccess.bms.ui.battery.StyledGaugeView.STYLES -> {
                    view = com.vanaccess.bms.ui.battery.StyledGaugeView(context).apply { style = design; animate = false; level = soc; this.current = current }
                    when (design) { "horizontal" -> 76 to 36; "arc" -> 76 to 66; else -> 42 to 72 }
                }
                "segments" -> {
                    view = com.vanaccess.bms.ui.battery.SegmentGaugeView(context).apply { animate = false; level = soc; this.current = current }
                    42 to 72
                }
                else -> {
                    view = com.vanaccess.bms.ui.battery.BatteryGaugeView(context).apply { level = soc; charging = current > 0.1 }
                    40 to 68
                }
            }
            val w = (wDp * dm.density).toInt(); val h = (hDp * dm.density).toInt()
            view.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            view.layout(0, 0, w, h)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            return bmp
        }

        private fun socColor(soc: Int) = Color.parseColor(when { soc >= 50 -> "#43D17A"; soc >= 25 -> "#F5B83D"; else -> "#F0544F" })

        private fun open(context: Context) = PendingIntent.getActivity(context, 30, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** Gauge and level, the same in every model. */
        private fun head(context: Context, v: RemoteViews, s: AppPreferences.LiveSummary) {
            val design = AppPreferences(context).liveDesign
            v.setImageViewBitmap(R.id.w_gauge, gaugeBitmap(context, design, s.soc, s.current))
            // The ring already shows the percentage inside it
            v.setViewVisibility(R.id.w_soc, if (design == "ring") View.GONE else View.VISIBLE)
            v.setTextViewText(R.id.w_soc, com.vanaccess.bms.text.Bidi.ltr("${s.soc}%"))
            v.setTextColor(R.id.w_soc, socColor(s.soc))
        }

        /** Wide model: the chosen details as short lines, two per line. */
        internal fun views(context: Context): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_battery)
            val s = AppPreferences(context).liveSummary
            if (s == null) {
                v.setTextViewText(R.id.w_soc, "—")
                v.setTextViewText(R.id.w_line, context.getString(R.string.waiting_data))
                v.setViewVisibility(R.id.w_range, View.GONE)
                v.setTextViewText(R.id.w_time, "")
            } else {
                head(context, v, s)
                val items = WidgetItems.values(context, s)
                val time = items.firstOrNull { it.key == "time" }
                val short = items.filter { it.key != "time" }.map { if (it.named) com.vanaccess.bms.ui.Fmt.line(context, it.label, it.value) else it.value }
                val lines = short.chunked(2).take(2).map { com.vanaccess.bms.ui.Fmt.line(context, *it.toTypedArray()) }
                v.setTextViewText(R.id.w_line, lines.getOrNull(0) ?: "")
                v.setViewVisibility(R.id.w_range, if (lines.size > 1) View.VISIBLE else View.GONE)
                v.setTextViewText(R.id.w_range, lines.getOrNull(1) ?: "")
                v.setTextViewText(R.id.w_time, time?.value ?: "")
            }
            v.setOnClickPendingIntent(R.id.w_root, open(context))
            return v
        }

        /** Small model: one line, the most useful now (end of charge, else range, else time). */
        internal fun smallViews(context: Context): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_battery_small)
            val s = AppPreferences(context).liveSummary
            if (s == null) v.setTextViewText(R.id.w_line, context.getString(R.string.waiting_data))
            else {
                head(context, v, s)
                val now = System.currentTimeMillis()
                val plan = WidgetItems.plan(context, s)?.takeIf { it.fullAt > now }
                val hm = SimpleDateFormat("HH:mm", Locale.US)
                v.setTextViewText(R.id.w_line, when {
                    plan != null -> com.vanaccess.bms.ui.Fmt.line(context, context.getString(R.string.wi_eta), context.getString(R.string.wi_at, hm.format(Date(plan.fullAt))))
                    s.rangeKm != null && now - s.timeMs <= WidgetItems.STALE_MS -> com.vanaccess.bms.text.Bidi.ltr(String.format(Locale.US, "≈ %.0f km", s.rangeKm))
                    else -> hm.format(Date(s.timeMs))
                })
            }
            v.setOnClickPendingIntent(R.id.w_root, open(context))
            return v
        }

        /** Large model: name, state, time, and every chosen detail with its name. */
        internal fun largeViews(context: Context): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_battery_large)
            v.removeAllViews(R.id.w_col1); v.removeAllViews(R.id.w_col2)
            val s = AppPreferences(context).liveSummary
            if (s == null) v.setTextViewText(R.id.w_name, context.getString(R.string.waiting_data))
            else {
                head(context, v, s)
                val now = System.currentTimeMillis()
                v.setTextViewText(R.id.w_name, s.name ?: context.getString(R.string.lbl_battery))
                v.setTextViewText(R.id.w_state, WidgetItems.state(context, s, now))
                v.setTextViewText(R.id.w_time, SimpleDateFormat("HH:mm", Locale.US).format(Date(s.timeMs)))
                val items = WidgetItems.values(context, s, now).filter { it.key != "time" && it.key != "state" }
                items.take(8).forEachIndexed { i, (_, label, value) ->
                    val item = RemoteViews(context.packageName, R.layout.widget_item)
                    item.setTextViewText(R.id.wi_label, label)
                    item.setTextViewText(R.id.wi_value, value)
                    v.addView(if (i % 2 == 0) R.id.w_col1 else R.id.w_col2, item)
                }
            }
            v.setOnClickPendingIntent(R.id.w_root, open(context))
            return v
        }
    }
}

class BatteryWidgetSmall : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, BatteryWidget.smallViews(context)) }
    }
}

class BatteryWidgetLarge : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, BatteryWidget.largeViews(context)) }
    }
}
