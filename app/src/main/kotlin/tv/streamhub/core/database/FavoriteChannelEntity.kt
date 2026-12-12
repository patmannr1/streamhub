package tv.streamhub.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Bewusst eine eigene Tabelle statt eines Flags an live_channels: der Katalog-Sync leert und
 * befüllt live_channels komplett neu (replaceCatalog) - ein Flag dort wäre nach jedem Sync weg.
 * [addedAt] bestimmt die Reihenfolge in der Favoritenliste (zuerst Hinzugefügtes zuerst).
 */
@Entity(tableName = "favorite_channels")
data class FavoriteChannelEntity(
    @PrimaryKey val streamId: Int,
    val addedAt: Long,
)
