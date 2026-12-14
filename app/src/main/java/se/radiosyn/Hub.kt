package se.radiosyn

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    fun start(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        all.forEach { runCatching { it.start(app) } }
    }

    fun stop() {
        if (!started) return
        started = false
        all.forEach { runCatching { it.stop() } }
    }

    fun restart(ctx: Context) { stop(); start(ctx) }
}

/** Grov avståndsuppskattning ur signalstyrka (log-distance path loss). */
fun estDistance(rssi: Int, rssiAt1m: Int, n: Double = 2.5): Double =
    10.0.pow((rssiAt1m - rssi) / (10 * n)).coerceIn(0.1, 500.0)

fun Int.ok(): Int? = takeIf { it != Int.MAX_VALUE && it != Int.MIN_VALUE }
