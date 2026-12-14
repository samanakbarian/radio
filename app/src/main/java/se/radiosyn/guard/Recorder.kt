package se.radiosyn.guard

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import se.radiosyn.data.Db
import se.radiosyn.data.Snap
import se.radiosyn.scan.BtDevice
import se.radiosyn.scan.WifiAp
import se.radiosyn.vpn.DnsLog

/** Sparar det som hörts till den lokala historiken och kollar efter spårare som följer med. */
object Recorder {
    @SuppressLint("MissingPermission")
    fun lastLocation(ctx: Context): Location? {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER); add(LocationManager.GPS_PROVIDER)
        }
        return providers.mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } }
            .maxByOrNull { it.time }
    }

    /** [btCount] = -1 om antalet inte går att veta (t.ex. skärmen av). */
    fun record(ctx: Context, bt: List<BtDevice>, btCount: Int, wifi: List<WifiAp>, cells: Int, loc: Location?) {
        val now = System.currentTimeMillis()
        val fresh = loc?.takeIf { now - it.time < 5 * 60_000L }
        val db = Db.get(ctx)
        db.insertSightings(bt.filter { it.tracker }, fresh)
        db.upsertWifi(wifi)
        db.insertSnapshot(Snap(now, wifi.size, btCount, cells, DnsLog.entries.value.count { now - it.time < 60_000 }))
        TrackerAnalyzer.checkAndNotify(ctx)
    }
}
