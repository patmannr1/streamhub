package tv.streamhub.feature.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.StreamHubTextField
import tv.streamhub.feature.phone.PhonePanel
import tv.streamhub.feature.phone.rememberPhoneLink

/**
 * Einrichten: erst die Wahl, welche Quelle (IPTV-Anbieter und/oder Medienserver), dann deren
 * Zugangsdaten. Keine Quelle ist Pflicht - wer nur Filme auf dem NAS hat, braucht keinen Anbieter.
 * Daneben steht immer ein QR-Code: damit lässt sich alles auch bequem am Handy eintippen.
 *
 * [initialSource]: direkt diese Quelle (aus den Einstellungen "später hinzufügen"); null = Auswahl.
 * [onCancel]: Zurück verlässt die Einrichtung (null beim ersten Start - dann beendet Zurück die App).
 * [onRestoreBackup]: Sicherung von einem anderen Gerät einspielen (null = nicht anbieten).
 */
@Composable
fun SetupScreen(
    viewModel: SetupViewModel,
    onLoginSuccess: (SetupSource) -> Unit,
    initialSource: SetupSource? = null,
    onCancel: (() -> Unit)? = null,
    onRestoreBackup: (() -> Unit)? = null,
) {
    var source by rememberSaveable { mutableStateOf(initialSource) }
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(uiState) {
        (uiState as? SetupUiState.Success)?.let {
            // Verbraucht: das ViewModel lebt mit der Activity, ein späterer Besuch soll nicht
            // sofort wieder "geschafft" melden.
            viewModel.reset()
            onLoginSuccess(it.source)
        }
    }

    // Aus einem Formular zurück zur Auswahl - außer man kam gezielt für diese eine Quelle.
    BackHandler(enabled = source != null && initialSource == null) {
        viewModel.reset()
        source = null
    }
    BackHandler(enabled = onCancel != null && (source == null || initialSource != null)) {
        onCancel?.invoke()
    }

    val phonePages = viewModel.phonePages
    LaunchedEffect(source) { phonePages.preselected = source }
    LaunchedEffect(onRestoreBackup != null) { phonePages.mentionBackup = onRestoreBackup != null }
    val phoneLink = rememberPhoneLink(phonePages)

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(56.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.width(520.dp),
            // Die Auswahl hat eine Zeile mehr als die Formulare - auf 540 dp Höhe zählt jeder Abstand.
            verticalArrangement = Arrangement.spacedBy(if (source == null) 10.dp else 16.dp),
        ) {
            Text(
                text = "STREAMHUB",
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.14.em),
                color = MaterialTheme.colorScheme.primary,
            )
            when (source) {
                null -> SourceChoice(
                    onPick = {
                        // Ein Fehler von der Eingabe am Handy gehört nicht über ein frisches Formular.
                        viewModel.reset()
                        source = it
                    },
                    onRestoreBackup = onRestoreBackup,
                )
                SetupSource.IPTV -> IptvForm(viewModel, uiState)
                SetupSource.PLAYLIST -> PlaylistForm(viewModel, uiState)
                SetupSource.SHARE -> ShareForm(viewModel, uiState)
                SetupSource.MEDIA_SERVER -> MediaServerForm(viewModel, uiState)
            }
        }
        PhonePanel(
            link = phoneLink,
            title = "Lieber am Handy tippen?",
            hint = "Mit der Handykamera scannen und die Zugangsdaten dort eingeben. Das Handy muss im selben WLAN sein.",
            connectedText = if (uiState is SetupUiState.Loading) "Zugangsdaten werden geprüft…" else "Handy verbunden – weiter geht es dort.",
        )
    }
}

