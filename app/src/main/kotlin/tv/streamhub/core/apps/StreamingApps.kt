package tv.streamhub.core.apps

import java.util.Locale

/** Eine auf diesem Gerät installierte App, die sich starten lässt. */
data class InstalledApp(
    val packageName: String,
    val label: String,
    val activityName: String,
    /** Hat einen eigenen Fernseher-Einstieg (LEANBACK_LAUNCHER) - sonst nur den normalen. */
    val leanback: Boolean = true,
    /** Wechselt mit jedem Update der App (Installationspfad) - Schlüssel für Name und Bild im Speicher. */
    val stamp: String = "",
)

/** Eine App für die Streaming-Leiste. [known] = bekannter Anbieter, steht von selbst in der Leiste. */
data class StreamingApp(val app: InstalledApp, val name: String, val known: Boolean) {
    val packageName: String get() = app.packageName
}

/**
 * Was der Nutzer abweichend von der Voreinstellung gewählt hat: bekannte Anbieter sind ab Werk
 * sichtbar, alle anderen Apps nicht. Gespeichert als "paket,-paket,…" (Minus = ausgeblendet) -
 * nur die Abweichungen, damit ein später installierter Anbieter von selbst erscheint.
 */
data class StreamingAppChoice(
    val overrides: Map<String, Boolean> = emptyMap(),
    /** Selbst gewählte Reihenfolge (Paketnamen); leer = wie im Katalog. Was hier fehlt, steht dahinter. */
    val order: List<String> = emptyList(),
) {

    fun isShown(app: StreamingApp): Boolean = overrides[app.packageName] ?: app.known

    fun with(packageName: String, shown: Boolean): StreamingAppChoice =
        copy(overrides = overrides + (packageName to shown))

    fun serialize(): String = overrides.entries.joinToString(",") { (pkg, shown) -> if (shown) pkg else "-$pkg" }

    fun serializeOrder(): String = order.joinToString(",")

    companion object {
        fun parse(stored: String?, storedOrder: String? = null): StreamingAppChoice = StreamingAppChoice(
            overrides = stored.orEmpty().split(',').map { it.trim() }.filter { it.removePrefix("-").isNotEmpty() }
                .associate { it.removePrefix("-") to !it.startsWith("-") },
            order = storedOrder.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        )
    }
}

/**
 * Streaming-Anbieter, die von selbst in der Leiste erscheinen - Reihenfolge = Reihenfolge dort,
 * solange der Nutzer nichts verschoben hat.
 * Es ist nur eine Erkennungshilfe: gezeigt wird ausschließlich, was installiert ist, und was hier
 * fehlt, lässt sich in den Einstellungen dazuschalten.
 *
 * Erkannt wird am Paketnamen, ersatzweise am App-Namen: dieselbe App heißt auf Fire TV, Android TV
 * und manchen Fernsehern verschieden, und nicht jede Ausgabe ist bekannt.
 */
object StreamingApps {

    private class Service(val name: String, val packages: List<String>, labels: List<String>, nameIsLabel: Boolean) {
        val labels: Set<String> = (labels + listOfNotNull(name.takeIf { nameIsLabel })).map(::normalize).toSet()
    }

    /** [nameIsLabel] = false bei Allerweltsnamen ("Player"): dort zählt nur das Paket. */
    private fun service(
        name: String,
        vararg packages: String,
        labels: List<String> = emptyList(),
        nameIsLabel: Boolean = true,
    ) = Service(name, packages.toList(), labels, nameIsLabel)

