package se.radiosyn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import se.radiosyn.Hub
import se.radiosyn.data.*
import se.radiosyn.scan.AppUsage
import se.radiosyn.scan.AppUsageReader
import se.radiosyn.scan.WifiAp
import se.radiosyn.vpn.DnsLog
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

sealed interface Detail {
    data class Wifi(val bssid: String) : Detail
    data class Bt(val addr: String) : Detail
    data class Cell(val key: String) : Detail
    data class Sat(val key: String) : Detail
    data class SatSystem(val system: String) : Detail
    data class Domain(val name: String) : Detail
    data class App(val name: String) : Detail
}

/** Detaljvyer öppnas härifrån, från vilken skärm som helst. Håller en enkel bakåt-stack. */
object Details {
    val stack = MutableStateFlow<List<Detail>>(emptyList())
    fun open(d: Detail) { stack.value = stack.value + d }
    fun back() { stack.value = stack.value.dropLast(1) }
    fun close() { stack.value = emptyList() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailHost() {
    val stack by Details.stack.collectAsState()
    val d = stack.lastOrNull() ?: return
    ModalBottomSheet(
        onDismissRequest = { Details.close() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Pal.bg,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 40.dp)
        ) {
            if (stack.size > 1) TextButton(onClick = { Details.back() }, contentPadding = PaddingValues(0.dp)) { Text("‹ Tillbaka") }
            key(d) {
                when (d) {
                    is Detail.Wifi -> WifiDetail(d.bssid)
                    is Detail.Bt -> BtDetail(d.addr)
                    is Detail.Cell -> CellDetail(d.key)
                    is Detail.Sat -> SatDetail(d.key)
                    is Detail.SatSystem -> SatSystemDetail(d.system)
                    is Detail.Domain -> DomainDetail(d.name)
                    is Detail.App -> AppDetail(d.name)
                }
            }
        }
    }
}

// ---------------- byggstenar ----------------

@Composable
private fun Header(emoji: String, title: String, sub: String?, color: Color = Pal.text) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)) {
        Text(emoji, fontSize = 30.sp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = color)
            if (sub != null) Text(sub, fontSize = 13.sp, color = Pal.dim)
        }
    }
}

@Composable
private fun KV(label: String, value: String, note: String? = null, color: Color = Pal.text) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row {
            Text(label, fontSize = 13.sp, color = Pal.dim, modifier = Modifier.width(130.dp))
            Text(value, fontSize = 14.sp, color = color, modifier = Modifier.weight(1f))
        }
        if (note != null) Text(note, fontSize = 12.sp, color = Pal.dim, lineHeight = 16.sp, modifier = Modifier.padding(start = 130.dp, top = 2.dp))
    }
}

@Composable
private fun Raw(lines: List<String>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Pal.surface).padding(10.dp)) {
        lines.forEach { Text(it, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Pal.text, lineHeight = 15.sp) }
    }
}

@Composable
private fun History(id: String, color: Color, unit: String, lo: Float? = null, hi: Float? = null) {
    // läs om historiken varje sekund
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); tick++ } }
    val v = remember(tick) { SignalHistory.get(id) }
    if (v.size < 2) return
    SectionTitle("Signal över tid", "Senaste ${v.size} mätningarna · nu ${v.last().toInt()} $unit")
    LineChart(listOf(v to color), Modifier.height(110.dp), minY = lo, maxY = hi, capacity = 120)
}

@Composable
fun HourBars(hours: IntArray, color: Color) {
    val max = hours.maxOrNull()?.coerceAtLeast(1) ?: 1
    Canvas(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(10.dp)).background(Pal.surface)) {
        val bw = size.width / 24
        hours.forEachIndexed { h, n ->
            val hh = n.toFloat() / max * (size.height - 8)
            drawRect(color.copy(alpha = if (n > 0) 0.9f else 0.2f), Offset(h * bw + bw * 0.15f, size.height - hh - 2), Size(bw * 0.7f, hh.coerceAtLeast(2f)))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        listOf("00", "06", "12", "18", "24").forEachIndexed { i, s ->
            Text(s, fontSize = 10.sp, color = Pal.dim, modifier = Modifier.weight(1f), textAlign = if (i == 4) androidx.compose.ui.text.style.TextAlign.End else null)
        }
    }
}

