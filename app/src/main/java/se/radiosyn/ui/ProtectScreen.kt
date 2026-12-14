package se.radiosyn.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import se.radiosyn.Hub
import se.radiosyn.data.Db
import se.radiosyn.data.DnsStats
import se.radiosyn.data.Prefs
import se.radiosyn.guard.GuardService
import se.radiosyn.guard.TrackerAnalyzer
import se.radiosyn.guard.TrackerGroup
import se.radiosyn.vpn.DnsVpnService

/** Startar DNS-insynen; frågar först om VPN-tillstånd om det behövs. */
@Composable
fun rememberVpnStarter(): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) ctx.startService(Intent(ctx, DnsVpnService::class.java))
    }
    return {
        val i = VpnService.prepare(ctx)
        if (i != null) launcher.launch(i) else ctx.startService(Intent(ctx, DnsVpnService::class.java))
    }
}

private fun ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when { m < 1 -> "nyss"; m < 60 -> "för $m min sedan"; else -> "för ${m / 60} h ${m % 60} min sedan" }
}

@Composable
fun ProtectScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val guardRunning by GuardService.running.collectAsState()
    val vpnRunning by DnsVpnService.running.collectAsState()
    val live by Hub.bt.devices.collectAsState()
    var guardOn by remember { mutableStateOf(Prefs.guardOn(ctx)) }
    var blockOn by remember { mutableStateOf(Prefs.blockOn(ctx)) }
    var groups by remember { mutableStateOf<List<TrackerGroup>>(emptyList()) }
    var report by remember { mutableStateOf<DnsStats?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var finding by remember { mutableStateOf<TrackerGroup?>(null) }
    val startVpn = rememberVpnStarter()

    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) {
            runCatching {
                groups = TrackerAnalyzer.analyze(ctx)
                report = Db.get(ctx).dnsStats(System.currentTimeMillis() - 7 * Db.DAY)
            }
        }
        delay(15_000); refresh++
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        GuardService.start(ctx)
    }
    fun setGuard(v: Boolean) {
        guardOn = v; Prefs.setGuard(ctx, v)
        if (!v) GuardService.stop(ctx)
        else if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else GuardService.start(ctx)
    }

    val suspects = groups.filter { it.suspicious }
    val liveTrackers = live.filter { it.tracker }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            val (title, color) = when {
                suspects.isNotEmpty() -> "${suspects.size} okänd spårare verkar följa med dig" to Pal.bad
                !guardRunning -> "Spårarvakten är av" to Pal.dim
                else -> "Inga okända spårare följer med dig" to Pal.good
            }
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp))
                    .background(color.copy(alpha = 0.14f)).padding(16.dp)
            ) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = color)
                Text(
                    if (guardRunning) "Bevakar i bakgrunden. ${groups.size} spårare har hörts de senaste 3 timmarna."
                    else "Slå på spårarvakten så letar appen efter spårare även när den är stängd.",
                    fontSize = 13.sp, color = Pal.text
                )
            }
            ToggleCard(
                "Spårarvakt", "Lyssnar efter AirTag, Tile, SmartTag och Googles spårare var tredje minut och larmar om samma spårare dyker upp på flera platser där du är.",
                guardOn, ::setGuard
            )
            ToggleCard(
                "Spärra spårare", "Stoppar kända annons- och spårningstjänster i alla appar via DNS-insynen. ${if (vpnRunning) "DNS-insynen är på." else "Startar DNS-insynen."}",
                blockOn
            ) { v ->
                blockOn = v; Prefs.setBlock(ctx, v)
                if (v && !vpnRunning) startVpn()
            }
        }

        if (suspects.isNotEmpty()) item { SectionTitle("Följer med dig", "Spårare som setts på flera platser där du varit") }
        items(suspects.distinctBy { it.addr }, key = { "s" + it.addr }) { g ->
            TrackerCard(g, Pal.bad,
                onFind = { finding = g },
                onIgnore = { scope.launch(Dispatchers.IO) { Db.get(ctx).ignore(g.addr, g.kind); refresh++ } })
        }

        item {
            SectionTitle("Spårare runt dig just nu", "${liveTrackers.size} hörs")
            if (liveTrackers.isEmpty()) Hint("Inga spårare hörs just nu. Tips: AirTags nära sin ägare byter adress var 15:e minut, så samma pryl kan dyka upp flera gånger.")
        }
        items(liveTrackers.distinctBy { it.address }, key = { "l" + it.address }) { d ->
            InfoCard(onClick = { Details.open(Detail.Bt(d.address)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.emoji, fontSize = 22.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.kind, fontWeight = FontWeight.SemiBold, color = Pal.text)
                        Text("${d.maker ?: "Okänd tillverkare"} · ${d.rssi} dBm · ${fmtDist(d.distance)}", fontSize = 12.sp, color = Pal.dim)
                    }
                    if (d.separated) Tag("Borta från ägaren", Pal.bad)
                }
            }
        }

        val others = groups.filter { !it.suspicious }
        if (others.isNotEmpty()) item { SectionTitle("Sedda senaste 3 timmarna", "Inte misstänkta än") }
        items(others.distinctBy { it.addr }.take(15), key = { "o" + it.addr }) { g ->
            TrackerCard(g, Pal.dns, onFind = { finding = g },
                onIgnore = { scope.launch(Dispatchers.IO) { Db.get(ctx).ignore(g.addr, g.kind); refresh++ } })
        }

        item {
            SectionTitle("Integritetsrapport", "Senaste 7 dagarna, från DNS-insynen")
            val r = report
            if (r == null || r.total == 0) {
                Hint("Starta DNS-insynen (fliken Trafik eller \"Spärra spårare\" ovan) så samlas en rapport här över vilka företag dina appar skickar data till.")
            } else {
                Row {
                    StatTile("Uppslag", "${r.total}", Pal.text, Modifier.weight(1f))
                    StatTile("Till spårare", "${r.trackers * 100 / r.total.coerceAtLeast(1)} %", Pal.dns, Modifier.weight(1f))
                    StatTile("Spärrade", "${r.blocked}", Pal.good, Modifier.weight(1f))
                }
                if (r.byCompany.isNotEmpty()) {
                    Text("Spårningsföretag", fontWeight = FontWeight.SemiBold, color = Pal.text, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    val max = r.byCompany.first().second
                    r.byCompany.forEach { (c, n) -> BarRow(c, "$n", n.toFloat() / max, Pal.dns) }
                }
                val apps = r.byApp.filter { it.third > 0 }
                if (apps.isNotEmpty()) {
                    Text("Appar som pratar mest med spårare", fontWeight = FontWeight.SemiBold, color = Pal.text, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    val max = apps.first().third
                    apps.forEach { (a, n, t) -> BarRow(a, "$t av $n", t.toFloat() / max, Pal.bad) { Details.open(Detail.App(a)) } }
                }
            }
        }
        item {
            SectionTitle("Om du tror att någon spårar dig")
            Hint("Leta upp spåraren med \"Hitta den\". En AirTag kan du ofta få att pipa och läsa av med en NFC-telefon. Ta ut batteriet om du vill stänga av den, men tänk på att det kan avslöja för ägaren att du hittat den. Är du i fara: ring 112. Vill du anmäla: ring polisen på 114 14.\n\nAndroid har också en inbyggd varning för okända spårare (Inställningar → Säkerhet och nödsituationer). Radiosyn kompletterar den.")
            Spacer(Modifier.height(24.dp))
        }
    }

    finding?.let { g -> FinderDialog(g) { finding = null } }
}

