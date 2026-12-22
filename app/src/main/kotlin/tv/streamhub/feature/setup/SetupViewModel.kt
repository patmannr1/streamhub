package tv.streamhub.feature.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.streamhub.core.livetv.M3uPlaylist
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.repository.EmbyLoginResult
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.XtreamLoginResult
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.security.CredentialsStore
import tv.streamhub.core.security.EmbyCredentials
import tv.streamhub.core.security.ShareCredentials
import tv.streamhub.core.share.ShareAddress
import tv.streamhub.core.share.SmbShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import tv.streamhub.core.security.XtreamCredentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface SetupUiState {
    data object Idle : SetupUiState
    data object Loading : SetupUiState
    data class Error(val message: String) : SetupUiState
    data class Success(val source: SetupSource) : SetupUiState
}

/**
 * Was eingerichtet wird. Alle Quellen sind freiwillig - eine genügt, die andere geht später.
 * IPTV und PLAYLIST sind beides Fernsehanbieter; davon dürfen es mehrere sein.
 */
enum class SetupSource { IPTV, PLAYLIST, MEDIA_SERVER, SHARE }

class SetupViewModel(
    private val repository: XtreamRepository,
    private val embyRepository: EmbyRepository,
    private val credentialsStore: CredentialsStore,
    /** Dessen Zugang ändern (er behält Favoriten und Verlauf); null = eine Quelle hinzufügen. */
    val editing: TvProvider? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow<SetupUiState>(SetupUiState.Idle)
    val uiState: StateFlow<SetupUiState> = _uiState

    /** Dieselbe Einrichtung am Handy (siehe PhonePanel) - sie füllt die Formulare hier aus. */
    val phonePages = SetupPhonePages { source, fields ->
        fun field(name: String) = fields[name].orEmpty()
        // Kommt aus einem Thread des Handy-Servers; die Formulare laufen auf dem Hauptthread.
        viewModelScope.launch {
            val address = field(SetupField.ADDRESS)
            when (source) {
                SetupSource.IPTV -> submitIptv(address, field(SetupField.USER), field(SetupField.PASSWORD))
                SetupSource.PLAYLIST -> submitPlaylist(address, field(SetupField.GUIDE))
                SetupSource.MEDIA_SERVER -> submitMediaServer(address, field(SetupField.USER), field(SetupField.PASSWORD))
                SetupSource.SHARE -> submitShare(address, field(SetupField.USER), field(SetupField.PASSWORD))
            }
        }
    }

    /** Neuer Stand - für den Fernseher und, falls von dort angestoßen, fürs Handy. */
    private fun show(state: SetupUiState) {
        phonePages.onResult(state)
        _uiState.value = state
    }

    /** Fehlermeldung weg, sobald man zur Auswahl zurückgeht. */
    fun reset() {
        if (_uiState.value !is SetupUiState.Loading) _uiState.value = SetupUiState.Idle
    }

    fun submitIptv(serverUrl: String, username: String, password: String) {
        val normalizedUrl = normalizeServerUrl(serverUrl)
        if (normalizedUrl.isBlank() || username.isBlank() || password.isBlank()) {
            show(SetupUiState.Error("Bitte alle Felder ausfüllen."))
            return
        }
        val credentials = XtreamCredentials(normalizedUrl, username.trim(), password)
        show(SetupUiState.Loading)
        viewModelScope.launch {
            when (val result = repository.login(credentials)) {
                is XtreamLoginResult.Success -> show(save(credentials, SetupSource.IPTV))
                is XtreamLoginResult.Failure -> {
                    show(SetupUiState.Error(result.message))
                }
            }
        }
    }

    fun submitPlaylist(playlistUrl: String, epgUrl: String) {
        val list = normalizeServerUrl(playlistUrl)
        if (list.isBlank()) {
            show(SetupUiState.Error("Bitte die Adresse der Wiedergabeliste eingeben."))
            return
        }
        val guide = normalizeServerUrl(epgUrl).takeIf { it.isNotBlank() }
        show(SetupUiState.Loading)
        viewModelScope.launch {
            // serverUrl = Listenadresse: daraus bildet der Geräteabgleich seinen Schlüssel.
            val credentials = XtreamCredentials(serverUrl = list, username = "", password = "", playlistUrl = list, epgUrl = guide)
            repository.checkPlaylist(credentials).fold(
                onSuccess = { playlist ->
                    // Keine eigene Programmadresse angegeben: die aus dem Kopf der Liste übernehmen.
                    show(save(credentials.copy(epgUrl = guide ?: playlist.epgUrl), SetupSource.PLAYLIST, playlist))
                },
                onFailure = { e ->
                    show(SetupUiState.Error(e.message ?: "Die Liste ließ sich nicht laden."))
                },
            )
        }
    }

    /**
     * Geprüften Zugang speichern und gleich benutzen. Ein schon eingerichtetes Konto wird nur
     * aufgefrischt, ein neues kommt dazu; [editing] behält seinen Platz und damit Favoriten und Verlauf.
     */
    private suspend fun save(credentials: XtreamCredentials, source: SetupSource, playlist: M3uPlaylist? = null): SetupUiState =
        withContext(NonCancellable) {
            // Am Handy lässt sich beim Ändern auch die andere Art wählen - das ist dann ein neuer Anbieter.
            val target = editing?.takeIf { it.credentials.isPlaylist == credentials.isPlaylist }?.slot
            val elsewhere = credentialsStore.providers.first()
                .any { it.slot != target && TvProvider.sameAccount(it.credentials, credentials) }
            if (target != null && elsewhere) return@withContext SetupUiState.Error("Dieser Zugang ist schon eingerichtet.")
            val slot = target ?: credentialsStore.slotFor(credentials)
                ?: return@withContext SetupUiState.Error("Es sind schon ${ProviderIds.SLOTS.count()} Fernsehanbieter eingerichtet – mehr gehen nicht.")
            playlist?.let { repository.adoptPlaylist(slot, it) }
            credentialsStore.saveProvider(credentials, slot)
            repository.bind(credentialsStore.providers.first())
            SetupUiState.Success(source)
        }

    fun submitShare(address: String, username: String, password: String) {
        if (ShareAddress.parse(address) == null) {
            show(SetupUiState.Error("Bitte Rechner und Freigabe angeben, z. B. nas/filme."))
            return
        }
        val credentials = ShareCredentials(address.trim(), username.trim(), password)
        show(SetupUiState.Loading)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { SmbShare.test(credentials) } }.fold(
                onSuccess = {
                    SmbShare.configure(credentials)
                    credentialsStore.saveShareCredentials(credentials)
                    show(SetupUiState.Success(SetupSource.SHARE))
                },
                onFailure = { e ->
                    show(SetupUiState.Error(shareError(e)))
                },
            )
        }
    }

    fun submitMediaServer(serverUrl: String, username: String, password: String) {
        val normalizedUrl = normalizeServerUrl(serverUrl)
        // Emby erlaubt Benutzer ohne Passwort - nur Adresse und Name sind Pflicht.
        if (normalizedUrl.isBlank() || username.isBlank()) {
            show(SetupUiState.Error("Bitte Server-Adresse und Benutzername eingeben."))
            return
        }
        show(SetupUiState.Loading)
        viewModelScope.launch {
            when (val result = embyRepository.login(normalizedUrl, username.trim(), password)) {
                is EmbyLoginResult.Success -> {
                    credentialsStore.saveEmbyCredentials(EmbyCredentials(normalizedUrl, username.trim(), password))
                    show(SetupUiState.Success(SetupSource.MEDIA_SERVER))
                }
                is EmbyLoginResult.Failure -> show(SetupUiState.Error(result.message))
            }
        }
    }
}

