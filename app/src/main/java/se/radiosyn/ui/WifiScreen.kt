package se.radiosyn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.radiosyn.Hub
import se.radiosyn.scan.WifiAp

@Composable
fun WifiScreen() {
    val aps by Hub.wifi.aps.collectAsState()
    val status by Hub.wifi.status.collectAsState()
    val b24 = aps.filter { it.band == "2,4 GHz" }
    val b5 = aps.filter { it.band == "5 GHz" }
    val b6 = aps.filter { it.band == "6 GHz" }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(status, fontSize = 13.sp, color = Pal.dim, modifier = Modifier.weight(1f))
                TextButton(onClick = { Hub.wifi.scan() }) { Text("Sök igen") }
            }
            Hint("Varje \"kulle\" är ett nätverk som sänder. Bredden är hur mycket av radiobandet det tar, höjden hur starkt det hörs här. Där kullar överlappar trängs näten och blir långsammare. Innehållet är krypterat – men själva sändningen syns.")
            if (b24.isNotEmpty()) {
                SectionTitle("2,4 GHz", "${b24.size} sändare · räcker långt, men trångt")
                ChannelChart(b24, -1f, 15f, listOf(1, 6, 11, 13))
            }
            if (b5.isNotEmpty()) {
                SectionTitle("5 GHz", "${b5.size} sändare · snabbare, kortare räckvidd")
                ChannelChart(b5, 28f, 172f, listOf(36, 52, 100, 116, 132, 149, 165))
            }
            if (b6.isNotEmpty()) {
                SectionTitle("6 GHz", "${b6.size} sändare · WiFi 6E/7")
                ChannelChart(b6, -4f, 236f, listOf(1, 37, 69, 101, 133, 165, 197, 229))
            }
            SectionTitle("Alla nätverk", "Starkast först · tryck för detaljer")
        }
        items(aps.distinctBy { it.bssid + it.freq }, key = { it.bssid + it.freq }) { ApRow(it) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ApRow(ap: WifiAp) {
    val c = colorFor(ap.bssid)
    InfoCard(onClick = { Details.open(Detail.Wifi(ap.bssid)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(c))
            Spacer(Modifier.width(8.dp))
            Text(ap.ssid, fontWeight = FontWeight.SemiBold, color = if (ap.hidden) Pal.dim else Pal.text, modifier = Modifier.weight(1f), maxLines = 1)
            Text("${ap.rssi} dBm", fontSize = 13.sp, color = Pal.wifi)
        }
        Spacer(Modifier.height(6.dp))
        SignalBar(ap.rssi, -100, -30, Pal.wifi)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tag(ap.band, Pal.wifi)
            Tag("Kanal ${ap.channel}", Pal.dim)
            Tag("${ap.widthMhz} MHz", Pal.dim)
            if (ap.standard.isNotEmpty()) Tag(ap.standard, Pal.dim)
            Tag(ap.security, if (ap.security.startsWith("Öppet") || ap.security.startsWith("WEP")) Pal.bad else Pal.good)
        }
        Spacer(Modifier.height(4.dp))
        Text("${ap.quality} signal · ${fmtDist(ap.distance)} · ${ap.bssid}", fontSize = 12.sp, color = Pal.dim)
    }
}

@Composable
private fun ChannelChart(aps: List<WifiAp>, xMin: Float, xMax: Float, ticks: List<Int>) {
    val tm = rememberTextMeasurer()
    val labelled = aps.sortedByDescending { it.rssi }.take(8).map { it.bssid }.toSet()
    Canvas(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp)).background(Pal.surface)) {
        val left = 34.dp.toPx(); val bottom = size.height - 18.dp.toPx(); val top = 18.dp.toPx()
        val w = size.width - left - 8.dp.toPx()
        fun x(ch: Float) = left + (ch - xMin) / (xMax - xMin) * w
        fun y(rssi: Int) = bottom - ((rssi + 100).coerceIn(0, 75) / 75f) * (bottom - top)
        val small = TextStyle(color = Pal.dim, fontSize = 9.sp)
        for (db in listOf(-90, -70, -50, -30)) {
            drawLine(Color.White.copy(alpha = 0.06f), Offset(left, y(db)), Offset(size.width, y(db)))
            drawText(tm, "$db", Offset(4.dp.toPx(), y(db) - 6.dp.toPx()), small)
        }
        for (t in ticks) drawText(tm, "$t", Offset(x(t.toFloat()) - 6.dp.toPx(), bottom + 3.dp.toPx()), small)
        for (ap in aps.sortedBy { it.rssi }) {
            val col = colorFor(ap.bssid)
            val half = ap.widthMhz / 10f
            val cc = ap.centerChannel.toFloat()
            val yt = y(ap.rssi)
            val path = Path().apply {
                moveTo(x(cc - half), bottom)
                cubicTo(x(cc - half * 0.7f), yt, x(cc - half * 0.4f), yt, x(cc), yt)
                cubicTo(x(cc + half * 0.4f), yt, x(cc + half * 0.7f), yt, x(cc + half), bottom)
            }
            drawPath(path, col.copy(alpha = 0.16f))
            drawPath(path, col, style = Stroke(1.5.dp.toPx()))
            if (ap.bssid in labelled) {
                val layout = tm.measure(ap.ssid.take(14), TextStyle(color = col, fontSize = 9.sp))
                drawText(layout, topLeft = Offset((x(cc) - layout.size.width / 2).coerceIn(left, size.width - layout.size.width), yt - layout.size.height - 1))
            }
        }
    }
}
