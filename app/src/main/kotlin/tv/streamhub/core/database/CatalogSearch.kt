package tv.streamhub.core.database

import java.util.Locale

/**
 * Suche in Filmen, Serien und Sendern nach einzelnen Wörtern statt nach einer festen Zeichenfolge:
 * "herr ringe" findet "Der Herr der Ringe", "part two dune" findet "Dune: Part Two". Jedes Wort muss
 * im Namen vorkommen, die Reihenfolge ist egal.
 *
 * Groß/Klein: SQLite ignoriert ihn bei LIKE nur für A-Z. Für Wörter mit Umlauten wird deshalb
 * zusätzlich die großgeschriebene Form gesucht - "über" findet so auch "Über" (und umgekehrt).
 *
 * Reihenfolge der Treffer: Name beginnt mit der ganzen Eingabe, dann Name enthält das erste Wort am
 * Wortanfang (auch hinter Kürzeln wie "DE - "), dann der Rest - jeweils alphabetisch bzw. nach [build]s
 * `orderBy`.
 *
 * Reines Kotlin ohne Room, damit es sich ohne Gerät testen lässt; die Abfrage selbst läuft über
 * `@RawQuery` in den DAOs (XtreamRepository baut daraus die SimpleSQLiteQuery).
 */
internal object CatalogSearch {
    /** Mehr Wörter tippt niemand mit der Fernbedienung - und jedes Wort ist eine weitere Bedingung. */
    private const val MAX_WORDS = 6
    private val WHITESPACE = Regex("""\s+""")

    /** Die Abfrage für [table]; null, wenn die Eingabe keine Wörter enthält. */
    fun build(table: String, column: String, query: String, orderBy: String, limit: Int): Pair<String, List<Any>>? {
        val words = words(query)
        if (words.isEmpty()) return null
        val args = mutableListOf<Any>()
        fun likeAny(patterns: List<String>): String = patterns.joinToString(" OR ", "(", ")") { pattern ->
            args += pattern
            "$column LIKE ? ESCAPE '\\'"
        }
        val where = words.joinToString(" AND ") { word -> likeAny(variants(word).map { "%${escape(it)}%" }) }
        val phraseStart = likeAny(variants(words.joinToString(" ")).map { "${escape(it)}%" })
        val first = variants(words.first()).map(::escape)
        val wordStart = likeAny(first.map { "$it%" } + first.map { "% $it%" })
        val sql = "SELECT * FROM $table WHERE $where " +
            "ORDER BY CASE WHEN $phraseStart THEN 0 WHEN $wordStart THEN 1 ELSE 2 END, $orderBy LIMIT $limit"
        return sql to args
    }

    /** Eingabe → Wörter, Satzzeichen am Wortrand weg ("Dune:" → "Dune"), doppelte nur einmal. */
    fun words(query: String): List<String> = query.trim()
        .split(WHITESPACE)
        .map { word -> word.trim { !it.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.GERMAN) }
        .take(MAX_WORDS)

    /** Klein- und Großschreibung - für Umlaute und ß, bei reinem A-Z macht LIKE das ohnehin. */
    private fun variants(text: String): List<String> =
        if (text.all { it.code < 128 }) {
            listOf(text.lowercase(Locale.ROOT))
        } else {
            listOf(text.lowercase(Locale.GERMAN), text.uppercase(Locale.GERMAN)).distinct()
        }

    /** % und _ sind bei LIKE Platzhalter - aus der Eingabe gelten sie wörtlich. */
    private fun escape(text: String): String =
        text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
