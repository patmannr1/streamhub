package tv.streamhub.core.security

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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

    val xtreamCredentials: Flow<XtreamCredentials?> = context.credentialsDataStore.data.map { prefs ->
        prefs[xtreamKey]?.let { encrypted ->
            runCatching {
                Json.decodeFromString<XtreamCredentials>(SecretsCrypto.decrypt(encrypted))
            }.getOrNull()
        }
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
        val xtream = prefs[xtreamKey]
        val playlist = xtream != null && runCatching {
            Json.decodeFromString<XtreamCredentials>(SecretsCrypto.decrypt(xtream)).isPlaylist
        }.getOrDefault(false)
        ConfiguredSources(
            iptv = xtream != null,
            mediaServer = prefs[embyKey] != null,
            catalog = xtream != null && !playlist,
            share = prefs[shareKey] != null,
        )
    }

    suspend fun saveXtreamCredentials(credentials: XtreamCredentials) {
        val encrypted = SecretsCrypto.encrypt(Json.encodeToString(credentials))
        context.credentialsDataStore.edit { prefs ->
            prefs[xtreamKey] = encrypted
        }
    }

    suspend fun clearXtreamCredentials() {
        context.credentialsDataStore.edit { prefs ->
            prefs.remove(xtreamKey)
        }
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