@Composable
private fun Callout(text: String, color: Color) {
    Text(
        text, fontSize = 14.sp, color = Pal.text, lineHeight = 19.sp,
        modifier = Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.15f)).padding(12.dp)
    )
}

private fun ago(t: Long): String {
    val s = (System.currentTimeMillis() - t) / 1000
    return when { s < 60 -> "$s s sedan"; s < 3600 -> "${s / 60} min sedan"; s < 86400 -> "${s / 3600} h sedan"; else -> "${s / 86400} dagar sedan" }
}

private val dateFmt = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault())

// ---------------- WiFi ----------------

private fun overlaps(a: WifiAp, b: WifiAp) =
    a.band == b.band && a.bssid != b.bssid && abs(a.centerChannel - b.centerChannel) * 5 < (a.widthMhz + b.widthMhz) / 2

private fun bestChannel(me: WifiAp, all: List<WifiAp>): Int? {
    if (me.band != "2,4 GHz") return null
    val load = listOf(1, 6, 11).associateWith { ch ->
        all.filter { it.band == me.band && it.bssid != me.bssid && abs(it.centerChannel - ch) < 5 }
            .sumOf { Math.pow(10.0, it.rssi / 10.0) }
    }
    return load.minByOrNull { it.value }?.key
}

private fun ssidGuess(ssid: String): String? {
    val s = ssid.lowercase()
    return listOf(
        "telia" to "Telias router", "tele2" to "Tele2:s router", "comhem" to "Tele2/Com Hems router", "telenor" to "Telenors router",
        "bredband2" to "Bredband2:s router", "ownit" to "Ownits router", "bahnhof" to "Bahnhofs router",
        "asus" to "ASUS-router", "tp-link" to "TP-Link-router", "tplink" to "TP-Link-router", "netgear" to "NETGEAR-router",
        "linksys" to "Linksys-router", "zyxel" to "Zyxel-router", "huawei" to "Huawei-router/4G-box", "fritz" to "AVM FRITZ!Box",
        "direct-" to "Wi-Fi Direct (skrivare, TV eller liknande som sänder eget nät)", "iphone" to "En iPhone som delar internet",
        "androidap" to "En Android-telefon som delar internet", "galaxy" to "En Samsung-telefon som delar internet",
        "eduroam" to "Eduroam, nätet för universitet och skolor", "sj" to "Tågets WiFi", "chromecast" to "Chromecast",
    ).firstOrNull { it.first in s }?.second
}

private fun secNote(sec: String) = when {
    sec.startsWith("Öppet") -> "Ingen kryptering. Det du gör som inte redan är krypterat (https) kan läsas av andra på samma nät."
    sec.startsWith("WEP") -> "Föråldrat. WEP kan knäckas på några minuter."
    sec == "WPA" -> "Gammal standard (2003) med kända svagheter."
    sec == "WPA2" -> "Standard och säkert, förutsatt att lösenordet är långt."
    sec == "WPA3" -> "Det modernaste skyddet. Svårt att gissa lösenordet även om någon spelar in trafiken."
    sec.startsWith("WPA2-Enterprise") -> "Företagsnät där varje användare loggar in med eget konto."
    sec.startsWith("Krypterat öppet") -> "Öppet nät men med individuell kryptering (OWE): ingen kan avlyssna dig."
    else -> null
}

