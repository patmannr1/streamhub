package tv.streamhub.core.sport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Mit echten Titeln aus dem Anbieter-EPG und Spielen aus OpenLigaDB vom 28.11.2026. */
class SportBoardTest {

    private val berlin: TimeZone = TimeZone.getTimeZone("Europe/Berlin")

    private fun at(text: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = berlin }.parse(text)!!.time

    // ---------- Titel ----------

    @Test
    fun parsesSkyBundesliga() {
        val m = EpgMatchParser.parse("Live BL: Hamburger SV - FC Bayern München, 11. Spieltag")
        assertNotNull(m)
        assertEquals("bl1", m!!.competition.id)
        assertEquals("Hamburger SV", m.home)
        assertEquals("FC Bayern München", m.away)
        assertTrue(m.live)
    }

    @Test
    fun parsesVariants() {
        val topspiel = EpgMatchParser.parse("Live BL: VfB Stuttgart - Eintracht Frankfurt, tipico Topspiel der Woche, 11. Spieltag")!!
        assertEquals("Eintracht Frankfurt", topspiel.away)
        val bl2 = EpgMatchParser.parse("Live 2. BL: Hertha BSC - Karlsruher SC, 13. Spieltag")!!
        assertEquals("bl2", bl2.competition.id)
        val dazn = EpgMatchParser.parse("Live LaLiga 26/27: FC Málaga - Athletic Club Bilbao")!!
        assertEquals("laliga", dazn.competition.id)
        assertEquals("Athletic Club Bilbao", dazn.away)
        val nitro = EpgMatchParser.parse("2. Bundesliga Live - Topspiel: VfL Osnabrück - Hannover 96")!!
        assertEquals("bl2", nitro.competition.id)
        assertTrue(nitro.live)
        assertEquals("VfL Osnabrück", nitro.home)
        val repeat = EpgMatchParser.parse("Bundesliga 26/27: Hamburger SV - FC Bayern München")!!
        assertFalse(repeat.live)
        val pl = EpgMatchParser.parse("PL: Manchester United - FC Brentford, 12. Spieltag")!!
        assertEquals("pl", pl.competition.id)
    }

    @Test
    fun parsesConferences() {
        val dazn = EpgMatchParser.parse("Live Bundesliga Konferenz 26/27: 11. Spieltag")!!
        assertEquals("bl1", dazn.competition.id)
        assertNull(dazn.home)
        val sky = EpgMatchParser.parse("Live 2. BL: Samstags-Konferenz, 13. Spieltag")!!
        assertEquals("bl2", sky.competition.id)
        assertNull(sky.home)
    }

    @Test
    fun parsesSkyAustriaAndMore() {
        val at = EpgMatchParser.parse("Live Admiral BL: FK Austria Wien - RZ Pellets WAC, 14. Runde")!!
        assertEquals("atbl", at.competition.id)
        assertEquals("FK Austria Wien", at.home)
        assertEquals("RZ Pellets WAC", at.away)
        assertNull(EpgMatchParser.parse("Live Admiral BL: Sonntags-Konferenz, 14. Runde")!!.home)
        assertEquals("efl", EpgMatchParser.parse("Live EFL: Preston North End - Norwich City, 18. Spieltag")!!.competition.id)
        assertEquals("nations", EpgMatchParser.parse("UEFA Nations League 26/27: Deutschland - Niederlande")!!.competition.id)
        // Fußballmagazin "Heimspiel" bei Sky Austria - keine Paarung.
        assertNull(EpgMatchParser.parse("Fußball: Heimspiel - Austria Salzburg"))
        assertNull(EpgMatchParser.parse("Heimspiel - Der Fussball-Talk"))
        assertNull(EpgMatchParser.parse("Live Admiral BL: Analyse"))
        // Vorschau-Sendung - "Spoiler Alert" spielt nicht gegen "Die KI-Vorschau".
        assertNull(EpgMatchParser.parse("Fußball: Spoiler Alert – Die KI-Vorschau"))
        assertNull(EpgMatchParser.parse("Live BL: Spoiler Alert - Die KI-Vorschau, 14. Spieltag"))
        assertTrue(EpgMatchParser.pairs("Fußball: Spoiler Alert – Die KI-Vorschau").isEmpty())
    }

