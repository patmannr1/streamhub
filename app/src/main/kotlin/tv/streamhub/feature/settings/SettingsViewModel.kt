package tv.streamhub.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.player.AudioOutputMode
import tv.streamhub.core.player.SubtitleLook
import tv.streamhub.core.player.TrackLanguages
import tv.streamhub.core.provider.ProviderManager
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.remote.RemoteControl
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.security.CredentialsStore
import tv.streamhub.core.settings.AppSettings
import tv.streamhub.core.settings.AppSettingsStore
import tv.streamhub.core.settings.HomeLayout
import tv.streamhub.core.sync.DEFAULT_SYNC_ADDRESS
import tv.streamhub.core.sync.SyncRepository
import tv.streamhub.core.sync.SyncSettings
import tv.streamhub.core.sync.SyncSettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val syncRepository: SyncRepository,
    private val settingsStore: SyncSettingsStore,
    private val appSettingsStore: AppSettingsStore,
    private val xtreamRepository: XtreamRepository,
    private val credentialsStore: CredentialsStore,
    private val providerManager: ProviderManager,
) : ViewModel() {

    val providers: StateFlow<List<TvProvider>> = credentialsStore.providers
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Platz des Anbieters, der gerade entfernt wird. */
    private val _removingProvider = MutableStateFlow<Int?>(null)
    val removingProvider: StateFlow<Int?> = _removingProvider

    fun renameProvider(slot: Int, name: String) {
        viewModelScope.launch { credentialsStore.renameProvider(slot, name) }
    }

    fun removeProvider(slot: Int) {
        if (_removingProvider.value != null) return
        _removingProvider.value = slot
        viewModelScope.launch {
            try {
                providerManager.remove(slot)
            } finally {
                _removingProvider.value = null
            }
        }
    }

    /** Ausgeblendete Kategorien zuerst, dann Sender - jeweils alphabetisch. */
    val hiddenItems: StateFlow<List<ListPrefEntity>> = xtreamRepository.observeListPrefs()
        .map { prefs -> prefs.values.filter { it.hidden }.sortedWith(compareBy({ !it.key.startsWith("cat:") }, { it.label.lowercase() })) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun unhide(pref: ListPrefEntity) {
        viewModelScope.launch { xtreamRepository.setHidden(pref.key, pref.label, false) }
    }

    val appSettings: StateFlow<AppSettings> = appSettingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    fun setShowChannelNumbers(show: Boolean) {
        viewModelScope.launch { appSettingsStore.setShowChannelNumbers(show) }
    }

    fun setAutostart(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setAutostart(enabled) }
    }

    fun setHideSeparators(hide: Boolean) {
        viewModelScope.launch { appSettingsStore.setHideSeparators(hide) }
    }

    fun setStartWithLastChannel(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setStartWithLastChannel(enabled) }
    }

    fun setHomeLayout(layout: HomeLayout) {
        viewModelScope.launch { appSettingsStore.setHomeLayout(layout) }
    }

    /** Aus → 3 → 5 → 10 → 15 Minuten → aus. */
    fun nextScreensaver(current: Int) {
        val steps = listOf(0, 3, 5, 10, 15)
        val next = steps[(steps.indexOf(current).coerceAtLeast(0) + 1) % steps.size]
        viewModelScope.launch { appSettingsStore.setScreensaverMinutes(next) }
    }

    fun setSubtitleLook(look: SubtitleLook) {
        viewModelScope.launch { appSettingsStore.setSubtitleLook(look) }
    }

    fun setTrackLanguages(languages: TrackLanguages) {
        viewModelScope.launch { appSettingsStore.setTrackLanguages(languages) }
    }

    fun setFestiveDecor(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setFestiveDecor(enabled) }
    }

    fun setExternalPlots(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setExternalPlots(enabled) }
    }

    fun setTvHomeRow(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setTvHomeRow(enabled) }
    }

    fun setStreamingAppShown(packageName: String, shown: Boolean) {
        viewModelScope.launch { appSettingsStore.setStreamingAppShown(packageName, shown) }
    }

    fun resetStreamingAppOrder() {
        viewModelScope.launch { appSettingsStore.setStreamingAppOrder(emptyList()) }
    }

    fun setLiveViaDispatcharr(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setLiveViaDispatcharr(enabled) }
    }

    fun setShowScores(show: Boolean) {
        viewModelScope.launch { appSettingsStore.setShowScores(show) }
    }

    fun setMatchFrameRate(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setMatchFrameRate(enabled) }
    }

    fun setMenusAtChannelRate(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setMenusAtChannelRate(enabled) }
    }

    /** Automatisch → Receiver → Fernseher → Automatisch. Gilt ab der nächsten Wiedergabe. */
    fun nextAudioOutput(current: AudioOutputMode) {
        val modes = AudioOutputMode.entries
        val next = modes[(modes.indexOf(current) + 1) % modes.size]
        viewModelScope.launch { appSettingsStore.setAudioOutput(next) }
    }

    fun setVoiceControl(enabled: Boolean) {
        viewModelScope.launch { appSettingsStore.setVoiceControl(enabled) }
    }

    /** Raum für die Sprachsteuerung reihum weiterschalten (Wohnzimmer → Küche → …). */
    fun nextRoom(current: String) {
        val rooms = RemoteControl.ROOMS.map { it.first }
        val next = rooms[(rooms.indexOf(current) + 1).mod(rooms.size)]
        viewModelScope.launch { appSettingsStore.setRoom(next) }
    }

    val settings: StateFlow<SyncSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, SyncSettings(enabled = true, address = DEFAULT_SYNC_ADDRESS))

    val syncState = syncRepository.state

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setEnabled(enabled)
            if (enabled) syncRepository.syncNow()
        }
    }

    /** [newAddress] = vorher diese Serveradresse speichern - der Abgleich läuft dann schon mit ihr. */
    fun syncNow(newAddress: String? = null) {
        viewModelScope.launch {
            newAddress?.let { settingsStore.setAddress(it) }
            syncRepository.syncNow()
        }
    }
}
