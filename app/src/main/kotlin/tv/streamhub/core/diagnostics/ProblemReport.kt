package tv.streamhub.core.diagnostics

/** Letzter Absturz: wann und was (mit Version, siehe EventLog). */
data class LastCrash(val at: Long, val text: String)

/**
 * Text für "Problem melden". Er ist dafür gedacht, bei fremden Leuten oder öffentlich auf GitHub zu
 * landen - deshalb kommt nichts hinein, was Zugang, Anbieter oder Sehgewohnheiten verrät: keine
 * Adressen, Rechnernamen, Benutzer, Passwörter und keine Titel.
 */
object ProblemReport {

    /**
     * [facts] = Bezeichnung zu Wert (Gerät, Version …), [log] = (Zeit, Art, Text), neueste zuerst.
     * [secrets] = was auf diesem Gerät eingetragen ist (siehe [secretsOf]) und nirgends stehen darf.
     */
    fun build(
        facts: List<Pair<String, String>>,
        crash: Pair<String, String>?,
        log: List<Triple<String, String, String>>,
        secrets: Collection<String>,
    ): String {
        val clean = cleaner(secrets)
        return buildString {
            append("Was ist passiert?\n\n(Bitte hier kurz beschreiben: Was hast du gemacht, was ist passiert, was hättest du erwartet?)\n\n")
            append("```\n")
            facts.forEach { (label, value) -> append("$label: ${clean(value)}\n") }
            append("\nLetzter Absturz: ")
            append(if (crash == null) "keiner\n" else "${crash.first}\n${clean(crash.second)}\n")
            append("\nLetzte Meldungen (neueste zuerst):\n")
            if (log.isEmpty()) append("keine\n")
            log.forEach { (time, kind, text) -> append("$time $kind: ${clean(text).take(MAX_LINE)}\n") }
            append("```\n")
        }
    }

    /** Alles Geheime aus einer Adresse oder Eingabe: das Ganze und seine Teile (Rechner, Pfadstücke, Werte). */
    fun secretsOf(vararg values: String?): Set<String> = values.filterNotNull().flatMapTo(mutableSetOf()) { value ->
        val parts = value.substringAfter("://").split('/', '\\', '?', '&', '=', '@')
        val host = parts.first().substringBefore(':')
        (listOf(value, host) + parts).filter { it.length >= MIN_SECRET && it.lowercase() !in HARMLESS }
    }

    /** Entfernt [secrets] und alles, was nach Adresse, Rechnername oder Titel aussieht. */
    fun cleaner(secrets: Collection<String>): (String) -> String {
        val known = secrets.filter { it.length >= MIN_SECRET }.distinct().sortedByDescending { it.length }
            // Kurze Namen ("max") nur als ganzes Wort - sonst würde aus "maximal" Buchstabensalat.
            .map { Regex(if (it.length < WHOLE_WORD_BELOW) "(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])" else Regex.escape(it), RegexOption.IGNORE_CASE) }
        return { text ->
            var result = EventLog.redact(text)
            result = URL.replace(result) { m -> "${m.groupValues[1]}://***" + EXTENSION.find(m.value.substringAfter("://").substringAfter('/', ""))?.value.orEmpty() }
            result = TITLE.replace(result, "„…“")
            result = UNC.replace(result, "***")
            known.forEach { result = it.replace(result, "***") }
            result = HOST.replace(result) { m -> "${m.groupValues[1]}***" }
            IP.replace(result, "***")
        }
    }

    private const val MAX_LINE = 600
    private const val MIN_SECRET = 3
    private const val WHOLE_WORD_BELOW = 6
    /** Pfadstücke, die in jeder Adresse vorkommen und nichts verraten. */
    private val HARMLESS = setOf(
        "http", "https", "get.php", "xmltv.php", "type", "m3u", "m3u8", "m3u_plus", "output", "username", "password", "www", "com",
        "live", "movie", "series", "timeshift", "epg.xml", "epg.xml.gz", "playlist.m3u", "liste.m3u",
    )

    private val URL = Regex("""\b([a-z][a-z0-9+.-]{1,10})://[^\s"“”„<>)\]]+""", RegexOption.IGNORE_CASE)
    private val EXTENSION = Regex("""\.[a-z0-9]{2,4}$""", RegexOption.IGNORE_CASE)
    private val TITLE = Regex("„[^“]*“")
    private val UNC = Regex("""\\\\[^\s"]+""")
    /** So nennen Java und OkHttp Rechner in Fehlermeldungen: "Unable to resolve host "x"", "Failed to connect to x/1.2.3.4:80". */
    private val HOST = Regex("""((?:\bhost\s+"?|\bconnect to\s+|\bhostname\s+"?|UnknownHostException:\s+(?!Unable)))[^\s",;)]+""", RegexOption.IGNORE_CASE)
    /** IPv4, IPv6 und MAC-Adressen; Uhrzeiten haben nur zwei Doppelpunkte. */
    private val IP = Regex("""\b\d{1,3}(?:\.\d{1,3}){3}\b|\b(?:[0-9a-f]{1,4}:){3,7}[0-9a-f]{0,4}|\b[0-9a-f]{4}::[0-9a-f:]+""", RegexOption.IGNORE_CASE)
}
