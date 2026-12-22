package tv.streamhub.core.security

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider

private val Context.credentialsDataStore by preferencesDataStore(name = "streamhub_credentials")

@Serializable
data class XtreamCredentials(
    val serverUrl: String,
    val username: String,
    val password: String,
    /**
     * Statt Xtream-Zugang eine M3U-Wiedergabeliste: dann steht hier ihre Adresse (und in
     * [serverUrl] dieselbe, damit der Geräteabgleich einen Schlüssel hat). Nur Live TV.
     */
    val playlistUrl: String? = null,
    /** Programm (XMLTV) zur M3U-Liste; null = was die Liste selbst nennt, sonst keins. */
    val epgUrl: String? = null,
) {
    val isPlaylist: Boolean get() = playlistUrl != null
}

@Serializable
data class EmbyCredentials(
    val serverUrl: String,
    val username: String,
    val password: String,
)

/** Netzwerkfreigabe (SMB): `nas/filme` o. ä.; Benutzer leer = Gastzugang. */
@Serializable
data class ShareCredentials(
    val address: String,
    val username: String,
    val password: String,
)

/** Ablage der weiteren Fernsehanbieter; der erste liegt wie eh und je unter seinem eigenen Schlüssel. */
@Serializable
internal data class StoredProviders(
    /** Selbst vergebener Name des ersten Anbieters. */
    val firstName: String? = null,
    val others: List<StoredProvider> = emptyList(),
)

@Serializable
internal data class StoredProvider(val slot: Int, val name: String? = null, val credentials: XtreamCredentials)

data class ConfiguredSources(
    /** Live TV: Xtream-Anbieter oder M3U-Liste. */
    val iptv: Boolean,
    val mediaServer: Boolean,
    /** Filme und Serien des Anbieters - gibt es nur mit Xtream-Zugang, nicht mit einer M3U-Liste. */
    val catalog: Boolean = iptv,
    /** Netzwerkfreigabe (PC/NAS) mit Filmen, Serien, Musik. */
    val share: Boolean = false,
) {
    val any: Boolean get() = iptv || mediaServer || share
}

/**
 * Persistiert die Xtream- und Emby-Zugangsdaten verschlüsselt (via [SecretsCrypto]) in
 * Jetpack DataStore.
 */
class CredentialsStore(private val context: Context) {

    private val xtreamKey = stringPreferencesKey("xtream_credentials_encrypted")
    private val moreProvidersKey = stringPreferencesKey("xtream_more_encrypted")
    private val embyKey = stringPreferencesKey("emby_credentials_encrypted")
    private val shareKey = stringPreferencesKey("share_credentials_encrypted")

    val shareCredentials: Flow<ShareCredentials?> = context.credentialsDataStore.data.map { prefs ->
        prefs[shareKey]?.let { encrypted ->
            runCatching { Json.decodeFromString<ShareCredentials>(SecretsCrypto.decrypt(encrypted)) }.getOrNull()
        }
    }

    suspend fun saveShareCredentials(credentials: ShareCredentials) {
        val encrypted = SecretsCrypto.encrypt(Json.encodeToString(credentials))
        context.credentialsDataStore.edit { it[shareKey] = encrypted }
    }

    private val lenientJson = Json { ignoreUnknownKeys = true }

    private fun firstProvider(prefs: Preferences): XtreamCredentials? = prefs[xtreamKey]?.let { encrypted ->
        runCatching { lenientJson.decodeFromString<XtreamCredentials>(SecretsCrypto.decrypt(encrypted)) }.getOrNull()
    }

    private fun moreProviders(prefs: Preferences): StoredProviders = prefs[moreProvidersKey]?.let { encrypted ->
        runCatching { lenientJson.decodeFromString<StoredProviders>(SecretsCrypto.decrypt(encrypted)) }.getOrNull()
    } ?: StoredProviders()

    private fun providers(prefs: Preferences): List<TvProvider> {
        val more = moreProviders(prefs)
        val first = firstProvider(prefs)?.let { TvProvider(ProviderIds.FIRST_SLOT, it, more.firstName) }
        val others = more.others.filter { it.slot in ProviderIds.SLOTS && it.slot != ProviderIds.FIRST_SLOT }
            .distinctBy { it.slot }
            .map { TvProvider(it.slot, it.credentials, it.name) }
        return listOfNotNull(first) + others
    }

    /** Alle Fernsehanbieter, in der Reihenfolge, in der sie dazugekommen sind. */
    val providers: Flow<List<TvProvider>> = context.credentialsDataStore.data.map(::providers).distinctUntilChanged()

