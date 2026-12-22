package tv.streamhub.core.backup

import kotlinx.serialization.Serializable
import tv.streamhub.core.database.FavoriteChannelEntity
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.database.MediaFavoriteEntity
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.livetv.FavoriteOrder
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.security.EmbyCredentials
import tv.streamhub.core.security.ShareCredentials
import tv.streamhub.core.security.XtreamCredentials
import tv.streamhub.core.share.ShareAddress

/**
 * Inhalt einer Sicherung. Neue Felder immer mit Vorgabewert - ältere Sicherungen haben sie nicht.
 * Bewusst nicht dabei: was nur zu diesem Gerät gehört (Raum, Tonausgabe, Bildwiederholrate …).
 */
@Serializable
data class BackupData(
    val createdAt: Long,
    val version: String = "",
    /** Der erste Fernsehanbieter (Platz 0, siehe ProviderIds). */
    val provider: XtreamCredentials? = null,
    val providerName: String? = null,
    val moreProviders: List<BackupProvider> = emptyList(),
    val mediaServer: EmbyCredentials? = null,
    /** Anmeldung des alten Geräts am Medienserver - nur für den Fall, dass er beim Einspielen nicht antwortet. */
    val mediaServerToken: String? = null,
    val share: ShareCredentials? = null,
    val homeServer: String = "",
    /** Siehe AppSettingsStore.export. */
    val settings: Map<String, String> = emptyMap(),
    /** Lieblingssender, die ältesten zuerst. */
    val favorites: List<Int> = emptyList(),
    /** Gewählte Qualität je Sender. */
    val variants: Map<String, Int> = emptyMap(),
    val listPrefs: List<BackupListPref> = emptyList(),
    val mediaFavorites: List<BackupMediaFavorite> = emptyList(),
    val history: List<BackupHistory> = emptyList(),
) {
    /** Alle Fernsehanbieter mit den Plätzen, die sie auf dem gesicherten Gerät hatten. */
    fun providers(): List<TvProvider> =
        listOfNotNull(provider?.let { TvProvider(ProviderIds.FIRST_SLOT, it, providerName) }) +
            moreProviders.filter { it.slot in ProviderIds.SLOTS && it.slot != ProviderIds.FIRST_SLOT }
                .distinctBy { it.slot }
                .map { TvProvider(it.slot, it.credentials, it.name) }
}

@Serializable
data class BackupProvider(val slot: Int, val name: String? = null, val credentials: XtreamCredentials)

@Serializable
data class BackupListPref(val key: String, val hidden: Boolean = false, val pinned: Boolean = false, val label: String = "")

@Serializable
data class BackupMediaFavorite(
    val key: String,
    val kind: String,
    val refId: String,
    val title: String,
    val imageUrl: String? = null,
    val embyType: String? = null,
)

@Serializable
data class BackupHistory(
    val key: String,
    val type: String,
    val title: String,
    val position: Long,
    val duration: Long,
    val updatedAt: Long,
    val url: String,
    val image: String? = null,
    val backdrop: String? = null,
    val subtitle: String? = null,
)

/**
 * Zugangsdaten in Wiedergabe-Adressen gegen Platzhalter tauschen und auf dem anderen Gerät dessen
 * eigene einsetzen. Verglichen werden ganze Abschnitte der Adresse: ein kurzer Benutzername soll nicht
 * mitten im Servernamen ersetzt werden.
 */
class UrlSecrets(private val username: String?, private val password: String?, private val token: String?) {
    fun hide(url: String): String = url.replace(PART) { part ->
        when (part.value) {
            password -> PASSWORD
            username -> USER
            token -> TOKEN
            else -> part.value
        }
    }

    /** Was dieses Gerät nicht hat, bleibt als Platzhalter stehen - dann füllt es der nächste [fill]. */
    fun fill(url: String): String = url.replace(PART) { part ->
        when (part.value) {
            PASSWORD -> password ?: part.value
            USER -> username ?: part.value
            TOKEN -> token ?: part.value
            else -> part.value
        }
    }

