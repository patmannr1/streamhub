package tv.streamhub.core.tvhome

import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.repository.isNextUp

/** Ein angefangener Titel für den Startbildschirm des Fernsehers. */
data class WatchNextItem(
    val key: String,
    val title: String,
    /** Nur bei Folgen. */
    val episode: Episode?,
    /** Noch nicht angefangen: die nächste Folge nach einer gesehenen. */
    val nextUp: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val watchedAt: Long,
    /** Bilder in der Reihenfolge, in der sie versucht werden: Querformat vor Plakat. */
    val images: List<String>,
) {
    data class Episode(val season: Int, val number: Int, val title: String)
}

/**
 * Was auf den Startbildschirm des Fernsehers gehört - nach Googles Vorgaben für diese Zeile
 * (developer.android.com/training/tv/discovery/guidelines-app-developers): nur wirklich angefangene
 * Filme und Folgen, je Serie eine, keine Kurzclips, nichts ohne Bild.
 */
object WatchNextRules {
    private const val MAX_ITEMS = 10
    private const val MIN_WATCHED_MS = 2 * 60_000L
    private const val MIN_MOVIE_FRACTION = 0.03
    private const val MIN_DURATION_MS = 5 * 60_000L
    private val VIDEO_TYPES = setOf("VOD", "SERIES_EPISODE", "EMBY_VIDEO")
    private val EPISODE = Regex("""Staffel (\d+) · Folge (\d+)(?: · (.*))?""")

    /** [history]: "Weiterschauen" der App, die neuesten zuerst - zu Ende Gesehenes fehlt dort schon. */
    fun select(history: List<WatchHistoryEntity>): List<WatchNextItem> = history
        .filter { it.sourceType in VIDEO_TYPES }
        .mapNotNull(::itemOf)
        .distinctBy { if (it.episode != null) "serie:" + it.title.trim().lowercase() else it.key }
        .take(MAX_ITEMS)

    private fun itemOf(entry: WatchHistoryEntity): WatchNextItem? {
        val images = listOfNotNull(entry.backdropUrl, entry.imageUrl).filter { it.isNotBlank() }.distinct()
        if (images.isEmpty() || entry.title.isBlank()) return null
        val episode = entry.subtitle?.let(EPISODE::find)?.let { match ->
            val season = match.groupValues[1].toIntOrNull() ?: return@let null
            val number = match.groupValues[2].toIntOrNull() ?: return@let null
            WatchNextItem.Episode(season, number, match.groupValues[3])
        }
        val nextUp = entry.isNextUp()
        if (!nextUp && !isStarted(entry, isMovie = episode == null)) return null
        return WatchNextItem(
            key = entry.contentKey,
            title = entry.title,
            episode = episode,
            nextUp = nextUp,
            positionMs = entry.positionMs,
            // Die 2 ms der vorgemerkten Folge sind nur ein Merkmal, keine Länge.
            durationMs = if (nextUp) 0L else entry.durationMs,
            watchedAt = entry.updatedAt,
            images = images,
        )
    }

    private fun isStarted(entry: WatchHistoryEntity, isMovie: Boolean): Boolean =
        entry.durationMs >= MIN_DURATION_MS &&
            (entry.positionMs >= MIN_WATCHED_MS || isMovie && entry.positionMs >= entry.durationMs * MIN_MOVIE_FRACTION)
}
