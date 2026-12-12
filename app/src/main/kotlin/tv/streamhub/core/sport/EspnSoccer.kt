package tv.streamhub.core.sport

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Weltweiter Spielplan von ESPN: `site.web.api.espn.com/apis/site/v2/sports/soccer/all/scoreboard
 * ?dates=JJJJMMTT&limit=1000` liefert alle Spiele eines Tages über alle 220 Wettbewerbe, mit
 * Vereinsnamen, Logos, Anstoß (UTC) und Stand - komprimiert ~180 KB. Ohne Schlüssel (28.11.2026
 * geprüft). Welcher Wettbewerb, steht nur als Nummer in der uid ("s:600~l:700~e:…"), deshalb die
 * feste Tabelle [LEAGUES] mit deutschen Namen.
 */
object EspnSoccer {

    private class L(val id: Int, val slug: String, val label: String, val order: Int)

    private val LEAGUES: List<L> = listOf(
    // Erzeugt am 28.11.2026 aus sports.core.api.espn.com/v2/sports/soccer/leagues (220 Wettbewerbe).
    // id, ESPN-Kürzel, Name in der App, Reihenfolge (kleiner = weiter oben).
        L(720, "ger.1", "Bundesliga", 0),
        L(3927, "ger.2", "2. Bundesliga", 1),
        L(8304, "ger.playoff.relegation", "Relegation Bundesliga", 1),
        L(19871, "ger.2.promotion.relegation", "Relegation 2. Bundesliga", 2),
        L(3954, "ger.dfb_pokal", "DFB-Pokal", 3),
        L(8101, "ger.super_cup", "Supercup", 3),
        L(775, "uefa.champions", "Champions League", 4),
        L(19874, "uefa.champions_qual", "Champions League Quali", 4),
        L(5462, "uefa.super_cup", "UEFA Supercup", 4),
        L(776, "uefa.europa", "Europa League", 5),
        L(19887, "uefa.europa_qual", "Europa League Quali", 5),
        L(20296, "uefa.europa.conf", "Conference League", 6),
        L(20221, "uefa.europa.conf_qual", "Conference League Quali", 6),
        L(3947, "uefa.euroq", "EM-Qualifikation", 7),
        L(781, "uefa.euro", "Europameisterschaft", 7),
        L(22902, "fifa.intercontinental_cup", "Interkontinental-Pokal", 7),
        L(5501, "fifa.cwc", "Klub-WM", 7),
        L(2395, "uefa.nations", "Nations League", 7),
        L(786, "fifa.worldq.uefa", "WM-Qualifikation", 7),
        L(23449, "fifa.wcq.ply", "WM-Qualifikation Playoffs", 7),
        L(606, "fifa.world", "Weltmeisterschaft", 7),
        L(3922, "fifa.friendly", "Länderspiel", 8),
        L(19483, "uefa.wchampions", "Champions League Frauen", 9),
        L(24079, "uefa.w.europa", "Europa Cup Frauen", 9),
        L(17915, "uefa.weuro", "Frauen-EM", 9),
        L(795, "fifa.wwc", "Frauen-WM", 9),
        L(21211, "fifa.wwcq.ply", "Frauen-WM-Quali Playoffs", 9),
        L(20649, "fifa.wworldq.uefa", "Frauen-WM-Qualifikation", 9),
        L(3923, "fifa.friendly.w", "Länderspiel Frauen", 9),
        L(23088, "uefa.w.nations", "Nations League Frauen", 9),
        L(5698, "uefa.euro.u19", "U19-EM", 9),
        L(5693, "uefa.euro_u21", "U21-EM", 9),
        L(20114, "uefa.euro_u21_qual", "U21-EM-Qualifikation", 9),
        L(20132, "fifa.friendly_u21", "U21-Länderspiel", 9),
        L(740, "esp.1", "LaLiga", 10),
        L(710, "fra.1", "Ligue 1", 10),
        L(700, "eng.1", "Premier League", 10),
        L(730, "ita.1", "Serie A", 10),
        L(3914, "eng.2", "Championship", 11),
        L(5329, "eng.charity", "Community Shield", 11),
        L(3951, "esp.copa_del_rey", "Copa del Rey", 11),
        L(3956, "ita.coppa_italia", "Coppa Italia", 11),
        L(3952, "fra.coupe_de_france", "Coupe de France", 11),
        L(3918, "eng.fa", "FA Cup", 11),
        L(3921, "esp.2", "LaLiga 2", 11),
        L(3920, "eng.league_cup", "League Cup", 11),
        L(3926, "fra.2", "Ligue 2", 11),
        L(3931, "ita.2", "Serie B", 11),
        L(8102, "esp.super_cup", "Supercopa", 11),
        L(8103, "ita.super_cup", "Supercoppa", 11),
        L(8357, "fra.super_cup", "Trophée des Champions", 11),
        L(3915, "eng.3", "League One", 12),
        L(3916, "eng.4", "League Two", 12),
        L(18481, "eng.trophy", "EFL Trophy", 13),
        L(3917, "eng.5", "National League (England)", 13),
        L(20956, "esp.w.1", "Liga F", 14),
        L(8097, "eng.w.1", "Women's Super League", 14),
        L(3907, "aut.1", "Bundesliga Österreich", 15),
        L(725, "ned.1", "Eredivisie", 15),
        L(715, "por.1", "Primeira Liga", 15),
        L(3901, "bel.1", "Pro League (Belgien)", 15),
        L(735, "sco.1", "Scottish Premiership", 15),
        L(3946, "tur.1", "Süper Lig", 15),
        L(3945, "swe.1", "Allsvenskan", 16),
        L(3933, "ned.2", "Eerste Divisie", 16),
        L(3960, "nor.1", "Eliteserien", 16),
        L(3957, "ned.cup", "KNVB-Pokal", 16),
        L(3939, "rus.1", "Premjer-Liga (Russland)", 16),
        L(3940, "sco.2", "Scottish Championship", 16),
        L(3959, "sco.tennents", "Scottish Cup", 16),
        L(5330, "sco.cis", "Scottish League Cup", 16),
        L(3955, "gre.1", "Super League (Griechenland)", 16),
        L(3913, "den.1", "Superliga (Dänemark)", 16),
        L(20922, "por.taca.portugal", "Taça de Portugal", 16),
        L(3908, "caf.nations", "Afrika-Cup", 20),
        L(630, "bra.1", "Brasileirão", 20),
        L(780, "conmebol.america", "Copa América", 20),
        L(783, "conmebol.libertadores", "Copa Libertadores", 20),
        L(22057, "ksa.kings.cup", "King's Cup (Saudi-Arabien)", 20),
        L(760, "mex.1", "Liga MX", 20),
        L(745, "arg.1", "Liga Profesional (Argentinien)", 20),
        L(770, "usa.1", "MLS", 20),
        L(21231, "ksa.1", "Saudi Pro League", 20),
        L(20219, "afc.asian.cup", "Asienmeisterschaft", 21),
        L(5454, "conmebol.sudamericana", "Copa Sudamericana", 21),
        L(8306, "bra.copa_do_brazil", "Copa do Brasil", 21),
        L(4004, "concacaf.gold", "Gold Cup", 21),
        L(4007, "bra.2", "Série B (Brasilien)", 21),
        L(3906, "aus.1", "A-League", 22),
        L(3902, "afc.champions", "AFC Champions League", 22),
        L(8376, "chn.1", "Chinese Super League", 22),
        L(5699, "concacaf.champions", "Concacaf Champions Cup", 22),
        L(750, "jpn.1", "J1 League", 22),
        L(2391, "caf.champions", "CAF Champions League", 23),
        L(8316, "ind.1", "Indian Super League", 23),
        L(3937, "rsa.1", "Premiership (Südafrika)", 23),
        L(790, "fifa.worldq.caf", "WM-Quali Afrika", 30),
        L(789, "fifa.worldq.afc", "WM-Quali Asien", 30),
        L(788, "fifa.worldq.concacaf", "WM-Quali Nord-/Mittelamerika", 30),
        L(792, "fifa.worldq.ofc", "WM-Quali Ozeanien", 30),
        L(787, "fifa.worldq.conmebol", "WM-Quali Südamerika", 30),
        L(19834, "club.friendly", "Testspiel", 40),
        L(18992, "aus.w.1", "A-League Women (Australien)", 50),
        L(5662, "afc.cupq", "AFC Asian Cup Qualifiers", 50),
        L(24452, "afc.champions_qual", "AFC Champions League Elite Qualifying", 50),
        L(2466, "afc.cup", "AFC Champions League Two", 50),
        L(24455, "afc.cup_qual", "AFC Champions League Two Qualifying", 50),
        L(23537, "afc.w.asian.cup", "AFC Women's Asian Cup", 50),
        L(5672, "aff.championship", "ASEAN Championship", 50),
        L(8315, "caf.nations_qual", "Africa Cup of Nations Qualifying", 50),
        L(8365, "caf.championship", "African Nations Championship", 50),
        L(19968, "swe.1.promotion.relegation", "Allsvenskan Promotion/Relegation Playoffs (Schweden)", 50),
        L(23107, "global.gulf_cup", "Arabian Gulf Cup", 50),
        L(20566, "global.arnold.clark_cup", "Arnold Clark Cup", 50),
        L(18000, "caf.confed", "CAF Confederation Cup", 50),
        L(5692, "concacaf.champions_cup", "CONCACAF Champions Cup", 50),
        L(3911, "concacaf.u23", "CONCACAF U23 Tournament", 50),
        L(19727, "fifa.conmebol.olympicsq", "CONMEBOL Pre-Olympic Tournament", 50),
        L(8333, "conmebol.recopa", "CONMEBOL Recopa", 50),
        L(21597, "global.club_challenge", "CONMEBOL-UEFA Club Challenge", 50),
        L(20704, "global.finalissima", "CONMEBOL-UEFA Cup of Champions", 50),
        L(22781, "global.u20.intercontinental_cup", "CONMEBOL-UEFA U20 Intercontinental Cup", 50),
        L(21191, "global.w.finalissima", "CONMEBOL-UEFA Women's Cup of Champions", 50),
        L(20220, "caf.cosafa", "COSAFA Cup", 50),
        L(17893, "mex.campeon", "Campeon de Campeones (Mexiko)", 50),
        L(2265, "bra.camp.carioca", "Campeonato Carioca (Brasilien)", 50),
        L(2272, "bra.camp.gaucho", "Campeonato Gaucho (Brasilien)", 50),
        L(10872, "bra.camp.mineiro", "Campeonato Mineiro (Brasilien)", 50),
        L(8207, "bra.camp.paulista", "Campeonato Paulista (Brasilien)", 50),
        L(18771, "campeones.cup", "Campeones Cup", 50),
        L(20134, "sco.2.promotion.relegation", "Championship Promotion/Relegation Playoffs (Schottland)", 50),
        L(22947, "concacaf.central.american.cup", "Concacaf Central American Cup", 50),
        L(8360, "concacaf.confederations_playoff", "Concacaf Cup", 50),
        L(19778, "concacaf.gold_qual", "Concacaf Gold Cup Qualifying", 50),
        L(19267, "concacaf.nations.league", "Concacaf Nations League", 50),
        L(22946, "concacaf.w.champions_cup", "Concacaf W Champions Cup", 50),
        L(18969, "concacaf.womens.championship", "Concacaf W Championship", 50),
        L(22060, "concacaf.w.gold", "Concacaf W Gold Cup", 50),
        L(5342, "fifa.w.concacaf.olympicsq", "Concacaf Women's Olympic Qualifying", 50),
        L(20703, "conmebol.america.femenina", "Copa América Femenina", 50),
        L(8107, "arg.copa", "Copa Argentina", 50),
        L(23284, "bol.copa", "Copa Bolivia", 50),
        L(8312, "chi.copa_chi", "Copa Chile", 50),
        L(8313, "col.copa", "Copa Colombia", 50),
        L(20381, "esp.copa_de_la_reina", "Copa de la Reina (Spanien)", 50),
        L(19264, "arg.copa_de_la_superliga", "Copa de la Superliga (Argentinien)", 50),
        L(24457, "sco.tennents_qual", "Cup Qualifying (Schottland)", 50),
        L(19989, "nor.1.promotion.relegation", "Eliteserien Promotion/Relegation Playoffs (Norwegen)", 50),
        L(11108, "friendly.emirates_cup", "Emirates Cup", 50),
        L(8305, "ned.playoff.relegation", "Eredivisie Promotion/Relegation Playoffs (Niederlande)", 50),
        L(23480, "eng.fa_qual", "FA Cup Qualifying (England)", 50),
        L(20865, "fifa.wworld.u17", "FIFA Under-17 Women's World Cup", 50),
        L(5697, "fifa.world.u17", "FIFA Under-17 World Cup", 50),
        L(5694, "fifa.world.u20", "FIFA Under-20 World Cup", 50),
        L(24081, "fifa.w.champions_cup", "FIFA Women's Champions Cup", 50),
        L(18505, "ind.2", "Football League (Indien)", 50),
        L(782, "fifa.intercontinental.cup", "Intercontinental Cup (India)", 50),
        L(17931, "jpn.world_challenge", "J.League World Challenge (Japan)", 50),
        L(10749, "ned.supercup", "Johan Cruyff Shield (Niederlande)", 50),
        L(20115, "ned.w.knvb_cup", "KNVB Beker Vrouwen (Niederlande)", 50),
        L(5331, "sco.challenge", "League Challenge Cup (Schottland)", 50),
        L(19425, "concacaf.leagues.cup", "Leagues Cup", 50),
        L(670, "per.1", "Liga 1 (Peru)", 50),
        L(680, "uru.1", "Liga AUF Uruguaya", 50),
        L(23541, "mex.w.1", "Liga BBVA MX Femenil (Mexiko)", 50),
        L(3928, "gua.1", "Liga Nacional (Guatemala)", 50),
        L(3929, "hon.1", "Liga Nacional (Honduras)", 50),
        L(620, "bol.1", "Liga Profesional (Bolivien)", 50),
        L(20525, "bol.ply.rel", "Liga Profesional Promotion/Relegation Playoffs (Bolivien)", 50),
        L(3932, "mex.2", "Liga de Expansión MX (Mexiko)", 50),
        L(660, "ecu.1", "LigaPro Ecuador", 50),
        L(20159, "fra.1.promotion.relegation", "Ligue 1 Promotion/Relegation Playoffs (Frankreich)", 50),
        L(19831, "fifa.concacaf.olympicsq", "Men's Olympic Qualifying Playoff", 50),
        L(3924, "fifa.olympics", "Men's Olympic Soccer Tournament", 50),
        L(5487, "usa.ncaa.m.1", "NCAA Men's Soccer", 50),
        L(5499, "usa.ncaa.w.1", "NCAA Women's Soccer", 50),
        L(8301, "usa.nwsl", "NWSL", 50),
        L(19868, "usa.nwsl.cup", "NWSL Challenge Cup", 50),
        L(3903, "arg.2", "Nacional B (Argentinien)", 50),
        L(19725, "nonfifa", "Non-FIFA Friendly", 50),
        L(23286, "can.w.nsl", "Northern Super League", 50),
        L(20571, "global.pinatar_cup", "Pinatar Cup", 50),
        L(20731, "rus.1.promotion.relegation", "Premier League Relegation/Promotion Playoffs (Russland)", 50),
        L(20133, "sco.1.promotion.relegation", "Premiership Promotion/Relegation Playoffs (Schottland)", 50),
        L(20955, "fra.w.1", "Première Ligue (Frankreich)", 50),
        L(20186, "por.1.promotion.relegation", "Primeira Liga Promotion/Relegation Playoffs (Portugal)", 50),
        L(650, "col.1", "Primera A (Kolumbien)", 50),
        L(3904, "arg.3", "Primera B (Argentinien)", 50),
        L(3943, "slv.1", "Primera Division (El Salvador)", 50),
        L(640, "chi.1", "Primera División (Chile)", 50),
        L(3934, "par.1", "Primera División (Paraguay)", 50),
        L(3949, "ven.1", "Primera División (Venezuela)", 50),
        L(20524, "chi.1.promotion.relegation", "Primera División Promotion/Relegation Playoffs (Chile)", 50),
        L(20116, "bel.promotion.relegation", "Pro League Promotion/Relegation Playoffs (Belgien)", 50),
        L(4005, "crc.1", "Rican Primera Division (Costa Rica)", 50),
        L(18914, "afc.saff.championship", "SAFF Championship", 50),
        L(3948, "uru.2", "Segunda División de Uruguay", 50),
        L(19728, "fifa.shebelieves", "SheBelieves Cup", 50),
        L(19948, "chn.1.promotion.relegation", "Super League Promotion/Relegation Playoffs (China)", 50),
        L(8346, "arg.supercopa", "Supercopa (Argentinien)", 50),
        L(8364, "chi.super_cup", "Supercopa (Chile)", 50),
        L(20526, "par.1.supercopa", "Supercopa (Paraguay)", 50),
        L(23348, "arg.supercopa.internacional", "Supercopa Internacional (Argentinien)", 50),
        L(19721, "bra.supercopa_do_brazil", "Supercopa Rei (Brasilien)", 50),
        L(19112, "col.superliga", "Superliga (Kolumbien)", 50),
        L(17929, "esp.joan_gamper", "Trofeo Joan Gamper", 50),
        L(19705, "arg.trofeo_de_la_campeones", "Trofeo de Campeones (Argentinien)", 50),
        L(20798, "ned.3.promotion.relegation", "Tweede Divisie Promotion/Relegation Playoffs (Niederlande)", 50),
        L(5337, "usa.open", "U.S. Open Cup", 50),
        L(24458, "uefa.wchampions_qual", "UEFA Women's Champions League Qualifying", 50),
        L(4002, "usa.usl.1", "USL Championship", 50),
        L(22059, "usa.usl.l1.cup", "USL Cup", 50),
        L(19915, "usa.usl.l1", "USL League One", 50),
        L(23633, "usa.w.usl.1", "USL Super League", 50),
        L(19945, "ned.w.1", "Vrouwen Eredivisie (Niederlande)", 50),
        L(23390, "eng.w.league_cup", "WSL Players Cup (England)", 50),
        L(23523, "caf.w.nations", "Women's Africa Cup of Nations", 50),
        L(20226, "eng.w.fa", "Women's FA Cup (England)", 50),
        L(3925, "fifa.w.olympics", "Women's Olympic Soccer Tournament", 50),
        L(24405, "eng.w.promotion.relegation", "Women's Super League Promotion/Relegation Playoff (England)", 50),
    )

