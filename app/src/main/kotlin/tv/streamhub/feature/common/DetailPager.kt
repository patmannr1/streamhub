package tv.streamhub.feature.common

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.core.designsystem.TvSafeArea

/**
 * Blättern auf einer Detailseite, ohne zurück in die Liste zu müssen: Links/Rechts wechselt zum
 * vorherigen bzw. nächsten Titel, sobald es in dieser Richtung keinen Knopf mehr gibt (zwischen
 * "Abspielen", "Von vorn" und "Trailer" bewegt es weiterhin den Fokus). ⏪ ⏩ blättern immer.
 *
 * Gehaltene Tasten blättern nicht weiter: jeder Titel lädt seine Details neu.
 */
@Composable
fun DetailPager(
    /** "12 / 48" - null blendet die Anzeige aus. */
    positionLabel: String?,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val repeated = event.nativeKeyEvent.repeatCount > 0
                fun page(action: (() -> Unit)?): Boolean {
                    if (action == null) return false
                    if (!repeated) action()
                    return true
                }
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT ->
                        onPrevious != null && (focusManager.moveFocus(FocusDirection.Left) || page(onPrevious))
                    KeyEvent.KEYCODE_DPAD_RIGHT ->
                        onNext != null && (focusManager.moveFocus(FocusDirection.Right) || page(onNext))
                    KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> page(onPrevious)
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT -> page(onNext)
                    else -> false
                }
            },
    ) {
        content()
        if (positionLabel != null) {
            Text(
                text = "$positionLabel   ◀ ▶ blättern",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = TvSafeArea.vertical, end = TvSafeArea.horizontal),
            )
        }
    }
}

/** Vorgänger/Nachfolger von [current] in [list] - null am Rand oder wenn er nicht drinsteht. */
fun <T> neighbours(list: List<T>, current: (T) -> Boolean): Triple<Int, T?, T?> {
    val index = list.indexOfFirst(current)
    if (index < 0) return Triple(-1, null, null)
    return Triple(index, list.getOrNull(index - 1), list.getOrNull(index + 1))
}
