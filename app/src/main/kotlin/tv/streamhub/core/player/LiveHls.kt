package tv.streamhub.core.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource

/** Live-Adresse eines Xtream-Senders: /live/{benutzer}/{passwort}/{id}.ts */
private val LIVE_TS_URL = Regex("""(/live/[^/]+/[^/]+/\d+)\.ts$""")

private val TARGET_DURATION = Regex("""#EXT-X-TARGETDURATION:(\d+)""")

/**
 * So lange wartet der Player höchstens, bis er die Liste neu holt (bei unveränderter Liste die
 * Hälfte). Die Stücke des Anbieters dauern 8,7-10,6 s - mit 5 s verpasst er keins.
 */
private const val MAX_TARGET_DURATION_S = 5

/**
 * Live-Sender über HLS statt über die .ts-Adresse. Unter .ts liefert der Anbieter (seit Anfang
 * Oktober 2026) nur noch Stücke von ~30 s und schließt dann die Verbindung - der Player hing an jeder
 * Naht, holte neu und bekam überlappende Sekunden: Ruckeln, Rücksprung, Wiederholung. Bei HLS sind
 * die Stücke durchnummeriert, dort gibt es weder Lücken noch Doppel.
 *
 * Eine Eigenheit des Anbieters muss ausgeglichen werden: seine Liste enthält immer nur EIN Stück.
 * ExoPlayer holt sie nach einer Änderung erst nach einer vollen Zieldauer (10 s) wieder - bei Stücken
 * unter 10 s rückt die Liste dann gelegentlich zwei weiter, das dazwischen ist weg, und der Player
 * muss vorspringen (BehindLiveWindowException). Deshalb wird die Zieldauer beim Einlesen gekürzt.
 *
 * Archiv-Adressen (/timeshift/) bleiben, wie sie sind: die kommen als ganze Datei. null = keine
 * Live-Adresse, dann spielt der Aufrufer die Adresse direkt.
 */
@OptIn(UnstableApi::class)
fun liveHlsMediaSource(context: Context, streamUrl: String): MediaSource? {
    if (!LIVE_TS_URL.containsMatchIn(streamUrl)) return null
    val item = MediaItem.Builder()
        .setUri(streamUrl.replace(LIVE_TS_URL, "$1.m3u8"))
        .setMimeType(MimeTypes.APPLICATION_M3U8)
        // Kein Aufholen über das Tempo: mit Dolby-Durchleitung geht nur 1,0, und bei einem Stück in
        // der Liste gibt es nichts, worauf man sich einpendeln könnte.
        .setLiveConfiguration(
            MediaItem.LiveConfiguration.Builder()
                .setMinPlaybackSpeed(1f)
                .setMaxPlaybackSpeed(1f)
                .build(),
        )
        .build()
    val upstream = DefaultDataSource.Factory(context)
    return HlsMediaSource.Factory { dataType ->
        if (dataType == C.DATA_TYPE_MANIFEST) {
            ShortTargetDurationDataSource(upstream.createDataSource())
        } else {
            upstream.createDataSource()
        }
    }.createMediaSource(item)
}

/** Liest eine HLS-Liste ganz ein und kürzt dabei EXT-X-TARGETDURATION (siehe oben). */
@OptIn(UnstableApi::class)
private class ShortTargetDurationDataSource(private val upstream: DataSource) : DataSource {
    private var data: ByteArray? = null
    private var readPosition = 0

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        upstream.open(dataSpec)
        val text = String(DataSourceUtil.readToEnd(upstream), Charsets.UTF_8)
        val bytes = TARGET_DURATION.replace(text) { match ->
            "#EXT-X-TARGETDURATION:${minOf(match.groupValues[1].toInt(), MAX_TARGET_DURATION_S)}"
        }.toByteArray(Charsets.UTF_8)
        data = bytes
        readPosition = 0
        return bytes.size.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytes = data ?: return C.RESULT_END_OF_INPUT
        if (length == 0) return 0
        if (readPosition >= bytes.size) return C.RESULT_END_OF_INPUT
        val count = minOf(length, bytes.size - readPosition)
        System.arraycopy(bytes, readPosition, buffer, offset, count)
        readPosition += count
        return count
    }

    // Die Adresse NACH der Weiterleitung: gegen sie löst der Player die relativen Stück-Pfade auf.
    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        data = null
        upstream.close()
    }
}
