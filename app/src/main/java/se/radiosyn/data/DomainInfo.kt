package se.radiosyn.data

data class DomainExplain(val category: String, val text: String)

/** Förklarar vad en domän brukar användas till. Bygger på kända mönster; okända får en gissning från namnet. */
object DomainInfo {
    private class Rule(val re: Regex, val category: String, val text: String)

    private fun r(pattern: String, category: String, text: String) = Rule(Regex(pattern), category, text)

    private val rules = listOf(
        // Meta
        r("""(^|\.)graph\.facebook\.com$""", "API / appdata",
            "Metas programmeringsgränssnitt. Facebook-appen hämtar och skickar data här. Andra appar som har Facebooks SDK inbyggt använder den för \"Logga in med Facebook\", delning och för att rapportera händelser till Meta, till exempel att appen öppnades eller att du köpte något. Det används för annonsmätning."),
        r("""(^|\.)(b-graph|b-api|api)\.facebook\.com$""", "API / appdata", "Facebook-appens egen kanal för inlägg, flöde och konto."),
        r("""(^|\.)(edge-mqtt|mqtt-mini|edge-chat)\.facebook\.com$""", "Realtid / notiser",
            "En ständigt öppen anslutning för chatt, notiser och \"skriver…\" i realtid (Facebook och Messenger)."),
        r("""(^|\.)rupload\.facebook\.com$""", "Uppladdning", "Uppladdning av bilder och video till Facebook."),
        r("""(^|\.)connect\.facebook\.net$""", "Spårning",
            "Facebook-pixeln och SDK:t för webbsidor. Den rapporterar till Meta vilka sidor du besöker och vad du gör där, för annonsriktning."),
        r("""(^|\.)an\.facebook\.com$""", "Annonser", "Meta Audience Network: Facebook-annonser som visas i andra appar."),
        r("""(^|\.)fbcdn\.net$""", "Innehåll (bilder/video)", "Metas innehållsnät: bilder, video och app-resurser levereras från servrar nära dig."),
        r("""(^|\.)cdninstagram\.com$""", "Innehåll (bilder/video)", "Instagrams bilder och video, levererade från servrar nära dig."),
        r("""(^|\.)(i|graph|b\.i)\.instagram\.com$""", "API / appdata", "Instagram-appens kanal för flöde, profil och meddelanden."),
        r("""(^|\.)whatsapp\.(net|com)$""", "Meddelanden", "WhatsApp. Själva meddelandena är totalkrypterade, men Meta ser när och hur ofta appen är aktiv."),
        r("""(^|\.)(facebook|fb)\.com$""", "Webb", "Facebooks webbplats."),
        // Google
        r("""(^|\.)app-measurement\.com$""", "Mätning / analys",
            "Google Analytics för appar (Firebase). Appen skickar händelser om hur du använder den: skärmar du öppnar, hur länge, knappar du trycker på."),
        r("""(^|\.)(doubleclick\.net|googlesyndication\.com|googleadservices\.com|admob\.com)$""", "Annonser", "Googles annonsnätverk: hämtar annonser och mäter visningar och klick."),
        r("""(^|\.)google-analytics\.com$""", "Mätning / analys", "Google Analytics: statistik över besök och beteende."),
        r("""(^|\.)googletagmanager\.com$""", "Mätning / analys", "Google Tag Manager laddar in mät- och annonsskript."),
        r("""(^|\.)firebaselogging-pa\.googleapis\.com$""", "Mätning / analys", "Firebase loggning: händelser och prestandadata från appar."),
        r("""(^|\.)crashlytics\.com$""", "Kraschrapporter", "Firebase Crashlytics: skickar rapporter när appen kraschar."),
        r("""(^|\.)mtalk\.google\.com$""", "Realtid / notiser", "Googles pushkanal (Firebase Cloud Messaging). Nästan alla appars notiser kommer hit."),
        r("""(^|\.)(connectivitycheck\.gstatic\.com|clients3\.google\.com)$""", "Systemtjänst", "Android kollar om internet fungerar (och om du måste logga in på ett WiFi)."),
        r("""(^|\.)time\.android\.com$""", "Systemtjänst", "Telefonen ställer klockan."),
        r("""(^|\.)play\.googleapis\.com$""", "Systemtjänst", "Google Play: appar, uppdateringar och licenser."),
        r("""(^|\.)firebaseinstallations\.googleapis\.com$""", "Identifiering", "Ger appens installation ett unikt id i Firebase, som används för mätning och notiser."),
        r("""(^|\.)(googleapis|gstatic)\.com$""", "API / appdata", "Googles tjänster och filer, används av Android och många appar."),
        r("""(^|\.)googlevideo\.com$""", "Innehåll (bilder/video)", "YouTube-video."),
        // CDN och moln
        r("""(^|\.)(akamaized\.net|akamaihd\.net|akamai\.net|edgekey\.net|edgesuite\.net)$""", "Innehåll (CDN)", "Akamai: ett innehållsnät som många företag hyr för att leverera filer och video snabbt."),
        r("""(^|\.)cloudfront\.net$""", "Innehåll (CDN)", "Amazon CloudFront: innehållsnät som levererar filer åt många appar."),
        r("""(^|\.)amazonaws\.com$""", "Molnserver", "Amazon Web Services: appens egna servrar körs hos Amazon."),
        r("""(^|\.)(fastly\.net|fastlylb\.net)$""", "Innehåll (CDN)", "Fastly: innehållsnät."),
        r("""(^|\.)(cloudflare\.com|cloudflare\.net)$""", "Innehåll (CDN)", "Cloudflare: innehållsnät och skydd för webbplatser."),
        r("""(^|\.)azureedge\.net|(^|\.)azure\.com$""", "Molnserver", "Microsoft Azure."),
        // Övrigt vanligt
        r("""(^|\.)spotify\.com|(^|\.)spotifycdn\.com|(^|\.)scdn\.co$""", "Musik", "Spotify: musik, spellistor och statistik över lyssnande."),
        r("""(^|\.)nflxvideo\.net|(^|\.)netflix\.com$""", "Video", "Netflix."),
        r("""(^|\.)tiktokv\.com|(^|\.)tiktokcdn\.com|(^|\.)byteoversea\.com$""", "API / appdata", "TikTok (ByteDance): flöde, video och statistik."),
        r("""(^|\.)(appsflyer|appsflyersdk|adjust|kochava|singular)\.(com|io|net)$""", "Spårning",
            "Ett mätföretag som följer vilken annons som fick dig att installera eller använda appen och delar det med annonsörer."),
        r("""(^|\.)(applovin|applvn|unity3d|vungle|chartboost|inmobi|ironsrc|supersonicads)\.""", "Annonser", "Annonsnätverk för mobilspel och appar."),
        r("""(^|\.)(criteo|taboola|outbrain|adnxs|adsrvr|rubiconproject|pubmatic|openx|casalemedia|smartadserver|adform)\.""", "Annonser", "Annonsbörs: din visning säljs på auktion till annonsörer på millisekunder."),
        r("""(^|\.)(scorecardresearch|quantserve|hotjar|mixpanel|amplitude|segment)\.""", "Mätning / analys", "Ett analysföretag som samlar in hur du använder appen eller sidan."),
        r("""(^|\.)onesignal\.com$""", "Realtid / notiser", "OneSignal: skickar pushnotiser åt appar."),
        r("""(^|\.)sentry\.io$|(^|\.)bugsnag\.com$""", "Kraschrapporter", "Felrapporter när appen kraschar eller får fel."),
    )

