// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.reports

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConsumptionTest {
    private val day = 86_400_000L
    private fun trip(t: Long, km: Double, wh: Double, partial: Boolean = false) = Session(0, Session.TYPE_TRIP, t, t + 600_000, "",
        JSONObject().put("distance_km", km).put("wh", wh).put("energy_partial", partial))
    private fun charge(t: Long, wh: Double) = Session(0, Session.TYPE_CHARGE, t, t + 3_600_000, "", JSONObject().put("wh", wh).put("ah", wh / 72))

    @Test fun eachTripAtItsOwnDaysPrices() {
        // 1.0/kWh before day 10, 2.0 after; fuel 10 per litre at 2 L/100 km throughout
        val prices = { t: Long -> if (t < 10 * day) Prices(0, 1.0, "MAD", 10.0, 2.0) else Prices(10 * day, 2.0, "MAD", 10.0, 2.0) }
        val trips = listOf(trip(1 * day, 10.0, 85.0), trip(11 * day, 10.0, 85.0))
        val s = Consumption.of(trips, listOf(charge(2 * day, 720.0)), prices)
        assertEquals(20.0, s.km, 1e-9)
        assertEquals(8.5, s.whPerKm!!, 1e-9)
        // 85 Wh at the wall = 0.1 kWh: 0.1 + 0.2
        assertEquals(0.3, s.elec!!, 1e-9)
        assertEquals(4.0, s.fuel!!, 1e-9)
        assertEquals(0.4, s.litres!!, 1e-9)
        assertEquals(3.7, s.saved!!, 1e-9)
        assertEquals(1, s.charges)
    }

    @Test fun noPricesNoCostAndPartialTripsLeftOutOfWhPerKm() {
        val s = Consumption.of(listOf(trip(0, 10.0, 100.0), trip(day, 10.0, 10.0, partial = true)), emptyList()) { Prices(0, 0.0, "", 0.0, 0.0) }
        assertNull(s.elec); assertNull(s.fuel); assertNull(s.saved)
        assertEquals(10.0, s.whPerKm!!, 1e-9)
    }

    @Test fun recoveredDistance() {
        val t = trip(0, 10.0, 200.0).also { it.data.put("regen_wh", 10.0) }
        assertEquals(0.5, Consumption.of(listOf(t), emptyList()) { Prices(0, 0.0, "", 0.0, 0.0) }.regenKm!!, 1e-9)
        assertNull(Consumption.of(listOf(trip(0, 10.0, 200.0)), emptyList()) { Prices(0, 0.0, "", 0.0, 0.0) }.regenKm)
    }

    /** Newest first: the last 20 km cost more per km than the 50 km before them. */
    @Test fun risingConsumption() {
        fun t(n: Int, whKm: Double) = List(n) { trip(0, 5.0, 5 * whKm).also { s -> s.data.put("gap_s", 0) } }
        val r = TripLearn.rising(t(4, 26.0) + t(10, 20.0))!!
        assertEquals(30.0, r.pct, 1e-9); assertEquals(20.0, r.beforeWhKm, 1e-9)
        assertNull(TripLearn.rising(t(4, 21.0) + t(10, 20.0)))      // within the usual scatter
        assertNull(TripLearn.rising(t(4, 26.0) + t(3, 20.0)))       // too little before it to compare
    }

    @Test fun periodAndMonths() {
        val now = 40 * day
        val all = listOf(trip(now - 2 * day, 5.0, 50.0), trip(now - 35 * day, 5.0, 50.0))
        assertEquals(1, Consumption.within(all, 7, now).size)
        assertEquals(2, Consumption.within(all, 0, now).size)
        val m = Consumption.months(all) { Prices(0, 1.0, "MAD", 0.0, 0.0) }
        assertEquals(2, m.size)
        assert(m[0].key > m[1].key)
    }
}
