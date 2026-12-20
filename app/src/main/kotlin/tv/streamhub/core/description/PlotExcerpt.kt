package tv.streamhub.core.description

/** Kürzt einen Artikeltext auf die Länge einer Beschreibung: nur der Anfang, das Ende verrät der Film selbst. */
object PlotExcerpt {
    private const val ENOUGH = 200
    private const val MAX = 600

    /** Kürzeres ist kein Satz, sondern ein Rest wie "Staffel 1". */
    private const val MIN = 40

    /** Satzende: kein Punkt nach einer Abkürzung ("z. B.", "Dr.") oder einem Anfangsbuchstaben. */
    private val sentenceEnd = Regex("""(?<=[\p{L}\d]{4}|[)“"«»])[.!?…][“"«»]?(?=\s)""")
    private val onlyBrackets = Regex("""\([^()]*\)""")
    private val emptyBrackets = Regex("""\s*\(\s*[;,]?\s*\)""")

    /** null = zu wenig Text. Überschriften von Unterabschnitten und Zeilen, die ganz in Klammern stehen, fallen weg. */
    fun of(text: String): String? {
        val result = StringBuilder()
        for (line in text.lineSequence()) {
            val paragraph = line.replace(emptyBrackets, "").replace(Regex("\\s+"), " ").trim()
            if (paragraph.length < MIN || paragraph.startsWith("==") || onlyBrackets.matches(paragraph)) continue
            if (result.isNotEmpty()) result.append('\n')
            result.append(paragraph)
            if (result.length >= ENOUGH) break
        }
        return result.toString().takeIf { it.isNotEmpty() }?.let(::shorten)
    }

    fun shorten(text: String): String {
        if (text.length <= MAX) return text
        val end = sentenceEnd.findAll(text.substring(0, MAX + 1)).lastOrNull()?.range?.last
        if (end != null && end >= ENOUGH) return text.substring(0, end + 1)
        return text.substring(0, MAX).substringBeforeLast(' ').trimEnd(',', ';', ':', ' ') + " …"
    }

    private val tag = Regex("<[^>]*>")

    /** TVmaze liefert HTML. */
    fun fromHtml(html: String): String? = html
        .replace(Regex("</p>|<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(tag, "")
        .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        .let(::of)
}
