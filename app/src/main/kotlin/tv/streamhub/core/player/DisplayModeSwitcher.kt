package tv.streamhub.core.player

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Display
import android.view.Window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import tv.streamhub.core.diagnostics.EventLog

/**
 * Stellt den Fernseher auf die Bildwiederholrate, die zur Bildrate des Videos passt. Beide Geräte
 * laufen von sich aus mit 59,94 Hz - deutsches Fernsehen hat 50 Bilder pro Sekunde, der Bildschirm muss
 * dann jedes fünfte Bild doppelt zeigen, und Schwenks und Laufschriften ruckeln.
 *
 * Über preferredDisplayModeId statt Surface.setFrameRate: das geht ab API 23 und damit auch auf dem
 * Fire TV (Fire OS 6 = API 25), und es schaltet auch dann um, wenn der Wechsel nicht nahtlos geht
 * (HDMI synchronisiert neu, 1-2 s schwarz) - setFrameRate tut das auf Android 11 nicht.
 * Die Auflösung bleibt, wie sie ist; gesucht wird nur unter den Modi der laufenden Auflösung.
 *
 * Welche Rate wann gilt, entscheidet [RefreshRates]. Alles hier muss auf dem Haupt-Thread laufen.
 */
class DisplayModeSwitcher(private val window: Window, private val scope: CoroutineScope) {
    private val prefs = window.context.getSharedPreferences("display_mode", Context.MODE_PRIVATE)

    private val rates = RefreshRates(
        screen = object : RefreshRates.Screen {
            override val mode: ScreenMode? get() = modeOf()
            override val modes: List<ScreenMode> get() = modesOf()
            override fun request(modeId: Int) = this@DisplayModeSwitcher.request(modeId)
        },
        memory = RateMemory(prefs),
        log = { EventLog.log("bildrate", it) },
        now = SystemClock::elapsedRealtime,
    )

    /** Fire OS lässt den Fernseher in der letzten Rate stehen, auch in allen anderen Apps. Android stellt selbst zurück. */
    private val keepsLastRate = window.context.packageManager.hasSystemFeature("amazon.hardware.fire_tv")

    private var verifying: Job? = null

    private val displays = window.context.getSystemService(DisplayManager::class.java)
    private var listening = false
    private val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit

