package tv.streamhub.core.livetv

import android.content.Context
import tv.streamhub.core.provider.ProviderIds

/** Warum der Player eine Variante des Senders verlässt. */
enum class VariantTrouble {
    /** Der Anbieter antwortet, aber mit nichts Brauchbarem (Serverfehler, kein Videostrom, stehende Liste). */
    BROKEN,

    /** Keine Antwort oder abgelehnt - das kann genauso an der Leitung oder am Konto liegen. */
    UNCLEAR,

    /** Spielt, stockt aber ständig. */
    ROUGH,
}

/** HTTP-Antworten, mit denen Anbieter auch "zu viele Verbindungen" oder "Konto abgelaufen" sagen. */
fun refusesConnection(httpStatus: Int): Boolean = httpStatus in 400..499 || httpStatus == 503 || httpStatus == 509

/**
 * Welche der gescheiterten Varianten selbst schuld waren. Gefragt wird erst, wenn danach eine andere läuft. Blieb
 * mehr als eine ohne klare Antwort, war eher das Netz weg oder die Verbindung noch belegt - dann keine von diesen.
 */
fun blamedVariants(failed: Set<Int>, unclear: Set<Int>): Set<Int> = if (unclear.size > 1) failed - unclear else failed

/** So lange wird eine Variante übergangen, und zum wievielten Mal in Folge. */
internal data class VariantPause(val until: Long, val strikes: Int) {

    /** Die Obergrenze fängt eine verstellte Uhr ab (Fire TV nach einem Stromausfall). */
    fun isActive(now: Long): Boolean = now < until && until - now <= PAUSES_MS.last()

    override fun toString(): String = "$until|$strikes"

    companion object {
        private const val HOUR_MS = 60L * 60 * 1000
        private const val DAY_MS = 24 * HOUR_MS

        /**
         * Erst kurz: Anbieter reparieren vieles innerhalb von Stunden, und wer übergeht, sieht so lange die
         * zweitbeste Qualität. Fällt dieselbe Variante beim nächsten Versuch wieder aus, wird es länger.
         */
        private val PAUSES_MS = longArrayOf(3 * HOUR_MS, DAY_MS, 3 * DAY_MS, 7 * DAY_MS)

        /** So lange nach Ablauf zählt der nächste Ausfall noch als "wieder". */
        private const val MEMORY_MS = 14 * DAY_MS

        fun isOutdated(pause: VariantPause, now: Long): Boolean = now - pause.until > MEMORY_MS

        /** Die Variante hat gerade nicht gespielt; [previous] = was darüber schon gemerkt ist. */
        fun next(previous: VariantPause?, now: Long): VariantPause {
            // Noch gar nicht wieder an der Reihe (als letzter Ausweg versucht): kein neuer Ausfall.
            if (previous != null && previous.isActive(now)) return previous
            val strikes = if (previous == null || isOutdated(previous, now) || previous.until > now) 1 else previous.strikes + 1
            return VariantPause(now + PAUSES_MS[(strikes - 1).coerceIn(PAUSES_MS.indices)], strikes)
        }

        fun parse(text: String?): VariantPause? {
            val parts = text?.split('|') ?: return null
            return VariantPause(parts[0].toLongOrNull() ?: return null, parts.getOrNull(1)?.toIntOrNull() ?: return null)
        }
    }
}

/**
 * Varianten, die zuletzt nicht spielten. Der Player weicht dann auf eine andere desselben Senders aus - und fängt
 * beim nächsten Mal gleich mit ihr an, statt erst wieder an der kaputten zu scheitern: das kostet jedes Mal
 * 2 bis 6 Sekunden ohne Bild, bei toten Servern bis zu 19.
 *
 * Nur auf Zeit (siehe [VariantPause]); die eigene Wahl im Qualitäts-Menü bleibt, was sie ist. Pro Gerät.
 */
class BrokenVariants(context: Context) {
    private val prefs = context.getSharedPreferences("broken_variants", Context.MODE_PRIVATE)

    fun isBroken(streamId: Int): Boolean = pauseOf(streamId)?.isActive(System.currentTimeMillis()) == true

    fun mark(streamIds: Collection<Int>) {
        if (streamIds.isEmpty()) return
        val now = System.currentTimeMillis()
        val outdated = prefs.all.filterValues { value -> VariantPause.parse(value as? String)?.let { VariantPause.isOutdated(it, now) } != false }.keys
        prefs.edit().apply {
            outdated.forEach(::remove)
            streamIds.forEach { putString(keyOf(it), VariantPause.next(pauseOf(it), now).toString()) }
        }.apply()
    }

    /** Sie läuft (wieder), oder jemand will sie ausdrücklich. */
    fun clear(streamId: Int) {
        if (prefs.contains(keyOf(streamId))) prefs.edit().remove(keyOf(streamId)).apply()
    }

    /** Der Anbieter auf [slot] ist entfernt - seine Nummern bekommt vielleicht einmal ein anderer. */
    fun forget(slot: Int) {
        val keys = prefs.all.keys.filter { ProviderIds.slotOfKey(it) == slot }
        prefs.edit().apply { keys.forEach(::remove) }.apply()
    }

    private fun pauseOf(streamId: Int): VariantPause? = VariantPause.parse(prefs.getString(keyOf(streamId), null))

    private fun keyOf(streamId: Int) = "live_$streamId"
}
