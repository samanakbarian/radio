package se.radiosyn.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class DnsEntry(
    val time: Long,
    val uid: Int,
    val app: String,
    val domain: String,
    val type: String,
    val answers: List<String>,
    val ok: Boolean,
    val tracker: Boolean,
)

object DnsLog {
    val entries = MutableStateFlow<List<DnsEntry>>(emptyList())

    fun add(e: DnsEntry) = entries.update { (listOf(e) + it).take(500) }
    fun clear() { entries.value = emptyList() }

    private val trackerHints = listOf(
        "doubleclick", "googlesyndication", "google-analytics", "googleadservices", "app-measurement",
        "googletagmanager", "adservice", "crashlytics", "appsflyer", "adjust.com", "adjust.io", "branch.io",
        "scorecardresearch", "facebook.com", "facebook.net", "fbcdn", "graph.instagram", "tiktokv",
        "applovin", "unityads", "ironsrc", "mopub", "criteo", "taboola", "outbrain", "amplitude",
        "mixpanel", "segment.io", "onesignal", "hotjar", "newrelic", "bugsnag", "sentry.io",
        "telemetry", "analytics", "tracking", "metrics", "ads.", "adsystem", "advert",
    )

    fun isTracker(domain: String): Boolean {
        val d = domain.lowercase()
        return trackerHints.any { it in d }
    }
}
