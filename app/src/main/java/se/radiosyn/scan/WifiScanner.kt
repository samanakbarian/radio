package se.radiosyn.scan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import se.radiosyn.Hub
import se.radiosyn.data.SignalHistory
import se.radiosyn.Scanner
import se.radiosyn.estDistance

data class WifiAp(
    val ssid: String,
    val hidden: Boolean,
    val bssid: String,
    val rssi: Int,
    val freq: Int,
    val channel: Int,
    val centerChannel: Int,
    val band: String,
    val widthMhz: Int,
    val security: String,
    val standard: String,
    val ageSec: Int,
    val caps: String = "",
) {
    val distance get() = estDistance(rssi, -38, 3.0)
    val quality get() = when {
        rssi >= -50 -> "Utmärkt"
        rssi >= -65 -> "Bra"
        rssi >= -75 -> "OK"
        else -> "Svag"
    }
}

class WifiScanner : Scanner {
    val aps = MutableStateFlow<List<WifiAp>>(emptyList())
    val status = MutableStateFlow("Startar…")
    val lastScan = MutableStateFlow(0L)

    private var ctx: Context? = null
    private var wm: WifiManager? = null
    private var job: Job? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { runCatching { read() } }
    }

    override fun start(ctx: Context) {
        this.ctx = ctx
        wm = ctx.getSystemService(WifiManager::class.java)
        ContextCompat.registerReceiver(
            ctx, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
            ContextCompat.RECEIVER_EXPORTED
        )
        job = Hub.scope.launch {
            while (isActive) { scan(); delay(30_000) }
        }
    }

    override fun stop() {
        job?.cancel()
        runCatching { ctx?.unregisterReceiver(receiver) }
    }

    fun scan() {
        val m = wm ?: run { status.value = "Telefonen saknar WiFi"; return }
        @Suppress("DEPRECATION")
        val ok = try { m.startScan() } catch (e: SecurityException) { false }
        if (!ok) status.value = "Android begränsar sökningar (4 per 2 min) – visar senaste resultat"
        read()
    }

    private fun read() {
        val list = try { wm?.scanResults ?: emptyList() } catch (e: SecurityException) {
            status.value = "Saknar platsbehörighet – ge appen tillgång till plats"; return
        }
        val nowUs = SystemClock.elapsedRealtime() * 1000
        aps.value = list.map { r ->
            @Suppress("DEPRECATION")
            fromResult(r, (r.SSID ?: "").removeSurrounding("\""), nowUs)
        }.sortedByDescending { it.rssi }
        aps.value.forEach { SignalHistory.add("w:" + it.bssid, it.rssi.toFloat(), 5_000) }
        lastScan.value = System.currentTimeMillis()
        status.value = if (list.isEmpty()) "Inga nätverk ännu – är Plats påslagen?" else "${list.size} sändare hittade"
    }

    companion object {
        fun fromResult(r: ScanResult, raw: String, nowUs: Long = SystemClock.elapsedRealtime() * 1000): WifiAp {
            val width = when (r.channelWidth) {
                ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                ScanResult.CHANNEL_WIDTH_80MHZ -> 80
                ScanResult.CHANNEL_WIDTH_160MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
                5 -> 320
                else -> 20
            }
            val ch = channelOf(r.frequency)
            val center = if (width > 20 && r.centerFreq0 > 0) channelOf(r.centerFreq0) else ch
            return WifiAp(
                ssid = raw.ifEmpty { "(dolt nätverk)" },
                hidden = raw.isEmpty(),
                bssid = r.BSSID ?: "",
                rssi = r.level,
                freq = r.frequency,
                channel = ch,
                centerChannel = center,
                band = bandOf(r.frequency),
                widthMhz = width,
                security = securityOf(r.capabilities ?: ""),
                standard = if (Build.VERSION.SDK_INT >= 30) standardOf(r.wifiStandard) else "",
                ageSec = ((nowUs - r.timestamp) / 1_000_000).toInt().coerceAtLeast(0),
                caps = r.capabilities ?: "",
            )
        }

        fun channelOf(f: Int): Int = when {
            f == 2484 -> 14
            f in 2400..2500 -> (f - 2407) / 5
            f in 5900..7200 -> (f - 5950) / 5
            f in 4900..5900 -> (f - 5000) / 5
            else -> 0
        }

        fun bandOf(f: Int) = when {
            f < 3000 -> "2,4 GHz"
            f < 5925 -> "5 GHz"
            else -> "6 GHz"
        }

        fun securityOf(c: String) = when {
            "SAE" in c || "WPA3" in c -> "WPA3"
            "EAP" in c -> "WPA2-Enterprise"
            "RSN" in c || "WPA2" in c -> "WPA2"
            "WPA" in c -> "WPA"
            "WEP" in c -> "WEP (osäkert!)"
            "OWE" in c -> "Krypterat öppet (OWE)"
            else -> "Öppet"
        }

        fun standardOf(s: Int) = when (s) {
            4 -> "WiFi 4"
            5 -> "WiFi 5"
            6 -> "WiFi 6"
            7 -> "WiGig"
            8 -> "WiFi 7"
            1 -> "Äldre"
            else -> ""
        }
    }
}
