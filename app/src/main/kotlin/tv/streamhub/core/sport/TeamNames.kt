package tv.streamhub.core.sport

import java.text.Normalizer

/**
 * Vereinsnamen vergleichbar machen: das EPG schreibt "VFB Stuttgart", "Borussia M'gladbach",
 * "SV 07 Elversberg", OpenLigaDB "VfB Stuttgart", "Borussia Mönchengladbach" (Kurzname "Gladbach").
 */
object TeamNames {

    /** Rechtsform- und Vereinskürzel, die nichts über den Verein sagen. */
    private val FILLER = setOf(
        "fc", "sv", "vfb", "vfl", "tsg", "sc", "fsv", "bsc", "ssv", "spvgg", "dsc", "rb", "bv", "sg",
        "tsv", "fk", "ac", "as", "cf", "cd", "ud", "afc", "ev", "e", "v", "1", "club", "de", "ca", "rc",
        "ssc", "us", "kv", "krc", "rsc", "sk", "hsv", "the",
    )

    /** Teilen sich mehrere Vereine - als einziges gemeinsames Wort kein Treffer. */
    private val GENERIC = setOf(
        "borussia", "eintracht", "fortuna", "arminia", "kickers", "dynamo", "energie", "rot", "weiss",
        "united", "city", "real", "athletic", "sporting", "olympique", "inter", "union", "atletico",
        "hertha", "holstein", "werder", "alemannia", "rotweiss", "preussen", "stuttgarter",
        // Städte mit mehreren Vereinen.
        "berlin", "munchen", "madrid", "manchester", "milano", "mailand", "london", "hamburg",
        "vienna", "munich", "milan", "roma", "torino", "sevilla", "lisbon", "glasgow", "austria",
    )

    /** Kürzel aus dem EPG bzw. Spitznamen → Wort, das im vollen Namen steht. */
    private val ALIASES = mapOf(
        "hsv" to "hamburger", "fcb" to "bayern", "bvb" to "dortmund", "s04" to "schalke",
        "sge" to "frankfurt", "bmg" to "monchengladbach", "svw" to "bremen", "fcu" to "union",
        "koe" to "koln", "m05" to "mainz", "b04" to "leverkusen", "tsg" to "hoffenheim",
        "scf" to "freiburg", "fca" to "augsburg", "wob" to "wolfsburg", "vfb" to "stuttgart",
        "rbl" to "leipzig", "ksc" to "karlsruher", "fcn" to "nurnberg", "fck" to "kaiserslautern",
        "man utd" to "manchester united", "spurs" to "tottenham", "barca" to "barcelona",
        "gladbach" to "monchengladbach", "mgladbach" to "monchengladbach",
        // Deutsche Namen im EPG ↔ englische bei ESPN (Wappen).
        "wien" to "vienna", "munchen" to "munich", "wac" to "wolfsberger", "neapel" to "napoli", "mailand" to "milan", "rom" to "roma", "turin" to "torino",
        "florenz" to "fiorentina", "genua" to "genoa", "lissabon" to "lisbon", "prag" to "prague",
        "kopenhagen" to "copenhagen", "belgrad" to "belgrade", "athen" to "athens",
        "inter mailand" to "internazionale", "athletic club" to "athletic bilbao",
        "sporting lissabon" to "sporting cp", "sporting lisbon" to "sporting cp", "benfica lissabon" to "benfica",
        "sparta prag" to "sparta prague", "slavia prag" to "slavia prague",
        "deutschland" to "germany", "niederlande" to "netherlands", "osterreich" to "austria",
        "schweiz" to "switzerland", "frankreich" to "france", "spanien" to "spain", "italien" to "italy",
        "belgien" to "belgium", "polen" to "poland", "danemark" to "denmark", "schweden" to "sweden",
        "norwegen" to "norway", "kroatien" to "croatia", "serbien" to "serbia", "ungarn" to "hungary",
        "schottland" to "scotland", "griechenland" to "greece", "rumanien" to "romania",
        // Polnische und portugiesische Sender (Polsat, Eleven, Sport TV).
        "mediolan" to "milan", "inter mediolan" to "internazionale", "inter milao" to "internazionale",
        "madryt" to "madrid", "praga" to "prague", "ostrawa" to "ostrava", "marsylia" to "marseille",
        "neapol" to "napoli", "napoles" to "napoli", "monachium" to "munich", "lizbona" to "lisbon",
        "milao" to "milan", "genova" to "genoa", "sevilha" to "sevilla", "stambul" to "istanbul",
        "man. united" to "manchester united", "man. city" to "manchester city", "man utd." to "manchester united",
        "at. madrid" to "atletico madrid", "mineiro" to "mg",
        "estugarda" to "stuttgart", "munique" to "munich", "b. munique" to "bayern", "bayern munique" to "bayern",
        "drezno" to "dresden", "inter" to "internazionale", "kolonia" to "koln", "colonia" to "koln", "brema" to "bremen", "ath. bilbao" to "athletic bilbao", "sl benfica" to "benfica",
    )