    private val CATALOG = listOf(
        service("Netflix", "com.netflix.ninja", "com.netflix.mediaclient"),
        service(
            "Prime Video",
            "com.amazon.firebat", "com.amazon.amazonvideo.livingroom", "com.amazon.avod", "com.amazon.avod.thirdpartyclient",
            labels = listOf("Amazon Prime Video", "Amazon Video"),
        ),
        service("Disney+", "com.disney.disneyplus", labels = listOf("Disney Plus")),
        service("Paramount+", "com.cbs.ca", "com.cbs.ott", "com.cbs.app", labels = listOf("Paramount Plus")),
        service(
            "Apple TV",
            "com.apple.atve.androidtv.appletv", "com.apple.atve.amazon.appletv", "com.apple.atve.sony.appletv",
            "com.apple.atve.android.appletv",
            labels = listOf("Apple TV+"),
        ),
        service("HBO Max", "com.wbd.stream", "com.wbd.hbomax", "com.hbo.hbonow"),
        service("WOW", "de.sky.online", labels = listOf("WOW TV")),
        service("Sky Go", "de.sky.bw"),
        service("SkyShowtime", "com.skyshowtime.skyshowtime.google"),
        service("NOW", "com.nowtv.it", nameIsLabel = false),
        service("RTL+", "de.rtli.tvnow", "de.cbc.tvnow.firetv", labels = listOf("RTL Plus", "TVNOW")),
        service("Joyn", "de.prosiebensat1digital.seventv"),
        service(
            "ARD Mediathek",
            "de.swr.avp.ard.tv", "de.swr.avp.ard", "de.swr.ard.avp.mobile.android.amazon",
            labels = listOf("ARD"),
        ),
        service("ZDF", "com.zdf.android.mediathek", labels = listOf("ZDFmediathek", "ZDF Mediathek")),
        service("ARTE", "tv.arte.plus7", labels = listOf("ARTE Mediathek", "arte.tv")),
        service("KiKA", "de.kika.kikaplayer", labels = listOf("KiKA-Player")),
        service("DAZN", "com.dazn"),
        service("MagentaTV", "de.telekom.magentatv.tv", "de.telekom.magentatv.atv", labels = listOf("MagentaTV - DE")),
        service("MagentaSport", "de.telekom.basketball"),
        service("waipu.tv", "de.exaring.waipu", "de.exaring.waipu.firetv.live", labels = listOf("waipu")),
        service("Zattoo", "com.zattoo.player"),
        service("discovery+", "com.discovery.dplay", labels = listOf("discovery plus")),
        service("Eurosport", "com.eurosport"),
        service("Crunchyroll", "com.crunchyroll.crunchyroid"),
        service("MUBI", "com.mubi"),
        service("filmfriend", "de.filmfriend"),
        service("alleskino", "de.alleskino"),
        service("Pluto TV", "tv.pluto.android"),
        service("Rakuten TV", "tv.wuaki.apptv", "tv.wuaki"),
        service("Samsung TV Plus", "com.samsung.android.tvplus"),
        service("YouTube", "com.google.android.youtube.tv", "com.amazon.firetv.youtube", "com.google.android.youtube"),
        service(
            "SmartTube",
            "org.smarttube.beta", "com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv",
            labels = listOf("SmartTube Beta"),
        ),
        service("YouTube Kids", "com.google.android.youtube.tvkids", "com.amazon.firetv.youtube.kids"),
        service("Twitch", "tv.twitch.android.app", "tv.twitch.android.viewer"),
        // Österreich und Schweiz
        service("ORF ON", "com.nousguide.android.orftvthek", labels = listOf("ORF TVthek")),
        service("Play SRF", "ch.srf.mobile.srfplayer"),
        service("Play Suisse", "ch.srgssr.playsuisse.tv"),
        service("CANAL+", "com.canal.android.canal"),
        // Weitere Länder und Spartenanbieter
        service("Hulu", "com.hulu.livingroomplus", "com.hulu.plus"),
        service("Peacock", "com.peacocktv.peacockandroid", labels = listOf("Peacock TV")),
        service("Tubi", "com.tubitv", labels = listOf("Tubi TV")),
        service("Crave", "ca.bellmedia.cravetv"),
        service("AMC+", "com.amcplus.amcfullepisodes"),
        service("BritBox", "com.britbox.us"),
        service("Globoplay", "com.globo.globotv"),
        service("Player", "pl.tvn.player", nameIsLabel = false),
        service("Exxen", "com.exxen.android"),
        service("S Sport Plus", "com.ssportplus.dice"),
        service("Shahid", "net.mbc.shahid", labels = listOf("MBC Shahid")),
        service("Sony LIV", "com.sonyliv"),
        service("JioHotstar", "in.startv.hotstar", labels = listOf("Hotstar", "Disney+ Hotstar")),
        service("Viki", "com.viki.android", labels = listOf("Rakuten Viki")),
        service("Curiosity Stream", "com.curiosity.curiositystream.androidtv", "com.curiosity.curiositystream"),
        service("Formel 1", "com.formulaone.production", labels = listOf("F1 TV")),
        service("NFL", "com.gotv.nflgamecenter.us.lite"),
        service("NBA", "com.nbaimd.gametime.nba2011"),
        service("Vimeo", "com.vimeo.android.videoapp"),
        service("TED", "com.ted.android.tv", labels = listOf("TED TV")),
    )