    @Test
    fun findsCrestsInEspnLists() {
        fun t(vararg names: String) = CrestTeam(names.toList(), names.first())
        val austria = listOf(
            t("Austria Lustenau"), t("Austria Vienna", "Vienna"), t("Grazer AK", "Grazer"), t("LASK Linz"),
            t("RB Salzburg"), t("Rapid Vienna"), t("SC Rheindorf Altach", "SC Rheindorf"), t("SK Sturm Graz", "Sturm Graz"),
            t("SV Josko Ried"), t("TSV Hartberg"), t("WSG Swarovski Tirol", "Swarovski Tirol"), t("Wolfsberger AC", "Wolfsberger"),
        )
        fun crest(name: String, teams: List<CrestTeam>) = TeamCrests.bestMatch(name, teams)?.logo
        assertEquals("Austria Vienna", crest("FK Austria Wien", austria))
        assertEquals("Wolfsberger AC", crest("RZ Pellets WAC", austria))
        assertEquals("SK Sturm Graz", crest("SK Puntigamer Sturm Graz", austria))
        assertEquals("Grazer AK", crest("Grazer AK 1902", austria))
        assertEquals("SV Josko Ried", crest("SV Oberbank Ried", austria))
        assertEquals("TSV Hartberg", crest("TSV Egger Glas Hartberg", austria))
        assertEquals("Rapid Vienna", crest("SK Rapid", austria))
        assertEquals("Austria Lustenau", crest("SC Austria Lustenau", austria))
        assertEquals("RB Salzburg", crest("FC Red Bull Salzburg", austria))
        assertEquals("LASK Linz", crest("LASK", austria))
        assertEquals("SC Rheindorf Altach", crest("SCR Altach", austria))
        assertEquals("WSG Swarovski Tirol", crest("WSG Tirol", austria))

        val italy = listOf(t("AC Milan", "Milan"), t("AS Roma"), t("Lazio"), t("Napoli"), t("Sassuolo"), t("Internazionale", "Inter Milan"))
        assertEquals("Napoli", crest("SSC Neapel", italy))
        assertEquals("Sassuolo", crest("Sassuolo Calcio", italy))
        assertEquals("Lazio", crest("Lazio Rom", italy))
        assertEquals("AS Roma", crest("AS Rom", italy))
        assertEquals("AC Milan", crest("AC Mailand", italy))
        assertEquals("Internazionale", crest("Inter Mailand", italy))

        val spain = listOf(t("Athletic Club", "Athletic"), t("Atlético Madrid", "Atlético"), t("Málaga"), t("Real Betis"), t("Rayo Vallecano"))
        assertEquals("Athletic Club", crest("Athletic Club Bilbao", spain))
        assertEquals("Málaga", crest("FC Málaga", spain))
        assertNull(crest("Real Madrid", spain))

        val nations = listOf(t("Germany"), t("Netherlands"), t("Austria"))
        assertEquals("Germany", crest("Deutschland", nations))
        assertEquals("Austria", crest("Österreich", nations))
    }

    @Test
    fun readsEspnTeamList() {
        val body = """{"sports":[{"leagues":[{"teams":[{"team":{"displayName":"SK Sturm Graz","shortDisplayName":"Sturm Graz","name":"Sturm Graz","abbreviation":"STG","logos":[{"href":"https://a.espncdn.com/i/teamlogos/soccer/500/3746.png"}]}}]}]}]}"""
        val teams = TeamCrests.parseEspnTeams(kotlinx.serialization.json.Json { ignoreUnknownKeys = true }, body)
        assertEquals(listOf("SK Sturm Graz", "Sturm Graz"), teams.single().names)
        assertEquals("https://a.espncdn.com/combiner/i?img=/i/teamlogos/soccer/500/3746.png&w=80&h=80", teams.single().logo)
    }

