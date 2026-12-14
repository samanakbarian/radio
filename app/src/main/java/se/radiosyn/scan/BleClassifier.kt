package se.radiosyn.scan

import android.bluetooth.le.ScanRecord
import android.os.ParcelUuid

data class BleInfo(val maker: String?, val kind: String, val emoji: String, val tracker: Boolean = false, val separated: Boolean = false)

/** Gissar vad en Bluetooth LE-enhet är utifrån dess öppna annonsering. */
object BleClassifier {
    private val companies = mapOf(
        0x0002 to "Intel", 0x0006 to "Microsoft", 0x000A to "Qualcomm", 0x000D to "Texas Instruments",
        0x001D to "Qualcomm", 0x004C to "Apple", 0x0059 to "Nordic Semiconductor", 0x0075 to "Samsung",
        0x0087 to "Garmin", 0x009E to "Bose", 0x00C4 to "LG", 0x00E0 to "Google", 0x012D to "Sony",
        0x0157 to "Huami (Amazfit)", 0x0171 to "Amazon", 0x02E5 to "Espressif", 0x038F to "Xiaomi",
        0x0499 to "Ruuvi",
    )

    private val services = mapOf(
        0xFEAA to Triple("Eddystone-beacon", "📍", null),
        0xFD6F to Triple("Smittspårning (Exposure Notification)", "🦠", null),
        0xFE2C to Triple("Google Fast Pair (hörlurar m.m.)", "🎧", "Google"),
        0xFEED to Triple("Tile-spårare", "🏷️", "Tile"),
        0xFEEC to Triple("Tile-spårare", "🏷️", "Tile"),
        0xFD5A to Triple("Samsung SmartTag", "🏷️", "Samsung"),
        0xFE03 to Triple("Amazon-enhet (Echo m.m.)", "🔊", "Amazon"),
        0xFE9F to Triple("Google-enhet", "🔷", "Google"),
        0x180D to Triple("Pulsmätare", "❤️", null),
        0x1812 to Triple("Tangentbord/mus (HID)", "⌨️", null),
        0x181A to Triple("Miljösensor", "🌡️", null),
        0x1809 to Triple("Termometer", "🌡️", null),
        0x1816 to Triple("Cykelsensor", "🚲", null),
        0x1818 to Triple("Cykel-effektmätare", "🚲", null),
        0x1810 to Triple("Blodtrycksmätare", "🩺", null),
        0x181D to Triple("Våg", "⚖️", null),
    )

    fun ByteArray.hex(): String = joinToString(" ") { "%02X".format(it) }

    fun company(id: Int) = companies[id]

    fun describeMfr(rec: ScanRecord?): List<String> {
        val msd = rec?.manufacturerSpecificData ?: return emptyList()
        return (0 until msd.size()).map { i ->
            val id = msd.keyAt(i)
            "0x%04X %s: %s".format(id, companies[id]?.let { "($it)" } ?: "", (msd.valueAt(i) ?: ByteArray(0)).hex())
        }
    }

    private val serviceNames = mapOf(
        0x180A to "Enhetsinformation", 0x180F to "Batteri", 0x1800 to "Generic Access", 0x1801 to "Generic Attribute",
        0x1802 to "Larm (Immediate Alert)", 0x1803 to "Länkförlust", 0x1804 to "Sändareffekt", 0x1805 to "Klocka",
        0x184E to "LE Audio", 0x1844 to "Volymkontroll", 0xFE9F to "Google", 0xFEF3 to "Google", 0xFCF1 to "Google",
        0xFD44 to "Apple", 0xFE95 to "Xiaomi", 0xFEE7 to "Tencent", 0xFE07 to "Sonos",
    )

    fun describeServices(rec: ScanRecord?): List<String> {
        if (rec == null) return emptyList()
        val list = mutableListOf<String>()
        rec.serviceUuids?.forEach { u ->
            val short = shortUuid(u)
            val name = short?.let { services[it]?.first ?: serviceNames[it] }
            list += (short?.let { "0x%04X".format(it) } ?: u.toString()) + (name?.let { " – $it" } ?: "")
        }
        rec.serviceData?.forEach { (u, d) ->
            val short = shortUuid(u)
            list += "Data för " + (short?.let { "0x%04X".format(it) } ?: u.toString()) + ": " + (d ?: ByteArray(0)).hex()
        }
        return list
    }

