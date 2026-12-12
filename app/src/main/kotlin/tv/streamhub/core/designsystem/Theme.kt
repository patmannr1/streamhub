package tv.streamhub.core.designsystem

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StreamHubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StreamHubColorScheme,
        shapes = StreamHubShapes.material,
        typography = StreamHubTypography,
        content = content,
    )
}

/**
 * Overscan-Sicherheitsrand: Fernseher schneiden typisch ~5 % des Bildes ab (Google-TV-Richtlinie:
 * 48/27 dp bei 960×540 dp). Bilder dürfen darüber hinaus bluten, Text und Bedienelemente nicht.
 * Achtung: adb-Screenshots zeigen Overscan NICHT - nur der echte Fernseher.
 */
object TvSafeArea {
    val horizontal = 48.dp
    val vertical = 28.dp
    val contentPadding = PaddingValues(horizontal = horizontal, vertical = vertical)
}

fun Modifier.tvSafePadding(): Modifier = padding(horizontal = TvSafeArea.horizontal, vertical = TvSafeArea.vertical)

/** "HH:mm", springt exakt zum Minutenwechsel. Kein java.time: minSdk 24 ohne Desugaring. */
@Composable
fun rememberClock(): State<String> {
    val format = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    val time = remember { mutableStateOf(format.format(Date())) }
    LaunchedEffect(Unit) {
        while (isActive) {
            val now = System.currentTimeMillis()
            time.value = format.format(Date(now))
            delay(60_000 - now % 60_000 + 50)
        }
    }
    return time
}
