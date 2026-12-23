// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.reports

import kotlin.math.max
import kotlin.math.min

/**
 * A charge saved as "connection lost" usually went on far from the phone: when the battery is
 * heard again with more charge, that report is completed instead of leaving a 3-minute charge
 * and a gain no report explains. Pure, unit-tested.
 *
 * The end time comes from, in order: the moment the owner said "I unplugged it", if the charge
 * could have reached the new level by then; else the time the last charging current needed to
 * put in what was gained (a charger that stopped by itself stopped then); never after now.
 */
object ChargeAmend {
    /** A lost charge older than this is left as it is: too much may have happened. */
    const val WINDOW_MS = 48 * 3_600_000L

    enum class How { USER, RATE }

    data class Fill(val addedAh: Double, val addedWh: Double, val endMs: Long, val socEnd: Int, val how: How)

    /**
     * @param endMs end of the saved charge (its last reading)
     * @param remainEnd BMS counter then (0 = unknown: from the SOC instead)
     * @param ampsEnd charging current then (0 = unknown: the report's average)
     * @param unpluggedMs when the owner pressed "I unplugged it" (0 = not pressed)
     * @param otherSince a trip or other report began after [endMs]: the gap is not one charge
     */
    fun fill(now: Long, endMs: Long, socEnd: Int, remainEnd: Double, packEnd: Double, ampsEnd: Double, avgA: Double,
             socNow: Int, remainNow: Double, packNow: Double, fullAh: Double, unpluggedMs: Long, otherSince: Boolean): Fill? {
        if (otherSince || now <= endMs || now - endMs > WINDOW_MS || fullAh <= 0) return null
        val gained = if (remainEnd > 0 && remainNow > 0) remainNow - remainEnd else (socNow - socEnd) / 100.0 * fullAh
        if (gained < max(0.2, fullAh * 0.015) || socNow < socEnd) return null
        val amps = if (ampsEnd > 0.3) ampsEnd else avgA
        if (amps <= 0.3) return null
        val silentH = (now - endMs) / 3_600_000.0
        // The BMS counter jumps to full at the cut: never more than the charger could deliver
        val ah = min(gained, amps * silentH * 1.05)
        val byRate = endMs + (ah / amps * 3_600_000).toLong()
        val user = unpluggedMs.takeIf { it in (endMs + 1)..now }
        val (end, how) = if (user != null && user <= byRate) user to How.USER else min(byRate, now) to How.RATE
        // Charging voltage sits above the resting one read now
        val v = max(packEnd, packNow)
        return Fill(ah, ah * v, end, socNow, how)
    }
}