@Composable
private fun WifiDetail(bssid: String) {
    val ctx = LocalContext.current
    val aps by Hub.wifi.aps.collectAsState()
    val ap = aps.firstOrNull { it.bssid == bssid }
    var seen by remember { mutableStateOf<WifiSeen?>(null) }
    LaunchedEffect(bssid) { seen = withContext(Dispatchers.IO) { runCatching { Db.get(ctx).wifiInfo(bssid) }.getOrNull() } }

    Header("📶", ap?.ssid ?: seen?.ssid ?: bssid, ap?.let { "${it.band} · kanal ${it.channel} · ${it.rssi} dBm" } ?: "Hörs inte just nu", Pal.wifi)
    if (ap != null) {
        Callout("${ap.quality} signal, ${fmtDist(ap.distance)} bort (grov uppskattning ur signalstyrkan).", Pal.wifi)
        History("w:$bssid", Pal.wifi, "dBm", -100f, -20f)
    }
    SectionTitle("Fakta")
    KV("BSSID", bssid, run {
        val first = bssid.take(2).toIntOrNull(16) ?: 0
        if (first and 0x02 != 0) "Lokalt tilldelad adress: typiskt för mesh-system, gästnät eller en mobil som delar internet."
        else "Routerns fasta hårdvaruadress. De första sex tecknen (${bssid.take(8).uppercase()}) pekar ut tillverkaren."
    })
    ap?.ssid?.let { s -> ssidGuess(s)?.let { KV("Trolig källa", it, "Gissning utifrån nätets namn.") } }
    if (ap != null) {
        KV("Frekvens", "${ap.freq} MHz (kanal ${ap.channel})", if (ap.centerChannel != ap.channel) "Mittkanal ${ap.centerChannel}" else null)
        KV("Kanalbredd", "${ap.widthMhz} MHz", "Bredare kanal = snabbare, men tar mer plats och krockar lättare.")
        if (ap.standard.isNotEmpty()) KV("Standard", ap.standard)
        KV("Säkerhet", ap.security, secNote(ap.security), if (ap.security.startsWith("Öppet") || ap.security.startsWith("WEP")) Pal.bad else Pal.good)
        val neigh = aps.filter { overlaps(ap, it) }
        KV("Trängsel", "${neigh.size} andra nät överlappar", if (neigh.isNotEmpty()) neigh.take(5).joinToString { it.ssid } else "Ensam på sin kanal, bra.")
        bestChannel(ap, aps)?.let { best ->
            if (best != ap.channel) KV("Tips", "Kanal $best är luftigast här", "Om det är ditt nät: byt till kanal $best i routerns inställningar. På 2,4 GHz överlappar inte 1, 6 och 11 varandra.", Pal.good)
        }
        if ("WPS" in ap.caps) KV("WPS", "Påslaget", "WPS (knapp-/PIN-anslutning) har haft kända svagheter. Stäng av det om det är din router.", Pal.cell)
    }
    seen?.let {
        KV("Först sedd", dateFmt.format(java.util.Date(it.firstSeen)), "Sett ${it.days} olika dagar. Starkast hittills ${it.maxRssi} dBm.")
    }
    if (ap != null) {
        SectionTitle("Rådata")
        Raw(listOf(ap.caps.ifEmpty { "(inga flaggor)" }))
    }
}

// ---------------- Bluetooth ----------------

private fun kindNote(kind: String) = when {
    "borta från sin ägare" in kind && "Google" !in kind -> "En AirTag eller Apple-pryl som inte är nära sin ägare sänder en lång nyckel. Den kan då hittas av alla iPhones i närheten och rapporteras till ägaren. Om den följer med dig är det värt att kolla upp (fliken Skydd)."
    "nära sin ägare" in kind -> "Apple-prylar som är nära sin ägare byter adress var 15:e minut och kan inte följas över tid."
    "Google-spårare" in kind -> "En spårare i Googles Hitta-nätverk (t.ex. Chipolo, Pebblebee). Den rapporterar sin position via Android-telefoner i närheten."
    "Tile" in kind -> "Tile-spårare har ofta en fast adress, så samma Tile kan kännas igen över tid."
    "SmartTag" in kind -> "Samsungs spårare. Hittas via Samsung-telefoner i närheten."
    "Fast Pair" in kind -> "Hörlurar eller annat som vill paras snabbt med Android-telefoner."
    "Swift Pair" in kind -> "En pryl (t.ex. tangentbord eller hörlurar) som ber Windows-datorer i närheten att paras ihop."
    "iBeacon" in kind -> "En fyr som sänder ett id. Används av butiker och appar för att veta var du är inomhus."
    "Eddystone" in kind -> "Googles fyrformat. Används för platstjänster och ibland för att sända en webbadress."
    "Handoff" in kind -> "En iPhone/Mac som just används; den annonserar så att du kan fortsätta på en annan Apple-enhet."
    "i närheten" in kind -> "En iPhone, iPad eller Mac. Apple-enheter sänder hela tiden små meddelanden för AirDrop, Handoff och Hitta."
    "Smittspårning" in kind -> "Covid-smittspårning. Sänder slumpade id:n."
    "Windows" in kind -> "En Windows-dator som annonserar sig för Microsofts tjänster (t.ex. Närliggande delning)."
    else -> null
}