    private val NON_WORD = Regex("""[^a-z0-9]+""")
    private val MARKS = Regex("""\p{Mn}+""")

    /** Kleinbuchstaben ohne Akzente, ß → ss, "M'gladbach" → "mgladbach". */
    fun plain(name: String): String {
        val decomposed = Normalizer.normalize(name.lowercase().replace("ß", "ss"), Normalizer.Form.NFD)
        return MARKS.replace(decomposed, "").replace("'", "").replace("’", "")
    }

    /** Bedeutungstragende Wörter eines Namens, Jahreszahlen und Kürzel entfernt, Spitznamen aufgelöst. */
    fun tokens(name: String): List<String> {
        tokenCache[name]?.let { return it }
        return computeTokens(name).also {
            // Der Abgleich fragt dieselben Namen tausendfach (Fire TV) - begrenzt, damit nichts wächst.
            if (tokenCache.size > 20_000) tokenCache.clear()
            tokenCache[name] = it
        }
    }

    private val tokenCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    private fun computeTokens(name: String): List<String> {
        val text = plain(name).trim()
        ALIASES[text.replace(" ", "")]?.let { return it.split(" ") }
        ALIASES[text]?.let { return it.split(" ") }
        return text.split(NON_WORD)
            .filter { it.isNotBlank() }
            .map { ALIASES[it] ?: it }
            .flatMap { it.split(" ") }
            .filterNot { it in FILLER || it.all(Char::isDigit) }
            .distinct()
            .ifEmpty { text.split(NON_WORD).filter { it.isNotBlank() } }
    }

    /** Fester Schlüssel für Lieblingsvereine: "Hamburger SV" und "HSV" ergeben beide "hamburger". */
    fun key(name: String): String = tokens(name).sorted().joinToString(" ")

    /**
     * Gleicher Verein? [candidates]: alle bekannten Schreibweisen der Gegenseite (voller Name und
     * Kurzname aus OpenLigaDB). Treffer, wenn die Wörter gleich sind, eins im anderen steckt
     * ("bayern" in "bayern munchen") oder ein nicht allgemeines Wort übereinstimmt bzw. auf das
     * andere endet ("mgladbach" ↔ "monchengladbach" über den Kurznamen "gladbach").
     */
    fun same(name: String, candidates: Collection<String>): Boolean {
        val mine = tokens(name)
        if (mine.isEmpty()) return false
        return candidates.any { candidate ->
            val other = tokens(candidate)
            if (other.isEmpty()) return@any false
            if (mine.toSet() == other.toSet()) return@any true
            // Ein Name ganz im anderen: "Bayern" in "Bayern München" - aber nicht bloß "München".
            if (other.containsAll(mine) && mine.any { it !in GENERIC }) return@any true
            if (mine.containsAll(other) && other.any { it !in GENERIC }) return@any true
            mine.any { m ->
                m.length >= 4 && m !in GENERIC && other.any { o ->
                    o !in GENERIC && (
                        o == m ||
                            (o.length >= 5 && m.length >= 5 && (o.endsWith(m) || m.endsWith(o))) ||
                            // Umschrift: "Al-Hazm" ↔ "Al Hazem", "Maritimo" ↔ "Marítimo" ist schon gleich.
                            // Aber nicht bloß ein Buchstabe hinten dran: "Bayer" (Leverkusen) ≠ "Bayern".
                            (o.length >= 4 && o[0] == m[0] && oneEditApart(o, m) && !o.startsWith(m) && !m.startsWith(o))
                        )
                }
            }
        }
    }

    /** Höchstens ein Zeichen eingefügt, gelöscht oder ersetzt. */
    private fun oneEditApart(a: String, b: String): Boolean {
        if (a == b) return true
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++; j++
                continue
            }
            if (++edits > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }

    /** Kürzel für die Kachel ohne Wappen: "Hamburger SV" → "HS", "Bayern" → "BA". */
    fun initials(name: String): String {
        val words = name.split(NON_WORD_ANY).filter { w -> w.isNotBlank() && w.any { it.isLetter() } && plain(w) !in FILLER }
        return when {
            words.isEmpty() -> name.take(2).uppercase()
            words.size == 1 -> words[0].take(3).uppercase()
            else -> words.take(2).joinToString("") { it.take(1) }.uppercase()
        }
    }

    private val NON_WORD_ANY = Regex("""[^\p{L}\p{N}]+""")
}
