package se.radiosyn.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Location
import se.radiosyn.scan.BtDevice
import se.radiosyn.scan.WifiAp

data class Sighting(
    val t: Long, val addr: String, val kind: String, val maker: String?, val name: String?,
    val rssi: Int, val lat: Double?, val lon: Double?, val separated: Boolean,
)

data class Snap(val t: Long, val wifi: Int, val bt: Int, val cells: Int, val dns: Int)

data class DnsStats(
    val total: Int, val trackers: Int, val blocked: Int,
    val byCompany: List<Pair<String, Int>>,
    val byApp: List<Triple<String, Int, Int>>, // app, alla uppslag, till spårare
)

data class WifiSeen(val ssid: String, val bssid: String, val maxRssi: Int, val security: String?, val days: Int, val firstSeen: Long)

data class DayStat(
    val day: String, val avgBt: Double?, val maxBt: Int?, val avgWifi: Double?,
    val dns: Int, val trackers: Int, val blocked: Int,
)

data class DomainStats(
    val count: Int, val first: Long?, val last: Long?, val blocked: Int,
    val apps: List<Pair<String, Int>>, val hours: IntArray, val times: List<Long>,
)

data class AppDomain(val domain: String, val count: Int, val company: String?, val blocked: Int)

data class AppStats(val total: Int, val trackers: Int, val blocked: Int, val domains: List<AppDomain>, val hours: IntArray)

