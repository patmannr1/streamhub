package tv.streamhub.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.core.designsystem.StreamHubShapes
import java.util.Locale

/** Ob die Stream-Info offen ist - über Senderwechsel hinweg (jeder Sender bekommt einen neuen Player). */
internal object StreamInfoState {
    var visible = false
}

/** Ein Schnappschuss für die Stream-Info, einmal pro Sekunde neu. */
internal data class StreamStats(
    val video: Format?,
    val measuredFps: Float?,
    val audio: Format?,
    val bandwidthBps: Long,
    /** Über Dispatcharr: was wirklich ankommt (bit/s, 0 = noch keine Messung) - null = nicht über Dispatcharr. */
    val flowBps: Long? = null,
    val bufferMs: Long,
    val droppedFrames: Int,
    val source: String,
    val displayHz: Float?,
    /** Passend zum Bild angefordert, vom Gerät aber nicht eingestellt (siehe DisplayModeSwitcher). */
    val refusedHz: Float? = null,
    /** "durchgereicht (Dolby Digital Plus)" bzw. "PCM 5.1, dekodiert mit FFmpeg" - null = noch kein Ton. */
    val audioOutput: String? = null,
    /** Dieser Player: "nicht gepuffert" bzw. "2× gepuffert (3,1 s)" (ReceptionMeter). */
    val reception: String? = null,
    /** Anbieterseite laut Abrufskript in Dispatcharr - nur bei Live über Dispatcharr. */
    val providerReception: String? = null,
)

/** Kasten oben rechts im Player: was gerade wirklich ankommt - für die Fehlersuche bei Ruckeln. */
@Composable
internal fun StreamInfoPanel(stats: StreamStats, modifier: Modifier = Modifier) {
    val lines = buildList {
        val video = stats.video
        add(
            "Bild" to if (video == null) {
                "–"
            } else {
                listOfNotNull(
                    "${video.width}×${video.height}".takeIf { video.width > 0 },
                    (stats.measuredFps ?: video.frameRate.takeIf { it > 0 })?.let { "${formatNumber(it)} fps" },
                    codecName(video.sampleMimeType),
                    formatBitrate(video.bitrate),
                ).joinToString(" · ")
            },
        )
        val audio = stats.audio
        add(
            "Ton" to if (audio == null) {
                "–"
            } else {
                listOfNotNull(
                    codecName(audio.sampleMimeType),
                    channelLabel(audio.channelCount),
                    audio.sampleRate.takeIf { it > 0 }?.let { "${it / 1000} kHz" },
                    audio.language?.takeIf { it.isNotBlank() && it != "und" }?.uppercase(),
                ).joinToString(" · ")
            },
        )
        stats.audioOutput?.let { add("Tonweg" to it) }
        val flow = stats.flowBps
        if (flow != null) {
            // Dispatcharr gibt den Strom im Sendetempo weiter - die Schätzung des Players sähe dort nur langsam aus.
            add("Datenfluss" to (formatBitrate(flow.toInt())?.let { "$it (gemessen, Sendetempo)" } ?: "–"))
        } else {
            add("Leitung" to (formatBitrate(stats.bandwidthBps.toInt())?.let { "$it (Schätzung)" } ?: "–"))
        }
        add("Puffer" to "${stats.bufferMs / 1000} s")
        stats.reception?.let { add("Empfang" to it) }
        stats.providerReception?.let { add("Anbieter" to it) }
        add("Verlorene Bilder" to stats.droppedFrames.toString())
        add("Quelle" to stats.source)
        stats.displayHz?.let { hz ->
            add("Fernseher" to "${formatNumber(hz)} Hz" + stats.refusedHz?.let { " (${formatNumber(it)} Hz lehnt das Gerät ab)" }.orEmpty())
        }
    }
    Column(
        modifier = modifier
            .widthIn(max = 420.dp)
            .background(Color.Black.copy(alpha = 0.72f), StreamHubShapes.field)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = "STREAM-INFO",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.12.em),
            color = MaterialTheme.colorScheme.primary,
        )
        lines.forEach { (label, value) ->
            Text(
                text = "$label: $value",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

private fun codecName(mime: String?): String? = when (mime) {
    null -> null
    MimeTypes.VIDEO_H264 -> "H.264"
    MimeTypes.VIDEO_H265 -> "H.265 (HEVC)"
    MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
    MimeTypes.VIDEO_VP9 -> "VP9"
    MimeTypes.VIDEO_AV1 -> "AV1"
    MimeTypes.AUDIO_AC3 -> "Dolby Digital"
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus"
    MimeTypes.AUDIO_AAC -> "AAC"
    MimeTypes.AUDIO_MPEG -> "MP3"
    MimeTypes.AUDIO_MPEG_L2 -> "MP2"
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
    MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
    MimeTypes.AUDIO_OPUS -> "Opus"
    else -> mime.substringAfter('/').uppercase(Locale.ROOT)
}

private fun channelLabel(channels: Int): String? = when (channels) {
    Format.NO_VALUE, 0 -> null
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$channels Kanäle"
}

private fun formatBitrate(bps: Int): String? =
    bps.takeIf { it > 0 }?.let { String.format(Locale.GERMANY, "%.1f Mbit/s", it / 1_000_000f) }

private fun formatNumber(value: Float): String =
    if (value % 1f < 0.01f) value.toInt().toString() else String.format(Locale.GERMANY, "%.2f", value)
