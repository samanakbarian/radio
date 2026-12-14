package se.radiosyn.data

/** En regel: domänen och alla dess underdomäner hör till [company]. [block] = spärras när spärren är på. */
data class BlockRule(val suffix: String, val company: String, val block: Boolean)

/**
 * Kända annons-, analys- och spårningstjänster. Bara tjänster som inte behövs för att
 * appar ska fungera spärras; övriga (push, kraschrapporter, djuplänkar) markeras bara.
 */
object Blocklist {
    private val rules: List<BlockRule> = buildList {
        fun b(company: String, vararg s: String) = s.forEach { add(BlockRule(it, company, true)) }
        fun l(company: String, vararg s: String) = s.forEach { add(BlockRule(it, company, false)) }
        b("Google", "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
            "googletagmanager.com", "googletagservices.com", "app-measurement.com", "admob.com", "adservice.google.com",
            "firebaselogging-pa.googleapis.com", "app-analytics-services.com")
        l("Google", "crashlytics.com", "firebase-settings.crashlytics.com")
        b("Meta", "connect.facebook.net", "an.facebook.com", "pixel.facebook.com")
        b("Amazon", "amazon-adsystem.com")
        b("Microsoft", "clarity.ms", "bat.bing.com", "vortex.data.microsoft.com")
        b("X (Twitter)", "ads-api.twitter.com", "analytics.twitter.com", "static.ads-twitter.com")
        b("TikTok", "analytics.tiktok.com", "ads.tiktok.com")
        b("Snap", "tr.snapchat.com")
        b("Adjust", "adjust.com", "adjust.io")
        b("AppsFlyer", "appsflyer.com", "appsflyersdk.com")
        b("Kochava", "kochava.com")
        b("Singular", "singular.net")
        l("Branch", "branch.io", "app.link")
        b("AppLovin", "applovin.com", "applvn.com")
        b("Unity Ads", "unityads.unity3d.com")
        b("ironSource", "supersonicads.com", "ironsrc.mobi")
        b("Vungle", "vungle.com")
        b("Chartboost", "chartboost.com")
        b("InMobi", "inmobi.com")
        b("Criteo", "criteo.com", "criteo.net")
        b("Taboola", "taboola.com")
        b("Outbrain", "outbrain.com")
        b("Adform", "adform.net")
        b("Xandr", "adnxs.com")
        b("The Trade Desk", "adsrvr.org")
        b("Magnite", "rubiconproject.com")
        b("PubMatic", "pubmatic.com")
        b("OpenX", "openx.net")
        b("Index Exchange", "casalemedia.com")
        b("Smart AdServer", "smartadserver.com")
        b("Moat (Oracle)", "moatads.com")
        b("IAS", "adsafeprotected.com")
        b("DoubleVerify", "doubleverify.com")
        b("Comscore", "scorecardresearch.com")
        b("Quantcast", "quantserve.com", "quantcount.com")
        b("Hotjar", "hotjar.com")
        b("Mixpanel", "mixpanel.com")
        b("Amplitude", "api.amplitude.com", "api2.amplitude.com")
        b("Segment", "api.segment.io", "cdn.segment.com")
        b("Yandex", "mc.yandex.ru", "an.yandex.ru")
        l("OneSignal", "onesignal.com")
        l("Sentry", "sentry.io")
        l("Bugsnag", "bugsnag.com")
        l("New Relic", "nr-data.net")
    }

    @Volatile var allowed: Set<String> = emptySet()

    fun match(domain: String): BlockRule? {
        val d = domain.lowercase().trimEnd('.')
        return rules.firstOrNull { d == it.suffix || d.endsWith("." + it.suffix) }
    }

    fun shouldBlock(domain: String): BlockRule? =
        match(domain)?.takeIf { it.block && domain.lowercase().trimEnd('.') !in allowed }
}
