package tv.streamhub.core.description

/** Ein Treffer, dessen Namen und Jahr [TitleQueries.candidates] mit dem gesuchten Titel vergleicht. */
interface TitleHit {
    val names: List<String>
    val year: Int?
}

/** Ein Film oder eine Serie nach dem Steckbrief des Artikels. */
data class WikiArticle(val title: String, val kind: TitleKind, override val names: List<String>, override val year: Int?) : TitleHit

/**
 * Liest Artikel der deutschen Wikipedia. Ob ein Artikel der gesuchte Film ist, sagt der Steckbrief
 * ("Infobox Film", "Infobox Fernsehsendung") mit Titel, Originaltitel und Jahr - der Name des
 * Artikels reicht nicht: "Shogun" von 2024 und von 1980 sind zwei Serien.
 *
 * Geschweifte und eckige Klammern sind in allen Mustern maskiert, auch wo Java es nicht verlangt:
 * Android wirft sonst erst auf dem Gerät eine PatternSyntaxException.
 */
object GermanWikipedia {
    private val boxes = mapOf("film" to TitleKind.MOVIE, "fernsehsendung" to TitleKind.SERIES)
    private val nameFields = listOf("deutscher titel", "originaltitel", "titel")
    private val yearFields = listOf("erscheinungsjahr", "erstausstrahlungsjahre", "premiere")

    /** In Artikelnamen nicht erlaubt; | würde außerdem die Liste zerteilen. */
    private val illegal = Regex("""[#<>\[\]\{\}|]""")
    private val infobox = Regex("""\{\{\s*Infobox[ _]+([^|\n\}<]+)""", RegexOption.IGNORE_CASE)

    /** Ein Feld reicht bis zum nächsten: manche Angaben verteilen sich auf mehrere Zeilen. */
    private val field = Regex(
        """^[ \t]*\|[ \t]*([\p{L}\d_ ]+?)[ \t]*=(.*?)(?=^[ \t]*\||^[ \t]*\}\}|\z)""",
        setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL),
    )
    private val bracketTail = Regex("""\s*\([^()]*\)\s*$""")
    private val anyYear = Regex("""(?<!\d)(?:18|19|20)\d{2}(?!\d)""")
    private val footnotes = Regex("""<ref[^>]*/>|<ref.*?</ref>|<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val lineBreak = Regex("""<br\s*/?>|\n""")
    private val link = Regex("""\[\[([^\[\]]*)\]\]""")
    private val template = Regex("""\{\{([^\{\}]*)\}\}""")
    private val anyHeading = Regex("""^(={2,})[^=\n].*?\1[ \t]*$""", RegexOption.MULTILINE)
    private val plotHeading = Regex(
        """^(={2,3})\s*(?:Handlung|Inhalt|Inhaltsangabe|Inhaltsüberblick|Überblick|Kurzbeschreibung)\s*\1[ \t]*$""",
        setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE),
    )

    /** Wie der Artikel zu einem Titel heißen kann, für [WikipediaApi.articles]. */
    fun articleNames(kind: TitleKind, query: TitleQuery): String {
        val suffixes = when (kind) {
            TitleKind.MOVIE -> listOf(" (${query.year})", " (Film)", "")
            TitleKind.SERIES -> listOf(" (${query.year})", " (Fernsehserie)", " (Fernsehserie, ${query.year})", " (Fernsehreihe)", "")
        }
        val title = query.title.replace(illegal, " ").trim()
        // Der Gedankenstrich gehört dort zur Schreibweise: "M – Eine Stadt sucht einen Mörder".
        return listOf(title, title.replace(" - ", " – ")).distinct()
            .flatMap { name -> suffixes.map { name + it } }
            .joinToString("|")
    }

    /** Suche unter den Titeln dieser Jahre - findet auch "Conclave", das hier "Konklave" heißt. */
    fun searchQuery(kind: TitleKind, query: TitleQuery): String {
        val years = listOf(query.year, query.year - 1, query.year + 1)
        val categories = when (kind) {
            TitleKind.MOVIE -> years.map { "Filmtitel $it" }
            TitleKind.SERIES -> years.map { "Fernsehserie der ${it / 10 * 10}er Jahre" }.distinct()
        }
        val title = query.title.replace(illegal, " ").replace('"', ' ').trim()
        return "\"$title\" incategory:\"${categories.joinToString("|")}\""
    }

    /** Alle Filme und Serien einer Antwort. */
    fun articles(query: WikiQuery): List<WikiArticle> = query.pages.mapNotNull { page ->
        // Eine Weiterleitung ist ein weiterer Name desselben Films.
        val otherNames = query.redirects.filter { it.to == page.title }.map { it.from.replace(bracketTail, "") }
        article(page)?.let { it.copy(names = it.names + otherNames) }
    }

    /** null = kein Film und keine Serie: Begriffsklärung, Buch, Filmreihe … */
    fun article(page: WikiPage): WikiArticle? {
        // Artikel über einen Manga haben für die Serie einen zweiten Steckbrief.
        val found = infobox.findAll(page.wikitext).toList()
        val index = found.indexOfFirst { it.kind() != null }
        val kind = found.getOrNull(index)?.kind() ?: return null
        val text = page.wikitext.substring(found[index].range.last + 1, found.getOrNull(index + 1)?.range?.first ?: page.wikitext.length)
        val fields = field.findAll(text)
            .map { it.groupValues[1].trim().lowercase() to it.groupValues[2].replace(footnotes, "").trim() }
            .filter { it.second.isNotEmpty() }
            .distinctBy { it.first }
            .toMap()
        return WikiArticle(
            title = page.title,
            kind = kind,
            names = listOf(page.title.replace(bracketTail, "")) + nameFields.mapNotNull { fields[it] }.flatMap(::plainNames),
            year = yearFields.firstNotNullOfOrNull { name -> fields[name]?.let { anyYear.find(it) } }?.value?.toInt(),
        )
    }

    private fun MatchResult.kind(): TitleKind? = boxes[groupValues[1].trim().lowercase()]

    /** "{{lang|ja|…}}", "[[Ziel|Text]]" und mehrere Titel in einem Feld zu einfachen Namen auflösen. */
    private fun plainNames(value: String): List<String> = value.split(lineBreak)
        .map { part ->
            part.replace(link) { it.groupValues[1].substringAfterLast('|') }
                .replace(template) { it.groupValues[1].substringAfterLast('|') }
                .replace("''", "").replace("&nbsp;", " ").replace(bracketTail, "").trim()
        }
        .filter { it.isNotEmpty() }

    /** Anfang der Handlung, ohne solchen Abschnitt die Einleitung. null = nichts Brauchbares. */
    fun excerpt(article: String): String? {
        val section = plotHeading.find(article)?.let { start ->
            val body = article.substring(start.range.last + 1)
            val level = start.groupValues[1].length
            val end = anyHeading.findAll(body).firstOrNull { it.groupValues[1].length <= level }?.range?.first
            body.substring(0, end ?: body.length)
        }
        return section?.let(PlotExcerpt::of)
            ?: PlotExcerpt.of(article.substring(0, anyHeading.find(article)?.range?.first ?: article.length))
    }

    fun url(articleTitle: String): String = "de.wikipedia.org/wiki/${articleTitle.replace(' ', '_')}"
}
