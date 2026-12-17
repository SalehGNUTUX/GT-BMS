// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.reports

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Consumption over a period: distance, energy, what it cost, and what the same distance would
 * have cost with fuel. Each report is costed at the prices of its own day (PriceBook), so a new
 * price never rewrites the past. Shared by the phone and the computer.
 */
object Consumption {

    data class Sum(
        val trips: Int,
        val km: Double,
        val wh: Double,
        /** Only over trips with both a distance and whole energy. */
        val whPerKm: Double?,
        val regenWh: Double,
        val charges: Int,
        val chargedAh: Double,
        val chargedWh: Double,
        /** Null when no trip of the period has an energy price. */
        val elec: Double?,
        /** Null when no trip of the period has fuel prices, or there is no distance. */
        val fuel: Double?,
        val litres: Double?,
    ) {
        val saved: Double? get() = if (elec != null && fuel != null) fuel - elec else null
        /** The distance the recovered energy gives back, at the period's own consumption. */
        val regenKm: Double? get() = whPerKm?.takeIf { it > 0 && regenWh > 0 }?.let { regenWh / it }
        val perKm: Double? get() = if (elec != null && km > 0) elec / km else null
    }

    data class Month(val key: String, val km: Double, val wh: Double, val elec: Double, val fuel: Double)

    /** Reports that started within the last [days] days before [now]; 0 = all. */
    fun within(all: List<Session>, days: Int, now: Long): List<Session> =
        if (days <= 0) all else all.filter { it.startMs >= now - days * 86_400_000L }

    fun of(trips: List<Session>, charges: List<Session>, prices: (Long) -> Prices): Sum {
        val km = trips.sumOf { it.d("distance_km") }
        val wh = trips.sumOf { it.d("wh") }
        val whole = trips.filter { it.d("distance_km") > 0 && !it.b("energy_partial") }
        val wholeKm = whole.sumOf { it.d("distance_km") }
        val priced = trips.map { it to prices(it.startMs) }
        val elec = if (priced.any { it.second.hasEnergy })
            priced.sumOf { (t, p) -> if (p.hasEnergy) EnergyCost.cost(t.d("wh"), p.kwh) else 0.0 } else null
        val withFuel = priced.filter { it.second.hasFuel }
        val fuel = if (withFuel.isNotEmpty() && km > 0)
            withFuel.sumOf { (t, p) -> EnergyCost.fuel(t.d("distance_km"), p.l100, p.fuel) } else null
        val litres = if (fuel != null) withFuel.sumOf { (t, p) -> t.d("distance_km") * p.l100 / 100 } else null
        return Sum(
            trips = trips.size, km = km, wh = wh,
            whPerKm = if (wholeKm > 0) whole.sumOf { it.d("wh") } / wholeKm else null,
            regenWh = trips.sumOf { it.d("regen_wh") },
            charges = charges.size, chargedAh = charges.sumOf { it.d("ah") }, chargedWh = charges.sumOf { it.d("wh") },
            elec = elec, fuel = fuel, litres = litres,
        )
    }

    /** Month by month (yyyy-MM, newest first), each trip at its own day's prices. */
    fun months(trips: List<Session>, prices: (Long) -> Prices): List<Month> {
        val fmt = SimpleDateFormat("yyyy-MM", Locale.US)
        return trips.groupBy { fmt.format(Date(it.startMs)) }.toSortedMap(compareByDescending { it }).map { (m, l) ->
            val pr = l.map { it to prices(it.startMs) }
            Month(m, l.sumOf { it.d("distance_km") }, l.sumOf { it.d("wh") },
                pr.sumOf { (t, p) -> if (p.hasEnergy) EnergyCost.cost(t.d("wh"), p.kwh) else 0.0 },
                pr.sumOf { (t, p) -> if (p.hasFuel) EnergyCost.fuel(t.d("distance_km"), p.l100, p.fuel) else 0.0 })
        }
    }
}
