package tv.streamhub.core.sport

import android.content.Context
import android.util.Log
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.ReminderDao
import tv.streamhub.core.database.ReminderEntity
import tv.streamhub.core.livetv.ChannelGrouping
import tv.streamhub.core.network.NetworkModule
import tv.streamhub.core.repository.XtreamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "StreamHubSport"

/** Ohne Spielstände genügt das: Anstoßzeiten ändern sich selten. */
private const val SCHEDULE_MAX_AGE_MS = 30L * 60 * 1000

/** ESPN heute mit Spielständen (~180 KB je Abruf, deshalb nicht jede Minute). */
private const val ESPN_SCORES_MAX_AGE_MS = 2L * 60 * 1000

/** ESPN vor 2-7 Tagen: nur, um Wiederholungen zu erkennen ("Fussball: GNK Dinamo - Leverkusen" um 4:45). */
private const val ESPN_OLD_MAX_AGE_MS = 24L * 60 * 60 * 1000

/** So viele Tage zurück sucht die Übersicht das Original einer Wiederholung. */
private const val REPLAY_LOOKBACK_DAYS = 7

/** ESPN gestern: nur noch für "Verpasst". */
private const val ESPN_PAST_MAX_AGE_MS = 6L * 60 * 60 * 1000

/** ESPN morgen: Anstoßzeiten ändern sich selten. */
private const val ESPN_FUTURE_MAX_AGE_MS = 3L * 60 * 60 * 1000

/** Mit Spielständen, solange ein Spiel läuft. */
private const val SCORES_MAX_AGE_MS = 60L * 1000

/** So weit zurück: laufende Sendungen und die verpassten Spiele der letzten 24 h (Abschnitt "Verpasst"). */
private const val LOOKBACK_MS = 28L * 60 * 60 * 1000

/** Erinnerungen an Spiele der Lieblingsvereine: höchstens so weit im Voraus anlegen. */
private const val AUTO_REMINDER_AHEAD_MS = 36L * 60 * 60 * 1000

/**
 * Sport-Übersicht: Spielpläne von OpenLigaDB (Bundesliga, 2. und 3. Liga, Pokal, Champions League)
 * plus alles, was das vorgeladene Programm als Spiel erkennen lässt - mit den Sendern, die es zeigen.
 * Lieblingsvereine liegen als `team:…` in list_prefs und gleichen sich damit über den Redis ab.
 */
