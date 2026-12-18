package tv.streamhub.core.festive

import java.util.Calendar
import java.util.GregorianCalendar

/** Feste, zu denen Startseite und Bildschirmschoner geschmückt werden. */
enum class Festival(val label: String) {
    CHRISTMAS("Weihnachten"),
    NEW_YEAR("Silvester"),
    EASTER("Ostern"),
    ;

    companion object {
        /**
         * Das Fest an diesem Tag: 1. Advent bis 26.12., 31.12. bis 1.1., Karfreitag bis Ostermontag.
         * Kein java.time: minSdk 24 ohne Desugaring.
         */
        fun on(date: Calendar): Festival? {
            val year = date.get(Calendar.YEAR)
            val month = date.get(Calendar.MONTH)
            val day = date.get(Calendar.DAY_OF_MONTH)
            if ((month == Calendar.DECEMBER && day == 31) || (month == Calendar.JANUARY && day == 1)) return NEW_YEAR
            val dayOfYear = date.get(Calendar.DAY_OF_YEAR)
            val christmasEnd = GregorianCalendar(year, Calendar.DECEMBER, 26).get(Calendar.DAY_OF_YEAR)
            if (dayOfYear in firstAdvent(year).get(Calendar.DAY_OF_YEAR)..christmasEnd) return CHRISTMAS
            val easter = easterSunday(year).get(Calendar.DAY_OF_YEAR)
            if (dayOfYear in easter - 2..easter + 1) return EASTER
            return null
        }

        /** Vierter Sonntag vor dem 25. Dezember (immer zwischen 27.11. und 3.12.). */
        fun firstAdvent(year: Int): Calendar = GregorianCalendar(year, Calendar.NOVEMBER, 27).apply {
            while (get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY) add(Calendar.DAY_OF_MONTH, 1)
        }

        /** Ostersonntag nach der gregorianischen Osterformel (Meeus/Jones/Butcher). */
        fun easterSunday(year: Int): Calendar {
            val a = year % 19
            val b = year / 100
            val c = year % 100
            val d = b / 4
            val e = b % 4
            val g = (b - (b + 8) / 25 + 1) / 3
            val h = (19 * a + b - d - g + 15) % 30
            val l = (32 + 2 * e + 2 * (c / 4) - h - c % 4) % 7
            val m = (a + 11 * h + 22 * l) / 451
            val n = h + l - 7 * m + 114
            return GregorianCalendar(year, n / 31 - 1, n % 31 + 1)
        }
    }
}

/** Neujahrsgruß auf der Startseite nur kurz nach Mitternacht, im Bildschirmschoner den ganzen 1. Januar. */
private const val GREETING_MINUTES = 15

/** Was gerade zu schmücken ist. [newYear] = Jahreszahl für den Gruß, sonst null. */
data class FestiveMoment(val festival: Festival, val newYear: Int? = null, val justAfterMidnight: Boolean = false) {
    companion object {
        fun at(date: Calendar): FestiveMoment? {
            val festival = Festival.on(date) ?: return null
            val isNewYearsDay = date.get(Calendar.DAY_OF_YEAR) == 1
            return FestiveMoment(
                festival = festival,
                newYear = date.get(Calendar.YEAR).takeIf { isNewYearsDay },
                justAfterMidnight = isNewYearsDay && date.get(Calendar.HOUR_OF_DAY) == 0 && date.get(Calendar.MINUTE) < GREETING_MINUTES,
            )
        }

        /** Vorschau aus den Einstellungen: Silvester samt Gruß fürs kommende Jahr. */
        fun preview(festival: Festival, now: Calendar = Calendar.getInstance()): FestiveMoment =
            if (festival == Festival.NEW_YEAR) {
                val newYearsDay = now.get(Calendar.DAY_OF_YEAR) == 1
                FestiveMoment(festival, now.get(Calendar.YEAR) + if (newYearsDay) 0 else 1, justAfterMidnight = true)
            } else {
                FestiveMoment(festival)
            }
    }
}