    @Test
    fun findsPairsInAnyTitleFormat() {
        assertEquals(listOf("Feyenoord Rotterdam" to "Ajax Amsterdam"), EpgMatchParser.pairs("Feyenoord Rotterdam - Ajax Amsterdam, Eredivisie (14. Spieltag)"))
        assertEquals(listOf("Al-Ettifaq" to "Al-Hilal"), EpgMatchParser.pairs("Fußball LIVE Al-Ettifaq - Al-Hilal"))
        assertEquals(listOf("Palmeiras" to "Estudiantes"), EpgMatchParser.pairs("Fußball  Palmeiras (BRA) - Estudiantes (ARG)"))
        assertTrue(("1. FC Saarbrücken" to "Alemannia Aachen") in EpgMatchParser.pairs("sportarena: 3. Liga live - 1. FC Saarbrücken - Alemannia Aachen"))
        assertTrue(("SV Werder Bremen" to "Borussia Mönchengladbach") in
            EpgMatchParser.pairs("Sportschau - Fußball: Bundesliga, 11. Spieltag, SV Werder Bremen - Borussia Mönchengladbach"))
        assertTrue(EpgMatchParser.isLive("Fußball LIVE Al-Ettifaq - Al-Hilal"))
        assertFalse(EpgMatchParser.isLive("Feyenoord Rotterdam - Ajax Amsterdam, Eredivisie (14. Spieltag)"))
        assertTrue(EpgMatchParser.pairs("BL: Highlghts XXL: SVW - BMG, 11. Spieltag").isEmpty())
    }

    @Test
    fun matchesWorldwideFixturesRegardlessOfTitle() {
        val ned = EspnSoccer.competition(725)
        assertEquals("Eredivisie", ned.label)
        val fixtures = listOf(
            ApiMatch("espn:1", ned, parseUtc("2026-11-29T13:30Z")!!, team("Feyenoord Rotterdam", "Feyenoord"), team("Ajax Amsterdam", "Ajax"), false, null, null),
            ApiMatch("espn:2", EspnSoccer.competition(21231), parseUtc("2026-11-28T12:15Z")!!, team("Al Hazem", "Al Hazem"), team("Al Nassr", "Al Nassr"), false, null, null),
        )
        val programme = listOf(
            EpgCandidate("DE: SPORTDIGITAL FUSSBALL HD", "DE: SPORTDIGITAL FUSSBALL HD", "Feyenoord Rotterdam - Ajax Amsterdam, Eredivisie (14. Spieltag)", at("2026-11-29 14:25"), at("2026-11-29 16:30")),
            EpgCandidate("DE: SPORTDIGITAL FUSSBALL HD", "DE: SPORTDIGITAL FUSSBALL HD", "Fußball LIVE Al-Hazm - Al-Nassr", at("2026-11-28 13:05"), at("2026-11-28 15:10")),
            // Sendung über Fußball - kein Spielplan-Treffer, und die Bundesliga hat einen vollständigen Spielplan.
            EpgCandidate("DE: Sky Sport Bundesliga HD", "DE: Sky Sport Bundesliga HD", "BL: Akte Vuskovic - Doping. Skandal. Zweifel.", at("2026-11-28 22:45"), at("2026-11-28 23:30")),
            // sportdigital doppelt: einmal mit, einmal ohne Liga - ein Spiel, genauer Wettbewerb.
            EpgCandidate("DE: SPORTDIGITAL FUSSBALL HD", "DE: SPORTDIGITAL FUSSBALL HD", "Fußball LIVE FC Zlin - Sparta Prag", at("2026-11-29 17:55"), at("2026-11-29 20:00")),
            EpgCandidate("DE: Sportdigital HD", "DE: Sportdigital HD", "FC Zlin - Sparta Prag, Chance Liga (17. Spieltag)", at("2026-11-29 17:55"), at("2026-11-29 20:00")),
        )
        val board = SportBoardBuilder.build(fixtures, programme, at("2026-11-28 13:30"), emptySet(), { it }, compareBy { it.name }, berlin)
        val hazem = board.live.single { it.key == "api:espn:2" }
        assertTrue(hazem.channels.single().live)
        val feyenoord = board.tomorrow.single { it.key == "api:espn:1" }
        assertEquals("Eredivisie", feyenoord.competition.label)
        assertTrue(feyenoord.channels.single().live)
        assertTrue(board.all.none { it.home?.contains("Akte") == true })
        val zlin = board.tomorrow.filter { it.home == "FC Zlin" }
        assertEquals(1, zlin.size)
        assertEquals("Chance Liga", zlin.single().competition.label)
        assertEquals(2, zlin.single().channels.size)
    }

