package tv.streamhub.core.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * Die Renderer des Players: Video mit eigener Bildraten-Messung ([ProbingVideoRenderer]), Ton nach
 * der Einstellung "Tonausgabe" ([AudioOutputMode]).
 *
 * Ton-Reihenfolge: durchreichen, was der HDMI-Ausgang annimmt (Media3 entscheidet das im
 * MediaCodecAudioRenderer) → Decoder des Geräts → FFmpeg. FFmpeg steht als Erweiterungs-Renderer
 * HINTER dem MediaCodec-Renderer (EXTENSION_RENDERER_MODE_ON): bei gleicher Eignung gewinnt der erste,
 * FFmpeg kommt also nur zum Zug, wenn weder Durchreichen noch ein Gerätedecoder geht - z. B. DTS am
 * Fernseher ohne Receiver oder E-AC3 auf der Shield, wenn HDMI nach dem Umschalten "nur PCM" meldet.
 */
@OptIn(UnstableApi::class)
class StreamHubRenderersFactory(
    context: Context,
    private val audioOutputMode: AudioOutputMode,
    /** Fähigkeiten, mit denen gerechnet wird - siehe [AudioOutput.effectiveCapabilities]. */
    private val audioCapabilities: AudioCapabilities,
    /** Dekodierten Ton nicht im Tunnel ausgeben, damit sich das Tempo ändern lässt - siehe [LiveReserve]. */
    private val adjustableSpeed: Boolean = false,
) : DefaultRenderersFactory(context) {
    /** Kommt auf dem Haupt-Thread an; null schaltet die Meldungen ab (Player freigegeben). */
    @Volatile var onFrameRate: ((Float) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        // Wie DefaultRenderersFactory, nur mit Messung. Video-Erweiterungen (der FFmpeg-Videodecoder ist
        // experimentell, VP9/AV1 als eigene Bibliothek) bleiben bewusst draußen - Bild macht die Hardware.
        out.add(
            ProbingVideoRenderer(
                context = context,
                codecAdapterFactory = codecAdapterFactory,
                mediaCodecSelector = mediaCodecSelector,
                allowedJoiningTimeMs = allowedVideoJoiningTimeMs,
                enableDecoderFallback = enableDecoderFallback,
                eventHandler = eventHandler,
                eventListener = eventListener,
            ) { fps -> mainHandler.post { onFrameRate?.invoke(fps) } },
        )
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val renderers = ArrayList<Renderer>()
        super.buildAudioRenderers(
            context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, renderers,
        )
        if (!adjustableSpeed) {
            out.addAll(renderers)
            return
        }
        renderers.mapTo(out) { renderer ->
            @Suppress("DEPRECATION")
            UntunneledAudioRenderer(renderer) { format -> !audioCapabilities.isPassthroughPlaybackSupported(format) }
        }
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink? =
        AudioOutput.buildSink(context, audioOutputMode, audioCapabilities, enableFloatOutput, enableAudioOutputPlaybackParams)
            ?: super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams)
}