private fun addrNote(addr: String): String {
    val b = addr.take(2).toIntOrNull(16) ?: return "Okänd"
    return when (b and 0xC0) {
        0x40 -> "Troligen en privat adress som byts med jämna mellanrum för att enheten inte ska gå att spåra."
        0xC0 -> "Troligen en statisk slumpadress: fast tills enheten startas om."
        else -> "Troligen en fast hårdvaruadress (eller en okänd typ)."
    }
}

@Composable
private fun BtDetail(addr: String) {
    val devs by Hub.bt.devices.collectAsState()
    val d = devs.firstOrNull { it.address == addr }
    if (d == null) { Header("🔵", "Enheten hörs inte längre", addr); Hint("Den har gått utom räckhåll eller bytt adress."); return }
    val color = if (d.classic) Pal.classic else Pal.ble
    Header(d.emoji, d.name ?: d.kind, if (d.name != null) d.kind else d.maker, color)
    if (d.separated) Callout("Den här spåraren är borta från sin ägare. Se fliken Skydd om du tror att den följer med dig.", Pal.bad)
    kindNote(d.kind)?.let { Callout(it, color) }
    History("b:$addr", color, "dBm", -100f, -30f)
    SectionTitle("Fakta")
    KV("Signal", "${d.rssi} dBm", "${fmtDist(d.distance)} bort (grov uppskattning).")
    KV("Adress", addr, if (d.classic) null else addrNote(addr))
    KV("Tillverkare", d.maker ?: "Okänd", "Från tillverkarkoden i annonseringen.")
    KV("Typ", if (d.classic) "Klassisk Bluetooth" else "Bluetooth Low Energy")
    KV("Anslutningsbar", if (d.connectable) "Ja" else "Nej", if (d.connectable) "Går att ansluta till (t.ex. för parkoppling)." else "Bara sändare, tar inte emot anslutningar.")
    d.txPower?.let { KV("Sändareffekt", "$it dBm", "Den effekt enheten säger att den sänder med.") }
    val secs = ((d.lastSeen - d.firstSeen) / 1000).coerceAtLeast(1)
    KV("Sändningar", "${d.packets} st", "Ca ${d.packets * 60 / secs} per minut, hörd i $secs s. Senast ${ago(d.lastSeen)}.")
    if (d.mfr.isNotEmpty() || d.services.isNotEmpty() || d.raw != null) {
        SectionTitle("Rådata", "Exakt det enheten sänder ut till alla runt omkring")
        if (d.mfr.isNotEmpty()) { Text("Tillverkardata", fontSize = 12.sp, color = Pal.dim); Raw(d.mfr) }
        if (d.services.isNotEmpty()) { Text("Tjänster", fontSize = 12.sp, color = Pal.dim, modifier = Modifier.padding(top = 6.dp)); Raw(d.services) }
        d.raw?.let { Text("Hela paketet", fontSize = 12.sp, color = Pal.dim, modifier = Modifier.padding(top = 6.dp)); Raw(listOf(it)) }
    }
}

// ---------------- Mobilmast ----------------

private fun metricNote(line: String): String? = when {
    line.startsWith("RSRP") || line.startsWith("SS-RSRP") -> "Styrkan på mastens referenssignal. Över -80 utmärkt, -80 till -100 bra, under -110 svagt."
    line.startsWith("RSRQ") -> "Kvaliteten med hänsyn till störningar och last. Över -10 bra, under -15 dåligt."
    line.startsWith("SNR") || line.startsWith("SINR") -> "Signal mot brus. Över 20 utmärkt, 0–13 medel, under 0 dåligt."
    line.startsWith("PCI") -> "Cellens \"ansikte\": ett nummer som skiljer närliggande celler åt."
    line.startsWith("Område") -> "Området som telefonen anmäler sig i, så att nätet vet var den ska ringas."
    line.startsWith("Mast") -> "eNB är själva basstationen. Sektorn är vilken av mastens antenner som riktas mot dig."
    line.startsWith("EARFCN") || line.startsWith("NR-ARFCN") || line.startsWith("UARFCN") || line.startsWith("ARFCN") -> "Kanalnumret som anger exakt frekvens."
    line.startsWith("Bandbredd") -> "Bredare = mer kapacitet att dela på."
    line.startsWith("Cell-ID") -> "Cellens unika nummer i operatörens nät."
    else -> null
}