        // Die eigene Umschaltung meldet sich hier auch.
        override fun onDisplayChanged(displayId: Int) {
            if (!isSettling()) rates.screenChanged()
        }
    }

    /** Die Rate, die das Gerät zuletzt trotz Anforderung nicht eingestellt hat - für die Stream-Info. */
    val refusedRate: StateFlow<Float?> get() = rates.refusedRate

    /** Ein Video mit dieser Bildrate läuft oder startet gleich. */
    fun matchVideo(fps: Float, isChannel: Boolean) = rates.matchVideo(fps, isChannel)

    /** Gleich läuft ein Film mit noch unbekannter Bildrate. */
    fun expectFilm() = rates.expectFilm()

    /** Ein Menü ist zu sehen. [keepRate]: Es behält die Rate der Sender. */
    fun matchMenu(keepRate: Boolean) {
        rates.menusKeepRate = keepRate
        rates.matchMenu()
    }

    /** StreamHub ist (wieder) zu sehen. */
    fun enter() {
        if (!listening) displays?.registerDisplayListener(listener, null)
        listening = true
        rates.enter()
    }

    /** Der Nutzer verlässt StreamHub. Solange das Fenster noch da ist - danach gilt keine Anforderung mehr. */
    fun leave() {
        if (keepsLastRate) rates.leave(restore = true)
    }

    /** StreamHub ist nicht mehr zu sehen. */
    fun stop() {
        rates.leave(restore = false)
        verifying?.cancel()
        displays?.unregisterDisplayListener(listener)
        listening = false
    }

    private fun request(modeId: Int) {
        val switching = modeId != modeOf()?.id
        window.attributes = window.attributes.apply { preferredDisplayModeId = modeId }
        verifying?.cancel()
        if (!switching) return
        headingFor = modeId
        lastRequestAt = SystemClock.elapsedRealtime()
        // Nachgesehen wird erst, wenn HDMI wieder steht (vorher hinge die Abfrage auf dem Fire TV), und falls das
        // nur langsam geht, noch ein zweites Mal.
        verifying = scope.launch {
            delay(SETTLE_MS)
            if (rates.verify(lastLook = false)) return@launch
            delay(SECOND_LOOK_MS)
            rates.verify(lastLook = true)
        }
    }

    /**
     * Der laufende Modus. Mitten in einer Umschaltung NICHT beim Display nachfragen: Der Display-Dienst ist auf dem
     * Fire TV so lange gesperrt, jede Abfrage hielt die App dort ~6,6 s an (gemessen: 395 übersprungene Bilder).
     * Dann gilt der eben angeforderte.
     */
    private fun modeOf(): ScreenMode? {
        if (isSettling()) knownModes.firstOrNull { it.id == headingFor }?.let { return it }
        return window.decorView.display?.mode?.toScreenMode()
    }

    private fun modesOf(): List<ScreenMode> {
        if (isSettling() && knownModes.isNotEmpty()) return knownModes
        return window.decorView.display?.supportedModes.orEmpty().map { it.toScreenMode() }.also { knownModes = it }
    }

    private fun Display.Mode.toScreenMode() = ScreenMode(modeId, physicalWidth, physicalHeight, refreshRate)

    companion object {
        /**
         * Wann zuletzt umgeschaltet wurde (elapsedRealtime), wohin und unter welchen Modi. Gilt für den Fernseher,
         * nicht für ein Fenster: StreamHub kann inzwischen beendet und neu geöffnet sein.
         */
        private var lastRequestAt = 0L
        private var headingFor = 0
        private var knownModes = emptyList<ScreenMode>()

        /** So lange nach einer Umschaltung hängt auf dem Fire TV jede Abfrage beim Display (~6,6 s). */
        const val SETTLE_MS = 7_000L

        private const val SECOND_LOOK_MS = 5_000L

        /** So viel fehlt noch, bis seit der letzten Umschaltung [span] ms vergangen sind; 0 = nichts abzuwarten. */
        fun remainingOf(span: Long): Long =
            if (lastRequestAt == 0L) 0L else (lastRequestAt + span - SystemClock.elapsedRealtime()).coerceIn(0L, span)

        private fun isSettling(): Boolean = remainingOf(SETTLE_MS) > 0
    }
}

/** Liegt auf der Platte, weil StreamHub jederzeit beendet werden kann - auch mitten in einer Sendung. */
private class RateMemory(private val prefs: SharedPreferences) : RefreshRates.Memory {
    init {
        // Bis 0.9.28 blieb ein Fire TV beim Verlassen in der Rate der letzten Sendung stehen. Läuft er beim ersten
        // Start danach noch so, ist das nicht die Rate des Systems - die lag bei allen, die hier vermerkt sind, um 60 Hz.
        if (prefs.contains(KEY_OLD_MENU_MODE)) prefs.edit().remove(KEY_OLD_MENU_MODE).putFloat(KEY_SYSTEM_RATE, 59.94f).apply()
    }

    override var systemRate: Float?
        get() = prefs.getFloat(KEY_SYSTEM_RATE, 0f).takeIf { it > 0f }
        set(value) = put(KEY_SYSTEM_RATE, value)

    /** Wer hier seit [CHANNEL_RATE_MS] keinen Sender mehr sah, soll beim Öffnen auch kein schwarzes Bild sehen. */
    override var channelRate: Float?
        get() = prefs.getFloat(KEY_CHANNEL_RATE, 0f)
            .takeIf { it > 0f && System.currentTimeMillis() - prefs.getLong(KEY_CHANNEL_RATE_AT, 0L) in 0..CHANNEL_RATE_MS }
        set(value) {
            put(KEY_CHANNEL_RATE, value)
            prefs.edit().putLong(KEY_CHANNEL_RATE_AT, System.currentTimeMillis()).apply()
        }

    private fun put(key: String, value: Float?) {
        prefs.edit().apply { if (value == null) remove(key) else putFloat(key, value) }.apply()
    }

    private companion object {
        const val KEY_SYSTEM_RATE = "system_rate"
        const val KEY_CHANNEL_RATE = "channel_rate"
        const val KEY_CHANNEL_RATE_AT = "channel_rate_at"
        const val KEY_OLD_MENU_MODE = "menu_mode_id"
        const val CHANNEL_RATE_MS = 14 * 24 * 60 * 60_000L
    }
}
