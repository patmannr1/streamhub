package tv.streamhub.feature.mymedia

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import tv.streamhub.R
import tv.streamhub.core.designsystem.StreamHubColors
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.repository.formatClipLength
import kotlinx.coroutines.delay

@Composable
fun PhotoViewerScreen(
    viewModel: PhotoViewerViewModel,
    /** Heimvideo an [index] abspielen; fromSlideshow = die Diashow hat es erreicht (danach geht sie weiter). */
    onPlayVideo: (index: Int, fromSlideshow: Boolean) -> Unit = { _, _ -> },
) {
    val currentIndex by viewModel.currentIndex.collectAsState()
    val slideshowRunning by viewModel.slideshowRunning.collectAsState()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    // Während der Diashow wach bleiben - sonst schaltet Android nach seiner Wartezeit ohne
    // Tastendruck den eigenen Bildschirmschoner ein (StreamHubs eigener ist hier ohnehin aus).
    val view = LocalView.current
    DisposableEffect(slideshowRunning) {
        view.keepScreenOn = slideshowRunning
        onDispose { view.keepScreenOn = false }
    }

    // Automatischer Vorlauf alle 5s, solange die Diashow läuft - bricht ab, sobald
    // slideshowRunning auf false wechselt (Toggle) oder der Screen verlassen wird.
    // Ein Video in der Diashow: kurz das Standbild zeigen, dann abspielen - danach kommt der
    // Player mit laufender Diashow auf das nächste Foto zurück.
    LaunchedEffect(slideshowRunning, currentIndex) {
        if (slideshowRunning) {
            val current = viewModel.photos.getOrNull(currentIndex)
            if (current?.isVideo == true) {
                delay(1500)
                onPlayVideo(currentIndex, true)
            } else {
                delay(5000)
                viewModel.next()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> { viewModel.previous(); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { viewModel.next(); true }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        // Auf einem Video spielt OK das Video ab, sonst startet/hält es die Diashow.
                        if (viewModel.photos.getOrNull(currentIndex)?.isVideo == true) {
                            onPlayVideo(currentIndex, false)
                        } else {
                            viewModel.toggleSlideshow()
                        }
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val photo = viewModel.photos.getOrNull(currentIndex)
        if (photo != null) {
            AsyncImage(
                model = viewModel.buildImageUrl(photo.id),
                contentDescription = photo.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (photo.isVideo) {
                // Großes ▶ in der Mitte: das ist ein Video, kein Foto.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(120.dp)
                        .background(StreamHubColors.overlayScrim, CircleShape),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = "Video",
                        tint = Color.White,
                        modifier = Modifier.size(64.dp),
                    )
                }
            }
        }

        // Status als Pille am Sicherheitsrand statt nackter Text an der Bildkante.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = TvSafeArea.horizontal, bottom = TvSafeArea.vertical)
                .background(StreamHubColors.overlayScrim, StreamHubShapes.pill)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Icon(
                painter = painterResource(if (slideshowRunning) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            val isVideo = photo?.isVideo == true
            Text(
                text = "${currentIndex + 1} / ${viewModel.photos.size}  ·  " + when {
                    isVideo && slideshowRunning -> "Video startet gleich"
                    isVideo -> "Video" + (photo?.runtimeMs?.takeIf { it > 0 }?.let { " " + formatClipLength(it) } ?: "") +
                        "  ·  OK spielt es ab"
                    slideshowRunning -> "Diashow läuft"
                    else -> "OK startet die Diashow"
                },
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
        }
    }
}