    private companion object {
        val PART = Regex("[^/?&=]+")
        const val PASSWORD = "{P}"
        const val USER = "{U}"
        const val TOKEN = "{K}"
    }
}

/**
 * Die Fernsehanbieter einer Sicherung und die hiesigen. Favoriten und Verlauf bestehen aus Nummern des
 * jeweiligen Anbieters, und in denen steckt sein Platz auf dem gesicherten Gerät - hier liegt er
 * vielleicht auf einem anderen, oder es gibt ihn gar nicht.
 */
object BackupSlots {
    /**
     * Platz in der Sicherung → Platz hier. Zuerst dasselbe Konto, sonst derselbe Server (neuer Zugang beim
     * selben Anbieter: die Nummern gelten weiter). Ist hier noch gar kein Anbieter eingerichtet, bleiben
     * die Plätze, wie sie waren.
     */
    fun match(saved: List<TvProvider>, here: List<TvProvider>): Map<Int, Int> {
        if (here.isEmpty()) return saved.associate { it.slot to it.slot }
        val result = HashMap<Int, Int>()
        fun pair(same: (TvProvider, TvProvider) -> Boolean) {
            for (provider in saved) {
                if (provider.slot in result) continue
                here.firstOrNull { it.slot !in result.values && same(provider, it) }?.let { result[provider.slot] = it.slot }
            }
        }
        pair { a, b -> TvProvider.sameAccount(a.credentials, b.credentials) }
        pair { a, b -> serverOf(a.credentials.serverUrl) == serverOf(b.credentials.serverUrl) }
        return result
    }

    /** [data] auf die hiesigen Plätze umgeschrieben. Was zu einem Anbieter gehört, den es hier nicht gibt, fällt weg. */
    fun move(data: BackupData, slots: Map<Int, Int>): BackupData {
        fun id(old: Int): Int? = slots[ProviderIds.slotOf(old)]?.let { ProviderIds.id(it, ProviderIds.originalOf(old)) }
        fun text(old: String): String? = slots[ProviderIds.slotOf(old)]?.let { ProviderIds.text(it, ProviderIds.originalOf(old)) }
        fun key(old: String): String? {
            val slot = ProviderIds.slotOfKey(old) ?: return old
            return slots[slot]?.let { ProviderIds.moveKey(old, it) }
        }
        return data.copy(
            favorites = data.favorites.mapNotNull(::id),
            variants = data.variants.entries.mapNotNull { (group, streamId) -> text(group)?.let { g -> id(streamId)?.let { g to it } } }.toMap(),
            listPrefs = data.listPrefs.mapNotNull { pref ->
                if (pref.key == ListPrefEntity.FAVORITE_ORDER_KEY) {
                    val order = FavoriteOrder.translate(pref.label) { entry -> entry.toIntOrNull()?.let(::id)?.toString() }
                    pref.copy(label = order).takeIf { order.isNotEmpty() }
                } else {
                    key(pref.key)?.let { pref.copy(key = it) }
                }
            },
            mediaFavorites = data.mediaFavorites.mapNotNull { favorite ->
                val moved = key(favorite.key) ?: return@mapNotNull null
                if (moved == favorite.key) favorite else favorite.copy(key = moved, refId = moved.substringAfter(':'))
            },
            history = data.history.mapNotNull { entry -> key(entry.key)?.let { entry.copy(key = it) } },
        )
    }

    internal fun serverOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').lowercase()
}

/**
 * Welche Teile einer Sicherung hier Sinn haben: die Nummern eines anderen Medienservers oder einer anderen
 * Freigabe stünden hier für etwas ganz anderes. Für Fernsehanbieter siehe [BackupSlots].
 */
data class BackupScope(val mediaServer: Boolean, val share: Boolean) {
    fun covers(entry: BackupHistory): Boolean = when {
        entry.type.startsWith("EMBY_") -> mediaServer
        entry.type.startsWith("SHARE_") -> share
        else -> true
    }

