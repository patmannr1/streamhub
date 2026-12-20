package tv.streamhub.core.player

/**
 * Schlaf-Timer: beendet die Wiedergabe zu einer Zeit oder wenn der laufende Film bzw. die Folge zu Ende
 * ist. Das Gerät selbst ausschalten darf eine App nicht - ohne Wiedergabe geht es aber von allein in den
 * Ruhezustand, so wie es in seinen Einstellungen steht.
 */
sealed interface SleepTimer {
    /**
     * [deadline] in SystemClock.elapsedRealtime (läuft auch im Schlaf weiter und springt nicht mit der
     * Uhrzeit). [minutes] = gewählte Dauer für den Haken im Menü, null = Ende der Sendung.
     */
    data class At(val deadline: Long, val minutes: Int?) : SleepTimer {
        /** Angefangene Minuten zählen voll - "Aus in 1 Min" statt "in 0 Min". */
        fun minutesLeft(now: Long): Int = ((deadline - now).coerceAtLeast(0) / 60_000.0).let { kotlin.math.ceil(it).toInt() }

        fun phase(now: Long): Phase {
            val left = deadline - now
            return when {
                // Weit darüber: das Gerät hat geschlafen. Wer es morgens einschaltet, will weitersehen.
                left < -MISSED_MS -> Phase.Missed
                left <= 0 -> Phase.Due
                left <= WARNING_MS -> Phase.Warning(((left + 999) / 1000).toInt())
                else -> Phase.Waiting((left - WARNING_MS).coerceAtMost(CHECK_MS))
            }
        }
    }

    data object EndOfItem : SleepTimer

    sealed interface Phase {
        /** Frühestens nach [checkInMs] wieder nachsehen. */
        data class Waiting(val checkInMs: Long) : Phase
        data class Warning(val seconds: Int) : Phase
        data object Due : Phase
        data object Missed : Phase
    }

    companion object {
        val CHOICES_MIN = listOf(30, 60, 90)
        const val EXTEND_MIN = 30
        /** So lange vorher erscheint der Hinweis. */
        const val WARNING_MS = 60_000L
        private const val MISSED_MS = 60_000L
        /** Regelmäßig nachsehen statt einmal lange warten: im Tiefschlaf bleibt die Wartezeit stehen. */
        private const val CHECK_MS = 15_000L
        /** Sendungen enden selten pünktlich - so lange nach dem Ende laut Programm ist Schluss. */
        private const val PROGRAM_OVERRUN_MS = 2 * 60_000L

        fun inMinutes(minutes: Int, now: Long): At = At(now + minutes * 60_000L, minutes)

        /** Zum Ende einer Live-Sendung; [endMillis] und [wallClock] in Uhrzeit. null = sie ist schon vorbei. */
        fun afterProgram(endMillis: Long, wallClock: Long, now: Long): At? =
            (endMillis + PROGRAM_OVERRUN_MS - wallClock).takeIf { endMillis > wallClock }?.let { At(now + it, minutes = null) }
    }
}

/** Schlaf-Timer, wie ihn der Player braucht. Der Timer selbst gilt über Senderwechsel und Folgen hinweg. */
class SleepControl(
    val timer: SleepTimer?,
    /** Nur in der letzten Minute: Sekunden bis zum Ende. */
    val secondsLeft: Int?,
    val onSet: (SleepTimer?) -> Unit,
    /** Der Film bzw. die Folge ist zu Ende ([SleepTimer.EndOfItem]). */
    val onItemEnded: () -> Unit,
)