/** Lokal databas. Allt stannar i telefonen och rensas efter 30 dagar. */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "radiosyn.db", null, 1) {

    init { setWriteAheadLoggingEnabled(true) }

    companion object {
        const val DAY = 86_400_000L
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(ctx.applicationContext).also { inst = it; runCatching { it.prune() } }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        listOf(
            "CREATE TABLE sighting(t INTEGER, addr TEXT, kind TEXT, maker TEXT, name TEXT, rssi INTEGER, lat REAL, lon REAL, separated INTEGER)",
            "CREATE INDEX sighting_t ON sighting(t)",
            "CREATE TABLE wifi(bssid TEXT PRIMARY KEY, ssid TEXT, first_seen INTEGER, last_seen INTEGER, days INTEGER, last_day INTEGER, max_rssi INTEGER, security TEXT)",
            "CREATE TABLE dns(t INTEGER, app TEXT, domain TEXT, company TEXT, blocked INTEGER)",
            "CREATE INDEX dns_t ON dns(t)",
            "CREATE TABLE snapshot(t INTEGER, wifi INTEGER, bt INTEGER, cells INTEGER, dns INTEGER)",
            "CREATE INDEX snapshot_t ON snapshot(t)",
            "CREATE TABLE ignored(addr TEXT PRIMARY KEY, label TEXT, t INTEGER)",
            "CREATE TABLE allowed(domain TEXT PRIMARY KEY)",
        ).forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun prune() {
        val cut = arrayOf((System.currentTimeMillis() - 30 * DAY).toString())
        writableDatabase.run {
            delete("sighting", "t<?", cut); delete("dns", "t<?", cut)
            delete("snapshot", "t<?", cut); delete("wifi", "last_seen<?", cut)
        }
    }

    fun clearHistory() = writableDatabase.run {
        listOf("sighting", "dns", "snapshot", "wifi").forEach { delete(it, null, null) }
    }

    // ---------- skriva ----------

    fun insertSightings(devs: List<BtDevice>, loc: Location?) {
        if (devs.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (d in devs) db.insert("sighting", null, ContentValues().apply {
                put("t", d.lastSeen); put("addr", d.address); put("kind", d.kind); put("maker", d.maker)
                put("name", d.name); put("rssi", d.rssi); put("separated", if (d.separated) 1 else 0)
                if (loc != null) { put("lat", loc.latitude); put("lon", loc.longitude) }
            })
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun localDay(t: Long) = (t + java.util.TimeZone.getDefault().getOffset(t)) / DAY

    fun upsertWifi(aps: List<WifiAp>) {
        if (aps.isEmpty()) return
        val now = System.currentTimeMillis(); val day = localDay(now)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val upd = db.compileStatement(
                "UPDATE wifi SET ssid=?, last_seen=?, max_rssi=MAX(max_rssi,?), security=?, " +
                    "days=days+(CASE WHEN last_day<>? THEN 1 ELSE 0 END), last_day=? WHERE bssid=?"
            )
            for (a in aps) {
                upd.clearBindings()
                upd.bindString(1, a.ssid); upd.bindLong(2, now); upd.bindLong(3, a.rssi.toLong())
                upd.bindString(4, a.security); upd.bindLong(5, day); upd.bindLong(6, day); upd.bindString(7, a.bssid)
                if (upd.executeUpdateDelete() == 0) db.insert("wifi", null, ContentValues().apply {
                    put("bssid", a.bssid); put("ssid", a.ssid); put("first_seen", now); put("last_seen", now)
                    put("days", 1); put("last_day", day); put("max_rssi", a.rssi); put("security", a.security)
                })
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun insertDns(t: Long, app: String, domain: String, company: String?, blocked: Boolean) {
        writableDatabase.insert("dns", null, ContentValues().apply {
            put("t", t); put("app", app); put("domain", domain); put("company", company); put("blocked", if (blocked) 1 else 0)
        })
    }

    fun insertSnapshot(s: Snap) {
        writableDatabase.insert("snapshot", null, ContentValues().apply {
            put("t", s.t); put("wifi", s.wifi); put("bt", s.bt); put("cells", s.cells); put("dns", s.dns)
        })
    }

    fun ignore(addr: String, label: String) {
        writableDatabase.insertWithOnConflict("ignored", null, ContentValues().apply {
            put("addr", addr); put("label", label); put("t", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun unignore(addr: String) = writableDatabase.delete("ignored", "addr=?", arrayOf(addr))

    fun setAllowed(domain: String, allow: Boolean) {
        if (allow) writableDatabase.insertWithOnConflict("allowed", null, ContentValues().apply { put("domain", domain) }, SQLiteDatabase.CONFLICT_IGNORE)
        else writableDatabase.delete("allowed", "domain=?", arrayOf(domain))
        Blocklist.allowed = allowed()
    }

    // ---------- läsa ----------

    private inline fun <T> query(sql: String, vararg args: Any, row: (android.database.Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { c ->
            buildList { while (c.moveToNext()) add(row(c)) }
        }

    fun ignored(): Map<String, String> = query("SELECT addr, label FROM ignored") { it.getString(0) to it.getString(1) }.toMap()

    fun allowed(): Set<String> = query("SELECT domain FROM allowed") { it.getString(0) }.toSet()

    fun trackerSightings(since: Long): List<Sighting> =
        query("SELECT t, addr, kind, maker, name, rssi, lat, lon, separated FROM sighting WHERE t>=? ORDER BY t", since) { c ->
            Sighting(
                c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getInt(5),
                if (c.isNull(6)) null else c.getDouble(6), if (c.isNull(7)) null else c.getDouble(7), c.getInt(8) == 1
            )
        }

    fun snapshots(since: Long): List<Snap> =
        query("SELECT t, wifi, bt, cells, dns FROM snapshot WHERE t>=? ORDER BY t", since) { c ->
            Snap(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4))
        }

    fun dnsStats(since: Long): DnsStats {
        val (total, tr, bl) = query(
            "SELECT COUNT(*), IFNULL(SUM(company IS NOT NULL),0), IFNULL(SUM(blocked),0) FROM dns WHERE t>=?", since
        ) { Triple(it.getInt(0), it.getInt(1), it.getInt(2)) }.first()
        val comp = query(
            "SELECT company, COUNT(*) c FROM dns WHERE t>=? AND company IS NOT NULL GROUP BY company ORDER BY c DESC LIMIT 12", since
        ) { it.getString(0) to it.getInt(1) }
        val apps = query(
            "SELECT app, COUNT(*) n, IFNULL(SUM(company IS NOT NULL),0) s FROM dns WHERE t>=? GROUP BY app ORDER BY s DESC, n DESC LIMIT 12", since
        ) { Triple(it.getString(0), it.getInt(1), it.getInt(2)) }
        return DnsStats(total, tr, bl, comp, apps)
    }

    private fun wifiRow(c: android.database.Cursor) =
        WifiSeen(c.getString(0), c.getString(1), c.getInt(2), c.getString(3), c.getInt(4), c.getLong(5))

    fun wifiNew(since: Long) = query(
        "SELECT ssid, bssid, max_rssi, security, days, first_seen FROM wifi WHERE first_seen>=? ORDER BY max_rssi DESC LIMIT 25", since
    ) { wifiRow(it) }

    fun wifiRegular(now: Long) = query(
        "SELECT ssid, bssid, max_rssi, security, days, first_seen FROM wifi WHERE days>=3 AND last_seen>=? ORDER BY days DESC, max_rssi DESC LIMIT 25",
        now - DAY
    ) { wifiRow(it) }

    fun wifiTotal(): Int = query("SELECT COUNT(*) FROM wifi") { it.getInt(0) }.first()

    private val hourExpr = "CAST(strftime('%H', t/1000, 'unixepoch', 'localtime') AS INTEGER)"

    private fun hours(where: String, vararg args: Any): IntArray {
        val h = IntArray(24)
        query("SELECT $hourExpr hh, COUNT(*) FROM dns WHERE $where GROUP BY hh", *args) { it.getInt(0) to it.getInt(1) }
            .forEach { (hh, n) -> if (hh in 0..23) h[hh] = n }
        return h
    }

    fun domainStats(domain: String, since: Long): DomainStats {
        val (n, first, last, bl) = query(
            "SELECT COUNT(*), MIN(t), MAX(t), IFNULL(SUM(blocked),0) FROM dns WHERE domain=? AND t>=?", domain, since
        ) { c -> listOf(c.getLong(0), if (c.isNull(1)) -1 else c.getLong(1), if (c.isNull(2)) -1 else c.getLong(2), c.getLong(3)) }.first()
        val apps = query("SELECT app, COUNT(*) c FROM dns WHERE domain=? AND t>=? GROUP BY app ORDER BY c DESC", domain, since) {
            it.getString(0) to it.getInt(1)
        }
        val times = query("SELECT t FROM dns WHERE domain=? AND t>=? ORDER BY t DESC LIMIT 300", domain, System.currentTimeMillis() - DAY) { it.getLong(0) }
        return DomainStats(n.toInt(), first.takeIf { it > 0 }, last.takeIf { it > 0 }, bl.toInt(), apps,
            hours("domain=? AND t>=?", domain, since), times.reversed())
    }

    fun appStats(app: String, since: Long): AppStats {
        val (n, tr, bl) = query(
            "SELECT COUNT(*), IFNULL(SUM(company IS NOT NULL),0), IFNULL(SUM(blocked),0) FROM dns WHERE app=? AND t>=?", app, since
        ) { Triple(it.getInt(0), it.getInt(1), it.getInt(2)) }.first()
        val domains = query(
            "SELECT domain, COUNT(*) c, MAX(company), IFNULL(SUM(blocked),0) FROM dns WHERE app=? AND t>=? GROUP BY domain ORDER BY c DESC LIMIT 60", app, since
        ) { AppDomain(it.getString(0), it.getInt(1), it.getString(2), it.getInt(3)) }
        return AppStats(n, tr, bl, domains, hours("app=? AND t>=?", app, since))
    }

    fun wifiInfo(bssid: String): WifiSeen? = query(
        "SELECT ssid, bssid, max_rssi, security, days, first_seen FROM wifi WHERE bssid=?", bssid
    ) { wifiRow(it) }.firstOrNull()

    fun daily(since: Long): List<DayStat> {
        val dayExpr = "strftime('%Y-%m-%d', t/1000, 'unixepoch', 'localtime')"
        val snaps = query(
            "SELECT $dayExpr d, AVG(CASE WHEN bt>=0 THEN bt END), MAX(bt), AVG(wifi) FROM snapshot WHERE t>=? GROUP BY d", since
        ) { c -> c.getString(0) to Triple(if (c.isNull(1)) null else c.getDouble(1), if (c.isNull(2) || c.getInt(2) < 0) null else c.getInt(2), if (c.isNull(3)) null else c.getDouble(3)) }.toMap()
        val dns = query(
            "SELECT $dayExpr d, COUNT(*), IFNULL(SUM(company IS NOT NULL),0), IFNULL(SUM(blocked),0) FROM dns WHERE t>=? GROUP BY d", since
        ) { c -> c.getString(0) to Triple(c.getInt(1), c.getInt(2), c.getInt(3)) }.toMap()
        return (snaps.keys + dns.keys).sortedDescending().map { d ->
            val s = snaps[d]; val n = dns[d]
            DayStat(d, s?.first, s?.second, s?.third, n?.first ?: 0, n?.second ?: 0, n?.third ?: 0)
        }
    }
}
