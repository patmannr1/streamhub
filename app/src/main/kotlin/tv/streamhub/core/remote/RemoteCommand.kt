package tv.streamhub.core.remote

import android.net.Uri

/**
 * Ein Sprachbefehl über Hermes. Er kommt als Link `streamhub://befehl?aktion=…&id=…` (Home Assistant
 * öffnet ihn über die Android-TV-Fernbedienung, siehe Manifest) oder als Auftrag aus der Redis-Liste
 * des Geräts (siehe [RemoteControl.pollQueue]). [id] verbindet den Befehl mit seiner Quittung.
 *
 * Bewusst einfache Bausteine: Sendernamen, Zeiten und Sendungen löst das Hermes-Werkzeug selbst auf
 * (aus dem Programm-Export im Redis) und schickt hier nur noch die Stream-ID.
 */
sealed interface RemoteCommand {
    val id: String?

    data class PlayChannel(override val id: String?, val streamId: Int?, val name: String?) : RemoteCommand
    data class Zap(override val id: String?, val direction: ZapDirection) : RemoteCommand
    data class Playback(override val id: String?, val action: PlaybackAction) : RemoteCommand
    data class Seek(override val id: String?, val seconds: Int) : RemoteCommand
    data class Open(override val id: String?, val target: OpenTarget) : RemoteCommand
    data class Search(override val id: String?, val text: String) : RemoteCommand
    data class PlayMovie(override val id: String?, val title: String, val year: Int?) : RemoteCommand
    data class PlaySeries(override val id: String?, val title: String, val season: Int?, val episode: Int?) : RemoteCommand
    /** Eintrag aus "Weiterschauen" fortsetzen - so öffnet der Startbildschirm des Fernsehers die App (WatchNextRow). */
    data class Resume(override val id: String?, val contentKey: String) : RemoteCommand
    data class Remind(
        override val id: String?,
        val streamId: Int,
        val startMillis: Long,
        val title: String,
        val channelName: String,
    ) : RemoteCommand

    /** Nur Status melden und wartende Aufträge holen - ändert nichts am Bild. */
    data class Ping(override val id: String?) : RemoteCommand

    /**
     * Ein anderes Gerät übernimmt die Wiedergabe (die eine Anbieterverbindung): hier beenden und
     * sagen, wo es weiterläuft. [sentAt] = wann der Auftrag abgeschickt wurde - ein liegengebliebener
     * Auftrag (Gerät war aus) darf später keine frische Wiedergabe abbrechen.
     */
    data class HandOff(override val id: String?, val toRoom: String, val sentAt: Long) : RemoteCommand

    /** Unbekannt oder unvollständig - wird mit einer Fehler-Quittung beantwortet, statt Hermes warten zu lassen. */
    data class Invalid(override val id: String?, val reason: String) : RemoteCommand

