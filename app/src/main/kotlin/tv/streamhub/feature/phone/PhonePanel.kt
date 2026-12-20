package tv.streamhub.feature.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.streamhub.core.designsystem.LoadingSpinner
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.phone.LanAddress
import tv.streamhub.core.phone.PhonePages
import tv.streamhub.core.phone.PhoneServer
import tv.streamhub.core.phone.QrCode

sealed interface PhoneLink {
    data object Starting : PhoneLink

    /** Der Fernseher hat keine Adresse im Heimnetz (WLAN noch nicht verbunden o. ä.) - es wird weiter versucht. */
    data object NoNetwork : PhoneLink

    /** [contacted]: ein Handy hat die Seite geöffnet. */
    data class Ready(val url: String, val contacted: Boolean) : PhoneLink
}

/**
 * Handy-Seite anbieten, solange dieser Bildschirm offen und die App im Vordergrund ist. Nach Home und
 * zurück gibt es einen neuen Code - der alte gilt dann nicht mehr.
 */
@Composable
fun rememberPhoneLink(pages: PhonePages): PhoneLink {
    var link by remember(pages) { mutableStateOf<PhoneLink>(PhoneLink.Starting) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pages, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val running = arrayOfNulls<PhoneServer>(1)
            try {
                while (running[0] == null) {
                    // NonCancellable: ein Server, der gerade noch aufging, muss unten auch wieder zu.
                    withContext(Dispatchers.IO + NonCancellable) {
                        running[0] = LanAddress.find()?.let { runCatching { PhoneServer.start(it, pages) }.getOrNull() }
                    }
                    if (running[0] == null) {
                        link = PhoneLink.NoNetwork
                        delay(RETRY_MS)
                    }
                }
                running[0]?.let { server -> server.contacted.collect { link = PhoneLink.Ready(server.url, it) } }
            } finally {
                running[0]?.finish()
                link = PhoneLink.Starting
            }
        }
    }
    // Wer am Handy tippt, drückt keine Taste am Fernseher - der soll dabei nicht einschlafen.
    val view = LocalView.current
    val contacted = (link as? PhoneLink.Ready)?.contacted == true
    DisposableEffect(contacted) {
        view.keepScreenOn = contacted
        onDispose { view.keepScreenOn = false }
    }
    return link
}

/** QR-Code mit Erklärung. [hint] = was man dort tun kann, [connectedText] = sobald das Handy die Seite offen hat. */
@Composable
fun PhonePanel(link: PhoneLink, title: String, hint: String, connectedText: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.width(PANEL_WIDTH), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        when (link) {
            PhoneLink.Starting -> Box(modifier = Modifier.size(CODE_SIZE), contentAlignment = Alignment.Center) { LoadingSpinner() }
            PhoneLink.NoNetwork -> Text(
                text = "Dafür muss der Fernseher mit dem Heimnetz verbunden sein. Sobald er es ist, erscheint hier ein Code.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is PhoneLink.Ready -> {
                QrCodeImage(link.url, modifier = Modifier.size(CODE_SIZE))
                Text(
                    text = if (link.contacted) connectedText else hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (link.contacted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = link.url.removePrefix("http://"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun QrCodeImage(text: String, modifier: Modifier = Modifier) {
    val code = remember(text) { QrCode.of(text) }
    Canvas(
        modifier = modifier
            .background(Color.White, StreamHubShapes.field)
            .semantics { contentDescription = "QR-Code für das Handy" },
    ) {
        val fields = code.size + 2 * QrCode.QUIET
        // Ganze Pixel je Feld - sonst entstehen feine helle Fugen.
        val field = floor(size.minDimension / fields)
        val start = floor((size.minDimension - field * code.size) / 2)
        for (y in 0 until code.size) {
            for (x in 0 until code.size) {
                if (code.isDark(x, y)) drawRect(Color.Black, Offset(start + x * field, start + y * field), Size(field, field))
            }
        }
    }
}

/** Breite der Spalte - für die Aufteilung neben Formularen (siehe SetupScreen). */
val PANEL_WIDTH = 216.dp
private val CODE_SIZE = 200.dp
private const val RETRY_MS = 3_000L
