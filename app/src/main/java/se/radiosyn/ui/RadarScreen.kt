package se.radiosyn.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.radiosyn.Hub
import se.radiosyn.vpn.DnsLog
import kotlin.math.*

private data class Blip(val id: String, val label: String, val sub: String, val dist: Double, val color: Color, val size: Float, val far: Boolean = false, val detail: Detail? = null)

private fun frac(d: Double) = (ln(d / 0.3) / ln(150 / 0.3)).toFloat().coerceIn(0f, 1f)
private fun angleOf(id: String) = ((id.hashCode() and 0x7fffffff) % 360).toFloat()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RadarScreen() {
    val aps by Hub.wifi.aps.collectAsState()
    val bts by Hub.bt.devices.collectAsState()
    val cells by Hub.cell.cells.collectAsState()
    val sats by Hub.gnss.sats.collectAsState()
    val dns by DnsLog.entries.collectAsState()
    val rx by Hub.traffic.rxKBs.collectAsState()
    val tx by Hub.traffic.txKBs.collectAsState()

    val blips = remember(aps, bts, cells) {
        aps.map { Blip("w" + it.bssid, it.ssid, "WiFi · ${it.band} · ${it.rssi} dBm", it.distance, Pal.wifi, 3f + (it.rssi + 100) / 12f, detail = Detail.Wifi(it.bssid)) } +
            bts.map {
                Blip("b" + it.address, it.name ?: it.kind, "${it.emoji} ${it.kind} · ${it.rssi} dBm", it.distance,
                    if (it.classic) Pal.classic else Pal.ble, 3f + (it.rssi + 100) / 12f, detail = Detail.Bt(it.address))
            } +
            cells.map { Blip("c" + it.key, "${it.tech} ${it.operator ?: ""}", "Mobilmast · ${it.dbm ?: "?"} dBm", (it.distanceM ?: 2000).toDouble(), Pal.cell, 5f, far = true, detail = Detail.Cell(it.key)) }
    }

    val sweep by rememberInfiniteTransition(label = "sweep").animateFloat(
        0f, 360f, infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "a"
    )
    val tm = rememberTextMeasurer()
    val now = System.currentTimeMillis()

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Row(Modifier.padding(top = 10.dp)) {
                StatTile("WiFi-sändare", "${aps.size}", Pal.wifi, Modifier.weight(1f))
                StatTile("Bluetooth", "${bts.size}", Pal.ble, Modifier.weight(1f))
                StatTile("Mobilmaster", "${cells.size}", Pal.cell, Modifier.weight(1f))
            }
            Row {
                StatTile("Satelliter", "${sats.size}", Pal.gnss, Modifier.weight(1f))
                StatTile("Uppslag/min", "${dns.count { now - it.time < 60_000 }}", Pal.dns, Modifier.weight(1f))
                StatTile("Data ↓/↑", "${fmtRate(rx.lastOrNull() ?: 0f)}", Pal.text, Modifier.weight(1f))
            }
        }
        item {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f).padding(vertical = 10.dp).pointerInput(blips) {
                detectTapGestures { tap ->
                    val c = Offset(size.width / 2f, size.height / 2f); val r = minOf(size.width, size.height) / 2f * 0.94f
                    fun pos(b: Blip): Offset {
                        val rad = Math.toRadians(angleOf(b.id).toDouble()); val rr = if (b.far) r * 0.97f else r * frac(b.dist)
                        return Offset(c.x + rr * cos(rad).toFloat(), c.y + rr * sin(rad).toFloat())
                    }
                    blips.minByOrNull { (pos(it) - tap).getDistance() }?.let { b ->
                        if ((pos(b) - tap).getDistance() < 30.dp.toPx()) b.detail?.let { Details.open(it) }
                    }
                }
            }) {
                val c = center
                val r = size.minDimension / 2 * 0.94f
                drawCircle(Brush.radialGradient(listOf(Color(0xFF13304A), Color(0xFF0B1220)), c, r), r, c)
                for (d in listOf(1.0, 3.0, 10.0, 30.0, 100.0)) {
                    val rr = r * frac(d)
                    drawCircle(Color.White.copy(alpha = 0.10f), rr, c, style = Stroke(1.dp.toPx()))
                    drawText(tm, "${d.toInt()} m", Offset(c.x + 4, c.y - rr + 2), TextStyle(color = Pal.dim.copy(alpha = 0.7f), fontSize = 9.sp))
                }
                drawLine(Color.White.copy(alpha = 0.06f), Offset(c.x - r, c.y), Offset(c.x + r, c.y))
                drawLine(Color.White.copy(alpha = 0.06f), Offset(c.x, c.y - r), Offset(c.x, c.y + r))
                // svepande stråle
                for (k in 0 until 40) {
                    drawArc(
                        Pal.good.copy(alpha = 0.12f * (1 - k / 40f)), sweep - (k + 1) * 1.5f, 1.6f, true,
                        topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r)
                    )
                }
                drawLine(Pal.good.copy(alpha = 0.6f), c,
                    Offset(c.x + r * cos(Math.toRadians(sweep.toDouble())).toFloat(), c.y + r * sin(Math.toRadians(sweep.toDouble())).toFloat()), 1.5f)
                for (b in blips) {
                    val a = angleOf(b.id)
                    val rad = Math.toRadians(a.toDouble())
                    val rr = if (b.far) r * 0.97f else r * frac(b.dist)
                    val p = Offset(c.x + rr * cos(rad).toFloat(), c.y + rr * sin(rad).toFloat())
                    val diff = ((sweep - a) % 360 + 360) % 360
                    val glow = 0.3f + 0.7f * exp(-diff / 50f)
                    val s = b.size.dp.toPx()
                    if (b.far) {
                        val path = Path().apply {
                            moveTo(p.x, p.y - s); lineTo(p.x - s, p.y + s * 0.8f); lineTo(p.x + s, p.y + s * 0.8f); close()
                        }
                        drawPath(path, b.color.copy(alpha = glow))
                    } else {
                        drawCircle(b.color.copy(alpha = glow * 0.3f), s * 2.2f, p)
                        drawCircle(b.color.copy(alpha = glow), s, p)
                    }
                }
                drawCircle(Color.White, 5.dp.toPx(), c)
            }
        }
        item {
            FlowRow {
                Legend(Pal.wifi, "WiFi"); Legend(Pal.ble, "Bluetooth LE"); Legend(Pal.classic, "Klassisk BT"); Legend(Pal.cell, "Mobilmast (ytterkant)")
            }
            Spacer(Modifier.height(6.dp))
            Hint("Tryck på en prick för att se vad det är. Du är pricken i mitten. Avståndet räknas fram ur signalstyrkan och är en grov uppskattning – väggar och kroppar dämpar. Riktningen kan en telefon inte mäta, så vinkeln är bara utplacerad för att prickarna inte ska krocka.")
            SectionTitle("Närmast dig just nu")
        }
        items(blips.filter { !it.far }.distinctBy { it.id }.sortedBy { it.dist }.take(12), key = { it.id }) { b ->
            Row(Modifier.fillMaxWidth().clickable { b.detail?.let { Details.open(it) } }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Legend(b.color, "")
                Column(Modifier.weight(1f)) {
                    Text(b.label, fontSize = 14.sp, color = Pal.text, maxLines = 1)
                    Text(b.sub, fontSize = 12.sp, color = Pal.dim, maxLines = 1)
                }
                Text(fmtDist(b.dist), fontSize = 13.sp, color = b.color)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
