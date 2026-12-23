package tv.streamhub.core.player

/**
 * Sammelt beim Live-Bild unbemerkt Vorrat.
 *
 * Viele Anbieter geben immer nur das jüngste Stück heraus. Der Player hat dann nie mehr als dieses eine, und kommt das
 * nächste zu spät, steht das Bild. Schneller laden geht nicht, es gibt ja noch nichts - wohl aber eine Spur langsamer
 * abspielen: Bei [SLOW] kommen in fünf bis sechs Minuten zehn Sekunden zusammen. Danach geht es normal weiter, bis der
 * Vorrat wieder schrumpft.
 *
 * Gemessen wird der niedrigste Stand der letzten [WINDOW_MS]: Der Vorrat springt mit jedem Stück hoch und läuft bis zum
 * nächsten leer, erst der Tiefpunkt zeigt, wie viel Verspätung er auffangen kann.
 *
 * Ohne Android, damit sich der Ablauf mit gestellter Uhr prüfen lässt.
 */
internal class LiveReserve {
    private class Sample(val at: Long, val bufferedMs: Long)

    private val samples = ArrayDeque<Sample>()
    private var startedAt = 0L
    private var lastAt = 0L
    private var gainedMs = 0.0
    private var fullTicks = 0
    private var fullAt = 0L

    var speed = NORMAL
        private set

    /**
     * Etwa jede Sekunde aufrufen, solange [playing] (angehalten oder gepuffert zählt nicht).
     *
     * @param bufferedMs Vorrat im Player
     * @param full beim Anbieter liegt schon das nächste Stück, der Player lädt es aber nicht: sein Speicher ist voll
     * @param possible ob sich das Tempo bei diesem Sender ändern lässt (nicht bei durchgereichtem Dolby-Ton)
     * @return das Tempo für die nächste Sekunde
     */
    fun onTick(now: Long, bufferedMs: Long, full: Boolean, playing: Boolean, possible: Boolean): Float {
        if (!playing) {
            lastAt = 0L
            return speed
        }
        if (startedAt == 0L) startedAt = now
        if (lastAt > 0L) gainedMs += (now - lastAt) * (1.0 - speed)
        lastAt = now
        samples.addLast(Sample(now, bufferedMs))
        while (now - samples.first().at > WINDOW_MS) samples.removeFirst()

        // Einmal kann Zufall sein, gerade kam die neue Liste.
        fullTicks = if (full) fullTicks + 1 else 0
        if (fullTicks >= 2) fullAt = now

        val low = samples.minOf { it.bufferedMs }
        speed = when {
            !possible || now - startedAt < SETTLE_MS -> NORMAL
            // Mehr passt nicht hinein (UHD). Langsamer hieße nur, immer weiter hinter dem Anbieter zurückzubleiben.
            fullAt > 0L && now - fullAt < FULL_REST_MS -> NORMAL
            low >= TARGET_MS -> NORMAL
            low < REFILL_BELOW_MS -> SLOW
            else -> speed
        }
        return speed
    }

    /** "11 s Vorrat aufgebaut" - fürs Protokoll; null = nichts gewonnen. */
    fun summary(): String? = (gainedMs / 1000).toInt().takeIf { it > 0 }?.let { "$it s Vorrat aufgebaut" }

    companion object {
        const val NORMAL = 1f

        /** Drei Prozent: Dieselbe Grenze nimmt ExoPlayer für sein eigenes Nachregeln, der Ton behält seine Höhe. */
        const val SLOW = 0.97f
        const val TICK_MS = 1_000L

        /** So viel soll selbst kurz vor dem nächsten Stück noch da sein. */
        const val TARGET_MS = 10_000L
        const val REFILL_BELOW_MS = 6_000L

        /** Zwei Stücke zu zehn Sekunden und etwas Luft. */
        const val WINDOW_MS = 25_000L

        /** Beim Durchschalten nichts verstellen, und die Umschaltung der Bildrate abwarten. */
        const val SETTLE_MS = 10_000L
        private const val FULL_REST_MS = 5 * 60_000L
    }
}