/**
 * Mit der Fernbedienung tippt man ungern "http://" - fehlt das Schema, wird es ergänzt. Schrägstrich
 * am Ende weg, Leerzeichen weg.
 */
internal fun normalizeServerUrl(input: String): String {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty()) return ""
    return if (trimmed.contains("://")) trimmed else "http://$trimmed"
}

/** Die häufigen SMB-Fehler in Worten statt als Statuscode. */
private fun shareError(e: Throwable): String {
    val text = (e.message ?: "") + " " + e.javaClass.simpleName
    return when {
        "STATUS_LOGON_FAILURE" in text -> "Benutzername oder Passwort stimmen nicht."
        "STATUS_ACCESS_DENIED" in text -> "Kein Zugriff auf diese Freigabe - Benutzer und Freigabe-Rechte prüfen."
        "STATUS_BAD_NETWORK_NAME" in text -> "Diese Freigabe gibt es auf dem Rechner nicht."
        "STATUS_OBJECT_NAME_NOT_FOUND" in text || "STATUS_OBJECT_PATH_NOT_FOUND" in text -> "Diesen Ordner gibt es in der Freigabe nicht."
        "UnknownHost" in text -> "Rechner nicht gefunden - besser die IP-Adresse eingeben (z. B. 192.168.1.20/filme)."
        "Connect" in text || "Timeout" in text -> "Der Rechner antwortet nicht. Ist er an und die Freigabe (SMB) eingeschaltet?"
        else -> e.message ?: "Die Freigabe ließ sich nicht öffnen."
    }
}
