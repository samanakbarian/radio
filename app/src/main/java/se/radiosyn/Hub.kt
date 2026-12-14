package se.radiosyn

import android.content.Context
import kotlinx.coroutines.*
import se.radiosyn.guard.GuardService
import se.radiosyn.guard.Recorder
import se.radiosyn.scan.*
import kotlin.math.pow

interface Scanner {
    fun start(ctx: Context)
    fun stop()
}

/** Samlar alla "sensorer" för osynliga signaler. */
object Hub {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val wifi = WifiScanner()
    val bt = BluetoothScanner()
    val cell = CellScanner()
    val gnss = GnssScanner()
    val field = FieldScanner()
    val traffic = TrafficMeter()

    private val all: List<Scanner> = listOf(wifi, bt, cell, gnss, field, traffic)
    private var started = false
    private var recJob: Job? = null

    fun start(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        all.forEach { runCatching { it.start(app) } }
        scope.launch(Dispatchers.IO) { runCatching { se.radiosyn.data.Blocklist.allowed = se.radiosyn.data.Db.get(app).allowed() } }
        // Spara till historiken varje minut medan appen är öppen (spårarvakten gör det annars).
        recJob = scope.launch {
            delay(20_000)
            while (isActive) {
                if (!GuardService.running.value) {
                    val now = System.currentTimeMillis()
                    val devs = bt.devices.value.filter { now - it.lastSeen < 60_000 }
                    val loc = gnss.fix.value ?: Recorder.lastLocation(app)
                    val aps = wifi.aps.value; val n = cell.cells.value.size
                    withContext(Dispatchers.IO) { runCatching { Recorder.record(app, devs, devs.size, aps, n, loc) } }
                }
                delay(60_000)
            }
        }
    }

    fun stop() {
        if (!started) return
        started = false
        recJob?.cancel(); recJob = null
        all.forEach { runCatching { it.stop() } }
    }

    fun restart(ctx: Context) { stop(); start(ctx) }
}

/** Grov avståndsuppskattning ur signalstyrka (log-distance path loss). */
fun estDistance(rssi: Int, rssiAt1m: Int, n: Double = 2.5): Double =
    10.0.pow((rssiAt1m - rssi) / (10 * n)).coerceIn(0.1, 500.0)

fun Int.ok(): Int? = takeIf { it != Int.MAX_VALUE && it != Int.MIN_VALUE }
