// SPDX-License-Identifier: GPL-3.0-or-later
package com.gnutux.gtbms.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vanaccess.bms.reports.Advisor
import com.vanaccess.bms.reports.ChargeAdvice
import com.vanaccess.bms.reports.ChargePredictor
import com.vanaccess.bms.reports.Session
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Palette {
    val bg = Color(0xFF12141C); val card = Color(0xFF1E2130); val tile = Color(0xFF262A3B)
    val text = Color(0xFFE6E9F2); val grey = Color(0xFF9BA3B8)
    val green = Color(0xFF43D17A); val blue = Color(0xFF4DA3FF); val orange = Color(0xFFF5B83D); val red = Color(0xFFF0544F)
}

internal fun f(p: String, vararg a: Any) = String.format(Locale.US, p, *a)
internal fun socColor(soc: Int) = when { soc >= 50 -> Palette.green; soc >= 20 -> Palette.orange; else -> Palette.red }
/** Numbers and units keep their left-to-right order inside Arabic text. */
internal fun iso(s: String) = "⁦$s⁩"
/** A range: each end whole, the order following the interface (start on the right in Arabic). */
internal fun range(a: String, b: String) = com.vanaccess.bms.text.Bidi.range(a, b)
/** A value laid out in the interface's direction, each part whole (core Bidi). */
internal fun para(s: String) = com.vanaccess.bms.text.Bidi.paragraph(com.vanaccess.bms.text.Bidi.value(s), Tr.rtl)

@Composable
internal fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.background(Palette.card, RoundedCornerShape(18.dp)).padding(16.dp), content = content)

