package se.radiosyn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import se.radiosyn.data.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private data class HistoryData(
    val snaps: List<Snap>, val newWifi: List<WifiSeen>, val regular: List<WifiSeen>,
    val wifiTotal: Int, val days: List<DayStat>, val dns: DnsStats,
)

@Composable
fun HistoryScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var range by rememberSaveable { mutableIntStateOf(0) }
    var data by remember { mutableStateOf<HistoryData?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    val span = if (range == 0) Db.DAY else 7 * Db.DAY

    LaunchedEffect(range, refresh) {
        val now = System.currentTimeMillis()
        data = withContext(Dispatchers.IO) {
            runCatching {
                val db = Db.get(ctx)
                HistoryData(
                    db.snapshots(now - span), db.wifiNew(now - Db.DAY), db.wifiRegular(now),
                    db.wifiTotal(), db.daily(now - 7 * Db.DAY), db.dnsStats(now - span)
                )
            }.getOrNull()
        }
        delay(60_000); refresh++
    }

    val d = data
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = range == 0, onClick = { range = 0 }, label = { Text("Senaste dygnet") })
                FilterChip(selected = range == 1, onClick = { range = 1 }, label = { Text("7 dagar") })
            }
            if (d == null || d.snaps.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Hint("Historiken byggs upp av sig själv: varje minut när appen är öppen, och var tredje minut när spårarvakten är på (fliken Skydd). Allt sparas bara i telefonen och rensas efter 30 dagar.")
            }
        }
        if (d != null && d.snaps.isNotEmpty()) item {
            SectionTitle("Enheter runt dig över tid", "Bluetooth mäts bara när skärmen är på")
            val now = System.currentTimeMillis()
            TimeChart(
                listOf(
                    d.snaps.filter { it.bt >= 0 }.map { it.t to it.bt.toFloat() } to Pal.ble,
                    d.snaps.map { it.t to it.wifi.toFloat() } to Pal.wifi,
                ),
                now - span, now, weekly = range == 1
            )
            Row(Modifier.padding(top = 6.dp)) { Legend(Pal.ble, "Bluetooth-enheter"); Legend(Pal.wifi, "WiFi-sändare") }
            val bt = d.snaps.filter { it.bt >= 0 }.map { it.bt }
            Row(Modifier.padding(top = 8.dp)) {
                StatTile("Mest Bluetooth", "${bt.maxOrNull() ?: "–"}", Pal.ble, Modifier.weight(1f))
                StatTile("WiFi-nät totalt", "${d.wifiTotal}", Pal.wifi, Modifier.weight(1f))
                StatTile("Spärrade", "${d.dns.blocked}", Pal.good, Modifier.weight(1f))
            }
        }
        if (d != null && d.newWifi.isNotEmpty()) {
            item { SectionTitle("Nya WiFi-nät senaste dygnet", "Ställen du passerat, eller en granne med ny router") }
            items(d.newWifi.distinctBy { it.bssid }.take(10), key = { "n" + it.bssid }) { w -> WifiRow(w, Pal.dns) }
        }
        if (d != null && d.regular.isNotEmpty()) {
            item { SectionTitle("Dina vanliga grannar", "WiFi-nät som funnits runt dig minst tre dagar") }
            items(d.regular.distinctBy { it.bssid }.take(10), key = { "r" + it.bssid }) { w -> WifiRow(w, Pal.wifi) }
        }
        if (d != null && d.days.isNotEmpty()) {
            item { SectionTitle("Dag för dag") }
            items(d.days.distinctBy { it.day }, key = { "d" + it.day }) { day -> DayRow(day, d.days.maxOf { it.avgBt ?: 0.0 }) }
        }
        item {
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { confirmClear = true }) { Text("Rensa historiken", color = Pal.bad) }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Rensa historiken?") },
        text = { Text("Sparade signaler, uppslag och WiFi-nät raderas från telefonen. Det går inte att ångra.") },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                scope.launch(Dispatchers.IO) { Db.get(ctx).clearHistory(); refresh++ }
            }) { Text("Rensa", color = Pal.bad) }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Avbryt") } }
    )
}