    private val byId: Map<Int, L> = LEAGUES.associateBy { it.id }

    /** Wettbewerb zur ESPN-Nummer; unbekannte Nummern (neu bei ESPN) heißen schlicht "Fußball". */
    fun competition(leagueId: Int?): Competition {
        val league = leagueId?.let(byId::get)
            ?: return Competition("espn:${leagueId ?: 0}", "Fußball", null, 60)
        return Competition("espn:${league.slug}", league.label, null, league.order + 20, listOf(league.slug))
    }

    /** Wettbewerb zum ESPN-Kürzel ("ger.1"), null = nicht in der Tabelle. */
    fun competitionForSlug(slug: String): Competition? {
        val league = LEAGUES.firstOrNull { it.slug == slug } ?: return null
        return Competition("espn:${league.slug}", league.label, null, league.order + 20, listOf(league.slug))
    }

    /** Andere Schreibweisen im EPG (sportdigital) → ESPN-Kürzel. */
    private val NAME_ALIASES = mapOf(
        "campeonato brasileiro" to "bra.1", "brasileirao" to "bra.1", "saudi pro league" to "ksa.1",
        "a-league" to "aus.1", "primeira liga" to "por.1", "liga portugal" to "por.1", "eredivisie" to "ned.1",
        "super lig" to "tur.1", "süper lig" to "tur.1", "scottish premiership" to "sco.1", "mls" to "usa.1",
        "liga mx" to "mex.1", "j1 league" to "jpn.1", "j-league" to "jpn.1", "allsvenskan" to "swe.1",
        "eliteserien" to "nor.1", "superliga" to "den.1", "jupiler pro league" to "bel.1", "pro league" to "bel.1",
    )

