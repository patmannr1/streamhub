package tv.streamhub.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import tv.streamhub.core.livetv.ChannelGrouping

/**
 * Senderlogo mit Kürzel als Ersatz - wenn der Anbieter keins liefert ODER die Adresse nicht lädt.
 * Vorher blieb bei kaputten Adressen (z. B. die DAZN-Event-Sender) ein leeres weißes Kästchen.
 *
 * [onLight]: das Logo sitzt auf einer hellen Fläche (Senderliste im Player, Programmraster) - dann
 * dunkle Schrift ohne eigenen Hintergrund; sonst ein goldener Grund wie bei den Kacheln.
 */
@Composable
fun ChannelLogo(url: String?, name: String, modifier: Modifier = Modifier, onLight: Boolean = false) {
    var failed by remember(url) { mutableStateOf(false) }
    if (!url.isNullOrBlank() && !failed) {
        AsyncImage(
            model = url,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            onError = { failed = true },
            modifier = modifier,
        )
        return
    }
    val text = channelInitials(name)
    BoxWithConstraints(
        modifier = if (onLight) modifier else modifier.background(MaterialTheme.colorScheme.primaryContainer, StreamHubShapes.field),
        contentAlignment = Alignment.Center,
    ) {
        // So groß, wie es in die Fläche passt: "N" füllt sie, "DAZN 1" wird kleiner.
        val fontSize = with(LocalDensity.current) {
            minOf(maxWidth.toPx() / (text.length * 0.62f + 0.6f), maxHeight.toPx() * 0.5f).toSp()
        }
        Text(
            text = text,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            color = if (onLight) Color.Black else MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

private val QUALITY_WORDS = setOf("HD", "FHD", "UHD", "SD", "4K", "HEVC", "RAW")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

/**
 * "DAZN Event NHL 1" → "DAZN 1", "Crime+Investigation HD" → "CI", "DE: NRWision" → "N".
 * Ohne Länderkürzel und Qualitätszusatz; kurze Großbuchstaben-Namen bleiben ganz, sonst die
 * Anfangsbuchstaben von bis zu drei Wörtern; eine Nummer am Ende kommt dazu.
 */
fun channelInitials(name: String): String {
    val words = ChannelGrouping.baseName(name).substringAfter(": ")
        .split(NON_WORD)
        .filter { it.isNotBlank() && it.uppercase() !in QUALITY_WORDS }
    if (words.isEmpty()) return name.take(1).uppercase()
    val first = words.first()
    val number = words.last().takeIf { words.size > 1 && it.length <= 3 && it.all(Char::isDigit) }
    val nameWords = if (number != null) words.dropLast(1) else words
    val head = if (first.length <= 4 && first == first.uppercase()) {
        first
    } else {
        nameWords.take(3).joinToString("") { it.take(1) }.uppercase()
    }
    return if (number != null) "$head $number" else head
}
