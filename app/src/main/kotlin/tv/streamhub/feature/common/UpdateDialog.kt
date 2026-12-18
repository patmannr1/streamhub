package tv.streamhub.feature.common

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import tv.streamhub.R
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.update.AvailableUpdate

/**
 * Update-Angebot mit Änderungsliste: alle Versionen zwischen der installierten und der neuen, neueste
 * zuerst. Eigenes Fenster wie das Kontextmenü - der Fokus bleibt darin, BACK schließt ("Später").
 *
 * Bedienung: Links/Rechts wechselt zwischen den beiden Knöpfen, Hoch/Runter scrollt die Liste. Die
 * Knöpfe stehen in einer Reihe, vertikal gibt es also nichts anderes zu fokussieren.
 *
 * Gleiche Falle wie beim Kontextmenü: Geht das Fenster auf, während OK noch gehalten wird ("Nach
 * Update suchen"), käme das Loslassen hier an und würde sofort "Jetzt aktualisieren" auslösen. Deshalb
 * wird OK geschluckt, bis ein frischer Tastendruck kommt.
 */
@Composable
fun UpdateDialog(
    update: AvailableUpdate,
    installedVersion: String,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    var armed by remember { mutableStateOf(false) }
    val installFocus = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val stepPx = with(LocalDensity.current) { 120.dp.toPx() }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    LaunchedEffect(Unit) {
        repeat(8) {
            withFrameNanos { }
            if (runCatching { installFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .onPreviewKeyEvent { event ->
                    when (val code = event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (event.type == KeyEventType.KeyDown) {
                                val step = if (code == KeyEvent.KEYCODE_DPAD_DOWN) stepPx else -stepPx
                                scope.launch { scrollState.animateScrollBy(step) }
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> when {
                            armed -> false
                            event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 -> {
                                armed = true
                                false
                            }
                            event.type == KeyEventType.KeyUp -> {
                                armed = true
                                true
                            }
                            else -> true
                        }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(640.dp)
                    .heightIn(max = maxHeight)
                    .background(MaterialTheme.colorScheme.surface, StreamHubShapes.chrome)
                    .padding(horizontal = 26.dp, vertical = 22.dp),
            ) {
                Text(
                    text = "Update verfügbar: StreamHub ${update.versionName}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (installedVersion.isNotBlank()) {
                    Text(
                        text = "Installiert: $installedVersion",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(top = 14.dp)
                        .verticalScroll(scrollState),
                ) {
                    if (update.changes.isEmpty()) {
                        Text(
                            text = "Zu dieser Version ist keine Änderungsliste hinterlegt.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    update.changes.forEachIndexed { index, notes ->
                        // Überschrift nur, wenn mehrere Versionen zusammenkommen - sonst steht sie schon im Titel.
                        if (update.changes.size > 1) {
                            Text(
                                text = "Version ${notes.versionName}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = if (index == 0) 0.dp else 14.dp, bottom = 4.dp),
                            )
                        }
                        notes.lines.forEach { line ->
                            if (line.isEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                            } else {
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                )
                            }
                        }
                    }
                }
                if (scrollState.maxValue > 0) {
                    Text(
                        text = "▲▼ Scrollen",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                Row(modifier = Modifier.padding(top = 16.dp)) {
                    HeroActionButton(
                        text = "Jetzt aktualisieren",
                        iconRes = R.drawable.ic_arrow_upward,
                        onClick = {
                            onDismiss()
                            onInstall()
                        },
                        modifier = Modifier.focusRequester(installFocus),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    HeroActionButton(
                        text = "Später",
                        iconRes = R.drawable.ic_close,
                        onClick = onDismiss,
                        primary = false,
                    )
                }
            }
        }
    }
}
