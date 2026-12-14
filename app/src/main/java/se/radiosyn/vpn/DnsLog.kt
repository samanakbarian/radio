package se.radiosyn.vpn

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import se.radiosyn.data.Blocklist
import se.radiosyn.data.Db

data class DnsEntry(
    val time: Long,
    val uid: Int,
    val app: String,
    val domain: String,
    val type: String,
    val answers: List<String>,
    val ok: Boolean,
    val company: String?,
    val blocked: Boolean = false,
) {
    val tracker get() = company != null
}

object DnsLog {
    val entries = MutableStateFlow<List<DnsEntry>>(emptyList())

    fun add(ctx: Context, e: DnsEntry) {
        entries.update { (listOf(e) + it).take(500) }
        runCatching { Db.get(ctx).insertDns(e.time, e.app, e.domain, e.company, e.blocked) }
    }

    fun clear() { entries.value = emptyList() }

    fun isTracker(domain: String) = Blocklist.match(domain) != null
}