    /** Wettbewerb zu einem Namen aus dem Programm ("Eredivisie", "Campeonato Brasileiro"), null = unbekannt. */
    fun competitionNamed(name: String): Competition? {
        val lower = TeamNames.plain(name).trim()
        val slug = NAME_ALIASES[lower] ?: NAME_ALIASES[name.lowercase().trim()]
            ?: LEAGUES.firstOrNull { TeamNames.plain(it.label) == lower }?.slug
            ?: return null
        val league = LEAGUES.firstOrNull { it.slug == slug } ?: return null
        return Competition("espn:${league.slug}", league.label, null, league.order + 20, listOf(league.slug))
    }

    private val LEAGUE_IN_UID = Regex("""~l:(\d+)~""")

    /** Ein Tag aus dem ESPN-Spielplan → Spiele im Modell der Übersicht. */
    fun parseScoreboard(json: Json, body: String): List<ApiMatch> {
        val root = json.parseToJsonElement(body).jsonObject
        val events = root["events"] as? JsonArray ?: return emptyList()
        return events.mapNotNull { element ->
            runCatching {
                val event = element.jsonObject
                val uid = event.text("uid").orEmpty()
                val leagueId = LEAGUE_IN_UID.find(uid)?.groupValues?.get(1)?.toIntOrNull()
                val competition = (event["competitions"] as? JsonArray)?.firstOrNull()?.jsonObject ?: return@runCatching null
                val kickoff = (competition.text("date") ?: event.text("date"))?.let(::parseUtc) ?: return@runCatching null
                val competitors = (competition["competitors"] as? JsonArray).orEmpty().map { it.jsonObject }
                val home = competitors.firstOrNull { it.text("homeAway") == "home" } ?: competitors.getOrNull(0) ?: return@runCatching null
                val away = competitors.firstOrNull { it.text("homeAway") == "away" } ?: competitors.getOrNull(1) ?: return@runCatching null
                val status = (competition["status"] as? JsonObject ?: event["status"] as? JsonObject)
                    ?.get("type")?.let { it as? JsonObject }
                val state = status?.text("state")
                val finished = status?.text("completed") == "true" || state == "post"
                val score = if (state == "in" || state == "post") {
                    val h = home.text("score")?.toIntOrNull()
                    val a = away.text("score")?.toIntOrNull()
                    if (h != null && a != null) h to a else null
                } else {
                    null
                }
                ApiMatch(
                    id = "espn:${event.text("id")}",
                    competition = competition(leagueId),
                    kickoff = kickoff,
                    home = team(home) ?: return@runCatching null,
                    away = team(away) ?: return@runCatching null,
                    finished = finished,
                    score = score,
                    round = null,
                )
            }.getOrNull()
        }
    }

    private fun team(competitor: JsonObject): ApiTeam? {
        val team = competitor["team"] as? JsonObject ?: return null
        val name = team.text("displayName") ?: team.text("name") ?: return null
        val short = team.text("shortDisplayName") ?: team.text("name") ?: ""
        val logo = team.text("logo")?.let(TeamCrests::smallLogo)
        return ApiTeam(name, short, logo)
    }

    private fun JsonObject.text(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull()?.takeIf { it.isNotBlank() && it != "null" }
}