    @Test
    fun rejectsShowsAroundTheGame() {
        listOf(
            "Live BL: HSV - FCB: NEO.bet Countdown, 11. Spieltag",
            "BL: Highlghts XXL: SVW - BMG, 11. Spieltag",
            "Live BL: Tactical Feed: VFB - SGE, 11. Spieltag",
            "BL: Hinweis Multiview",
            "Live BL: Multiview, 11. Spieltag",
            "Live 2. BL Alle Spiele, alle Tore: Die Vodafone Highlight-Show, 13. Spieltag, Samstag",
            "UEFA Champions League Remix",
            "Live MotoGP: Sprint - GP Valencia",
            "Live Moto2: Qualifying - GP Valencia",
            "Tatort: Borowski - Der stille Gast",
            "Carp Wars - Mozza vs Lane",
            "Fußball  LFC TV - Champions League (Ligaphase, 5. Spieltag)",
            "Es folgt: Live Admiral Bundesliga",
            "PL: PL Stories (Norwich - The Nearly Men)",
        ).forEach { assertNull(it, EpgMatchParser.parse(it)) }
    }

    // ---------- Vereinsnamen ----------

    @Test
    fun matchesTeamSpellings() {
        assertTrue(TeamNames.same("VFB Stuttgart", listOf("VfB Stuttgart", "Stuttgart")))
        assertTrue(TeamNames.same("Borussia M'gladbach", listOf("Borussia Mönchengladbach", "Gladbach")))
        assertTrue(TeamNames.same("FC Bayern München", listOf("FC Bayern München", "Bayern")))
        assertTrue(TeamNames.same("Hamburger SV", listOf("Hamburger SV", "HSV")))
        assertTrue(TeamNames.same("SV 07 Elversberg", listOf("SV 07 Elversberg", "Elversberg")))
        assertTrue(TeamNames.same("1. FC Union Berlin", listOf("1. FC Union Berlin", "Union Berlin")))
        assertTrue(TeamNames.same("Bayer Leverkusen", listOf("Bayer 04 Leverkusen", "Leverkusen")))
        assertFalse(TeamNames.same("Borussia Dortmund", listOf("Borussia Mönchengladbach", "Gladbach")))
        assertFalse(TeamNames.same("Hertha BSC", listOf("1. FC Union Berlin", "Union Berlin")))
        assertFalse(TeamNames.same("TSV 1860 München", listOf("FC Bayern München", "Bayern")))
        assertFalse(TeamNames.same("Real Madrid", listOf("Atlético Madrid")))
        assertEquals(TeamNames.key("Hamburger SV"), TeamNames.key("HSV"))
    }

    // ---------- Spiel → Sender ----------

    private fun team(name: String, short: String) = ApiTeam(name, short, null)

