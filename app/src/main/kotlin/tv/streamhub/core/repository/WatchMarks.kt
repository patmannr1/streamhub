package tv.streamhub.core.repository

import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.database.VodItemEntity

/** Was im Menü auf langes OK als (un)gesehen markiert wird. */
sealed interface WatchMark {
    data class Vod(val streamId: Int) : WatchMark
    data class Series(val seriesId: Int) : WatchMark
    data class Emby(val itemId: String) : WatchMark

    /** Ein Eintrag aus "Weiterschauen"/"Zuletzt angesehen". */
    data class Entry(val contentKey: String) : WatchMark
}

/**
 * Von Hand als gesehen/ungesehen markieren. Filme und Folgen des Anbieters über den Verlauf (der
 * wird abgeglichen - die Haken stimmen dann auf beiden Geräten), Emby über den Server (dann stimmt es
 * auch in Kodi und der Emby-App).
 */
class WatchMarks(
    private val xtream: XtreamRepository,
    private val emby: EmbyRepository,
    private val history: WatchHistoryRepository,
    private val seriesUpdates: SeriesUpdates,
) {
    /** false = hat nicht geklappt (Titel nicht mehr im Katalog, Emby nicht erreichbar). */
    suspend fun apply(mark: WatchMark, watched: Boolean): Boolean = when (mark) {
        is WatchMark.Vod -> xtream.vodItem(mark.streamId)?.let { vod(it, watched) } ?: false
        is WatchMark.Series -> xtream.seriesById(mark.seriesId)?.let { series(it, watched) } ?: false
        is WatchMark.Emby -> embyItem(mark.itemId, watched)
        is WatchMark.Entry -> entry(mark.contentKey, watched)
    }

    suspend fun vod(item: VodItemEntity, watched: Boolean): Boolean {
        val url = xtream.buildVodStreamUrl(item.streamId, item.containerExtension) ?: return false
        history.setWatched(
            listOf(WatchTarget(vodWatchKey(item.streamId), "VOD", item.name, item.streamIcon, url)),
            watched,
        )
        return true
    }

    /** Die ganze Serie: alle Folgen, die der Anbieter gerade führt. */
    suspend fun series(series: SeriesEntity, watched: Boolean): Boolean {
        val detail = xtream.fetchSeriesDetail(series.seriesId) ?: return false
        // Folgen merken - erst dann kennt die Serienkachel ihren Anteil.
        seriesUpdates.openSeries(series.seriesId, detail, xtream.seriesVersions(series).items.map { it.seriesId })
        return episodes(series, detail.episodes(), watched)
    }

    suspend fun episodes(series: SeriesEntity, episodes: List<SeriesEpisodeInfo>, watched: Boolean): Boolean {
        val targets = episodes.mapNotNull { episode ->
            val url = xtream.buildEpisodeStreamUrl(episode.episodeId, episode.containerExtension) ?: return@mapNotNull null
            WatchTarget(
                contentKey = episodeWatchKey(episode.episodeId),
                sourceType = "SERIES_EPISODE",
                title = series.name,
                imageUrl = series.cover,
                resumeStreamUrl = url,
                // Staffel/Folge im selben Format wie der Player - danach ordnet episodeTitleKey zu.
                subtitle = "Staffel ${episode.season} · Folge ${episode.episodeNum} · ${episode.title}",
            )
        }
        history.setWatched(targets, watched)
        return targets.isNotEmpty()
    }

    suspend fun embyItem(itemId: String, watched: Boolean): Boolean {
        val ok = emby.setPlayed(itemId, watched)
        // Steht der Titel im eigenen Verlauf ("Weiterschauen"), dort mitziehen.
        if (ok) {
            history.updateExisting(listOf("emby_video_$itemId", "emby_audio_$itemId"), watched)
        }
        return ok
    }

    private suspend fun entry(contentKey: String, watched: Boolean): Boolean {
        val embyId = contentKey.removePrefix("emby_video_").takeIf { it != contentKey }
            ?: contentKey.removePrefix("emby_audio_").takeIf { it != contentKey }
        if (embyId != null) return embyItem(embyId, watched)
        val entry = history.entry(contentKey) ?: return false
        history.setWatched(
            listOf(
                WatchTarget(
                    contentKey = entry.contentKey,
                    sourceType = entry.sourceType,
                    title = entry.title,
                    imageUrl = entry.imageUrl,
                    resumeStreamUrl = entry.resumeStreamUrl,
                    backdropUrl = entry.backdropUrl,
                    subtitle = entry.subtitle,
                ),
            ),
            watched,
        )
        return true
    }
}
