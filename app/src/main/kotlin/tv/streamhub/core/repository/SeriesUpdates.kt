package tv.streamhub.core.repository

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import tv.streamhub.core.provider.ProviderIds

/**
 * Neue Folgen bei Lieblingsserien. Für jede Serie merkt sich das Gerät, welche Folgen es beim
 * letzten Öffnen der Serie gab ("gesehen"), und - für die Favoriten - welche es beim letzten Blick
 * auf den Anbieter gab ("bekannt"). Bekannt minus gesehen = neu.
 *
 * Pro Gerät (SharedPreferences): "neu seit ich die Serie HIER zuletzt geöffnet habe". Abgefragt
 * wird nur für Favoriten und höchstens alle [CHECK_INTERVAL_MS] je Serie - ein get_series_info pro
 * Serie, keine Stream-Verbindung.
 */
class SeriesUpdates(context: Context, private val repository: XtreamRepository) {
    private val prefs = context.getSharedPreferences("series_updates", Context.MODE_PRIVATE)

    private val _newCounts = MutableStateFlow(loadNewCounts())

    /** Serien-ID → Anzahl neuer Folgen; nur Einträge > 0. */
    val newCounts: StateFlow<Map<Int, Int>> = _newCounts

    private val _knownEpisodes = MutableStateFlow(loadKnownEpisodes())

    /**
     * Serien-ID → Folgen-IDs, soweit bekannt (Lieblingsserien und jede hier geöffnete Serie) - daraus
     * ergibt sich mit dem Verlauf, wie viel einer Serie schon gesehen ist.
     */
    val knownEpisodes: StateFlow<Map<Int, Set<String>>> = _knownEpisodes

    private val _firstNew = MutableStateFlow(loadFirstNew())

    /** Serien-ID → erste neue Folge (Staffel, Folge) - für die Startseiten-Zeile "Neue Folgen". */
    val firstNew: StateFlow<Map<Int, Pair<Int, Int>>> = _firstNew

    /** Für die Lieblingsserien beim Anbieter nachsehen, was es inzwischen gibt. */
    suspend fun checkFavorites() = withContext(Dispatchers.IO) {
        val favorites = repository.observeFavoriteSeries().first()
        val now = System.currentTimeMillis()
        for (series in favorites) {
            val id = series.seriesId
            if (now - prefs.getLong(checkedKey(id), 0L) < CHECK_INTERVAL_MS) continue
            val detail = repository.fetchSeriesDetail(id) ?: continue
            val episodes = detail.allEpisodeIds()
            if (episodes.isEmpty()) continue
            val first = prefs.getStringSet(seenKey(id), null)?.let { seen -> detail.firstEpisodeNotIn(seen) }
            prefs.edit().apply {
                putStringSet(knownKey(id), episodes)
                // Zum ersten Mal Favorit und nie geöffnet: alles Vorhandene gilt als gesehen.
                if (!prefs.contains(seenKey(id))) putStringSet(seenKey(id), episodes)
                if (first != null) putString(firstNewKey(id), "${first.season}|${first.episodeNum}") else remove(firstNewKey(id))
                putLong(checkedKey(id), now)
            }.apply()
        }
        _newCounts.value = loadNewCounts()
        _knownEpisodes.value = loadKnownEpisodes()
        _firstNew.value = loadFirstNew()
    }

    /**
     * Die erste Folge, die seit dem letzten Öffnen der Serie dazugekommen ist - nach Staffel und
     * Folge, nicht nach ID (der Anbieter vergibt beim Neueinstellen neue IDs). null = nichts Neues.
     */
    fun firstNewEpisode(seriesId: Int, detail: SeriesDetail): SeriesEpisodeInfo? =
        prefs.getStringSet(seenKey(seriesId), null)?.let { detail.firstEpisodeNotIn(it) }

    /** "Hinweis entfernen" auf der Startseite: alles Vorhandene gilt als gesehen, ohne die Serie zu öffnen. */
    fun dismiss(seriesId: Int) {
        val known = prefs.getStringSet(knownKey(seriesId), null) ?: return
        prefs.edit().putStringSet(seenKey(seriesId), known).remove(firstNewKey(seriesId)).apply()
        _newCounts.update { it - seriesId }
        _firstNew.update { it - seriesId }
    }

