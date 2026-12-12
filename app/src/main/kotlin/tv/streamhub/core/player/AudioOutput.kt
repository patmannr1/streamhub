package tv.streamhub.core.player

import android.content.Context
import android.media.MediaCodecList
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider

/**
 * Wohin der Ton geht - je Gerät in den Einstellungen. Was das HDMI-Gerät nicht annimmt, dekodiert
 * StreamHub selbst: zuerst mit einem Decoder des Geräts, sonst mit FFmpeg (DTS, TrueHD …).
 */
enum class AudioOutputMode(val label: String, val hint: String) {
    AUTO("Automatisch", "durchreichen, was Receiver bzw. Fernseher annehmen, den Rest hier dekodieren"),
    RECEIVER("Receiver", "Dolby und DTS durchreichen, auch wenn HDMI beim Umschalten kurz aussetzt"),
    TV("Fernseher", "alles hier dekodieren und als PCM ausgeben (Stereo bzw. 5.1)"),
    ;

    companion object {
        fun parse(value: String?): AudioOutputMode = entries.firstOrNull { it.name == value } ?: AUTO
    }
}

/** Dolby- und DTS-Formate, die per HDMI durchgereicht werden können - Reihenfolge = Anzeige. */
internal val PASSTHROUGH_ENCODINGS = intArrayOf(
    C.ENCODING_AC3,
    C.ENCODING_E_AC3,
    C.ENCODING_E_AC3_JOC,
    C.ENCODING_DTS,
    C.ENCODING_DTS_HD,
    C.ENCODING_DOLBY_TRUEHD,
)

@OptIn(UnstableApi::class)
object AudioOutput {

    /** Was der HDMI-Ausgang gerade meldet. Ein Bericht mit Dolby/DTS wird als Receiver-Stand gemerkt. */
    fun currentCapabilities(context: Context): AudioCapabilities =
        AudioCapabilities.getCapabilities(context).also { rememberReceiver(context, it) }

    /**
     * Womit der Player rechnet: Automatisch = was HDMI meldet; Receiver = dasselbe, solange HDMI
     * Dolby/DTS meldet, sonst der zuletzt gemerkte Stand (nach dem Umschalten der Bildrate meldet
     * HDMI eine Sekunde lang "nur PCM"); Fernseher = nur PCM, durchgereicht wird nichts.
     */
    fun effectiveCapabilities(context: Context, mode: AudioOutputMode, current: AudioCapabilities): AudioCapabilities =
        when (mode) {
            AudioOutputMode.AUTO -> current
            AudioOutputMode.RECEIVER -> if (current.hasPassthrough()) current else rememberedReceiver(context) ?: current
            AudioOutputMode.TV -> AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES
        }

