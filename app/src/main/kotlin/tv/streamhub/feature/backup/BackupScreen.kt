package tv.streamhub.feature.backup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tv.streamhub.core.backup.BackupException
import tv.streamhub.core.backup.BackupManager
import tv.streamhub.core.backup.RestoreResult
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.feature.phone.PhonePanel
import tv.streamhub.feature.phone.rememberPhoneLink

class BackupViewModel(private val manager: BackupManager, canSave: Boolean) : ViewModel() {
    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state

    /** Eingespielt, aber noch nicht an die App gemeldet - genau einmal, auch wenn der Bildschirm neu aufgebaut wird. */
    private var unreported: RestoreResult? = null

    val phonePages = BackupPhonePages(
        canSave = canSave,
        create = { password -> runBlocking { manager.create(password) } },
        restore = { file, password, takeAccess -> restore(file, password, takeAccess) },
    )

    private fun restore(file: String, password: String, takeAccess: Boolean) {
        show(BackupState.Restoring)
        viewModelScope.launch {
            show(
                try {
                    val result = manager.restore(file, password, takeAccess)
                    unreported = result
                    BackupState.Restored(result)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: BackupException) {
                    BackupState.Failed(e.message)
                } catch (e: Exception) {
                    BackupState.Failed("Das hat nicht geklappt: ${e.message ?: e.javaClass.simpleName}")
                },
            )
        }
    }

    private fun show(state: BackupState) {
        phonePages.onState(state)
        _state.value = state
    }

    fun takeResult(): RestoreResult? = unreported.also { unreported = null }

    /** Beim Verlassen: der nächste Besuch beginnt von vorn. Das Handy behält sein Ergebnis noch kurz. */
    fun reset() {
        if (_state.value !is BackupState.Restoring) _state.value = BackupState.Idle
    }
}

/**
 * "Sichern und übertragen": gespeichert und ausgewählt wird die Datei am Handy, hier steht der Code.
 * [canSave] false = frisches Gerät, dort geht nur das Einspielen. [onRestored] kommt sofort nach dem
 * Einspielen, [onClose] mit dem Knopf (Ergebnis null = nichts eingespielt).
 */
@Composable
fun BackupScreen(
    viewModel: BackupViewModel,
    canSave: Boolean,
    onRestored: (RestoreResult) -> Unit,
    onClose: (RestoreResult?) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val result = (state as? BackupState.Restored)?.result
    LaunchedEffect(state) { viewModel.takeResult()?.let(onRestored) }
    DisposableEffect(viewModel) { onDispose { viewModel.reset() } }
    // Die paar Sekunden abwarten - sonst fehlte am Ende die Meldung, was übernommen wurde.
    BackHandler(enabled = state is BackupState.Restoring) {}
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { closeFocus.requestFocus() }
    }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(56.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                text = if (result != null) "Sicherung eingespielt" else if (canSave) "Sichern und übertragen" else "Sicherung einspielen",
                style = MaterialTheme.typography.headlineSmall,
            )
            if (result != null) {
                Text(text = result.summary, style = MaterialTheme.typography.bodyMedium)
                result.warnings.forEach {
                    Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text(
                    text = if (canSave) {
                        "Scanne den Code mit dem Handy. Dort speicherst du alles in eine Datei oder spielst eine Datei hier ein – " +
                            "zum Beispiel für einen zweiten Fernseher."
                    } else {
                        "Scanne den Code mit dem Handy, auf dem die Sicherung liegt. Dort wählst du die Datei aus und gibst ihr Passwort ein."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Mit dabei: Zugänge, Lieblingssender, Favoriten, Weiterschauen, Startseite, Streaming-Apps und Untertitel. " +
                        "Tonausgabe, Bildwiederholrate und Raum bleiben, wie sie auf dem jeweiligen Gerät sind.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Die Datei ist mit deinem Passwort verschlüsselt. Gib beides nicht weiter – darin stehen deine Zugangsdaten.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                (state as? BackupState.Failed)?.let {
                    Text(text = it.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
            Button(
                onClick = { onClose(result) },
                colors = if (result != null) StreamHubButtons.primary() else StreamHubButtons.secondary(),
                shape = StreamHubButtons.shape(),
                modifier = Modifier.padding(top = 4.dp).focusRequester(closeFocus),
            ) {
                Text(
                    text = when {
                        result == null -> if (canSave) "Fertig" else "Zurück"
                        result.ready -> "Zur Startseite"
                        else -> "Weiter einrichten"
                    },
                )
            }
        }
        PhonePanel(
            link = rememberPhoneLink(viewModel.phonePages),
            title = "Weiter am Handy",
            hint = "Mit der Handykamera scannen. Das Handy muss im selben WLAN sein.",
            connectedText = when (state) {
                BackupState.Restoring -> "Sicherung wird eingespielt…"
                is BackupState.Restored -> "Eingespielt."
                else -> "Handy verbunden – weiter geht es dort. Lass diese Seite so lange offen."
            },
        )
    }
}