    /** Der Platz, auf den [saveProvider] dieses Konto legen würde; null = alle belegt. */
    suspend fun slotFor(credentials: XtreamCredentials): Int? = slotFor(credentials, providers.first())

    private fun slotFor(credentials: XtreamCredentials, current: List<TvProvider>): Int? =
        current.firstOrNull { TvProvider.sameAccount(it.credentials, credentials) }?.slot
            ?: TvProvider.slotFor(credentials, current.mapTo(HashSet()) { it.slot })

    /**
     * Anbieter speichern. Ein schon eingerichtetes Konto behält seinen Platz (und damit Favoriten und
     * Verlauf) und bekommt nur die neuen Angaben, ein neues den nächsten freien.
     * [slot]: diesen Platz überschreiben ("Zugang ändern").
     * @return der gespeicherte Anbieter; null, wenn alle Plätze belegt sind
     */
    suspend fun saveProvider(credentials: XtreamCredentials, slot: Int? = null): TvProvider? {
        var saved: TvProvider? = null
        context.credentialsDataStore.edit { prefs ->
            val current = providers(prefs)
            val target = slot ?: slotFor(credentials, current) ?: return@edit
            val provider = TvProvider(target, credentials, current.firstOrNull { it.slot == target }?.name)
            write(prefs, if (current.any { it.slot == target }) current.map { if (it.slot == target) provider else it } else current + provider)
            saved = provider
        }
        return saved
    }

    /** Den ganzen Bestand auf einmal schreiben (Sicherung einspielen). */
    suspend fun saveProviders(providers: List<TvProvider>) {
        context.credentialsDataStore.edit { write(it, providers) }
    }

    suspend fun renameProvider(slot: Int, name: String) {
        context.credentialsDataStore.edit { prefs ->
            write(prefs, providers(prefs).map { if (it.slot == slot) it.copy(name = name.trim().ifEmpty { null }) else it })
        }
    }

    suspend fun removeProvider(slot: Int) {
        context.credentialsDataStore.edit { prefs ->
            if (slot == ProviderIds.FIRST_SLOT) prefs.remove(xtreamKey)
            write(prefs, providers(prefs).filterNot { it.slot == slot })
        }
    }

    /** Schreibt nur, was sich geändert hat - und lässt stehen, was sich gerade nicht lesen lässt. */
    private fun write(prefs: MutablePreferences, providers: List<TvProvider>) {
        val first = providers.firstOrNull { it.slot == ProviderIds.FIRST_SLOT }
        if (first != null && first.credentials != firstProvider(prefs)) {
            prefs[xtreamKey] = SecretsCrypto.encrypt(Json.encodeToString(first.credentials))
        }
        val more = StoredProviders(
            firstName = first?.name,
            others = providers.filterNot { it.slot == ProviderIds.FIRST_SLOT }.map { StoredProvider(it.slot, it.name, it.credentials) },
        )
        if (more != moreProviders(prefs)) prefs[moreProvidersKey] = SecretsCrypto.encrypt(Json.encodeToString(more))
    }

    val embyCredentials: Flow<EmbyCredentials?> = context.credentialsDataStore.data.map { prefs ->
        prefs[embyKey]?.let { encrypted ->
            runCatching {
                Json.decodeFromString<EmbyCredentials>(SecretsCrypto.decrypt(encrypted))
            }.getOrNull()
        }
    }

    /**
     * Welche Quellen eingerichtet sind - beide sind freiwillig, eine genügt. Steuert, welche Bereiche
     * die App überhaupt anbietet (ohne IPTV-Anbieter gibt es kein Live TV, keine Filme/Serien des
     * Anbieters und keinen Sport).
     */
    val sources: Flow<ConfiguredSources> = context.credentialsDataStore.data.map { prefs ->
        val providers = providers(prefs)
        ConfiguredSources(
            // Auch ein (nach einem Schlüsselverlust) nicht mehr lesbarer Zugang zählt als eingerichtet, wie bisher.
            iptv = providers.isNotEmpty() || prefs[xtreamKey] != null,
            mediaServer = prefs[embyKey] != null,
            catalog = providers.any { !it.credentials.isPlaylist },
            share = prefs[shareKey] != null,
        )
    }

    suspend fun saveEmbyCredentials(credentials: EmbyCredentials) {
        val encrypted = SecretsCrypto.encrypt(Json.encodeToString(credentials))
        context.credentialsDataStore.edit { prefs ->
            prefs[embyKey] = encrypted
        }
    }

    suspend fun clearEmbyCredentials() {
        context.credentialsDataStore.edit { prefs ->
            prefs.remove(embyKey)
        }
    }
}