@Composable
private fun CellDetail(key: String) {
    val cells by Hub.cell.cells.collectAsState()
    val c = cells.firstOrNull { it.key == key }
    if (c == null) { Header("🗼", "Masten hörs inte längre", null); return }
    Header("🗼", "${c.tech} · ${c.operator ?: "okänd operatör"}", if (c.registered) "Du är ansluten hit" else "Grannmast som telefonen lyssnar på", Pal.cell)
    c.distanceM?.let {
        Callout("Ca ${if (it >= 1000) "%.1f km".format(it / 1000.0) else "$it m"} till masten. Mätt med Timing Advance: hur tidigt telefonen måste sända för att signalen ska hinna fram. Noggrannheten är ungefär ±80 m för 4G.", Pal.cell)
    }
    History("c:$key", Pal.cell, "dBm", -130f, -50f)
    SectionTitle("Fakta")
    c.dbm?.let { KV("Signal", "$it dBm", "Nivå ${c.level} av 4.") }
    c.band?.let { b ->
        val low = listOf("700", "800", "900").any { it in b }
        KV("Band", b, if (low) "Lågt band: räcker långt och går bra genom väggar, men har lägre kapacitet." else "Högre band: mer kapacitet och fart, men kortare räckvidd.")
    }
    c.freqMhz?.let { KV("Frekvens", "$it MHz", "Nedlänk, alltså mastens sändning till dig.") }
    KV("Id", c.ident)
    c.details.forEach { line ->
        val parts = line.split(" ", limit = 2)
        val label = if (line.startsWith("Mast")) "Basstation" else if (line.startsWith("Område")) "Område (TAC)" else parts[0]
        val value = if (line.startsWith("Mast")) line.removePrefix("Mast (eNB) ") else if (line.startsWith("Område")) line.substringAfter(") ") else parts.getOrElse(1) { "" }
        KV(label, value, metricNote(line))
    }
}

// ---------------- Satelliter ----------------

private data class SysInfo(val prefix: String, val text: String, val heightKm: Int, val count: String)

private fun sysInfo(system: String): SysInfo = when {
    system.startsWith("GPS") -> SysInfo("G", "USA:s system, drivs av rymdstyrkan. Det första globala systemet, i full drift sedan 1995. Varje satellit gör ett varv på knappt 12 timmar.", 20_200, "ca 31")
    system.startsWith("Galileo") -> SysInfo("E", "Europas system, ägt av EU. Har bäst noggrannhet för vanliga användare och tar även emot nödsändare (sök och räddning). Ett varv tar 14 timmar.", 23_222, "ca 28")
    system.startsWith("GLONASS") -> SysInfo("R", "Rysslands system. Banorna lutar mer än GPS, så det fungerar extra bra långt norrut, som i Sverige. Ett varv tar 11 h 15 min.", 19_100, "ca 24")
    system.startsWith("BeiDou") -> SysInfo("C", "Kinas system, det största med ca 45 satelliter. De flesta kretsar på 21 500 km, några hänger geostationärt eller i lutande banor på 35 786 km över Asien.", 21_528, "ca 45")
    system.startsWith("QZSS") -> SysInfo("J", "Japans regionala system. Satelliterna rör sig i en åtta över Asien och Australien och syns sällan härifrån.", 35_786, "7")
    system.startsWith("NavIC") -> SysInfo("I", "Indiens regionala system, täcker Indien med omnejd.", 35_786, "ca 7")
    system.startsWith("SBAS") -> SysInfo("S", "Korrigeringssatelliter som står still över ekvatorn. I Europa heter systemet EGNOS: det skickar rättelser som gör GPS-positionen noggrannare.", 35_786, "några")
    else -> SysInfo("?", "Okänt system.", 20_000, "?")
}