    private val bl1 = EpgMatchParser.apiCompetitions.first { it.id == "bl1" }
    private val bl2 = EpgMatchParser.apiCompetitions.first { it.id == "bl2" }

    private val api = listOf(
        ApiMatch("bl1:1", bl1, parseUtc("2026-11-28T14:30:00Z")!!, team("Hamburger SV", "HSV"), team("FC Bayern München", "Bayern"), false, null, "11. Spieltag"),
        ApiMatch("bl1:2", bl1, parseUtc("2026-11-28T14:30:00Z")!!, team("1. FC Köln", "Köln"), team("SV 07 Elversberg", "Elversberg"), false, null, "11. Spieltag"),
        ApiMatch("bl1:3", bl1, parseUtc("2026-11-28T17:30:00Z")!!, team("VfB Stuttgart", "Stuttgart"), team("Eintracht Frankfurt", "Frankfurt"), false, null, "11. Spieltag"),
        ApiMatch("bl1:4", bl1, parseUtc("2026-11-29T14:30:00Z")!!, team("SC Freiburg", "Freiburg"), team("RB Leipzig", "Leipzig"), false, null, "11. Spieltag"),
        ApiMatch("bl2:1", bl2, parseUtc("2026-11-28T19:30:00Z")!!, team("VfL Osnabrück", "Osnabrück"), team("Hannover 96", "Hannover"), false, null, "13. Spieltag"),
    )

    private fun epg(channel: String, start: String, end: String, title: String) =
        EpgCandidate(channel, channel, title, at("2026-11-28 $start"), at("2026-11-28 $end"))

    private val programme = listOf(
        epg("DE: Sky Sport Bundesliga 1 HD", "15:00", "15:15", "Live BL: HSV - FCB: NEO.bet Countdown, 11. Spieltag"),
        epg("DE: Sky Sport Bundesliga 1 HD", "15:15", "17:45", "Live BL: Hamburger SV - FC Bayern München, 11. Spieltag"),
        epg("DE: Sky Sport Bundesliga HD", "15:15", "17:30", "Live BL: Hamburger SV - FC Bayern München, 11. Spieltag"),
        epg("DE: Sky Sport Bundesliga UHD", "15:15", "17:30", "Live BL: Hamburger SV - FC Bayern München, 11. Spieltag"),
        epg("DE: Sky Sport Top Event HD", "15:15", "17:45", "Live BL: Hamburger SV - FC Bayern München, 11. Spieltag"),
        epg("DE: DAZN 1 HD", "18:15", "20:25", "Bundesliga 26/27: Hamburger SV - FC Bayern München"),
        epg("DE: Sky Sport Bundesliga 2 HD", "15:15", "17:30", "Live BL: 1. FC Köln - SV Elversberg, 11. Spieltag"),
        epg("DE: Sky Sport Bundesliga 1 HD", "17:45", "20:45", "Live BL: VfB Stuttgart - Eintracht Frankfurt, tipico Topspiel der Woche, 11. Spieltag"),
        epg("DE: Sky Sport Bundesliga 3 HD", "17:45", "20:30", "Live BL: Tactical Feed: VFB - SGE, 11. Spieltag"),
        epg("DE: DAZN 1 HD", "21:10", "23:20", "Bundesliga 26/27: VFB Stuttgart - Eintracht Frankfurt"),
        epg("DE: DAZN 1 HD", "14:00", "17:30", "Live Bundesliga Konferenz 26/27: 11. Spieltag"),
        epg("DE: Nitro HD", "20:15", "23:00", "2. Bundesliga Live - Topspiel: VfL Osnabrück - Hannover 96"),
        epg("DE: DAZN 2 HD", "16:10", "18:15", "Live LaLiga 26/27: FC Málaga - Athletic Club Bilbao"),
        epg("DE: Sky Sport Premier League HD", "20:30", "22:30", "PL: Manchester United - FC Brentford, 12. Spieltag"),
    )

