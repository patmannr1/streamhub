package tv.streamhub.core.database

import androidx.room.Entity

/**
 * Merkt sich, dass etwas GELÖSCHT wurde - ohne das käme ein entfernter Favorit beim nächsten
 * Abgleich vom anderen Gerät zurück ("da ist er ja noch, der fehlt dir wohl"). Ein Grabstein
 * gewinnt gegen einen älteren Eintrag und verliert gegen ein neueres Hinzufügen.
 *
 * [kind] trennt die Bereiche (aktuell nur "favorite"), [key] ist der Schlüssel darin.
 */
@Entity(tableName = "sync_tombstones", primaryKeys = ["kind", "key"])
data class SyncTombstoneEntity(
    val kind: String,
    val key: String,
    val deletedAt: Long,
) {
    companion object {
        const val KIND_FAVORITE = "favorite"
        const val KIND_HISTORY = "history"
        const val KIND_MEDIA_FAVORITE = "media_favorite"
    }
}
