package tv.streamhub.core.sport

/**
 * Ein Wettbewerb in der Sport-Übersicht. [apiShortcut]: Kürzel bei OpenLigaDB, falls es dort
 * Spielpläne gibt (dann Wappen und genaue Anstoßzeit), sonst null - die Spiele kommen dann nur
 * aus dem Programm. [order]: Reihenfolge der Gruppen innerhalb eines Tages.
 */
data class Competition(
    val id: String,
    val label: String,
    val apiShortcut: String?,
    val order: Int,
    /** Ligen bei ESPN, deren Vereinslisten Wappen liefern, wo OpenLigaDB keine hat (siehe TeamCrests). */
    val crestLeagues: List<String> = emptyList(),
) {
    /** "Fußball" ohne Liga - beim Zusammenfassen zählt dann der genauere Wettbewerb. */
    val isGeneric: Boolean get() = id == "fussball"
}

/** Eine Sendung, die nach Spiel (oder Konferenz) aussieht - so, wie das EPG sie nennt. */
data class EpgMatch(
    val competition: Competition,
    /** null bei einer Konferenz. */
    val home: String?,
    val away: String?,
    /** "Live" im Titel - Wiederholungen tragen das nicht. */
    val live: Boolean,
)

/**
 * Erkennt Spiele in Sendungstiteln des Anbieter-EPGs. Am 28.11.2026 an echten Daten geprüft:
 *
 * - `Live BL: Hamburger SV - FC Bayern München, 11. Spieltag` (Sky)
 * - `Live BL: VfB Stuttgart - Eintracht Frankfurt, tipico Topspiel der Woche, 11. Spieltag`
 * - `Live 2. BL: Hertha BSC - Karlsruher SC, 13. Spieltag`
 * - `Live LaLiga 26/27: FC Málaga - Athletic Club Bilbao` (DAZN)
 * - `Bundesliga 26/27: Hamburger SV - FC Bayern München` (DAZN, Wiederholung ohne "Live")
 * - `2. Bundesliga Live - Topspiel: VfL Osnabrück - Hannover 96` (Nitro)
 * - `Live Bundesliga Konferenz 26/27: 11. Spieltag`, `Live 2. BL: Samstags-Konferenz, 13. Spieltag`
 *
 * Kein Spiel: Vorberichte und Zusammenfassungen (`Live BL: HSV - FCB: NEO.bet Countdown`,
 * `BL: Highlghts XXL: SVW - BMG`, `Live BL: Tactical Feed: VFB - SGE`, `BL: Multiview` …).
 */
object EpgMatchParser {

    private val BL1 = Competition("bl1", "Bundesliga", "bl1", 0, listOf("ger.1"))
    private val BL2 = Competition("bl2", "2. Bundesliga", "bl2", 1, listOf("ger.2"))
    private val BL3 = Competition("bl3", "3. Liga", "bl3", 2)
    private val POKAL = Competition("dfb", "DFB-Pokal", "dfb", 3, listOf("ger.1", "ger.2"))
    private val UCL = Competition("ucl", "Champions League", "ucl", 4, listOf("uefa.champions"))
    private val UEL = Competition("uel", "Europa League", null, 5, listOf("uefa.europa"))
    private val UECL = Competition("uecl", "Conference League", null, 6, listOf("uefa.europa.conf"))
    private val NATIONS = Competition("nations", "Nations League", null, 7, listOf("uefa.nations"))
    private val PL = Competition("pl", "Premier League", null, 8, listOf("eng.1"))
    private val EFL = Competition("efl", "Championship", null, 9, listOf("eng.2"))
    private val LALIGA = Competition("laliga", "LaLiga", null, 10, listOf("esp.1"))
    private val SERIE_A = Competition("seriea", "Serie A", null, 11, listOf("ita.1"))
    private val LIGUE1 = Competition("ligue1", "Ligue 1", null, 12, listOf("fra.1"))
    private val AT_BL = Competition("atbl", "Bundesliga Österreich", null, 13, listOf("aut.1"))
    // SRF/blue: "Super League: Servette Genf - FC Lausanne-Sport" - ESPN hat die Schweiz oft ohne Spiele.
    private val SUI1 = Competition("sui1", "Super League (Schweiz)", null, 13, listOf("sui.1"))
    private val SUI2 = Competition("sui2", "Challenge League (Schweiz)", null, 14, listOf("sui.2"))
    // "Fußball: …" ohne Liga kommt von blue Sport (Schweiz) und Sky Austria.
    // Dort laufen auch Europapokal-Spiele ("Fussball: AFC Ajax - FC Thun").
    /**
     * Wo die Wappen für "Fußball: A - B" (Liga unbekannt) gesucht werden - die Liste, in der ein
     * Verein genau steht, gewinnt; stehen beide in derselben Landesliga, heißt das Spiel so.
     */
    val GENERIC_CREST_LEAGUES = listOf(
        "ger.1", "ger.2", "uefa.champions", "uefa.europa", "uefa.europa.conf", "eng.1", "esp.1", "ita.1",
        "fra.1", "aut.1", "sui.1", "ned.1", "por.1", "tur.1", "bel.1", "sco.1", "ger.3",
    )

