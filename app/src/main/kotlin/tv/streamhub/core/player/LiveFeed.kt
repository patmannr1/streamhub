package tv.streamhub.core.player

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Antwort auf einen Listenabruf: der Text und die Adresse NACH der Weiterleitung. */
internal class FetchedList(val text: String, val address: String)

/** Der Server hat den Listenabruf abgelehnt (HTTP-Fehler) - anders als eine Zeitüberschreitung. */
internal class ListRefused(val code: Int, val original: IOException) : IOException("HTTP $code", original)

/** Zähler einer Wiedergabe für Protokoll und Stream-Info; geschrieben vom Ladefaden, gelesen von der Oberfläche. */
class LiveFeedStats {
    val pieces = AtomicInteger()
    /** Stücke, die der Anbieter schon wieder aus der Liste genommen hatte, bevor sie zu sehen waren. */
    val missed = AtomicInteger()
    /** Der Anbieter zählt plötzlich anders (Neustart, anderer Server). */
    val switches = AtomicInteger()
    /** Über die Hauptadresse neu angefragt, weil der Streamserver nichts Neues mehr brachte. */
    val renewals = AtomicInteger()

    /** "1 Stück verpasst · 2× Server gewechselt" - null = nichts Auffälliges. */
    fun summary(): String? = listOfNotNull(
        missed.get().takeIf { it > 0 }?.let { if (it == 1) "1 Stück verpasst" else "$it Stücke verpasst" },
        switches.get().takeIf { it > 0 }?.let { "$it× Zählung gewechselt" },
        renewals.get().takeIf { it > 0 }?.let { "$it× Server neu angefragt" },
    ).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** Ein Stück aus der Liste des Anbieters. [epoch] = Abschnitt laut EXT-X-DISCONTINUITY(-SEQUENCE). */
internal data class HlsPiece(val number: Long, val uri: String, val seconds: Double, val epoch: Long)

/**
 * Liest eine einfache Live-Liste: nur fertige Stücke, unverschlüsselt, ohne Besonderheiten. Alles andere (Übersicht mit
 * mehreren Qualitäten, Schlüssel, fMP4, Teilstücke …) ergibt null - das kann der Player selbst besser.
 */
internal fun parsePlainLiveList(text: String): List<HlsPiece>? {
    val list = text.trimStart('\uFEFF', ' ', '\r', '\n')
    if (!list.startsWith("#EXTM3U")) return null
    var number = 0L
    var epoch = 0L
    var seconds: Double? = null
    val pieces = mutableListOf<HlsPiece>()
    for (raw in list.lineSequence()) {
        val line = raw.trim()
        when {
            line.isEmpty() -> Unit
            line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> number = line.substringAfter(':').trim().toLongOrNull() ?: return null
            line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") -> epoch = line.substringAfter(':').trim().toLongOrNull() ?: return null
            line == "#EXT-X-DISCONTINUITY" -> epoch += 1
            line.startsWith("#EXTINF:") -> seconds = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull()
            line.startsWith("#EXT-X-KEY:") -> if ("METHOD=NONE" !in line) return null
            SPECIAL_TAGS.any { line.startsWith(it) } -> return null
            line.startsWith("#") -> Unit
            else -> {
                pieces += HlsPiece(number + pieces.size, line, seconds?.takeIf { it > 0 } ?: DEFAULT_PIECE_S, epoch)
                seconds = null
            }
        }
    }
    return pieces
}

private val SPECIAL_TAGS = listOf(
    "#EXT-X-STREAM-INF", "#EXT-X-MAP", "#EXT-X-BYTERANGE", "#EXT-X-PART", "#EXT-X-SKIP", "#EXT-X-SERVER-CONTROL",
    "#EXT-X-PLAYLIST-TYPE", "#EXT-X-I-FRAME",
)

private const val DEFAULT_PIECE_S = 10.0

/**
 * Die Stücke, die der Player zu sehen bekommt: gesammelt aus den einzelnen Listen des Anbieters und selbst durchgezählt.
 *
 * Der Anbieter zeigt immer nur ein Stück; was er überspringt, ist weg. Mit seiner eigenen Nummerierung bricht der Player
 * dann ab und verbindet neu (BehindLiveWindowException, PlaylistResetException). Hier bleiben die Stücke der letzten
 * [KEEP_S] Sekunden stehen, die Nummern laufen ohne Lücke weiter, und an einer Bruchstelle steht EXT-X-DISCONTINUITY:
 * Ein verpasstes Stück ist dann ein kurzer Sprung im Bild statt einer neuen Verbindung.
 *
 * Wechselt der Anbieter mitten im Betrieb die Zählung (Neustart, oder mehrere Server antworten abwechselnd), bleibt es
 * bei der bisherigen, solange dort etwas kommt - erst nach [switchAfterMs] ohne neues Stück gilt die andere. Dieselbe
 * Regel wie im Dispatcharr-Skript (tools/dispatcharr/hls.py, Klasse Zaehlung).
 */
internal class LiveWindow(
    private val stats: LiveFeedStats,
    private val resolve: (base: String, reference: String) -> String,
    private val log: (String) -> Unit = {},
) {
    private class Kept(val uri: String, val seconds: Double, val epoch: Long)

    private val kept = ArrayDeque<Kept>()
    /** Eigene Nummer des ersten Stücks in [kept]. */
    private var firstNumber = 0L
    private var epoch = 0L
    /** Nummer und Abschnitt des letzten Stücks in der Zählung des Anbieters. */
    private var lastNumber = 0L
    private var lastProviderEpoch = 0L
    private var strangers = 0

    /** Wann zuletzt ein neues Stück dazukam. */
    var lastNewAt = 0L
        private set

    /**
     * Wann das nächste Stück zu erwarten ist. Läuft im Takt der Stückdauern weiter: kommt eines zu spät, folgt das
     * nächste meist trotzdem pünktlich und steht dann nur kurz in der Liste.
     */
    var dueAt = 0L
        private set

    val pieceSeconds: Double get() = kept.lastOrNull()?.seconds ?: DEFAULT_PIECE_S
    val pieceMs: Long get() = (pieceSeconds * 1000).toLong()
    val totalSeconds: Double get() = kept.sumOf { it.seconds }

    /** So lange darf die eigene Zählung nichts Neues bringen, bevor eine andere übernimmt. */
    val switchAfterMs: Long get() = (pieceSeconds * 1_200).toLong() + 1_500

    fun start(pieces: List<HlsPiece>, address: String, now: Long) {
        kept.clear()
        firstNumber = pieces.first().number
        epoch = 0L
        lastProviderEpoch = pieces.first().epoch
        pieces.forEach { add(it, address) }
        strangers = 0
        lastNewAt = now
        dueAt = now + pieceMs
    }

    /** Neue Liste vom Anbieter. true = mindestens ein Stück kam dazu. */
    fun offer(pieces: List<HlsPiece>, address: String, now: Long): Boolean {
        val newest = pieces.lastOrNull()?.number ?: return false
        if (newest == lastNumber) {
            strangers = 0
            return false
        }
        val waitedMs = now - lastNewAt
        val expected = ceil(waitedMs / 1000.0 / pieceSeconds).toLong()
        val ahead = newest - lastNumber
        val belongs = ahead in 1..(expected + AHEAD)
        if (!belongs) {
            // Etwas zurück = ein Server, der hinterherhinkt; weit weg = andere Zählung. Beides erst übernehmen,
            // wenn die eigene versiegt ist und die fremde zweimal hintereinander kam.
            strangers += 1
            if (waitedMs < switchAfterMs || strangers < 2) return false
            log("Anbieter zählt anders (${if (ahead > 0) "+" else ""}$ahead) - folge der neuen Zählung")
            stats.switches.incrementAndGet()
            epoch += 1
            lastProviderEpoch = pieces.last().epoch
            // Nur das jüngste: die davor sind womöglich schon gelaufen.
            add(pieces.last(), address)
        } else {
            val fresh = pieces.filter { it.number > lastNumber }
            val gap = (fresh.first().number - lastNumber - 1).toInt()
            if (gap > 0) {
                stats.missed.addAndGet(gap)
                log("$gap ${if (gap == 1) "Stück" else "Stücke"} beim Anbieter verpasst (nach ${seconds(waitedMs)} s ohne neues)")
                epoch += 1
                lastProviderEpoch = fresh.first().epoch
            }
            fresh.forEach { add(it, address) }
        }
        strangers = 0
        lastNewAt = now
        // Früher als gedacht: danach richten. Später: nur ein Stück weit nachgeben, siehe dueAt.
        val late = (now - dueAt).coerceAtMost(pieceMs)
        dueAt = now - (if (late > 0) late * 7 / 10 else 0) + pieceMs
        return true
    }

    private fun add(piece: HlsPiece, address: String) {
        if (piece.epoch != lastProviderEpoch) {
            epoch += 1
            lastProviderEpoch = piece.epoch
        }
        kept.addLast(Kept(resolve(address, piece.uri), piece.seconds, epoch))
        lastNumber = piece.number
        stats.pieces.incrementAndGet()
        while (kept.size > MIN_KEPT && totalSeconds - kept.first().seconds >= KEEP_S) {
            kept.removeFirst()
            firstNumber += 1
        }
    }

    /**
     * Die Liste für den Player. CAN-BLOCK-RELOAD: er fragt sofort nach der nächsten und wartet auf die Antwort - den Takt
     * gegenüber dem Anbieter bestimmt allein [LiveFeed]. HOLD-BACK: Einstieg beim jüngsten Stück (bei kurzen Stücken
     * [SHORT_START_S] dahinter). Die Zieldauer ist fest, weil der Player daraus nur noch ableitet, ab wann eine
     * unveränderte Liste als hängen geblieben gilt (3,5-fach, also nach 28 s).
     */
    fun render(): String = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:$TARGET_DURATION_S\n")
        val holdBack = maxOf(pieceSeconds - 0.05, SHORT_START_S)
        append("#EXT-X-SERVER-CONTROL:CAN-BLOCK-RELOAD=YES,HOLD-BACK=${decimal(holdBack)}\n")
        append("#EXT-X-MEDIA-SEQUENCE:$firstNumber\n")
        var current = kept.first().epoch
        append("#EXT-X-DISCONTINUITY-SEQUENCE:$current\n")
        for (piece in kept) {
            if (piece.epoch != current) append("#EXT-X-DISCONTINUITY\n")
            current = piece.epoch
            append("#EXTINF:${decimal(piece.seconds)},\n${piece.uri}\n")
        }
    }

