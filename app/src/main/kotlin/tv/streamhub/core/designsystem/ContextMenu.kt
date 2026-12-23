package tv.streamhub.core.designsystem

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.streamhub.R

/** Ein Eintrag im Kontextmenü. */
class MenuAction(
    val label: String,
    val iconRes: Int? = null,
    val onSelect: () -> Unit,
)

/**
 * Kleines Menü auf langes OK - eigenes Fenster (androidx `Dialog`), damit der Fokus darin gefangen
 * bleibt und BACK es zuverlässig schließt.
 *
 * Falle: Das Menü geht auf, während OK noch GEHALTEN wird. Die restlichen Tastenwiederholungen und
 * das Loslassen landen dann in diesem Fenster - und tv-material klickt beim Loslassen, der erste
 * Eintrag würde sofort ausgelöst. Deshalb schluckt das Menü OK, bis entweder ein frischer
 * Tastendruck (ohne Wiederholung) kommt oder das Loslassen vorbei ist.
 */
@Composable
fun ContextMenu(
    title: String,
    actions: List<MenuAction>,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    subtitleLines: Int = 1,
    /** Worauf der Fokus anfangs steht - bei einer Auswahl das, was gerade gilt. */
    initialIndex: Int = 0,
) {
    var armed by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        repeat(8) {
            withFrameNanos { }
            if (runCatching { firstFocus.requestFocus() }.isSuccess) return@LaunchedEffect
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
                    val code = event.nativeKeyEvent.keyCode
                    val isOk = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                    if (!isOk || armed) return@onPreviewKeyEvent false
                    when {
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
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(440.dp)
                    .background(MaterialTheme.colorScheme.surface, StreamHubShapes.chrome)
                    .padding(vertical = 18.dp, horizontal = 14.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = subtitleLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                // Lange Listen (Sprachen) scrollen; der Fokus zieht den jeweiligen Eintrag selbst ins Bild.
                Column(modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    val focusIndex = initialIndex.takeIf { it in actions.indices } ?: 0
                    // Trägt nur ein Teil der Einträge ein Symbol, bleibt der Platz bei den anderen frei.
                    val anyIcon = actions.any { it.iconRes != null }
                    actions.forEachIndexed { index, action ->
                        Surface(
                            onClick = {
                                onDismiss()
                                action.onSelect()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .then(if (index == focusIndex) Modifier.focusRequester(firstFocus) else Modifier),
                            shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.field),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                focusedContainerColor = MaterialTheme.colorScheme.primary,
                                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
                                pressedContainerColor = MaterialTheme.colorScheme.primary,
                                pressedContentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                if (action.iconRes != null) {
                                    Icon(
                                        painter = painterResource(action.iconRes),
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(14.dp))
                                } else if (anyIcon) {
                                    Spacer(modifier = Modifier.width(34.dp))
                                }
                                Text(text = action.label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * "Als gesehen markieren" bzw. "Als ungesehen markieren" - in allen Menüs gleich beschriftet.
 * [watched] = null: Stand unbekannt oder teilweise gesehen (Serie) - dann beide.
 */
fun watchedActions(watched: Boolean?, onSet: (Boolean) -> Unit): List<MenuAction> = listOfNotNull(
    MenuAction("Als gesehen markieren", R.drawable.ic_check) { onSet(true) }.takeIf { watched != true },
    MenuAction("Als ungesehen markieren", R.drawable.ic_replay) { onSet(false) }.takeIf { watched != false },
)

/** "Zu Favoriten" bzw. "Aus Favoriten entfernen" - in allen Menüs gleich beschriftet. */
fun favoriteAction(isFavorite: Boolean, onToggle: () -> Unit): MenuAction =
    if (isFavorite) {
        MenuAction("Aus Favoriten entfernen", R.drawable.ic_star_border, onToggle)
    } else {
        MenuAction("Zu Favoriten", R.drawable.ic_star, onToggle)
    }
