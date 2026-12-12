package tv.streamhub.core.sync

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.syncDataStore by preferencesDataStore(name = "streamhub_sync")

/**
 * Ab Werk KEIN Heimserver: ohne Adresse bleiben Geräteabgleich, Update übers Heimnetz,
 * Sprachsteuerung, Fehlerprotokoll und Live über Dispatcharr still - die App läuft dann ganz
 * für sich allein. Wer einen Redis im Heimnetz hat, trägt ihn in den Einstellungen ein.
 */
const val DEFAULT_SYNC_ADDRESS = ""

/**
 * Bis 0.9.x war die Adresse fest vorbelegt (nie gespeichert, nur Voreinstellung). Damit bestehende
 * Installationen beim Update nicht plötzlich ohne Server dastehen, schreibt [migrateLegacyDefault]
 * sie dort einmalig ausdrücklich fest. Neue Installationen bekommen sie nie.
 */
/** Bisherige Voreinstellung - nur die private Ausgabe kennt sie (build.gradle.kts), die öffentliche hat "". */
private val LEGACY_DEFAULT_ADDRESS: String = tv.streamhub.BuildConfig.LEGACY_HOME_SERVER

data class SyncSettings(
    val enabled: Boolean,
    val address: String,
) {
    /** Ein Heimserver ist eingetragen - erst dann gibt es Abgleich, Sprachsteuerung & Co. */
    val hasServer: Boolean get() = address.isNotBlank()
}

class SyncSettingsStore(private val context: Context) {

    private val enabledKey = booleanPreferencesKey("sync_enabled")
    private val addressKey = stringPreferencesKey("sync_address")
    private val migratedKey = booleanPreferencesKey("legacy_default_checked")

    val settings: Flow<SyncSettings> = context.syncDataStore.data.map { prefs ->
        SyncSettings(
            enabled = prefs[enabledKey] ?: true,
            address = prefs[addressKey] ?: DEFAULT_SYNC_ADDRESS,
        )
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.syncDataStore.edit { it[enabledKey] = enabled }
    }

    suspend fun setAddress(address: String) {
        context.syncDataStore.edit { it[addressKey] = address.trim() }
    }

    /**
     * Einmal je Installation, beim ersten Start dieser Version: war die App schon eingerichtet
     * ([alreadySetUp]) und hat nie eine eigene Adresse gespeichert, galt bisher die alte
     * Voreinstellung - die wird jetzt festgeschrieben. Danach nie wieder.
     */
    suspend fun migrateLegacyDefault(alreadySetUp: suspend () -> Boolean) {
        val prefs = context.syncDataStore.data.first()
        if (prefs[migratedKey] == true) return
        val keep = prefs[addressKey] == null && alreadySetUp()
        context.syncDataStore.edit {
            if (keep) it[addressKey] = LEGACY_DEFAULT_ADDRESS
            it[migratedKey] = true
        }
    }
}
