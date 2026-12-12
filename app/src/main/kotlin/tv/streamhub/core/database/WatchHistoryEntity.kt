package tv.streamhub.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Ein Eintrag pro Inhalt (Live-Kanal, VOD, Episode, Emby-Video/-Audio), der je abgespielt/geöffnet
 * wurde - dient sowohl "Weiterschauen" (positionMs>0) als auch "Zuletzt angesehen" (alle Einträge)
 * und "Jetzt im TV" (neueste Einträge mit sourceType=LIVE_CHANNEL) auf dem Startbildschirm.
 *
 * Seit Version 4: [backdropUrl] (Querformat für den Hero - [imageUrl] ist meist das Hochkant-Poster)
 * und [subtitle] ("Staffel 1 · Folge 3 · Titel"). Beide nullable, per ALTER TABLE nachgezogen.
 */
@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val contentKey: String,
    val sourceType: String,
    val title: String,
    val imageUrl: String?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val resumeStreamUrl: String,
    val backdropUrl: String? = null,
    val subtitle: String? = null,
)

/** Nur der Stand eines Eintrags - für Gesehen-Haken und Fortschrittsbalken (WatchHistoryDao.observeProgress). */
data class WatchProgressRow(
    val contentKey: String,
    val title: String,
    val subtitle: String?,
    val positionMs: Long,
    val durationMs: Long,
)