    private val FUSSBALL = Competition("fussball", "Fußball", null, 20, GENERIC_CREST_LEAGUES)

    /**
     * Alle Wettbewerbe mit OpenLigaDB-Spielplan. Die hinteren sind Community-Ligen bei OpenLigaDB
     * (am 28.11.2026 für 2026/27 vorhanden) - Lücken, die ESPN nicht abdeckt.
     */
    val apiCompetitions: List<Competition> = listOf(
        BL1, BL2, BL3, POKAL, UCL,
        Competition("ffb1", "Frauen-Bundesliga", "ffb1", 14),
        Competition("dfbf", "DFB-Pokal Frauen", "dfbf", 14),
        Competition("rln", "Regionalliga Nord", "rln", 15),
        Competition("rlno", "Regionalliga Nordost", "rlno", 15),
        Competition("regio-bayern", "Regionalliga Bayern", "regio-bayern", 15),
        Competition("DFBN", "Länderspiel", "DFBN", 8),
        Competition("u21dfb", "U21-Länderspiel", "u21dfb", 9),
    )

    private val SPORTDIGITAL = Regex(
        """^(?:fu(?:ß|ss)ball\s+)?(?:live\s+)?(.+?) - (.+?), (.+?) \((?:\d+\. Spieltag|[^)]*Runde)[^)]*\)$""",
        RegexOption.IGNORE_CASE,
    )
    private val FUSSBALL_LEAD = Regex("""^fu(?:ß|ss)ball\s+(live\s+)?([^:,]+?) - ([^:,]+)$""", RegexOption.IGNORE_CASE)

    /** "Live" irgendwo als eigenes Wort: "Live BL: …", "Fußball LIVE …", "2. Bundesliga Live - …". */
    private val LIVE_WORD = Regex("""(?i)(^|[\s:(])(live|direto|directo|en vivo|na żywo)([\s:)]|$)""")

    fun isLive(title: String): Boolean = LIVE_WORD.containsMatchIn(title)

    /** Vorspann ohne Doppelpunkt (sportdigital): "Fußball LIVE Al-Ettifaq - Al-Hilal". */
    private val LEAD_WORDS = Regex("""(?i)^((fu(ß|ss)ball|live|sportarena|soccer)\s+)+""")
    private val PARENTHESES = Regex("""\s*\([^)]*\)""")