class SportRepository(
    context: Context,
    private val xtream: XtreamRepository,
    private val reminderDao: ReminderDao,
) {
    private val api: OpenLigaDbApi by lazy { NetworkModule.createOpenLigaDbApi() }
    private val prefs = context.applicationContext.getSharedPreferences("sport", Context.MODE_PRIVATE)
    private val crests = TeamCrests(context)
    private val mutex = Mutex()

    private class Cached(val at: Long, val matches: List<ApiMatch>)

    private val cache = HashMap<String, Cached>()

    /**
     * Zahlen des letzten Aufbaus - für die leere Übersicht, damit sichtbar ist, woran es liegt
     * (Spielplan nicht geladen, keine passenden Sendungen im Programm …).
     */
    data class Stats(val fixtures: Int, val sportRows: Int, val programmes: Int, val epgRows: Int)

    @Volatile
    var lastStats: Stats? = null
        private set

    fun observeFavoriteTeams(): Flow<Set<String>> =
        xtream.observeListPrefs().map { prefs -> favoriteKeys(prefs.values) }

    private fun favoriteKeys(prefs: Collection<ListPrefEntity>): Set<String> =
        prefs.filter { it.pinned && it.key.startsWith(ListPrefEntity.TEAM_PREFIX) }
            .mapTo(HashSet()) { it.key.removePrefix(ListPrefEntity.TEAM_PREFIX) }

    suspend fun setFavoriteTeam(name: String, favorite: Boolean) {
        xtream.setPinned(ListPrefEntity.teamKey(TeamNames.key(name)), name, favorite)
    }

    /**
     * Die Übersicht jetzt. [scores]: Spielstände gewünscht - dann wird während laufender Spiele
     * jede Minute nachgeladen, sonst höchstens halbstündlich (die Anstoßzeiten reichen).
     */
    suspend fun board(scores: Boolean): SportBoard<LiveChannelEntity> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val apiMatches = apiMatches(now, scores)
        val candidates = xtream.sportCandidates(now - LOOKBACK_MS, SportBoardBuilder.dayStart(now, java.util.TimeZone.getDefault(), 2))
        lastStats = Stats(apiMatches.size, xtream.lastSportRows, candidates.size, xtream.epgProgramCount())
        val preferred = candidates.filter { it.second }.mapTo(HashSet()) { it.first.channel.streamId }
        val favorites = favoriteKeys(xtream.observeListPrefs().first().values)
        val board = SportBoardBuilder.build(
            apiMatches = apiMatches,
            candidates = candidates.map { it.first },
            now = now,
            favoriteTeamKeys = favorites,
            channelKey = { ChannelGrouping.groupKey(it.name) },
            channelOrder = channelOrder(preferred),
        )
        // Verpasst nur, was sich aus dem Archiv abspielen lässt (eigenes oder das eines Zwillings).
        val archive = xtream.archiveSourcesFor(board.missed.flatMap { m -> m.channels.filter { it.live }.map { it.channel } })
        withCrests(board.copy(missed = board.missed.filter { m -> m.channels.any { it.live && it.channel.streamId in archive } }))
    }

    /**
     * Fehlende Wappen (alles außer OpenLigaDB) aus den ESPN-Vereinslisten ergänzen - je Verein einmal.
     * Bei "Fußball" ohne Liga: stehen beide Vereine in derselben Landesliga, heißt das Spiel so.
     */
    private suspend fun withCrests(board: SportBoard<LiveChannelEntity>): SportBoard<LiveChannelEntity> {
        val found = HashMap<String, Pair<CrestTeam, String>?>()
        suspend fun team(name: String?, leagues: List<String>): Pair<CrestTeam, String>? {
            if (name == null || leagues.isEmpty()) return null
            return found.getOrPut("$name|$leagues") { runCatching { crests.find(name, leagues) }.getOrNull() }
        }
        suspend fun fill(list: List<SportMatch<LiveChannelEntity>>) = list.map { m ->
            val generic = m.competition.isGeneric || m.competition.label == "Fußball"
            val leagues = m.competition.crestLeagues.ifEmpty { if (generic) EpgMatchParser.GENERIC_CREST_LEAGUES else emptyList() }
            val home = if (m.homeIcon == null || generic) team(m.home, leagues) else null
            val away = if (m.awayIcon == null || generic) team(m.away, leagues) else null
            val league = if (generic && home != null && away != null && home.second == away.second && !home.second.startsWith("uefa.")) {
                EspnSoccer.competitionForSlug(home.second)
            } else {
                null
            }
            m.copy(
                competition = league ?: m.competition,
                homeIcon = m.homeIcon ?: home?.first?.logo,
                awayIcon = m.awayIcon ?: away?.first?.logo,
            )
        }
        return SportBoard(fill(board.live), fill(board.today), fill(board.tomorrow), fill(board.missed))
    }

    /**
     * Reihenfolge der Sender eines Spiels (nach "Live zuerst"): deutsche Sender vor dem Ausland
     * (Kommentarsprache), Sender aus den Favoriten-Kategorien, UHD zuletzt (für den Fire TV Stick
     * und die eine Anbieterverbindung unnötig schwer), sonst nach Name.
     */
    private fun channelOrder(preferred: Set<Int>): Comparator<SportChannel<LiveChannelEntity>> =
        compareByDescending<SportChannel<LiveChannelEntity>> { it.name.startsWith("DE:", ignoreCase = true) || it.name.startsWith("DE ", ignoreCase = true) }
            .thenByDescending { it.channel.streamId in preferred }
            .thenBy { Regex("""(?i)\b(UHD|4K)\b""").containsMatchIn(it.name) }
            .thenBy { it.name.lowercase() }

    private suspend fun apiMatches(now: Long, scores: Boolean): List<ApiMatch> = mutex.withLock {
        val ownRunning = cache.filterKeys { !it.startsWith("espn:") }.values.flatMap { it.matches }
            .any { !it.finished && now in it.kickoff until it.kickoff + 2 * 60 * 60 * 1000L }
        val maxAge = if (scores && ownRunning) SCORES_MAX_AGE_MS else SCHEDULE_MAX_AGE_MS
        // ESPN je Tag: gestern (für "Verpasst"), heute, morgen. ESPN zählt Tage nach US-Zeit - mit
        // drei Tagen ist trotzdem alles von gestern früh bis morgen Abend drin.
        val zone = java.util.TimeZone.getDefault()
        val days = (-REPLAY_LOOKBACK_DAYS..1).map { offset ->
            val day = SportBoardBuilder.dayStart(now, zone, offset)
            val name = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).apply { timeZone = zone }.format(java.util.Date(day))
            name to when (offset) {
                0 -> if (scores) ESPN_SCORES_MAX_AGE_MS else SCHEDULE_MAX_AGE_MS
                -1 -> ESPN_PAST_MAX_AGE_MS
                1 -> ESPN_FUTURE_MAX_AGE_MS
                else -> ESPN_OLD_MAX_AGE_MS
            }
        }
        cache.keys.filter { it.startsWith("espn:") && it.removePrefix("espn:") !in days.map { d -> d.first } }.forEach { cache.remove(it) }
        coroutineScope {
            val own = EpgMatchParser.apiCompetitions.map { competition ->
                async {
                    val shortcut = competition.apiShortcut ?: return@async
                    val cached = cache[shortcut]
                    if (cached != null && now - cached.at < maxAge) return@async
                    runCatching { api.currentMatches(shortcut).mapNotNull { it.toApiMatch(competition) } }
                        .onSuccess { cache[shortcut] = Cached(now, it) }
                        .onFailure { Log.w(TAG, "OpenLigaDB $shortcut nicht geladen: ${it.message}") }
                }
            }
            val espn = days.map { (day, age) ->
                async {
                    val key = "espn:$day"
                    val cached = cache[key]
                    if (cached != null && now - cached.at < age) return@async
                    runCatching { espnDay(day) }
                        .onSuccess { cache[key] = Cached(now, it) }
                        .onFailure { Log.w(TAG, "ESPN-Spielplan $day nicht geladen: ${it.message}") }
                }
            }
            (own + espn).awaitAll()
        }
        cache.values.flatMap { it.matches }
    }

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    private fun espnDay(day: String): List<ApiMatch> {
        val request = okhttp3.Request.Builder()
            .url("https://site.web.api.espn.com/apis/site/v2/sports/soccer/all/scoreboard?dates=$day&limit=1000")
            .build()
        val body = NetworkModule.httpClient.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            response.body?.string().orEmpty()
        }
        return EspnSoccer.parseScoreboard(json, body)
    }

    /**
     * Spiele der Lieblingsvereine vormerken (einmal je Spiel - wer eine solche Erinnerung löscht,
     * bekommt sie nicht wieder). Läuft im Hintergrund-Takt der App; ohne Lieblingsverein kein Abruf.
     */
    suspend fun ensureFavoriteReminders() {
        val favorites = favoriteKeys(xtream.observeListPrefs().first().values)
        if (favorites.isEmpty()) return
        val now = System.currentTimeMillis()
        val board = board(scores = false)
        val done = prefs.getStringSet(KEY_REMINDED, emptySet()).orEmpty().toMutableSet()
        var changed = false
        (board.today + board.tomorrow)
            .filter { it.favorite && it.kickoff in (now + 2 * 60 * 1000L)..(now + AUTO_REMINDER_AHEAD_MS) && it.key !in done }
            .forEach { match ->
                val channel = match.channels.firstOrNull()?.channel ?: return@forEach
                val key = ReminderEntity.keyOf(channel.streamId, match.kickoff)
                if (!reminderDao.exists(key)) {
                    reminderDao.upsert(ReminderEntity(key, channel.streamId, ChannelGrouping.baseName(channel.name), match.title, match.kickoff))
                }
                done += match.key
                changed = true
            }
        if (changed) prefs.edit().putStringSet(KEY_REMINDED, done.toList().takeLast(200).toSet()).apply()
    }

    private companion object {
        const val KEY_REMINDED = "erinnert"
    }
}
