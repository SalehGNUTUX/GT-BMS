// SPDX-License-Identifier: GPL-3.0-or-later
package com.gnutux.gtbms.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vanaccess.bms.reports.Advisor
import com.vanaccess.bms.reports.Consumption
import com.vanaccess.bms.reports.DayReport
import com.vanaccess.bms.reports.EnergyCost
import com.vanaccess.bms.reports.Point
import com.vanaccess.bms.reports.RegenMeter
import com.vanaccess.bms.reports.Session
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The report lists, as on the phone: all, charges, trips, daily; and the consumption over time. */
private enum class Filter(val label: () -> String) {
    ALL({ Res.s("rep_all") }), CHARGES({ Res.s("rep_charges") }), TRIPS({ Res.s("rep_trips") }),
    DAILY({ Res.s("rep_daily") }), USE({ Res.s("cons_title") })
}

@Composable
internal fun ReportsScreen(monitor: Monitor) {
    val version by monitor.reportsVersion.collectAsState()
    val simulated = monitor.state.collectAsState().value.simulated
    // Each battery its own record (the one this computer knows first); others can be browsed
    val known = remember(version, simulated) { runCatching {
        monitor.settings.battery.takeIf { it.isNotEmpty() }?.let { monitor.reports().claimUnowned(it) }
        monitor.reports().batteries() }.getOrDefault(emptyMap()) }
    var viewed by remember { mutableStateOf(ReportsMemory.battery ?: monitor.settings.battery.ifEmpty { null }) }
    LaunchedEffect(viewed) { ReportsMemory.battery = viewed }
    val all = remember(version, simulated, viewed) { runCatching { monitor.reports().list(5000).filter { viewed == null || it.battery == viewed } }.getOrDefault(emptyList()) }
    var filter by remember { mutableStateOf(runCatching { Filter.valueOf(ReportsMemory.filter) }.getOrDefault(Filter.ALL)) }
    LaunchedEffect(filter) { ReportsMemory.filter = filter.name }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            Filter.entries.forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label()) }) }
        }
        if (known.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            known.forEach { (addr, n) ->
                val name = if (addr == monitor.settings.battery) monitor.settings.batteryName.ifEmpty { addr } else addr
                FilterChip(selected = viewed == addr, onClick = { viewed = addr }, label = { Text("🔋 " + para(line(name, "$n"))) })
            }
        }
        if (all.isEmpty()) { Text(Res.s("rep_empty"), color = Palette.grey); return@Column }
        when (filter) {
            Filter.DAILY -> DailyList(all, monitor)
            Filter.USE -> ConsumptionPage(all, monitor)
            else -> SessionList(all.filter {
                when (filter) { Filter.CHARGES -> it.type == Session.TYPE_CHARGE; Filter.TRIPS -> it.type != Session.TYPE_CHARGE; else -> true }
            }, monitor)
        }
    }
}

/** The list shown last, kept while visiting other screens (and set by --filter for checks). */
object ReportsMemory { var filter = "ALL"; var battery: String? = null }

private val DATE = SimpleDateFormat("yyyy-MM-dd  HH:mm", Locale.US)