    private fun board(now: Long, favorites: Set<String> = emptySet()) = SportBoardBuilder.build(
        apiMatches = api,
        candidates = programme,
        now = now,
        favoriteTeamKeys = favorites,
        channelKey = { it },
        channelOrder = compareBy<SportChannel<String>> { it.name.contains("UHD") }.thenBy { it.name },
        zone = berlin,
    )

    @Test
    fun buildsBoardAtKickoff() {
        val board = board(at("2026-11-28 15:40"))
        val hsv = board.live.first { it.key == "api:bl1:1" }
        // Vier Live-Sender, UHD zuletzt, die DAZN-Wiederholung um 18:15 nicht dabei.
        assertEquals(
            listOf("DE: Sky Sport Bundesliga 1 HD", "DE: Sky Sport Bundesliga HD", "DE: Sky Sport Top Event HD", "DE: Sky Sport Bundesliga UHD"),
            hsv.channels.map { it.name },
        )
        assertTrue(board.live.any { it.key == "api:bl1:2" })
        assertTrue(board.live.any { it.isConference && it.channels.single().name == "DE: DAZN 1 HD" })
        // LaLiga ohne Spielplan, nur aus dem Programm (beginnt 16:10).
        assertTrue(board.today.any { it.competition.id == "laliga" && it.home == "FC Málaga" })

        val today = board.today.map { it.title }
        assertTrue(today.contains("VfB Stuttgart – Eintracht Frankfurt"))
        assertTrue(today.contains("VfL Osnabrück – Hannover 96"))
        assertTrue(today.contains("Manchester United – FC Brentford"))
        // Wiederholungen werden kein eigenes Spiel.
        assertEquals(1, board.all.count { it.home?.contains("Stuttgart") == true })
        assertEquals(1, board.all.count { it.home?.contains("Hamburger") == true })
        // Freiburg - Leipzig morgen: kein Sender im (Test-)Programm, kein Lieblingsverein → nicht gezeigt.
        assertTrue(board.tomorrow.isEmpty())

        val stuttgart = board.today.first { it.key == "api:bl1:3" }
        assertEquals(listOf("DE: Sky Sport Bundesliga 1 HD"), stuttgart.channels.map { it.name })
    }

    @Test
    fun favoritesComeFirstAndShowWithoutChannel() {
        val board = board(at("2026-11-28 15:40"), favorites = setOf(TeamNames.key("SC Freiburg"), TeamNames.key("Hannover 96")))
        assertEquals("api:bl2:1", board.today.first().key)
        val freiburg = board.tomorrow.single()
        assertTrue(freiburg.favorite)
        assertTrue(freiburg.channels.isEmpty())
    }

    @Test
    fun finishedMatchesMoveToMissed() {
        val board = board(at("2026-11-28 18:40"))
        assertFalse((board.live + board.today).any { it.key == "api:bl1:1" })
        // HSV - Bayern ist vorbei: unter "Verpasst", mit den Live-Sendern fürs Archiv.
        val hsv = board.missed.first { it.key == "api:bl1:1" }
        assertEquals(4, hsv.channels.count { it.live })
        // Die Konferenz (bis 17:30) auch, das Spiel von morgen nicht.
        assertTrue(board.missed.any { it.isConference })
        assertTrue(board.live.any { it.key == "api:bl1:3" })
        // Einen Tag später ist alles von heute zu alt.
        assertTrue(board(at("2026-11-29 18:00")).missed.none { it.kickoff < at("2026-11-28 17:00") })
    }

    // ---------- 28.11.: blue Zoom, "Fussball: GNK Dinamo - Bayer 04 Leverkusen" um 4:45 ----------

