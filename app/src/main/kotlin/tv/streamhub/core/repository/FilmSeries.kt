package tv.streamhub.core.repository

import tv.streamhub.core.description.TitleQueries
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Ein Film einer Reihe. [label] passt auf einen Knopf: "Hangover 2", "Die zwei Türme". */
data class SeriesPart<T>(val film: T, val label: String, val year: Int?)

/**
 * Erkennt Filmreihen am Titel: "Hangover", "Hangover 2", "Hangover 3" oder "Der Herr der Ringe - Die
 * Gefährten", "… - Die zwei Türme". Weder Anbieter noch Emby sagen, was zusammengehört.
 *
 * Was nur zufällig gleich heißt ("Drive" und "Drive - The Pretenders"), zählt erst, wenn auch jemand
 * in beiden mitspielt oder Regie führt. Reihen ohne gemeinsamen Titel ("Casino Royale", "Skyfall")
 * bleiben unerkannt - lieber keine Reihe als eine falsche.
 */
object FilmSeries {

    private enum class Role {
        /** Heißt nur wie die Reihe: "Hangover". */
        NAME,

        /** "Hangover 2", "Star Wars: Episode IV - Eine neue Hoffnung". */
        NUMBERED,

        /** "Der Herr der Ringe - Die Gefährten". */
        SUBTITLED,

        /** "Harry Potter und der Stein der Weisen" - zählt erst ab drei Filmen. */
        LINKED,
    }

    /** Was ein Film in der Reihe ist, die [name] heißt. [link] ist bei [Role.LINKED] das Bindewort. */
    private class Fit(val role: Role, val name: String, val label: String, val number: Int? = null, val link: String? = null)

    /** Ein Film, zerlegt in Titel, Jahr und Beiwerk ([mark]: Länderkürzel, "(OV)"). */
    class Film<T> internal constructor(val item: T, title: String, val year: Int?, internal val mark: String) {
        internal val key = keyOf(title)

        /** Alle Reihen, zu denen der Film dem Titel nach gehören kann. */
        private val fits: Map<String, Fit> = fitsOf(title)

        internal val stems: Set<String> get() = fits.keys

        /** Damit beginnen alle Filme, die dazugehören können - der kürzeste Reihenname. */
        internal val start: String get() = fits.values.minBy { it.name.length }.name

        private fun fit(stem: String) = fits.getValue(stem)
        internal fun number(stem: String): Int? = fit(stem).number
        internal fun name(stem: String): String = fit(stem).name
        internal fun label(stem: String): String = fit(stem).label
        internal fun link(stem: String): String? = fits[stem]?.link
        internal fun isPlain(stem: String): Boolean = fit(stem).role == Role.NAME
        internal fun isLinked(stem: String): Boolean = fit(stem).role == Role.LINKED
    }

    private val bracketYear = Regex("""[(\[]\s*((?:19|20)\d{2})\s*[)\]]""")
    private val bracketTail = Regex("""^(.*\S)\s*([(\[][^()\[\]]*[)\]])$""")

