package tv.streamhub.core.player

import android.content.Context
import android.os.SystemClock
import android.view.Display
import android.view.Window
import tv.streamhub.core.diagnostics.EventLog
import kotlin.math.abs

private const val MENU_MIN_HZ = 59f
private const val KEY_MENU_MODE = "menu_mode_id"

/** Bildraten, die im Fernsehen und bei Filmen vorkommen. */
private val STANDARD_FRAME_RATES = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

/**
 * Stellt den Fernseher auf die Bildwiederholrate, die zur Bildrate des Videos passt. Beide Geräte
 * laufen im Menü mit 59,94 Hz - deutsches Fernsehen hat 50 Bilder pro Sekunde, der Bildschirm muss
 * dann jedes fünfte Bild doppelt zeigen, und Schwenks und Laufschriften ruckeln.
 *
 * Über preferredDisplayModeId statt Surface.setFrameRate: das geht ab API 23 und damit auch auf dem
 * Fire TV (Fire OS 6 = API 25), und es schaltet auch dann um, wenn der Wechsel nicht nahtlos geht
 * (HDMI synchronisiert neu, 1-2 s schwarz) - setFrameRate tut das auf Android 11 nicht.
 * Die Auflösung bleibt, wie sie ist; gesucht wird nur unter den Modi der laufenden Auflösung.
 */
class DisplayModeSwitcher(private val window: Window) {
    private var requestedModeId = 0

    private var lastLogged: String? = null

    /** Rate des angeforderten Modus - erspart beim nächsten Aufruf mit derselben Rate jede Display-Abfrage. */
    private var requestedRate = 0f

    /** Gleiche Meldung nicht bei jeder Messung erneut ins Protokoll. */
    private fun logOnce(text: String) {
        if (text == lastLogged) return
        lastLogged = text
        EventLog.log("bildrate", text)
    }

    /** Modus vor der ersten Umschaltung (das Menü, meist 59,94 Hz) - dorthin geht es beim Verlassen zurück. */
    private var originalModeId = 0

    /**
     * Muss auf dem Haupt-Thread laufen. Ohne passenden Modus bleibt alles, wie es ist.
     * true = es wird jetzt umgeschaltet (HDMI synchronisiert neu, der Ton fehlt ~1 s).
     */
    fun matchFrameRate(fps: Float): Boolean {
        val target = targetRefreshRate(fps) ?: return false.also { logOnce("$fps fps: keine übliche Bildrate, nichts verstellt") }
        // Schon angefordert (die gemerkte Rate vor dem Verbinden, gleich danach die Messung): NICHT beim
        // Display nachfragen. Der Display-Dienst ist auf dem Fire TV während der HDMI-Umstellung
        // gesperrt - jede Abfrage hielt die App dort ~6,6 s an (gemessen: 395 übersprungene Bilder).
        if (requestedModeId != 0 && target == requestedRate) return false
        val display = window.decorView.display ?: return false
        val current = display.mode
        val mode = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            // 0,05 % trennt 23,976 von 24 und 59,94 von 60 (die liegen 0,1 % auseinander).
            .firstOrNull { abs(it.refreshRate - target) / target < 0.0005f }
            ?: return false.also {
                logOnce(
                    "$fps fps: kein Modus mit $target Hz bei ${current.physicalWidth}×${current.physicalHeight} - angeboten: " +
                        display.supportedModes.joinToString { "${it.modeId}=${it.physicalWidth}×${it.physicalHeight}@${it.refreshRate}" },
                )
            }
        if (mode.modeId == requestedModeId) return false
        EventLog.log("bildrate", "$fps fps → Modus ${mode.modeId} ($target Hz), vorher Modus ${current.modeId} (${current.refreshRate} Hz)")
        // Läuft der Fernseher ohnehin schon so (Menü in derselben Rate), gibt es nichts umzuschalten.
        val switching = mode.modeId != current.modeId
        if (originalModeId == 0) originalModeId = menuModeId(display, current)
        requestedModeId = mode.modeId
        requestedRate = target
        if (switching) lastRequestAt = SystemClock.elapsedRealtime()
        window.attributes = window.attributes.apply { preferredDisplayModeId = mode.modeId }
        return switching
    }

    /**
     * Der Modus des Menüs. Läuft der Fernseher gerade mit Menü-Rate (59,94/60 Hz), ist es der laufende
     * - der wird gemerkt. Sonst hängt er noch von früher auf einer Sendungsrate (Fire OS schaltete
     * nie zurück): dann der gemerkte, ersatzweise 59,94 Hz in derselben Auflösung.
     */
    private fun menuModeId(display: Display, current: Display.Mode): Int {
        val prefs = window.context.getSharedPreferences("display_mode", Context.MODE_PRIVATE)
        if (current.refreshRate >= MENU_MIN_HZ) {
            prefs.edit().putInt(KEY_MENU_MODE, current.modeId).apply()
            return current.modeId
        }
        val stored = prefs.getInt(KEY_MENU_MODE, 0)
        if (display.supportedModes.any { it.modeId == stored }) return stored
        return display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight && it.refreshRate >= MENU_MIN_HZ }
            .minByOrNull { abs(it.refreshRate - 59.94f) }
            ?.modeId ?: current.modeId
    }

    /**
     * Zurück zum Modus von vorher - beim Verlassen des Players. Ausdrücklich anfordern: "keine
     * Vorgabe" (0) lässt Fire OS 6 einfach auf 50 Hz stehen (am Stick gemessen), das Menü lief dann
     * weiter mit der Bildrate der letzten Sendung.
     */
    fun reset() {
        if (requestedModeId == 0) return
        requestedModeId = 0
        val back = originalModeId
        originalModeId = 0
        lastRequestAt = SystemClock.elapsedRealtime()
        window.attributes = window.attributes.apply { preferredDisplayModeId = back }
    }

    companion object {
        /**
         * Wann zuletzt umgeschaltet wurde (elapsedRealtime). Wer außerhalb der Wiedergabe beim Display
         * nachfragt (Statusseite), wartet [SETTLE_MS] ab - während der HDMI-Umstellung hängt jede
         * Abfrage auf dem Fire TV ~6,6 s.
         */
        @Volatile var lastRequestAt = 0L
            private set

        const val SETTLE_MS = 7_000L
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