@Composable
private fun ToggleCard(title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = Pal.text)
                Text(text, fontSize = 12.sp, color = Pal.dim, lineHeight = 16.sp)
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = on, onCheckedChange = onChange)
        }
    }
}

@Composable
fun BarRow(label: String, value: String, f: Float, color: Color, onClick: (() -> Unit)? = null) {
    Column(Modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 3.dp)) {
        Row {
            Text(label, fontSize = 13.sp, color = Pal.text, modifier = Modifier.weight(1f), maxLines = 1)
            Text(value, fontSize = 12.sp, color = Pal.dim)
        }
        Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Pal.surface2)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(f.coerceIn(0.02f, 1f)).clip(RoundedCornerShape(3.dp)).background(color))
        }
    }
}

@Composable
private fun TrackerCard(g: TrackerGroup, color: Color, onFind: () -> Unit, onIgnore: () -> Unit) {
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🏷️", fontSize = 22.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(g.kind, fontWeight = FontWeight.SemiBold, color = Pal.text)
                Text("${g.maker ?: "Okänd tillverkare"} · senast ${ago(g.last)}", fontSize = 12.sp, color = Pal.dim)
            }
        }
        if (g.suspicious) Text(g.reason, fontSize = 13.sp, color = color, modifier = Modifier.padding(top = 6.dp))
        else Text("Sedd ${g.sightings} gånger på ${g.places.coerceAtLeast(1)} plats${if (g.places > 1) "er" else ""} sedan ${fmtTime(g.first).take(5)}", fontSize = 12.sp, color = Pal.dim, modifier = Modifier.padding(top = 6.dp))
        if (g.points.size >= 2) PathSketch(g.points, color)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onFind) { Text("Hitta den") }
            TextButton(onClick = onIgnore) { Text("Den är min / känd") }
        }
    }
}

