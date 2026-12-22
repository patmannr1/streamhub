package tv.streamhub.core.sync

import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.livetv.FavoriteOrder
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider

/**
 * Bereich eines Anbieters in der gemeinsamen Ablage. Dort stehen die Nummern so, wie der Anbieter sie
 * vergibt - auf welchem Platz er liegt, ist Sache jedes Geräts. So verstehen sich auch Geräte, auf denen
 * dieselben Anbieter in anderer Reihenfolge eingerichtet sind, und ältere Fassungen mit nur einem.
 *
 * Was zu keinem Anbieter gehört (Medienserver, Freigabe, Lieblingsvereine, Reihenfolge der
 * Lieblingssender), liegt in jedem Bereich - ein Gerät, das nur einen der Anbieter hat, bekommt es auch.
 */
class SyncSpace(provider: TvProvider, all: List<TvProvider>) {
    val prefix = "streamhub:${provider.accountKey}"

    private val slot = provider.slot
    private val accounts = all.associate { it.slot to it.accountKey }
    private val slots = all.associate { it.accountKey to it.slot }

    fun isShared(key: String): Boolean = ProviderIds.slotOfKey(key) == null

    /** Schlüssel in der Ablage; null = gehört nicht in diesen Bereich. */
    fun remoteKey(local: String): String? = when (ProviderIds.slotOfKey(local)) {
        null -> local
        slot -> ProviderIds.moveKey(local, ProviderIds.FIRST_SLOT)
        else -> null
    }

    /** Schlüssel auf diesem Gerät; null = hier nicht darstellbar. */
    fun localKey(remote: String): String? = if (isShared(remote)) remote else ProviderIds.moveKey(remote, slot)

    fun remoteId(local: Int): Int? = if (ProviderIds.slotOf(local) == slot) ProviderIds.originalOf(local) else null

    fun localId(remote: Int): Int? = ProviderIds.id(slot, remote)

    /** Sendergruppe (gewählte Qualität) in der Ablage bzw. auf diesem Gerät. */
    fun remoteText(local: String): String? = if (ProviderIds.slotOf(local) == slot) ProviderIds.originalOf(local) else null

    fun localText(remote: String): String = ProviderIds.text(slot, remote)

    /**
     * Die Reihenfolge der Lieblingssender mischt alle Anbieter: Nummern dieses Bereichs stehen blank da,
     * die der anderen mit dem Konto davor ("a1b2c3d4e5f6:123").
     */
    fun remoteLabel(key: String, label: String): String {
        if (key != ListPrefEntity.FAVORITE_ORDER_KEY) return label
        return FavoriteOrder.translate(label) { entry ->
            val id = entry.toIntOrNull() ?: return@translate entry
            val owner = ProviderIds.slotOf(id)
            val original = ProviderIds.originalOf(id)
            if (owner == slot) "$original" else accounts[owner]?.let { "$it:$original" }
        }
    }

    /** Sender von Konten, die es hier nicht gibt, bleiben so stehen - vielleicht kommt das Konto noch dazu. */
    fun localLabel(key: String, label: String): String {
        if (key != ListPrefEntity.FAVORITE_ORDER_KEY) return label
        return FavoriteOrder.translate(label) { entry ->
            val account = entry.substringBefore(':', "")
            val id = entry.substringAfter(':').toIntOrNull() ?: return@translate null
            when {
                account.isEmpty() -> localId(id)?.toString()
                else -> slots[account]?.let { ProviderIds.id(it, id)?.toString() } ?: entry
            }
        }
    }
}
