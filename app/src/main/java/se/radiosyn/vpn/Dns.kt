package se.radiosyn.vpn

import java.net.InetAddress

/** Minimal DNS-tolkning: läser bara frågans namn och svarens adresser. */
object Dns {
    fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    /** Returnerar (namn, offset efter namnet). Hanterar komprimerade pekare. */
    fun readName(b: ByteArray, start: Int): Pair<String, Int> {
        val parts = mutableListOf<String>()
        var o = start
        var end = -1
        var jumps = 0
        while (o < b.size) {
            val len = b[o].toInt() and 0xFF
            when {
                len == 0 -> { o++; break }
                len and 0xC0 == 0xC0 -> {
                    if (o + 1 >= b.size || jumps++ > 20) break
                    if (end < 0) end = o + 2
                    o = ((len and 0x3F) shl 8) or (b[o + 1].toInt() and 0xFF)
                }
                else -> {
                    if (o + 1 + len > b.size) break
                    parts += String(b, o + 1, len, Charsets.US_ASCII)
                    o += 1 + len
                }
            }
        }
        return parts.joinToString(".") to (if (end >= 0) end else o)
    }

    fun typeName(t: Int) = when (t) {
        1 -> "A"; 28 -> "AAAA"; 5 -> "CNAME"; 65 -> "HTTPS"; 64 -> "SVCB"; 12 -> "PTR"
        16 -> "TXT"; 15 -> "MX"; 33 -> "SRV"; else -> "typ $t"
    }

    data class Question(val name: String, val type: String)

    fun question(p: ByteArray): Question? {
        if (p.size < 17 || u16(p, 4) < 1) return null
        val (name, o) = readName(p, 12)
        if (o + 2 > p.size) return null
        return Question(name.ifEmpty { "." }, typeName(u16(p, o)))
    }

    /** Adresser och alias i ett svar. */
    fun answers(p: ByteArray): List<String> {
        if (p.size < 12) return emptyList()
        val out = mutableListOf<String>()
        try {
            val qd = u16(p, 4); val an = u16(p, 6)
            var o = 12
            repeat(qd) { o = readName(p, o).second + 4 }
            repeat(an) {
                o = readName(p, o).second
                val type = u16(p, o); val rdLen = u16(p, o + 8)
                val rd = o + 10
                when {
                    type == 1 && rdLen == 4 -> out += InetAddress.getByAddress(p.copyOfRange(rd, rd + 4)).hostAddress ?: ""
                    type == 28 && rdLen == 16 -> out += InetAddress.getByAddress(p.copyOfRange(rd, rd + 16)).hostAddress ?: ""
                    type == 5 -> out += "→ " + readName(p, rd).first
                }
                o = rd + rdLen
            }
        } catch (_: Exception) {}
        return out
    }

    fun rcode(p: ByteArray) = if (p.size > 3) p[3].toInt() and 0x0F else -1
}
