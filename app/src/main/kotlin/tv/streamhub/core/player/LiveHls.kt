package tv.streamhub.core.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.UriUtil
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicReference

/** Live-Adresse eines Xtream-Senders: /live/{benutzer}/{passwort}/{id}.ts */
private val LIVE_TS_URL = Regex("""(/live/[^/]+/[^/]+/\d+)\.ts$""")

/** Anhängsel, mit dem der Player auf "Liste ab diesem Stück" wartet (CAN-BLOCK-RELOAD, siehe [LiveWindow.render]). */
private const val BLOCKING_RELOAD_PARAM = "_HLS_msn"

/** Nachfragen nach der ersten Liste: hängt der Server, lieber abbrechen und gleich noch einmal fragen. */
private const val QUICK_TIMEOUT_MS = 4_000

/**
 * Live-Sender über HLS statt über die .ts-Adresse. Unter .ts liefert der Anbieter (seit Anfang
 * Oktober 2026) nur noch Stücke von ~30 s und schließt dann die Verbindung - der Player hing an jeder
 * Naht, holte neu und bekam überlappende Sekunden: Ruckeln, Rücksprung, Wiederholung. Bei HLS sind
 * die Stücke durchnummeriert, dort gibt es weder Lücken noch Doppel.
 *
 * Eine Eigenheit des Anbieters muss ausgeglichen werden: seine Liste enthält immer nur EIN Stück, meist
 * ~10 s lang, auf manchen Servern nur ~1 s. ExoPlayer holt sie viel zu selten, verpasst Stücke, bricht ab
 * (BehindLiveWindowException, PlaylistStuckException) und verbindet neu - am 20.12.2026 auf der Shield 15×
 * in sechs Minuten. Seit 0.9.20 fragt deshalb [LiveFeed] selbst im passenden Takt nach, sammelt die Stücke
 * und reicht dem Player eine ordentliche Liste.
 *
 * Archiv-Adressen (/timeshift/) bleiben, wie sie sind: die kommen als ganze Datei. null = keine
 * Live-Adresse, dann spielt der Aufrufer die Adresse direkt.
 */
@OptIn(UnstableApi::class)
fun liveHlsMediaSource(
    context: Context,
    streamUrl: String,
    stats: LiveFeedStats = LiveFeedStats(),
    log: (String) -> Unit = {},
): MediaSource? {
    if (!LIVE_TS_URL.containsMatchIn(streamUrl)) return null
    val listUrl = streamUrl.replace(LIVE_TS_URL, "$1.m3u8")
    val item = MediaItem.Builder()
        .setUri(listUrl)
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
    val quick = DefaultDataSource.Factory(
        context,
        DefaultHttpDataSource.Factory().setConnectTimeoutMs(QUICK_TIMEOUT_MS).setReadTimeoutMs(QUICK_TIMEOUT_MS),
    )
    val running = AtomicReference<LiveFeed?>()
    return HlsMediaSource.Factory { dataType ->
        if (dataType == C.DATA_TYPE_MANIFEST) {
            LiveListDataSource(listUrl, upstream, quick, running, stats, log)
        } else {
            upstream.createDataSource()
        }
    }.createMediaSource(item)
}

/**
 * Reicht dem Player die von [LiveFeed] geführte Liste. Media3 legt bei jedem prepare() zwei davon an: eine holt die
 * erste Liste, die andere alle weiteren (erkennbar am angehängten [BLOCKING_RELOAD_PARAM]). Die erste legt ihren
 * [LiveFeed] in [running] ab, die zweite nimmt ihn von dort und behält ihn - so kommen sich ein alter, noch nicht ganz
 * beendeter Abruf und ein neu verbundener Player nicht in die Quere.
 */
@OptIn(UnstableApi::class)
internal class LiveListDataSource(
    private val listUrl: String,
    private val patient: DataSource.Factory,
    private val quick: DataSource.Factory,
    private val running: AtomicReference<LiveFeed?>,
    private val stats: LiveFeedStats,
    private val log: (String) -> Unit,
) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var following: LiveFeed? = null
    private var data: ByteArray? = null
    private var readPosition = 0
    private var address: Uri? = null
    private var headers: Map<String, List<String>> = emptyMap()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
    }

    override fun open(dataSpec: DataSpec): Long {
        val continued = following
            ?: running.get()?.takeIf { dataSpec.uri.getQueryParameter(BLOCKING_RELOAD_PARAM) != null }
        val text = try {
            if (continued != null) {
                following = continued
                continued.next().also { address = Uri.parse(continued.address) }
            } else {
                val feed = LiveFeed(
                    entry = listUrl,
                    stats = stats,
                    fetch = { url, hurry -> fetch(dataSpec, url, hurry) },
                    now = SystemClock::elapsedRealtime,
                    sleep = ::pause,
                    resolve = UriUtil::resolve,
                    log = log,
                )
                feed.start(dataSpec.uri.toString()).also {
                    running.set(feed.takeIf { it.collecting })
                    address = Uri.parse(feed.address)
                }
            }
        } catch (e: ListRefused) {
            // Der Player soll den HTTP-Fehler so sehen, wie er ihn ohne Umweg bekäme.
            throw e.original
        }
        val bytes = text.toByteArray(Charsets.UTF_8)
        data = bytes
        readPosition = 0
        return bytes.size.toLong()
    }

    private fun fetch(template: DataSpec, url: String, hurry: Boolean): FetchedList {
        val source = (if (hurry) quick else patient).createDataSource()
        listeners.forEach(source::addTransferListener)
        try {
            source.open(template.buildUpon().setUri(url).build())
            val text = String(DataSourceUtil.readToEnd(source), Charsets.UTF_8)
            headers = source.responseHeaders
            // Die Adresse NACH der Weiterleitung: gegen sie werden die relativen Stück-Pfade aufgelöst.
            return FetchedList(text, source.uri?.toString() ?: url)
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            throw ListRefused(e.responseCode, e)
        } finally {
            DataSourceUtil.closeQuietly(source)
        }
    }

    /** Der Player bricht einen Abruf über Thread.interrupt() ab - dann sofort raus, ohne weitere Anfrage. */
    private fun pause(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            throw InterruptedIOException("abgebrochen").apply { initCause(e) }
        }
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

    override fun getUri(): Uri? = address

    override fun getResponseHeaders(): Map<String, List<String>> = headers

    override fun close() {
        data = null
    }
}
