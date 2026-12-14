package se.radiosyn.guard

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.os.PowerManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import se.radiosyn.scan.BluetoothScanner
import se.radiosyn.scan.BtDevice
import se.radiosyn.scan.WifiScanner
import java.util.concurrent.ConcurrentHashMap

/**
 * Spårarvakten: körs i bakgrunden, lyssnar efter spårare i korta stötar var tredje minut
 * och sparar var de setts, så att den kan larma om en okänd spårare följer med dig.
 */
class GuardService : Service() {
    companion object {
        val running = MutableStateFlow(false)
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, GuardService::class.java))
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, GuardService::class.java))

        private fun uuid(s: Int) = ParcelUuid.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(s))

        /** Filter som släpper igenom spårare även när skärmen är avstängd. */
        val trackerFilters: List<ScanFilter> = listOf(
            ScanFilter.Builder().setManufacturerData(0x004C, byteArrayOf(0x12), byteArrayOf(0xFF.toByte())).build(),
            ScanFilter.Builder().setServiceUuid(uuid(0xFEED)).build(),
            ScanFilter.Builder().setServiceUuid(uuid(0xFEEC)).build(),
            ScanFilter.Builder().setServiceUuid(uuid(0xFD5A)).build(),
            ScanFilter.Builder().setServiceData(uuid(0xFEAA), byteArrayOf()).build(),
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var loc: Location? = null

    private val locListener = object : LocationListener {
        override fun onLocationChanged(location: Location) { loc = location }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        try { begin() } catch (_: Exception) { stopSelf(); START_NOT_STICKY }

    private fun begin(): Int {
        Notif.channels(this)
        val n = Notif.ongoing(this)
        val started = try {
            startForeground(Notif.ID_GUARD, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            true
        } catch (_: Exception) {
            // Utan platsbehörighet: kör ändå, men utan positioner.
            try { startForeground(Notif.ID_GUARD, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE); true }
            catch (_: Exception) { false }
        }
        if (!started) { stopSelf(); return START_NOT_STICKY }
        if (job == null) {
            running.value = true
            startLocation()
            job = scope.launch { while (isActive) { runCatching { cycle() }; delay(180_000) } }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        job?.cancel(); job = null
        scope.cancel()
        runCatching { getSystemService(LocationManager::class.java).removeUpdates(locListener) }
        running.value = false
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        val lm = getSystemService(LocationManager::class.java) ?: return
        val provider = when {
            Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> LocationManager.GPS_PROVIDER
        }
        try { lm.requestLocationUpdates(provider, 60_000L, 50f, locListener, Looper.getMainLooper()) } catch (_: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private suspend fun cycle() {
        val (trackers, all, screenOn) = bleBurst()
        val wifi = try {
            getSystemService(WifiManager::class.java)?.scanResults.orEmpty()
        } catch (_: SecurityException) { emptyList() }
        val nowUs = android.os.SystemClock.elapsedRealtime() * 1000
        val aps = wifi.filter { nowUs - it.timestamp < 10 * 60_000_000L }.map { r ->
            @Suppress("DEPRECATION")
            val ssid = (r.SSID ?: "").removeSurrounding("\"")
            WifiScanner.fromResult(r, ssid)
        }
        val cells = try { getSystemService(TelephonyManager::class.java)?.allCellInfo?.size ?: 0 } catch (_: Exception) { 0 }
        val here = loc ?: Recorder.lastLocation(this)
        withContext(Dispatchers.IO) {
            Recorder.record(this@GuardService, (trackers + all).distinctBy { it.address }, if (screenOn) all.size else -1, aps, cells, here)
        }
    }

    /** Lyssnar i 12 sekunder. Returnerar (spårare, alla enheter, skärmen på). */
    @SuppressLint("MissingPermission")
    private suspend fun bleBurst(): Triple<List<BtDevice>, List<BtDevice>, Boolean> {
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: false
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
            ?: return Triple(emptyList(), emptyList(), screenOn)
        val tr = ConcurrentHashMap<String, BtDevice>()
        val all = ConcurrentHashMap<String, BtDevice>()
        fun cb(m: ConcurrentHashMap<String, BtDevice>) = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                runCatching {
                    val a = result.device.address ?: return
                    m[a] = BluetoothScanner.fromScan(result, m[a])
                }
            }
        }
        val trCb = cb(tr); val allCb = cb(all)
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(trackerFilters, settings, trCb)
            if (screenOn) scanner.startScan(null, settings, allCb)
        } catch (_: SecurityException) { return Triple(emptyList(), emptyList(), screenOn) }
        delay(12_000)
        runCatching { scanner.stopScan(trCb) }
        runCatching { scanner.stopScan(allCb) }
        return Triple(tr.values.filter { it.tracker }, all.values.toList(), screenOn)
    }
}
