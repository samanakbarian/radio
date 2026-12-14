package se.radiosyn.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import se.radiosyn.Hub
import se.radiosyn.scan.AppUsage
import se.radiosyn.scan.AppUsageReader
import se.radiosyn.vpn.DnsLog
import se.radiosyn.vpn.DnsVpnService

@Composable
fun TrafficScreen() {
    val ctx = LocalContext.current
    val running by DnsVpnService.running.collectAsState()
    val upstream by DnsVpnService.upstreamInfo.collectAsState()
    val entries by DnsLog.entries.collectAsState()
    val rx by Hub.traffic.rxKBs.collectAsState()
    val tx by Hub.traffic.txKBs.collectAsState()

    val startVpn = rememberVpnStarter()
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(se.radiosyn.data.Blocklist.allowed) }
    fun stopVpn() = ctx.startService(Intent(ctx, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))

    val perApp = remember(entries) {
        entries.groupBy { it.app }.map { (app, l) -> Triple(app, l, l.map { it.domain }.toSet()) }
            .sortedByDescending { it.second.size }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            SectionTitle("Data just nu", "Hela telefonen, all krypterad trafik inräknad")
            LineChart(listOf(rx to Pal.wifi, tx to Pal.dns), Modifier.height(130.dp), minY = 0f)
            Row(Modifier.padding(top = 6.dp)) {
                Legend(Pal.wifi, "In ${fmtRate(rx.lastOrNull() ?: 0f)}")
                Legend(Pal.dns, "Ut ${fmtRate(tx.lastOrNull() ?: 0f)}")
            }

            SectionTitle("Vem pratar med vem?", "DNS-insyn: se vilka servrar apparna kontaktar")
            Hint("Nästan all trafik är krypterad, så ingen kan läsa vad som skickas. Men innan en app ansluter slår den upp adressen, t.ex. \"graph.facebook.com\". Radiosyn startar ett lokalt VPN i telefonen som bara fångar de uppslagen och visar dem här. Inget skickas till oss: frågorna går vidare till samma DNS-server som vanligt, och allt annat passerar orört.\n\nOm \"Privat DNS\" är inställd på en egen server, eller om en webbläsare använder \"Säker DNS\", går uppslagen förbi och syns inte.")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { if (running) stopVpn() else startVpn() },
                    colors = ButtonDefaults.buttonColors(containerColor = if (running) Pal.bad else Pal.dns)
                ) { Text(if (running) "Stoppa DNS-insyn" else "Starta DNS-insyn") }
                Spacer(Modifier.width(8.dp))
                if (entries.isNotEmpty()) TextButton(onClick = { DnsLog.clear() }) { Text("Rensa") }
            }
            if (running && upstream.isNotEmpty()) Text("Vidarebefordrar till $upstream", fontSize = 12.sp, color = Pal.dim)

            if (perApp.isNotEmpty()) {
                val trackers = entries.count { it.tracker }
                SectionTitle("Appar", "${entries.size} uppslag · $trackers mot spårnings-/annonstjänster")
            }
        }
        items(perApp.take(20), key = { "app" + it.first }) { (app, list, domains) ->
            val tr = domains.count { DnsLog.isTracker(it) }
            InfoCard(onClick = { Details.open(Detail.App(app)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(app, fontWeight = FontWeight.SemiBold, color = Pal.text, modifier = Modifier.weight(1f), maxLines = 1)
                    if (tr > 0) Tag("$tr spårare", Pal.bad)
                    Spacer(Modifier.width(6.dp))
                    Tag("${list.size} uppslag", Pal.dns)
                }
                Text(domains.take(6).joinToString(" · ") + if (domains.size > 6) " … +${domains.size - 6}" else "",
                    fontSize = 12.sp, color = Pal.dim, modifier = Modifier.padding(top = 4.dp))
            }
        }
        if (entries.isNotEmpty()) item { SectionTitle("Senaste uppslag", "Tryck på en rad för att se vad tjänsten gör") }
        items(entries.take(150), key = { "e" + it.time + it.domain + it.type + it.uid }) { e ->
            Column(Modifier.fillMaxWidth().clickable { Details.open(Detail.Domain(e.domain)) }.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmtTime(e.time), fontSize = 11.sp, color = Pal.dim)
                    Spacer(Modifier.width(8.dp))
                    Text(e.domain, fontSize = 13.sp, color = if (e.tracker) Pal.bad else Pal.text, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(e.type, fontSize = 11.sp, color = Pal.dim)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        e.app + (e.company?.let { " · $it" } ?: "") +
                            (if (e.blocked) " · spärrad" else e.answers.firstOrNull()?.let { " → $it" } ?: if (!e.ok) " · inget svar" else ""),
                        fontSize = 11.sp, color = if (e.blocked) Pal.good else Pal.dim, maxLines = 1, modifier = Modifier.weight(1f)
                    )
                    if (e.tracker) {
                        val d = e.domain.lowercase().trimEnd('.')
                        val isAllowed = d in allowed
                        Text(
                            if (isAllowed) "Spärra igen" else "Tillåt",
                            fontSize = 11.sp, color = Pal.wifi,
                            modifier = Modifier.clickable {
                                scope.launch(Dispatchers.IO) {
                                    se.radiosyn.data.Db.get(ctx).setAllowed(d, !isAllowed)
                                    allowed = se.radiosyn.data.Blocklist.allowed
                                }
                            }.padding(start = 8.dp, top = 6.dp, bottom = 6.dp)
                        )
                    }
                }
            }
        }
        item {
            SectionTitle("Data per app senaste dygnet", "WiFi och mobil")
            AppUsageBlock()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AppUsageBlock() {
    val ctx = LocalContext.current
    var access by remember { mutableStateOf(AppUsageReader.hasAccess(ctx)) }
    var list by remember { mutableStateOf<List<AppUsage>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(access, refresh) {
        if (access) list = withContext(Dispatchers.IO) { runCatching { AppUsageReader.query(ctx) }.getOrDefault(emptyList()) }
    }

    if (!access) {
        Hint("För att visa hur mycket varje app skickar behöver Radiosyn \"Användningsåtkomst\". Slå på den för Radiosyn i listan som öppnas och gå sedan tillbaka hit.")
        Row {
            Button(onClick = { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Öppna inställningen") }
            TextButton(onClick = { access = AppUsageReader.hasAccess(ctx) }) { Text("Jag har gett åtkomst") }
        }
        return
    }
    val l = list ?: run { Text("Läser…", color = Pal.dim); return }
    val max = l.firstOrNull()?.total ?: 1L
    TextButton(onClick = { refresh++ }) { Text("Uppdatera") }
    l.take(20).forEach { u ->
        Column(Modifier.padding(vertical = 5.dp)) {
            Row {
                Text(u.app, fontSize = 14.sp, color = Pal.text, modifier = Modifier.weight(1f), maxLines = 1)
                Text(fmtBytes(u.total), fontSize = 13.sp, color = Pal.wifi)
            }
            SignalBar((u.total * 100 / max).toInt(), 0, 100, Pal.wifi, Modifier.fillMaxWidth().padding(vertical = 3.dp))
            Text(
                "WiFi ↓${fmtBytes(u.wifiRx)} ↑${fmtBytes(u.wifiTx)} · Mobil ↓${fmtBytes(u.mobRx)} ↑${fmtBytes(u.mobTx)}",
                fontSize = 11.sp, color = Pal.dim
            )
        }
    }
}
