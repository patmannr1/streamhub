package tv.streamhub.core.repository

import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.provider.ProviderIds

/** Fassungen eines Films, die beste zuerst; [categoryNames] für die Beschriftung. */
data class FilmVersionList(val items: List<VodItemEntity>, val categoryNames: Map<String, String>)

/**
 * Derselbe Film steht beim Anbieter oft mehrfach: in "Neu" und "Alle Filme (2026)", in HD und in 4K,
 * nach einer Verbesserung noch einmal neu eingestellt. In Listen erscheint er einmal, auf der
 * Filmseite sind alle Fassungen wählbar.
 *
 * Zusammengefasst wird nur bei gleichem Titel MIT Jahr, beim selben Anbieter; ohne Jahr muss auch das
 * Plakat dasselbe sein ("Halloween" gibt es dreimal). Sprachangaben gehören zum Titel - "OV" oder
 * "(Türkisch)" ist keine andere Qualität. 3D bleibt immer für sich: manche Anbieter schreiben es nicht
 * in den Titel, dann verrät es nur die Kategorie.
 */
object FilmVersions {

    private const val WORDS =
        "4K|8K|(?:Ultra|Full)[ -]?HD|UHD|FHD|HD|SD|\\d{3,4}[pi]|HEVC|AVC|AV1|[HX]\\.?26[45]|HDR(?:10)?\\+?|DV|Dolby Vision|" +
            "3D|H?SBS|H?OU|IMAX|REMUX|Blu-?Ray|BD-?Rip|WEB(?:-?DL|-?Rip)?|(?:HD)?CAM|(?:HD)?TS|LQ|HQ"

