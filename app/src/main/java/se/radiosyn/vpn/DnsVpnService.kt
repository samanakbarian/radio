package se.radiosyn.vpn

import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import kotlinx.coroutines.flow.MutableStateFlow
import se.radiosyn.data.Blocklist
import se.radiosyn.data.Db
import se.radiosyn.data.Prefs
import se.radiosyn.scan.AppNames
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/**
 * Ett lokalt "VPN" som bara fångar DNS-uppslag (vilka adresser appar letar upp).
 * All annan trafik går som vanligt utanför. Uppslagen skickas vidare till samma
 * DNS-server som nätet redan använder; innehållet i krypterad trafik läses aldrig.
 */
class DnsVpnService : VpnService() {
    companion object {
        const val ACTION_STOP = "se.radiosyn.STOP"
        const val VPN_ADDR = "10.111.222.1"
        const val DNS_ADDR = "10.111.222.2"
        val running = MutableStateFlow(false)
        val upstreamInfo = MutableStateFlow("")
    }

    private var tun: ParcelFileDescriptor? = null
    private var thread: Thread? = null
    private val pool = Executors.newFixedThreadPool(8)
    private var cachedUpstream: InetAddress? = null
    private var cachedAt = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); stopSelf(); return START_NOT_STICKY }
        if (tun != null) return START_STICKY

        val b = Builder()
            .setSession("Radiosyn – DNS-insyn")
            .addAddress(VPN_ADDR, 32)
            .addDnsServer(DNS_ADDR)
            .addRoute(DNS_ADDR, 32)
            .allowFamily(OsConstants.AF_INET6)
            .setBlocking(true)
            .setMetered(false)
        try { b.addDisallowedApplication(packageName) } catch (_: PackageManager.NameNotFoundException) {}

        runCatching { Blocklist.allowed = Db.get(this).allowed() }
        val fd = try { b.establish() } catch (_: Exception) { null }
            ?: run { running.value = false; stopSelf(); return START_NOT_STICKY }
        tun = fd
        running.value = true
        thread = Thread({ loop(fd) }, "dns-vpn").also { it.start() }
        return START_STICKY
    }

    override fun onRevoke() { shutdown(); super.onRevoke() }
    override fun onDestroy() { shutdown(); pool.shutdownNow(); super.onDestroy() }

    private fun shutdown() {
        running.value = false
        thread?.interrupt(); thread = null
        runCatching { tun?.close() }; tun = null
    }

    /** DNS-servern som det vanliga nätet (WiFi/mobil) använder. */
    private fun upstream(): InetAddress {
        val now = System.currentTimeMillis()
        cachedUpstream?.let { if (now - cachedAt < 10_000) return it }
        val cm = getSystemService(ConnectivityManager::class.java)
        val servers = cm.activeNetwork?.let { cm.getLinkProperties(it)?.dnsServers }.orEmpty()
            .filter { it.hostAddress != DNS_ADDR }
        val pick = servers.firstOrNull { it is Inet4Address } ?: servers.firstOrNull()
            ?: InetAddress.getByName("9.9.9.9")
        cachedUpstream = pick; cachedAt = now
        upstreamInfo.value = if (servers.isEmpty()) "Quad9 (9.9.9.9), nätet angav ingen DNS" else "nätets egen DNS (${pick.hostAddress})"
        return pick
    }

    private fun loop(fd: ParcelFileDescriptor) {
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buf = ByteArray(32767)
        while (!Thread.currentThread().isInterrupted) {
            val n = try { input.read(buf) } catch (_: Exception) { break }
            if (n < 0) break
            if (n > 0) runCatching { handle(buf.copyOf(n), output) }
        }
        running.value = false
    }

    private fun handle(pkt: ByteArray, out: FileOutputStream) {
        if (pkt.size < 28 || (pkt[0].toInt() ushr 4) != 4) return
        val ihl = (pkt[0].toInt() and 0x0F) * 4
        if ((pkt[9].toInt() and 0xFF) != 17) return // bara UDP
        val total = minOf(Dns.u16(pkt, 2), pkt.size)
        val srcIp = pkt.copyOfRange(12, 16); val dstIp = pkt.copyOfRange(16, 20)
        val srcPort = Dns.u16(pkt, ihl); val dstPort = Dns.u16(pkt, ihl + 2)
        if (dstPort != 53) return
        val udpLen = Dns.u16(pkt, ihl + 4)
        val payload = pkt.copyOfRange(ihl + 8, minOf(ihl + udpLen, total))
        val q = Dns.question(payload)

        pool.execute { runCatching { forward(q, payload, srcIp, srcPort, dstIp, out) } }
    }

    private fun forward(q: Dns.Question?, payload: ByteArray, srcIp: ByteArray, srcPort: Int, dstIp: ByteArray, out: FileOutputStream) {
        run {
            val uid = try {
                getSystemService(ConnectivityManager::class.java).getConnectionOwnerUid(
                    OsConstants.IPPROTO_UDP,
                    InetSocketAddress(InetAddress.getByAddress(srcIp), srcPort),
                    InetSocketAddress(InetAddress.getByAddress(dstIp), 53),
                )
            } catch (_: Exception) { -1 }
            val app = AppNames.label(this, uid)
            val rule = q?.let { Blocklist.match(it.name) }
            val block = q != null && Prefs.blockOn(this) && Blocklist.shouldBlock(q.name) != null
            if (block) {
                // Svara själv "finns inte" – appen kommer aldrig fram till spårningstjänsten.
                runCatching {
                    val reply = udpPacket(dstIp, 53, srcIp, srcPort, nxdomain(payload))
                    synchronized(out) { out.write(reply) }
                }
                DnsLog.add(this, DnsEntry(System.currentTimeMillis(), uid, app, q!!.name, q.type, emptyList(), true, rule?.company, blocked = true))
                return
            }
            try {
                DatagramSocket().use { s ->
                    protect(s)
                    s.soTimeout = 5000
                    s.send(DatagramPacket(payload, payload.size, upstream(), 53))
                    val rb = ByteArray(4096)
                    val rp = DatagramPacket(rb, rb.size)
                    s.receive(rp)
                    val resp = rb.copyOf(rp.length)
                    val reply = udpPacket(dstIp, 53, srcIp, srcPort, resp)
                    synchronized(out) { out.write(reply) }
                    if (q != null) DnsLog.add(this,
                        DnsEntry(System.currentTimeMillis(), uid, app, q.name, q.type, Dns.answers(resp),
                            Dns.rcode(resp) == 0, rule?.company)
                    )
                }
            } catch (_: Exception) {
                if (q != null) DnsLog.add(this,
                    DnsEntry(System.currentTimeMillis(), uid, app, q.name, q.type, emptyList(), false, rule?.company)
                )
            }
        }
    }

    /** Ett DNS-svar med "domänen finns inte" (NXDOMAIN) för frågan [q]. */
    private fun nxdomain(q: ByteArray): ByteArray {
        val qEnd = (Dns.readName(q, 12).second + 4).coerceAtMost(q.size)
        val r = q.copyOf(qEnd)
        r[2] = (0x80 or (q[2].toInt() and 0x79)).toByte() // QR=1, behåll opcode + RD
        r[3] = 0x83.toByte()                               // RA=1, RCODE=3
        for (i in 6 until 12) r[i] = 0                     // inga svar/auktoriteter/extra
        return r
    }

    private fun udpPacket(src: ByteArray, sPort: Int, dst: ByteArray, dPort: Int, data: ByteArray): ByteArray {
        val total = 28 + data.size
        val p = ByteArray(total)
        fun put16(o: Int, v: Int) { p[o] = (v ushr 8).toByte(); p[o + 1] = v.toByte() }
        p[0] = 0x45
        put16(2, total)
        put16(6, 0x4000) // don't fragment
        p[8] = 64; p[9] = 17
        System.arraycopy(src, 0, p, 12, 4)
        System.arraycopy(dst, 0, p, 16, 4)
        put16(20, sPort); put16(22, dPort); put16(24, 8 + data.size) // UDP-checksumma 0 = ingen (tillåtet i IPv4)
        System.arraycopy(data, 0, p, 28, data.size)
        var sum = 0
        for (i in 0 until 20 step 2) sum += ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
        while (sum ushr 16 != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
        put16(10, sum.inv() and 0xFFFF)
        return p
    }
}