    /**
     * Alle installierten Apps in der Reihenfolge der Leiste: erst die bekannten Anbieter, dann der
     * Rest nach Alphabet. Von einem Anbieter zählt nur eine App als bekannt - auf manchen Geräten
     * liegen Fernseher- und Handy-Ausgabe nebeneinander. Eine eigene Reihenfolge ([order]) geht vor;
     * später installierte Anbieter reihen sich dahinter ein, statt die gewohnten Plätze zu verrücken.
     */
    fun arrange(installed: List<InstalledApp>, order: List<String> = emptyList()): List<StreamingApp> {
        val byPackage = installed.associateBy { it.packageName }
        val taken = mutableSetOf<String>()
        val known = CATALOG.mapNotNull { service ->
            val app = service.packages.firstNotNullOfOrNull(byPackage::get)
                ?: installed.firstOrNull { it.packageName !in taken && it.packageName !in catalogPackages && normalize(it.label) in service.labels }
                ?: return@mapNotNull null
            taken += app.packageName
            StreamingApp(app, service.name, known = true)
        }
        val others = installed.filter { it.packageName !in taken }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
            .map { StreamingApp(it, it.label, known = false) }
        val apps = known + others
        if (order.isEmpty()) return apps
        val place = order.withIndex().associate { (index, packageName) -> packageName to index }
        return apps.sortedBy { place[it.packageName] ?: Int.MAX_VALUE }
    }

    /** Inhalt der Leiste. */
    fun shown(installed: List<InstalledApp>, choice: StreamingAppChoice): List<StreamingApp> =
        arrange(installed, choice.order).filter(choice::isShown)

    /**
     * [packageName] in der Leiste um einen Platz verschoben, [delta] -1 = nach links, +1 = nach
     * rechts; am Rand unverändert. Ausgeblendete Anbieter behalten ihren Platz in der Reihenfolge -
     * wieder eingeblendet, stehen sie da, wo sie waren.
     */
    fun move(installed: List<InstalledApp>, choice: StreamingAppChoice, packageName: String, delta: Int): StreamingAppChoice {
        val apps = arrange(installed, choice.order)
        val shown = apps.filter(choice::isShown).map { it.packageName }
        val index = shown.indexOf(packageName)
        val neighbour = shown.getOrNull(index + delta)
        if (index < 0 || neighbour == null || delta == 0) return choice
        val order = apps.filter { it.known || choice.isShown(it) || it.packageName in choice.order }
            .mapTo(mutableListOf()) { it.packageName }
        order.remove(packageName)
        order.add(order.indexOf(neighbour) + if (delta > 0) 1 else 0, packageName)
        return choice.copy(order = order)
    }

    private val catalogPackages: Set<String> = CATALOG.flatMap { it.packages }.toSet()

    /** "ZDF-Mediathek" = "ZDFmediathek"; das Plus bleibt: "Disney+" ist nicht "Disney". */
    private fun normalize(label: String): String =
        label.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it == '+' }
}