@Composable
private fun WifiRow(w: WifiSeen, color: Color) {
    Row(Modifier.fillMaxWidth().clickable { Details.open(Detail.Wifi(w.bssid)) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(colorFor(w.bssid)))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(w.ssid, fontSize = 14.sp, color = Pal.text, maxLines = 1)
            Text("${w.security ?: ""} · starkast ${w.maxRssi} dBm", fontSize = 12.sp, color = Pal.dim)
        }
        Text(if (w.days > 1) "${w.days} dagar" else "ny", fontSize = 12.sp, color = color)
    }
}

private val dayIn = SimpleDateFormat("yyyy-MM-dd", Locale.US)
private val dayOut = SimpleDateFormat("EEE d MMM", Locale.getDefault())

@Composable
private fun DayRow(d: DayStat, maxBt: Double) {
    val label = runCatching { dayOut.format(dayIn.parse(d.day)!!) }.getOrDefault(d.day)
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontWeight = FontWeight.SemiBold, color = Pal.text, modifier = Modifier.weight(1f))
            if (d.blocked > 0) Tag("${d.blocked} spärrade", Pal.good)
        }
        d.avgBt?.let { BarRow("Bluetooth i snitt", "%.0f (max %s)".format(it, d.maxBt ?: "–"), (it / maxBt.coerceAtLeast(1.0)).toFloat(), Pal.ble) }
        Text(
            listOfNotNull(
                d.avgWifi?.let { "WiFi i snitt %.0f".format(it) },
                if (d.dns > 0) "${d.dns} uppslag, ${d.trackers} till spårare" else null
            ).joinToString(" · "),
            fontSize = 12.sp, color = Pal.dim, modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/** Linjer över tid; bryts där det saknas mätningar. */
@Composable
private fun TimeChart(series: List<Pair<List<Pair<Long, Float>>, Color>>, from: Long, to: Long, weekly: Boolean) {
    val tm = rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp)).background(Pal.surface)) {
        val bottom = size.height - 18.dp.toPx(); val top = 8.dp.toPx()
        fun x(t: Long) = ((t - from).toFloat() / (to - from)) * size.width
        val maxV = series.flatMap { s -> s.first.map { it.second } }.maxOrNull()?.coerceAtLeast(5f) ?: 5f
        fun y(v: Float) = bottom - v / maxV * (bottom - top)
        val small = TextStyle(color = Pal.dim, fontSize = 9.sp)
        // tidsetiketter
        val cal = Calendar.getInstance().apply { timeInMillis = from; set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (weekly) { cal.set(Calendar.HOUR_OF_DAY, 0); cal.add(Calendar.DAY_OF_MONTH, 1) }
        else cal.add(Calendar.HOUR_OF_DAY, 6 - cal.get(Calendar.HOUR_OF_DAY) % 6)
        val fmt = SimpleDateFormat(if (weekly) "EEE" else "HH", Locale.getDefault())
        while (cal.timeInMillis < to) {
            val xx = x(cal.timeInMillis)
            drawLine(Color.White.copy(alpha = 0.06f), Offset(xx, top), Offset(xx, bottom))
            drawText(tm, fmt.format(cal.time), Offset(xx + 2, bottom + 3.dp.toPx()), small)
            cal.add(if (weekly) Calendar.DAY_OF_MONTH else Calendar.HOUR_OF_DAY, if (weekly) 1 else 6)
        }
        drawText(tm, "%.0f".format(maxV), Offset(4f, top), small)
        val gap = if (weekly) 30 * 60_000L else 10 * 60_000L
        for ((pts, color) in series) {
            if (pts.isEmpty()) continue
            val path = Path()
            var prev = -1L
            for ((t, v) in pts) {
                if (prev < 0 || t - prev > gap) path.moveTo(x(t), y(v)) else path.lineTo(x(t), y(v))
                prev = t
            }
            drawPath(path, color, style = Stroke(2.dp.toPx()))
            if (pts.size == 1) drawCircle(color, 3.dp.toPx(), Offset(x(pts[0].first), y(pts[0].second)))
        }
    }
}
