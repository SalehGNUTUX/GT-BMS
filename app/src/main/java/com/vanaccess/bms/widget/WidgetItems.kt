// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.widget

import android.content.Context
import com.vanaccess.bms.R
import com.vanaccess.bms.data.AppPreferences
import com.vanaccess.bms.reports.ChargePlan
import com.vanaccess.bms.text.Bidi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The details a widget can show, chosen in the settings. The charge times come from the charge
 * plan, so they stay right while the phone is away from the battery.
 */
object WidgetItems {
    /** In the order they are shown. */
    val ALL = listOf("vi", "power", "range", "eta", "target", "state", "remain", "delta", "temp", "time")
    val DEFAULT = setOf("vi", "range", "eta", "time")

    fun label(key: String) = when (key) {
        "vi" -> R.string.wi_vi; "power" -> R.string.wi_power; "range" -> R.string.wi_range; "eta" -> R.string.wi_eta
        "target" -> R.string.wi_target; "state" -> R.string.wi_state; "remain" -> R.string.wi_remain
        "delta" -> R.string.wi_delta; "temp" -> R.string.wi_temp; else -> R.string.wi_time
    }

    /** After this long without a reading, the values are the last ones known. */
    const val STALE_MS = 3 * 60_000L

    private fun hm(ms: Long) = SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))
    private fun f(p: String, vararg a: Any) = String.format(Locale.US, p, *a)

    /** The charge being followed for this battery (by the clock), if any. */
    fun plan(ctx: Context, s: AppPreferences.LiveSummary): ChargePlan? {
        val p = AppPreferences(ctx)
        if (p.chargePlanDone) return null
        return ChargePlan.fromJson(p.chargePlan)?.takeIf { (s.battery == null || it.battery == s.battery) && it.fullAt > s.timeMs - 60_000 }
    }

    fun state(ctx: Context, s: AppPreferences.LiveSummary, now: Long): String = ctx.getString(when {
        now - s.timeMs > STALE_MS -> R.string.wi_state_old
        s.current > 0.1 -> R.string.st_charging
        s.current < -0.1 -> R.string.st_discharging
        else -> R.string.st_idle
    })

    data class Item(val key: String, val label: String, val value: String) {
        /** Needs its name on a short line: the bare value would not say what it is. */
        val named get() = key in setOf("eta", "target", "remain", "delta", "temp")
    }

    /** Each chosen detail that has a value now. */
    fun values(ctx: Context, s: AppPreferences.LiveSummary, now: Long = System.currentTimeMillis()): List<Item> {
        val prefs = AppPreferences(ctx)
        val chosen = prefs.widgetItems
        val plan = plan(ctx, s)
        val stale = now - s.timeMs > STALE_MS
        return ALL.filter { it in chosen }.mapNotNull { key ->
            val v: String? = when (key) {
                // An old current says nothing about now
                "vi" -> if (stale) f("%.2f V", s.voltage) else Bidi.join(f("%.2f V", s.voltage), f("%+.1f A", s.current))
                "power" -> f("%.0f W", kotlin.math.abs(s.voltage * s.current)).takeIf { !stale }
                "range" -> s.rangeKm?.let { f("≈ %.0f km", it) }
                "eta" -> plan?.fullAt?.let { ctx.getString(if (it > now) R.string.wi_at else R.string.wi_was, hm(it)) }
                "target" -> plan?.targetAt?.takeIf { plan.targetSoc in 1..99 }?.let { ctx.getString(if (it > now) R.string.wi_at else R.string.wi_was, hm(it)) }
                "state" -> state(ctx, s, now)
                "remain" -> s.remainAh.takeIf { it > 0 }?.let { f("%.1f Ah", it) }
                "delta" -> s.deltaMv?.let { "$it mV" }
                "temp" -> s.tempC?.let { if (prefs.temperatureUnit == "F") f("%.0f °F", it * 9 / 5 + 32) else f("%.0f °C", it) }
                else -> hm(s.timeMs)
            }
            val label = if (key == "target" && plan != null) ctx.getString(R.string.wi_target_n, plan.targetSoc) else ctx.getString(label(key))
            v?.let { Item(key, label, if (Bidi.hasRtl(it)) it else Bidi.ltr(it)) }
        }
    }
}