    private fun SeriesDetail.firstEpisodeNotIn(seen: Set<String>): SeriesEpisodeInfo? =
        episodesBySeason.values.flatten()
            .filter { it.episodeId !in seen }
            .minWithOrNull(compareBy({ it.season }, { it.episodeNum }))

    /**
     * Die Serie wurde geöffnet: liefert die Folgen, die seit dem letzten Öffnen dazugekommen sind
     * (für die "NEU"-Marke), und merkt sich alle als gesehen.
     */
    fun openSeries(seriesId: Int, detail: SeriesDetail): Set<String> {
        val episodes = detail.allEpisodeIds()
        if (episodes.isEmpty()) return emptySet()
        val seen = prefs.getStringSet(seenKey(seriesId), null)
        val fresh = if (seen == null) emptySet() else episodes - seen
        prefs.edit()
            .putStringSet(seenKey(seriesId), episodes)
            .putStringSet(knownKey(seriesId), episodes)
            .apply()
        prefs.edit().remove(firstNewKey(seriesId)).apply()
        _newCounts.update { it - seriesId }
        _firstNew.update { it - seriesId }
        _knownEpisodes.update { it + (seriesId to episodes) }
        return fresh
    }

    /** Der Anbieter auf [slot] ist entfernt: alles zu seinen Serien vergessen. */
    fun forget(slot: Int) {
        val keys = prefs.all.keys.filter { key ->
            key.substringAfterLast('_').toIntOrNull()?.let { ProviderIds.slotOf(it) == slot } == true
        }
        prefs.edit().apply { keys.forEach(::remove) }.apply()
        _newCounts.value = loadNewCounts()
        _knownEpisodes.value = loadKnownEpisodes()
        _firstNew.value = loadFirstNew()
    }

    private fun loadNewCounts(): Map<Int, Int> =
        prefs.all.keys.filter { it.startsWith(KNOWN_PREFIX) }.mapNotNull { key ->
            val id = key.removePrefix(KNOWN_PREFIX).toIntOrNull() ?: return@mapNotNull null
            val known = prefs.getStringSet(key, null).orEmpty()
            val seen = prefs.getStringSet(seenKey(id), null) ?: return@mapNotNull null
            (known - seen).size.takeIf { it > 0 }?.let { id to it }
        }.toMap()

    private fun loadFirstNew(): Map<Int, Pair<Int, Int>> {
        val counts = loadNewCounts()
        return counts.keys.mapNotNull { id ->
            val parts = prefs.getString(firstNewKey(id), null)?.split('|') ?: return@mapNotNull null
            val season = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
            val episode = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            id to (season to episode)
        }.toMap()
    }

    private fun loadKnownEpisodes(): Map<Int, Set<String>> =
        prefs.all.keys.filter { it.startsWith(KNOWN_PREFIX) }.mapNotNull { key ->
            val id = key.removePrefix(KNOWN_PREFIX).toIntOrNull() ?: return@mapNotNull null
            prefs.getStringSet(key, null)?.takeIf { it.isNotEmpty() }?.let { id to it.toSet() }
        }.toMap()

    private fun SeriesDetail.allEpisodeIds(): Set<String> =
        episodesBySeason.values.flatten().mapTo(HashSet()) { it.episodeId }

    private fun knownKey(id: Int) = "$KNOWN_PREFIX$id"
    private fun seenKey(id: Int) = "seen_$id"
    private fun checkedKey(id: Int) = "checked_$id"
    private fun firstNewKey(id: Int) = "firstnew_$id"

    companion object {
        private const val KNOWN_PREFIX = "known_"
        private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

        fun label(count: Int): String = if (count == 1) "1 neue Folge" else "$count neue Folgen"

        /** Für Kacheln mit Bewertung oben rechts - dort ist für die lange Form kein Platz. */
        const val SHORT_LABEL = "NEU"
    }
}
