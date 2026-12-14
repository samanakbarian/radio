package se.radiosyn.scan

import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import se.radiosyn.Scanner
import se.radiosyn.data.SignalHistory

data class Satellite(
    val system: String,
    val flag: String,
    val svid: Int,
    val azimuth: Float,
    val elevation: Float,
    val cn0: Float,
    val used: Boolean,
    val freqMhz: Int?,
    val ephemeris: Boolean = false,
    val almanac: Boolean = false,
) {
    val key get() = "$system|$svid|${freqMhz ?: 0}"
}

class GnssScanner : Scanner {
    val sats = MutableStateFlow<List<Satellite>>(emptyList())
    val fix = MutableStateFlow<Location?>(null)
    val status = MutableStateFlow("Startar…")
    private var lm: LocationManager? = null

    private val cb = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(s: GnssStatus) {
            sats.value = (0 until s.satelliteCount).map { i ->
                val (name, flag) = system(s.getConstellationType(i))
                Satellite(
                    name, flag, s.getSvid(i), s.getAzimuthDegrees(i), s.getElevationDegrees(i),
                    s.getCn0DbHz(i), s.usedInFix(i),
                    if (s.hasCarrierFrequencyHz(i)) (s.getCarrierFrequencyHz(i) / 1e6).toInt() else null,
                    s.hasEphemerisData(i), s.hasAlmanacData(i),
                )
            }
            sats.value.forEach { SignalHistory.add("s:" + it.key, it.cn0, 2_000) }
            val used = sats.value.count { it.used }
            status.value = "${s.satelliteCount} satelliter hörs, $used används för din position"
        }
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) { fix.value = location }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) { status.value = "Platstjänster är avstängda" }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    override fun start(ctx: Context) {
        val m = ctx.getSystemService(LocationManager::class.java) ?: return
        lm = m
        try {
            m.registerGnssStatusCallback(cb, Handler(Looper.getMainLooper()))
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, listener, Looper.getMainLooper())
            status.value = "Söker satelliter… (gå gärna nära ett fönster eller ut)"
        } catch (_: SecurityException) {
            status.value = "Saknar platsbehörighet"
        } catch (_: IllegalArgumentException) {
            status.value = "Telefonen saknar satellitmottagare"
        }
    }

    override fun stop() {
        lm?.let {
            runCatching { it.unregisterGnssStatusCallback(cb) }
            runCatching { it.removeUpdates(listener) }
        }
    }

    companion object {
        fun system(t: Int) = when (t) {
            GnssStatus.CONSTELLATION_GPS -> "GPS (USA)" to "🇺🇸"
            GnssStatus.CONSTELLATION_GLONASS -> "GLONASS (Ryssland)" to "🇷🇺"
            GnssStatus.CONSTELLATION_GALILEO -> "Galileo (EU)" to "🇪🇺"
            GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou (Kina)" to "🇨🇳"
            GnssStatus.CONSTELLATION_QZSS -> "QZSS (Japan)" to "🇯🇵"
            GnssStatus.CONSTELLATION_IRNSS -> "NavIC (Indien)" to "🇮🇳"
            GnssStatus.CONSTELLATION_SBAS -> "SBAS (korrigering)" to "📡"
            else -> "Okänt" to "❔"
        }
    }
}
