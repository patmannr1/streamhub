package tv.streamhub.core.sport

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

/** Ein Verein aus dem Spielplan von OpenLigaDB. */
data class ApiTeam(val name: String, val shortName: String, val iconUrl: String?) {
    val spellings: List<String> get() = listOf(name, shortName).filter { it.isNotBlank() }
}

/** Ein Spiel aus dem Spielplan von OpenLigaDB. */
data class ApiMatch(
    val id: String,
    val competition: Competition,
    val kickoff: Long,
    val home: ApiTeam,
    val away: ApiTeam,
    val finished: Boolean,
    /** Aktueller bzw. Endstand, null = noch nicht angepfiffen. */
    val score: Pair<Int, Int>?,
    /** "11. Spieltag", "Achtelfinale". */
    val round: String?,
)

/** Eine Sendung aus dem vorgeladenen Programm samt Sender, auf dem sie läuft. */
data class EpgCandidate<C>(
    val channel: C,
    val channelName: String,
    val title: String,
    val start: Long,
    val end: Long,
)

/** Ein Sender, auf dem ein Spiel läuft. */
data class SportChannel<C>(
    val channel: C,
    val name: String,
    val live: Boolean,
    val start: Long,
    val end: Long,
)

/** Ein Spiel (oder eine Konferenz) mit allen Sendern, die es zeigen - beste zuerst. */
data class SportMatch<C>(
    val key: String,
    val competition: Competition,
    /** null = Konferenz. */
    val home: String?,
    val away: String?,
    val homeIcon: String?,
    val awayIcon: String?,
    val kickoff: Long,
    val end: Long,
    val finished: Boolean,
    val score: Pair<Int, Int>?,
    val round: String?,
    val channels: List<SportChannel<C>>,
    val favorite: Boolean,
) {
    val isConference: Boolean get() = home == null
    val title: String get() = if (home == null) "${competition.label}: Konferenz" else "$home – $away"
    fun running(now: Long): Boolean = !finished && now in kickoff until end
}

