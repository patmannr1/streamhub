package tv.streamhub.core.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/** Darunter (Kinofilme in 24 Hz) bewegen sich die Menüs sichtbar zäh. */
private const val MENU_MIN_HZ = 49f

/** Bildrate fast aller Filme und Serien aus Amerika. */
private const val FILM_FPS = 23.976f

/** Bildraten, die im Fernsehen und bei Filmen vorkommen. */
private val STANDARD_FRAME_RATES = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

/** Ein Bildmodus, den der Fernseher anbietet. */
internal data class ScreenMode(val id: Int, val width: Int, val height: Int, val rate: Float)

/** Der Modus mit dieser Rate in derselben Auflösung wie [like]. */
internal fun List<ScreenMode>.withRate(rate: Float, like: ScreenMode): ScreenMode? =
    // 0,05 % trennt 23,976 von 24 und 59,94 von 60 (die liegen 0,1 % auseinander).
    firstOrNull { it.width == like.width && it.height == like.height && abs(it.rate - rate) / rate < 0.0005f }

/**
 * In welcher Bildwiederholrate der Fernseher laufen soll. Nur die Entscheidung, ohne Android - so lässt sich auch
 * das Verhalten von Geräten nachstellen, die gerade nicht da sind. Umgesetzt wird sie vom [DisplayModeSwitcher].
 *
 * Jedes Umschalten kostet: 1-2 s schwarzes Bild, und ein Sender ist ~3 s später da, weil erst HDMI wieder stehen
 * muss. Deshalb behalten die Menüs auf Wunsch die Rate der Sender ([menusKeepRate]).
 */
