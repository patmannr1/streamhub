package tv.streamhub.core.repository

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.provider.ProviderIds

/**
 * Neue Folgen bei Lieblingsserien. Für jede Serie merkt sich das Gerät, welche Folgen es beim
 * letzten Öffnen der Serie gab ("gesehen"), und - für die Favoriten - welche es beim letzten Blick
 * auf den Anbieter gab ("bekannt"). Bekannt minus gesehen = neu.
 *
 * Führt der Anbieter die Serie mehrfach ([SeriesVersions]), tragen dieselben Folgen je Fassung andere
 * Nummern. Deshalb merkt sich das Gerät zusätzlich Staffel und Folge und welche Einträge
 * zusammengehören: neu ist eine Folge für die Serie, nicht für die Fassung.
 *
 * Pro Gerät (SharedPreferences "series_updates"): "neu seit ich die Serie HIER zuletzt geöffnet habe".
 * Abgefragt wird nur für Favoriten und höchstens alle [CHECK_INTERVAL_MS] je Serie - ein
 * get_series_info pro Serie, keine Stream-Verbindung.
 */
class SeriesUpdates(private val prefs: SharedPreferences, private val repository: XtreamRepository) {

    private val _newCounts = MutableStateFlow(loadNewCounts().forAllVersions())

    /** Serien-ID → Anzahl neuer Folgen; nur Einträge > 0. */
    val newCounts: StateFlow<Map<Int, Int>> = _newCounts

    private val _episodeCounts = MutableStateFlow(loadEpisodeCounts().forAllVersions())

    /**
     * Serien-ID → Zahl der Folgen, soweit bekannt (Lieblingsserien und jede hier geöffnete Serie) -
     * daraus ergibt sich mit dem Verlauf, wie viel einer Serie schon gesehen ist.
     */
    val episodeCounts: StateFlow<Map<Int, Int>> = _episodeCounts

    private val _firstNew = MutableStateFlow(loadFirstNew().forAllVersions())

    /** Serien-ID → erste neue Folge (Staffel, Folge) - für die Startseiten-Zeile "Neue Folgen". */
    val firstNew: StateFlow<Map<Int, Pair<Int, Int>>> = _firstNew

