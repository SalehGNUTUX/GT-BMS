// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.ui

import android.content.Context
import com.vanaccess.bms.R
import com.vanaccess.bms.text.Bidi

/** Durations and values in the interface's language and direction (see core [Bidi]). */
object Fmt {
    fun dur(ctx: Context, seconds: Double): String =
        Bidi.duration(seconds, ctx.getString(R.string.dur_hm), ctx.getString(R.string.dur_m), ctx.getString(R.string.dur_s))

    /** Like getString, but numbers with a dot as everywhere else in the app (Arabic would write 3,456). */
    fun str(ctx: Context, id: Int, vararg args: Any?): String = String.format(java.util.Locale.US, ctx.getString(id), *args)

    fun value(s: String) = Bidi.value(s)

    /** Bluetooth signal in words, with its colour. */
    fun signal(dbm: Int): Pair<Int, String> = when {
        dbm >= -65 -> R.string.signal_strong to "#43D17A"
        dbm >= -80 -> R.string.signal_good to "#43D17A"
        dbm >= -90 -> R.string.signal_weak to "#F5B83D"
        else -> R.string.signal_poor to "#F0544F"
    }

    fun rtl(ctx: Context) = ctx.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL

    /**
     * The direction of the app's own language for a TextView. Not TEXT_DIRECTION_LOCALE: that one
     * follows the phone's system language, so with Arabic chosen inside the app a range like
     * "92% – 89%" still came out left to right.
     */
    fun dir(ctx: Context) = if (rtl(ctx)) android.view.View.TEXT_DIRECTION_RTL else android.view.View.TEXT_DIRECTION_LTR

    /** Parts joined in the interface's direction, for views the system lays out (notifications, widgets). */
    fun line(ctx: Context, vararg parts: String?) = Bidi.paragraph(Bidi.joinAll(parts.toList()), rtl(ctx))
}
