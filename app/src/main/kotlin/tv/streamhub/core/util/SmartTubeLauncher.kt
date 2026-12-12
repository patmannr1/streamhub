package tv.streamhub.core.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Einsprung in SmartTube, den werbefreien YouTube-Ersatz auf Fire TV und Shield. StreamHub baut
 * bewusst keinen eigenen YouTube-Zugang - es reicht nur das weiter, was SmartTube laut seinem
 * Manifest annimmt: den Start-Intent und youtube.com-Adressen.
 */
object SmartTubeLauncher {

    /** Reihenfolge = Vorrang: die Beta ist die hier installierte Variante, dann Stable, dann Altpakete. */
    private val CANDIDATES = listOf(
        "org.smarttube.beta",
        "com.teamsmart.videomanager.tv",
        "com.liskovsoft.smarttubetv.beta",
        "com.liskovsoft.smarttubetv",
    )

    /**
     * Rückfallebene für die Suche: öffnet wenigstens die leere Suchmaske. Der Klassenname ist in
     * allen SmartTube-Varianten derselbe, nur die Paket-ID unterscheidet sich.
     */
    private const val SEARCH_ACTIVITY = "com.liskovsoft.smartyoutubetv2.tv.launchers.SearchLauncherActivity"

    /**
     * Installiertes SmartTube-Paket oder null. Absichtlich ohne Zwischenspeicher: der Aufruf geht
     * über den PackageManager, die Aufrufer packen ihn in `remember`, und eine Neuinstallation
     * wirkt dann ohne App-Neustart. Ohne den `<queries>`-Block im Manifest liefert das auf
     * Android 11 und neuer immer null, selbst wenn SmartTube installiert ist.
     */
    fun installedPackage(context: Context): String? = CANDIDATES.firstOrNull { launchIntent(context, it) != null }

    /** Öffnet SmartTube auf seiner Startseite. */
    fun open(context: Context): Boolean {
        val pkg = installedPackage(context) ?: return false
        val intent = launchIntent(context, pkg) ?: return false
        return start(context, intent)
    }

    /**
     * Gibt den Suchbegriff an SmartTube weiter, statt ihn dort erneut eintippen zu müssen.
     *
     * SmartTube liest ihn aus den Parametern der Adresse (search_query/query/q), NICHT aus einem
     * Intent-Extra - ein MEDIA_PLAY_FROM_SEARCH mit SearchManager.QUERY käme dort als leere Suche
     * an. Und nur ohne "method=play" in der Adresse zeigt es die Trefferliste, statt den ersten
     * Treffer sofort abzuspielen.
     */
    fun search(context: Context, query: String): Boolean {
        val pkg = installedPackage(context) ?: return false
        val url = "https://www.youtube.com/results?search_query=" + Uri.encode(query)
        if (start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg))) return true
        return start(context, Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, SEARCH_ACTIVITY)))
    }

    /** Öffnet eine YouTube-Adresse gezielt in SmartTube - ohne die Systemabfrage "womit öffnen?". */
    fun openVideo(context: Context, url: String): Boolean {
        val pkg = installedPackage(context) ?: return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(youTubeWatchUrl(url))).setPackage(pkg)
        return start(context, intent)
    }

    /**
     * SmartTube beansprucht laut Manifest nur youtube.com und www.youtube.com - Kurzlinks aus
     * Emby-Metadaten (youtu.be/<id>) muss StreamHub deshalb selbst umschreiben, sonst landet der
     * Trailer trotz installiertem SmartTube wieder in der Systemauswahl.
     */
    private fun youTubeWatchUrl(url: String): String {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return url
        if (uri.host?.removePrefix("www.") != "youtu.be") return url
        val id = uri.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() } ?: return url
        return "https://www.youtube.com/watch?v=$id"
    }

    private fun launchIntent(context: Context, pkg: String): Intent? =
        runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()

    private fun start(context: Context, intent: Intent): Boolean {
        // Eigene Aufgabe: ZURÜCK in SmartTube landet damit wieder in StreamHub statt auf dem
        // Startbildschirm des Geräts.
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }
}
