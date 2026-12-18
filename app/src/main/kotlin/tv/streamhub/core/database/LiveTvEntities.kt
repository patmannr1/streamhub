package tv.streamhub.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "live_categories")
data class LiveCategoryEntity(
    @PrimaryKey val categoryId: String,
    val categoryName: String,
)

// Indizes seit DB v14 (Migration in AppDatabase): Kategorie öffnen und Programm-Zuordnung ohne
// Durchsuchen der ganzen Tabelle - Anbieterlisten haben schnell zehntausende Sender.
@Entity(
    tableName = "live_channels",
    indices = [Index("categoryId"), Index("epgChannelId")],
)
data class LiveChannelEntity(
    @PrimaryKey val streamId: Int,
    val name: String,
    val categoryId: String,
    val streamIcon: String?,
    val num: Int?,
    /** Catch-up: Der Anbieter hält für diesen Sender ein Archiv vor (Panel-Feld `tv_archive`). */
    val hasArchive: Boolean = false,
    /** Wie viele Tage zurück; 0 = Archiv vorhanden, aber das Panel nennt keine Dauer. */
    val archiveDays: Int = 0,
    /** Verbindet den Sender mit dem vorgeladenen Programm (epg_programs). */
    val epgChannelId: String? = null,
    /** Nur bei Sendern aus einer M3U-Liste: die Adresse aus der Liste (Xtream baut sie selbst). */
    val streamUrl: String? = null,
)

/** Sender-Nummer → Adresse aus der M3U-Liste (siehe [LiveChannelEntity.streamUrl]). */
data class ChannelStreamUrl(val streamId: Int, val streamUrl: String)
