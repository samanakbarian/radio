package se.radiosyn.scan

import android.content.Context
import android.os.Build
import android.telephony.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import se.radiosyn.Hub
import se.radiosyn.data.SignalHistory
import se.radiosyn.Scanner
import se.radiosyn.ok

data class CellTower(
    val tech: String,
    val registered: Boolean,
    val operator: String?,
    val ident: String,
    val band: String?,
    val dbm: Int?,
    val level: Int,
    val details: List<String>,
    val distanceM: Int?,
    val freqMhz: Int? = null,
    val dup: Int = 0,
) {
    /** Unik nyckel; grannmaster utan cell-id kan annars se likadana ut. */
    val key get() = "$tech|$ident|$band|$registered" + if (dup > 0) "#$dup" else ""
}

class CellScanner : Scanner {
    val cells = MutableStateFlow<List<CellTower>>(emptyList())
    val status = MutableStateFlow("Startar…")
    val network = MutableStateFlow("")

    private var tm: TelephonyManager? = null
    private var ctx: Context? = null
    private var job: Job? = null

    override fun start(ctx: Context) {
        this.ctx = ctx
        tm = ctx.getSystemService(TelephonyManager::class.java)
        if (tm == null) { status.value = "Telefonen saknar mobilnät"; return }
        job = Hub.scope.launch { while (isActive) { refresh(); delay(5000) } }
    }

    override fun stop() { job?.cancel() }

    private fun refresh() {
        val t = tm ?: return
        val c = ctx ?: return
        val type = try { netType(t.dataNetworkType) } catch (_: SecurityException) { "" }
        network.value = listOf(t.networkOperatorName, type).filter { it.isNotBlank() }.joinToString(" · ")
        try {
            t.requestCellInfoUpdate(ContextCompat.getMainExecutor(c), object : TelephonyManager.CellInfoCallback() {
                override fun onCellInfo(cellInfo: MutableList<CellInfo>) = publish(cellInfo)
                override fun onError(errorCode: Int, detail: Throwable?) {
                    try { publish(t.allCellInfo ?: emptyList()) } catch (_: SecurityException) {}
                }
            })
        } catch (_: SecurityException) {
            status.value = "Saknar platsbehörighet – krävs av Android för mastinformation"
        }
    }

    private fun publish(list: List<CellInfo>) {
        val seen = HashMap<String, Int>()
        cells.value = list.mapNotNull { runCatching { convert(it) }.getOrNull() }
            .sortedWith(compareByDescending<CellTower> { it.registered }.thenByDescending { it.dbm ?: -200 })
            .map { c ->
                val n = seen.getOrDefault(c.key, 0); seen[c.key] = n + 1
                if (n > 0) c.copy(dup = n) else c
            }
        cells.value.forEach { c -> c.dbm?.let { SignalHistory.add("c:" + c.key, it.toFloat()) } }
        status.value = if (list.isEmpty()) "Ingen mastinformation (inget SIM eller flygplansläge?)"
        else "${list.size} master hörs"
    }