    /**
     * Alle möglichen Paarungen in einem Titel, egal in welcher Form - für den Abgleich mit einem
     * Spielplan, der dann entscheidet, ob es wirklich ein Spiel ist (beide Vereine + Uhrzeit).
     * "Feyenoord Rotterdam - Ajax Amsterdam, Eredivisie (14. Spieltag)", "sportarena: 3. Liga live -
     * 1. FC Saarbrücken - Alemannia Aachen", "Sportschau - Fußball: Bundesliga, 11. Spieltag, SV Werder
     * Bremen - Borussia Mönchengladbach", "Palmeiras (BRA) - Estudiantes (ARG)".
     */
    fun pairs(title: String): List<Pair<String, String>> {
        val clean = normalize(title)
        if (EXCLUDED.any { it in clean.lowercase() }) return emptyList()
        val tail = clean.substringAfterLast(": ").ifBlank { clean }
        val result = ArrayList<Pair<String, String>>()
        fun side(text: String): String {
            // Ziggo, Arena Sport, Sky UK: "⋗ Arsenal – Manchester City. Premier League".
            var t = LEAD_SYMBOLS.replace(text, "")
            TRAILING_LEAGUE.matchEntire(t)?.let { t = it.groupValues[1] }
            return PARENTHESES.replace(LEAD_WORDS.replace(t, ""), "").trim()
        }
        for (part in tail.split(", ")) {
            // "A - B"; portugiesische Sender "Liga Portugal Betclic - Gil Vicente x Estoril (Direto)",
            // französische "Borussia Dortmund / Bayer Leverkusen", englische "A vs B".
            for (piece in part.split(" - ")) {
                OTHER_SEPARATOR.split(piece).takeIf { it.size == 2 }?.let { (h, a) ->
                    if (plausibleTeam(side(h)) && plausibleTeam(side(a))) result += side(h) to side(a)
                }
            }
            if (" - " !in part) continue
            val sides = part.split(" - ").map(::side)
            for (i in 0 until sides.size - 1) {
                val home = sides[i]
                val away = sides[i + 1]
                if (plausibleTeam(home) && plausibleTeam(away)) result += home to away
            }
        }
        return result
    }

    private val OTHER_SEPARATOR = Regex(""" (?:x|/|vs\.?|v) """, RegexOption.IGNORE_CASE)

    private val SPACES = Regex("""\s+""")
    private val LEAD_SYMBOLS = Regex("""^[^\p{L}\p{N}]+""")
    private val TRAILING_LEAGUE = Regex(
        """^(.+?)\. (?=.*(?i:liga|league|serie|cup|pokal|premier|bundesliga|ligue|eredivisie|champions|europa|conference|prvaka|kup))(.+)$""",
    )
    private val DASH = Regex(""" [–—] """)

    /** Leerzeichen zusammengefasst, Gedankenstrich als Bindestrich ("Al Ahli – Al Taawoun", M+ Spanien). */
    private fun normalize(title: String): String = DASH.replace(SPACES.replace(title, " ").trim(), " - ")

    /**
     * US- und spanische Sender nennen nur die Liga: "MLS Soccer", "Saudi League Soccer", "Fútbol
     * LaLiga" (28.11.2026). Ergebnis: ESPN-Kürzel der Liga, null = kein solcher Titel. Welches
     * Spiel es ist, entscheidet die Übersicht über die Uhrzeit.
     */
    fun leagueOnly(title: String): String? {
        val lower = TeamNames.plain(normalize(title)).trim()
        val m = LEAGUE_ONLY.matchEntire(lower) ?: return null
        val name = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
            .removePrefix("english ").removePrefix("spanish ").removePrefix("italian ").removePrefix("german ")
            .removePrefix("french ").removePrefix("dutch ").removePrefix("portuguese ").removePrefix("scottish ")
        if (name.isEmpty()) return null
        LEAGUE_ONLY_NAMES[name]?.let { return it }
        KNOWN[name]?.crestLeagues?.singleOrNull()?.let { return it }
        return EspnSoccer.competitionNamed(name)?.crestLeagues?.singleOrNull()
    }

    private val LEAGUE_ONLY = Regex("""^(?:futbol|football|soccer)[: ]+(.+)$|^(.+?) soccer$""")

    private val LEAGUE_ONLY_NAMES = mapOf(
        "mls" to "usa.1", "major league" to "usa.1", "major league soccer" to "usa.1", "saudi league" to "ksa.1",
        "saudi pro league" to "ksa.1", "roshn saudi league" to "ksa.1", "liga mx" to "mex.1", "mexican league" to "mex.1",
        "laliga" to "esp.1", "la liga" to "esp.1", "serie b" to "ita.2", "bundesliga" to "ger.1", "2. bundesliga" to "ger.2",
        "eredivisie" to "ned.1", "primeira liga" to "por.1", "liga portugal" to "por.1", "efl championship" to "eng.2",
        "championship" to "eng.2", "fa cup" to "eng.fa", "carabao cup" to "eng.league_cup", "copa del rey" to "esp.copa_del_rey",
        "uefa champions league" to "uefa.champions", "champions league" to "uefa.champions",
        "uefa europa league" to "uefa.europa", "europa league" to "uefa.europa", "concacaf champions cup" to "concacaf.champions",
        "copa libertadores" to "conmebol.libertadores", "brasileirao" to "bra.1", "liga argentina" to "arg.1",
    )

