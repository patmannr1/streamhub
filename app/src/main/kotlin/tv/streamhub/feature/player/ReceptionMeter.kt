package tv.streamhub.feature.player

import androidx.media3.common.Player
import java.util.Locale

/**
 * Zählt während einer Wiedergabe mit, wie oft der Player anhalten und puffern musste - für die Empfangsmessung
 * (EventLog.reception, Statusseite, Stream-Info). Nicht als Puffern zählt das Laden beim Start, nach Spulen
 * und nach einem Neuverbinden (das zählt als Neuverbindung).
 *
 * Anlauf (seit 02.12.2026): Die Anbieterliste hat immer nur EIN Stück, und Live startet schon mit 0,5 s Vorrat -
 * in der ersten Minute nach dem ersten Bild (und nach jedem Neuverbinden) hält das Bild deshalb oft noch ein-,
 * zweimal kurz an. Das zählt als "anlauf", nicht als "gepuffert": Die Brücke warnte sonst nach fast jedem
 * Umschalten (71 % aller Puffer-Meldungen vom 12.11. bis 02.12. lagen in dieser Minute).
 */
internal class ReceptionMeter(
    /** So lange nach dem ersten Bild bzw. nach einem Neuverbinden gilt Anhalten als Anlauf. */
    private val warmupMs: Long = WARMUP_MS,
    /** Sofortmeldung je Ereignis: ("gepuffert" bzw. "anlauf", Sekunden) oder ("neuverbindung", 0). */
    private val onEvent: (kind: String, seconds: Double) -> Unit = { _, _ -> },
) {
    var stalls = 0
        private set
    var stallMs = 0L
        private set
    /** Anhalten in der Anlaufphase - nicht in [stalls]. */
    var warmupStalls = 0
        private set
    var reconnects = 0
        private set

    private var playingMs = 0L
    private var playingSince = 0L
    private var stallSince = 0L
    private var started = false
    private var expectLoad = false
    /** Beginn der laufenden Anlaufphase; [awaitingWarmup] = sie beginnt mit dem nächsten Bild. */
    private var warmupSince = 0L
    private var awaitingWarmup = true

    fun onIsPlaying(playing: Boolean, now: Long = System.currentTimeMillis()) {
        if (playing) {
            started = true
            if (awaitingWarmup) {
                warmupSince = now
                awaitingWarmup = false
            }
            if (playingSince == 0L) playingSince = now
        } else if (playingSince > 0L) {
            playingMs += now - playingSince
            playingSince = 0L
        }
    }

    fun onState(state: Int, playWhenReady: Boolean, now: Long = System.currentTimeMillis()) {
        when (state) {
            Player.STATE_BUFFERING -> if (started && playWhenReady && !expectLoad && stallSince == 0L) stallSince = now
            Player.STATE_READY -> {
                if (stallSince > 0L) {
                    val duration = now - stallSince
                    if (awaitingWarmup || stallSince - warmupSince < warmupMs) {
                        warmupStalls += 1
                        onEvent("anlauf", duration / 1000.0)
                    } else {
                        stalls += 1
                        stallMs += duration
                        onEvent("gepuffert", duration / 1000.0)
                    }
                    stallSince = 0L
                }
                expectLoad = false
            }
            else -> stallSince = 0L
        }
    }

    /** Gespult (auch Live-Rückspulen): das folgende Laden ist gewollt. */
    fun onSeek() {
        expectLoad = true
        stallSince = 0L
    }

    /** Nach einem Fehler oder Stromende neu verbunden. */
    fun onReconnect() {
        reconnects += 1
        onEvent("neuverbindung", 0.0)
        expectLoad = true
        stallSince = 0L
        awaitingWarmup = true
    }

    fun watchedSeconds(now: Long = System.currentTimeMillis()): Long =
        (playingMs + if (playingSince > 0L) now - playingSince else 0L) / 1000

    /** "nicht gepuffert" bzw. "2× gepuffert (3,1 s)", dazu Anlauf und Neuverbindungen - für die Stream-Info. */
    fun summary(): String = buildString {
        append(if (stalls == 0) "nicht gepuffert" else "$stalls× gepuffert (${"%.1f".format(Locale.GERMANY, stallMs / 1000f)} s)")
        if (warmupStalls > 0) append(" · $warmupStalls× beim Anlauf")
        if (reconnects > 0) append(" · $reconnects× neu verbunden")
    }

    companion object {
        const val WARMUP_MS = 60_000L
    }
}

/** Anbieterseite aus dem Abrufskript (streamhub:empfang:anbieter:live:<stream_id>) - null = keine Messung da. */
internal fun providerReceptionText(values: Map<String, String>): String? {
    if (values.isEmpty()) return null
    fun n(field: String) = values[field]?.toLongOrNull() ?: 0L
    val problems = listOfNotNull(
        n("verpasst").takeIf { it > 0 }?.let { "$it verpasst" },
        n("verspaetet").takeIf { it > 0 }?.let {
            "$it× verspätet (max ${"%.1f".format(Locale.GERMANY, n("max_warten_ms") / 1000f)} s)"
        },
        n("langsam").takeIf { it > 0 }?.let { "$it× langsam geladen" },
        n("fehler").takeIf { it > 0 }?.let { "$it Fehler" },
    )
    return if (problems.isEmpty()) "pünktlich (${n("stuecke")} Stücke)" else problems.joinToString(", ")
}