/** Skiss över var spåraren setts (relativa positioner, norr uppåt). */
@Composable
private fun PathSketch(points: List<Pair<Double, Double>>, color: Color) {
    Canvas(Modifier.padding(top = 8.dp).fillMaxWidth().height(90.dp).clip(RoundedCornerShape(10.dp)).background(Pal.surface2)) {
        val lat0 = points.minOf { it.first }; val lat1 = points.maxOf { it.first }
        val lon0 = points.minOf { it.second }; val lon1 = points.maxOf { it.second }
        val k = kotlin.math.cos(Math.toRadians((lat0 + lat1) / 2))
        val spanX = ((lon1 - lon0) * k).coerceAtLeast(1e-4); val spanY = (lat1 - lat0).coerceAtLeast(1e-4)
        val s = minOf((size.width - 24) / spanX, (size.height - 24) / spanY)
        fun pos(p: Pair<Double, Double>) = Offset(
            (12 + (p.second - lon0) * k * s + (size.width - 24 - spanX * s) / 2).toFloat(),
            (size.height - 12 - (p.first - lat0) * s - (size.height - 24 - spanY * s) / 2).toFloat()
        )
        points.zipWithNext().forEach { (a, b) -> drawLine(color.copy(alpha = 0.5f), pos(a), pos(b), 2f) }
        points.forEach { drawCircle(color, 4.dp.toPx(), pos(it)) }
        drawCircle(Color.White, 5.dp.toPx(), pos(points.last()))
    }
}

/** "Varmare/kallare": visar spårarens signalstyrka live medan du går runt. */
@Composable
private fun FinderDialog(g: TrackerGroup, onClose: () -> Unit) {
    val devs by Hub.bt.devices.collectAsState()
    val d = devs.firstOrNull { it.address == g.addr }
    var best by remember { mutableIntStateOf(-200) }
    if (d != null && d.rssi > best) best = d.rssi
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Stäng") } },
        title = { Text("Leta upp spåraren") },
        text = {
            Column {
                if (d == null) {
                    Text("Hör inte spåraren just nu. Gå långsamt runt, kolla väskor, fickor, jackfoder och bilen.", color = Pal.dim)
                } else {
                    val (word, col) = when {
                        d.rssi >= -55 -> "Het! Den är alldeles nära" to Pal.bad
                        d.rssi >= -70 -> "Varmare" to Pal.dns
                        d.rssi >= -85 -> "Ljummet" to Pal.cell
                        else -> "Kallt" to Pal.wifi
                    }
                    Text(word, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = col)
                    Spacer(Modifier.height(8.dp))
                    SignalBar(d.rssi, -100, -40, col, Modifier.fillMaxWidth().height(14.dp))
                    Text("${d.rssi} dBm (bäst hittills $best) · ${fmtDist(d.distance)}", fontSize = 13.sp, color = Pal.dim, modifier = Modifier.padding(top = 6.dp))
                }
                Text("Signalen fladdrar, så rör dig långsamt och stanna några sekunder på varje ställe.", fontSize = 12.sp, color = Pal.dim, modifier = Modifier.padding(top = 10.dp))
            }
        }
    )
}
