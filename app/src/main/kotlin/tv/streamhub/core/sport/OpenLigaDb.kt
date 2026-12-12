package tv.streamhub.core.sport

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Path
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Freie Spielplan-Datenbank (api.openligadb.de), ohne Schlüssel. `getmatchdata/{liga}` liefert den
 * laufenden Spieltag bzw. die laufende Runde. Kürzel am 28.11.2026 geprüft: bl1, bl2, bl3, dfb, ucl.
 */
interface OpenLigaDbApi {
    @GET("getmatchdata/{league}")
    suspend fun currentMatches(@Path("league") league: String): List<OldbMatch>
}

@Serializable
data class OldbMatch(
    val matchID: Long = 0,
    val matchDateTimeUTC: String? = null,
    val leagueShortcut: String? = null,
    val group: OldbGroup? = null,
    val team1: OldbTeam? = null,
    val team2: OldbTeam? = null,
    val matchIsFinished: Boolean = false,
    val matchResults: List<OldbResult> = emptyList(),
    val goals: List<OldbGoal> = emptyList(),
)

@Serializable
data class OldbGroup(val groupName: String? = null)

@Serializable
data class OldbTeam(
    val teamName: String = "",
    val shortName: String = "",
    @SerialName("teamIconUrl") val iconUrl: String? = null,
)

@Serializable
data class OldbResult(val resultTypeID: Int = 0, val pointsTeam1: Int = 0, val pointsTeam2: Int = 0)

@Serializable
data class OldbGoal(val scoreTeam1: Int = 0, val scoreTeam2: Int = 0)

/** In das Modell der Übersicht übersetzen; Spiele ohne Anstoßzeit oder Vereine fallen weg. */
fun OldbMatch.toApiMatch(competition: Competition): ApiMatch? {
    val kickoff = matchDateTimeUTC?.let(::parseUtc) ?: return null
    val home = team1?.takeIf { it.teamName.isNotBlank() } ?: return null
    val away = team2?.takeIf { it.teamName.isNotBlank() } ?: return null
    // Endstand (Typ 2) vor Halbzeit (Typ 1); während des Spiels steht der Stand nur an den Toren.
    val final = matchResults.firstOrNull { it.resultTypeID == 2 } ?: matchResults.maxByOrNull { it.resultTypeID }
    val score = when {
        matchIsFinished && final != null -> final.pointsTeam1 to final.pointsTeam2
        goals.isNotEmpty() -> goals.last().let { it.scoreTeam1 to it.scoreTeam2 }
        final != null -> final.pointsTeam1 to final.pointsTeam2
        else -> null
    }
    return ApiMatch(
        id = "${leagueShortcut ?: competition.id}:$matchID",
        competition = competition,
        kickoff = kickoff,
        home = ApiTeam(home.teamName, home.shortName, home.iconUrl?.takeIf { it.isNotBlank() }),
        away = ApiTeam(away.teamName, away.shortName, away.iconUrl?.takeIf { it.isNotBlank() }),
        finished = matchIsFinished,
        score = score,
        round = group?.groupName?.takeIf { it.isNotBlank() },
    )
}

/** "2026-11-28T14:30:00Z" - ohne java.time (minSdk 24 ohne Desugaring, Fire OS 6 = API 25). */
internal fun parseUtc(text: String): Long? {
    // OpenLigaDB mit Sekunden, ESPN ohne ("2026-11-28T15:00Z").
    val clean = text.removeSuffix("Z").substringBefore('.')
    val pattern = if (clean.count { it == ':' } >= 2) "yyyy-MM-dd'T'HH:mm:ss" else "yyyy-MM-dd'T'HH:mm"
    return runCatching {
        SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(clean)?.time
    }.getOrNull()
}