    fun shortUuid(p: ParcelUuid): Int? {
        val s = p.uuid.toString()
        return if (s.startsWith("0000") && s.endsWith("-0000-1000-8000-00805f9b34fb"))
            s.substring(4, 8).toIntOrNull(16) else null
    }

    fun classify(rec: ScanRecord?, name: String?): BleInfo {
        var maker: String? = null
        var kind: String? = null
        var emoji = "🔹"
        var tracker = false
        var separated = false

        val msd = rec?.manufacturerSpecificData
        if (msd != null) for (i in 0 until msd.size()) {
            val id = msd.keyAt(i)
            val d = msd.valueAt(i) ?: ByteArray(0)
            if (maker == null) maker = companies[id] ?: "Tillverkare #%04X".format(id)
            when (id) {
                0x004C -> {
                    apple(d).let { kind = it.first; emoji = it.second }
                    if (d.isNotEmpty() && (d[0].toInt() and 0xFF) == 0x12) {
                        tracker = true
                        // Lång nyckel (25 byte) = skild från ägaren; kort = ägaren är nära.
                        separated = d.size >= 2 && (d[1].toInt() and 0xFF) >= 0x19
                        kind = if (separated) "AirTag / Hitta-pryl borta från sin ägare" else "AirTag / Hitta-pryl nära sin ägare"
                    }
                }
                0x0006 -> {
                    kind = if (d.isNotEmpty() && d[0].toInt() == 0x03) "Windows Swift Pair (vill paras ihop)"
                    else "Windows-dator / Microsoft-enhet"
                    emoji = "💻"
                }
            }
        }

        val uuids = buildList {
            rec?.serviceUuids?.forEach { add(shortUuid(it)) }
            rec?.serviceData?.keys?.forEach { add(shortUuid(it)) }
        }.filterNotNull()
        // Googles Hitta-nätverk (Find Hub): Eddystone-tjänstdata med ramtyp 0x40/0x41
        rec?.serviceData?.entries?.firstOrNull { shortUuid(it.key) == 0xFEAA }?.value?.let { sd ->
            val frame = sd.firstOrNull()?.toInt()?.and(0xFF)
            if (frame == 0x40 || frame == 0x41) {
                tracker = true; separated = frame == 0x41; emoji = "🏷️"
                kind = if (separated) "Google-spårare borta från sin ägare" else "Google-spårare (Hitta-nätverket)"
            }
        }
        for (u in uuids) {
            if (u == 0xFEED || u == 0xFEEC || u == 0xFD5A) tracker = true
            val s = services[u] ?: continue
            if (kind == null) { kind = s.first; emoji = s.second }
            if (maker == null) maker = s.third
        }

        if (kind == null && name != null) {
            val n = name.lowercase()
            val guess = when {
                listOf("buds", "airpods", "wh-", "wf-", "jbl", "beats", "headphone", "earbud", "soundcore").any { it in n } -> "Hörlurar/högtalare" to "🎧"
                listOf("watch", "band", "fitbit", "garmin", "amazfit", "mi smart").any { it in n } -> "Klocka/aktivitetsarmband" to "⌚"
                listOf("tv", "bravia", "chromecast", "roku").any { it in n } -> "TV / mediaspelare" to "📺"
                listOf("car", "volvo", "bmw", "tesla", "audi", "vw ").any { it in n } -> "Bil" to "🚗"
                listOf("keyboard", "mouse", "mx ").any { it in n } -> "Tangentbord/mus" to "⌨️"
                listOf("phone", "galaxy", "pixel", "iphone").any { it in n } -> "Telefon" to "📱"
                else -> null
            }
            if (guess != null) { kind = guess.first; emoji = guess.second }
        }
        return BleInfo(maker, kind ?: "Bluetooth LE-enhet", emoji, tracker, separated)
    }

    private fun apple(d: ByteArray): Pair<String, String> {
        if (d.isEmpty()) return "Apple-enhet" to "🍏"
        return when (d[0].toInt() and 0xFF) {
            0x02 -> "iBeacon" to "📍"
            0x05 -> "AirDrop" to "📤"
            0x07 -> "AirPods / Beats" to "🎧"
            0x09 -> "AirPlay-mottagare (Apple TV m.m.)" to "📺"
            0x0C -> "Handoff (iPhone/Mac används)" to "📱"
            0x0F -> "Apple Nearby Action" to "📱"
            0x10 -> "iPhone / iPad / Mac i närheten" to "📱"
            0x12 -> "Hitta-nätverket" to "🏷️"
            else -> "Apple-enhet" to "🍏"
        }
    }
}