    fun covers(favorite: BackupMediaFavorite): Boolean = favorite.kind != MediaFavoriteEntity.KIND_EMBY || mediaServer

    companion object {
        /** [mediaServer] und [share] sind die Quellen, die hier NACH dem Einspielen gelten; null = keine, dann schadet nichts. */
        fun of(data: BackupData, mediaServer: EmbyCredentials?, share: ShareCredentials?) = BackupScope(
            mediaServer = matches(data.mediaServer?.serverUrl, mediaServer?.serverUrl, BackupSlots::serverOf),
            share = matches(data.share?.address, share?.address) { address ->
                ShareAddress.parse(address)?.let { "${it.host}/${it.share}".lowercase() } ?: address
            },
        )

        private fun matches(saved: String?, here: String?, normalize: (String) -> String): Boolean =
            saved == null || here == null || normalize(saved) == normalize(here)
    }
}

/** Was beim Einspielen geschrieben wird - reine Rechnung, ohne Datenbank. */
object BackupMerge {
    /**
     * Fehlende Lieblingssender kommen zurück, vorhandene bleiben. Mit dem Zeitstempel von jetzt: sonst
     * nähme der Geräteabgleich einen, der inzwischen irgendwo entfernt wurde, gleich wieder weg.
     */
    fun favorites(saved: List<Int>, here: Set<Int>, now: Long): List<FavoriteChannelEntity> {
        val missing = saved.distinct().filter { it !in here }
        return missing.mapIndexed { index, streamId -> FavoriteChannelEntity(streamId, addedAt = now - (missing.size - 1 - index)) }
    }

    /** [secrets]: Zugangsdaten passend zum Schlüssel des Eintrags. */
    fun mediaFavorites(
        saved: List<BackupMediaFavorite>,
        here: Set<String>,
        secrets: (String) -> UrlSecrets,
        now: Long,
    ): List<MediaFavoriteEntity> {
        val missing = saved.distinctBy { it.key }.filter { it.key !in here }
        return missing.mapIndexed { index, it ->
            MediaFavoriteEntity(
                key = it.key,
                kind = it.kind,
                refId = it.refId,
                title = it.title,
                imageUrl = it.imageUrl?.let(secrets(it.key)::fill),
                embyType = it.embyType,
                addedAt = now - (missing.size - 1 - index),
            )
        }
    }

    /** Reihenfolge, Ausgeblendetes, Lieblingsvereine: hier gilt die Sicherung - deshalb spielt man sie ein. */
    fun listPrefs(saved: List<BackupListPref>, here: Map<String, ListPrefEntity>, now: Long): List<ListPrefEntity> =
        saved.map { ListPrefEntity(it.key, it.hidden, it.pinned, it.label, now) }
            .filter { new -> here[new.key]?.copy(updatedAt = now) != new }

    /**
     * Beim Verlauf gewinnt der jüngere Stand: wer seit der Sicherung weitergeschaut hat, behält das.
     * [removed]: hier aus dem Verlauf entfernt (Schlüssel → Zeitpunkt).
     */
    fun history(
        saved: List<BackupHistory>,
        here: Map<String, WatchHistoryEntity>,
        removed: Map<String, Long>,
        secrets: (String) -> UrlSecrets,
    ): List<WatchHistoryEntity> = saved
        .filter { it.updatedAt > maxOf(here[it.key]?.updatedAt ?: 0L, removed[it.key] ?: 0L) }
        .map {
            WatchHistoryEntity(
                contentKey = it.key,
                sourceType = it.type,
                title = it.title,
                imageUrl = it.image?.let(secrets(it.key)::fill),
                positionMs = it.position,
                durationMs = it.duration,
                updatedAt = it.updatedAt,
                resumeStreamUrl = secrets(it.key).fill(it.url),
                backdropUrl = it.backdrop?.let(secrets(it.key)::fill),
                subtitle = it.subtitle,
            )
        }
}
