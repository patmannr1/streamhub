package tv.streamhub.feature.player

/**
 * Erkennt, dass eine Live-Variante gerade nicht rund läuft: Sie spielt zwar, hält aber immer wieder an. Dann lohnt der
 * Wechsel auf eine andere Variante desselben Senders - die kommt meist von einem anderen Server des Anbieters.
 *
 * Gehäuft heißt: innerhalb von [windowMs] mindestens [maxEvents] Aussetzer (gepuffert, neu verbunden oder Stücke
 * verpasst), oder das Bild stand zusammen [maxStallMs] lang. Einzelne Aussetzer alle paar Minuten gehören bei vielen
 * Anbietern dazu, dafür wird nicht umgeschaltet. Bekommt die Ereignisse vom [ReceptionMeter].
 *
 * Verliert das Gerät kurz die HDMI-Verbindung (Soundbar oder Fernseher aus- und eingeschaltet), hält der Player auch an -
 * dafür kann die Variante nichts ([onDisplayReconnect]).
 */
internal class RoughPatch(
    private val windowMs: Long = 120_000,
    private val maxEvents: Int = 3,
    private val maxStallMs: Long = 25_000,
    private val displaySettleMs: Long = 10_000,
) {
    private class Trouble(val at: Long, val stallMs: Long)

    private val recent = ArrayDeque<Trouble>()
    private var warmupSeen = false
    private var displaySettlesAt = Long.MIN_VALUE

    /** Neues Ereignis; true = es häuft sich, jetzt wechseln. */
    fun onEvent(kind: String, seconds: Double, now: Long): Boolean {
        if (now < displaySettlesAt) return false
        // In der ersten Minute ist ein kurzer Halt normal (der Vorrat baut sich erst auf) - der zweite zählt.
        if (kind == "anlauf" && !warmupSeen) {
            warmupSeen = true
            return false
        }
        recent.addLast(Trouble(now, (seconds * 1000).toLong()))
        while (recent.isNotEmpty() && now - recent.first().at > windowMs) recent.removeFirst()
        return recent.size >= maxEvents || recent.sumOf { it.stallMs } >= maxStallMs
    }

    /**
     * HDMI getrennt oder wieder verbunden: was eben stockte, zählt nicht, und die nächsten Sekunden auch nicht. Am
     * 20.12.2026 wechselte die Quelle grundlos, weil die Soundbar neu gestartet wurde (2 von 3 Aussetzern).
     */
    fun onDisplayReconnect(now: Long) {
        recent.removeAll { now - it.at <= displaySettleMs }
        displaySettlesAt = now + displaySettleMs
    }

    /** "3 Aussetzer in 2 Minuten" - fürs Protokoll. */
    fun describe(): String = "${recent.size} Aussetzer in ${windowMs / 60_000} Minuten, Bild stand ${recent.sumOf { it.stallMs } / 1000} s"

    fun clear() = recent.clear()
}

/**
 * Die nächste Variante beim Ausweichen, [ids] in Qualitätsreihenfolge. [failed] spielten in dieser Sitzung gar nicht,
 * [rough] stockten nur.
 *
 * Spielt die laufende nicht mehr ([broken]), ist eine stockende besser als nichts. Stockt sie selbst nur, kommt keine in
 * Frage, die vorhin schon stockte - sonst ginge es hin und her; dann lieber bleiben (null).
 */
internal fun nextVariant(ids: List<Int>, current: Int?, failed: Set<Int>, rough: Set<Int>, broken: Boolean): Int? {
    val usable = ids.filter { it != current && it !in failed }
    return usable.firstOrNull { it !in rough } ?: usable.firstOrNull().takeIf { broken }
}
