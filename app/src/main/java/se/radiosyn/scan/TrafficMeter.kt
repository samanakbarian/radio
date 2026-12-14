package se.radiosyn.scan

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Process
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import se.radiosyn.Hub
import se.radiosyn.Scanner

/** Mäter telefonens totala datatrafik (in/ut) varje sekund. */
class TrafficMeter : Scanner {
    val rxKBs = MutableStateFlow<List<Float>>(emptyList())
    val txKBs = MutableStateFlow<List<Float>>(emptyList())
    private var job: Job? = null

    override fun start(ctx: Context) {
        job = Hub.scope.launch {
            var pr = TrafficStats.getTotalRxBytes(); var pt = TrafficStats.getTotalTxBytes()
            while (isActive) {
                delay(1000)
                val r = TrafficStats.getTotalRxBytes(); val t = TrafficStats.getTotalTxBytes()
                rxKBs.value = (rxKBs.value + ((r - pr).coerceAtLeast(0) / 1024f)).takeLast(120)
                txKBs.value = (txKBs.value + ((t - pt).coerceAtLeast(0) / 1024f)).takeLast(120)
                pr = r; pt = t
            }
        }
    }

    override fun stop() { job?.cancel() }
}

data class AppUsage(val uid: Int, val app: String, val wifiRx: Long, val wifiTx: Long, val mobRx: Long, val mobTx: Long) {
    val total get() = wifiRx + wifiTx + mobRx + mobTx
}

object AppUsageReader {
    fun hasAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    /** Hur mycket data varje app skickat/tagit emot senaste 24 h (kräver "Användningsåtkomst"). */
    fun query(ctx: Context): List<AppUsage> {
        val nsm = ctx.getSystemService(NetworkStatsManager::class.java)
        val end = System.currentTimeMillis(); val start = end - 24 * 3600_000L
        val acc = HashMap<Int, LongArray>()
        for ((type, idx) in listOf(ConnectivityManager.TYPE_WIFI to 0, ConnectivityManager.TYPE_MOBILE to 2)) {
            try {
                val stats = nsm.querySummary(type, null, start, end)
                val b = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    val a = acc.getOrPut(b.uid) { LongArray(4) }
                    a[idx] += b.rxBytes; a[idx + 1] += b.txBytes
                }
                stats.close()
            } catch (_: Exception) {}
        }
        return acc.map { (uid, a) -> AppUsage(uid, AppNames.label(ctx, uid), a[0], a[1], a[2], a[3]) }
            .filter { it.total > 0 }
            .sortedByDescending { it.total }
    }
}

object AppNames {
    private val cache = HashMap<Int, String>()

    @Synchronized
    fun label(ctx: Context, uid: Int): String = cache.getOrPut(uid) {
        when (uid) {
            -1 -> "Okänd app"
            -4 -> "Borttagna appar"
            -5 -> "Internetdelning (hotspot)"
            0 -> "Android-kärnan"
            1000 -> "Android-systemet"
            else -> {
                val pm = ctx.packageManager
                val pkgs = pm.getPackagesForUid(uid)
                val pkg = pkgs?.firstOrNull()
                if (pkg == null) "App #$uid" else try {
                    val l = pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
                    if (pkgs.size > 1) "$l m.fl." else l
                } catch (_: Exception) { pkg }
            }
        }
    }
}
