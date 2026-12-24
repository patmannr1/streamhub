package tv.streamhub.core.description

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Ein Titel, wie er bei Wikipedia und TVmaze gesucht wird: ohne Länderkürzel und Qualitätsangaben. */
data class TitleQuery(val title: String, val year: Int)

/**
 * Macht aus dem Namen beim Anbieter ("DE: Dune: Part Two (2024) 4K") suchbare Titel und entscheidet,
 * ob ein Treffer wirklich derselbe Film ist. Lieber keine Beschreibung als eine falsche: ohne Jahr
 * wird gar nicht erst gesucht, und es zählt nur genau derselbe Titel.
 */
object TitleQueries {

    /** Kürzel nur aus dieser Liste und nur großgeschrieben - sonst verlöre "It: Kapitel 2" seinen Titel. */
    private const val TAGS =
        "DE|GER|DEU|EN|ENG|AT|CH|US|UK|FR|ES|TR|PL|NL|RU|AR|EX-YU|MULTI|VIP|VOD|4K|UHD|FHD|HD|SD|3D"
    private val prefix = Regex("""^[\s|\[(┃★✦●▎-]*(?:$TAGS)\s*[:|\])┃▎–-]+\s*""")
    private val bracketYear = Regex("""[(\[]\s*((?:19|20)\d{2})\s*[)\]]""")
    private val trailingYear = Regex("""^(.*\S)\s*[-–,]?\s+((?:19|20)\d{2})$""")
    private val brackets = Regex("""\s*[(\[][^)\]]*[)\]]\s*""")
    private val releaseTail = Regex(
        """(?:\s+|\s*[-–|]\s*)(?:4K|8K|(?:Ultra|Full)[ -]?HD|UHD|FHD|HD|SD|\d{3,4}p|HEVC|[Hhx]\.?26[45]|HDR(?:10)?\+?|DV|MULTI|DUAL|OmU|OV|3D|IMAX|REMUX|Blu-?[Rr]ay|WEB(?:-?DL|-?Rip)?)$""",
    )
    private val seasonTail = Regex("""\s*[-–:,]?\s+(?:Staffel|Season|S)\s*\d{1,2}.*$""", RegexOption.IGNORE_CASE)
    private val anyYear = Regex("""(?<!\d)(?:19|20)\d{2}(?!\d)""")

    /**
     * Suchanfragen, die beste zuerst. [releaseDate] ist das Datum vom Anbieter und springt ein, wenn
     * im Namen kein Jahr steht. Leer = Titel oder Jahr unbekannt.
     */
    fun of(name: String, releaseDate: String?, series: Boolean = false): List<TitleQuery> {
        val stripped = stripPrefixes(name)
        val released = releaseDate?.let { anyYear.find(it) }?.value?.toInt()

        val inBrackets = bracketYear.findAll(stripped).lastOrNull()
        if (inBrackets != null) {
            // Hinter dem Jahr stehen nur noch Fassung und Qualität - es sei denn, es steht vorn.
            val before = stripped.substring(0, inBrackets.range.first)
            val text = if (before.any { it.isLetterOrDigit() }) before else stripped.substring(inBrackets.range.last + 1)
            return listOfNotNull(query(text, inBrackets.groupValues[1].toInt(), series))
        }

        val plain = clean(stripped, series)
        return buildList {
            // "Blade Runner 2049": die Zahl kann zum Titel gehören - mit dem Datum vom Anbieter zuerst so suchen.
            if (released != null) query(plain, released, series)?.let(::add)
            trailingYear.find(plain)?.let { match -> query(match.groupValues[1], match.groupValues[2].toInt(), series)?.let(::add) }
        }.distinct()
    }

    /** "DE: Dune" oder "4K | Dune" → "Dune". */
    internal fun stripPrefixes(name: String): String {
        var text = name.trim()
        repeat(3) {
            val next = text.replaceFirst(prefix, "")
            if (next == text || next.isBlank()) return text
            text = next
        }
        return text
    }

    private fun query(text: String, year: Int, series: Boolean): TitleQuery? =
        clean(text, series).takeIf { key(it).isNotEmpty() }?.let { TitleQuery(it, year) }

    private fun clean(text: String, series: Boolean): String {
        var result = text.replace(brackets, " ").replace(Regex("\\s+"), " ").trim()
        if (series) result = result.replace(seasonTail, "")
        while (true) {
            val next = result.replace(releaseTail, "").trimEnd(' ', '-', '–', '|', ':', ',')
            if (next == result || next.isBlank()) return result
            result = next
        }
    }

    private val numerals = mapOf("ii" to "2", "iii" to "3", "iv" to "4", "und" to "", "and" to "")

    /** Vergleichsform: "Spider-Man: No Way Home" und "Spiderman - No Way Home" sind derselbe Titel. */
    fun key(title: String): String {
        val folded = title.lowercase(Locale.ROOT)
            .replace("ß", "ss").replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
        return Normalizer.normalize(folded, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .joinToString("") { numerals[it] ?: it }
    }

    /**
     * Treffer, die derselbe Titel sein können: gleicher Name (deutsch oder original) und gleiches
     * Jahr, sonst ein Jahr daneben (Kinostart hier und im Herkunftsland fallen oft auseinander).
     * Sicher ist die Zuordnung nur bei genau einem.
     */
    fun <T : TitleHit> candidates(results: List<T>, query: TitleQuery): List<T> {
        val wanted = key(query.title)
        val sameTitle = results.filter { hit -> hit.names.any { key(it) == wanted } }
        return sameTitle.filter { it.year == query.year }
            .ifEmpty { sameTitle.filter { closeYear(it, query) } }
    }

    fun closeYear(hit: TitleHit, query: TitleQuery): Boolean = hit.year?.let { abs(it - query.year) <= 1 } == true
}
