package tv.streamhub.feature.settings

import android.content.Context
import android.os.SystemClock
import android.view.Display
import androidx.media3.exoplayer.audio.AudioCapabilities
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.streamhub.core.player.AudioOutput
import tv.streamhub.core.player.AudioOutputMode
import tv.streamhub.core.player.DisplayModeSwitcher

/**
 * Was das Gerät kann: Bildmodi, HDR, Tonformate über HDMI, eigene Decoder und FFmpeg. Nie auf dem
 * Hauptthread und nie mitten in einer HDMI-Umschaltung - auf dem Fire TV blockiert dann jeder
 * Display-Aufruf ~6,6 s (siehe DisplayModeSwitcher). Während der Wiedergabe gibt es die Seite nicht.
 */
internal suspend fun deviceStatusLines(context: Context, display: Display?, audioOutput: AudioOutputMode): List<StatusLine> {
    val sinceSwitch = SystemClock.elapsedRealtime() - DisplayModeSwitcher.lastRequestAt
    if (DisplayModeSwitcher.lastRequestAt > 0 && sinceSwitch < DisplayModeSwitcher.SETTLE_MS) {
        delay(DisplayModeSwitcher.SETTLE_MS - sinceSwitch)
    }
    return withContext(Dispatchers.Default) {
        buildList {
            // Bildschirm: welche Modi Fire OS / Android der App anbietet - erklärt, ob 24 Hz möglich ist.
            display?.let { d ->
                val mode = d.mode
                val rates = d.supportedModes
                    .filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
                    .map { it.refreshRate }
                    .distinct()
                    .sortedDescending()
                    .joinToString(" / ") { formatHz(it) }
                add(StatusLine("Bildschirm", "${mode.physicalWidth}×${mode.physicalHeight} · ${formatHz(mode.refreshRate)} Hz · angeboten: $rates Hz"))
                add(StatusLine("HDR", describeHdr(d)))
            }

            val hdmi = AudioOutput.currentCapabilities(context)
            val passthrough = AudioOutput.passthroughNames(hdmi)
            // Ohne Meldung vom HDMI-Gerät setzt Media3 eine Standard-Kanalzahl ein - die sagt nichts.
            val channels = hdmi.maxChannelCount.takeIf { it != AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES.maxChannelCount }
            add(
                StatusLine(
                    "Ton über HDMI",
                    if (passthrough.isEmpty()) {
                        "nur PCM" + (channels?.let { " (bis $it Kanäle)" } ?: "") + " – Dolby/DTS dekodiert StreamHub selbst"
                    } else {
                        (listOf("PCM" + (channels?.let { " bis $it Kanäle" } ?: "")) + passthrough).joinToString(" · ")
                    },
                ),
            )
            add(StatusLine("Tonausgabe", "${audioOutput.label} – ${audioOutput.hint}"))
            if (audioOutput == AudioOutputMode.RECEIVER) {
                val remembered = AudioOutput.rememberedReceiverNames(context)
                add(
                    StatusLine(
                        "Receiver (gemerkt)",
                        remembered?.joinToString(" · ") ?: "noch nichts – HDMI hat bisher nur PCM gemeldet",
                        warn = remembered == null,
                    ),
                )
            }
            val device = AudioOutput.deviceDecoderNames()
            add(StatusLine("Decoder im Gerät", device.joinToString(" · ").ifEmpty { "keine für Dolby/DTS" }))
            val ffmpeg = AudioOutput.ffmpegInfo()
            add(
                if (ffmpeg == null) {
                    StatusLine("FFmpeg", "nicht geladen – Formate ohne Decoder bleiben stumm", warn = true)
                } else {
                    StatusLine("FFmpeg ${ffmpeg.first}", ffmpeg.second.joinToString(" · "))
                },
            )
        }
    }
}

/** "HDR10 · HLG · Dolby Vision · bis 1000 cd/m²" - was der Fernseher dem Gerät meldet. */
private fun describeHdr(display: Display): String {
    val caps = display.hdrCapabilities ?: return "keine Angabe"
    val types = caps.supportedHdrTypes.sorted().map { type ->
        when (type) {
            Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
            Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
            4 -> "HDR10+" // HDR_TYPE_HDR10_PLUS, erst ab API 29 als Konstante
            else -> "Typ $type"
        }
    }
    if (types.isEmpty()) return "kein HDR (der Fernseher meldet keins)"
    val luminance = caps.desiredMaxLuminance.takeIf { it > 0f && it < 100_000f }?.let { " · bis ${it.toInt()} cd/m²" }.orEmpty()
    return types.joinToString(" · ") + luminance
}

/** 59,94 bzw. 50 - zwei Stellen nur, wenn sie etwas sagen. */
private fun formatHz(rate: Float): String {
    val text = String.format(Locale.GERMANY, "%.2f", rate)
    return text.removeSuffix(",00")
}