internal class RefreshRates(
    private val screen: Screen,
    private val memory: Memory,
    private val log: (String) -> Unit,
    /** Uhr, die nie zurückspringt. */
    private val now: () -> Long,
) {
    /** Der Fernseher. */
    interface Screen {
        /** Laufender Modus; null, solange das Fenster an keinem Bildschirm hängt. */
        val mode: ScreenMode?
        val modes: List<ScreenMode>
        fun request(modeId: Int)
    }

    /** Was auch nach einem Neustart von StreamHub noch gilt. */
    interface Memory {
        /** Rate, in der der Fernseher lief, bevor StreamHub umgeschaltet hat; null = er läuft noch so. */
        var systemRate: Float?

        /** Rate des letzten Senders; null, wenn hier länger keiner lief. */
        var channelRate: Float?
    }

    /** Rate, die gelten soll: die des Videos oder die der Menüs. null = wie im System eingestellt. */
    private var wanted: Float? = null

    /** Der dafür angeforderte Modus; 0 = keiner, der Fernseher läuft wie im System eingestellt. */
    private var requested = 0

    private var inVideo = false

    /** StreamHub ist nicht zu sehen. */
    private var away = false

    private var lastLogged: String? = null

    /** Abgelehnte Rate → wann. Bis [REFUSAL_MS] vorbei ist, wird sie nicht noch einmal angefordert. */
    private val refusals = HashMap<Float, Long>()

    private val _refusedRate = MutableStateFlow<Float?>(null)

    /** Die Rate, die das Gerät zuletzt trotz Anforderung nicht eingestellt hat - für die Stream-Info. */
    val refusedRate: StateFlow<Float?> = _refusedRate.asStateFlow()

    /** Die Menüs behalten die Rate der Sender. Aus: Sie laufen immer wie im System eingestellt. */
    var menusKeepRate = true
        set(value) {
            field = value
            if (!value) memory.channelRate = null
        }

    /** Ein Video mit dieser Bildrate läuft oder startet gleich. */
    fun matchVideo(fps: Float, isChannel: Boolean) {
        val rate = targetRefreshRate(fps) ?: return logOnce("$fps fps: keine übliche Bildrate, nichts verstellt")
        inVideo = true
        if (show(rate, "$fps fps") && isChannel && menusKeepRate && rate >= MENU_MIN_HZ) memory.channelRate = rate
    }

    /**
     * Gleich läuft ein Film oder eine Folge mit noch unbekannter Bildrate - meist sind es 24 Bilder pro Sekunde.
     * Bietet der Fernseher das nicht an (Fire TV), läuft so etwas in der Rate des Systems am ruhigsten: dann jetzt
     * dorthin und nicht erst nach dem Messen, mitten im Bild.
     */
    fun expectFilm() {
        if (requested == 0) return
        val current = screen.mode ?: return
        val modes = screen.modes
        if (modes.withRate(FILM_FPS, current) == null && modes.withRate(24f, current) == null) matchVideo(FILM_FPS, isChannel = false)
    }

    /** Ein Menü ist zu sehen: nach einem Video oder weil StreamHub gerade geöffnet wurde. */
    fun matchMenu() {
        val afterVideo = inVideo
        inVideo = false
        val rate = when {
            !menusKeepRate -> null
            !afterVideo -> memory.channelRate
            // Das Video lief in der Rate des Systems - dabei bleiben, das nächste ist vielleicht wieder so eins.
            requested == 0 -> null
            else -> wanted?.takeIf { it >= MENU_MIN_HZ } ?: memory.channelRate
        }
        show(rate, "Menü")
    }

    /**
     * StreamHub verschwindet vom Bildschirm. [restore]: Der Fernseher muss ausdrücklich zurückgestellt werden, weil
     * das System es nicht von selbst tut.
     */
    fun leave(restore: Boolean) {
        away = true
        if (restore) toSystemRate()
    }

    /** StreamHub ist wieder zu sehen. */
    fun enter() {
        if (!away) return
        away = false
        if (inVideo) wanted?.let { show(it, "Zurück im Video") } else matchMenu()
    }

    /**
     * Der Fernseher meldet sich neu. War er aus, haben dieselben Modi danach oft andere Nummern und die Anforderung
     * zeigt ins Leere - oder es gab den passenden Modus vorher noch gar nicht.
     */
    fun screenChanged() {
        val rate = wanted ?: return
        val current = screen.mode ?: return
        val modes = screen.modes
        if (!away && modes.none { it.id == requested } && modes.withRate(rate, current) != null) show(rate, "Fernseher neu erkannt")
    }

    /**
     * Einige Sekunden nach dem Umschalten: Hat das Gerät es auch ausgeführt? Manche bieten eine Rate an und lehnen
     * sie dann ab. Eine stehen gebliebene Anforderung versucht das System bei jedem einzelnen Bild von Neuem -
     * deshalb wird sie beim letzten Nachsehen zurückgenommen. false = noch nicht, bitte noch einmal nachsehen.
     */
    fun verify(lastLook: Boolean): Boolean {
        val rate = wanted ?: return true
        val current = screen.mode ?: return true
        if (away || requested == 0 || current.id == requested) return true
        if (screen.modes.none { it.id == requested }) return true.also { screenChanged() }
        if (!lastLook) return false
        log("$rate Hz angefordert, das Gerät bleibt aber bei ${current.rate} Hz - Anforderung zurückgenommen")
        refusals[rate] = now()
        if (memory.channelRate == rate) memory.channelRate = null
        _refusedRate.value = rate
        toSystemRate()
        return true
    }

    /** true = der Fernseher läuft in dieser Rate oder schaltet gerade um. */
    private fun show(rate: Float?, reason: String): Boolean {
        wanted = rate
        if (away) return false
        val refused = refusals[rate]?.let { now() - it < REFUSAL_MS } ?: false
        _refusedRate.value = rate.takeIf { refused }
        if (rate == null || refused) return false.also { toSystemRate() }
        val current = screen.mode ?: return false
        val mode = screen.modes.withRate(rate, current)
        if (mode == null) {
            logOnce(
                "$reason: kein Modus mit $rate Hz bei ${current.width}×${current.height} - angeboten: " +
                    screen.modes.joinToString { "${it.id}=${it.width}×${it.height}@${it.rate}" },
            )
            // Womöglich steht noch die Rate der Sender. Ein Film mit 24 Bildern ruckelt darin stärker als mit 59,94 Hz.
            toSystemRate()
            return false
        }
        // Schon angefordert: erst die gemerkte Rate vor dem Verbinden, gleich danach die Messung.
        if (mode.id == requested && mode.id == current.id) return true
        log("$reason → Modus ${mode.id} ($rate Hz), vorher Modus ${current.id} (${current.rate} Hz)")
        if (requested == 0 && memory.systemRate == null) memory.systemRate = current.rate
        requested = mode.id
        screen.request(mode.id)
        return true
    }

    /**
     * Zurück zur Rate des Systems. Ausdrücklich anfordern: "keine Vorgabe" (0) lässt Fire OS 6 einfach auf 50 Hz
     * stehen (am Stick gemessen).
     */
    private fun toSystemRate() {
        if (requested == 0) return
        requested = 0
        val current = screen.mode ?: return
        val rate = memory.systemRate ?: current.rate
        memory.systemRate = null
        val sameSize = screen.modes.filter { it.width == current.width && it.height == current.height }
        screen.request((sameSize.minByOrNull { abs(it.rate - rate) } ?: current).id)
    }

    /** Gleiche Meldung nicht bei jeder Messung erneut ins Protokoll. */
    private fun logOnce(text: String) {
        if (text == lastLogged) return
        lastLogged = text
        log(text)
    }

    private companion object {
        const val REFUSAL_MS = 30 * 60_000L
    }
}

/**
 * Welche Bildwiederholrate zu einer gemessenen Bildrate gehört; null, wenn die Messung zu keiner
 * üblichen Bildrate passt - dann lieber nichts verstellen.
 */
internal fun targetRefreshRate(fps: Float): Float? {
    val standard = STANDARD_FRAME_RATES.minBy { abs(it - fps) / it }
    if (abs(standard - fps) / standard > 0.01f) return null
    // 25 und 30 doppelt: Sendungen mit Halbbildern kommen mit 25 Zeitstempeln pro Sekunde an, zeigen
    // nach dem Deinterlacing aber 50 Bewegungsphasen - ein 25-Hz-Modus würde die Hälfte verschlucken.
    // Kinofilme (24 bzw. 23,976) dagegen in ihrer eigenen Rate.
    return when (standard) {
        25f -> 50f
        29.97f -> 59.94f
        30f -> 60f
        else -> standard
    }
}