    /** [name] wie beim Anbieter ("DE: Hangover 2 (2011) 4K"); [year], falls es nicht im Namen steht. */
    fun <T> film(item: T, name: String, year: Int? = null): Film<T> {
        val base = FilmVersions.baseName(name)
        val text = TitleQueries.stripPrefixes(base)
        val inName = bracketYear.findAll(text).lastOrNull()
        val mark = StringBuilder(base.removeSuffix(text))
        var title = text
        if (inName != null) {
            val before = text.substring(0, inName.range.first).trim()
            val after = text.substring(inName.range.last + 1).trim()
            // Hinter dem Jahr steht höchstens noch die Sprache - es sei denn, es steht vorn.
            if (before.any { it.isLetterOrDigit() }) title = before.also { mark.append(after) } else if (after.isNotEmpty()) title = after
        }
        bracketTail.matchEntire(title)?.let { match ->
            title = match.groupValues[1]
            mark.append(match.groupValues[2])
        }
        return Film(item, title, inName?.groupValues?.get(1)?.toInt() ?: year, mark.toString().filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT))
    }

    /** Suchbegriff für eine Volltextsuche nach den übrigen Teilen. */
    fun searchTerm(film: Film<*>): String = film.start

    /**
     * Dasselbe als Muster für SQL LIKE. Satzzeichen, "&" oder "und" und Umlaute schreibt nicht jeder
     * Eintrag gleich. Null, wenn der Titel nur aus Zeichen besteht - das Muster träfe jeden Film.
     */
    fun searchPattern(film: Film<*>): String? {
        val words = film.start.split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() && it.lowercase(Locale.ROOT) !in CONJUNCTIONS }
        if (words.isEmpty()) return null
        return words.joinToString("%", postfix = "%") { word ->
            if (word.none { it.code < 128 }) word else word.replace(Regex("ß|ss", RegexOption.IGNORE_CASE), "%").replace(Regex("""[^\x00-\x7F]"""), "_")
        }
    }

    // ---------- Titel zerlegen ----------

    private const val PART = """(?:Teil|Part|Kapitel|Chapter|Vol\.?|Volume|Episode|Ep\.?)"""
    private val namedNumber = Regex("""^(.*?\S)[\s,:.–-]+$PART\s*(\d{1,2}|[a-zäöüß]+)$""", RegexOption.IGNORE_CASE)
    private val plainNumber = Regex("""^(.*?\S)[\s,:–-]+(\d{1,2}|[a-z]+)(?:\.0)?$""", RegexOption.IGNORE_CASE)
    private val subtitleGap = Regex("""\s*:\s+|\s+[-–—]\s+|\s*[–—]\s+""")
    private val andGap = Regex("""\s+(und|and|&)\s+""", RegexOption.IGNORE_CASE)
    private val accents = Regex("""\p{M}+""")
    private val CONJUNCTIONS = setOf("und", "and")
    private val ARTICLES = setOf("der", "die", "das", "the", "a", "an", "ein", "eine", "le", "la", "les", "el", "il", "lo")
    private val roman = listOf("i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x", "xi", "xii", "xiii")
    private val english = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen")
    private val german = listOf("eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn")

    /** Vergleichsform: "Spider-Man & Co." und "Spider Man und Co" sind gleich. */
    private fun keyOf(text: String): String {
        var folded = text.lowercase(Locale.ROOT)
        if (folded.any { it.code >= 128 }) {
            folded = folded.replace("ß", "ss").replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
            folded = Normalizer.normalize(folded, Normalizer.Form.NFD).replace(accents, "")
        }
        val words = ArrayList<String>()
        val word = StringBuilder()
        fun close() {
            if (word.isNotEmpty()) words += word.toString().let { if (it == "and") "und" else it }
            word.setLength(0)
        }
        for (char in folded) when {
            char.isLetterOrDigit() -> word.append(char)
            char == '\'' || char == '’' || char == '`' || char == '´' -> Unit
            char == '&' -> { close(); words += "und" }
            else -> close()
        }
        close()
        return words.joinToString(" ")
    }

    /** "der herr der ringe" ist ein eindeutiger Name, "the killer" oder "drive" nicht. */
    private fun isDistinctive(stem: String): Boolean = stem.split(' ').let { if (it.first() in ARTICLES) it.size > 2 else it.size > 1 }

    /** [named]: davor steht "Teil" oder "Part". Ohne das ist ein "I" oder "One" am Ende keine Nummer ("Air Force One"). */
    private fun numberOf(text: String, named: Boolean): Int? {
        text.toIntOrNull()?.let { return it.takeIf { number -> number in 1..MAX_NUMBER } }
        val word = text.lowercase(Locale.ROOT)
        val number = listOfNotNull(roman, english, german.takeIf { named }).firstNotNullOfOrNull { words -> words.indexOf(word).takeIf { it >= 0 } }?.plus(1)
        return number?.takeIf { named || it >= 2 }
    }

    /** "Rebel Moon - Teil 2" → "Rebel Moon" und 2. */
    private fun splitNumber(text: String): Pair<String, Int>? {
        for ((pattern, named) in listOf(namedNumber to true, plainNumber to false)) {
            val match = pattern.matchEntire(text) ?: continue
            val number = numberOf(match.groupValues[2], named) ?: continue
            return match.groupValues[1].trimEnd(' ', ',', ':', '-', '–') to number
        }
        return null
    }

    private fun fitsOf(title: String): Map<String, Fit> {
        val fits = LinkedHashMap<String, Fit>()
        fun add(fit: Fit) {
            val stem = keyOf(fit.name)
            val known = fits[stem]
            // "Star Wars: Episode IV - …": die Nummer sagt mehr als der Untertitel.
            if (stem.length >= 2 && (known == null || (fit.number != null && known.role == Role.SUBTITLED))) fits[stem] = fit
        }
        fun addWithNumber(name: String, role: Role, label: String) {
            splitNumber(name)?.let { (series, number) -> add(Fit(Role.NUMBERED, series, name, number)) }
            add(Fit(role, name, label))
        }
        fun rest(gap: MatchResult) = title.substring(gap.range.last + 1).trim().replaceFirstChar { it.titlecase(Locale.ROOT) }

        addWithNumber(title, Role.NAME, title)
        for (gap in subtitleGap.findAll(title)) {
            val name = title.substring(0, gap.range.first).trim()
            if (name.isNotEmpty()) addWithNumber(name, Role.SUBTITLED, rest(gap))
        }
        for (gap in andGap.findAll(title)) {
            val name = title.substring(0, gap.range.first).trim()
            val link = if (gap.groupValues[1].equals("and", ignoreCase = true)) "and" else "und"
            if (isDistinctive(keyOf(name))) add(Fit(Role.LINKED, name, rest(gap), link = link))
        }
        // Nur Satzzeichen oder ein einzelner Buchstabe: dann steht der Film für sich.
        return fits.ifEmpty { mapOf(title to Fit(Role.NAME, title, title)) }
    }

    // ---------- Reihe finden ----------

    /** Verschiedene Filme - derselbe in zwei Fassungen zählt einmal. */
    private fun <T> count(films: Collection<Film<T>>): Int = films.distinctBy { it.key }.size

    /**
     * Die übrigen Filme der Reihe, zu der [shown] gehört, nach Erscheinen geordnet - leer, wenn es
     * keine gibt. [others] sind Filme, die ähnlich heißen. [people] nennt Darsteller und Regie und
     * wird nur gefragt, wenn der Titel nicht reicht; leer = unbekannt.
     */
    suspend fun <T> find(shown: Film<T>, others: List<Film<T>>, people: suspend (T) -> Set<String>): List<SeriesPart<T>> {
        val group = groupOf(shown, others) ?: return emptyList()
        val parts = group.connectedTo(shown, people)
        val byNumber = parts.any { it.year == null }
        return parts
            .sortedWith(compareBy({ if (byNumber) 0 else it.year }, { group.position(it) }, { it.key }))
            .filter { it !== shown }
            .map { SeriesPart(it.item, group.label(it), it.year) }
    }

    /** Die Filme mit demselben Reihennamen wie [shown], jeder einmal. */
    private fun <T> groupOf(shown: Film<T>, others: List<Film<T>>): Group<T>? {
        val sharing = HashMap<String, MutableList<Film<T>>>()
        for (film in listOf(shown) + others.filter { it.item != shown.item }) {
            for (stem in film.stems) sharing.getOrPut(stem) { ArrayList() } += film
        }
        val members = HashMap<String, Set<Film<T>>>()
        fun membersOf(stem: String): Set<Film<T>> = members.getOrPut(stem) {
            val films = sharing.getValue(stem)
            // "Harry Potter und …" neben "Harry Potter and …": nur die Sprache des gezeigten Films, sonst die häufigere.
            val linked = films.filter { it.isLinked(stem) }.groupBy { it.link(stem) }
            val kept = (linked[shown.link(stem)] ?: linked.values.maxByOrNull { it.size }).orEmpty().takeIf { count(it) >= 3 }.orEmpty().toSet()
            films.filterTo(LinkedHashSet()) { !it.isLinked(stem) || it in kept }.takeIf { count(it) in 2..MAX_FILMS }.orEmpty()
        }

        // Der längste gemeinsame Name gewinnt, sonst gehörte "Mission: Impossible" zu "Mission". Ein
        // eindeutiger mit genug Filmen geht vor: "Die Tribute von Panem - Mockingjay Teil 1" und "Teil 2"
        // sind Teile der ganzen Reihe.
        fun bestStem(film: Film<T>): String? {
            val possible = film.stems.filter { film in membersOf(it) }.sortedBy { it.length }
            return possible.firstOrNull { stem -> isDistinctive(stem) && count(membersOf(stem).filter { !it.isPlain(stem) }) >= 3 } ?: possible.lastOrNull()
        }

        val stem = bestStem(shown) ?: return null
        val films = arrayListOf(shown)
        membersOf(stem).filter { it !== shown && bestStem(it) == stem }
            .sortedByDescending { it.mark == shown.mark }
            .forEach { film -> if (films.none { isSame(it, film, stem) }) films += film }
        return if (count(films) < 2) null else Group(stem, films)
    }

    /** Ein Film, der zweimal geführt wird: mit anderem Jahr, unter zwei Untertiteln, mit und ohne Untertitel. */
    private fun <T> isSame(a: Film<T>, b: Film<T>, stem: String): Boolean {
        val apart = if (a.year == null || b.year == null) 0 else abs(a.year - b.year)
        val numbers = a.number(stem) to b.number(stem)
        return when {
            a.key == b.key || (numbers.first != null && numbers.first == numbers.second) -> apart <= 1
            numbers.first != null || numbers.second != null -> false
            else -> apart == 0 && a.year != null && b.year != null && (a.isPlain(stem) || b.isPlain(stem))
        }
    }

    private class Group<T>(private val stem: String, private val films: List<Film<T>>) {
        private val numbered = films.filter { it.number(stem) != null }
        private val lowest = numbered.minOfOrNull { it.number(stem)!! } ?: Int.MAX_VALUE

        /**
         * Teil 1 trägt selten eine Nummer: der letzte Film vor dem ersten nummerierten, der nur wie die
         * Reihe heißt - bei Neuverfilmungen also der richtige -, notfalls einer mit Untertitel ("Hollow
         * Man - Unsichtbare Gefahr" vor "Hollow Man 2"). Schlüssel ist der nummerierte Film.
         */
        private val first: Map<Film<T>, Film<T>> = buildMap {
            if (lowest < 2) return@buildMap
            for (film in numbered.filter { it.number(stem) == lowest }) {
                val earlier = films.filter { it.number(stem) == null && isBefore(it, film) }
                val candidates = earlier.filter { it.isPlain(stem) }
                    .ifEmpty { earlier.filter { lowest <= 3 && it.year != film.year } }
                candidates.maxByOrNull { it.year ?: 0 }?.let { put(film, it) }
            }
        }

        /** "Apollo 13" und "Apollo 18" sind keine Teile: ohne Teil 1 muss es wenigstens eine kleine Nummer geben. */
        private val isCounted = first.isNotEmpty() || lowest <= 8
        private val beginning = (numbered + first.values).minOfOrNull { it.year ?: 0 } ?: 0
        private val isWide = count(films.filter { !it.isPlain(stem) }) >= if (isDistinctive(stem)) 3 else 5

        private fun isBefore(a: Film<T>, b: Film<T>) = a.year == null || b.year == null || a.year <= b.year

        /** Gehören die beiden schon dem Titel nach zusammen? */
        private fun fitByTitle(a: Film<T>, b: Film<T>): Boolean {
            val numbers = listOf(a, b).count { it.number(stem) != null }
            if (numbers == 2) return isCounted
            if (numbers == 0) return isWide && !a.isPlain(stem) && !b.isPlain(stem)
            val (film, other) = if (a.number(stem) != null) a to b else b to a
            if (first[film] === other) return true
            // Spätere Teile lassen die Nummer oft weg: "Predator: Badlands".
            val continues = isCounted && numbered.size + first.size > 1 && (other.year ?: Int.MAX_VALUE) >= beginning
            return !other.isPlain(stem) && (isWide || continues)
        }

        /** [shown] und alles, was mit ihm zusammenhängt - erst dem Titel nach, dann über gemeinsame Mitwirkende. */
        suspend fun connectedTo(shown: Film<T>, people: suspend (T) -> Set<String>): List<Film<T>> {
            val inside = arrayListOf(shown)
            val open = films.filterTo(ArrayList()) { it !== shown }
            while (true) {
                val next = open.filter { film -> inside.any { fitByTitle(it, film) } }.ifEmpty {
                    if (open.size > MAX_LOOKUPS) emptyList() else open.filter { sharesPeople(it, inside, people) }
                }
                if (next.isEmpty()) return inside
                inside += next
                open -= next.toSet()
            }
        }

        /** Verglichen wird mit den zeitlich nächsten Teilen; nennt der Anbieter niemanden, reicht ein eindeutiger Name. */
        private suspend fun sharesPeople(film: Film<T>, inside: List<Film<T>>, people: suspend (T) -> Set<String>): Boolean {
            val own = people(film.item)
            if (own.isEmpty()) return isDistinctive(stem)
            return inside.sortedBy { abs((it.year ?: 0) - (film.year ?: 0)) }.take(MAX_LOOKUPS).any { other ->
                val theirs = people(other.item)
                if (theirs.isEmpty()) isDistinctive(stem) else own.any { it in theirs }
            }
        }

        fun position(film: Film<T>): Int = film.number(stem) ?: if (film.isPlain(stem) || film in first.values) 1 else Int.MAX_VALUE

        fun label(film: Film<T>): String = if (film in first.values) film.name(stem) else film.label(stem)
    }

    /** Höhere Zahlen am Ende gehören zum Titel: "District 97", "Studio 54". */
    private const val MAX_NUMBER = 30

    /** Mehr Filme mit demselben Anfang sind keine Reihe, sondern ein Sender oder eine Rubrik. */
    private const val MAX_FILMS = 40

    /** So viele Filme werden höchstens nach Mitwirkenden gefragt - jeder ist eine Abfrage beim Anbieter. */
    private const val MAX_LOOKUPS = 6
}
