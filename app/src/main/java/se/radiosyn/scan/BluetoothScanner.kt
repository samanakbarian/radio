package se.radiosyn.scan

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import se.radiosyn.Hub
import se.radiosyn.data.SignalHistory
import se.radiosyn.scan.BleClassifier.hex
import se.radiosyn.Scanner
import se.radiosyn.estDistance
import java.util.concurrent.ConcurrentHashMap

data class BtDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val classic: Boolean,
    val maker: String?,
    val kind: String,
    val emoji: String,
    val txPower: Int?,
    val connectable: Boolean,
    val firstSeen: Long,
    val lastSeen: Long,
    val packets: Int,
    val tracker: Boolean = false,
    val separated: Boolean = false,
    val mfr: List<String> = emptyList(),
    val services: List<String> = emptyList(),
    val raw: String? = null,
) {
    val distance get() = estDistance(rssi, txPower?.let { it - 41 } ?: -59)
}

class BluetoothScanner : Scanner {
    val devices = MutableStateFlow<List<BtDevice>>(emptyList())
    val status = MutableStateFlow("Startar…")

    private val map = ConcurrentHashMap<String, BtDevice>()
    private var adapter: BluetoothAdapter? = null
    private var ctx: Context? = null
    private val jobs = mutableListOf<Job>()

    private val cb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) { runCatching { onBle(result) } }
        override fun onBatchScanResults(results: MutableList<ScanResult>) { results.forEach { runCatching { onBle(it) } } }
        override fun onScanFailed(errorCode: Int) {
            status.value = "Bluetooth-sökningen misslyckades (kod $errorCode)"
        }
    }

    private val classicReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == BluetoothDevice.ACTION_FOUND) runCatching { onClassic(i) }
        }
    }

    @SuppressLint("MissingPermission")
    override fun start(ctx: Context) {
        this.ctx = ctx
        val a = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        adapter = a
        if (a == null) { status.value = "Telefonen saknar Bluetooth"; return }
        if (!a.isEnabled) { status.value = "Bluetooth är avstängt – slå på det för att se enheter"; return }
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            a.bluetoothLeScanner?.startScan(null, settings, cb)
            status.value = "Lyssnar på Bluetooth…"
        } catch (e: SecurityException) {
            status.value = "Saknar behörighet för enheter i närheten"
        }
        ContextCompat.registerReceiver(
            ctx, classicReceiver, IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED
        )
        jobs += Hub.scope.launch {
            while (isActive) {
                try { if (a.isEnabled && !a.isDiscovering) a.startDiscovery() } catch (_: SecurityException) {}
                delay(25_000)
            }
        }
        jobs += Hub.scope.launch {
            while (isActive) { publish(); delay(1000) }
        }
    }

    @SuppressLint("MissingPermission")
    override fun stop() {
        jobs.forEach { it.cancel() }; jobs.clear()
        try { adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) {}
        try { adapter?.cancelDiscovery() } catch (_: Exception) {}
        runCatching { ctx?.unregisterReceiver(classicReceiver) }
    }

    private fun publish() {
        val now = System.currentTimeMillis()
        map.entries.removeIf { (_, d) -> now - d.lastSeen > if (d.classic) 90_000 else 40_000 }
        devices.value = map.values.sortedByDescending { it.rssi }
        devices.value.forEach { if (now - it.lastSeen < 1500) SignalHistory.add("b:" + it.address, it.rssi.toFloat()) }
        if (map.isNotEmpty()) status.value = "${map.size} enheter hörs just nu"
    }

    companion object {
        @SuppressLint("MissingPermission")
        fun safeName(d: BluetoothDevice): String? = try { d.name } catch (_: SecurityException) { null }

        /** Gör om ett BLE-svar till en enhet; [prev] används för att jämna ut signalstyrkan. */
        fun fromScan(r: ScanResult, prev: BtDevice?): BtDevice {
            val rec = r.scanRecord
            val name = rec?.deviceName ?: safeName(r.device)
            val info = BleClassifier.classify(rec, name)
            val now = System.currentTimeMillis()
            return BtDevice(
                address = r.device.address,
                name = name ?: prev?.name,
                rssi = prev?.let { (it.rssi * 0.6 + r.rssi * 0.4).toInt() } ?: r.rssi,
                classic = false,
                maker = info.maker,
                kind = info.kind,
                emoji = info.emoji,
                txPower = rec?.txPowerLevel?.takeIf { it in -100..20 },
                connectable = r.isConnectable,
                firstSeen = prev?.firstSeen ?: now,
                lastSeen = now,
                packets = (prev?.packets ?: 0) + 1,
                tracker = info.tracker,
                separated = info.separated,
                mfr = BleClassifier.describeMfr(rec),
                services = BleClassifier.describeServices(rec),
                raw = rec?.bytes?.let { b -> b.copyOf(b.indexOfLast { it != 0.toByte() } + 1).hex() },
            )
        }
    }

    private fun onBle(r: ScanResult) {
        val addr = r.device.address ?: return
        val prev = map[addr]
        if (prev?.classic == true) {
            map[addr] = prev.copy(rssi = r.rssi, lastSeen = System.currentTimeMillis(), packets = prev.packets + 1); return
        }
        map[addr] = fromScan(r, prev)
    }

    private fun onClassic(i: Intent) {
        val dev: BluetoothDevice = (if (Build.VERSION.SDK_INT >= 33)
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)) ?: return
        val cls: BluetoothClass? = if (Build.VERSION.SDK_INT >= 33)
            i.getParcelableExtra(BluetoothDevice.EXTRA_CLASS, BluetoothClass::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_CLASS)
        val rssi = i.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
        val name = i.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: safeName(dev)
        val (kind, emoji) = when (cls?.majorDeviceClass) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> "Ljud/video (hörlurar, högtalare, bil)" to "🎧"
            BluetoothClass.Device.Major.PHONE -> "Telefon" to "📱"
            BluetoothClass.Device.Major.COMPUTER -> "Dator" to "💻"
            BluetoothClass.Device.Major.WEARABLE -> "Bärbar pryl" to "⌚"
            BluetoothClass.Device.Major.PERIPHERAL -> "Tangentbord/mus/handkontroll" to "⌨️"
            BluetoothClass.Device.Major.IMAGING -> "Skrivare/kamera" to "🖨️"
            BluetoothClass.Device.Major.HEALTH -> "Hälsoutrustning" to "🩺"
            BluetoothClass.Device.Major.TOY -> "Leksak" to "🧸"
            BluetoothClass.Device.Major.NETWORKING -> "Nätverksutrustning" to "🌐"
            else -> "Klassisk Bluetooth-enhet" to "🔵"
        }
        val now = System.currentTimeMillis()
        val prev = map[dev.address]
        map[dev.address] = BtDevice(
            address = dev.address, name = name ?: prev?.name,
            rssi = if (rssi == Short.MIN_VALUE.toInt()) prev?.rssi ?: -90 else rssi,
            classic = true, maker = prev?.maker, kind = kind, emoji = emoji, txPower = null,
            connectable = true, firstSeen = prev?.firstSeen ?: now, lastSeen = now,
            packets = (prev?.packets ?: 0) + 1,
        )
    }
}
