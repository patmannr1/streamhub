package tv.streamhub.core.designsystem

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Endet um 22:14" - wann ein Film zu Ende ist, wenn man jetzt startet bzw. weiterschaut. Nach
 * Mitternacht mit Zusatz ("Endet um 00:40 (morgen)"), damit man sich nicht verrechnet.
 */
fun endsAtLabel(remainingMs: Long, now: Long = System.currentTimeMillis(), prefix: String = "Endet um"): String? {
    if (remainingMs <= 0) return null
    val end = now + remainingMs
    val time = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(end))
    val nextDay = SimpleDateFormat("yyyyMMdd", Locale.GERMANY).let { it.format(Date(end)) != it.format(Date(now)) }
    return "$prefix $time" + if (nextDay) " (morgen)" else ""
}

private val HMS = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""")
private val MINUTES = Regex("""(\d+)\s*(?:min|m\b)""", RegexOption.IGNORE_CASE)

/**
 * Laufzeit aus der Anbieter-Angabe: "01:34:00", "94:00" (Minuten:Sekunden kommt dort nicht vor -
 * zwei Teile sind Stunden:Minuten) oder "94 min". null, wenn nichts Brauchbares drinsteht.
 */
fun parseDurationMs(duration: String?): Long? {
    val text = duration?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    HMS.matchEntire(text)?.let { match ->
        val hours = match.groupValues[1].toLong()
        val minutes = match.groupValues[2].toLong()
        val seconds = match.groupValues[3].toLongOrNull() ?: 0L
        return ((hours * 60 + minutes) * 60 + seconds) * 1000
    }
    MINUTES.find(text)?.let { return it.groupValues[1].toLong() * 60_000 }
    return null
}