    /** Kürzel bzw. Name im EPG (klein geschrieben) → Wettbewerb. */
    private val KNOWN: Map<String, Competition> = buildMap {
        listOf("bl", "bundesliga", "1. bundesliga", "1. bl").forEach { put(it, BL1) }
        listOf("2. bl", "2. bundesliga").forEach { put(it, BL2) }
        listOf("3. liga", "3. bl").forEach { put(it, BL3) }
        listOf("dfb-pokal", "dfb pokal", "pokal").forEach { put(it, POKAL) }
        listOf("cl", "ucl", "champions league", "uefa champions league").forEach { put(it, UCL) }
        listOf("el", "uel", "europa league", "uefa europa league").forEach { put(it, UEL) }
        listOf("ecl", "uecl", "conference league", "uefa conference league").forEach { put(it, UECL) }
        listOf("pl", "premier league").forEach { put(it, PL) }
        listOf("laliga", "la liga").forEach { put(it, LALIGA) }
        listOf("serie a").forEach { put(it, SERIE_A) }
        listOf("ligue 1", "l1").forEach { put(it, LIGUE1) }
        listOf("efl", "championship", "efl championship").forEach { put(it, EFL) }
        listOf("uefa nations league", "nations league").forEach { put(it, NATIONS) }
        // Sky Austria schreibt "Live Admiral BL: …" (28.11.2026).
        listOf("admiral bundesliga", "admiral bl").forEach { put(it, AT_BL) }
        listOf("super league", "brack.ch super league", "credit suisse super league").forEach { put(it, SUI1) }
        listOf("challenge league", "dieci challenge league").forEach { put(it, SUI2) }
        listOf("fußball", "fussball").forEach { put(it, FUSSBALL) }
    }

    /** Diese Wörter machen aus einem Titel mit Paarung trotzdem kein Spiel. */
    private val EXCLUDED = listOf(
        "countdown", "highlight", "highlght", "multiview", "tactical feed", "hinweis", "alle spiele",
        "remix", "matchplan", "analyse", "magazin", "es folgt", "pressekonferenz", "studio", "vorbericht",
        "zusammenfassung", "best of", "classics", "klassiker", "doku",
        // Fußballmagazin bei Sky Austria: "Fußball: Heimspiel - Austria Salzburg" ist keine Paarung.
        "heimspiel", "backstage", "features", "stories", "legenden", "porträt", "portrait",
        // "Spoiler Alert - Die KI-Vorschau" (Sky, 18.12.2026) sah aus wie ein Spiel zweier Mannschaften.
        "vorschau", "spoiler alert",
        // Portugiesisch/Polnisch: Vorschau, Sondersendung, Zusammenfassung.
        "antevisão", "antevisao", "especiais", "resumo", "magazyn", "skrót",
    )

