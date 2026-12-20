package tv.streamhub.core.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * Wie lange Live nach einem Hänger zusätzlich wartet, obwohl der Vorrat schon reicht.
 *
 * Der Anbieter zeigt immer nur das jüngste Stück: Vorrat über ein Stück hinaus gibt es nur, wenn das Bild einen Moment
 * länger steht. Ging es sofort weiter, lief der Player dem Anbieter hart auf den Fersen und stand beim nächsten kaum
 * verspäteten Stück wieder. Simuliert (3 % der Stücke verspätet): 6 statt 19 Halte je Stunde, Standzeit 54 statt 49 s.
 *
 * Erster Hänger: [stepMs], jeder weitere innerhalb von [forgetMs] eine Stufe mehr, höchstens [maxMs].
 */
internal class ResumeDelay(
    private val stepMs: Long = 3_000,
    private val maxMs: Long = 9_000,
    private val forgetMs: Long = 10 * 60_000,
) {
    private var enoughSince: Long? = null
    private var level = 0
    private var lastStallAt = 0L

    /** [enough] = der normale Vorrat nach einem Hänger ist da, [spareMs] = so viel liegt darüber hinaus bereit. */
    fun mayResume(enough: Boolean, spareMs: Long, now: Long): Boolean {
        if (!enough) {
            enoughSince = null
            return false
        }
        val since = enoughSince ?: now.also {
            level = if (level > 0 && now - lastStallAt < forgetMs) level + 1 else 1
            lastStallAt = now
            enoughSince = now
        }
        val wait = minOf(level * stepMs, maxMs)
        return now - since >= wait || spareMs >= wait
    }
}

/**
 * Vorrat für Live: startet sofort, geht nach einem Hänger aber erst mit [rebufferMs] Vorrat weiter - und bei Anbietern,
 * die immer nur ein Stück zeigen ([thinList]), nach einer kurzen Extrapause ([ResumeDelay]). Sonst wie
 * [DefaultLoadControl].
 */
@OptIn(UnstableApi::class)
class LiveLoadControl(
    private val rebufferMs: Int,
    maxBufferMs: Int,
    startMs: Int,
    targetBufferBytes: Int,
    private val thinList: () -> Boolean,
) : DefaultLoadControl(
    DefaultAllocator(true, DEFAULT_BUFFER_SEGMENT_SIZE),
    /* minBufferMs, auch für lokale Wiedergabe = */ rebufferMs, rebufferMs,
    /* maxBufferMs = */ maxBufferMs, maxBufferMs,
    /* bufferForPlaybackMs = */ startMs, startMs,
    /* bufferForPlaybackAfterRebufferMs = */ rebufferMs, rebufferMs,
    targetBufferBytes,
    /* prioritizeTimeOverSizeThresholds = */ false, false,
    /* backBufferDurationMs = */ 0,
    /* retainBackBufferFromKeyframe = */ false,
) {
    private val delay = ResumeDelay()

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val enough = super.shouldStartPlayback(parameters)
        if (!parameters.rebuffering || !thinList()) return enough
        return delay.mayResume(enough, parameters.bufferedDurationUs / 1000 - rebufferMs, SystemClock.elapsedRealtime())
    }

    private companion object {
        /** Wie C.DEFAULT_BUFFER_SEGMENT_SIZE. */
        const val DEFAULT_BUFFER_SEGMENT_SIZE = 64 * 1024
    }
}