/** Die Übersicht: was läuft, was heute noch kommt, was morgen kommt - und was man verpasst hat. */
data class SportBoard<C>(
    val live: List<SportMatch<C>>,
    val today: List<SportMatch<C>>,
    val tomorrow: List<SportMatch<C>>,
    /** Beendet in den letzten 24 h, mit Live-Sender - abspielbar aus dem Archiv (filtert SportRepository). */
    val missed: List<SportMatch<C>> = emptyList(),
) {
    val isEmpty: Boolean get() = live.isEmpty() && today.isEmpty() && tomorrow.isEmpty() && missed.isEmpty()
    val all: List<SportMatch<C>> get() = live + today + tomorrow + missed

    companion object {
        fun <C> empty() = SportBoard<C>(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Bringt Spielplan (OpenLigaDB) und Programm (EPG des Anbieters) zusammen. Reine Logik ohne
 * Android, damit sie sich mit echten Titeln testen lässt (siehe SportBoardTest).
 */
object SportBoardBuilder {

    /** So weit darf eine Sendung vom Anstoß abweichen (Vorberichte beginnen bis zu 45 min vorher). */
    private const val KICKOFF_WINDOW_MS = 3L * 60 * 60 * 1000

    /** Beginnt eine Sendung ohne "Live" so lange nach dem Anstoß, ist es eine Wiederholung. */
    private const val REPEAT_AFTER_MS = 30L * 60 * 1000

    /** "MLS Soccer" beginnt höchstens so lange vor dem Anpfiff (Vorbericht). */
    private const val LEAGUE_ONLY_LEAD_MS = 30L * 60 * 1000

    /** Ohne Sendung im Programm: so lange gilt ein Spiel als laufend. */
    private const val MATCH_LENGTH_MS = 115L * 60 * 1000

    /** Sendung ohne "Live" im Titel zählt als live, wenn sie so kurz vor bzw. nach dem Anstoß beginnt. */
    private const val LIVE_LEAD_MS = 60L * 60 * 1000
    private const val LIVE_LATE_MS = 15L * 60 * 1000

    /**
     * Dasselbe Spiel aus OpenLigaDB und ESPN nur einmal - OpenLigaDB gewinnt (deutsche Namen, Wappen,
     * Spieltag); fehlt dort ein Wappen, kommt es von ESPN. Doppelte ESPN-Tage (überlappende Abrufe) fallen weg.
     */
    fun mergeFixtures(all: List<ApiMatch>): List<ApiMatch> {
        val (espn, own) = all.distinctBy { it.id }.partition { it.id.startsWith("espn:") }
        val merged = own.map { match ->
            if (match.home.iconUrl != null && match.away.iconUrl != null) return@map match
            val twin = espn.firstOrNull { it.isSameGame(match) } ?: return@map match
            match.copy(
                home = match.home.copy(iconUrl = match.home.iconUrl ?: twin.home.iconUrl),
                away = match.away.copy(iconUrl = match.away.iconUrl ?: twin.away.iconUrl),
            )
        }
        return merged + espn.filter { e -> own.none { it.isSameGame(e) } }
    }

    private fun ApiMatch.isSameGame(other: ApiMatch): Boolean =
        abs(kickoff - other.kickoff) <= KICKOFF_WINDOW_MS &&
            TeamNames.same(home.name, other.home.spellings) && TeamNames.same(away.name, other.away.spellings)

    /** So weit zurück stehen beendete Spiele unter "Verpasst". */
    const val MISSED_WINDOW_MS = 24L * 60 * 60 * 1000

    fun <C> build(
        apiMatches: List<ApiMatch>,
        candidates: List<EpgCandidate<C>>,
        now: Long,
        favoriteTeamKeys: Set<String>,
        /** Gleicher Sender (alle Qualitätsvarianten) - je Spiel nur einmal. */
        channelKey: (C) -> Any,
        /** Reihenfolge der Sender eines Spiels, nach "Live zuerst". */
        channelOrder: Comparator<SportChannel<C>>,
        zone: TimeZone = TimeZone.getDefault(),
    ): SportBoard<C> {
        val used = HashSet<EpgCandidate<C>>()
        val matches = ArrayList<SportMatch<C>>()

        fun channelsOf(entries: List<Pair<EpgMatch, EpgCandidate<C>>>): List<SportChannel<C>> {
            val order = compareByDescending<SportChannel<C>> { it.live }.then(channelOrder)
            return entries
                .map { (m, c) -> SportChannel(c.channel, c.channelName, m.live, c.start, c.end) }
                .sortedWith(order)
                .distinctBy { channelKey(it.channel) }
        }

        fun isFavorite(vararg names: String?): Boolean =
            names.filterNotNull().any { TeamNames.key(it) in favoriteTeamKeys }

        // 1. Spiele mit Spielplan (OpenLigaDB, ESPN weltweit): jede Sendung, in deren Titel beide
        // Vereine vorkommen - egal in welcher Form der Sender ihn schreibt - rund um den Anstoß.
        class Cand(val c: EpgCandidate<C>, val pairs: List<Pair<String, String>>, val titleLive: Boolean)
        val cands = candidates.map { Cand(it, EpgMatchParser.pairs(it.title), EpgMatchParser.isLive(it.title)) }
            .filter { it.pairs.isNotEmpty() }
        // Wortindex, damit nicht jedes der bis zu ~800 Spiele gegen jede Sendung geprüft wird (Fire TV).
        val index = HashMap<String, MutableSet<Cand>>()
        for (cand in cands) {
            for ((h, a) in cand.pairs) {
                for (token in TeamNames.tokens(h) + TeamNames.tokens(a)) index.getOrPut(token) { LinkedHashSet() } += cand
            }
        }
        val fixtures = mergeFixtures(apiMatches)
        // Titel ohne Vereine ("MLS Soccer"): das einzige Spiel dieser Liga, das 0-30 min nach
        // Sendungsbeginn angepfiffen wird. Mehrere gleichzeitig = unklar, welches - dann keins.
        fun slugOf(c: Competition): String? = when {
            c.id.startsWith("espn:") -> c.id.removePrefix("espn:")
            c.crestLeagues.size == 1 -> c.crestLeagues.first()
            else -> null
        }
        val byLeagueOnly = HashMap<String, MutableList<EpgCandidate<C>>>()
        for (c in candidates) {
            val slug = EpgMatchParser.leagueOnly(c.title) ?: continue
            val fitting = fixtures.filter { slugOf(it.competition) == slug && it.kickoff - c.start in 0..LEAGUE_ONLY_LEAD_MS }
            fitting.singleOrNull()?.let { byLeagueOnly.getOrPut(it.id) { ArrayList() } += c }
        }
        for (api in fixtures) {
            val home = api.home.spellings
            val away = api.away.spellings
            val pool = (home + away).flatMap { TeamNames.tokens(it) }.toSet().flatMap { index[it].orEmpty() }.toSet()
            val hits = pool.filter { cand ->
                val c = cand.c
                abs(c.start - api.kickoff) <= KICKOFF_WINDOW_MS && cand.pairs.any { (h, a) ->
                    (TeamNames.same(h, home) && TeamNames.same(a, away)) || (TeamNames.same(h, away) && TeamNames.same(a, home))
                }
            }.mapNotNull { cand ->
                // Live: "Live" im Titel, oder die Sendung beginnt rund um den Anstoß (sportdigital
                // schreibt kein "Live"). Wiederholungen beginnen deutlich später.
                val live = cand.titleLive || cand.c.start in (api.kickoff - LIVE_LEAD_MS)..(api.kickoff + LIVE_LATE_MS)
                if (!live && cand.c.start > api.kickoff + REPEAT_AFTER_MS) null else cand to live
            }
            used += hits.map { it.first.c }
            val leagueOnly = byLeagueOnly[api.id].orEmpty()
            used += leagueOnly
            val order = compareByDescending<SportChannel<C>> { it.live }.then(channelOrder)
            val channels = (hits.map { (cand, live) -> SportChannel(cand.c.channel, cand.c.channelName, live, cand.c.start, cand.c.end) } +
                leagueOnly.map { SportChannel(it.channel, it.channelName, true, it.start, it.end) })
                .sortedWith(order)
                .distinctBy { channelKey(it.channel) }
            val favorite = isFavorite(api.home.name, api.away.name)
            if (channels.isEmpty() && !favorite) continue
            val liveEnds = channels.filter { it.live }.map { it.end }
            matches += SportMatch(
                key = "api:${api.id}",
                competition = api.competition,
                home = api.home.name,
                away = api.away.name,
                homeIcon = api.home.iconUrl,
                awayIcon = api.away.iconUrl,
                kickoff = api.kickoff,
                end = liveEnds.maxOrNull()?.coerceAtMost(api.kickoff + 4 * 60 * 60 * 1000L) ?: (api.kickoff + MATCH_LENGTH_MS),
                finished = api.finished,
                score = api.score,
                round = api.round,
                channels = channels,
                favorite = favorite,
            )
        }

        // 2. Spiele nur aus dem Programm (kein Spielplan gefunden) - bekannte Formate, Sendungen
        // derselben Paarung zusammengefasst.
        val rest = candidates.filter { it !in used }.mapNotNull { c -> EpgMatchParser.parse(c.title)?.let { it to c } }
        val pairings = rest.filter { it.first.home != null }.sortedBy { it.second.start }
        val clusters = ArrayList<MutableList<Pair<EpgMatch, EpgCandidate<C>>>>()
        for (entry in pairings) {
            val (m, c) = entry
            val cluster = clusters.firstOrNull { cl ->
                val (fm, fc) = cl.first()
                // sportdigital sendet dasselbe Spiel als "Fußball LIVE A - B" und "A - B, Liga (…)";
                // Polsat nennt die Liga anders als sportdigital ("Liga czeska" / "Chance Liga").
                // Nur Wettbewerbe mit eigenem Spielplan bleiben getrennt (die laufen über Schritt 1).
                val sameCompetition = fm.competition.id == m.competition.id ||
                    (fm.competition.apiShortcut == null && m.competition.apiShortcut == null)
                sameCompetition && abs(fc.start - c.start) <= KICKOFF_WINDOW_MS &&
                    TeamNames.same(m.home!!, listOf(fm.home!!)) && TeamNames.same(m.away!!, listOf(fm.away!!))
            }
            if (cluster != null) cluster += entry else clusters += mutableListOf(entry)
        }
        val keptClusters = ArrayList<List<Pair<EpgMatch, EpgCandidate<C>>>>()
        for (cluster in clusters) {
            // Der genaueste Wettbewerb gewinnt: aus der ESPN-Tabelle vor eigenem Namen vor "Fußball".
            val (fm, _) = cluster.minByOrNull { (m, _) ->
                when {
                    m.competition.isGeneric -> 2
                    m.competition.id.startsWith("x:") -> 1
                    else -> 0
                }
            }!!
            // Wettbewerbe mit vollständigem Spielplan (OpenLigaDB) brauchen den Umweg nicht: was dort ohne
            // Spielplan-Treffer bleibt, ist eine Sendung über Fußball ("BL: Akte Vuskovic - Doping …").
            if (fm.competition.apiShortcut != null) continue
            val firstLive = cluster.filter { it.first.live }.minOfOrNull { it.second.start }
            val start = firstLive ?: cluster.minOf { it.second.start }
            if (firstLive == null) {
                // Ohne "Live": Wiederholung, wenn dieselbe Paarung schon vorher lief (Spielplan oder Programm).
                val earlierApi = apiMatches.any { api ->
                    api.kickoff < start && TeamNames.same(fm.home!!, api.home.spellings) && TeamNames.same(fm.away!!, api.away.spellings)
                }
                val earlierEpg = keptClusters.any { other ->
                    val (om, oc) = other.first()
                    oc.start < start && TeamNames.same(fm.home!!, listOf(om.home!!)) && TeamNames.same(fm.away!!, listOf(om.away!!))
                }
                if (earlierApi || earlierEpg) continue
            }
            val entries = cluster.filter { firstLive == null || it.first.live || it.second.start <= firstLive + REPEAT_AFTER_MS }
            keptClusters += entries
            val channels = channelsOf(entries)
            val live = channels.filter { it.live }.ifEmpty { channels }
            matches += SportMatch(
                key = "epg:${fm.competition.id}:${TeamNames.key(fm.home!!)}:${TeamNames.key(fm.away!!)}:${start / 60_000}",
                competition = fm.competition,
                home = fm.home,
                away = fm.away,
                homeIcon = null,
                awayIcon = null,
                kickoff = start,
                end = live.maxOf { it.end },
                finished = false,
                score = null,
                round = null,
                channels = channels,
                favorite = isFavorite(fm.home, fm.away),
            )
        }

        // 3. Konferenzen: nur echte Live-Sendungen, je Wettbewerb und Zeitraum eine.
        val conferences = rest.filter { it.first.home == null && it.first.live }.sortedBy { it.second.start }
        val confClusters = ArrayList<MutableList<Pair<EpgMatch, EpgCandidate<C>>>>()
        for (entry in conferences) {
            val cluster = confClusters.firstOrNull { cl ->
                cl.first().first.competition.id == entry.first.competition.id && abs(cl.first().second.start - entry.second.start) <= KICKOFF_WINDOW_MS
            }
            if (cluster != null) cluster += entry else confClusters += mutableListOf(entry)
        }
        for (cluster in confClusters) {
            val first = cluster.first()
            val channels = channelsOf(cluster)
            matches += SportMatch(
                key = "konf:${first.first.competition.id}:${first.second.start / 60_000}",
                competition = first.first.competition,
                home = null,
                away = null,
                homeIcon = null,
                awayIcon = null,
                kickoff = cluster.minOf { it.second.start },
                end = cluster.maxOf { it.second.end },
                finished = false,
                score = null,
                round = null,
                channels = channels,
                favorite = false,
            )
        }

        val visible = matches.filter { !it.finished && it.end > now }
        val todayEnd = dayStart(now, zone, 1)
        val tomorrowEnd = dayStart(now, zone, 2)
        val order = compareByDescending<SportMatch<C>> { it.favorite }
            .thenBy { it.kickoff }
            .thenBy { it.competition.order }
            .thenBy { it.isConference }
        val live = visible.filter { it.running(now) }
        val upcoming = visible.filter { it.kickoff > now }
        val missed = matches
            .filter { (it.finished || it.end <= now) && it.kickoff >= now - MISSED_WINDOW_MS && it.channels.any { c -> c.live } }
            .sortedWith(compareByDescending<SportMatch<C>> { it.favorite }.thenByDescending { it.kickoff }.thenBy { it.competition.order })
        return SportBoard(
            live = live.sortedWith(order),
            today = upcoming.filter { it.kickoff < todayEnd }.sortedWith(order),
            tomorrow = upcoming.filter { it.kickoff in todayEnd until tomorrowEnd }.sortedWith(order),
            missed = missed,
        )
    }

    /** Mitternacht in [days] Tagen (0 = heute) in der Zeitzone des Geräts. */
    fun dayStart(now: Long, zone: TimeZone, days: Int): Long =
        Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, days)
        }.timeInMillis
}