@Composable
private fun SourceChoice(onPick: (SetupSource) -> Unit, onRestoreBackup: (() -> Unit)?) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }
    Text(text = "Einrichten", style = MaterialTheme.typography.headlineSmall)
    Text(
        text = "Was möchtest du nutzen? Eins genügt – das andere lässt sich später in den Einstellungen ergänzen.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ChoiceButton(
        title = "IPTV-Anbieter",
        hint = "Live TV, Filme und Serien mit den Xtream-Codes-Zugangsdaten deines Anbieters",
        onClick = { onPick(SetupSource.IPTV) },
        modifier = Modifier.focusRequester(firstFocus),
    )
    ChoiceButton(
        title = "M3U-Wiedergabeliste",
        hint = "Live TV aus einer M3U-Adresse, wahlweise mit Programm (XMLTV)",
        onClick = { onPick(SetupSource.PLAYLIST) },
    )
    ChoiceButton(
        title = "Medienserver (Emby oder Jellyfin)",
        hint = "Eigene Filme, Serien, Musik und Fotos von einem Emby- oder Jellyfin-Server auf PC oder NAS",
        onClick = { onPick(SetupSource.MEDIA_SERVER) },
    )
    ChoiceButton(
        title = "Netzwerkordner (PC oder NAS)",
        hint = "Filme, Serien und Musik direkt aus einer Windows- oder NAS-Freigabe – ohne Medienserver",
        onClick = { onPick(SetupSource.SHARE) },
    )
    if (onRestoreBackup != null) {
        Button(
            onClick = onRestoreBackup,
            colors = StreamHubButtons.secondary(),
            shape = StreamHubButtons.shape(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = "Sicherung von einem anderen Gerät einspielen", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ChoiceButton(title: String, hint: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        colors = StreamHubButtons.secondary(),
        shape = StreamHubButtons.shape(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(text = hint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun IptvForm(viewModel: SetupViewModel, uiState: SetupUiState) {
    val editing = viewModel.editing?.credentials
    var serverUrl by rememberSaveable { mutableStateOf(editing?.serverUrl.orEmpty()) }
    var username by rememberSaveable { mutableStateOf(editing?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    FormHeader(
        title = if (editing == null) "IPTV-Anbieter" else "Zugang ändern",
        text = if (editing == null) "Xtream-Codes-Zugangsdaten deines Anbieters eingeben." else CHANGE_ACCESS_HINT,
    )
    LabeledField(label = "Server-Adresse (z. B. http://server:port)", value = serverUrl, onValueChange = { serverUrl = it }, first = true)
    LabeledField(label = "Benutzername", value = username, onValueChange = { username = it })
    LabeledField(label = "Passwort", value = password, onValueChange = { password = it }, isPassword = true)
    SubmitRow(uiState, label = "Anmelden") { viewModel.submitIptv(serverUrl, username, password) }
}

@Composable
private fun PlaylistForm(viewModel: SetupViewModel, uiState: SetupUiState) {
    val editing = viewModel.editing?.credentials
    var playlistUrl by rememberSaveable { mutableStateOf(editing?.playlistUrl.orEmpty()) }
    var epgUrl by rememberSaveable { mutableStateOf(editing?.epgUrl.orEmpty()) }
    FormHeader(
        title = if (editing == null) "M3U-Wiedergabeliste" else "Zugang ändern",
        text = if (editing == null) {
            "Adresse der Senderliste (M3U) und, falls vorhanden, des Programms (XMLTV). " +
                "Nennt die Liste ihr Programm selbst, kann das zweite Feld leer bleiben."
        } else {
            CHANGE_ACCESS_HINT
        },
    )
    LabeledField(label = "Adresse der Liste (http://…/liste.m3u)", value = playlistUrl, onValueChange = { playlistUrl = it }, first = true)
    LabeledField(label = "Programm-Adresse (optional, http://…/epg.xml.gz)", value = epgUrl, onValueChange = { epgUrl = it })
    SubmitRow(uiState, label = "Liste laden") { viewModel.submitPlaylist(playlistUrl, epgUrl) }
}

@Composable
private fun ShareForm(viewModel: SetupViewModel, uiState: SetupUiState) {
    var address by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    FormHeader(
        title = "Netzwerkordner",
        text = "Rechner und Freigabe, wahlweise mit Unterordner – z. B. 192.168.1.20/filme oder " +
            "nas/video/kinder. Ohne Benutzer wird als Gast angemeldet.",
    )
    LabeledField(label = "Rechner/Freigabe (z. B. 192.168.1.20/filme)", value = address, onValueChange = { address = it }, first = true)
    LabeledField(label = "Benutzername (leer = Gast)", value = username, onValueChange = { username = it })
    LabeledField(label = "Passwort", value = password, onValueChange = { password = it }, isPassword = true)
    SubmitRow(uiState, label = "Verbinden") { viewModel.submitShare(address, username, password) }
}

@Composable
private fun MediaServerForm(viewModel: SetupViewModel, uiState: SetupUiState) {
    var serverUrl by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    FormHeader(
        title = "Medienserver (Emby oder Jellyfin)",
        text = "Adresse deines Emby- oder Jellyfin-Servers im Heimnetz und dein Benutzer dort. Welcher es ist, erkennt die App selbst.",
    )
    LabeledField(label = "Server-Adresse (z. B. 192.168.1.20:8096)", value = serverUrl, onValueChange = { serverUrl = it }, first = true)
    LabeledField(label = "Benutzername", value = username, onValueChange = { username = it })
    LabeledField(label = "Passwort (leer lassen, wenn keins vergeben ist)", value = password, onValueChange = { password = it }, isPassword = true)
    SubmitRow(uiState, label = "Verbinden") { viewModel.submitMediaServer(serverUrl, username, password) }
}

/** Ein anderer Anbieter hätte unter denselben Nummern andere Sender - die Favoriten zeigten ins Leere. */
private const val CHANGE_ACCESS_HINT =
    "Neue Adresse oder neue Zugangsdaten desselben Anbieters. Favoriten und Verlauf bleiben. " +
        "Einen anderen Anbieter bitte in den Einstellungen hinzufügen."

@Composable
private fun FormHeader(title: String, text: String) {
    Text(text = title, style = MaterialTheme.typography.headlineSmall)
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "OK öffnet die Tastatur  ·  Zurück schließt sie wieder  ·  Hoch/Runter wechselt das Feld",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SubmitRow(uiState: SetupUiState, label: String, onSubmit: () -> Unit) {
    if (uiState is SetupUiState.Error) {
        Text(text = uiState.message, color = MaterialTheme.colorScheme.error)
    }
    Button(
        onClick = { if (uiState !is SetupUiState.Loading) onSubmit() },
        colors = StreamHubButtons.primary(),
        shape = StreamHubButtons.shape(),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        Text(text = if (uiState is SetupUiState.Loading) "Prüfe Zugangsdaten…" else label)
    }
}

/**
 * [first] = erstes Feld des Formulars: bekommt beim Öffnen die Markierung. Ohne sie stand der Fokus
 * nirgends, und der erste Tastendruck auf der Fernbedienung ging ins Leere.
 */
@Composable
private fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    isPassword: Boolean = false,
    first: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    if (first) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { focus.requestFocus() }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StreamHubTextField(
            value = value,
            onValueChange = onValueChange,
            isPassword = isPassword,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
}