private fun beidouOrbit(prn: Int) = when (prn) {
    in 1..5, in 59..62 -> "Geostationär (35 786 km)" to 35_786
    in 6..10, 13, 16, 31, in 38..40, 56 -> "Lutande geosynkron (35 786 km)" to 35_786
    else -> "Medelhög bana (21 528 km)" to 21_528
}

private fun freqBand(mhz: Int): String = when (mhz) {
    in 1574..1577 -> "L1 / E1 / B1C – huvudsignalen"
    in 1560..1563 -> "B1I – BeiDous äldre signal"
    in 1175..1178 -> "L5 / E5a / B2a – andra frekvensen, ger skarpare position"
    in 1206..1209 -> "E5b / B2I"
    in 1226..1229 -> "L2"
    in 1597..1607 -> "G1 – GLONASS"
    in 1242..1250 -> "G2 – GLONASS"
    in 1277..1280 -> "E6 – Galileos precisionssignal"
    else -> "$mhz MHz"
}

private fun compass(az: Float): String {
    val dirs = listOf("N", "NO", "O", "SO", "S", "SV", "V", "NV")
    return dirs[(((az + 22.5f) % 360) / 45).toInt().coerceIn(0, 7)]
}

/** Avstånd från dig till satelliten ur höjdvinkel och banhöjd. */
private fun slantKm(elevDeg: Float, heightKm: Int): Double {
    val r = 6371.0; val e = Math.toRadians(elevDeg.toDouble())
    return sqrt((r + heightKm) * (r + heightKm) - (r * cos(e)) * (r * cos(e))) - r * sin(e)
}

@Composable
private fun SatDetail(key: String) {
    val sats by Hub.gnss.sats.collectAsState()
    val s = sats.firstOrNull { it.key == key }
    if (s == null) { Header("🛰️", "Satelliten hörs inte just nu", null); return }
    val info = sysInfo(s.system)
    val (orbit, h) = if (s.system.startsWith("BeiDou")) beidouOrbit(s.svid) else
        (if (info.heightKm >= 35_000) "Geostationär (35 786 km)" else "Medelhög bana (${"%,d".format(info.heightKm).replace(',', ' ')} km)") to info.heightKm
    val col = systemColor(s.system)
    Header("🛰️", "${info.prefix}${s.svid}", "${s.flag} ${s.system}", col)
    val km = slantKm(s.elevation, h)
    Callout(
        "Just nu ca ${"%,d".format(km.toInt()).replace(',', ' ')} km bort. Signalen har varit ${"%.0f".format(km / 299_792.458 * 1000)} ms på väg när den når dig. " +
            if (s.used) "Telefonen använder den för att räkna ut var du är." else "Telefonen hör den men använder den inte i positionen just nu.",
        col
    )
    History("s:$key", col, "dB-Hz", 0f, 50f)
    SectionTitle("Fakta")
    KV("Höjd över horisonten", "${s.elevation.toInt()}°", if (s.elevation < 15) "Lågt: signalen går genom mer luft och studsar lättare." else null)
    KV("Riktning", "${compass(s.azimuth)} (${s.azimuth.toInt()}°)", "Titta åt det hållet, ${s.elevation.toInt()}° upp. Satelliten syns inte för ögat.")
    KV("Signal (C/N₀)", "%.0f dB-Hz".format(s.cn0), when { s.cn0 >= 40 -> "Utmärkt"; s.cn0 >= 30 -> "Bra"; s.cn0 >= 20 -> "Svag"; else -> "Mycket svag" })
    s.freqMhz?.let { KV("Frekvens", "$it MHz", freqBand(it)) }
    KV("Bana", orbit)
    KV("Bandata", if (s.ephemeris) "Exakt bana nedladdad" else if (s.almanac) "Bara ungefärlig bana" else "Saknas än",
        "Telefonen behöver satellitens exakta bana (efemerid) för att kunna använda den.")
    SectionTitle(s.system)
    Hint(info.text + " Systemet har ${info.count} satelliter.")
}

