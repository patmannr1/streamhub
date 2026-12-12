package tv.streamhub.core.sport

import android.content.Context
import android.util.Log
import tv.streamhub.core.network.NetworkModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request

private const val TAG = "StreamHubSport"

/** Vereinslisten ändern sich selten (Auf-/Absteiger einmal im Jahr). */
private const val LIST_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

/** Nach einem Fehler nicht gleich wieder fragen. */
private const val RETRY_AFTER_MS = 30L * 60 * 1000

/** Ein Verein aus einer ESPN-Liste: alle Schreibweisen und das Logo. */
@Serializable
data class CrestTeam(val names: List<String>, val logo: String)

/**
 * Wappen für Vereine ohne OpenLigaDB (Premier League, LaLiga, Österreich …): ESPN veröffentlicht je
 * Liga die komplette Vereinsliste mit Logos, ohne Schlüssel (am 28.11.2026 geprüft; TheSportsDB
 * sperrte den freien Zugang schon nach rund zehn Abrufen). Eine Liste je Liga, eine Woche gemerkt -
 * das sind eine Handvoll kleiner Abrufe pro Woche.
 */
class TeamCrests(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sport_wappen", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val memory = HashMap<String, List<CrestTeam>>()
    private val failedAt = HashMap<String, Long>()

    /** Wappen-Adresse für [name] in einer der [leagues], null = keins gefunden. */
    suspend fun lookup(name: String, leagues: List<String>): String? = find(name, leagues)?.first?.logo

    /**
     * Bester Treffer über alle [leagues] - nicht der erste: ein ungefährer Treffer in einer frühen
     * Liste darf einen genauen in einer späteren nicht verdecken. Dazu die Liga, in der er steht.
     */
    suspend fun find(name: String, leagues: List<String>): Pair<CrestTeam, String>? {
        var best: Triple<CrestTeam, String, Int>? = null
        for (league in leagues) {
            val list = teams(league)
            val team = bestMatch(name, list) ?: continue
            val score = score(name, team)
            if (best == null || score > best.third) best = Triple(team, league, score)
            if (score >= 3) break
        }
        return best?.let { it.first to it.second }
    }

    private suspend fun teams(league: String): List<CrestTeam> = mutex.withLock {
        memory[league]?.let { return@withLock it }
        val now = System.currentTimeMillis()
        val stored = prefs.getString("liste_$league", null)
        val storedAt = prefs.getLong("stand_$league", 0L)
        val cached = stored?.let { runCatching { json.decodeFromString<List<CrestTeam>>(it) }.getOrNull() }
        if (cached != null && now - storedAt < LIST_MAX_AGE_MS) return@withLock cached.also { memory[league] = it }
        if (now - (failedAt[league] ?: 0L) < RETRY_AFTER_MS) return@withLock cached.orEmpty()
        val fresh = runCatching { fetch(league) }
            .onFailure { Log.w(TAG, "Wappenliste $league nicht geladen: ${it.message}") }
            .getOrNull()
        if (fresh.isNullOrEmpty()) {
            failedAt[league] = now
            return@withLock cached.orEmpty()
        }
        prefs.edit().putString("liste_$league", json.encodeToString(fresh)).putLong("stand_$league", now).apply()
        memory[league] = fresh
        fresh
    }

    private suspend fun fetch(league: String): List<CrestTeam> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://site.api.espn.com/apis/site/v2/sports/soccer/$league/teams")
            .build()
        val body = NetworkModule.httpClient.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            response.body?.string().orEmpty()
        }
        parseEspnTeams(json, body)
    }

    companion object {
        /** ESPN: sports[].leagues[].teams[].team{displayName, shortDisplayName, name, abbreviation, logos[].href}. */
        fun parseEspnTeams(json: Json, body: String): List<CrestTeam> {
            val root = json.parseToJsonElement(body).jsonObject
            return (root["sports"] as? JsonArray).orEmpty().flatMap { sport ->
                (sport.jsonObject["leagues"] as? JsonArray).orEmpty().flatMap { league ->
                    (league.jsonObject["teams"] as? JsonArray).orEmpty().mapNotNull { entry ->
                        val team = entry.jsonObject["team"] as? JsonObject ?: return@mapNotNull null
                        fun text(key: String) = runCatching { team[key]?.jsonPrimitive?.content }.getOrNull()?.takeIf { it.isNotBlank() }
                        val href = runCatching { team["logos"]?.jsonArray?.firstOrNull()?.jsonObject?.get("href")?.jsonPrimitive?.content }.getOrNull()
                            ?: return@mapNotNull null
                        // Ohne Kürzel: "FCB" ist bei ESPN Barcelona, im EPG aber Bayern.
                        val names = listOfNotNull(text("displayName"), text("shortDisplayName"), text("name")).distinct()
                        if (names.isEmpty()) return@mapNotNull null
                        CrestTeam(names, smallLogo(href))
                    }
                }
            }
        }

        /** Das Logo in 80 px über ESPNs Bildverkleinerer (~6 statt ~75 KB) - für den Fire TV Stick. */
        fun smallLogo(href: String): String {
            val path = href.substringAfter("espncdn.com", "").takeIf { it.startsWith("/i/") } ?: return href
            return "https://a.espncdn.com/combiner/i?img=$path&w=80&h=80"
        }

        /**
         * Bester Treffer: erst gleiche Wörter ("FK Austria Wien" = "Austria Vienna"), dann ein Name
         * ganz im anderen ("SK Puntigamer Sturm Graz" ⊇ "Sturm Graz"), dann [TeamNames.same].
         */
        fun bestMatch(name: String, teams: List<CrestTeam>): CrestTeam? {
            if (TeamNames.tokens(name).isEmpty()) return null
            return teams.map { it to score(name, it) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        }

        /** 3 = gleiche Wörter, 2 = ein Name ganz im anderen, 1 = [TeamNames.same], 0 = anderer Verein. */
        fun score(name: String, team: CrestTeam): Int {
            val mine = TeamNames.tokens(name).toSet()
            if (mine.isEmpty()) return 0
            return team.names.maxOf { other ->
                val theirs = TeamNames.tokens(other).toSet()
                when {
                    theirs.isEmpty() -> 0
                    theirs == mine -> 3
                    TeamNames.same(name, listOf(other)) && (mine.containsAll(theirs) || theirs.containsAll(mine)) -> 2
                    TeamNames.same(name, listOf(other)) -> 1
                    else -> 0
                }
            }
        }
    }
}
