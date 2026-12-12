package tv.streamhub.core.remote

import tv.streamhub.core.livetv.ChannelGrouping
import java.util.Locale
import kotlin.math.min

// Texte für die Sprachausgabe: Hermes liest die Quittungen vor, "DE: ZDF HD" klänge dort wie
// "D E Doppelpunkt ZDF H D".

private val countryPrefix = Regex("""^\|?[A-Za-z]{2,3}\s*[:|]\s*""")
private val qualitySuffix = Regex("""(\s+(HD|FHD|UHD|SD|HEVC|H265|4K|RAW|HQ))+$""", RegexOption.IGNORE_CASE)

/** "DE: Das Erste HD (Sat)" → "Das Erste". */
fun spokenChannelName(name: String): String =
    ChannelGrouping.baseName(name).replace(countryPrefix, "").replace(qualitySuffix, "").trim().ifEmpty { name }

private val bracketYear = Regex("""\s*[(\[]\s*(?:19|20)\d{2}\s*[)\]]""")
private val releaseTail = Regex("""\s+(4K|UHD|FHD|HD|SD|1080p|720p|2160p|HEVC|MULTI)\b.*$""", RegexOption.IGNORE_CASE)

/** "DE: Dune: Part Two (2024) 4K" → "Dune: Part Two" - das Jahr nennt der Aufrufer selbst, wenn er es hat. */
fun spokenTitle(name: String): String =
    name.replace(countryPrefix, "").replace(bracketYear, "").replace(releaseTail, "").trim().ifEmpty { name }

/** "Ich spiele Dark, Staffel 2, Folge 3: Lügen, weiter ab Minute 12." */
fun spokenEpisode(series: String, season: Int?, episode: Int?, episodeTitle: String?, resumeMs: Long): String = buildString {
    append("Ich spiele ").append(series)
    if (season != null && episode != null) append(", Staffel ").append(season).append(", Folge ").append(episode)
    episodeTitle?.trim()?.takeIf { it.isNotEmpty() && !it.equals(series, ignoreCase = true) }?.let { append(": ").append(it) }
    if (resumeMs > 60_000) append(", weiter ab Minute ").append(resumeMs / 60_000)
    append('.')
}

/** 30_000 → "30 Sekunden", 300_000 → "5 Minuten". */
fun spokenDuration(ms: Long): String {
    val seconds = (ms + 500) / 1000
    if (seconds < 90) return if (seconds == 1L) "eine Sekunde" else "$seconds Sekunden"
    val minutes = (seconds + 30) / 60
    return if (minutes == 1L) "eine Minute" else "$minutes Minuten"
}

/**
 * Titel aus Sprache gegen Katalogtitel abgleichen ("Dune Part Two" gegen "DE: Dune: Part Two (2024) 4K").
 * Bewusst einfach: gleiche Wörter zählen, ganzer Titel schlägt Anfang, Anfang schlägt Erwähnung.
 */
object TitleMatch {
    private val numberWords = mapOf(
        "zwei" to "2", "drei" to "3", "vier" to "4", "fünf" to "5", "sechs" to "6", "sieben" to "7",
        "acht" to "8", "neun" to "9", "zehn" to "10", "ii" to "2", "iii" to "3", "iv" to "4",
    )
    private val yearInBrackets = Regex("""[(\[]\s*((?:19|20)\d{2})\s*[)\]]""")
    private val trailingYear = Regex("""\s((?:19|20)\d{2})\s*$""")
    private val releaseTags = Regex("""\b(4k|uhd|fhd|hd|sd|1080p|720p|2160p|hevc|h265|multi|dual|omu|subbed)\b""")

    fun normalize(text: String): String =
        text.lowercase(Locale.GERMAN)
            .replace(countryPrefix, "")
            .replace(yearInBrackets, " ")
            .replace("ß", "ss")
            .replace(releaseTags, " ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { numberWords[it] ?: it }

    /** Jahreszahl aus "Dune (2021)" oder "Dune 2021" - für "den Film von 2021". */
    fun year(text: String): Int? =
        (yearInBrackets.find(text) ?: trailingYear.find(text))?.groupValues?.get(1)?.toIntOrNull()

    /** 0 = passt nicht, 100 = gleicher Titel. */
    fun score(query: String, title: String): Int {
        val q = normalize(query)
        val t = normalize(title)
        if (q.isEmpty() || t.isEmpty()) return 0
        if (q == t) return 100
        if (t.startsWith("$q ")) return 80 - min(20, (t.length - q.length) / 3)
        if (q.startsWith("$t ")) return 60
        if (" $t ".contains(" $q ")) return 55
        val queryWords = q.split(' ').toSet()
        val titleWords = t.split(' ').toSet()
        val common = queryWords.intersect(titleWords).size
        if (common == 0) return 0
        return 40 * common / queryWords.size + 10 * common / titleWords.size
    }
}
