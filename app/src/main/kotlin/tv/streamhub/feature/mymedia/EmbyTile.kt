package tv.streamhub.feature.mymedia

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tv.streamhub.core.designsystem.MediaTile
import tv.streamhub.core.designsystem.MediaTileVariant
import tv.streamhub.core.repository.EmbyItem
import tv.streamhub.core.repository.formatClipLength
import tv.streamhub.core.repository.watchedFraction

/** Wiederverwendet in EmbyBrowser (Meine Medien) und EmbySeriesDetailScreen (Staffel-/Episoden-Grid). */
@Composable
internal fun EmbyTile(
    item: EmbyItem,
    imageUrl: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // ParentIndexNumber/IndexNumber bedeuten je nach Emby-Typ etwas anderes: bei Episode
    // sind es Staffel/Episode, bei Audio dagegen Disc/Tracknummer - das Staffel/Folge-Format
    // passt nur auf Serienepisoden, sonst reicht der reine Name.
    val isEpisode = item.type == "Episode" && item.seasonNumber != null && item.episodeNumber != null
    MediaTile(
        title = item.name,
        subtitle = if (isEpisode) "Staffel ${item.seasonNumber} · Folge ${item.episodeNumber}" else null,
        imageUrl = imageUrl,
        onClick = onClick,
        onLongClick = onLongClick,
        onFocused = onFocused,
        modifier = modifier.fillMaxWidth(),
        variant = embyTileVariant(item.type),
        // Embys eigener Stand - stimmt deshalb auch, wenn in Kodi oder der Emby-App geschaut wurde.
        progress = item.watchedFraction(),
        // Heimvideos sehen sonst aus wie Fotos (Standbild, Datumsname) - ▶ und Länge machen sie erkennbar.
        badge = when {
            item.type == "Video" -> buildString {
                append("▶")
                if (item.runtimeMs > 0) append(" ").append(formatClipLength(item.runtimeMs))
                if (item.played) append(" · ✓")
            }
            item.played -> "✓ Gesehen"
            else -> null
        },
    )
}

/** Emby-Bilder haben je nach Typ ein anderes Format: Episoden-Standbilder und Fotos quer, Musik quadratisch, sonst Poster. */
internal fun embyTileVariant(type: String?): MediaTileVariant = when (type) {
    "Episode", "Photo", "Video" -> MediaTileVariant.Landscape
    "MusicAlbum", "Audio", "MusicArtist" -> MediaTileVariant.Square
    else -> MediaTileVariant.Poster
}
