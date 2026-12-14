package se.radiosyn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.radiosyn.Hub
import kotlin.math.cos
import kotlin.math.sin

fun systemColor(s: String): Color = when {
    s.startsWith("GPS") -> Color(0xFF4FC3F7)
    s.startsWith("Galileo") -> Color(0xFFFFD54F)
    s.startsWith("GLONASS") -> Color(0xFFFF8A65)
    s.startsWith("BeiDou") -> Color(0xFFFF5252)
    s.startsWith("QZSS") -> Color(0xFFB388FF)
    s.startsWith("NavIC") -> Color(0xFF81C784)
    else -> Color(0xFF9E9E9E)
}

@Composable
fun GnssScreen() {
    val sats by Hub.gnss.sats.collectAsState()
    val status by Hub.gnss.status.collectAsState()
    val fix by Hub.gnss.fix.collectAsState()
    val tm = rememberTextMeasurer()
    val groups = sats.groupBy { it.system }.toList().sortedByDescending { it.second.size }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Text(status, fontSize = 13.sp, color = Pal.dim, modifier = Modifier.padding(top = 10.dp))
            fix?.let { Text("Din position räknas fram med ± ${it.accuracy.toInt()} m precision", fontSize = 13.sp, color = Pal.gnss) }
            SectionTitle("Himlen ovanför dig", "Mitten = rakt upp, kanten = horisonten. Fylld = används. Tryck på en satellit.")
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Pal.surface)
                .pointerInput(sats) {
                    detectTapGestures { tap ->
                        val c = Offset(size.width / 2f, size.height / 2f); val r = minOf(size.width, size.height) / 2f * 0.86f
                        sats.filter { it.elevation >= 0 }.minByOrNull { s ->
                            val rr = r * (90 - s.elevation) / 90f; val a = Math.toRadians(s.azimuth.toDouble())
                            (Offset(c.x + rr * sin(a).toFloat(), c.y - rr * cos(a).toFloat()) - tap).getDistance()
                        }?.let { s ->
                            val rr = r * (90 - s.elevation) / 90f; val a = Math.toRadians(s.azimuth.toDouble())
                            if ((Offset(c.x + rr * sin(a).toFloat(), c.y - rr * cos(a).toFloat()) - tap).getDistance() < 40.dp.toPx())
                                Details.open(Detail.Sat(s.key))
                        }
                    }
                }) {
                val c = center; val r = size.minDimension / 2 * 0.86f
                for (el in listOf(0, 30, 60)) drawCircle(Color.White.copy(alpha = 0.1f), r * (90 - el) / 90f, c, style = Stroke(1f))
                drawLine(Color.White.copy(alpha = 0.06f), Offset(c.x - r, c.y), Offset(c.x + r, c.y))
                drawLine(Color.White.copy(alpha = 0.06f), Offset(c.x, c.y - r), Offset(c.x, c.y + r))
                val st = TextStyle(color = Pal.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                drawText(tm, "N", Offset(c.x - 5, c.y - r - 18.dp.toPx()), st)
                drawText(tm, "S", Offset(c.x - 5, c.y + r + 2.dp.toPx()), st)
                drawText(tm, "Ö", Offset(c.x + r + 4.dp.toPx(), c.y - 8.dp.toPx()), st)
                drawText(tm, "V", Offset(c.x - r - 14.dp.toPx(), c.y - 8.dp.toPx()), st)
                for (s in sats) {
                    if (s.elevation < 0) continue
                    val rr = r * (90 - s.elevation) / 90f
                    val a = Math.toRadians(s.azimuth.toDouble())
                    val p = Offset(c.x + rr * sin(a).toFloat(), c.y - rr * cos(a).toFloat())
                    val col = systemColor(s.system)
                    val dot = (4 + s.cn0 / 8).dp.toPx()
                    if (s.used) drawCircle(col, dot, p) else drawCircle(col.copy(alpha = 0.7f), dot, p, style = Stroke(1.5.dp.toPx()))
                    drawText(tm, "${s.svid}", Offset(p.x + dot + 1, p.y - dot), TextStyle(color = col.copy(alpha = 0.8f), fontSize = 8.sp))
                }
            }
            SectionTitle("Signalstyrka per satellit", "C/N₀ i dB-Hz – över 30 är bra")
            Canvas(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)).background(Pal.surface)) {
                val list = sats.sortedWith(compareBy({ it.system }, { it.svid }))
                if (list.isEmpty()) return@Canvas
                val bw = size.width / list.size
                list.forEachIndexed { i, s ->
                    val h = (s.cn0 / 50f).coerceIn(0f, 1f) * size.height * 0.95f
                    val col = systemColor(s.system)
                    drawRect(if (s.used) col else col.copy(alpha = 0.4f), Offset(i * bw + bw * 0.15f, size.height - h), Size(bw * 0.7f, h))
                }
            }
            SectionTitle("Satellitsystem", "Tryck för att se varje satellit")
        }
        items(groups.distinctBy { it.first }, key = { it.first }) { (sys, list) ->
            InfoCard(onClick = { Details.open(Detail.SatSystem(sys)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(list.first().flag, fontSize = 22.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sys, fontWeight = FontWeight.SemiBold, color = systemColor(sys))
                        val freqs = list.mapNotNull { it.freqMhz }.distinct().sorted()
                        Text(
                            "${list.size} hörs · ${list.count { it.used }} används" + if (freqs.isNotEmpty()) " · ${freqs.joinToString { "$it MHz" }}" else "",
                            fontSize = 12.sp, color = Pal.dim
                        )
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Hint("Satelliterna sänder från ca 20 000 km höjd. Signalen är svagare än bakgrundsbruset när den når dig, men telefonen hittar den ändå. Inomhus syns ofta bara några få.")
            Spacer(Modifier.height(24.dp))
        }
    }
}
