package tv.streamhub.core.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioCapabilities
import java.util.Locale

/**
 * Wählt die "beste" Tonspur - ExoPlayers DefaultTrackSelector bewertet das Default-Flag einer
 * Spur VOR Kanalzahl und Bitrate und kennt keine Option, es zu ignorieren. Bei MKV/MP4 mit
 * "Deutsch AAC Stereo (Default)" + "Deutsch AC3 5.1" gewänne sonst immer die Stereo-Spur.
 *
 * Rangfolge: Sprache (siehe [TrackLanguages]) ≫ Kanalzahl ≫ Passthrough-fähiges Format,
 * das der HDMI-Sink laut [AudioCapabilities] auch annimmt ≫ Bitrate ≫ Abtastrate. Die Fähigkeiten
 * kommen schon nach der Einstellung "Tonausgabe" zugeschnitten an ([AudioOutput.effectiveCapabilities]):
 * bei "Fernseher" nur PCM, dann zählt kein Format als durchreichbar.
 *
 * Spuren, die nicht durchgehen, sind trotzdem abspielbar - DTS/TrueHD dekodiert notfalls FFmpeg.
 */
object AudioTrackPolicy {

    fun pickBest(
        tracks: Tracks,
        capabilities: AudioCapabilities,
        languages: TrackLanguages,
    ): TrackSelectionOverride? {
        var best: TrackSelectionOverride? = null
        var bestScore = Long.MIN_VALUE
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (index in 0 until group.length) {
                if (!group.isTrackSupported(index)) continue
                val score = score(group.getTrackFormat(index), capabilities, languages)
                if (score > bestScore) {
                    bestScore = score
                    best = TrackSelectionOverride(group.mediaTrackGroup, index)
                }
            }
        }
        return best
    }

    private fun score(format: Format, capabilities: AudioCapabilities, languages: TrackLanguages): Long {
        var score = languages.audioRank(normalizedLanguage(format)) * 1_000_000_000L
        if (format.channelCount > 0) score += format.channelCount * 10_000_000L
        val encoding = MimeTypes.getEncoding(format.sampleMimeType.orEmpty(), format.codecs)
        if (encoding in PASSTHROUGH_ENCODINGS && capabilities.supportsEncoding(encoding)) score += 5_000_000L
        if (format.bitrate > 0) score += format.bitrate / 1000L
        if (format.sampleRate > 0) score += format.sampleRate / 1000L
        return score
    }

    /** "Deutsch · Dolby Digital 5.1 · 448 kbit/s" - für das Ton-Menü im Player. */
    fun describe(format: Format): String {
        val parts = mutableListOf<String>()
        parts += languageName(format)
        codecName(format)?.let { parts += it }
        channelsName(format.channelCount)?.let { parts += it }
        if (format.bitrate > 0) parts += "${format.bitrate / 1000} kbit/s"
        return parts.joinToString(" · ")
    }

    fun describeText(format: Format): String {
        val parts = mutableListOf(languageName(format))
        format.label?.takeIf { it.isNotBlank() && !it.equals(parts[0], ignoreCase = true) }?.let { parts += it }
        if (format.selectionFlags and C.SELECTION_FLAG_FORCED != 0) parts += "erzwungen"
        return parts.joinToString(" · ")
    }

    /** Sprache der laufenden Tonspur; null = keine oder ohne Angabe. */
    fun selectedLanguage(tracks: Tracks): String? {
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (index in 0 until group.length) if (group.isTrackSelected(index)) return normalizedLanguage(group.getTrackFormat(index))
        }
        return null
    }

    private fun normalizedLanguage(format: Format): String? =
        format.language?.let { Util.normalizeLanguageCode(it) }?.substringBefore('-')?.takeIf { it != "und" }

    private fun languageName(format: Format): String {
        val code = normalizedLanguage(format) ?: return "Unbekannte Sprache"
        val name = Locale(code).getDisplayLanguage(Locale.GERMAN)
        return if (name.isBlank() || name == code) code.uppercase() else name
    }

    private fun codecName(format: Format): String? = when (format.sampleMimeType) {
        MimeTypes.AUDIO_AC3 -> "Dolby Digital"
        MimeTypes.AUDIO_E_AC3 -> "Dolby Digital Plus"
        MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Atmos"
        MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
        MimeTypes.AUDIO_DTS -> "DTS"
        MimeTypes.AUDIO_DTS_HD -> "DTS-HD"
        MimeTypes.AUDIO_DTS_X -> "DTS:X"
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_MPEG -> "MP3"
        MimeTypes.AUDIO_MPEG_L2 -> "MP2"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_VORBIS -> "Vorbis"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        MimeTypes.AUDIO_RAW -> "PCM"
        null -> null
        else -> format.sampleMimeType?.substringAfter("audio/")?.uppercase()
    }

    private fun channelsName(channelCount: Int): String? = when (channelCount) {
        Format.NO_VALUE, 0 -> null
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "$channelCount Kanäle"
    }
}
