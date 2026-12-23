// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.reports

import org.junit.Assert.*
import org.junit.Test

class ChargeAmendTest {
    private val h = 3_600_000L
    private val lost = 21 * h + 20 * 60_000L          // 21:20, link lost at 51 %
    private val back = 34 * h + 19 * 60_000L          // 10:19 next day, 87 %, charger off (timer)

    private fun fill(unplugged: Long = 0L, now: Long = back, socNow: Int = 87, remainNow: Double = 25.6, other: Boolean = false) =
        ChargeAmend.fill(now, lost, 51, 15.0, 76.78, 5.0, 4.9, socNow, remainNow, 76.80, 29.4, unplugged, other)

    @Test fun nightOutOfRangeEndsByTheChargingRate() {
        val f = fill()!!
        assertEquals(87, f.socEnd)
        assertEquals(10.6, f.addedAh, 0.01)
        // 10.6 Ah at 5 A ≈ 2 h 7 min after 21:20 → about 23:27 (the plug timer cut at 23:31)
        assertEquals(lost + (10.6 / 5.0 * h).toLong(), f.endMs)
        assertEquals(ChargeAmend.How.RATE, f.how)
        assertTrue(f.addedWh > 10.6 * 76)
    }

    @Test fun pressAfterTheChargerStoppedKeepsTheRate() {
        val f = fill(unplugged = 23 * h + 40 * 60_000L)!!
        assertEquals(ChargeAmend.How.RATE, f.how)
    }

    @Test fun pressBeforeTheEstimateIsTheEnd() {
        val press = 22 * h + 50 * 60_000L
        val f = fill(unplugged = press)!!
        assertEquals(ChargeAmend.How.USER, f.how)
        assertEquals(press, f.endMs)
    }

    @Test fun aPressFromAnotherChargeIsIgnored() {
        assertEquals(ChargeAmend.How.RATE, fill(unplugged = lost - h)!!.how)
    }

    @Test fun nothingGainedOrUsedMeanwhileLeavesItAlone() {
        assertNull(fill(socNow = 51, remainNow = 15.05))
        assertNull(fill(socNow = 40, remainNow = 11.8))
    }

    @Test fun anotherReportSinceOrTooOldLeavesItAlone() {
        assertNull(fill(other = true))
        assertNull(fill(now = lost + ChargeAmend.WINDOW_MS + 1))
    }

    @Test fun counterJumpAtTheCutIsCappedByTheCharger() {
        // 20 minutes later the BMS claims 20 Ah more: the charger could put in ≈ 1.75 Ah
        val f = fill(now = lost + 20 * 60_000L, socNow = 100, remainNow = 35.0)!!
        assertEquals(5.0 / 3 * 1.05, f.addedAh, 0.01)
        assertTrue(f.endMs <= lost + 20 * 60_000L)
    }

    @Test fun unknownCounterUsesTheLevel() {
        val f = ChargeAmend.fill(back, lost, 51, 0.0, 76.78, 0.0, 5.0, 87, 0.0, 76.8, 29.4, 0L, false)!!
        assertEquals(0.36 * 29.4, f.addedAh, 0.01)
    }
}
