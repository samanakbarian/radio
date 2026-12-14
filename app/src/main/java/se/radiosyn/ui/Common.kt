package se.radiosyn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object Pal {
    val bg = Color(0xFF0B1220)
    val surface = Color(0xFF121B2E)
    val surface2 = Color(0xFF18243C)
    val text = Color(0xFFE6EDF7)
    val dim = Color(0xFF8A9AB5)
    val wifi = Color(0xFF4FC3F7)
    val ble = Color(0xFFB388FF)
    val classic = Color(0xFFFF80AB)
    val cell = Color(0xFFFFD54F)
    val gnss = Color(0xFF81C784)
    val dns = Color(0xFFFF8A65)
    val bad = Color(0xFFFF5252)
    val good = Color(0xFF69F0AE)
}

@Composable
fun RadiosynTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Pal.wifi, background = Pal.bg, surface = Pal.surface,
        surfaceVariant = Pal.surface2, onSurface = Pal.text, onBackground = Pal.text,
        onSurfaceVariant = Pal.dim, surfaceContainer = Pal.surface,
    ),
    content = content,
)

fun colorFor(id: String): Color = Color.hsv(((id.hashCode() and 0x7fffffff) % 360).toFloat(), 0.55f, 0.95f)

fun fmtDist(m: Double) = if (m < 10) "≈ %.1f m".format(m) else "≈ %d m".format(m.roundToInt())

fun fmtRate(kb: Float) = if (kb >= 1024) "%.1f MB/s".format(kb / 1024) else "%.0f KB/s".format(kb)

fun fmtBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}

private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
fun fmtTime(t: Long): String = timeFmt.format(Date(t))

@Composable
fun SectionTitle(title: String, sub: String? = null) {
    Column(Modifier.padding(top = 18.dp, bottom = 6.dp)) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Pal.text)
        if (sub != null) Text(sub, fontSize = 13.sp, color = Pal.dim)
    }
}

@Composable
fun Hint(text: String) {
    Text(
        text, fontSize = 13.sp, color = Pal.dim, lineHeight = 18.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(Pal.surface2.copy(alpha = 0.6f)).padding(10.dp)
    )
}

@Composable
fun Tag(text: String, color: Color) {
    Text(
        text, fontSize = 11.sp, color = color, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.15f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
fun InfoCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp))
            .background(Pal.surface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(12.dp),
        content = content,
    )
}

/** Stapel för signalstyrka. */
@Composable
fun SignalBar(value: Int, min: Int, max: Int, color: Color, modifier: Modifier = Modifier) {
    val f = ((value - min).toFloat() / (max - min)).coerceIn(0.02f, 1f)
    Box(modifier.height(6.dp).clip(RoundedCornerShape(3.dp)).background(Pal.surface2)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

@Composable
fun StatTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.padding(4.dp).clip(RoundedCornerShape(12.dp)).background(Pal.surface).padding(10.dp)
    ) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
        Text(label, fontSize = 12.sp, color = Pal.dim)
    }
}

/** Enkel linjegraf för en eller flera serier. */
@Composable
fun LineChart(series: List<Pair<List<Float>, Color>>, modifier: Modifier = Modifier, minY: Float? = null, maxY: Float? = null, capacity: Int = 120) {
    Canvas(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.surface)) {
        val all = series.flatMap { it.first }
        if (all.isEmpty()) return@Canvas
        val lo = minY ?: all.min()
        val hi = (maxY ?: all.max()).let { if (it - lo < 1e-3f) lo + 1f else it }
        for (k in 1..3) {
            val y = size.height * k / 4f
            drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y))
        }
        for ((vals, color) in series) {
            if (vals.size < 2) continue
            val dx = size.width / (capacity - 1).coerceAtLeast(1)
            val x0 = size.width - (vals.size - 1) * dx
            val path = Path()
            vals.forEachIndexed { i, v ->
                val x = x0 + i * dx
                val y = size.height - ((v - lo) / (hi - lo)).coerceIn(0f, 1f) * size.height * 0.92f - 4f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(color))
        Spacer(Modifier.width(5.dp))
        Text(text, fontSize = 12.sp, color = Pal.dim)
    }
}
