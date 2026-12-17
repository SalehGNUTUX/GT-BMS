// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.reports

/**
 * Usual cold tyre pressures by kind of vehicle (bar). Only a starting point: the figure on the
 * vehicle's plate or the tyre's sidewall comes first, and every text showing these says so.
 */
object Tires {
    data class Usual(val frontLo: Double, val frontHi: Double, val rearLo: Double, val rearHi: Double)

    private const val PSI = 14.5038

    fun usual(vehicle: String?): Usual? = when (vehicle) {
        "ebike" -> Usual(2.8, 4.5, 3.0, 4.8)
        "escooter" -> Usual(2.5, 3.5, 2.8, 3.8)
        "emoto" -> Usual(1.8, 2.2, 2.0, 2.5)
        "ecar" -> Usual(2.2, 2.5, 2.2, 2.6)
        "etrike" -> Usual(2.2, 3.0, 2.5, 3.5)
        "wheelchair" -> Usual(2.4, 3.4, 2.4, 3.4)
        else -> null
    }

    fun bar(lo: Double, hi: Double) = String.format(java.util.Locale.US, "%.1f–%.1f", lo, hi)
    fun psi(lo: Double, hi: Double) = "${Math.round(lo * PSI)}–${Math.round(hi * PSI)}"
}
