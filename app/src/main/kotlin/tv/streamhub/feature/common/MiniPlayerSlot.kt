package tv.streamhub.feature.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import tv.streamhub.core.designsystem.StreamHubShapes

/**
 * Wo der Mini-Player sitzt, in Wurzel-Koordinaten (px). Der Bildschirm (Senderübersicht,
 * Programmführer) meldet die Fläche über [MiniPlayerSlot], gezeichnet wird der Player in AppRoot -
 * an fester Stelle, damit er den Wechsel zwischen Vollbild und Mini-Player ohne neue Verbindung
 * übersteht. null = der Bildschirm hat keinen Platz dafür.
 */
val LocalMiniPlayerSlot = staticCompositionLocalOf<MutableState<Rect?>> { mutableStateOf(null) }

/**
 * Fläche für den Mini-Player. Das Bild selbst ist anwählbar, OK holt es ins Vollbild ([onClick]).
 * Gemeldet wird nur das Innere: der Player wird darüber gezeichnet und würde einen Fokusrahmen
 * verdecken - so bleibt ringsum Platz dafür.
 */
@Composable
fun MiniPlayerSlot(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val slot = LocalMiniPlayerSlot.current
    DisposableEffect(slot) {
        onDispose { slot.value = null }
    }
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.field),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            pressedContainerColor = MaterialTheme.colorScheme.primary,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), inset = 0.dp, shape = StreamHubShapes.field),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
    ) {
        Box(
            modifier = Modifier
                .padding(4.dp)
                .fillMaxSize()
                .background(Color.Black)
                .onGloballyPositioned { slot.value = it.boundsInRoot() },
        )
    }
}