    private val keyword = listOf(
        listOf("cdn", "static", "img", "image", "media", "video", "assets") to ("Innehåll (bilder/video)" to "Namnet tyder på att den levererar filer: bilder, video eller app-resurser."),
        listOf("ads", "adserv", "advert", "adsystem") to ("Annonser" to "Namnet tyder på annonser."),
        listOf("analytics", "telemetry", "metrics", "stats", "tracking", "track", "log", "events", "collect") to ("Mätning / analys" to "Namnet tyder på att den samlar in statistik om användningen."),
        listOf("push", "notif", "mqtt") to ("Realtid / notiser" to "Namnet tyder på notiser eller realtidsuppdateringar."),
        listOf("auth", "login", "account", "oauth", "sso", "id.") to ("Inloggning" to "Namnet tyder på inloggning eller konto."),
        listOf("update", "download", "dl.") to ("Uppdateringar" to "Namnet tyder på nedladdningar eller uppdateringar."),
        listOf("api") to ("API / appdata" to "Namnet tyder på att appen hämtar eller skickar data här."),
    )

    fun explain(domain: String): DomainExplain {
        val d = domain.lowercase().trimEnd('.')
        rules.firstOrNull { it.re.containsMatchIn(d) }?.let { return DomainExplain(it.category, it.text) }
        keyword.firstOrNull { (keys, _) -> keys.any { it in d } }?.let { return DomainExplain(it.second.first, it.second.second) }
        return DomainExplain("Okänt", "Ingen känd beskrivning. Huvuddomänen (${registrable(d)}) berättar oftast vilket företag som står bakom.")
    }

    /** Metas egna appar – andra appar som pratar med Meta har deras SDK inbyggt. */
    val metaApps = listOf("facebook", "instagram", "messenger", "whatsapp", "threads", "meta")
    fun isMetaDomain(domain: String) = Regex("""(^|\.)(facebook\.com|facebook\.net|fbcdn\.net|instagram\.com|cdninstagram\.com|whatsapp\.(net|com))$""").containsMatchIn(domain.lowercase())

    fun registrable(d: String): String {
        val p = d.split('.')
        return if (p.size >= 3 && p[p.size - 2].length <= 3 && p.last().length == 2) p.takeLast(3).joinToString(".") else p.takeLast(2).joinToString(".")
    }

    private val airports = mapOf(
        "arn" to "Stockholm", "got" to "Göteborg", "cph" to "Köpenhamn", "osl" to "Oslo", "hel" to "Helsingfors",
        "ams" to "Amsterdam", "fra" to "Frankfurt", "lhr" to "London", "lcy" to "London", "cdg" to "Paris",
        "mad" to "Madrid", "mxp" to "Milano", "waw" to "Warszawa", "vie" to "Wien", "zrh" to "Zürich",
        "dub" to "Dublin", "bru" to "Bryssel", "iad" to "Washington", "sjc" to "San José", "lax" to "Los Angeles",
    )

    /** Många innehållsnät har en flygplatskod i namnet för datacentret, t.ex. scontent-arn2-1. */
    fun datacenter(domain: String): String? {
        val m = Regex("""(?:^|[.-])([a-z]{3})\d""").findAll(domain.lowercase()).map { it.groupValues[1] }
        return m.firstNotNullOfOrNull { airports[it] }
    }
}