@Composable
private fun SessionList(list: List<Session>, monitor: Monitor) {
    var picked by remember(list) { mutableStateOf(list.firstOrNull()) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list) { s ->
                val (icon, label, color) = kind(s)
                Column(Modifier.fillMaxWidth().background(if (s == picked) Palette.tile else Palette.card, RoundedCornerShape(14.dp))
                    .clickable { picked = s }.padding(12.dp)) {
                    Row { Text("$icon " + Res.s(label), color = color, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(iso(DATE.format(Date(s.startMs))), color = Palette.grey, fontSize = 12.sp) }
                    Text(para(summary(s)), color = Palette.text, fontSize = 13.sp)
                    badges(s).takeIf { it.isNotEmpty() }?.let { Text(para(com.vanaccess.bms.text.Bidi.joinAll(it)), color = Palette.orange, fontSize = 12.sp) }
                }
            }
        }
        DetailCard(Modifier.weight(1.3f)) {
            val s = picked
            if (s == null) { Text(Tr["noReport"], color = Palette.grey); return@DetailCard }
            val (icon, label, color) = kind(s)
            Text("$icon " + Res.s(label) + "  " + iso(DATE.format(Date(s.startMs))), color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(when (s.data.optString("source")) { "desktop" -> Tr["fromPc"]; "simulation" -> Tr["simCharge"]; else -> Tr["fromPhone"] }, color = Palette.grey, fontSize = 12.sp)
            badges(s).forEach { Text(para(it), color = Palette.orange, fontSize = 13.sp) }
            Spacer(Modifier.height(8.dp))
            Rows(rows(s) + costRows(s, monitor.settings))
            Spacer(Modifier.height(10.dp))
            val recs = advice(s, monitor)
            if (recs.isNotEmpty()) Text(Res.s("sec_advice"), color = Palette.blue, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
            recs.forEach { r -> Text(Res.advice(r), color = levelColor(r.level), fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                .background(levelColor(r.level).copy(alpha = 0.12f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp)) }
            val pts = remember(s) { runCatching { monitor.reports().points(s.id) }.getOrDefault(emptyList()) }
            if (pts.size >= 3) {
                Text(Res.s("rep_chart"), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                PointsChart(pts, charge = s.type == Session.TYPE_CHARGE)
            }
        }
    }
}

@Composable
private fun DetailCard(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxHeight().background(Palette.card, RoundedCornerShape(18.dp)).padding(16.dp).verticalScroll(rememberScrollState()), content = content)

/** Rows in boxes, one per section ([SEC] headings), a thin line between rows. */
@Composable
private fun Rows(rows: List<Pair<String, String>>) {
    val groups = mutableListOf<Pair<String?, MutableList<Pair<String, String>>>>()
    dropEmpty(rows).forEach { (k, v) ->
        if (v == SEC) groups += k to mutableListOf() else (groups.lastOrNull() ?: (null to mutableListOf<Pair<String, String>>()).also { groups += it }).second += k to v
    }
    groups.forEach { (title, list) ->
        title?.let { Text(it, color = Palette.blue, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)) }
        Column(Modifier.fillMaxWidth().background(Palette.tile, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 2.dp)) {
            list.forEachIndexed { i, (k, v) ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
                LabelValue(k, para(v))
            }
        }
    }
}

/**
 * A label and its value: side by side when both fit whole on one line (label at the start,
 * value at the end), else the value under the label. Decided by measuring, so a word is
 * never cut in the middle, the same rule as the phone.
 */
@Composable
private fun LabelValue(k: String, v: String) {
    androidx.compose.ui.layout.Layout(
        { Text(k, color = Palette.grey); Text(v, color = Palette.text, fontWeight = FontWeight.Bold) },
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) { ms, c ->
        val gap = 12.dp.roundToPx()
        val free = androidx.compose.ui.unit.Constraints()
        val (lw, vw) = ms[0].maxIntrinsicWidth(Int.MAX_VALUE) to ms[1].maxIntrinsicWidth(Int.MAX_VALUE)
        val w = c.maxWidth
        if (lw + gap + vw <= w) {
            val l = ms[0].measure(free); val r = ms[1].measure(free)
            val h = maxOf(l.height, r.height)
            layout(w, h) {
                // placeRelative mirrors in RTL: label on the right, value on the left
                l.placeRelative(0, (h - l.height) / 2)
                r.placeRelative(w - r.width, (h - r.height) / 2)
            }
        } else {
            val one = androidx.compose.ui.unit.Constraints(maxWidth = w)
            val l = ms[0].measure(one); val r = ms[1].measure(one)
            layout(w, l.height + r.height) { l.placeRelative(0, 0); r.placeRelative(0, l.height) }
        }
    }
}

/** Energy cost of one report, and the same trip with fuel (prices from the phone or Settings › Prefs). */
internal fun costRows(s: Session, set: Settings): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    val p = set.pricesAt(s.startMs)   // the prices of its day: a later change does not rewrite it
    if (!p.hasEnergy || s.d("wh") <= 0) return out
    out += Res.s("sec_cost") to SEC
    out += Res.s("cost_row") to f("%.2f %s", EnergyCost.cost(s.d("wh"), p.kwh), p.currency)
    if (s.type != Session.TYPE_CHARGE && !s.data.isNull("wh_per_km") && s.d("distance_km") > 0) {
        out += Res.s("cost_per_km") to f("%.3f %s", EnergyCost.perKm(s.d("wh_per_km"), p.kwh), p.currency)
        if (p.hasFuel) out += Res.s("cost_fuel") to f("%.2f %s", EnergyCost.fuel(s.d("distance_km"), p.l100, p.fuel), p.currency)
    }
    return out
}

// ── Daily ─────────────────────────────────────────────────────────────────

@Composable
private fun DailyList(all: List<Session>, monitor: Monitor) {
    val days = remember(all) { runCatching { DayReport.all(all) }.getOrDefault(emptyList()) }
    var picked by remember(days) { mutableStateOf(days.firstOrNull()) }
    val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(days) { d ->
                Column(Modifier.fillMaxWidth().background(if (d == picked) Palette.tile else Palette.card, RoundedCornerShape(14.dp))
                    .clickable { picked = d }.padding(12.dp)) {
                    Text("📅 " + Tr.weekday(d.startMs) + "  " + iso(dateFmt.format(Date(d.startMs))), color = Palette.blue, fontWeight = FontWeight.Bold)
                    Text(para(line(Res.plural("day_trips", d.tripCount), if (d.km > 0) f("%.2f km", d.km) else null, if (d.wh > 0) f("%.0f Wh", d.wh) else null,
                        if (d.chargeCount > 0) Res.plural("day_charges", d.chargeCount) else null)), color = Palette.text, fontSize = 13.sp)
                }
            }
        }
        DetailCard(Modifier.weight(1.3f)) {
            val d = picked ?: return@DetailCard
            Text("📅 " + Res.s("day_title") + "  " + iso(dateFmt.format(Date(d.startMs))), color = Palette.blue, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(Res.s("day_24h"), color = Palette.grey, fontSize = 12.sp)
            if (d.partial) Text("⚠ " + Res.s("day_partial"), color = Palette.orange, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Rows(dayRows(d, monitor.settings))
            if (d.trips.isNotEmpty() || d.charges.isNotEmpty()) {
                Text(Res.s("day_list"), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                val hm = SimpleDateFormat("HH:mm", Locale.US)
                (d.trips + d.charges).sortedBy { it.startMs }.forEach { s ->
                    val (icon, label, color) = kind(s)
                    Text("$icon " + Res.s(label) + "  " + range(hm.format(Date(s.startMs)), hm.format(Date(s.endMs))) + "   " + para(summary(s)),
                        color = color, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }
    }
}

private fun dayRows(d: DayReport, set: Settings): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    fun row(k: String, v: String) { rows += Res.s(k) to v }
    fun sec(k: String) { rows += Res.s(k) to SEC }
    if (d.tripCount > 0 || d.km > 0) {
        sec("sec_ride")
        row("rep_trips", "${d.tripCount}")
        if (d.km > 0) row("rep_distance", f("%.2f km", d.km))
        row("rep_duration", Res.dur(d.totalS))
        if (d.km > 0) { row("rep_moving", Res.dur(d.ridingS)); row("rep_max_speed", f("%.0f km/h", d.maxSpeed)); row("rep_avg_speed", f("%.1f km/h", d.avgSpeed)) }
        if (d.trips.isNotEmpty()) { row("rep_hard_accel", "${d.hardAccel}"); row("day_shocks", "${d.shocks}") }
    }
    sec("sec_energy")
    if (d.wh > 0) row("rep_energy", line(f("%.2f Ah", d.ah), f("%.0f Wh", d.wh)))
    d.whPerKm?.let { row("rep_consumption", f("%.1f Wh/km", it)) }
    if (d.regenWh >= 0.5) row("regen_energy", line(f("%.0f Wh", d.regenWh), RegenMeter.sharePct(d.regenWh, d.wh)?.let { f("%.1f%%", it) },
        d.whPerKm?.takeIf { it > 0 }?.let { f("≈ %.2f km", d.regenWh / it) }))
    if (d.standbyS >= 60) row("standby_day", line(Res.dur(d.standbyS), f("%.1f Wh", d.standbyWh)))
    if (d.chargeCount > 0 || d.chargedAh > 0) row("day_charged", line("${d.chargeCount}", f("%.2f Ah", d.chargedAh), f("%.0f Wh", d.chargedWh)))
    sec("sec_level")
    if (d.socStart != null && d.socEnd != null) {
        row("day_soc_first", "${d.socStart}%")
        d.socLowShown?.let { row("day_soc_low", "$it%") }
        row("day_soc_last", if (d.endsCharged) line("${d.socEnd}%", Res.s("day_after_charge")) else "${d.socEnd}%")
    }
    if (d.socUsed >= 0.5) row("day_used", f("%.0f%%", d.socUsed))
    if (d.unrecorded > 0) row("day_unrecorded", "${d.unrecorded}%")
    if (d.socCharged > 0) row("day_soc_charged", "${d.socCharged}%")
    sec("sec_battery")
    if (d.maxCurrent > 0) row("rep_max_current", f("%.1f A", d.maxCurrent))
    if (d.minCellV > 0) row("rep_min_cell", Res.s("cell_at", d.minCellV, d.minCellIdx))
    d.maxTemp?.let { row("rep_max_temp", f("%.0f °C", it)) }
    val p = set.pricesAt(d.startMs)
    if (p.hasEnergy && d.wh > 0) {
        sec("sec_cost")
        row("cost_row", f("%.2f %s", EnergyCost.cost(d.wh, p.kwh), p.currency))
        if (d.km > 0 && p.hasFuel) row("cost_fuel", f("%.2f %s", EnergyCost.fuel(d.km, p.l100, p.fuel), p.currency))
    }
    return rows
}

// ── Consumption over time, against fuel ──────────────────────────────────

/** Trips grouped by period: distance, energy, cost, and what the same distance costs in fuel (core Consumption, as on the phone). */
@Composable
private fun ConsumptionPage(all: List<Session>, monitor: Monitor) {
    val set = monitor.settings
    var days by remember { mutableStateOf(30) }
    val now = System.currentTimeMillis()
    val trips = Consumption.within(all.filter { it.type == Session.TYPE_TRIP }, days, now)
    val charges = Consumption.within(all.filter { it.type == Session.TYPE_CHARGE }, days, now)
    val sum = Consumption.of(trips, charges, set::pricesAt)
    val p = set.pricesAt(now)
    val cur = p.currency
    DetailCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(7 to "cons_week", 30 to "cons_month", 365 to "cons_year", 0 to "rep_all").forEach { (n, l) ->
                FilterChip(selected = days == n, onClick = { days = n }, label = { Text(Res.s(l)) })
            }
        }
        Spacer(Modifier.height(10.dp))
        if (sum.trips == 0 && sum.charges == 0) { Text(Res.s("cons_empty"), color = Palette.grey, fontSize = 13.sp); return@DetailCard }
        val rows = mutableListOf<Pair<String, String>>()
        rows += Res.s("sec_ride") to SEC
        rows += Res.s("rep_trips") to "${sum.trips}"
        if (sum.km > 0) rows += Res.s("rep_distance") to f("%.1f km", sum.km)
        rows += Res.s("rep_energy") to line(f("%.0f Wh", sum.wh), f("%.2f kWh", sum.wh / 1000))
        sum.whPerKm?.let { rows += Res.s("rep_consumption") to f("%.1f Wh/km", it) }
        if (sum.regenWh >= 0.5) rows += Res.s("regen_energy") to line(f("%.0f Wh", sum.regenWh), RegenMeter.sharePct(sum.regenWh, sum.wh)?.let { f("%.1f%%", it) },
            sum.regenKm?.takeIf { it >= 0.05 }?.let { f("≈ %.1f km", it) })
        rows += Res.s("sec_charge") to SEC
        if (sum.charges > 0) rows += Res.s("rep_charges") to line(Res.plural("day_charges", sum.charges), f("%.1f Ah", sum.chargedAh), f("%.0f Wh", sum.chargedWh))
        rows += Res.s("sec_cost") to SEC
        sum.elec?.let { rows += Res.s("cost_row") to f("%.2f %s", it, cur) }
        sum.perKm?.let { rows += Res.s("cost_per_km") to f("%.3f %s", it, cur) }
        sum.fuel?.let { rows += Res.s("cons_fuel") to line(f("%.2f %s", it, cur), sum.litres?.let { l -> f("%.1f L", l) }) }
        sum.saved?.let { rows += Res.s("cons_saved") to f("%.2f %s", it, cur) }
        Rows(dropEmpty(rows))
        Text(if (p.hasEnergy && p.hasFuel) Res.s("cons_at_their_prices") else Tr["consSetPrices"], color = Palette.grey, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        val notes = listOfNotNull(com.vanaccess.bms.reports.TripLearn.rising(trips)?.let { Res.advice(Advisor.Rec(Advisor.Level.WARNING, "usage_rising",
            listOf(it.km, it.pct, it.recentWhKm, it.beforeWhKm))) to Palette.orange }, Res.s("tires_why").takeIf { trips.isNotEmpty() }?.let { it to Palette.blue })
        if (notes.isNotEmpty()) Text(Res.s("tires_title"), color = Palette.blue, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
        notes.forEach { (t, c) -> Text(t, color = c, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .background(c.copy(alpha = 0.12f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp)) }
        val months = Consumption.months(trips, set::pricesAt)
        if (months.size > 1) {
            Text(Res.s("cons_months"), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
            Rows(months.map { m -> iso(m.key) to line(f("%.1f km", m.km), f("%.0f Wh", m.wh),
                if (m.elec > 0) f("%.2f %s", m.elec, cur) else null, if (m.fuel > 0) "⛽ " + f("%.2f %s", m.fuel, cur) else null) })
        }
    }
}

// ── Chart ─────────────────────────────────────────────────────────────────

/** Charge (green) and current (blue: drawn, orange: charged or recovered) over the report. */
@Composable
private fun PointsChart(pts: List<Point>, charge: Boolean) {
    Column {
        Canvas(Modifier.fillMaxWidth().height(180.dp).background(Palette.tile, RoundedCornerShape(12.dp)).padding(10.dp)) {
            val t0 = pts.first().tMs; val t1 = pts.last().tMs.coerceAtLeast(t0 + 1)
            fun x(t: Long) = (t - t0).toFloat() / (t1 - t0) * size.width
            // grid
            for (k in 0..4) drawLine(Color(0x22FFFFFF), Offset(0f, size.height * k / 4), Offset(size.width, size.height * k / 4))
            val maxA = pts.maxOf { kotlin.math.abs(it.i) }.coerceAtLeast(1.0)
            val zero = if (charge) size.height else size.height * 0.5f
            val bar = Path()
            pts.forEach { p ->
                val y = if (charge) size.height - (p.i / maxA * size.height).toFloat() else zero - (p.i / maxA * size.height / 2).toFloat()
                drawLine(if (p.i >= 0) Color(0xFFF28B3C) else Color(0x994DA3FF), Offset(x(p.tMs), zero), Offset(x(p.tMs), y), strokeWidth = 1.5f)
            }
            val soc = Path()
            pts.forEachIndexed { k, p ->
                val y = size.height - p.soc / 100f * size.height
                if (k == 0) soc.moveTo(x(p.tMs), y) else soc.lineTo(x(p.tMs), y)
            }
            drawPath(soc, Color(0xFF43D17A), style = Stroke(width = 3f))
            bar.close()
        }
        Text(para(line("— " + Tr["chartSoc"], "▮ " + Tr["chartCurrent"])), color = Palette.grey, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