@Composable
private fun SatSystemDetail(system: String) {
    val sats by Hub.gnss.sats.collectAsState()
    val list = sats.filter { it.system == system }.sortedByDescending { it.cn0 }
    val info = sysInfo(system)
    val col = systemColor(system)
    Header(list.firstOrNull()?.flag ?: "🛰️", system, "${list.size} hörs · ${list.count { it.used }} används · totalt ${info.count} i rymden", col)
    Hint(info.text)
    SectionTitle("Satelliter du hör", "Tryck för detaljer")
    list.forEach { s ->
        Row(
            Modifier.fillMaxWidth().clickable { Details.open(Detail.Sat(s.key)) }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${info.prefix}${s.svid}", fontWeight = FontWeight.SemiBold, color = col, modifier = Modifier.width(56.dp))
            Column(Modifier.weight(1f)) {
                Text("${s.elevation.toInt()}° upp, ${compass(s.azimuth)}" + (s.freqMhz?.let { " · $it MHz" } ?: ""), fontSize = 13.sp, color = Pal.text)
                SignalBar(s.cn0.toInt(), 10, 50, col, Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(if (s.used) "används" else "%.0f".format(s.cn0), fontSize = 12.sp, color = if (s.used) Pal.good else Pal.dim)
        }
    }
}

// ---------------- Domän ----------------

private fun periodicity(times: List<Long>): String? {
    val gaps = times.zipWithNext { a, b -> b - a }.filter { it > 20_000 }
    if (gaps.size < 6) return null
    val med = gaps.sorted()[gaps.size / 2]
    val near = gaps.count { abs(it - med) < med * 0.25 }
    if (near < gaps.size * 0.6) return null
    val m = med / 60_000.0
    return if (m < 1.5) "ungefär varje minut" else "ungefär var %.0f:e minut".format(m)
}

@Composable
private fun DomainDetail(domain: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by DnsLog.entries.collectAsState()
    val ex = remember(domain) { DomainInfo.explain(domain) }
    val rule = remember(domain) { Blocklist.match(domain) }
    var stats by remember { mutableStateOf<DomainStats?>(null) }
    var allowed by remember { mutableStateOf(domain.lowercase().trimEnd('.') in Blocklist.allowed) }
    LaunchedEffect(domain) { stats = withContext(Dispatchers.IO) { runCatching { Db.get(ctx).domainStats(domain, System.currentTimeMillis() - 7 * Db.DAY) }.getOrNull() } }

    val color = if (rule != null) Pal.bad else Pal.dns
    Header("🌐", domain, listOfNotNull(ex.category, rule?.company).joinToString(" · "), color)
    Callout(ex.text, color)

    val st = stats
    if (st != null && DomainInfo.isMetaDomain(domain)) {
        val third = st.apps.map { it.first }.filter { a -> DomainInfo.metaApps.none { it in a.lowercase() } && a != "Android-systemet" }
        if (third.isNotEmpty()) Callout("${third.joinToString()} är inte Meta-appar men kontaktar Meta. De har Facebooks SDK inbyggt och kan berätta för Meta att du använder dem.", Pal.bad)
    }

    SectionTitle("Fakta")
    KV("Huvuddomän", DomainInfo.registrable(domain))
    DomainInfo.datacenter(domain)?.let { KV("Datacenter", it, "Utläst ur namnet (flygplatskod), där servern som svarar dig står.") }
    if (rule != null) {
        KV("Spårning", rule.company, if (rule.block) "Står på spärrlistan." else "Markeras men spärras inte, eftersom appar kan behöva den.", Pal.bad)
        if (rule.block) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                Text(if (allowed) "Tillåten av dig" else "Spärras när spärren är på", fontSize = 14.sp, color = Pal.text, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val d = domain.lowercase().trimEnd('.')
                    scope.launch(Dispatchers.IO) { Db.get(ctx).setAllowed(d, !allowed); allowed = !allowed }
                }) { Text(if (allowed) "Spärra igen" else "Tillåt") }
            }
        }
    }
    val live = entries.filter { it.domain == domain }
    val answers = live.flatMap { it.answers }.distinct()
    if (answers.isNotEmpty()) KV("Svarar med", answers.take(6).joinToString("\n"), "Adresser (och alias →) som servern fanns på.")

    if (st != null && st.count > 0) {
        KV("Uppslag 7 dagar", "${st.count} st" + if (st.blocked > 0) " (${st.blocked} spärrade)" else "")
        st.first?.let { KV("Först / senast", "${dateFmt.format(java.util.Date(it))} / ${ago(st.last ?: it)}") }
        periodicity(st.times)?.let {
            KV("Mönster", "Regelbundet, $it", "Typiskt för bakgrundsrapportering. Telefonen minns svaret en stund, så de verkliga anslutningarna kan vara fler.", Pal.cell)
        }
        SectionTitle("När på dygnet", "Uppslag per timme, senaste 7 dagarna")
        HourBars(st.hours, color)
        SectionTitle("Appar som kontaktar den", "Tryck för att se allt appen pratar med")
        st.apps.forEach { (app, n) -> BarRow(app, "$n", n.toFloat() / st.apps.first().second, color) { Details.open(Detail.App(app)) } }
    } else if (st != null) {
        Hint("Inga sparade uppslag ännu. Starta DNS-insynen för att samla statistik.")
    }
    SectionTitle("Vad syns inte?")
    Hint("Trafiken är krypterad (HTTPS), så vad som skickas syns inte, varken för Radiosyn eller någon annan på vägen. Det som syns är namnet på servern, när, hur ofta och vilken app som frågade.")
}

