package se.radiosyn.guard

import android.content.Context
import android.location.Location
import se.radiosyn.data.Db
import se.radiosyn.data.Prefs
import se.radiosyn.data.Sighting

data class TrackerGroup(
    val addr: String,
    val kind: String,
    val maker: String?,
    val separated: Boolean,
    val first: Long,
    val last: Long,
    val sightings: Int,
    val places: Int,
    val points: List<Pair<Double, Double>>,
    val lastRssi: Int,
    val suspicious: Boolean,
    val reason: String,
)

/**
 * Bedömer om en spårare verkar följa med dig: samma spårare sedd på flera platser
 * (minst 300 m isär) under en längre tid. Spårare du markerat som dina ignoreras.
 */
object TrackerAnalyzer {
    private const val WINDOW = 3 * 3600_000L
    private const val MIN = 60_000L

    private fun places(pts: List<Pair<Double, Double>>): Int {
        val centers = mutableListOf<Pair<Double, Double>>()
        val out = FloatArray(1)
        for (p in pts) {
            val far = centers.all { c ->
                Location.distanceBetween(c.first, c.second, p.first, p.second, out); out[0] > 300f
            }
            if (far) centers += p
        }
        return centers.size
    }

    fun analyze(ctx: Context, now: Long = System.currentTimeMillis()): List<TrackerGroup> {
        val db = Db.get(ctx)
        val ignored = db.ignored()
        return db.trackerSightings(now - WINDOW).groupBy { it.addr }
            .filterKeys { it !in ignored }
            .map { (addr, l) -> group(addr, l) }
            .sortedWith(compareByDescending<TrackerGroup> { it.suspicious }.thenByDescending { it.last })
    }

    private fun group(addr: String, l: List<Sighting>): TrackerGroup {
        val pts = l.mapNotNull { s -> if (s.lat != null && s.lon != null) s.lat to s.lon else null }
        val places = places(pts)
        val span = l.last().t - l.first().t
        val sep = l.any { it.separated }
        val reason = when {
            places >= 3 && span >= 15 * MIN -> "Sedd på $places olika platser under ${span / MIN} minuter"
            sep && places >= 2 && span >= 30 * MIN -> "Borta från sin ägare och sedd på $places platser under ${span / MIN} minuter"
            sep && span >= 60 * MIN && l.size >= 8 -> "Borta från sin ägare och nära dig i ${span / MIN} minuter"
            else -> ""
        }
        val last = l.last()
        return TrackerGroup(
            addr, last.kind, last.maker, sep, l.first().t, last.t, l.size, places, pts, last.rssi,
            reason.isNotEmpty(), reason
        )
    }

    /** Analyserar och skickar en notis för varje ny misstänkt spårare (max en gång per 6 h och spårare). */
    fun checkAndNotify(ctx: Context) {
        val now = System.currentTimeMillis()
        for (g in analyze(ctx, now).filter { it.suspicious }) {
            if (now - Prefs.notifiedAt(ctx, g.addr) < 6 * 3600_000L) continue
            Prefs.setNotified(ctx, g.addr, now)
            Notif.alert(ctx, g)
        }
    }
}