    private fun convert(ci: CellInfo): CellTower = when (ci) {
        is CellInfoLte -> {
            val id = ci.cellIdentity; val s = ci.cellSignalStrength
            val cid = id.ci.ok()
            val band = (if (Build.VERSION.SDK_INT >= 30) id.bands.firstOrNull()?.let { "B$it" } else null)
                ?: id.earfcn.ok()?.let { lteBand(it) }
            val d = buildList {
                cid?.let { add("Mast (eNB) ${it shr 8}, sektor ${it and 0xFF}") }
                id.pci.ok()?.let { add("PCI $it") }
                id.tac.ok()?.let { add("Område (TAC) $it") }
                id.earfcn.ok()?.let { add("EARFCN $it") }
                id.bandwidth.ok()?.let { add("Bandbredd ${it / 1000} MHz") }
                s.rsrp.ok()?.let { add("RSRP $it dBm") }
                s.rsrq.ok()?.let { add("RSRQ $it dB") }
                s.rssnr.ok()?.let { add("SNR $it dB") }
            }
            CellTower("4G LTE", ci.isRegistered, op(id.mccString, id.mncString, id.operatorAlphaShort),
                cid?.toString() ?: "PCI ${id.pci}", band, s.dbm.ok(), s.level, d,
                s.timingAdvance.ok()?.let { (it * 78.12).toInt() }, id.earfcn.ok()?.let { lteFreq(it) })
        }
        is CellInfoNr -> {
            val id = ci.cellIdentity as CellIdentityNr; val s = ci.cellSignalStrength as CellSignalStrengthNr
            val nci = id.nci.takeIf { it != Long.MAX_VALUE }
            val band = (if (Build.VERSION.SDK_INT >= 30) id.bands.firstOrNull()?.let { "n$it" } else null)
                ?: id.nrarfcn.ok()?.let { nrBand(it) }
            val d = buildList {
                nci?.let { add("Cell-ID (NCI) $it") }
                id.pci.ok()?.let { add("PCI $it") }
                id.tac.ok()?.let { add("Område (TAC) $it") }
                id.nrarfcn.ok()?.let { add("NR-ARFCN $it") }
                s.ssRsrp.ok()?.let { add("SS-RSRP $it dBm") }
                s.ssSinr.ok()?.let { add("SINR $it dB") }
            }
            CellTower("5G NR", ci.isRegistered, op(id.mccString, id.mncString, id.operatorAlphaShort?.toString()),
                nci?.toString() ?: "PCI ${id.pci}", band, s.dbm.ok(), s.level, d, null, id.nrarfcn.ok()?.let { nrFreq(it) })
        }
        is CellInfoWcdma -> {
            val id = ci.cellIdentity; val s = ci.cellSignalStrength
            val d = buildList {
                id.lac.ok()?.let { add("LAC $it") }
                id.psc.ok()?.let { add("PSC $it") }
                id.uarfcn.ok()?.let { add("UARFCN $it") }
            }
            CellTower("3G", ci.isRegistered, op(id.mccString, id.mncString, id.operatorAlphaShort?.toString()),
                id.cid.ok()?.toString() ?: "?", null, s.dbm.ok(), s.level, d, null)
        }
        is CellInfoGsm -> {
            val id = ci.cellIdentity; val s = ci.cellSignalStrength
            val d = buildList {
                id.lac.ok()?.let { add("LAC $it") }
                id.arfcn.ok()?.let { add("ARFCN $it") }
                id.bsic.ok()?.let { add("BSIC $it") }
            }
            CellTower("2G GSM", ci.isRegistered, op(id.mccString, id.mncString, id.operatorAlphaShort?.toString()),
                id.cid.ok()?.toString() ?: "?", null, s.dbm.ok(), s.level, d,
                s.timingAdvance.ok()?.let { it * 550 })
        }
        else -> CellTower("Annan", ci.isRegistered, null, "?", null, null, 0, emptyList(), null)
    }

    companion object {
        private val sweden = mapOf("01" to "Telia", "02" to "Tre", "07" to "Tele2", "08" to "Telenor", "24" to "Net4Mobility (Tele2/Telenor)")

        fun op(mcc: String?, mnc: String?, alpha: CharSequence?): String? {
            alpha?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
            if (mcc == "240") sweden[mnc]?.let { return it }
            return if (mcc != null && mnc != null) "$mcc-$mnc" else null
        }

        fun lteBand(e: Int) = when (e) {
            in 0..599 -> "B1 (2100 MHz)"
            in 1200..1949 -> "B3 (1800 MHz)"
            in 2750..3449 -> "B7 (2600 MHz)"
            in 3450..3799 -> "B8 (900 MHz)"
            in 6150..6449 -> "B20 (800 MHz)"
            in 9210..9659 -> "B28 (700 MHz)"
            in 37750..38249 -> "B38 (2600 MHz TDD)"
            else -> null
        }

        /** Nedlänksfrekvens i MHz ur EARFCN (3GPP 36.101). */
        fun lteFreq(e: Int): Int? {
            val t = listOf(
                Triple(0..599, 2110.0, 0), Triple(1200..1949, 1805.0, 1200), Triple(2750..3449, 2620.0, 2750),
                Triple(3450..3799, 925.0, 3450), Triple(6150..6449, 791.0, 6150), Triple(9210..9659, 758.0, 9210),
                Triple(37750..38249, 2570.0, 37750),
            ).firstOrNull { e in it.first } ?: return null
            return (t.second + 0.1 * (e - t.third)).toInt()
        }

        /** Frekvens i MHz ur NR-ARFCN (3GPP 38.104). */
        fun nrFreq(a: Int): Int = if (a < 600_000) (a * 0.005).toInt() else (3000 + (a - 600_000) * 0.015).toInt()

        fun nrBand(a: Int) = when (a) {
            in 620000..653333 -> "n78 (3,5 GHz)"
            in 151600..164200 -> "n28/n20 (700–800 MHz)"
            in 422000..434000 -> "n1 (2100 MHz)"
            in 361000..376000 -> "n3 (1800 MHz)"
            in 185000..192000 -> "n8 (900 MHz)"
            else -> null
        }

        fun netType(t: Int) = when (t) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G"
            TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
            TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
            TelephonyManager.NETWORK_TYPE_IWLAN -> "WiFi-samtal"
            else -> ""
        }
    }
}