    @Test
    fun bayerIsNotBayern() {
        assertFalse(TeamNames.same("Bayer 04 Leverkusen", listOf("Bayern Munich", "Bayern", "FC Bayern München")))
        assertTrue(TeamNames.same("Al-Hazm", listOf("Al Hazem")))
        val teams = listOf(
            CrestTeam(listOf("Bayern Munich", "Bayern"), "bayern.png"),
            CrestTeam(listOf("Bayer Leverkusen", "Leverkusen"), "leverkusen.png"),
        )
        assertEquals("leverkusen.png", TeamCrests.bestMatch("Bayer 04 Leverkusen", teams)?.logo)
        assertNull(TeamCrests.bestMatch("Bayer 04 Leverkusen", teams.take(1)))
    }

    @Test
    fun replayOfMatchDaysAgoIsDropped() {
        val original = ApiMatch(
            id = "espn:401915517",
            competition = EspnSoccer.competition(776),
            kickoff = at("2026-11-26 18:45"),
            home = ApiTeam("Dinamo Zagreb", "Dinamo Zagreb", null),
            away = ApiTeam("Bayer Leverkusen", "Leverkusen", null),
            finished = true,
            score = 1 to 2,
            round = null,
        )
        val replay = EpgCandidate("CH: blue Zoom HD", "CH: blue Zoom HD", "Fussball: GNK Dinamo - Bayer 04 Leverkusen", at("2026-11-29 04:45"), at("2026-11-29 06:40"))
        val now = at("2026-11-28 19:00")
        val without = SportBoardBuilder.build(emptyList(), listOf(replay), now, emptySet(), { it }, compareBy { it.name }, berlin)
        assertEquals(1, without.tomorrow.size)
        val with = SportBoardBuilder.build(listOf(original), listOf(replay), now, emptySet(), { it }, compareBy { it.name }, berlin)
        assertTrue(with.all.isEmpty())
    }

    // ---------- Weltweit: portugiesische, polnische und Schweizer Titel (28.11.) ----------

    @Test
    fun foreignTitleFormats() {
        assertTrue(("Gil Vicente" to "Estoril") in EpgMatchParser.pairs("Liga Portugal Betclic - Gil Vicente x Estoril (Direto)"))
        assertTrue(("Borussia Dortmund" to "Bayer Leverkusen") in EpgMatchParser.pairs("Borussia Dortmund / Bayer Leverkusen"))
        assertTrue(EpgMatchParser.isLive("Serie A - Roma x Monza (Direto)"))
        assertTrue(TeamNames.same("Inter Mediolan", listOf("Internazionale", "Inter Milan")))
        assertTrue(TeamNames.same("Real Madryt CF", listOf("Real Madrid")))
        assertTrue(TeamNames.same("Man. United", listOf("Manchester United")))

        val czech = EpgMatchParser.parse("Piłka nożna: Liga czeska - mecz: SK Slavia Praga - FC Banik Ostrawa")!!
        assertEquals("Chance Liga (Tschechien)", czech.competition.label)
        assertEquals("SK Slavia Praga", czech.home)
        val seriea = EpgMatchParser.parse("Piłka nożna: Serie A Enilive: Inter Mediolan - Genoa CFC")!!
        assertEquals("Serie A", seriea.competition.label)
        assertNull(EpgMatchParser.parse("Siatkówka mężczyzn: TAURON Liga - mecz: Jastrzębie Barkom - Bogdanka LUK Lublin"))
        val swiss = EpgMatchParser.parse("Super League: Servette Genf - FC Lausanne-Sport")!!
        assertEquals("Super League (Schweiz)", swiss.competition.label)
    }

    // ---------- Titel ohne Vereine (Fox Sports, ESPN Deportes) und Gedankenstrich (M+) ----------