// ---------------- App ----------------

@Composable
private fun AppDetail(app: String) {
    val ctx = LocalContext.current
    var stats by remember { mutableStateOf<AppStats?>(null) }
    var usage by remember { mutableStateOf<AppUsage?>(null) }
    LaunchedEffect(app) {
        withContext(Dispatchers.IO) {
            stats = runCatching { Db.get(ctx).appStats(app, System.currentTimeMillis() - 7 * Db.DAY) }.getOrNull()
            if (AppUsageReader.hasAccess(ctx)) usage = runCatching { AppUsageReader.query(ctx).firstOrNull { it.app == app } }.getOrNull()
        }
    }
    val st = stats
    Header("📱", app, st?.let { "${it.total} uppslag senaste 7 dagarna" })
    if (st == null) return
    if (st.total > 0) {
        val pct = st.trackers * 100 / st.total
        Callout(
            if (st.trackers == 0) "Inga uppslag till kända spårningstjänster. Bra!"
            else "$pct % av uppslagen gick till annons-, mät- eller spårningstjänster." + if (st.blocked > 0) " ${st.blocked} stoppades av spärren." else "",
            if (st.trackers == 0) Pal.good else Pal.bad
        )
    }
    usage?.let {
        SectionTitle("Data senaste dygnet")
        KV("WiFi", "↓ ${fmtBytes(it.wifiRx)}  ↑ ${fmtBytes(it.wifiTx)}")
        KV("Mobil", "↓ ${fmtBytes(it.mobRx)}  ↑ ${fmtBytes(it.mobTx)}", "↑ är det appen skickar ut från telefonen.")
    }
    if (st.total > 0) {
        SectionTitle("När på dygnet", "Uppslag per timme")
        HourBars(st.hours, Pal.dns)
    }
    val groups = st.domains.groupBy { it.company ?: DomainInfo.registrable(it.domain) }
        .toList().sortedByDescending { (_, l) -> l.sumOf { it.count } }
    if (groups.isNotEmpty()) SectionTitle("Pratar med", "Grupperat per företag eller huvuddomän · tryck för detaljer")
    groups.forEach { (who, list) ->
        val tracker = list.any { it.company != null }
        Text(who, fontWeight = FontWeight.SemiBold, color = if (tracker) Pal.bad else Pal.text, modifier = Modifier.padding(top = 10.dp))
        list.forEach { d ->
            Row(
                Modifier.fillMaxWidth().clickable { Details.open(Detail.Domain(d.domain)) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(d.domain, fontSize = 13.sp, color = Pal.text, modifier = Modifier.weight(1f), maxLines = 1)
                if (d.blocked > 0) Tag("spärrad", Pal.good)
                Spacer(Modifier.width(6.dp))
                Text("${d.count}", fontSize = 12.sp, color = Pal.dim)
            }
        }
    }
}