    companion object {
        const val SCHEME = "streamhub"
        const val HOST = "befehl"

        fun fromUri(uri: Uri?): RemoteCommand? {
            if (uri == null || uri.scheme != SCHEME || uri.host != HOST) return null
            val params = uri.queryParameterNames.associateWith { uri.getQueryParameter(it).orEmpty() }
            return fromParams(params)
        }

        fun fromParams(params: Map<String, String>): RemoteCommand {
            val id = params["id"]?.trim()?.takeIf { it.isNotEmpty() }
            fun text(name: String) = params[name]?.trim()?.takeIf { it.isNotEmpty() }
            fun int(name: String) = text(name)?.toIntOrNull()
            val action = text("aktion")?.lowercase()
            val command: RemoteCommand? = when (action) {
                "sender" -> PlayChannel(id, int("stream"), text("name")).takeIf { it.streamId != null || it.name != null }
                "zappen" -> ZapDirection.parse(text("richtung"))?.let { Zap(id, it) }
                "wiedergabe" -> PlaybackAction.parse(text("was"))?.let { Playback(id, it) }
                "spulen" -> int("sekunden")?.takeIf { it != 0 }?.let { Seek(id, it) }
                "ansicht" -> OpenTarget.parse(text("ziel"))?.let { Open(id, it) }
                "suche" -> text("text")?.let { Search(id, it) }
                "film" -> text("titel")?.let { PlayMovie(id, it, int("jahr")) }
                "serie" -> text("titel")?.let { PlaySeries(id, it, int("staffel"), int("folge")) }
                "fortsetzen" -> text("eintrag")?.let { Resume(id, it) }
                "erinnern" -> {
                    val streamId = int("stream")
                    val start = text("start")?.toLongOrNull()
                    val title = text("titel")
                    if (streamId != null && start != null && title != null) {
                        Remind(id, streamId, start, title, text("sender").orEmpty())
                    } else {
                        null
                    }
                }
                "status" -> Ping(id)
                "abgeben" -> HandOff(id, text("an").orEmpty(), text("zeit")?.toLongOrNull() ?: 0L)
                else -> null
            }
            return command ?: Invalid(id, if (action == null) "Befehl ohne aktion" else "Befehl „$action“ unvollständig oder unbekannt")
        }
    }
}

enum class ZapDirection {
    NEXT, PREVIOUS, LAST;

    companion object {
        fun parse(value: String?): ZapDirection? = when (value?.lowercase()) {
            "vor", "weiter", "naechster", "hoch" -> NEXT
            "zurueck", "runter" -> PREVIOUS
            "vorheriger", "letzter" -> LAST
            else -> null
        }
    }
}

enum class PlaybackAction {
    PAUSE, RESUME, TOGGLE, STOP, FROM_START, LIVE, NEXT_EPISODE;

    companion object {
        fun parse(value: String?): PlaybackAction? = when (value?.lowercase()) {
            "pause" -> PAUSE
            "weiter", "play" -> RESUME
            "umschalten" -> TOGGLE
            "stopp", "stop" -> STOP
            "vonvorn" -> FROM_START
            "live" -> LIVE
            "naechste_folge" -> NEXT_EPISODE
            else -> null
        }
    }
}

enum class OpenTarget(val label: String) {
    HOME("die Startseite"),
    LIVE_TV("die Senderliste"),
    GUIDE("das Fernsehprogramm"),
    MOVIES("die Filme"),
    SERIES("die Serien"),
    MY_MEDIA("Meine Medien"),
    SEARCH("die Suche"),
    SETTINGS("die Einstellungen");

    companion object {
        fun parse(value: String?): OpenTarget? = when (value?.lowercase()) {
            "start" -> HOME
            "sender" -> LIVE_TV
            "programm", "favoriten" -> GUIDE
            "filme" -> MOVIES
            "serien" -> SERIES
            "medien" -> MY_MEDIA
            "suche" -> SEARCH
            "einstellungen" -> SETTINGS
            else -> null
        }
    }
}

/** Was der Player auf einen Sprachbefehl hin tun soll - beantwortet über [PlayerRemoteRequest.respond]. */
sealed interface PlayerRemoteAction {
    data object Pause : PlayerRemoteAction
    data object Resume : PlayerRemoteAction
    data object Toggle : PlayerRemoteAction
    data class SeekBy(val deltaMs: Long) : PlayerRemoteAction
    data object FromStart : PlayerRemoteAction
    data object Live : PlayerRemoteAction
    data object NextEpisode : PlayerRemoteAction
    data class Zap(val delta: Int) : PlayerRemoteAction
    data object PreviousChannel : PlayerRemoteAction
}

class PlayerRemoteRequest(val action: PlayerRemoteAction, val respond: (ok: Boolean, text: String) -> Unit)

/** Ergebnis eines Befehls - [text] spricht Hermes so (oder sinngemäß) aus. */
data class RemoteResult(val ok: Boolean, val text: String)