    /** "Live " vorne, Wettbewerb, optional eine Saison "26/27", dann ":" und der Rest. */
    private val HEAD = Regex("""^(live:?\s+)?(.{2,40}?)(?:\s+\d{2}/\d{2})?\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)

    /** "2. Bundesliga Live - Topspiel" - Nitro schreibt "Live" hinter den Wettbewerb. */
    private val LIVE_SUFFIX = Regex("""^(.+?)\s+live(?:\s+-\s+.*)?$""", RegexOption.IGNORE_CASE)

    fun parse(title: String): EpgMatch? {
        val clean = normalize(title)
        val lower = clean.lowercase()
        if (EXCLUDED.any { it in lower }) return null
        // sportdigital: "Feyenoord Rotterdam - Ajax Amsterdam, Eredivisie (14. Spieltag)" - der
        // Spieltag in Klammern macht es eindeutig, der Wettbewerb steht hinten.
        SPORTDIGITAL.matchEntire(clean)?.let { m ->
            val (home, away, comp) = m.destructured
            if (plausibleTeam(home) && plausibleTeam(away)) {
                val competition = KNOWN[comp.lowercase()] ?: EspnSoccer.competitionNamed(comp) ?: Competition("x:${comp.lowercase()}", comp, null, 45)
                return EpgMatch(competition, home.trim(), away.trim(), live = isLive(clean))
            }
        }
        // "Fußball LIVE Al-Ettifaq - Al-Hilal", "Fußball  PSV Eindhoven - Go Ahead Eagles"
        FUSSBALL_LEAD.matchEntire(clean)?.let { m ->
            val home = PARENTHESES.replace(m.groupValues[2], "").trim()
            val away = PARENTHESES.replace(m.groupValues[3], "").trim()
            if (plausibleTeam(home) && plausibleTeam(away)) return EpgMatch(FUSSBALL, home, away, live = m.groupValues[1].isNotBlank())
        }
        polish(clean)?.let { return it }
        portuguese(clean)?.let { return it }
        val head = HEAD.matchEntire(clean) ?: return null
        var live = head.groupValues[1].isNotEmpty()
        var compText = head.groupValues[2].trim()
        val rest = head.groupValues[3].trim()

        LIVE_SUFFIX.matchEntire(compText)?.let {
            compText = it.groupValues[1].trim()
            live = true
        }
        val compLower = compText.lowercase()

        if ("konferenz" in lower) {
            val competition = competitionFor(compLower.removeSuffix(" konferenz").trim()) ?: return null
            return EpgMatch(competition, home = null, away = null, live = live)
        }

        val competition = competitionFor(compLower) ?: return null
        // Paarung bis zum ersten Komma ("…, 11. Spieltag"); ein weiterer Doppelpunkt heißt
        // Zusatzsendung ("HSV - FCB: NEO.bet Countdown").
        val pairing = rest.substringBefore(",").trim()
        if (':' in pairing) return null
        val sides = pairing.split(" - ")
        if (sides.size != 2) return null
        val home = sides[0].trim()
        val away = sides[1].trim()
        if (!plausibleTeam(home) || !plausibleTeam(away)) return null
        return EpgMatch(competition, home, away, live)
    }

    /**
     * Nur bekannte Fußball-Wettbewerbe. Unbekannte auch nicht mit "Live": "Live MotoGP: Sprint - GP
     * Valencia" sähe sonst wie eine Paarung aus, ebenso "Tatort: Borowski - Der stille Gast".
     */

    private fun competitionFor(compLower: String): Competition? = KNOWN[compLower]

    /**
     * Polsat/Eleven/TVP: "Piłka nożna: Liga czeska - mecz: SK Slavia Praga - FC Banik Ostrawa",
     * "Piłka nożna: Serie A Enilive: Inter Mediolan - Genoa CFC". "Piłka nożna" = Fußball - damit
     * sind auch Ligen ohne ESPN-Spielplan (Tschechien, Polen 2. Liga) sicher als Spiel erkannt.
     */
    private val POLISH = Regex("""^piłka nożna:\s*(.+?)(?:\s+-\s+mecz)?:\s*([^:]+?) - ([^:]+)$""", RegexOption.IGNORE_CASE)

    private val POLISH_LEAGUES = mapOf(
        "liga czeska" to "cze.1", "liga hiszpańska" to "esp.1", "liga włoska" to "ita.1", "liga francuska" to "fra.1",
        "liga holenderska" to "ned.1", "liga portugalska" to "por.1", "liga angielska" to "eng.1", "liga niemiecka" to "ger.1",
        "liga turecka" to "tur.1", "liga belgijska" to "bel.1", "liga szkocka" to "sco.1", "ekstraklasa" to "pol.1",
        "pko bp ekstraklasa" to "pol.1", "liga europy uefa" to "uefa.europa", "liga mistrzów uefa" to "uefa.champions",
        "liga konferencji uefa" to "uefa.europa.conf", "serie a enilive" to "ita.1", "liga saudyjska" to "ksa.1",
    )

    /** Ligen, die ESPN nicht in seiner Tabelle führt - deutsche Namen für die Kachel. */
    private val OWN_LABELS = mapOf(
        "cze.1" to "Chance Liga (Tschechien)", "pol.1" to "Ekstraklasa (Polen)",
        "betclic 1. liga" to "1. Liga (Polen)", "betclic 2. liga" to "2. Liga (Polen)",
        "sts puchar polski" to "Puchar Polski (Polen)", "puchar polski" to "Puchar Polski (Polen)",
    )

    /**
     * Sport TV: "Liga Portugal 2 - Penafiel x Benfica B (Direto)" - ESPN führt die 2. Liga nicht.
     * Nur namentlich bekannte Fußball-Ligen: "Liga Placard" ist Futsal, "Liga Betclic" Basketball.
     */
    private val PORTUGUESE = Regex("""^(?:jogo\s+)?(liga portugal 2|liga portugal betclic|taça de portugal|taca de portugal|liga 3 placard)(?:\s+\d{4}-\d{2,4})?\s+-\s+(.+?) x (.+?)(\s*\(direto\))?$""", RegexOption.IGNORE_CASE)

    private val PORTUGUESE_LEAGUES = mapOf(
        "liga portugal 2" to Competition("por2", "Liga Portugal 2", null, 46),
        // "Liga 3 Placard" ist Fußball (3. Liga), "Liga Placard" allein Futsal.
        "liga 3 placard" to Competition("por3", "Liga 3 (Portugal)", null, 47),
        "liga portugal betclic" to Competition("espn:por.1", "Primeira Liga", null, 46, listOf("por.1")),
        "taça de portugal" to Competition("ptcup", "Taça de Portugal", null, 46, listOf("por.1")),
        "taca de portugal" to Competition("ptcup", "Taça de Portugal", null, 46, listOf("por.1")),
    )

    private fun portuguese(clean: String): EpgMatch? {
        val m = PORTUGUESE.matchEntire(clean) ?: return null
        val home = m.groupValues[2].trim()
        // BenficaTV: "Jogo Liga Portugal 2 - SLB B x Avs Futebol Sad - 11ª Jornada (Direto)".
        val away = m.groupValues[3].substringBefore(" - ").trim()
        if (!plausibleTeam(home) || !plausibleTeam(away)) return null
        val competition = EspnSoccer.competitionNamed(m.groupValues[1]) ?: PORTUGUESE_LEAGUES[m.groupValues[1].lowercase()] ?: return null
        return EpgMatch(competition, home, away, live = m.groupValues[4].isNotBlank())
    }

    private fun polish(clean: String): EpgMatch? {
        val m = POLISH.matchEntire(clean) ?: return null
        // "Puchar Niemiec: 1/8 finału", "STS Puchar Polski - mecz 1/8 finału": die Runde gehört nicht zum Namen.
        val comp = m.groupValues[1].substringBefore(":").substringBefore(" - mecz").trim()
        val home = PARENTHESES.replace(m.groupValues[2], "").trim()
        val away = PARENTHESES.replace(m.groupValues[3], "").trim()
        if (!plausibleTeam(home) || !plausibleTeam(away)) return null
        if (comp.lowercase() == "puchar niemiec") {
            return EpgMatch(POKAL, home, away, live = isLive(clean))
        }
        val slug = POLISH_LEAGUES[comp.lowercase()]
        val competition = slug?.let(EspnSoccer::competitionForSlug)
            ?: slug?.let { OWN_LABELS[it] }?.let { Competition("espn:$slug", it, null, 45, listOf(slug)) }
            ?: OWN_LABELS[comp.lowercase()]?.let { Competition("x:${comp.lowercase()}", it, null, 45) }
            ?: KNOWN[comp.lowercase()]
            ?: EspnSoccer.competitionNamed(comp)
            ?: Competition("x:${comp.lowercase()}", comp, null, 45)
        return EpgMatch(competition, home, away, live = isLive(clean))
    }

    /** Klammern stehen in Sendungsnamen ("PL Stories (Norwich - The Nearly Men)"), nie in Vereinsnamen. */
    private fun plausibleTeam(name: String): Boolean =
        name.length in 2..40 && name.any { it.isLetter() } && name.count { it == ' ' } <= 5 && '(' !in name && ')' !in name
}