    /** Kommen in keinem Filmtitel vor - auch vorn ("4K | Dune (2024)") oder vor dem Jahr ("Dune 4K (2024)") sicher eine Qualitätsangabe. */
    private const val SURE = "4K|8K|(?:Ultra|Full)[ -]?HD|UHD|FHD|HEVC|2160p|1080p|720p|[HX]\\.?26[45]|HDR(?:10)?\\+?"
    private val SURE_HINTS = listOf("4k", "8k", "hd", "hevc", "0p", "26")
    private val sure = Regex("""(?<![\p{L}\p{N}])(?:$SURE)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    private val lead = Regex("""^[\s|(\[]*($SURE)\s*[|:)\]–-]+\s*""", RegexOption.IGNORE_CASE)
    private val beforeYear = Regex("""^(.*\S)\s+[(\[]?($SURE)[)\]]?\s+([(\[]\s*(?:19|20)\d{2}\s*[)\]].*)$""", RegexOption.IGNORE_CASE)

    private val bracketTail = Regex("""^(.*\S)\s*[(\[]([^()\[\]]+)[)\]]$""")
    private val bracketWords = Regex("""\s*(?:$WORDS)(?:[\s/+,|-]+(?:$WORDS))*\s*""", RegexOption.IGNORE_CASE)
    private val wordTail = Regex("""^(.*?\S)(?:\s*[-–|]\s*|\s+)($WORDS)$""", RegexOption.IGNORE_CASE)
    private val year = Regex("""[(\[]\s*(?:19|20)\d{2}\s*[)\]]""")
    private val spaces = Regex("""\s+""")

    private val threeD = Regex("""(?<![\p{L}\p{N}])(?:3D|H?SBS|H?OU)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    private val ultraHd = Regex("""(?<![\p{L}\p{N}])(?:4K|8K|Ultra[ -]?HD|UHD|2160p|HDR(?:10)?|DV|Dolby Vision)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    private val poor = Regex("""(?<![\p{L}\p{N}])(?:(?:HD)?CAM|(?:HD)?TS|LQ|SD|[345]\d{2}[pi])(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

    /** So nennen Anbieter die Kategorie für abgefilmte und sonst schlechte Fassungen. */
    private val poorCategory = Regex("""(?<![\p{L}\p{N}])(?:(?:HD)?CAM(?:[ -]?Rips?)?|(?:HD)?TS|Telesync|LQ|SD|Augenkrebs|Abgefilmt|Kinomitschnitte?)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

    /** Titel und Qualitätsangaben getrennt: "Dune (2024) [4K HDR]" → "Dune (2024)" und "4K HDR". */
    private fun split(name: String): Pair<String, String> {
        var rest = name.trim()
        // Der Normalfall "Titel (Jahr)" - die Prüfung läuft für jede Kachel und jeden Katalogeintrag, und
        // reguläre Ausdrücke sind auf einem Fire TV Stick bei zehntausend Filmen spürbar.
        val hasMark = SURE_HINTS.any { rest.contains(it, ignoreCase = true) } && sure.containsMatchIn(rest)
        if (!hasMark && endsWithYear(rest)) return rest to ""
        val marks = ArrayList<String>()
        while (hasMark) {
            val front = lead.find(rest)
            val middle = if (front == null) beforeYear.matchEntire(rest) else null
            val next = when {
                front != null -> rest.substring(front.range.last + 1)
                middle != null -> "${middle.groupValues[1]} ${middle.groupValues[3]}"
                else -> break
            }
            if (next.isBlank()) break
            marks += (front?.groupValues?.get(1) ?: middle!!.groupValues[2]).trim()
            rest = next
        }
        while (true) {
            val bracket = bracketTail.matchEntire(rest)?.takeIf { bracketWords.matches(it.groupValues[2]) }
            // Ohne Klammer nur hinter dem Jahr - "Step Up 3D" und "Planet HD" heißen womöglich so.
            val match = bracket ?: wordTail.matchEntire(rest)?.takeIf { hasYear(it.groupValues[1]) } ?: break
            marks += match.groupValues[2].trim()
            rest = match.groupValues[1].trimEnd()
        }
        return rest to marks.asReversed().joinToString(" ")
    }

    private fun endsWithYear(name: String): Boolean {
        val end = name.length
        return end > 6 && name[end - 1] == ')' && name[end - 6] == '(' && (end - 5 until end - 1).all { name[it].isDigit() }
    }

    /** Ohne Jahr ist der Titel allein nicht eindeutig ("Halloween"). */
    fun hasYear(name: String): Boolean = endsWithYear(name) || year.containsMatchIn(name)

    /** Der Titel ohne Qualitätsangaben, mit Jahr. */
    fun baseName(name: String): String = split(name).first

    /** Der Titel für alle Fassungen, bei 3D mit "3D" dahinter. */
    fun title(name: String): String = split(name).let { (base, marks) -> if (threeD.containsMatchIn(marks)) "$base 3D" else base }

    /** Vergleichsform des Titels - für Verlauf, Favoriten und Bildformat, die nur den Titel kennen. */
    fun titleKey(name: String): String = keyOf(title(name))

    private fun keyOf(base: String): String = base.lowercase().let { if ("  " in it) it.replace(spaces, " ") else it }

    /** Suchmuster (SQL LIKE, Fluchtzeichen \) für alle Einträge, die eine Fassung von [name] sein können. */
    fun searchPattern(name: String): String {
        val base = baseName(name)
        val year = year.findAll(base).lastOrNull()
        fun escaped(text: String) = text.replace(Regex("""[\\%_]""")) { "\\" + it.value }
        return if (year == null) "%${escaped(base)}%" else "%${escaped(base.substring(0, year.range.first).trim())}%${escaped(year.value)}%"
    }

    /** Gleicher Schlüssel = derselbe Film. */
    private fun key(item: VodItemEntity, threeDCategories: Set<String>): String {
        val (base, marks) = split(item.name)
        val title = keyOf(base)
        return buildString {
            append(ProviderIds.slotOf(item.streamId)).append('|').append(title)
            if (item.categoryId in threeDCategories || (marks.isNotEmpty() && threeD.containsMatchIn(marks))) append("|3d")
            if (!hasYear(title)) append('|').append(item.streamIcon?.takeIf { it.isNotBlank() } ?: item.streamId)
        }
    }

    private fun threeDCategories(categoryNames: Map<String, String>): Set<String> =
        categoryNames.filterValues { threeD.containsMatchIn(it) }.keys

    /**
     * Was ab Werk läuft: normale Qualität vor 4K - das stockt auf langsamen Leitungen und läuft nicht
     * auf jedem Gerät. Wer 4K will, wählt es auf der Filmseite. Kinomitschnitte und SD zuletzt.
     */
    private fun rank(item: VodItemEntity, categoryNames: Map<String, String>): Int {
        val marks = split(item.name).second
        val category = categoryNames[item.categoryId].orEmpty()
        return when {
            poor.containsMatchIn(marks) || poorCategory.containsMatchIn(category) -> 0
            ultraHd.containsMatchIn(marks) || ultraHd.containsMatchIn(category) -> 1
            else -> 2
        }
    }

    /** Bei gleicher Qualität die zuletzt eingestellte - Anbieter tauschen so schlechte Fassungen aus. */
    private fun order(categoryNames: Map<String, String>): Comparator<VodItemEntity> =
        compareByDescending<VodItemEntity> { rank(it, categoryNames) }.thenByDescending { it.addedAt ?: 0L }

    /**
     * Verrät nur die Kategorie, dass ein Film 3D ist, bekommt er "3D" angehängt - sonst stünde er in
     * Suche und "Neue Filme" scheinbar doppelt da, und der Verlauf hielte ihn für den normalen.
     */
    private fun marked(item: VodItemEntity, threeDCategories: Set<String>): VodItemEntity =
        if (item.categoryId in threeDCategories && !threeD.containsMatchIn(item.name)) item.copy(name = "${item.name} 3D") else item

    fun marked(item: VodItemEntity, categoryNames: Map<String, String>): VodItemEntity = marked(item, threeDCategories(categoryNames))

    /** Jeder Film einmal, an der Stelle seines ersten Vorkommens. */
    fun collapse(items: List<VodItemEntity>, categoryNames: Map<String, String>): List<VodItemEntity> {
        val order = order(categoryNames)
        val threeD = threeDCategories(categoryNames)
        val films = LinkedHashMap<String, VodItemEntity>(items.size * 2)
        for (item in items) {
            val key = key(item, threeD)
            val known = films[key]
            if (known == null || order.compare(item, known) < 0) films[key] = item
        }
        return films.values.map { marked(it, threeD) }
    }

    /** Alle Fassungen von [item] aus [candidates], die beste zuerst; [item] ist immer dabei. */
    fun of(item: VodItemEntity, candidates: List<VodItemEntity>, categoryNames: Map<String, String>): List<VodItemEntity> {
        val threeD = threeDCategories(categoryNames)
        val key = key(item, threeD)
        return (listOf(item) + candidates.filter { it.streamId != item.streamId && key(it, threeD) == key })
            .sortedWith(order(categoryNames).thenBy { it.streamId })
            .map { marked(it, threeD) }
    }

    /**
     * Beschriftung im Menü: was der Anbieter über die Datei weiß ([qualities]), sonst was im Titel
     * steht. Gleichlautendes bekommt die Kategorie dazu und notfalls eine Nummer.
     */
    fun labels(versions: List<VodItemEntity>, qualities: Map<Int, String?>, categoryNames: Map<String, String>): Map<Int, String> {
        val quality = versions.associate { it.streamId to (qualities[it.streamId] ?: split(it.name).second.takeIf { marks -> marks.isNotEmpty() && marks != "3D" }) }
        fun repeated(labels: Map<Int, String?>) = labels.values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val sameQuality = repeated(quality)
        val withCategory = versions.associate { item ->
            val own = quality[item.streamId]
            item.streamId to listOfNotNull(own, categoryNames[item.categoryId]?.takeIf { own == null || own in sameQuality })
                .joinToString(" · ").ifEmpty { "Fassung" }
        }
        val still = repeated(withCategory)
        return versions.mapIndexed { index, item ->
            val label = withCategory.getValue(item.streamId)
            item.streamId to if (label in still) "$label (${index + 1})" else label
        }.toMap()
    }
}