    /** Für die Lieblingsserien beim Anbieter nachsehen, was es inzwischen gibt. */
    suspend fun checkFavorites() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        for (series in repository.favoriteSeriesEntries()) {
            val id = series.seriesId
            if (now - prefs.getLong(checkedKey(id), 0L) < CHECK_INTERVAL_MS) continue
            val detail = repository.fetchSeriesDetail(id) ?: continue
            remember(id, detail, repository.seriesVersions(series).items.map { it.seriesId }, now)
        }
    }

    /** Stand beim Anbieter festhalten. Zum ersten Mal Favorit und nie geöffnet: alles Vorhandene gilt als gesehen. */
    internal fun remember(seriesId: Int, detail: SeriesDetail, versions: List<Int>, now: Long) {
        val episodes = detail.episodes()
        if (episodes.isEmpty()) return
        linkVersions(seriesId, versions)
        val fresh = if (prefs.contains(seenKey(seriesId))) unseen(seriesId, detail).orEmpty() else emptyList()
        // Was schon in einer anderen Fassung zu sehen war, gilt auch hier als gesehen.
        val old = episodes - fresh.toSet()
        val first = fresh.firstEpisode()
        prefs.edit().apply {
            putStringSet(knownKey(seriesId), episodes.ids())
            putStringSet(seenKey(seriesId), prefs.getStringSet(seenKey(seriesId), null).orEmpty() + old.ids())
            putStringSet(codesKey(seriesId), prefs.getStringSet(codesKey(seriesId), null).orEmpty() + old.codes())
            if (first != null) putString(firstNewKey(seriesId), "${first.season}|${first.episodeNum}") else remove(firstNewKey(seriesId))
            putLong(checkedKey(seriesId), now)
        }.apply()
        reload()
    }

    /**
     * Die erste Folge, die seit dem letzten Öffnen der Serie dazugekommen ist, unter den Nummern dieser
     * Fassung. null = nichts Neues.
     */
    fun firstNewEpisode(seriesId: Int, detail: SeriesDetail): SeriesEpisodeInfo? = unseen(seriesId, detail)?.firstEpisode()

    /** "Hinweis entfernen" auf der Startseite: alles Vorhandene gilt als gesehen, ohne die Serie zu öffnen. */
    fun dismiss(seriesId: Int) {
        prefs.edit().apply { (otherVersions(seriesId) + seriesId).forEach { markSeen(it) } }.apply()
        reload()
    }

    /**
     * Die Serie wurde geöffnet: liefert die Folgen, die seit dem letzten Öffnen dazugekommen sind
     * (für die "NEU"-Marke), und merkt sich alle als gesehen. [versions]: IDs aller Fassungen der Serie.
     */
    fun openSeries(seriesId: Int, detail: SeriesDetail, versions: List<Int>): Set<String> {
        val episodes = detail.episodes()
        if (episodes.isEmpty()) return emptySet()
        linkVersions(seriesId, versions)
        val fresh = unseen(seriesId, detail).orEmpty().ids()
        val codes = episodes.codes()
        prefs.edit().apply {
            putStringSet(seenKey(seriesId), episodes.ids())
            putStringSet(knownKey(seriesId), episodes.ids())
            putStringSet(codesKey(seriesId), codes)
            remove(firstNewKey(seriesId))
            // Der Hinweis einer anderen Fassung hat sich erledigt - außer diese hier hat die neue Folge noch gar nicht.
            for (other in otherVersions(seriesId)) {
                val first = prefs.getString(firstNewKey(other), null)
                if (first == null || first in codes) markSeen(other)
            }
        }.apply()
        reload()
        return fresh
    }

    /** Auf diesem Gerät läuft die Serie ab jetzt in dieser Fassung. */
    fun chooseVersion(seriesId: Int) = prefs.edit().putLong(chosenKey(seriesId), System.currentTimeMillis()).apply()

    /** Die Fassung, die hier zuletzt gewählt wurde oder lief - null, wenn noch keine oder sie verschwunden ist. */
    fun chosenVersion(versions: List<SeriesEntity>): SeriesEntity? =
        versions.filter { prefs.contains(chosenKey(it.seriesId)) }.maxByOrNull { prefs.getLong(chosenKey(it.seriesId), 0L) }

    /** Gehört die Folge zu dieser Fassung? Nur bekannt, wenn die Serie hier schon einmal offen war. */
    fun knowsEpisode(seriesId: Int, episodeId: String): Boolean = prefs.getStringSet(knownKey(seriesId), null)?.contains(episodeId) == true

    /** Der Anbieter auf [slot] ist entfernt: alles zu seinen Serien vergessen. */
    fun forget(slot: Int) {
        val keys = prefs.all.keys.filter { key ->
            key.substringAfterLast('_').toIntOrNull()?.let { ProviderIds.slotOf(it) == slot } == true
        }
        prefs.edit().apply { keys.forEach(::remove) }.apply()
        reload()
    }

    /** Folgen, die es beim letzten Öffnen der Serie noch in keiner Fassung gab; null = hier nie geöffnet. */
    private fun unseen(seriesId: Int, detail: SeriesDetail): List<SeriesEpisodeInfo>? {
        val ids = prefs.getStringSet(seenKey(seriesId), null)
        val codes = (otherVersions(seriesId) + seriesId).flatMapTo(HashSet()) { prefs.getStringSet(codesKey(it), null).orEmpty() }
        if (ids == null && codes.isEmpty()) return null
        return detail.episodes().filter { it.episodeId !in ids.orEmpty() && it.code !in codes }
    }

    private fun SharedPreferences.Editor.markSeen(seriesId: Int) {
        val known = prefs.getStringSet(knownKey(seriesId), null) ?: return
        putStringSet(seenKey(seriesId), known)
        prefs.getString(firstNewKey(seriesId), null)?.let { putStringSet(codesKey(seriesId), prefs.getStringSet(codesKey(seriesId), null).orEmpty() + it) }
        remove(firstNewKey(seriesId))
    }

    private fun linkVersions(seriesId: Int, versions: List<Int>) {
        val all = (versions + seriesId).distinct()
        prefs.edit().apply {
            if (all.size > 1) all.forEach { putString(versionsKey(it), all.joinToString(",")) } else remove(versionsKey(seriesId))
        }.apply()
    }

    private fun otherVersions(seriesId: Int): List<Int> =
        prefs.getString(versionsKey(seriesId), null)?.split(',')?.mapNotNull { it.toIntOrNull() }.orEmpty() - seriesId

    /** Was für eine Fassung gilt, gilt für die Serie - die Kacheln in den Listen zeigen eine beliebige davon. */
    private fun <V> Map<Int, V>.forAllVersions(): Map<Int, V> {
        val result = HashMap(this)
        for ((id, value) in this) otherVersions(id).forEach { result.getOrPut(it) { value } }
        return result
    }

    private fun reload() {
        _newCounts.value = loadNewCounts().forAllVersions()
        _episodeCounts.value = loadEpisodeCounts().forAllVersions()
        _firstNew.value = loadFirstNew().forAllVersions()
    }

    private fun loadNewCounts(): Map<Int, Int> =
        knownIds().mapNotNull { id ->
            val known = prefs.getStringSet(knownKey(id), null).orEmpty()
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

    private fun loadEpisodeCounts(): Map<Int, Int> =
        knownIds().associateWith { prefs.getStringSet(knownKey(it), null).orEmpty().size }.filterValues { it > 0 }

    private fun knownIds(): List<Int> = prefs.all.keys.filter { it.startsWith(KNOWN_PREFIX) }.mapNotNull { it.removePrefix(KNOWN_PREFIX).toIntOrNull() }

    private fun List<SeriesEpisodeInfo>.ids(): Set<String> = mapTo(HashSet()) { it.episodeId }
    private fun List<SeriesEpisodeInfo>.codes(): Set<String> = mapNotNullTo(HashSet()) { it.code }
    private fun List<SeriesEpisodeInfo>.firstEpisode(): SeriesEpisodeInfo? = minWithOrNull(compareBy({ it.season }, { it.episodeNum }))

    private fun knownKey(id: Int) = "$KNOWN_PREFIX$id"
    private fun seenKey(id: Int) = "seen_$id"
    private fun codesKey(id: Int) = "codes_$id"
    private fun checkedKey(id: Int) = "checked_$id"
    private fun firstNewKey(id: Int) = "firstnew_$id"
    private fun versionsKey(id: Int) = "versions_$id"
    private fun chosenKey(id: Int) = "chosen_$id"

    companion object {
        private const val KNOWN_PREFIX = "known_"
        private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

        fun label(count: Int): String = if (count == 1) "1 neue Folge" else "$count neue Folgen"

        /** Für Kacheln mit Bewertung oben rechts - dort ist für die lange Form kein Platz. */
        const val SHORT_LABEL = "NEU"
    }
}