    @Test
    fun leagueOnlyTitlesByKickoff() {
        assertEquals("usa.1", EpgMatchParser.leagueOnly("MLS Soccer"))
        assertEquals("ksa.1", EpgMatchParser.leagueOnly("Saudi League Soccer"))
        assertEquals("esp.1", EpgMatchParser.leagueOnly("Fútbol LaLiga"))
        assertNull(EpgMatchParser.leagueOnly("Fútbol picante"))
        assertNull(EpgMatchParser.leagueOnly("Fútbol Americano Universitario"))
        assertTrue(("Al Ahli" to "Al Taawoun") in EpgMatchParser.pairs("Liga Saudí (T26/27): Al Ahli – Al Taawoun"))

        fun mls(id: String, home: String, away: String, kickoff: String) = ApiMatch(
            id, EspnSoccer.competition(770), at(kickoff), ApiTeam(home, home, null), ApiTeam(away, away, null), false, null, null,
        )
        val fixtures = listOf(
            mls("espn:1", "Portland Timbers", "FC Dallas", "2026-11-29 04:30"),
            mls("espn:2", "LAFC", "St. Louis CITY SC", "2026-11-29 02:30"),
            mls("espn:3", "Charlotte FC", "Chicago Fire FC", "2026-11-28 18:30"),
            mls("espn:4", "Houston Dynamo FC", "San Jose Earthquakes", "2026-11-28 18:30"),
        )
        val fs1 = EpgCandidate("US: Fox Sports 1 HD", "US: Fox Sports 1 HD", "MLS Soccer", at("2026-11-29 04:30"), at("2026-11-29 06:30"))
        val replay = EpgCandidate("US: Fox Sports 2 HD", "US: Fox Sports 2 HD", "MLS Soccer", at("2026-11-29 17:00"), at("2026-11-29 19:00"))
        val twoAtOnce = EpgCandidate("US: Fox Soccer Plus HD", "US: Fox Soccer Plus HD", "MLS Soccer", at("2026-11-28 18:15"), at("2026-11-28 20:30"))
        val board = SportBoardBuilder.build(fixtures, listOf(fs1, replay, twoAtOnce), at("2026-11-28 19:00"), emptySet(), { it }, compareBy { it.name }, berlin)
        val portland = board.all.single { it.home == "Portland Timbers" }
        assertEquals(listOf("US: Fox Sports 1 HD"), portland.channels.map { it.name })
        assertEquals(1, board.all.size)
    }

    @Test
    fun symbolsLeagueSuffixAndCupNames() {
        assertTrue(("Arsenal" to "Manchester City") in EpgMatchParser.pairs("⋗ Arsenal – Manchester City. Premier League"))
        assertTrue(("INTER" to "GENOA") in EpgMatchParser.pairs("⋗ INTER – GENOA. TALIJANSKA LIGA"))
        assertTrue(("St. Louis CITY SC" to "LAFC") in EpgMatchParser.pairs("St. Louis CITY SC - LAFC"))
        val cup = EpgMatchParser.parse("Piłka nożna: Puchar Niemiec: 1/8 finału: VfB Stuttgart - SG Dynamo Drezno")!!
        assertEquals("dfb", cup.competition.id)
        assertTrue(TeamNames.same("SG Dynamo Drezno", listOf("Dynamo Dresden")))
        assertTrue(TeamNames.same("Estugarda", listOf("VfB Stuttgart")))
        assertTrue(TeamNames.same("B. Munique", listOf("FC Bayern München", "Bayern")))
        assertEquals("Puchar Polski (Polen)", EpgMatchParser.parse("Piłka nożna: STS Puchar Polski - mecz 1/8 finału: Wisła Kraków - Legia Warszawa")!!.competition.label)
        assertEquals("Liga 3 (Portugal)", EpgMatchParser.parse("Liga 3 Placard - Louletano x Oliveirense (Direto)")!!.competition.label)
        assertNull(EpgMatchParser.parse("Liga Placard - Eléctrico FC x Sl Benfica (Direto)"))
        val benfica = EpgMatchParser.parse("Jogo Liga Portugal 2 - SLB B x Avs Futebol Sad - 11ª Jornada (Direto)")!!
        assertEquals("Avs Futebol Sad", benfica.away)
        assertTrue(benfica.live)
    }
}
