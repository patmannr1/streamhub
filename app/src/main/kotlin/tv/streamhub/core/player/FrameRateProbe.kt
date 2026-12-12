package tv.streamhub.core.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import kotlin.math.abs

/**
 * So viele Bilder fließen in eine Messung ein - bei 25 Bildern pro Sekunde knapp 1,3 s. Bis dahin
 * läuft das Bild noch mit der alten Rate, deshalb so kurz wie möglich.
 */
private const val PROBE_FRAMES = 32

/**
 * Misst die Bildrate des laufenden Videos an den Zeitstempeln der Bilder, die in den Decoder gehen.
 *
 * Selbst gemessen, weil ExoPlayer bei MPEG-TS (alle Live-Sender) keine Bildrate ins Format schreibt
 * und die Ausgabeseite (VideoFrameMetadataListener) im Tunneling-Betrieb, den der Player nutzt, gar
 * nichts meldet. Der Eingang liefert immer - nur in Decodier-Reihenfolge (B-Frames), deshalb werden
 * die Zeitstempel vor dem Auswerten sortiert. Eingebaut über [StreamHubRenderersFactory].
 */
@OptIn(UnstableApi::class)
internal class ProbingVideoRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    allowedJoiningTimeMs: Long,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: VideoRendererEventListener,
    /** Läuft auf dem Wiedergabe-Thread. */
    private val report: (Float) -> Unit,
) : MediaCodecVideoRenderer(
    context,
    codecAdapterFactory,
    mediaCodecSelector,
    allowedJoiningTimeMs,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
) {
    private val timestampsUs = LongArray(PROBE_FRAMES)
    private var collected = 0
    private var lastReported = 0f

    override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
        super.onQueueInputBuffer(buffer)
        if (collected >= PROBE_FRAMES) return
        timestampsUs[collected++] = buffer.timeUs
        if (collected < PROBE_FRAMES) return
        val fps = estimateFrameRate(timestampsUs) ?: return
        // Nach einem Sprung wird neu gemessen - meist mit demselben Ergebnis, das nicht noch einmal
        // gemeldet werden muss.
        if (abs(fps - lastReported) > 0.005f) {
            lastReported = fps
            report(fps)
        }
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
        // Läuft auch beim Start. Nach einem Sprung gehören die alten Zeitstempel nicht mehr dazu.
        collected = 0
    }
}

/**
 * Bilder pro Sekunde aus einer Folge von Zeitstempeln (beliebige Reihenfolge); null, wenn die Folge
 * keinen gleichmäßigen Takt hat. Lücken durch fehlende Bilder und doppelte Zeitstempel (zwei
 * Halbbilder mit einer Zeit) fallen über den Abstand zum Median heraus.
 */
internal fun estimateFrameRate(timestampsUs: LongArray): Float? {
    val deltas = timestampsUs.sorted().zipWithNext { a, b -> b - a }.filter { it > 0 }
    if (deltas.size < PROBE_FRAMES / 2) return null
    val median = deltas.sorted()[deltas.size / 2]
    val regular = deltas.filter { abs(it - median) <= median / 5 }
    if (regular.size < deltas.size / 2) return null
    // Mittelwert statt Median: der Takt von 23,976 hat keine glatten Mikrosekunden, erst der
    // Durchschnitt trennt ihn sicher von 24.
    return (1_000_000.0 / regular.average()).toFloat()
}