    /** null = Media3-Standard (Automatisch). */
    fun buildSink(
        context: Context,
        mode: AudioOutputMode,
        capabilities: AudioCapabilities,
        enableFloatOutput: Boolean,
        enablePlaybackParams: Boolean,
    ): AudioSink? = when (mode) {
        AudioOutputMode.AUTO -> null
        AudioOutputMode.TV -> DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enablePlaybackParams)
            .setAudioOutputProvider(PcmOnlyAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context).build()))
            .build()
        // Ohne Context, mit festen Fähigkeiten: dann hört die Ausgabe nicht auf HDMI-Meldungen und
        // fällt nach einem Schreibfehler nicht auf "nur PCM" zurück (beides tut sie mit Context).
        // Der Preis: ist der Receiver wirklich aus, kommt kein Ton - dafür gibt es "Automatisch".
        @Suppress("DEPRECATION")
        AudioOutputMode.RECEIVER -> DefaultAudioSink.Builder()
            .setAudioCapabilities(capabilities)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enablePlaybackParams)
            .build()
    }

    /** "Dolby Digital, Dolby Digital Plus, DTS" - leer = nur PCM. */
    fun passthroughNames(capabilities: AudioCapabilities): List<String> =
        PASSTHROUGH_ENCODINGS.filter { capabilities.supportsEncoding(it) }.map { encodingName(it) }

    /** Was zuletzt mit Dolby/DTS gemeldet wurde - damit rechnet "Receiver", wenn HDMI gerade nur PCM meldet. */
    fun rememberedReceiverNames(context: Context): List<String>? = rememberedReceiver(context)?.let { passthroughNames(it) }

    /** Dolby-/DTS-Formate, für die das Gerät selbst einen Decoder hat (MediaCodec). */
    fun deviceDecoderNames(): List<String> {
        val decoders = runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder } }
            .getOrDefault(emptyList())
        return DECODABLE_MIMES.filter { (mime, _) ->
            decoders.any { info -> info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
        }.map { it.second }
    }

    /** FFmpeg-Version und was sie dekodiert; null = Bibliothek nicht ladbar. */
    fun ffmpegInfo(): Pair<String, List<String>>? {
        if (!runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)) return null
        val names = DECODABLE_MIMES.filter { FfmpegLibrary.supportsFormat(it.first) }.map { it.second }
        return FfmpegLibrary.getVersion().orEmpty() to names
    }

    /** FFmpeg-Decoder melden sich als "ffmpeg<Version>-<Codec>", Gerätedecoder mit ihrem MediaCodec-Namen. */
    fun isSoftwareDecoder(decoderName: String?): Boolean = decoderName?.startsWith("ffmpeg", ignoreCase = true) == true

    /** Für die Stream-Info: was gerade zum HDMI-Ausgang geht und wer dekodiert. */
    fun describeOutput(config: AudioSink.AudioTrackConfig?, decoderName: String?, mode: AudioOutputMode): String? {
        config ?: return null
        val path = if (Util.isEncodingLinearPcm(config.encoding)) {
            val channels = when (val count = Integer.bitCount(config.channelConfig)) {
                1 -> "Mono"
                2 -> "Stereo"
                6 -> "5.1"
                8 -> "7.1"
                else -> "$count Kanäle"
            }
            val by = when {
                decoderName == null -> ""
                isSoftwareDecoder(decoderName) -> ", dekodiert mit FFmpeg"
                else -> ", dekodiert vom Gerät"
            }
            "PCM $channels$by"
        } else {
            "durchgereicht (${encodingName(config.encoding)})"
        }
        return "$path · ${mode.label}"
    }

    private fun AudioCapabilities.hasPassthrough() = PASSTHROUGH_ENCODINGS.any { supportsEncoding(it) }

    private fun prefs(context: Context) = context.getSharedPreferences("audio_output", Context.MODE_PRIVATE)

    private fun rememberReceiver(context: Context, capabilities: AudioCapabilities) {
        if (!capabilities.hasPassthrough()) return
        val encodings = PASSTHROUGH_ENCODINGS.filter { capabilities.supportsEncoding(it) }.joinToString(",")
        val prefs = prefs(context)
        if (prefs.getString(KEY_ENCODINGS, null) == encodings && prefs.getInt(KEY_CHANNELS, 0) == capabilities.maxChannelCount) return
        prefs.edit().putString(KEY_ENCODINGS, encodings).putInt(KEY_CHANNELS, capabilities.maxChannelCount).apply()
    }

    private fun rememberedReceiver(context: Context): AudioCapabilities? {
        val prefs = prefs(context)
        val encodings = prefs.getString(KEY_ENCODINGS, null)?.split(',')?.mapNotNull { it.toIntOrNull() } ?: return null
        if (encodings.isEmpty()) return null
        return AudioCapabilities(
            (listOf(C.ENCODING_PCM_16BIT) + encodings).toIntArray(),
            prefs.getInt(KEY_CHANNELS, 8).coerceAtLeast(2),
        )
    }

    private const val KEY_ENCODINGS = "receiver_encodings"
    private const val KEY_CHANNELS = "receiver_max_channels"
}

/** Ton-Formate für die Statusseite, Reihenfolge = Anzeige. */
private val DECODABLE_MIMES = listOf(
    MimeTypes.AUDIO_AC3 to "Dolby Digital",
    MimeTypes.AUDIO_E_AC3 to "Dolby Digital Plus",
    MimeTypes.AUDIO_E_AC3_JOC to "Dolby Atmos (DD+)",
    MimeTypes.AUDIO_TRUEHD to "Dolby TrueHD",
    MimeTypes.AUDIO_DTS to "DTS",
    MimeTypes.AUDIO_DTS_HD to "DTS-HD",
    MimeTypes.AUDIO_AAC to "AAC",
    MimeTypes.AUDIO_FLAC to "FLAC",
    MimeTypes.AUDIO_OPUS to "Opus",
)

internal fun encodingName(encoding: Int): String = when (encoding) {
    C.ENCODING_AC3 -> "Dolby Digital"
    C.ENCODING_E_AC3 -> "Dolby Digital Plus"
    C.ENCODING_E_AC3_JOC -> "Dolby Atmos"
    C.ENCODING_DTS -> "DTS"
    C.ENCODING_DTS_HD -> "DTS-HD"
    C.ENCODING_DOLBY_TRUEHD -> "Dolby TrueHD"
    else -> "Format $encoding"
}

/**
 * Für "Fernseher": meldet jedes nicht-PCM-Format als nicht annehmbar. Dann reicht der Player nichts
 * durch, sondern dekodiert mit dem Gerät bzw. FFmpeg und gibt PCM aus - so viele Kanäle, wie der
 * Fernseher nimmt (mehr mischt Android selbst herunter).
 */
@OptIn(UnstableApi::class)
private class PcmOnlyAudioOutputProvider(delegate: AudioOutputProvider) : ForwardingAudioOutputProvider(delegate) {
    override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.FormatSupport =
        if (formatConfig.format.sampleMimeType == MimeTypes.AUDIO_RAW) {
            super.getFormatSupport(formatConfig)
        } else {
            AudioOutputProvider.FormatSupport.UNSUPPORTED
        }
}