@Composable
internal fun Metric(label: String, value: String, color: Color = Palette.text, modifier: Modifier = Modifier) =
    Column(modifier.background(Palette.tile, RoundedCornerShape(14.dp)).padding(14.dp)) {
        Text(label, color = Palette.grey, fontSize = 13.sp)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(value, color = color, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }

@Composable
internal fun LiveScreen(st: Monitor.State, monitor: Monitor) {
    val b = st.basic ?: return
    val state = when { b.current > 0.1 -> "st_charging" to Palette.green; b.current < -0.1 -> "st_discharging" to Palette.blue; else -> "st_idle" to Palette.grey }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.weight(1.2f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(Tr["soc"], color = Palette.grey, fontSize = 14.sp)
                        Text(iso("${b.soc}%"), color = socColor(b.soc), fontSize = 64.sp, fontWeight = FontWeight.Bold)
                        Text(Res.s(state.first), color = state.second, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        // How old the values are, when they are not live
                        if (st.kept || st.problem != null) Text(String.format(java.util.Locale.US, Tr["readAt"], iso(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(st.clock)))),
                            color = Palette.orange, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    BatteryGauge(monitor.settings.design, b.soc, if (st.kept) 0.0 else b.current, height = 170.dp)
                }
            }
            Column(Modifier.weight(2f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Metric(Tr["voltage"], f("%.2f V", b.packVoltage), modifier = Modifier.weight(1f))
                    Metric(Tr["current"], f("%+.1f A", b.current), state.second, Modifier.weight(1f))
                    Metric(Tr["power"], f("%.0f W", abs(b.powerWatts)), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Metric(Tr["remain"], f("%.1f Ah", b.remainCapacity), modifier = Modifier.weight(1f))
                    Metric(Tr["full"], f("%.1f Ah", b.fullCapacity), modifier = Modifier.weight(1f))
                    Metric(Tr["cycles"], "${b.cycleCount}", modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Metric(Tr["temp"], b.temperatures.joinToString("  ") { f("%.0f°C", it) }.ifEmpty { "—" }, modifier = Modifier.weight(1f))
                    Metric(Tr["mos"], b.mosTemperatures.ifEmpty { listOfNotNull(b.mosTemperature) }.joinToString("  ") { f("%.0f°C", it) }.ifEmpty { "—" }, modifier = Modifier.weight(1f))
                    Metric(Tr["delta"], if (st.cells.size > 1) f("%.0f mV", (st.cells.max() - st.cells.min()) * 1000) else "—", modifier = Modifier.weight(1f))
                }
            }
        }
        // What the charge left still covers, at this vehicle's consumption learned from its trips
        val version by monitor.reportsVersion.collectAsState()
        val whKm = remember(version) { runCatching { com.vanaccess.bms.reports.TripLearn.consumption(monitor.store.list(200).filter { it.type == com.vanaccess.bms.reports.Session.TYPE_TRIP }.take(20))?.first }.getOrNull() }
        if (whKm != null && whKm > 0 || st.cells.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (whKm != null && whKm > 0) {
                // The phone's own estimate (reserve kept back, nominal voltage, cold): the same range on both
                val lim = monitor.settings.limits
                val r = com.vanaccess.bms.reports.RangeEstimator.estimate(b.remainCapacity, b.fullCapacity, b.packVoltage, lim.cells ?: st.cells.size,
                    com.vanaccess.bms.reports.BatteryModel.nominalCell(lim.cellOvMv?.let { com.vanaccess.bms.reports.BatteryModel.chemistryOf(it) }),
                    whKm, null, 0.0, b.temperatures.minOrNull())
                if (r != null) Metric(Res.s("m_range"), f("≈ %.0f km", r.km), Palette.green, Modifier.weight(1f))
            }
            if (st.cells.isNotEmpty()) Card(Modifier.weight(3f)) { CellsStrip(st.cells, b.balanceBits) }
        }
        ChargeCard(st, monitor)
    }
}

/** While charging: since when, how much, what comes next (the phone's estimate), and the alarm's target. */
@Composable
private fun ChargeCard(st: Monitor.State, monitor: Monitor) {
    val b = st.basic ?: return
    val live = st.charge
    if (live == null && b.current <= 0.1) return
    Card(Modifier.fillMaxWidth()) {
        Text(Tr["charge"], color = Palette.green, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        live?.let {
            val hm = SimpleDateFormat("HH:mm", Locale.US).format(Date(it.startMs))
            Text(Res.s(if (it.stopped) "live_charge_stopped" else "live_charge", hm, it.ah), color = Palette.text, fontSize = 15.sp)
        }
        val p = monitor.predict()
        val eta = when {
            p == null -> null
            p.kind == ChargePredictor.Kind.CUT_SOON -> if (p.hours < 2 / 60.0) Res.s("eta_cut_now", p.cell) else Res.s("eta_cut_soon", Math.ceil(p.hours * 60).toInt(), p.cell)
            else -> listOfNotNull(p.step?.let { st -> p.stepH?.let { Res.s("eta_step", st, Res.dur(it * 3600)) } },
                if (p.kind == ChargePredictor.Kind.CUT) Res.s("eta_end", Res.dur(p.hours * 3600)) else Res.s("eta_100", Res.dur(p.hours * 3600))).let { com.vanaccess.bms.text.Bidi.joinAll(it) }
        }
        eta?.let { Text(it, color = if (p?.kind == ChargePredictor.Kind.CUT_SOON) Palette.orange else Palette.blue, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
        Spacer(Modifier.height(10.dp))
        var target by remember { mutableStateOf(if (monitor.settings.highEnabled) monitor.settings.highSoc else 0) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(Tr["target"], color = Palette.grey)
            listOf(80, 90, 100, 0).forEach { pct ->
                FilterChip(selected = target == pct, onClick = {
                    target = pct
                    if (pct == 0) monitor.settings.highEnabled = false else { monitor.settings.highEnabled = true; monitor.settings.highSoc = pct }
                }, label = { Text(if (pct == 0) Tr["off"] else Res.s("limit_preset", pct)) })
            }
        }
    }
}

@Composable
internal fun CellsScreen(cells: List<Double>, balance: Long) {
    if (cells.isEmpty()) return
    val mx = cells.max(); val mn = cells.min()
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Metric(Tr["highest"] + " #${cells.indexOf(mx) + 1}", f("%.3f V", mx), Palette.red, Modifier.weight(1f))
            Metric(Tr["lowest"] + " #${cells.indexOf(mn) + 1}", f("%.3f V", mn), Palette.blue, Modifier.weight(1f))
            Metric(Tr["delta"], f("%.0f mV", (mx - mn) * 1000), if ((mx - mn) * 1000 < 30) Palette.green else Palette.orange, Modifier.weight(1f))
            Metric(Tr["average"], f("%.3f V", cells.average()), modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Text(String.format(Locale.US, Tr["count"], cells.size), color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(GridCells.Adaptive(110.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(cells) { i, v ->
                val border = when (v) { mx -> Palette.red; mn -> Palette.blue; else -> Color.Transparent }
                Column(Modifier.background(Palette.tile, RoundedCornerShape(14.dp)).border(2.dp, border, RoundedCornerShape(14.dp)).padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("#${i + 1}" + if (balance and (1L shl i) != 0L) " ⚖" else "", color = Palette.grey, fontSize = 13.sp)
                    Text("${Math.round(v * 1000)}", color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text("mV", color = Palette.grey, fontSize = 12.sp)
                }
            }
        }
    }
}

/** All cells at a glance: a bar each, highest red, lowest blue, ⚖ while balancing. */
@Composable
internal fun CellsStrip(cells: List<Double>, balance: Long) {
    val mx = cells.max(); val mn = cells.min()
    val lo = mn - 0.02; val hi = mx + 0.005
    Text(para(line(String.format(Locale.US, Tr["count"], cells.size), f("%.3f V", mn), f("%.3f V", mx), f("%.0f mV", (mx - mn) * 1000))), color = Palette.grey, fontSize = 13.sp)
    Spacer(Modifier.height(6.dp))
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().height(70.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            cells.forEachIndexed { i, v ->
                val frac = ((v - lo) / (hi - lo)).toFloat().coerceIn(0.05f, 1f)
                val c = when (v) { mx -> Palette.red; mn -> Palette.blue; else -> Palette.green }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(frac * 0.8f).background(c.copy(alpha = if (balance and (1L shl i) != 0L) 0.55f else 0.9f), RoundedCornerShape(3.dp)))
                    Text("${i + 1}", color = Palette.grey, fontSize = 9.sp)
                }
            }
        }
    }
}

// ── Reports ────────────────────────────────────────────────────────────────

internal fun kind(s: Session) = when (s.type) {
    Session.TYPE_CHARGE -> Triple("🔌", "rep_charge", Palette.green)
    Session.TYPE_DISCHARGE -> Triple("🔋", "rep_discharge", Palette.orange)
    else -> Triple("🛵", "rep_trip", Palette.blue)
}

internal fun summary(s: Session): String = when (s.type) {
    Session.TYPE_CHARGE -> listOf(range("${s.i("soc_start")}%", "${s.i("soc_end")}%"), Res.dur((s.endMs - s.startMs) / 1000.0),
        iso(f("+%.2f Ah", s.d("ah"))), iso(f("⌀ %.1f A", s.avgA))).let { com.vanaccess.bms.text.Bidi.joinAll(it) }
    Session.TYPE_DISCHARGE -> listOf(range("${s.i("soc_start")}%", "${s.i("soc_end")}%"), iso(f("−%.2f Ah", s.d("ah"))), iso(f("%.0f Wh", s.d("wh")))).let { com.vanaccess.bms.text.Bidi.joinAll(it) }
    else -> listOfNotNull(if (s.d("distance_km") > 0) iso(f("%.2f km", s.d("distance_km"))) else null, Res.dur((s.endMs - s.startMs) / 1000.0),
        iso(f("%.0f Wh", s.d("wh"))), if (!s.data.isNull("wh_per_km") && s.data.has("wh_per_km")) iso(f("%.1f Wh/km", s.d("wh_per_km"))) else null).let { com.vanaccess.bms.text.Bidi.joinAll(it) }
}

internal fun line(vararg parts: String?) = com.vanaccess.bms.text.Bidi.joinAll(parts.toList())

/** Recovered energy and free descent of one trip, as the phone shows them. */
internal fun regenRows(s: Session, row: (String, String) -> Unit) {
    val wh = s.d("regen_wh")
    if (s.d("coast_km") >= 0.05) row("coast_row", line(f("%.2f km", s.d("coast_km")), Res.dur(s.d("coast_s"))))
    if (wh < 0.05) return
    row("regen_energy", f("%.1f Wh  •  %.3f Ah", wh, s.d("regen_ah")))
    com.vanaccess.bms.reports.RegenMeter.sharePct(wh, s.d("wh"))?.let { row("regen_share", iso(f("%.1f%%", it))) }
    row("regen_times", line("${s.i("regen_n")}", Res.dur(s.d("regen_s"))))
    row("regen_peak", f("%.1f A  •  %.0f W", s.d("regen_max_a"), s.d("regen_max_w")))
    if (s.d("regen_brake_wh") >= 0.05) row("regen_brake", iso(f("≈ %.1f Wh", s.d("regen_brake_wh"))))
    if (s.d("regen_hill_wh") >= 0.05) row("regen_hill", iso(f("≈ %.1f Wh", s.d("regen_hill_wh"))))
    if (!s.data.isNull("wh_per_km") && s.d("wh_per_km") > 0 && wh / s.d("wh_per_km") >= 0.01) row("regen_km", iso(f("≈ %.2f km", wh / s.d("wh_per_km"))))
}

/** The short warnings under a report (energy partly missed, Bluetooth gaps, protection). */
internal fun badges(s: Session) = buildList {
    if (s.b("energy_partial")) add("⚠ " + (if (s.d("energy_km") > 0) Res.s("rep_energy_part_km", s.d("energy_km"), s.d("distance_km")) else Res.s("rep_energy_partial")))
    else if (s.d("gap_s") >= 30) add("📶 " + Res.s("rep_gap", s.i("gap_s") / 60.0))
    if (s.b("ended_by_protection")) add("⚠ " + Res.s("rep_by_protection"))
    if (s.type == Session.TYPE_CHARGE && s.b("reached_full")) {
        val jumped = s.data.has("soc_before_stop") && s.i("soc_after_stop") - s.i("soc_before_stop") >= 2
        add(if (jumped) "🔋 " + Res.s("soc_jump", s.i("soc_before_stop"), s.i("soc_after_stop")) else "✓ " + Res.s("rep_full"))
    }
}

internal fun rows(s: Session): List<Pair<String, String>> {
    val r = mutableListOf<Pair<String, String>>()
    fun row(k: String, v: String) { r += Res.s(k) to v }
    fun sec(k: String) { r += Res.s(k) to SEC }
    val trip = s.type == Session.TYPE_TRIP
    sec(if (s.type == Session.TYPE_CHARGE) "sec_charge" else if (trip) "sec_ride" else "sec_energy")
    row("rep_duration", Res.dur((s.endMs - s.startMs) / 1000.0))
    row("rep_soc", range("${s.i("soc_start")}%", "${s.i("soc_end")}%"))
    if (!trip) row("rep_energy", f("%.2f Ah  •  %.0f Wh", s.d("ah"), s.d("wh")))
    if (s.type == Session.TYPE_CHARGE) {
        row("rep_avg_current", iso(f("%.1f A", s.avgA)))
        row("rep_charging_cur", iso(f("%.1f A", s.d("max_current"))))
        row("rep_max_v", iso(f("%.2f V", s.d("max_v"))))
        if (s.d("max_cell_v") > 0) row("rep_max_cell", Res.s("cell_at", s.d("max_cell_v"), s.i("max_cell_idx")))
        row("rep_max_delta", iso("${s.i("max_delta_mv")} mV"))
        if (s.data.has("stop_reason")) {
            sec("sec_stop")
            val reason = s.data.optString("stop_reason")
            row("rep_stop", when (reason) {
                "protection" -> if (s.i("stop_max_idx") > 0) Res.s("stop_protection_cell", s.i("stop_max_idx"), s.d("stop_max_cell")) else Res.s("stop_protection")
                "charger" -> Res.s("stop_charger"); "lost" -> Res.s("stop_lost"); else -> Res.s("stop_interrupted")
            })
            val before = s.i("soc_before_stop"); val shown = s.i("soc_after_stop")
            row("rep_stop_soc", (if (shown - before >= 2) Res.s("soc_jump", before, shown) else Res.s("soc_plain", shown)) +
                (if (shown - before >= 2 && s.data.has("soc_counted")) " " + Res.s("soc_counted", s.i("soc_counted")) else ""))
            if (s.data.has("stop_v")) row("rep_stop_v", iso(f("%.2f V", s.d("stop_v"))))
            if (s.i("stop_max_idx") > 0) {
                row("rep_stop_max", Res.s("cell_at", s.d("stop_max_cell"), s.i("stop_max_idx")))
                row("rep_stop_min", Res.s("cell_at", s.d("stop_min_cell"), s.i("stop_min_idx")))
                row("rep_stop_delta", iso("${s.i("stop_delta_mv")} mV"))
            }
            if (s.i("top_main") > 0) row("rep_top", Res.s("rep_top_val", s.i("top_start"), s.i("top_main"), s.i("top_main_pct"), s.i("stop_max_idx")))
            if (s.d("gap_s") >= 30) row("rep_gap_row", Res.s("stats_min", Math.round(s.d("gap_s") / 60).toInt().coerceAtLeast(1)))
            if (s.data.has("rest_v")) row("rep_rest", f("%.2f V  •  %d mV", s.d("rest_v"), s.i("rest_delta_mv")))
            if (s.data.has("target_v") || s.data.has("target_soc")) {
                val ok = (s.d("target_v") > 0 && s.d("max_v") >= s.d("target_v")) || (s.i("target_soc") > 0 && s.i("soc_before_stop") >= s.i("target_soc"))
                row("rep_target", line(s.d("target_v").takeIf { it > 0 }?.let { iso(f("%.1f V", it)) }, s.i("target_soc").takeIf { it > 0 }?.let { iso("$it%") },
                    Res.s(if (ok) "rep_target_yes" else "rep_target_no")))
            }
            if (s.data.has("eta_first_min")) {
                val real = (s.endMs - s.startMs) / 60000.0
                row("rep_eta", Res.s("rep_eta_val", Res.dur(s.d("eta_first_min") * 60), Res.dur(real * 60), Math.round(s.d("eta_first_min") - real).toInt()))
            }
        }
    } else {
        if (s.type == Session.TYPE_DISCHARGE) {
            row("rep_avg_current", iso(f("%.1f A", s.d("avg_current"))))
            row("rep_avg_power", iso(f("%.0f W", s.d("avg_power"))))
        }
        if (s.d("distance_km") > 0) {
            row("rep_distance", iso(f("%.2f km", s.d("distance_km"))))
            row("rep_moving", Res.dur(s.d("moving_s")))
            row("rep_max_speed", iso(f("%.0f km/h", s.d("max_speed"))))
            row("rep_avg_speed", iso(f("%.1f km/h", s.d("avg_speed"))))
            row("rep_hard_accel", iso("${s.i("hard_accel")}"))
        }
        if (trip) {
            sec("sec_energy")
            row("rep_energy", f("%.2f Ah  •  %.0f Wh", s.d("ah"), s.d("wh")))
            if (s.d("distance_km") > 0 && !s.data.isNull("wh_per_km") && s.data.has("wh_per_km")) row("rep_consumption", f("%.1f Wh/km  •  %.3f Ah/km", s.d("wh_per_km"), s.d("ah_per_km")))
            regenRows(s, ::row)
        }
        sec("sec_battery")
        row("rep_max_current", iso(f("%.1f A", s.d("max_current"))))
        row("rep_min_v", iso(f("%.2f V", s.d("min_v"))))
        if (s.d("min_cell_v") > 0) row("rep_min_cell", Res.s("cell_at", s.d("min_cell_v"), s.i("min_cell_idx")))
        if (s.i("max_delta_mv") > 0) row("rep_max_delta_load", s.deltaA?.let { Res.s("delta_at", s.i("max_delta_mv"), it) } ?: iso("${s.i("max_delta_mv")} mV"))
    }
    if (!s.data.isNull("max_temp") && s.data.has("max_temp")) {
        if (s.type == Session.TYPE_CHARGE) sec("sec_battery")
        row("rep_max_temp", iso(f("%.0f °C", s.d("max_temp"))))
    }
    return r
}

/** Value of a section heading in a list of rows. */
internal const val SEC = "\u0000"

/** Headings followed by no row are left out. */
internal fun dropEmpty(rows: List<Pair<String, String>>) =
    rows.filterIndexed { i, r -> r.second != SEC || rows.getOrNull(i + 1)?.let { it.second != SEC } == true }

/** The same recommendations as the phone, learned from the reports on this computer. */
internal fun advice(s: Session, monitor: Monitor): List<Advisor.Rec> {
    val lim = monitor.settings.limits
    return runCatching {
        val same = monitor.reports().list(5000).filter { it.battery == s.battery || it.battery.isBlank() }
        when (s.type) {
            Session.TYPE_CHARGE -> {
                val before = same.filter { it.type == Session.TYPE_CHARGE && (it.id == s.id || it.startMs < s.startMs) }
                val lastFull = before.firstOrNull { it.id != s.id && (it.b("reached_full") || it.b("ended_by_protection")) }
                Advisor.afterCharge(s, lim, lastFull?.let { ((s.endMs - it.endMs) / 86_400_000L).toInt() },
                    lim.cellOvMv?.let { ChargeAdvice.from(lim.cells ?: 0, it)?.chargerPackV }, Advisor.topDeltaMv(before, lim))
            }
            Session.TYPE_DISCHARGE -> Advisor.afterDischarge(s, lim)
            else -> same.filter { it.type == Session.TYPE_TRIP }.let { trips ->
                com.vanaccess.bms.reports.TripLearn.advice(s, lim, trips.take(20), trips.take(31))
            }
        }
    }.getOrDefault(emptyList())
}

internal fun levelColor(l: Advisor.Level) = when (l) {
    Advisor.Level.CRITICAL -> Palette.red; Advisor.Level.WARNING -> Palette.orange; Advisor.Level.INFO -> Palette.blue; Advisor.Level.OK -> Palette.green
}

// ── The ringing alarm ─────────────────────────────────────────────────────

/** The alarm in the app's design: what, how serious, and only its buttons stop it. */
@Composable
fun AlarmCard(r: Alarms.Ring, alarms: Alarms, modifier: Modifier = Modifier) {
    val accent = Color(r.level.color)
    MaterialTheme(colorScheme = darkColorScheme(primary = Palette.blue, background = Palette.bg, surface = Palette.card)) {
    CompositionLocalProvider(LocalLayoutDirection provides if (Tr.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Column(modifier.widthIn(max = 640.dp).background(Palette.card, RoundedCornerShape(24.dp)).border(2.dp, accent, RoundedCornerShape(24.dp)).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(r.title, color = Palette.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(iso(r.big), color = accent, fontSize = 72.sp, fontWeight = FontWeight.Bold)
            Text(Res.s(r.level.key), color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.border(2.dp, accent, RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 6.dp))
            Spacer(Modifier.height(16.dp))
            Text(r.text, color = Palette.text, fontSize = 18.sp, textAlign = TextAlign.Center)
            r.note?.let { Text(it, color = Palette.grey, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp)) }
            Spacer(Modifier.height(22.dp))
            val snooze = r.snoozeMin
            if (snooze != null) {
                Button(onClick = { alarms.unplugged() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E9E5B), contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(72.dp)) { Text(Res.s("away_done"), fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(10.dp))
                Button(onClick = { alarms.snooze() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3A3F55), contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(Res.s("alarm_snooze", snooze), fontSize = 18.sp) }
            } else Button(onClick = { alarms.dismiss() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD9443F), contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(80.dp)) { Text(Res.s("alarm_stop"), fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        }
    }
    }
}