    private fun decimal(value: Double) = "%.3f".format(Locale.ROOT, value)
    private fun seconds(ms: Long) = "%.1f".format(Locale.GERMANY, ms / 1000.0)

    companion object {
        /** So viel bleibt stehen, mindestens aber [MIN_KEPT] Stücke. */
        private const val KEEP_S = 30.0
        private const val MIN_KEPT = 3
        /** So viele Stücke darf die Liste weiter sein, als seit dem letzten zu erwarten war. */
        private const val AHEAD = 3
        private const val TARGET_DURATION_S = 8
        const val SHORT_START_S = 6.0
    }
}

/**
 * Holt die Listen eines Live-Senders beim Anbieter und macht daraus die Liste für den Player ([LiveWindow]).
 *
 * Gilt nur für Listen mit höchstens [THIN_LIST] Stücken. Wer ordentliche Listen liefert, bei dem bleibt alles beim Alten
 * ([start] gibt dann die Liste des Anbieters weiter und [collecting] ist false).
 *
 * Ohne Android, damit sich das Verhalten mit einem nachgebauten Anbieter und gestellter Uhr prüfen lässt.
 */
internal class LiveFeed(
    /** Hauptadresse des Senders - leitet auf einen Streamserver weiter. */
    private val entry: String,
    private val stats: LiveFeedStats,
    /** Liste holen; quick = kurze Zeitgrenze (hängender Abruf: lieber gleich noch einmal fragen). */
    private val fetch: (address: String, quick: Boolean) -> FetchedList,
    private val now: () -> Long,
    /** Wirft [InterruptedIOException], wenn der Player den Abruf abbricht. */
    private val sleep: (ms: Long) -> Unit,
    /** Macht aus der Adresse eines Stücks eine vollständige. */
    resolve: (base: String, reference: String) -> String,
    private val log: (String) -> Unit = {},
) {
    private val window = LiveWindow(stats, resolve, log)
    private var server = entry
    private var renewedAt = 0L

    /** true = die Liste ist dünn, Nachschub kommt über [next]. */
    var collecting = false
        private set

    /** Adresse der letzten Antwort, für den Player die Grundadresse der Liste. */
    val address: String get() = server

    /** Erste Liste. Fehler gehen unverändert an den Player - ein toter Sender soll sofort auffallen. */
    fun start(address: String = entry): String {
        val first = fetch(address, false)
        server = first.address
        var pieces = thinList(first) ?: return capTargetDuration(first.text)
        collecting = true
        // Server mit sehr kurzen Stücken: noch einmal über die Hauptadresse fragen. Die verteilt auf mehrere Server,
        // und bei einem 1-s-Stück in der Liste geht mit jeder trägen Antwort eines verloren.
        if (pieces.last().seconds < SHORT_PIECE_S) {
            val other = try {
                fetch(entry, true)
            } catch (e: IOException) {
                if (e.isInterruption()) throw e
                null
            }
            val longer = other?.let(::thinList)?.takeIf { it.last().seconds >= SHORT_PIECE_S }
            if (other != null && longer != null) {
                log("Server mit sehr kurzen Stücken getauscht (${pieces.last().seconds.roundToInt()} s gegen ${longer.last().seconds.roundToInt()} s)")
                server = other.address
                pieces = longer
            }
        }
        window.start(pieces, server, now())
        renewedAt = now()
        // Kurze Stücke: erst ein paar Sekunden sammeln. Sonst läuft das eine sofort leer, und das Bild steht dann 8 s.
        val deadline = now() + SHORT_START_WAIT_MS
        while (window.pieceSeconds < SHORT_PIECE_S && window.totalSeconds < SHORT_START_FILL_S && now() < deadline) {
            pause(pollEveryMs())
            try {
                poll()
            } catch (e: IOException) {
                if (e.isInterruption()) throw e
                break
            }
        }
        return window.render()
    }

    /**
     * Wartet auf das nächste Stück und gibt die gewachsene Liste zurück - nach [MAX_WAIT_MS] auch die unveränderte, damit
     * der Player seine eigene Grenze für hängen gebliebene Listen prüfen kann.
     */
    fun next(): String {
        // Gerade kam eines: erst nach der halben Stückdauer wieder fragen, dann im Takt.
        pause(minOf(window.lastNewAt + window.pieceMs / 2, window.dueAt - window.pieceMs * EARLY_PERCENT / 100) - now())
        val deadline = now() + MAX_WAIT_MS
        var answered = false
        var failure: IOException? = null
        while (true) {
            try {
                val grown = poll()
                answered = true
                if (grown) return window.render()
            } catch (e: IOException) {
                if (e.isInterruption()) throw e
                // Abgelehnt, auch über die Hauptadresse: das entscheidet der Player (wiederholen, ausweichen).
                if (e is ListRefused) throw e
                failure = e
            }
            if (now() >= deadline) break
            pause(pollEveryMs())
        }
        if (!answered && failure != null) throw failure
        return window.render()
    }

    /** Die Stücke einer dünnen Live-Liste; null = der Player bekommt die Liste, wie sie ist. */
    private fun thinList(answer: FetchedList): List<HlsPiece>? =
        parsePlainLiveList(answer.text)?.takeIf { it.size in 1..THIN_LIST && "#EXT-X-ENDLIST" !in answer.text }

    private fun pause(ms: Long) {
        if (ms > 0) sleep(ms)
    }

    /** Rund um den erwarteten Zeitpunkt dicht fragen - jede Sekunde früher ist eine Sekunde mehr Vorrat. */
    private fun pollEveryMs(): Long {
        val piece = window.pieceMs
        val untilDue = window.dueAt - now()
        val early = piece * EARLY_PERCENT / 100
        val relaxed = (piece * 15 / 100).coerceIn(MIN_POLL_MS, MAX_POLL_MS)
        return when {
            untilDue > early -> minOf(relaxed, maxOf(untilDue - early, MIN_POLL_MS))
            untilDue > -piece / 2 -> (piece / 20).coerceIn(MIN_POLL_MS, DENSE_POLL_MS)
            else -> relaxed
        }
    }

    /** Ein Abruf; true = neues Stück. */
    private fun poll(): Boolean {
        val quietMs = now() - maxOf(window.lastNewAt, renewedAt)
        val patience = maxOf(window.pieceMs + RENEW_GRACE_MS, RENEW_MIN_MS)
        // Der Streamserver bringt nichts Neues mehr: über die Hauptadresse fragen, die verweist oft auf einen anderen.
        // Früher brach der Player dafür ab und verband neu.
        if (quietMs >= patience) {
            try {
                return renew()
            } catch (e: ListRefused) {
                // Hauptadresse lehnt gerade ab - der bisherige Streamserver bleibt die beste Wahl.
                log("Hauptadresse antwortet mit HTTP ${e.code} - bleibe beim bisherigen Streamserver")
            }
        }
        return try {
            take(fetch(server, true))
        } catch (e: ListRefused) {
            if (server == entry) throw e
            renew()
        }
    }

    private fun renew(): Boolean {
        renewedAt = now()
        val answer = fetch(entry, true)
        stats.renewals.incrementAndGet()
        val grown = take(answer)
        log("Streamserver brachte nichts Neues - über die Hauptadresse neu angefragt" + if (grown) ", geht weiter" else "")
        return grown
    }

    private fun take(answer: FetchedList): Boolean {
        val pieces = parsePlainLiveList(answer.text) ?: throw IOException("Liste des Anbieters nicht lesbar")
        server = answer.address
        return window.offer(pieces, server, now())
    }

    companion object {
        /** Bis zu so vielen Stücken gilt eine Liste als dünn; ab drei kommt der Player allein zurecht. */
        const val THIN_LIST = 2
        private const val MIN_POLL_MS = 300L
        private const val DENSE_POLL_MS = 500L
        private const val MAX_POLL_MS = 1_500L
        /** So viel Prozent der Stückdauer vor dem erwarteten Zeitpunkt beginnt das dichte Fragen. */
        private const val EARLY_PERCENT = 15
        private const val MAX_WAIT_MS = 6_000L
        /** So lange über die Stückdauer hinaus, dann gilt der Streamserver als hängen geblieben. */
        private const val RENEW_GRACE_MS = 3_000L
        private const val RENEW_MIN_MS = 5_000L
        private const val SHORT_PIECE_S = 4.0
        private const val SHORT_START_FILL_S = 4.0
        private const val SHORT_START_WAIT_MS = 5_000L
    }
}

private val TARGET_DURATION = Regex("""#EXT-X-TARGETDURATION:(\d+)""")

/**
 * So lange wartet der Player höchstens, bis er eine ordentliche Liste neu holt (bei unveränderter die Hälfte).
 */
private const val MAX_TARGET_DURATION_S = 5

/** Kürzt EXT-X-TARGETDURATION, damit der Player die Liste öfter holt - siehe [MAX_TARGET_DURATION_S]. */
internal fun capTargetDuration(text: String): String = TARGET_DURATION.replace(text) { match ->
    "#EXT-X-TARGETDURATION:${minOf(match.groupValues[1].toIntOrNull() ?: MAX_TARGET_DURATION_S, MAX_TARGET_DURATION_S)}"
}

/**
 * Hat der Player den Abruf abgebrochen (Senderwechsel, Ende)? Dann sofort aufhören - der Anbieter erlaubt nur eine
 * Verbindung. Eine Zeitüberschreitung ist in Java ebenfalls eine InterruptedIOException, aber keine Unterbrechung.
 */
internal fun Throwable.isInterruption(): Boolean =
    generateSequence(this) { it.cause }.take(8).any {
        it is InterruptedException || (it is InterruptedIOException && it !is SocketTimeoutException)
    }
