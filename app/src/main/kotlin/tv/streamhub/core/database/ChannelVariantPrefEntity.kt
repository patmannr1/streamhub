package tv.streamhub.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Vom Nutzer im Player gewählte Qualitätsvariante eines Senders - schlägt die automatische
 * "beste Qualität"-Rangfolge. [groupKey] ist der kleingeschriebene Sendername ohne Qualitätszusatz
 * (siehe ChannelGrouping), bewusst nicht die streamId: die bezeichnet ja gerade nur EINE Variante.
 */
@Entity(tableName = "channel_variant_prefs")
data class ChannelVariantPrefEntity(
    @PrimaryKey val groupKey: String,
    val streamId: Int,
    /** Wann zuletzt gewählt - entscheidet beim Geräteabgleich, welche Wahl gewinnt. */
    val updatedAt: Long = 0L,
)
