package tv.streamhub.feature.player

import tv.streamhub.core.share.smbMediaSource
import tv.streamhub.core.share.SmbShare
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import androidx.core.content.ContextCompat
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.HttpDataSource
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.designsystem.Badge
import tv.streamhub.core.designsystem.ChannelLogo
import tv.streamhub.core.designsystem.LoadingSpinner
import tv.streamhub.core.designsystem.ProgressBar
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.StreamHubColors
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.endsAtLabel
import tv.streamhub.core.designsystem.rememberClock
import tv.streamhub.core.diagnostics.EventLog
import tv.streamhub.core.diagnostics.MemoryGuard
import tv.streamhub.core.diagnostics.movieBufferBytes
import tv.streamhub.core.livetv.ChannelGroup
import tv.streamhub.core.livetv.ChannelGrouping
import tv.streamhub.core.livetv.VariantTrouble
import tv.streamhub.core.livetv.refusesConnection
import tv.streamhub.core.player.AudioOutput
import tv.streamhub.core.player.AudioOutputMode
import tv.streamhub.core.player.AudioTrackPolicy
import tv.streamhub.core.player.PictureFormat
import tv.streamhub.core.player.DispatcharrLive
import tv.streamhub.core.player.IntroSpan
import tv.streamhub.core.player.ByteCounter
import tv.streamhub.core.player.dispatcharrMediaSource
import tv.streamhub.core.player.SleepControl
import tv.streamhub.core.player.SleepTimer
import tv.streamhub.core.player.SubtitleLook
import tv.streamhub.core.player.SubtitleMode
import tv.streamhub.core.player.applyLook
import tv.streamhub.core.player.StreamHubRenderersFactory
import tv.streamhub.core.player.LiveFeedStats
import tv.streamhub.core.player.LiveLoadControl
import tv.streamhub.core.player.LiveReserve
import tv.streamhub.core.player.liveHlsMediaSource
import tv.streamhub.core.remote.PlayerRemoteAction
import tv.streamhub.core.remote.PlayerRemoteRequest
import tv.streamhub.core.remote.spokenChannelName
import tv.streamhub.core.remote.spokenDuration
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.repository.WatchTarget
import tv.streamhub.core.repository.liveStreamId
import tv.streamhub.core.repository.timeshiftWindowStart
import tv.streamhub.core.settings.LocalAppSettings
import tv.streamhub.core.settings.channelLabel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** So lange muss ein Sender in der Senderliste markiert sein, bevor "Jetzt/Danach" geladen wird. */
private const val UPCOMING_DEBOUNCE_MS = 300L

private const val OVERLAY_AUTO_HIDE_MS = 4000L
private const val MIN_LIVE_WATCH_MS = 8000L
private const val NEXT_UP_COUNTDOWN_S = 10
private const val SEEK_STEP_MS = 10_000L
private const val SEEK_STEP_LARGE_MS = 30_000L

/** ⏪ im Live-Bild: so weit zurück, zeitversetzt aus dem Archiv. */
private const val LIVE_REWIND_MS = 5L * 60 * 1000

/**
 * Weniger geht zeitversetzt nicht: das Archivfenster endet 90 s vor jetzt und muss mindestens 60 s
 * lang sein (MainActivity.startTimeshift) - mit etwas Luft.
 */
private const val LIVE_MIN_REWIND_MS = 160_000L

/**
 * Pausenpuffer im Live-Bild: ExoPlayer liest während der Pause weiter, höchstens so viel. Der
 * Puffer liegt im Java-Heap, und der ist auf Shield wie Fire TV auf 192 MB begrenzt - 40 MB sind
 * rund 40 s bei 1080p und 80 s bei 720p. Längere Pausen holt das Archiv nach (sofern vorhanden).
 */
private const val LIVE_PAUSE_BUFFER_BYTES = 40 * 1024 * 1024

/**
 * Vorrat, den Live nach einem Hänger sammelt, bevor es weiterspielt. Der Anbieter lässt einzelne
 * Stücke immer wieder 2-15 s auf sich warten (Empfangsmessung 25.-27.10.2026). Mit 1 s ging es sofort
 * weiter und hing beim nächsten Aussetzer gleich wieder - Stottern in Serie (77× an einem Abend).
 * Mit 8 s steht das Bild einmal etwas länger, danach fängt der Vorrat die üblichen Aussetzer ab.
 * Wie lange darüber hinaus, regelt LiveLoadControl.
 */
private const val LIVE_REBUFFER_MS = 8000

/** Liegt beim Anbieter so viel mehr bereit, als geladen ist, wartet dort ein ganzes Stück. */
private const val LIVE_WAITING_PIECE_MS = 1_500L

/** Stream-Info "Datenfluss": Mittel über so viele Sekunden. */
private const val FLOW_WINDOW_S = 5
private const val NOTICE_VISIBLE_MS = 6000L

/** So lange muss das Bild gelaufen sein, damit ein Fehler wieder als "erster" zählt und neu verbunden wird. */
private const val STABLE_PLAYBACK_MS = 15_000L

/** So lange muss eine Variante laufen, damit klar ist: Leitung und Anbieter sind in Ordnung. */
private const val VARIANT_RUNS_MS = 5_000L

/** Endet der Dispatcharr-Strom zweimal innerhalb dieser Zeit, spielt der Player eine Weile direkt. */
private const val DISPATCHARR_RECONNECT_MIN_MS = 10_000L

/** Keine Antwort: für Dispatcharr heißt das "gar nicht erreichbar" - anders als "Leitung belegt" (HTTP 503). */
private val NO_ANSWER_CODES = setOf(
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
)

/**
 * Rückkehr zum Durchreichen: so oft fragt der Player beim Dekodieren nach, ob HDMI das Format annimmt,
 * und so lange muss es das ohne Unterbrechung tun - direkt nach der Bildraten-Umschaltung flackert die
 * Meldung noch.
 */
private const val PASSTHROUGH_CHECK_MS = 1_500L
private const val PASSTHROUGH_STABLE_MS = 3_000L

enum class PlayerSessionEvent { Started, Progress, Stopped }

/** Fehler beim Ausgeben des Tons (AudioTrack, Ton-Decoder) - nicht beim Laden des Streams. */
private fun PlaybackException.isAudioOutputError(): Boolean =
    this is ExoPlaybackException &&
        type == ExoPlaybackException.TYPE_RENDERER &&
        MimeTypes.isAudio(rendererFormat?.sampleMimeType)

/**
 * Sagt der Fehler nichts darüber, ob gerade diese Variante kaputt ist? Keine Antwort kann auch die eigene Leitung
 * sein, und abgelehnt wird auch, wenn das Konto schon irgendwo spielt.
 */
private fun PlaybackException.leavesCauseOpen(): Boolean =
    errorCode in NO_ANSWER_CODES || (cause as? HttpDataSource.InvalidResponseCodeException)?.let { refusesConnection(it.responseCode) } == true

/** Wo der Fokus gerade liegt: auf der Wurzel (LEFT/RIGHT spulen) oder in der Aktionsleiste. */
private enum class PlayerZone { Seek, Actions }

private enum class TrackMenu { Audio, Subtitles, Quality, Picture, Archive, Sleep }

private class TrackEntry(val label: String, val selected: Boolean, val apply: () -> Unit)

/**
 * Vollbild-Wiedergabe mit eigenem Overlay statt ExoPlayers Standard-Controller. Bleibt bewusst
 * quellenagnostisch: was gespielt wird, sagt [target]; Live-Programmdaten liefert der Aufrufer
 * über [nowPlayingProvider] (kein Repository im Player).
 *
 * Ton: DefaultTrackSelector mit Sprachpräferenz + Tunneling, dazu [AudioTrackPolicy], die nach dem
 * ersten Track-Set die beste Spur (5.1 vor Stereo) per Override wählt - bis der Nutzer im Menü
 * selbst wählt. Passthrough (AC-3/E-AC-3/DTS/TrueHD an Receiver) übernimmt DefaultAudioSink
 * automatisch, sobald der HDMI-Sink das Format meldet; was nicht durchgeht und kein Gerätedecoder
 * kann, dekodiert FFmpeg (siehe StreamHubRenderersFactory, Einstellung "Tonausgabe").
 */
@Composable
fun PlayerScreen(
    streamUrl: String,
    resumePositionMs: Long,
    target: WatchTarget,
    nowPlayingProvider: (suspend () -> NowPlayingInfo?)?,
    /** Zapp-Liste: Sender mit ihren Qualitätsvarianten zusammengefasst (siehe ChannelGrouping). */
    channelGroupsProvider: (suspend () -> List<ChannelGroup>)? = null,
    onZap: ((LiveChannelEntity) -> Unit)? = null,
    /** Im Qualitäts-Menü von Hand gewählt - der Aufrufer merkt sich die Variante als neuen Standard. */
    onSelectVariant: ((LiveChannelEntity) -> Unit)? = null,
    /** Die laufende Variante spielt nicht oder stockt: Wechsel auf die nächstbeste, mit Hinweistext fürs Overlay. */
    onFailover: ((next: LiveChannelEntity, notice: String, trouble: VariantTrouble) -> Unit)? = null,
    /**
     * Die laufende Variante spielt seit ein paar Sekunden. afterGivingUp = der Player hatte schon aufgegeben und
     * wurde von Hand neu gestartet - dann war wohl nicht die Variante schuld.
     */
    onVariantRuns: ((afterGivingUp: Boolean) -> Unit)? = null,
    /** Spielte diese Variante beim letzten Mal nicht (siehe BrokenVariants)? Dann nur, wenn sonst keine spielt. */
    knownBroken: (streamId: Int) -> Boolean = { false },
    /** In dieser Sitzung bereits gescheiterte Varianten des Senders - werden beim Ausweichen übersprungen. */
    failedVariantIds: Set<Int> = emptySet(),
    /** In dieser Sitzung verlassen, weil sie immer wieder stockten - nur noch, wenn sonst keine spielt. */
    roughVariantIds: Set<Int> = emptySet(),
    /** Variante gerade von Hand gewählt: dann bei Aussetzern nicht von selbst wechseln. */
    variantPinned: Boolean = false,
    /** Andere Sender mit demselben Spiel (Start aus der Sport-Übersicht) - Ausweichziel nach den Varianten. */
    matchAlternatives: List<LiveChannelEntity> = emptyList(),
    /**
     * Zeitversetzt: diesen Sender ab atMillis aus dem Archiv abspielen - für "Von vorn", lange
     * Pausen im Live-Bild und Zurückspulen. program = die Sendung, die dann läuft (für den Titel).
     * false = dafür liegt noch nichts im Archiv. null = Sender ohne Archiv.
     */
    onTimeshift: ((atMillis: Long, program: NowPlayingInfo?) -> Boolean)? = null,
    /**
     * Zeitversetzt: der Strom ist zu Ende. reachedMillis = der Sendezeitpunkt, bis zu dem er lief -
     * dort setzt der Aufrufer neu an oder geht zurück ins Live-Bild.
     */
    onTimeshiftEnded: ((reachedMillis: Long) -> Unit)? = null,
    /** Live: der vorher gesehene Sender (Rechts bzw. die Taste "Last Channel") - null = keiner. */
    previousChannelName: String? = null,
    onPreviousChannel: (() -> Unit)? = null,
    /** Aus einer zeitversetzten Wiedergabe zurück ins Live-Bild, optional mit Hinweis; null = keine solche. */
    onBackToLive: ((notice: String?) -> Unit)? = null,
    /** Senderliste im Player: Kategorie der Zapp-Liste, Kategorien zur Auswahl (ID, Name) und ihre Sender. */
    panelCategoryId: String? = null,
    panelCategoriesProvider: (suspend () -> List<Pair<String, String>>)? = null,
    panelGroupsProvider: (suspend (categoryId: String) -> List<ChannelGroup>)? = null,
    /** Laufende Sendung je Sender (Schlüssel: Stream-ID der besten Variante) und die nächsten eines Senders. */
    nowProgramsProvider: (suspend (List<ChannelGroup>) -> Map<Int, NowPlayingInfo>)? = null,
    upcomingProvider: (suspend (streamId: Int) -> List<NowPlayingInfo>)? = null,
    /** Sender aus einer anderen Kategorie gewählt - danach zappt Hoch/Runter in dieser Kategorie. */
    onPickChannel: ((LiveChannelEntity, categoryId: String) -> Unit)? = null,
    /** Archivquellen für die Senderliste (Rückspul-Pfeil + Reichweite), streamId → Quelle. */
    archiveSourcesProvider: (suspend (List<LiveChannelEntity>) -> Map<Int, LiveChannelEntity>)? = null,
    /** Sendungen aus dem Archiv dieses Senders; null = kein Archiv, dann gibt es den Knopf nicht. */
    archiveProvider: (suspend () -> List<NowPlayingInfo>)? = null,
    onPlayArchive: ((NowPlayingInfo) -> Unit)? = null,
    /** Einmaliger Hinweis nach einem Wechsel ("Sat nicht verfügbar – spiele Web"). */
    notice: String? = null,
    /** null = kein Live-Sender, dann gibt es auch keinen Favorit-Button. */
    isFavorite: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
    /** Start/Fortschritt/Stopp für Quellen, die den Stand serverseitig führen (Emby). */
    onSessionEvent: ((event: PlayerSessionEvent, positionMs: Long, isPaused: Boolean) -> Unit)? = null,
    /** Gibt es eine nächste Folge: ihr Anzeigename und der Wechsel dorthin - sonst beide null. */
    nextUpLabel: String? = null,
    onPlayNext: (() -> Unit)? = null,
    /** Einzelnes Video zu Ende (ohne Warteschlange): z. B. zurück in die laufende Diashow. */
    onEnded: (() -> Unit)? = null,
    /**
     * Ton nur vorübergehend beanspruchen (Heimvideo aus der Diashow): Musik einer anderen App
     * (SmartTube im Hintergrund) pausiert dann nur und läuft danach von selbst weiter. Sonst
     * nimmt der Player den Ton dauerhaft, wie bei einem Film.
     */
    transientAudioFocus: Boolean = false,
    /** Sprachbefehle über Hermes (Pause, Spulen, Zappen …) - jede Anfrage bekommt eine Antwort zum Vorlesen. */
    remoteRequests: Flow<PlayerRemoteRequest>? = null,
    /** Wiedergabezustand für die Statusmeldung an Hermes ("Was läuft gerade?"). */
    onRemoteStatus: ((playing: Boolean, positionMs: Long, durationMs: Long, behindLiveMs: Long) -> Unit)? = null,
    /** Gemessene Bildrate des Videos - der Aufrufer stellt den Fernseher passend ein. */
    onFrameRate: ((Float) -> Unit)? = null,
    /** Bildwiederholrate, die das Gerät trotz Anforderung nicht einstellt (für die Stream-Info); null = keine. */
    refusedHz: Float? = null,
    /**
     * Läuft vor dem Verbindungsaufbau - der Aufrufer stellt den Fernseher hier schon auf eine bekannte
     * Bildrate und wartet, bis HDMI wieder steht. Solange zeigt der Player den Ladekreis.
     */
    beforeConnect: (suspend () -> Unit)? = null,
    /**
     * Der Tonausgang ist weggebrochen, nicht der Stream - der Aufrufer baut an positionMs einen neuen
     * Player. null = keine Versuche mehr übrig, dann zählt es wie jeder andere Fehler.
     */
    onAudioOutputLost: ((positionMs: Long) -> Unit)? = null,
    /**
     * Ton wird dekodiert, obwohl HDMI das Format (wieder) annimmt - typisch nach der Bildraten-Umschaltung
     * beim ersten Ansehen: Media3 fällt dabei auf PCM zurück (FFmpeg) und holt das Durchreichen nicht von
     * selbst zurück, Atmos/DTS gingen bis zum Ende verloren. Der Aufrufer baut an positionMs einen frischen
     * Player. Nur bei "Tonausgabe: Automatisch"; null = nicht (mehr) versuchen.
     */
    onRestorePassthrough: ((positionMs: Long) -> Unit)? = null,
    /**
     * Mini-Player in der Senderübersicht bzw. im Programmführer: nur das Bild, kein Overlay, keine
     * Tasten. Derselbe Player wie im Vollbild - der Wechsel braucht keine neue Verbindung.
     */
    mini: Boolean = false,
    /** Schlaf-Timer; null = ohne. */
    sleep: SleepControl? = null,
    /** Wo der Vorspann liegt (Emby/Jellyfin) - ergibt den Knopf "Intro überspringen"; null = keiner bekannt. */
    introProvider: (suspend () -> IntroSpan?)? = null,
    /** Aussehen der Untertitel im Untertitel-Menü geändert - der Aufrufer speichert es als Einstellung. */
    onSubtitleLook: ((SubtitleLook) -> Unit)? = null,
    /** Bildformat dieser Wiedergabe; gemerkt wird es beim Aufrufer (siehe PictureFormatMemory). */
    pictureFormat: PictureFormat = PictureFormat.ORIGINAL,
    onPictureFormat: ((PictureFormat) -> Unit)? = null,
    onProgress: (positionMs: Long, durationMs: Long) -> Unit,
) {
    val context = LocalContext.current
    val isLive = target.sourceType == "LIVE_CHANNEL"
    val isTimeshift = target.sourceType == "LIVE_TIMESHIFT"
    // Einstellung "Tonausgabe" gilt je Player: eine Änderung greift ab der nächsten Wiedergabe.
    val audioOutputMode = LocalAppSettings.current.audioOutput
    val subtitleLook = LocalAppSettings.current.subtitleLook
    // Ebenso die Sprachen: wer im Player selbst wählt, soll nicht überstimmt werden.
    val currentLanguages = LocalAppSettings.current.trackLanguages
    val languages = remember { currentLanguages }
    val audioCapabilities = remember {
        AudioOutput.effectiveCapabilities(context, audioOutputMode, AudioOutput.currentCapabilities(context))
    }
    val currentOnFrameRate by rememberUpdatedState(onFrameRate)
    val currentRefusedHz by rememberUpdatedState(refusedHz)
    var measuredFps by remember { mutableStateOf<Float?>(null) }
    // Nur direkt beim Anbieter nötig: Über Dispatcharr sammelt der eigene Server den Vorrat.
    val buildsReserve = remember { isLive && DispatcharrLive.urlFor(target.liveStreamId(), streamUrl) == null }
    val renderersFactory = remember {
        StreamHubRenderersFactory(context, audioOutputMode, audioCapabilities, adjustableSpeed = buildsReserve).apply {
            setEnableDecoderFallback(true)
            this.onFrameRate = { fps ->
                measuredFps = fps
                currentOnFrameRate?.invoke(fps)
            }
        }
    }

    // Direkt beim Anbieter: gesammelte und verpasste Stücke dieser Wiedergabe (siehe LiveFeed).
    val feedStats = remember { LiveFeedStats() }
    val reserve = remember { LiveReserve() }
    val exoPlayer = remember {
        MemoryGuard.makeRoom("Wiedergabe")
        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguages(*languages.preferredAudio.toTypedArray())
                .setPreferredTextLanguage(languages.subtitlesFor(audioLanguage = null))
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, languages.subtitleMode == SubtitleMode.NEVER)
                .setTunnelingEnabled(true)
                .build()
        }
        // Live: schneller Start fürs Zappen (0,5 s), aber bis zu 2 min Vorrat - der füllt sich
        // nur, während angehalten ist (schneller als Echtzeit kommt bei Live nichts an) und macht
        // die Pause im Live-Bild möglich. In Bytes gedeckelt, siehe LIVE_PAUSE_BUFFER_BYTES.
        // Nach einem Hänger erst mit LIVE_REBUFFER_MS Vorrat weiter.
        val loadControl = if (isLive) {
            LiveLoadControl(
                rebufferMs = LIVE_REBUFFER_MS,
                maxBufferMs = 120_000,
                startMs = 500,
                targetBufferBytes = LIVE_PAUSE_BUFFER_BYTES,
                thinList = { feedStats.pieces.get() > 0 },
            )
        } else {
            DefaultLoadControl.Builder()
                .setTargetBufferBytes(movieBufferBytes(Runtime.getRuntime().maxMemory(), MemoryGuard.imagesOnHeap))
                .build()
        }
        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ !transientAudioFocus,
            )
            // Die Bildrate stellt die App selbst um. Bei gedrosseltem Tempo würde Media3 sonst krumme Raten anfordern.
            .setVideoChangeFrameRateStrategy(
                if (buildsReserve) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
            )
            .build()
    }

    // Vorübergehender Tonfokus von Hand (ExoPlayer fragt bei USAGE_MEDIA immer dauerhaft an):
    // beim Verlassen zurückgeben - dann setzt Android die Musik der anderen App fort.
    if (transientAudioFocus) {
        DisposableEffect(Unit) {
            val audioManager = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            val listener = android.media.AudioManager.OnAudioFocusChangeListener { }
            val request = if (android.os.Build.VERSION.SDK_INT >= 26) {
                android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build(),
                    )
                    .setOnAudioFocusChangeListener(listener)
                    .build()
                    .also { audioManager.requestAudioFocus(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(listener, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                null
            }
            onDispose {
                if (android.os.Build.VERSION.SDK_INT >= 26 && request != null) {
                    audioManager.abandonAudioFocusRequest(request)
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.abandonAudioFocus(listener)
                }
            }
        }
    }

    // Live über Dispatcharr: die Adresse, über die dieser Player gerade spielt - null = direkt beim Anbieter.
    var dispatcharrUrl by remember { mutableStateOf<String?>(null) }
    var dispatcharrReconnectAt by remember { mutableLongStateOf(0L) }
    // Was über Dispatcharr wirklich ankommt (Stream-Info "Datenfluss") - über Neuverbindungen hinweg.
    val dispatcharrBytes = remember { ByteCounter() }

    /**
     * Live-Sender über Dispatcharr (geteilte Verbindung, siehe DispatcharrLive) als durchgehender
     * .ts-Strom, sonst über HLS beim Anbieter (siehe liveHlsMediaSource); alles andere direkt über
     * die Adresse. streamUrl bleibt dabei die Anbieter-Adresse - für Verlauf, Varianten und Zapping.
     */
    fun loadStream() {
        val shared = if (isLive) DispatcharrLive.urlFor(target.liveStreamId(), streamUrl) else null
        dispatcharrUrl = shared
        val live = if (isLive && shared == null) {
            liveHlsMediaSource(context, streamUrl, feedStats) { EventLog.log("anbieter", "„${target.title}“: $it") }
        } else {
            null
        }
        when {
            shared != null -> exoPlayer.setMediaSource(dispatcharrMediaSource(context, shared, dispatcharrBytes))
            live != null -> exoPlayer.setMediaSource(live)
            // Datei auf einer Netzwerkfreigabe (PC/NAS): direkt über SMB lesen.
            streamUrl.startsWith("${SmbShare.SCHEME}://") -> exoPlayer.setMediaSource(smbMediaSource(streamUrl))
            else -> exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(streamUrl)))
        }
    }

    // Verbindungsaufbau bewusst erst im LaunchedEffect: beim Zappen (key(streamUrl) in MainActivity)
    // entsteht der neue Player schon während der Komposition, der alte wird aber erst in der
    // Apply-Phase freigegeben. LaunchedEffects starten danach - so gilt "alte Verbindung zu, dann
    // neue auf", was Anbieter mit Verbindungslimit sonst mit einem Fehler quittieren.
    var connecting by remember { mutableStateOf(beforeConnect != null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(exoPlayer) {
        beforeConnect?.invoke()
        // Inzwischen auf Home gedrückt? Dann erst weiter, wenn StreamHub wieder zu sehen ist.
        lifecycleOwner.lifecycle.withStarted { }
        connecting = false
        loadStream()
        if (resumePositionMs > 0) exoPlayer.seekTo(resumePositionMs)
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
        onSessionEvent?.invoke(PlayerSessionEvent.Started, resumePositionMs, false)
    }

    var overlayVisible by remember { mutableStateOf(true) }
    var lastInteractionAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isPlaying by remember { mutableStateOf(true) }
    var playbackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var nowPlaying by remember { mutableStateOf<NowPlayingInfo?>(null) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var focusZone by remember { mutableStateOf(PlayerZone.Seek) }
    var openMenu by remember { mutableStateOf<TrackMenu?>(null) }
    // Erst beim Öffnen laden: das Archiv zieht die volle EPG-Tabelle des Senders, nicht nur das
    // Kommende. null = noch nicht geladen, leere Liste = geladen und nichts da.
    var archivePrograms by remember { mutableStateOf<List<NowPlayingInfo>?>(null) }
    LaunchedEffect(openMenu) {
        if (openMenu == TrackMenu.Archive && archivePrograms == null) {
            archivePrograms = archiveProvider?.invoke().orEmpty()
        }
    }
    var manualAudioChoice by remember { mutableStateOf(false) }
    // Sekunden bis zum automatischen Start der nächsten Folge; null = kein Countdown aktiv.
    var endedCountdown by remember { mutableStateOf<Int?>(null) }
    // Vorspann dieser Folge laut Medienserver, und ob der Knopf dafür schon weggedrückt wurde.
    var intro by remember { mutableStateOf<IntroSpan?>(null) }
    var introDismissed by remember { mutableStateOf(false) }
    var videoResolution by remember { mutableStateOf<String?>(null) }
    // Seitenverhältnis, wie es aussehen soll (SD-Sender senden mit nicht quadratischen Pixeln); 0 = noch kein Bild.
    var videoAspect by remember { mutableFloatStateOf(0f) }
    // Bildrate aus der eigenen Messung - bei Live-Sendern steht im Format keine.
    val videoInfo = videoResolution?.let { resolution ->
        val fps = measuredFps ?: exoPlayer.videoFormat?.frameRate?.takeIf { it > 0 }
        if (fps != null) "$resolution · ${formatFrameRate(fps)} fps" else resolution
    }
    var zapGroups by remember { mutableStateOf<List<ChannelGroup>>(emptyList()) }
    var zapGroupsLoaded by remember { mutableStateOf(channelGroupsProvider == null) }
    var archiveSourceMap by remember { mutableStateOf<Map<Int, LiveChannelEntity>>(emptyMap()) }
    var channelPanelOpen by remember { mutableStateOf(false) }
    var swallowOkUp by remember { mutableStateOf(false) }
    var errorsSinceStable by remember { mutableIntStateOf(0) }
    var playingSince by remember { mutableLongStateOf(0L) }
    var playbackFailed by remember { mutableStateOf(false) }
    // Kam auf diese Fehler wenigstens einmal eine Antwort vom Anbieter? Sonst liegt es vielleicht an der Leitung.
    var troubleAnswered by remember { mutableStateOf(false) }
    var gaveUp by remember { mutableStateOf(false) }
    var variantRuns by remember { mutableStateOf(false) }
    // Ton weg, der Aufrufer baut gleich einen neuen Player - bis dahin den Ladekreis zeigen.
    var awaitingAudioRestart by remember { mutableStateOf(false) }
    var everPlayed by remember { mutableStateOf(false) }
    // Eingehender Hinweis (nach Variantenwechsel, Rückkehr ins Live-Bild) oder einer, den der
    // Player selbst setzt ("läuft erst seit Kurzem").
    var shownNotice by remember { mutableStateOf(notice) }
    val startedAt = remember { System.currentTimeMillis() }
    val currentStreamId = target.liveStreamId()
    val currentGroup = zapGroups.firstOrNull { it.contains(currentStreamId) }
    val currentVariant = currentGroup?.variants?.firstOrNull { it.streamId == currentStreamId }
    // Nächstbeste Variante, die in dieser Sitzung noch nicht gescheitert ist - danach (nur aus der
    // Sport-Übersicht) ein anderer Sender mit demselben Spiel. Erst wenn die Senderliste da ist,
    // sonst würde ein früher Fehler die Varianten überspringen.
    fun variantAfter(broken: Boolean): LiveChannelEntity? = currentGroup?.let { group ->
        val ids = group.variants.map { it.streamId }
        val id = nextVariant(ids, currentStreamId, failedVariantIds, roughVariantIds + ids.filter(knownBroken), broken)
        group.variants.firstOrNull { it.streamId == id }
    }
    val failoverTarget = variantAfter(broken = true)
        ?: matchAlternatives.takeIf { zapGroupsLoaded }
            ?.firstOrNull { it.streamId != currentStreamId && it.streamId !in failedVariantIds && currentGroup?.contains(it.streamId) != true }
    val clock by rememberClock()
    // Live-Bild angehalten: seit wann (0 = läuft). Und wie weit das Bild durch Pausen inzwischen
    // hinter Live liegt - für "ZEITVERSETZT −2 Min" und den Live-Knopf.
    var livePausedAt by remember { mutableLongStateOf(0L) }
    var behindLiveMs by remember { mutableLongStateOf(0L) }
    val currentOnBackToLive by rememberUpdatedState(onBackToLive)
    val currentOnTimeshiftEnded by rememberUpdatedState(onTimeshiftEnded)
    val currentOnEnded by rememberUpdatedState(onEnded)
    val currentSleep by rememberUpdatedState(sleep)
    val currentOnAudioOutputLost by rememberUpdatedState(onAudioOutputLost)
    val currentOnRestorePassthrough by rememberUpdatedState(onRestorePassthrough)
    val currentOnVariantRuns by rememberUpdatedState(onVariantRuns)

    val rootFocus = remember { FocusRequester() }
    val actionsFocus = remember { FocusRequester() }

    // Stream-Info (Knopf in der Aktionsleiste): bleibt offen, bis man sie wieder schließt - auch über
    // Senderwechsel und das Ausblenden des Overlays hinweg.
    var showStreamInfo by remember { mutableStateOf(StreamInfoState.visible) }
    var droppedFrames by remember { mutableIntStateOf(0) }
    val subtitleLift = remember { SubtitleLift() }
    val pictureFrame = remember { PictureFrame() }
    var bottomBarHeight by remember { mutableIntStateOf(0) }
    // Puffern/Neuverbinden dieser Wiedergabe - Empfangsmessung (Protokoll, Statusseite, Stream-Info).
    // Häufen sich die Aussetzer direkt beim Anbieter, wechselt der Player die Variante (LaunchedEffect unten).
    val roughPatch = remember { RoughPatch() }
    var runsRough by remember { mutableStateOf(false) }
    var roughReported by remember { mutableStateOf(false) }
    val reception = remember {
        ReceptionMeter { kind, seconds ->
            EventLog.receptionEvent(kind, seconds, target.title)
            if (isLive && dispatcharrUrl == null && roughPatch.onEvent(kind, seconds, SystemClock.elapsedRealtime())) runsRough = true
        }
    }
    DisposableEffect(isLive) {
        if (!isLive) return@DisposableEffect onDispose { }
        val hdmi = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // Beim Anmelden kommt sofort der letzte Stand - das ist keine Unterbrechung.
                if (!isInitialStickyBroadcast) roughPatch.onDisplayReconnect(SystemClock.elapsedRealtime())
            }
        }
        ContextCompat.registerReceiver(context, hdmi, IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(hdmi) }
    }
    // Tonweg für die Stream-Info: welcher Decoder (keiner = durchgereicht) und was zum HDMI geht.
    var audioDecoderName by remember { mutableStateOf<String?>(null) }
    var audioTrackConfig by remember { mutableStateOf<AudioSink.AudioTrackConfig?>(null) }
    var streamStats by remember { mutableStateOf<StreamStats?>(null) }
    val displayView = LocalView.current
    LaunchedEffect(showStreamInfo) {
        StreamInfoState.visible = showStreamInfo
        if (!showStreamInfo) return@LaunchedEffect
        val bandwidthMeter = DefaultBandwidthMeter.getSingletonInstance(context)
        var tick = 0
        var provider: String? = null
        // (Zeitpunkt, Bytes) der letzten Sekunden - Datenfluss als Mittel über FLOW_WINDOW_S.
        val flowSamples = ArrayDeque<Pair<Long, Long>>()
        while (isActive) {
            val flowBps = if (isLive && dispatcharrUrl != null) {
                val now = SystemClock.elapsedRealtime()
                flowSamples.addLast(now to dispatcharrBytes.bytes)
                while (flowSamples.size > FLOW_WINDOW_S + 1) flowSamples.removeFirst()
                val (since, bytesThen) = flowSamples.first()
                if (now - since >= 2000) (dispatcharrBytes.bytes - bytesThen) * 8000 / (now - since) else 0L
            } else {
                null
            }
            // Anbieterseite misst das Abrufskript in Dispatcharr - alle 5 s nachsehen, es meldet alle 30 s.
            if (tick++ % 5 == 0 && isLive && dispatcharrUrl != null) {
                val streamId = target.liveStreamId()
                provider = streamId?.let { providerReceptionText(EventLog.readHash("streamhub:empfang:anbieter:live:$it")) }
                    ?: "noch keine Messung"
            }
            val source = when {
                isLive && dispatcharrUrl != null -> "Live über Dispatcharr (geteilt)"
                isLive -> "Live über HLS, direkt"
                isTimeshift -> "Zeitversetzt aus dem Archiv (TS)"
                target.sourceType == "LIVE_ARCHIVE" -> "Archiv (TS)"
                target.sourceType.startsWith("EMBY") -> "Emby, direkt"
                else -> "Datei (" + streamUrl.substringBefore('?').substringAfterLast('.').uppercase() + ")"
            }
            streamStats = StreamStats(
                video = exoPlayer.videoFormat,
                measuredFps = measuredFps,
                audio = exoPlayer.audioFormat,
                bandwidthBps = bandwidthMeter.bitrateEstimate,
                flowBps = flowBps,
                bufferMs = (exoPlayer.bufferedPosition - exoPlayer.currentPosition).coerceAtLeast(0L),
                droppedFrames = droppedFrames,
                source = listOfNotNull(source, currentGroup?.takeIf { it.variants.size > 1 }?.let { group -> currentVariant?.let { group.labelOf(it) } })
                    .joinToString(" · "),
                displayHz = displayView.display?.mode?.refreshRate,
                refusedHz = currentRefusedHz,
                audioOutput = AudioOutput.describeOutput(audioTrackConfig, audioDecoderName, audioOutputMode),
                reception = listOfNotNull(
                    reception.summary(),
                    feedStats.summary(),
                    reserve.summary(),
                    "Tempo ${(reserve.speed * 100).roundToInt()} %".takeIf { reserve.speed < LiveReserve.NORMAL },
                ).joinToString(" · "),
                providerReception = provider.takeIf { isLive && dispatcharrUrl != null },
            )
            delay(1000)
        }
    }
    // Direkt beim Anbieter, der immer nur das jüngste Stück zeigt: nebenbei Vorrat aufbauen.
    LaunchedEffect(exoPlayer) {
        if (!buildsReserve) return@LaunchedEffect
        var speed = LiveReserve.NORMAL
        while (isActive) {
            delay(LiveReserve.TICK_MS)
            val output = audioTrackConfig
            val wanted = reserve.onTick(
                now = SystemClock.elapsedRealtime(),
                bufferedMs = exoPlayer.bufferedPosition - exoPlayer.currentPosition,
                full = !exoPlayer.isLoading &&
                    exoPlayer.duration.let { it != C.TIME_UNSET && it - exoPlayer.bufferedPosition > LIVE_WAITING_PIECE_MS },
                playing = exoPlayer.isPlaying,
                possible = dispatcharrUrl == null && feedStats.pieces.get() > 0 &&
                    output != null && Util.isEncodingLinearPcm(output.encoding) && !output.tunneling,
            )
            if (wanted == speed) continue
            speed = wanted
            exoPlayer.setPlaybackSpeed(speed)
        }
    }
    // Umschaltzeit messen: vom Bau dieses Players (= Senderwahl) bis zum ersten Bild, aufgeteilt in
    // Warten auf HDMI, Liste und erstes Stück. Steht im Fehlerprotokoll - Grundlage zum Beschleunigen.
    val createdAt = remember { SystemClock.elapsedRealtime() }
    DisposableEffect(exoPlayer) {
        var connectAt = 0L
        var manifestMs = -1L
        var firstChunkMs = -1L
        var logged = false
        var loggedSoftwareAudio = false
        // Der FFmpeg-Renderer legt beim ersten Format erst den Decoder an und meldet das Format DANACH -
        // dann wartet der Protokolleintrag auf die Formatmeldung (pendingSoftwareDecoder).
        var audioInputFormat: Format? = null
        var pendingSoftwareDecoder: String? = null
        fun logSoftwareAudio(decoderName: String, format: Format?) {
            loggedSoftwareAudio = true
            val described = format?.let { AudioTrackPolicy.describe(it) } ?: "Ton"
            EventLog.log("ton", "„${target.title}“: $described per FFmpeg dekodiert ($decoderName, Tonausgabe ${audioOutputMode.label})")
        }
        val analytics = object : AnalyticsListener {
            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?,
            ) {
                audioInputFormat = format
                pendingSoftwareDecoder?.let { decoderName ->
                    pendingSoftwareDecoder = null
                    logSoftwareAudio(decoderName, format)
                }
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                audioDecoderName = decoderName
                // Ins Protokoll, wenn der Ton aus der Rückfallebene kommt - erklärt später "Atmos fehlt".
                if (AudioOutput.isSoftwareDecoder(decoderName) && !loggedSoftwareAudio) {
                    // Nach einem Rückfall kennt der Player das Format schon (vom Durchreichen davor).
                    val known = audioInputFormat ?: exoPlayer.audioFormat
                    if (known != null) logSoftwareAudio(decoderName, known) else pendingSoftwareDecoder = decoderName
                }
            }

            override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                if (audioDecoderName == decoderName) audioDecoderName = null
            }

            override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, config: AudioSink.AudioTrackConfig) {
                audioTrackConfig = config
            }

            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, count: Int, elapsedMs: Long) {
                droppedFrames += count
            }

            override fun onLoadStarted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
                if (connectAt == 0L) connectAt = SystemClock.elapsedRealtime()
            }

            override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
                when (mediaLoadData.dataType) {
                    C.DATA_TYPE_MANIFEST -> if (manifestMs < 0) manifestMs = loadEventInfo.loadDurationMs
                    C.DATA_TYPE_MEDIA -> if (firstChunkMs < 0) firstChunkMs = loadEventInfo.loadDurationMs
                }
            }

            override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                if (logged) return
                logged = true
                val now = SystemClock.elapsedRealtime()
                EventLog.log(
                    "umschalten",
                    "„${target.title}“ (${target.sourceType}): Bild nach ${(now - createdAt) / 100 / 10.0} s" +
                        (if (connectAt > 0) " - davon vor dem Verbinden ${(connectAt - createdAt) / 100 / 10.0} s" else "") +
                        (if (manifestMs >= 0) ", Liste $manifestMs ms" else "") +
                        (if (firstChunkMs >= 0) ", erstes Stück $firstChunkMs ms" else ""),
                )
            }
        }
        exoPlayer.addAnalyticsListener(analytics)
        onDispose { exoPlayer.removeAnalyticsListener(analytics) }
    }

    fun show() {
        overlayVisible = true
        lastInteractionAt = System.currentTimeMillis()
    }

    /** Neu verbinden = wieder am Live-Rand, der Pausenvorrat ist verworfen. */
    fun reconnectLive() {
        loadStream()
        exoPlayer.prepare()
        exoPlayer.play()
        behindLiveMs = 0L
        livePausedAt = 0L
        show()
    }

    fun togglePlayPause() {
        if (isLive) {
            if (exoPlayer.isPlaying) {
                livePausedAt = System.currentTimeMillis()
                exoPlayer.pause()
            } else {
                val pausedFor = if (livePausedAt > 0) System.currentTimeMillis() - livePausedAt else 0L
                // Im Normalfall deckt der Vorrat die Pause: es geht genau dort weiter. Ist er voll
                // gelaufen (gedeckelt), fehlt ein Stück - dann ab der Pause aus dem Archiv, sofern
                // der Sender eins hat und dort schon etwas liegt.
                val buffered = exoPlayer.bufferedPosition - exoPlayer.currentPosition
                val timeshift = onTimeshift
                if (pausedFor > 0 && buffered < pausedFor - 2_000 && timeshift != null && timeshift(livePausedAt, nowPlaying)) {
                    return
                }
                behindLiveMs += pausedFor
                livePausedAt = 0L
                exoPlayer.play()
            }
            show()
            return
        }
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
        show()
    }

    fun seekBy(deltaMs: Long) {
        val duration = exoPlayer.duration
        if (duration > 0) {
            exoPlayer.seekTo((exoPlayer.currentPosition + deltaMs).coerceIn(0L, duration))
        }
        show()
    }

    fun applyAudioOverride(override: TrackSelectionOverride) {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(override)
            .build()
    }

    /**
     * +1 = nächster Sender der Kategorie (CH+), -1 = vorheriger; läuft am Listenende um. Gezappt wird
     * von Sender zu Sender - die Qualitätsvarianten desselben Senders werden übersprungen.
     */
    fun zap(delta: Int) {
        val handler = onZap
        val index = zapGroups.indexOfFirst { it.contains(currentStreamId) }
        if (handler == null || index < 0 || zapGroups.size < 2) {
            show()
            return
        }
        handler(zapGroups[(index + delta).mod(zapGroups.size)].best)
    }

    // Beim Durchzappen soll nicht jeder gestreifte Sender in "Jetzt im TV"/Verlauf landen - und
    // eine Variante, die nie ein Bild geliefert hat, erst recht nicht.
    fun reportProgress(positionMs: Long, durationMs: Long) {
        if (isLive && (!everPlayed || System.currentTimeMillis() - startedAt < MIN_LIVE_WATCH_MS)) return
        onProgress(positionMs, durationMs)
    }

    /**
     * Sprachbefehl ausführen - auf denselben Wegen wie die Tasten, dazu ein Satz, den Hermes vorliest.
     * Pause/Weiter richten sich nach playWhenReady statt isPlaying: beim Puffern ist isPlaying false,
     * "Pause" soll dann trotzdem anhalten.
     */
    fun handleRemote(action: PlayerRemoteAction): Pair<Boolean, String> = when (action) {
        PlayerRemoteAction.Pause -> if (exoPlayer.playWhenReady) {
            if (isLive) livePausedAt = System.currentTimeMillis()
            exoPlayer.pause()
            show()
            true to "Angehalten."
        } else {
            true to "Ist schon angehalten."
        }
        PlayerRemoteAction.Resume -> if (!exoPlayer.playWhenReady) {
            togglePlayPause()
            true to "Läuft weiter."
        } else {
            true to "Läuft bereits."
        }
        PlayerRemoteAction.Toggle ->
            handleRemote(if (exoPlayer.playWhenReady) PlayerRemoteAction.Pause else PlayerRemoteAction.Resume)
        is PlayerRemoteAction.SeekBy -> {
            val amount = spokenDuration(abs(action.deltaMs))
            val timeshift = onTimeshift
            when {
                isLive && action.deltaMs < 0 && timeshift == null ->
                    false to "Dieser Sender hat kein Archiv, zurückspulen geht hier nicht."
                // Live zurück = zeitversetzt aus dem Archiv, wie die Rückspultaste. Das Archiv liegt
                // frühestens ~2,5 min hinter Live (MainActivity.startTimeshift) - kürzere Wünsche
                // werden darauf aufgerundet, statt zu scheitern.
                isLive && action.deltaMs < 0 && timeshift != null -> {
                    val now = System.currentTimeMillis()
                    val wanted = now - behindLiveMs + action.deltaMs
                    val at = minOf(wanted, now - LIVE_MIN_REWIND_MS)
                    when {
                        !timeshift(at, nowPlaying) -> false to "So weit zurück liegt im Archiv noch nichts."
                        at < wanted -> true to "${spokenDuration(now - at)} zurück, weniger geht im Live-Bild nicht."
                        else -> true to "$amount zurück."
                    }
                }
                isLive -> false to "Im Live-Bild kann ich nicht vorspulen."
                exoPlayer.duration <= 0 -> false to "Hier kann ich nicht spulen."
                else -> {
                    seekBy(action.deltaMs)
                    true to "$amount ${if (action.deltaMs < 0) "zurück" else "vor"}."
                }
            }
        }
        PlayerRemoteAction.FromStart -> {
            val program = nowPlaying
            val timeshift = onTimeshift
            when {
                isLive && timeshift == null -> false to "Dieser Sender hat kein Archiv, von vorn geht hier nicht."
                isLive && program == null -> false to "Ich weiß nicht, wann die laufende Sendung angefangen hat."
                isLive && program != null && timeshift != null ->
                    if (timeshift(program.startMillis, program)) {
                        true to "${program.title} von vorn."
                    } else {
                        false to "Von vorn geht erst etwa drei Minuten nach Beginn der Sendung."
                    }
                isTimeshift -> false to "Von vorn geht nur aus dem Live-Bild."
                else -> {
                    exoPlayer.seekTo(0L)
                    exoPlayer.play()
                    show()
                    true to "Von vorn."
                }
            }
        }
        PlayerRemoteAction.Live -> {
            val backToLive = currentOnBackToLive
            when {
                isTimeshift && backToLive != null -> {
                    backToLive(null)
                    true to "Zurück im Live-Bild."
                }
                isLive && (behindLiveMs > 0 || livePausedAt > 0) -> {
                    reconnectLive()
                    true to "Wieder live."
                }
                isLive -> true to "Läuft schon live."
                else -> false to "Das ist keine Live-Sendung."
            }
        }
        PlayerRemoteAction.NextEpisode -> {
            val next = onPlayNext
            if (next != null) {
                next()
                true to (nextUpLabel?.let { "Nächste Folge: $it." } ?: "Nächste Folge.")
            } else {
                false to "Es gibt keine nächste Folge."
            }
        }
        is PlayerRemoteAction.Zap -> {
            val handler = onZap
            val index = zapGroups.indexOfFirst { it.contains(currentStreamId) }
            if (!isLive || handler == null || index < 0 || zapGroups.size < 2) {
                false to "Gerade läuft kein Sender, durch den ich schalten kann."
            } else {
                val next = zapGroups[(index + action.delta).mod(zapGroups.size)]
                handler(next.best)
                true to "${spokenChannelName(next.displayName)}."
            }
        }
        PlayerRemoteAction.PreviousChannel -> {
            val previous = onPreviousChannel
            if (previous != null) {
                previous()
                true to "Zurück zu ${previousChannelName?.let(::spokenChannelName) ?: "dem vorherigen Sender"}."
            } else {
                false to "Es gibt keinen vorherigen Sender."
            }
        }
    }

    // Die Sammel-Schleife unten läuft über Senderwechsel hinweg weiter - sie muss immer die
    // Fassung von handleRemote mit den aktuellen Parametern (Archiv, Zapp-Handler …) aufrufen.
    val currentRemoteHandler by rememberUpdatedState<(PlayerRemoteAction) -> Pair<Boolean, String>> { handleRemote(it) }
    val currentOnRemoteStatus by rememberUpdatedState(onRemoteStatus)
    LaunchedEffect(remoteRequests) {
        remoteRequests?.collect { request ->
            val (ok, text) = currentRemoteHandler(request.action)
            request.respond(ok, text)
        }
    }
    LaunchedEffect(isPlaying) {
        currentOnRemoteStatus?.invoke(exoPlayer.playWhenReady, exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L), behindLiveMs)
    }

    // Bildschirm wach halten, solange etwas läuft: der Fire TV schlief sonst 20 min nach dem letzten
    // Tastendruck mitten in der Sendung ein (die Shield hält stay_on_while_plugged_in wach). Angehalten
    // darf er wieder schlafen.
    val view = LocalView.current
    DisposableEffect(isPlaying) {
        view.keepScreenOn = isPlaying
        onDispose { view.keepScreenOn = false }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) = subtitleLift.onCues(cueGroup.cues)

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                reception.onIsPlaying(playing)
                if (playing) {
                    everPlayed = true
                    if (playingSince == 0L) playingSince = System.currentTimeMillis()
                    // Doch wieder da (von Hand neu verbunden): "Wiedergabe nicht möglich" weg.
                    if (playbackFailed) {
                        playbackFailed = false
                        gaveUp = true
                    }
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    reception.onSeek()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                reception.onState(state, exoPlayer.playWhenReady)
                // Schlaf-Timer "am Ende": hier ist Schluss, keine nächste Folge mehr.
                val sleeping = currentSleep?.takeIf { it.timer == SleepTimer.EndOfItem }
                if (state == Player.STATE_ENDED && sleeping != null && !isLive && !isTimeshift) {
                    sleeping.onItemEnded()
                    return
                }
                if (state == Player.STATE_ENDED && onPlayNext != null) {
                    endedCountdown = NEXT_UP_COUNTDOWN_S
                }
                if (state == Player.STATE_ENDED && onPlayNext == null && !isLive && !isTimeshift) {
                    currentOnEnded?.invoke()
                }
                // Live über Dispatcharr ist ein endloser Strom. Endet er doch (Dispatcharr baut den Kanal
                // neu auf, Aussetzer beim Anbieter), neu verbinden. Endet er gleich wieder, lieber eine
                // Weile direkt beim Anbieter - sonst entstünde eine Schleife aus Verbinden und Ende.
                if (state == Player.STATE_ENDED && isLive && dispatcharrUrl != null) {
                    val now = System.currentTimeMillis()
                    if (now - dispatcharrReconnectAt < DISPATCHARR_RECONNECT_MIN_MS) DispatcharrLive.markUnreachable()
                    dispatcharrReconnectAt = now
                    EventLog.log("wiedergabe", "„${target.title}“: Dispatcharr-Strom zu Ende - verbinde neu")
                    reception.onReconnect()
                    loadStream()
                    exoPlayer.prepare()
                }
                // Zeitversetzt: Stück zu Ende - das nächste holen bzw. zurück ins Live-Bild.
                if (state == Player.STATE_ENDED && isTimeshift) {
                    val reached = target.timeshiftWindowStart()?.plus(exoPlayer.currentPosition)
                    val onEnded = currentOnTimeshiftEnded
                    if (onEnded != null && reached != null) onEnded(reached) else currentOnBackToLive?.invoke(null)
                }
            }

            // Tatsächliche Auflösung des laufenden Streams - macht im Overlay sichtbar, welche
            // Qualität wirklich ankommt (Anbieter-Namen wie "HD" sind nicht verlässlich).
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoResolution = videoSize.takeIf { it.height > 0 }?.let { "${it.width}×${it.height}" }
                videoAspect = if (videoSize.height > 0) videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height else 0f
            }

            // Ein einzelner Fehler (kurzer Netzaussetzer, Anbieter trennt) wird neu verbunden. Folgt
            // der zweite, ohne dass dazwischen stabil ein Bild lief, spielt diese Variante nicht -
            // dann weicht der Player auf die nächstbeste aus (LaunchedEffect unten) oder meldet es.
            // Gezählt wird bewusst nicht nach Uhrzeit: Timeouts können je Versuch über 30 s dauern.
            override fun onPlayerError(error: PlaybackException) {
                EventLog.log(
                    "wiedergabe",
                    "${target.sourceType} „${target.title}“: ${error.errorCodeName} - ${error.message}" +
                        (error.cause?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: "") +
                        " bei ${exoPlayer.currentPosition / 1000} s, Adresse $streamUrl",
                )
                // Live über HLS: die Liste des Anbieters hält nur ein Stück (~10 s). Wer länger stand,
                // als der Vorrat reicht, findet das nächste nicht mehr - das ist kein Defekt der Variante,
                // also nicht mitzählen, sondern zurück an den Live-Rand.
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    reception.onReconnect()
                    exoPlayer.seekToDefaultPosition()
                    exoPlayer.prepare()
                    behindLiveMs = 0L
                    return
                }
                // Dispatcharr selbst antwortet nicht (Container aus, Server weg): direkt beim Anbieter
                // weiter, kein Fehler der Variante. "Leitung belegt" (503) zählt dagegen ganz normal.
                if (dispatcharrUrl != null && error.errorCode in NO_ANSWER_CODES) {
                    DispatcharrLive.markUnreachable()
                    EventLog.log("wiedergabe", "„${target.title}“: Dispatcharr nicht erreichbar - spiele direkt beim Anbieter")
                    reception.onReconnect()
                    loadStream()
                    exoPlayer.prepare()
                    return
                }
                // Ton-Ausgang weg statt Stream kaputt: beim Umschalten der Bildwiederholrate meldet sich
                // HDMI rund eine Sekunde ab, und ExoPlayer liest genau dann die Fähigkeiten des Ausgangs
                // neu ("nur Stereo-PCM"). Die bleiben in diesem Player stehen - Dolby-Ton per Passthrough
                // (E-AC3, ohne eigenen Decoder auf der Shield) scheitert dann bei jedem weiteren prepare().
                // Ein neuer Player liest sie frisch. Kein Fehler der Variante, also nicht mitzählen.
                // Seit Media3 1.9 + FFmpeg (17.10.2026) kommt dieser Fall bei "Automatisch" kaum noch hier
                // an: Media3 fällt nach dem Schreibfehler selbst auf PCM zurück und FFmpeg dekodiert. Nötig
                // bleibt der Neuaufbau für "Receiver" (feste Fähigkeiten, das Durchreichen scheitert, solange
                // HDMI weg ist) und für jeden anderen Tonfehler (Decoder, AudioTrack).
                val onAudioLost = currentOnAudioOutputLost
                if (onAudioLost != null && error.isAudioOutputError()) {
                    awaitingAudioRestart = true
                    onAudioLost(exoPlayer.currentPosition)
                    return
                }
                val ranStable = playingSince > 0 && System.currentTimeMillis() - playingSince > STABLE_PLAYBACK_MS
                if (ranStable) {
                    errorsSinceStable = 0
                    troubleAnswered = false
                }
                if (!error.leavesCauseOpen()) troubleAnswered = true
                playingSince = 0L
                errorsSinceStable += 1
                if (errorsSinceStable >= 2) {
                    val backToLive = currentOnBackToLive
                    // Zeitversetzt ist ein Abbruch meist der Live-Rand (das Archiv hat noch nichts
                    // Neueres) - zurück ins Live-Bild statt einer Fehlermeldung.
                    if (isTimeshift && backToLive != null) {
                        backToLive("Archiv endet hier - zurück zum Live-Bild")
                    } else {
                        playbackFailed = true
                        EventLog.log("wiedergabe", "„${target.title}“ aufgegeben nach zwei Fehlern ohne stabiles Bild")
                    }
                } else {
                    reception.onReconnect()
                    // Live direkt: die neue Liste fängt von vorn an, die alte Stelle gibt es darin nicht.
                    if (isLive && dispatcharrUrl == null) {
                        exoPlayer.seekToDefaultPosition()
                        behindLiveMs = 0L
                    }
                    exoPlayer.prepare()
                }
            }

            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
                // Nie gegen eine manuelle Wahl; gleiche Parameter sind für ExoPlayer ein No-op,
                // daher keine Endlosschleife über das erneute onTracksChanged.
                if (!manualAudioChoice) {
                    AudioTrackPolicy.pickBest(newTracks, audioCapabilities, languages)?.let { applyAudioOverride(it) }
                }
                // Untertitel richten sich nach dem Ton. Eine Wahl im Menü (Spur oder "Aus") geht vor -
                // ExoPlayer sieht die Sprache dann gar nicht mehr an.
                if (languages.subtitleMode == SubtitleMode.FOREIGN) {
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setPreferredTextLanguage(languages.subtitlesFor(AudioTrackPolicy.selectedLanguage(newTracks)))
                        .build()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            // Eine Messung, die noch unterwegs ist, gehört zum alten Sender - nicht mehr umschalten.
            renderersFactory.onFrameRate = null
            exoPlayer.removeListener(listener)
            val duration = exoPlayer.duration.takeIf { it > 0 } ?: 0L
            reportProgress(exoPlayer.currentPosition, duration)
            onSessionEvent?.invoke(PlayerSessionEvent.Stopped, exoPlayer.currentPosition, false)
            // Empfang dieser Wiedergabe: Zeile ins Protokoll, Tageszähler fürs Gerät (Statusseite).
            EventLog.reception(
                title = target.title,
                seconds = reception.watchedSeconds(),
                stalls = reception.stalls,
                stallMs = reception.stallMs,
                reconnects = reception.reconnects,
                droppedFrames = droppedFrames,
                source = when {
                    isLive && dispatcharrUrl != null -> "über Dispatcharr"
                    isLive -> listOfNotNull("direkt beim Anbieter", feedStats.summary(), reserve.summary()).joinToString(", ")
                    target.sourceType.startsWith("EMBY") -> "Emby"
                    else -> "beim Anbieter"
                },
            )
            exoPlayer.release()
        }
    }

    // Zurück zum Durchreichen ("Automatisch"): solange ein Decoder läuft, regelmäßig nachfragen, ob HDMI das
    // Format inzwischen annimmt. Beim ersten Ansehen eines Films schaltet die Bildrate erst nach ein paar
    // Sekunden um, HDMI fällt ~1 s weg, Media3 dekodiert ab da mit FFmpeg weiter - und bleibt dabei. Eine
    // von Hand gewählte Tonspur ginge beim Neuaufbau verloren, dann lieber PCM behalten.
    LaunchedEffect(exoPlayer, audioDecoderName) {
        if (audioOutputMode != AudioOutputMode.AUTO || audioDecoderName == null) return@LaunchedEffect
        var supportedSince = 0L
        while (isActive) {
            delay(PASSTHROUGH_CHECK_MS)
            if (currentOnRestorePassthrough == null || manualAudioChoice) return@LaunchedEffect
            val format = exoPlayer.audioFormat ?: continue
            val accepted = withContext(Dispatchers.Default) {
                runCatching { AudioOutput.currentCapabilities(context).isPassthroughPlaybackSupported(format) }.getOrDefault(false)
            }
            if (!accepted) {
                supportedSince = 0L
                continue
            }
            val now = SystemClock.elapsedRealtime()
            if (supportedSince == 0L) supportedSince = now
            if (now - supportedSince < PASSTHROUGH_STABLE_MS) continue
            val restore = currentOnRestorePassthrough ?: return@LaunchedEffect
            EventLog.log(
                "ton",
                "„${target.title}“: HDMI nimmt ${AudioTrackPolicy.describe(format)} wieder an, dekodiert wird aber " +
                    "(${audioDecoderName}) - neuer Player zum Durchreichen bei ${exoPlayer.currentPosition / 1000} s",
            )
            restore(exoPlayer.currentPosition)
            return@LaunchedEffect
        }
    }

    // Im Hintergrund (Home-Taste, Schlaf, Fernseher aus) nichts mehr laden: der Anbieter erlaubt nur
    // EINE Verbindung, und ein weiterlaufender Player hielt sie fest - der Fire TV lud nach Home im
    // Schlaf weiter, die Shield bekam nur noch 404. Zurück im Vordergrund geht es weiter: live am
    // Live-Rand, alles andere an derselben Stelle.
    val currentBeforeConnect by rememberUpdatedState(beforeConnect)
    val returnScope = rememberCoroutineScope()
    DisposableEffect(lifecycleOwner, exoPlayer) {
        var stoppedInBackground = false
        var returning: Job? = null
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (exoPlayer.playbackState != Player.STATE_IDLE) {
                    stoppedInBackground = true
                    reportProgress(exoPlayer.currentPosition, exoPlayer.duration.takeIf { it > 0 } ?: 0L)
                    exoPlayer.stop()
                } else {
                    returning?.cancel()
                }
                Lifecycle.Event.ON_START -> if (stoppedInBackground) {
                    returning = returnScope.launch {
                        // Der Fernseher schaltet gerade wieder in die Rate des Videos - wie beim ersten Start abwarten.
                        connecting = true
                        try {
                            currentBeforeConnect?.invoke()
                        } finally {
                            connecting = false
                        }
                        stoppedInBackground = false
                        if (isLive) {
                            reconnectLive()
                        } else {
                            exoPlayer.prepare()
                            exoPlayer.play()
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(mini) {
        if (mini) {
            overlayVisible = false
            channelPanelOpen = false
            openMenu = null
            return@LaunchedEffect
        }
        withFrameNanos { }
        runCatching { rootFocus.requestFocus() }
    }

    // Position/Dauer fürs Overlay (500 ms) und Fortschritt für den Verlauf (alle 5 s) - so bleibt
    // "Weiterschauen" auch nach App-Kill ohne sauberes onDispose halbwegs aktuell.
    LaunchedEffect(exoPlayer) {
        var tick = 0
        var missedSeen = 0
        while (isActive) {
            positionMs = exoPlayer.currentPosition
            durationMs = exoPlayer.duration.takeIf { it > 0 } ?: 0L
            // Verpasste Stücke sind Sprünge im Bild - auch das sind Aussetzer, obwohl nichts stehen bleibt.
            val missed = feedStats.missed.get()
            if (missed > missedSeen) {
                missedSeen = missed
                if (roughPatch.onEvent("verpasst", 0.0, SystemClock.elapsedRealtime())) runsRough = true
            }
            if (!variantRuns && exoPlayer.isPlaying && playingSince > 0 && System.currentTimeMillis() - playingSince > VARIANT_RUNS_MS) {
                variantRuns = true
                currentOnVariantRuns?.invoke(gaveUp)
            }
            if (++tick % 10 == 0) {
                reportProgress(positionMs, durationMs)
                onSessionEvent?.invoke(PlayerSessionEvent.Progress, positionMs, !exoPlayer.isPlaying)
            }
            if (tick % 30 == 0) currentOnRemoteStatus?.invoke(exoPlayer.playWhenReady, positionMs, durationMs, behindLiveMs)
            delay(500)
        }
    }

    LaunchedEffect(channelGroupsProvider) {
        zapGroups = channelGroupsProvider?.invoke().orEmpty()
        zapGroupsLoaded = true
        archiveSourceMap = archiveSourcesProvider?.invoke(zapGroups.map { it.best }).orEmpty()
    }

    // Ausweichen erst, wenn die Senderliste da ist - der Fehler kann schneller sein als die Abfrage.
    LaunchedEffect(playbackFailed, failoverTarget) {
        val next = failoverTarget
        if (playbackFailed && next != null && onFailover != null) {
            val trouble = if (troubleAnswered) VariantTrouble.BROKEN else VariantTrouble.UNCLEAR
            val group = currentGroup
            if (group == null || !group.contains(next.streamId)) {
                // Anderer Sender mit demselben Spiel (Sport-Übersicht).
                val from = group?.displayName ?: ChannelGrouping.baseName(target.title)
                val to = ChannelGrouping.baseName(next.name)
                EventLog.log("wiedergabe", "Ausweichen: „$from“ spielt nicht, Spiel weiter auf „$to“")
                onFailover(next, "„$from“ nicht verfügbar – weiter auf „$to“", trouble)
                return@LaunchedEffect
            }
            val failedLabel = currentVariant?.let { group.labelOf(it) } ?: "Variante"
            EventLog.log("wiedergabe", "Ausweichen: $failedLabel von „${group.displayName}“ spielt nicht, nehme ${group.labelOf(next)}")
            onFailover(next, "$failedLabel nicht verfügbar – spiele ${group.labelOf(next)}", trouble)
        }
    }

    // Spielt, stockt aber ständig: andere Variante desselben Senders, sofern eine da ist, die nicht auch schon stockte.
    LaunchedEffect(runsRough, zapGroupsLoaded) {
        if (!runsRough || !zapGroupsLoaded || playbackFailed) return@LaunchedEffect
        val trouble = roughPatch.describe()
        roughPatch.clear()
        runsRough = false
        val group = currentGroup
        val next = variantAfter(broken = false)
        if (variantPinned || onFailover == null || group == null || next == null) {
            if (!roughReported) {
                val reason = if (variantPinned) "Variante von Hand gewählt" else "keine andere Variante"
                EventLog.log("wiedergabe", "„${target.title}“ stockt ($trouble) - bleibe dabei, $reason")
                roughReported = true
            }
            return@LaunchedEffect
        }
        val label = currentVariant?.let { group.labelOf(it) } ?: "Variante"
        EventLog.log("wiedergabe", "Ausweichen: $label von „${group.displayName}“ stockt ($trouble), nehme ${group.labelOf(next)}")
        onFailover(next, "$label stockt – weiter mit ${group.labelOf(next)}", VariantTrouble.ROUGH)
    }

    LaunchedEffect(shownNotice) {
        if (shownNotice != null) {
            delay(NOTICE_VISIBLE_MS)
            shownNotice = null
        }
    }

    // Countdown "Nächste Folge": jede Sekunde herunterzählen, bei 0 wechseln. Abbrechen (Zurück)
    // setzt den Wert auf null - der Effekt startet dann nicht neu.
    LaunchedEffect(endedCountdown) {
        val remaining = endedCountdown ?: return@LaunchedEffect
        if (remaining <= 0) {
            onPlayNext?.invoke()
        } else {
            delay(1000)
            endedCountdown = remaining - 1
        }
    }

    LaunchedEffect(overlayVisible, lastInteractionAt, isPlaying, focusZone, openMenu, channelPanelOpen) {
        if (overlayVisible && isPlaying && focusZone == PlayerZone.Seek && openMenu == null && !channelPanelOpen) {
            delay(OVERLAY_AUTO_HIDE_MS)
            overlayVisible = false
        }
    }

    LaunchedEffect(target.contentKey) { intro = introProvider?.invoke() }

    LaunchedEffect(nowPlayingProvider) {
        val provider = nowPlayingProvider ?: return@LaunchedEffect
        while (isActive) {
            val info = provider()
            nowPlaying = info
            val untilEnd = info?.let { it.endMillis - System.currentTimeMillis() + 5_000 } ?: 120_000
            delay(untilEnd.coerceAtLeast(60_000))
        }
    }

    // Nur, solange OK und Zurück der Wiedergabe gehören - in Leiste oder Menü gelten sie der Auswahl.
    val introOffered = !mini && !introDismissed && endedCountdown == null && sleep?.secondsLeft == null &&
        openMenu == null && !channelPanelOpen && focusZone == PlayerZone.Seek && intro?.offeredAt(positionMs, overlayVisible) == true

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onFocusChanged { if (it.isFocused) focusZone = PlayerZone.Seek }
            .focusable(enabled = !mini)
            // OK springt beim DRÜCKEN in die Aktionsleiste, tv-material klickt aber beim LOSLASSEN -
            // dasselbe OK löste sonst gleich den frisch fokussierten "Pause"-Knopf aus. Preview, weil
            // das KeyUp sonst zuerst beim Knopf ankommt.
            .onPreviewKeyEvent { event ->
                val keyCode = event.nativeKeyEvent.keyCode
                val isOk = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                when {
                    swallowOkUp && isOk && event.type == KeyEventType.KeyUp -> {
                        swallowOkUp = false
                        true
                    }
                    // Ging das KeyUp verloren, darf die Sperre nicht am nächsten Tastendruck kleben.
                    event.type == KeyEventType.KeyDown -> {
                        swallowOkUp = false
                        false
                    }
                    else -> false
                }
            }
            .onKeyEvent { event ->
                val keyCode = event.nativeKeyEvent.keyCode
                // Countdown "Nächste Folge" hat Vorrang: Zurück bricht ab, OK startet sofort.
                if (endedCountdown != null) {
                    val isDown = event.type == KeyEventType.KeyDown
                    when (keyCode) {
                        KeyEvent.KEYCODE_BACK -> {
                            if (isDown) endedCountdown = null
                            return@onKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (isDown) onPlayNext?.invoke()
                            return@onKeyEvent true
                        }
                    }
                }
                // Letzte Minute des Schlaf-Timers: OK verlängert, Zurück schaltet ihn aus - außer man ist
                // gerade in Leiste, Menü oder Senderliste, dort gehören die Tasten der Auswahl.
                if (sleep?.secondsLeft != null && endedCountdown == null && openMenu == null && !channelPanelOpen && focusZone == PlayerZone.Seek) {
                    val isDown = event.type == KeyEventType.KeyDown
                    when (keyCode) {
                        KeyEvent.KEYCODE_BACK -> {
                            if (isDown) {
                                sleep.onSet(null)
                                shownNotice = "Schlaf-Timer ist aus"
                            }
                            return@onKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (isDown) {
                                sleep.onSet(SleepTimer.inMinutes(SleepTimer.EXTEND_MIN, SystemClock.elapsedRealtime()))
                                shownNotice = "Es geht ${SleepTimer.EXTEND_MIN} Minuten weiter"
                            }
                            return@onKeyEvent true
                        }
                    }
                }
                if (introOffered) {
                    val isDown = event.type == KeyEventType.KeyDown
                    when (keyCode) {
                        KeyEvent.KEYCODE_BACK -> {
                            if (isDown) introDismissed = true
                            return@onKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (isDown) intro?.let { exoPlayer.seekTo(it.endMs); positionMs = it.endMs }
                            return@onKeyEvent true
                        }
                    }
                }
                // BACK explizit: Compose deutet BACK als "Fokusgruppe verlassen" und verbraucht ihn,
                // sobald ein fokussierbarer Vorfahr (diese Wurzel) existiert - ein BackHandler bekäme
                // ihn aus Menü oder Aktionsleiste nie zu sehen. Stufen: Menü schließen → Leiste
                // verlassen → erst aus der Seek-Zone heraus verlässt BACK den Player (MainActivity).
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    if (openMenu == null && !channelPanelOpen && focusZone == PlayerZone.Seek) return@onKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        when {
                            channelPanelOpen -> {
                                channelPanelOpen = false
                                runCatching { rootFocus.requestFocus() }
                            }
                            openMenu != null -> {
                                openMenu = null
                                runCatching { actionsFocus.requestFocus() }
                            }
                            else -> {
                                runCatching { rootFocus.requestFocus() }
                                overlayVisible = false
                            }
                        }
                    }
                    return@onKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                // Senderliste offen: Hoch/Runter/OK gehören der Liste, Rechts schließt sie.
                if (channelPanelOpen) {
                    return@onKeyEvent if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        channelPanelOpen = false
                        runCatching { rootFocus.requestFocus() }
                        true
                    } else {
                        false
                    }
                }
                // Menü offen: Compose-Fokusnavigation zwischen den Einträgen.
                if (openMenu != null) return@onKeyEvent false
                if (focusZone == PlayerZone.Actions) {
                    return@onKeyEvent if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        runCatching { rootFocus.requestFocus() }
                        show()
                        true
                    } else {
                        false
                    }
                }
                when (keyCode) {
                    // Live belegt Hoch/Runter mit dem Senderwechsel - die Aktionsleiste (Pause · Ton ·
                    // Untertitel) erreicht man dort deshalb über OK statt über Runter.
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        when {
                            !overlayVisible -> show()
                            isLive -> {
                                focusZone = PlayerZone.Actions
                                swallowOkUp = runCatching { actionsFocus.requestFocus() }.isSuccess
                                show()
                            }
                            else -> togglePlayPause()
                        }
                        true
                    }
                    KeyEvent.KEYCODE_CHANNEL_UP -> { zap(1); true }
                    KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(-1); true }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        togglePlayPause()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (isLive && zapGroups.isNotEmpty()) {
                            channelPanelOpen = true
                            show()
                        } else {
                            seekBy(-SEEK_STEP_MS)
                        }
                        true
                    }
                    // Live gibt es nichts zu spulen - Rechts springt dort zum vorherigen Sender
                    // (Links öffnet die Senderliste).
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val previous = onPreviousChannel
                        if (isLive && previous != null) previous() else seekBy(SEEK_STEP_MS)
                        true
                    }
                    KeyEvent.KEYCODE_LAST_CHANNEL -> {
                        onPreviousChannel?.invoke() ?: show()
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        val timeshift = onTimeshift
                        if (isLive && timeshift != null) {
                            if (!timeshift(System.currentTimeMillis() - LIVE_REWIND_MS, nowPlaying)) {
                                shownNotice = "Im Archiv liegt noch nichts von vor 5 Minuten"
                            }
                        } else {
                            seekBy(-SEEK_STEP_LARGE_MS)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(SEEK_STEP_LARGE_MS); true }
                    KeyEvent.KEYCODE_DPAD_UP -> { if (isLive) zap(1) else show(); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (isLive) {
                            zap(-1)
                        } else {
                            if (overlayVisible) {
                                focusZone = PlayerZone.Actions
                                runCatching { actionsFocus.requestFocus() }
                            }
                            show()
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    // Die View darf der Compose-Wurzel die Tasten nicht wegnehmen.
                    isFocusable = false
                    isFocusableInTouchMode = false
                    subtitleLift.attach(this)
                    pictureFrame.attach(this)
                }
            },
            update = { view ->
                view.subtitleView?.applyLook(subtitleLook)
                subtitleLift.raiseAbove(if (overlayVisible && !mini) bottomBarHeight else 0)
                // Mini-Player immer im Original: das größere Bild ragte sonst über seinen Rahmen hinaus.
                pictureFrame.show(if (mini) PictureFormat.ORIGINAL else pictureFormat, videoAspect)
            },
        )

        if ((playbackState == Player.STATE_BUFFERING || awaitingAudioRestart || connecting) && !playbackFailed) {
            LoadingSpinner(modifier = Modifier.align(Alignment.Center), size = 56.dp)
        }

        val stats = streamStats
        if (!mini && showStreamInfo && stats != null) {
            StreamInfoPanel(
                stats = stats,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = TvSafeArea.horizontal, top = TvSafeArea.vertical + 36.dp),
            )
        }

        // Mini-Player: nur das Bild.
        if (!mini) {
            // Nichts mehr zum Ausweichen: klar sagen, statt ein schwarzes Bild stehen zu lassen.
            if (playbackFailed && zapGroupsLoaded && (failoverTarget == null || onFailover == null)) {
                PlayerMessage(
                    title = "Wiedergabe nicht möglich",
                    text = when {
                        !isLive -> "Der Stream antwortet nicht. Zurück und später noch einmal versuchen."
                        (currentGroup?.variants?.size ?: 1) > 1 -> "Keine der Varianten dieses Senders antwortet.  ▲▼ anderer Sender"
                        else -> "Der Sender antwortet nicht.  ▲▼ anderer Sender"
                    },
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            val noticeText = shownNotice
            if (noticeText != null) {
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = TvSafeArea.vertical + 56.dp),
                    shape = StreamHubShapes.pill,
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Text(
                        text = noticeText,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = overlayVisible,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(200)),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .background(Brush.verticalGradient(listOf(StreamHubColors.overlayScrim, Color.Transparent))),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(240.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, StreamHubColors.overlayScrim))),
                    )

                    PlayerHeader(
                        target = target,
                        // Sendername ohne Qualitätszusatz - der steht, wenn es Varianten gibt, als Badge daneben.
                        title = currentGroup?.label ?: target.title,
                        variantLabel = currentGroup?.takeIf { it.variants.size > 1 }
                            ?.let { group -> currentVariant?.let { group.labelOf(it) } },
                        isLive = isLive,
                        timeshiftBehind = target.timeshiftWindowStart()?.let { windowStart ->
                            // Wie weit hinter Live: jetzt minus dem Zeitpunkt, der gerade läuft.
                            ((System.currentTimeMillis() - (windowStart + positionMs)) / 60_000L).coerceAtLeast(0L)
                        } ?: (behindLiveMs / 60_000L).takeIf { isLive && behindLiveMs >= 30_000 },
                        videoInfo = videoInfo,
                        modifier = Modifier.align(Alignment.TopStart).padding(start = TvSafeArea.horizontal, top = TvSafeArea.vertical),
                    )
                    Text(
                        text = clock,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = TvSafeArea.horizontal, top = TvSafeArea.vertical),
                    )

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .onSizeChanged { bottomBarHeight = it.height }
                            .padding(horizontal = TvSafeArea.horizontal)
                            .padding(bottom = TvSafeArea.vertical),
                    ) {
                        if (isLive) {
                            LiveProgramInfo(nowPlaying = nowPlaying)
                        } else {
                            // clock: auch in der Pause minütlich neu - die Endzeit wandert dann mit.
                            VodProgress(positionMs = positionMs, durationMs = durationMs, isPlaying = isPlaying, clock = clock)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .onFocusChanged { if (it.hasFocus) focusZone = PlayerZone.Actions },
                        ) {
                            // Scrollbar: Live-Sender mit Archiv haben bis zu acht Knöpfe. Nebeneinander
                            // passt das nicht, und ohne Scrollen quetschte Compose den letzten zu einer
                            // mehrzeiligen Pille zusammen. Der Fokus zieht den jeweiligen Knopf ins Bild;
                            // der Rand lässt dem vergrößerten Fokus-Knopf Platz.
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                            ) {
                                PlayerActionButton(
                                    iconRes = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                                    label = if (isPlaying) "Pause" else "Wiedergabe",
                                    onClick = { togglePlayPause() },
                                    modifier = Modifier.focusRequester(actionsFocus),
                                )
                                if ((isTimeshift && onBackToLive != null) || (isLive && behindLiveMs >= 10_000)) {
                                    PlayerActionButton(
                                        iconRes = R.drawable.ic_live_tv,
                                        label = "Live",
                                        onClick = { if (isTimeshift) onBackToLive?.invoke(null) else reconnectLive() },
                                    )
                                }
                                PlayerActionButton(
                                    iconRes = R.drawable.ic_audiotrack,
                                    label = "Ton",
                                    onClick = { show(); openMenu = TrackMenu.Audio },
                                )
                                PlayerActionButton(
                                    iconRes = R.drawable.ic_subtitles,
                                    label = "Untertitel",
                                    onClick = { show(); openMenu = TrackMenu.Subtitles },
                                )
                                if (onSelectVariant != null && (currentGroup?.variants?.size ?: 0) > 1) {
                                    PlayerActionButton(
                                        iconRes = R.drawable.ic_hd,
                                        label = "Qualität",
                                        onClick = { show(); openMenu = TrackMenu.Quality },
                                    )
                                }
                                // Erst mit Bild - Musik braucht den Knopf nicht.
                                if (onPictureFormat != null && videoAspect > 0f) {
                                    PlayerActionButton(
                                        iconRes = R.drawable.ic_aspect_ratio,
                                        label = "Bildformat",
                                        onClick = { show(); openMenu = TrackMenu.Picture },
                                    )
                                }
                                val currentProgram = nowPlaying
                                if (isLive && onTimeshift != null && currentProgram != null) {
                                    PlayerActionButton(
                                        iconRes = R.drawable.ic_replay,
                                        label = "Von vorn",
                                        onClick = {
                                            if (!onTimeshift(currentProgram.startMillis, currentProgram)) {
                                                shownNotice = "Von vorn geht ab 3 Minuten nach Beginn - so lange braucht das Archiv"
                                            }
                                        },
                                    )
                                }
                                if (archiveProvider != null) {
                                    PlayerActionButton(
                                        iconRes = R.drawable.ic_fast_rewind,
                                        label = "Archiv",
                                        onClick = { show(); openMenu = TrackMenu.Archive },
                                    )
                                }
                                if (onPlayNext != null) {
                                    PlayerActionButton(
                                        iconRes = R.drawable.ic_fast_forward,
                                        label = "Nächste Folge",
                                        onClick = { onPlayNext() },
                                    )
                                }
                                if (isFavorite != null && onToggleFavorite != null) {
                                    PlayerActionButton(
                                        iconRes = if (isFavorite) R.drawable.ic_star else R.drawable.ic_star_border,
                                        label = if (isFavorite) "Favorit" else "Als Favorit",
                                        onClick = { show(); onToggleFavorite() },
                                    )
                                }
                                if (sleep != null) {
                                    PlayerActionButton(
                                        iconRes = R.drawable.ic_bedtime,
                                        label = when (val timer = sleep.timer) {
                                            null -> "Schlaf-Timer"
                                            SleepTimer.EndOfItem -> "Aus am Ende"
                                            is SleepTimer.At -> "Aus in ${timer.minutesLeft(SystemClock.elapsedRealtime())} Min"
                                        },
                                        onClick = { show(); openMenu = TrackMenu.Sleep },
                                    )
                                }
                                PlayerActionButton(
                                    iconRes = R.drawable.ic_info,
                                    label = if (showStreamInfo) "Info aus" else "Stream-Info",
                                    onClick = { show(); showStreamInfo = !showStreamInfo },
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = when {
                                    isLive && livePausedAt > 0 && !isPlaying -> "Angehalten  ·  Wiedergabe setzt hier fort"
                                    isLive && previousChannelName != null -> "▶ zurück zu $previousChannelName"
                                    isLive && onTimeshift != null -> "▲▼ Sender  ·  ◀ Liste  ·  ⏪ −5 Min"
                                    isLive -> "▲▼ Sender  ·  ◀ Senderliste  ·  OK Optionen"
                                    else -> "◀▶ Spulen  ·  OK Pause  ·  ▼ Optionen"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                // Lieber abschneiden als zweizeilig umbrechen; die Knöpfe haben Vorrang.
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 320.dp),
                            )
                        }
                    }
                }
            }

            openMenu?.let { menu ->
                val entries = when (menu) {
                    TrackMenu.Audio -> audioEntries(tracks) { override ->
                        manualAudioChoice = true
                        applyAudioOverride(override)
                        openMenu = null
                        runCatching { actionsFocus.requestFocus() }
                    }
                    TrackMenu.Subtitles -> {
                        val trackEntries = subtitleEntries(tracks, exoPlayer) {
                            openMenu = null
                            runCatching { actionsFocus.requestFocus() }
                        }
                        // Aussehen: schaltet reihum weiter, das Menü bleibt offen - so sieht man die Wirkung im Bild.
                        val setLook = onSubtitleLook
                        if (trackEntries.isEmpty() || setLook == null) {
                            trackEntries
                        } else {
                            trackEntries + listOf(
                                TrackEntry("Größe: ${subtitleLook.size.label}", false) { setLook(subtitleLook.nextSize()) },
                                TrackEntry("Farbe: ${subtitleLook.color.label}", false) { setLook(subtitleLook.nextColor()) },
                                TrackEntry("Hintergrund: ${subtitleLook.background.label}", false) { setLook(subtitleLook.nextBackground()) },
                            )
                        }
                    }
                    TrackMenu.Archive -> {
                        val programs = archivePrograms
                        when {
                            programs == null -> listOf(TrackEntry("Lade Archiv…", false) {})
                            programs.isEmpty() -> listOf(
                                TrackEntry("Keine Sendungen im Archiv", false) {
                                    openMenu = null
                                    runCatching { actionsFocus.requestFocus() }
                                },
                            )
                            else -> programs.map { program ->
                                TrackEntry(
                                    label = "${archiveTimeLabel(program.startMillis)}  ·  ${program.title}",
                                    selected = false,
                                    apply = {
                                        openMenu = null
                                        onPlayArchive?.invoke(program)
                                    },
                                )
                            }
                        }
                    }

                    TrackMenu.Quality -> currentGroup?.variants.orEmpty().map { variant ->
                        val isCurrent = variant.streamId == currentStreamId
                        TrackEntry(
                            // Bei der laufenden Variante steht, was wirklich ankommt - Anbieter-Namen
                            // wie "HD" sind nicht verlässlich.
                            label = listOfNotNull(
                                currentGroup?.labelOf(variant),
                                videoInfo.takeIf { isCurrent },
                                when (variant.streamId) {
                                    in failedVariantIds -> "nicht verfügbar"
                                    in roughVariantIds -> "stockte vorhin"
                                    else -> "ging zuletzt nicht".takeIf { !isCurrent && knownBroken(variant.streamId) }
                                },
                            ).joinToString("  ·  "),
                            selected = isCurrent,
                            apply = {
                                openMenu = null
                                if (isCurrent) runCatching { actionsFocus.requestFocus() } else onSelectVariant?.invoke(variant)
                            },
                        )
                    }

                    // Das Menü bleibt offen: so sieht man die Wirkung im Bild und kann vergleichen.
                    TrackMenu.Picture -> PictureFormat.entries.map { format ->
                        TrackEntry("${format.label}  ·  ${format.hint}", selected = format == pictureFormat) {
                            show()
                            onPictureFormat?.invoke(format)
                        }
                    }

                    TrackMenu.Sleep -> {
                        fun entry(label: String, selected: Boolean, notice: String, timer: () -> SleepTimer?) = TrackEntry(label, selected) {
                            sleep?.onSet?.invoke(timer())
                            shownNotice = notice
                            openMenu = null
                            runCatching { actionsFocus.requestFocus() }
                        }
                        val set = sleep?.timer
                        buildList {
                            add(entry("Aus", selected = set == null, notice = "Schlaf-Timer ist aus") { null })
                            SleepTimer.CHOICES_MIN.forEach { minutes ->
                                add(
                                    entry("In $minutes Minuten", (set as? SleepTimer.At)?.minutes == minutes, "Schaltet in $minutes Minuten ab") {
                                        SleepTimer.inMinutes(minutes, SystemClock.elapsedRealtime())
                                    },
                                )
                            }
                            // Wer angehalten hatte, sieht die Sendung entsprechend später zu Ende.
                            val airing = System.currentTimeMillis() - behindLiveMs
                            val programEnd = nowPlaying?.endMillis?.takeIf { isLive && it > airing }
                            if (programEnd != null) {
                                val time = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(programEnd + behindLiveMs))
                                add(
                                    entry("Nach dieser Sendung ($time Uhr)", set is SleepTimer.At && set.minutes == null, "Schaltet nach dieser Sendung ab") {
                                        SleepTimer.afterProgram(programEnd, airing, SystemClock.elapsedRealtime())
                                    },
                                )
                            }
                            if (!isLive && !isTimeshift) {
                                val item = when {
                                    target.sourceType == "EMBY_AUDIO" -> "dieses Titels"
                                    target.sourceType == "LIVE_ARCHIVE" -> "dieser Sendung"
                                    target.sourceType == "VOD" -> "dieses Films"
                                    target.sourceType == "SERIES_EPISODE" || onPlayNext != null -> "dieser Folge"
                                    else -> "dieses Videos"
                                }
                                add(entry("Am Ende $item", set == SleepTimer.EndOfItem, "Schaltet am Ende $item ab") { SleepTimer.EndOfItem })
                            }
                        }
                    }
                }
                TrackMenuPanel(
                    title = when (menu) {
                        TrackMenu.Audio -> "TONSPUR"
                        TrackMenu.Subtitles -> "UNTERTITEL"
                        TrackMenu.Quality -> "QUALITÄT"
                        TrackMenu.Picture -> "BILDFORMAT"
                        TrackMenu.Archive -> "ARCHIV"
                        TrackMenu.Sleep -> "ABSCHALTEN"
                    },
                    entries = entries,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = TvSafeArea.horizontal, bottom = TvSafeArea.vertical + 60.dp),
                )
            }

            endedCountdown?.let { seconds ->
                Surface(
                    // Oberhalb von Fortschrittszeile und Aktionsleiste - sonst verdeckt es die Restzeit.
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = TvSafeArea.horizontal, bottom = TvSafeArea.vertical + 112.dp)
                        .width(400.dp),
                    shape = StreamHubShapes.chrome,
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Text(
                            text = "NÄCHSTE FOLGE IN $seconds S",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.12.em),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (nextUpLabel != null) {
                            Text(
                                text = nextUpLabel,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        ProgressBar(
                            fraction = 1f - seconds.toFloat() / NEXT_UP_COUNTDOWN_S,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        )
                        Text(
                            text = "OK jetzt starten  ·  Zurück abbrechen",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            sleep?.secondsLeft?.takeIf { endedCountdown == null }?.let { seconds ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = TvSafeArea.horizontal, bottom = TvSafeArea.vertical + 112.dp)
                        .width(400.dp),
                    shape = StreamHubShapes.chrome,
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Text(
                            text = "SCHLAF-TIMER",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.12.em),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Die Wiedergabe endet in $seconds Sekunden",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(
                            text = "OK ${SleepTimer.EXTEND_MIN} Minuten länger  ·  Zurück Timer aus",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            if (introOffered) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = TvSafeArea.horizontal, bottom = TvSafeArea.vertical + 112.dp),
                    shape = StreamHubShapes.chrome,
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Text(text = "Intro überspringen", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "OK überspringen  ·  Zurück ausblenden",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            if (channelPanelOpen) {
                ChannelListPanel(
                    groups = zapGroups,
                    archiveSources = archiveSourceMap,
                    currentStreamId = currentStreamId,
                    currentCategoryId = panelCategoryId,
                    categoriesProvider = panelCategoriesProvider,
                    groupsProvider = panelGroupsProvider,
                    nowProgramsProvider = nowProgramsProvider,
                    upcomingProvider = upcomingProvider,
                    onSelect = { group, categoryId ->
                        channelPanelOpen = false
                        val pick = onPickChannel
                        when {
                            group.contains(currentStreamId) -> runCatching { rootFocus.requestFocus() }
                            categoryId != null && pick != null -> pick(group.best, categoryId)
                            else -> onZap?.invoke(group.best)
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
        }
    }
}

/**
 * Senderliste am linken Rand, das Bild läuft dahinter weiter. Fokus startet auf dem laufenden Sender.
 * Je Sender die laufende Sendung, unten "Jetzt/Danach" für den markierten. Links öffnet die
 * Kategorien - so findet man einen Sender in einer anderen Kategorie, ohne den Player zu verlassen.
 */
@Composable
private fun ChannelListPanel(
    groups: List<ChannelGroup>,
    archiveSources: Map<Int, LiveChannelEntity>,
    currentStreamId: Int?,
    /** Kategorie der Zapp-Liste (die Favoriten oder die des laufenden Senders) - in der Auswahl markiert. */
    currentCategoryId: String?,
    categoriesProvider: (suspend () -> List<Pair<String, String>>)?,
    groupsProvider: (suspend (categoryId: String) -> List<ChannelGroup>)?,
    nowProgramsProvider: (suspend (List<ChannelGroup>) -> Map<Int, NowPlayingInfo>)?,
    upcomingProvider: (suspend (streamId: Int) -> List<NowPlayingInfo>)?,
    /** categoryId = null: aus der Zapp-Liste; sonst aus dieser Kategorie. */
    onSelect: (ChannelGroup, categoryId: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var shownCategoryId by remember { mutableStateOf<String?>(null) }
    var shownGroups by remember { mutableStateOf(groups) }
    var categories by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var categoriesOpen by remember { mutableStateOf(false) }
    var categoriesFocused by remember { mutableStateOf(false) }
    var programs by remember { mutableStateOf<Map<Int, NowPlayingInfo>>(emptyMap()) }
    var focusedGroup by remember { mutableStateOf<ChannelGroup?>(null) }
    var upcoming by remember { mutableStateOf<List<NowPlayingInfo>>(emptyList()) }
    val scope = rememberCoroutineScope()

    val listFocus = remember { FocusRequester() }
    val categoryFocus = remember { FocusRequester() }
    // Neue Liste: der laufende Sender, wenn er drinsteht, sonst der erste.
    val focusIndex = shownGroups.indexOfFirst { it.contains(currentStreamId) }.coerceAtLeast(0)
    // Etwas oberhalb starten: der Eintrag muss komponiert sein, bevor er den Fokus bekommen kann,
    // und ein paar Sender darüber geben Orientierung.
    val listState = key(shownCategoryId) { rememberLazyListState(initialFirstVisibleItemIndex = (focusIndex - 3).coerceAtLeast(0)) }
    var focusListRequest by remember { mutableIntStateOf(1) }
    LaunchedEffect(focusListRequest) {
        if (focusListRequest == 0) return@LaunchedEffect
        repeat(10) {
            withFrameNanos { }
            if (runCatching { listFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    LaunchedEffect(categoriesOpen) {
        if (!categoriesOpen) return@LaunchedEffect
        if (categories.isEmpty()) categories = categoriesProvider?.invoke().orEmpty()
        repeat(10) {
            withFrameNanos { }
            if (runCatching { categoryFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    LaunchedEffect(shownGroups) {
        programs = nowProgramsProvider?.invoke(shownGroups).orEmpty()
    }
    LaunchedEffect(focusedGroup) {
        val group = focusedGroup ?: return@LaunchedEffect
        upcoming = emptyList()
        delay(UPCOMING_DEBOUNCE_MS)
        upcoming = upcomingProvider?.invoke(group.best.streamId).orEmpty().take(2)
    }

    fun openCategory(categoryId: String) {
        scope.launch {
            val loaded = if (categoryId == currentCategoryId) groups else groupsProvider?.invoke(categoryId).orEmpty()
            if (loaded.isEmpty()) return@launch
            shownCategoryId = if (categoryId == currentCategoryId) null else categoryId
            shownGroups = loaded
            categoriesOpen = false
            focusListRequest++
        }
    }

    Surface(
        modifier = modifier
            .fillMaxHeight()
            // Links: Kategorien auf. Rechts aus den Kategorien: zurück in die Senderliste (Rechts aus
            // der Senderliste schließt das Panel - das macht der Player selbst).
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!categoriesOpen && categoriesProvider != null) categoriesOpen = true
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (categoriesFocused) {
                        categoriesOpen = false
                        focusListRequest++
                        true
                    } else {
                        false
                    }
                    else -> false
                }
            },
        shape = RectangleShape,
        // Deckend: durch eine halbtransparente Fläche schimmerte der Overlay-Text dahinter durch.
        colors = SurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(modifier = Modifier.fillMaxHeight()) {
            if (categoriesOpen) {
                Column(
                    modifier = Modifier
                        .width(240.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(start = TvSafeArea.horizontal - 12.dp, end = 8.dp, top = TvSafeArea.vertical),
                ) {
                    PanelLabel("KATEGORIEN")
                    val selectedId = shownCategoryId ?: currentCategoryId
                    val selectedIndex = categories.indexOfFirst { it.first == selectedId }.coerceAtLeast(0)
                    LazyColumn(
                        state = rememberLazyListState(initialFirstVisibleItemIndex = (selectedIndex - 3).coerceAtLeast(0)),
                        modifier = Modifier.onFocusChanged { categoriesFocused = it.hasFocus },
                        contentPadding = PaddingValues(top = 4.dp, bottom = TvSafeArea.vertical),
                    ) {
                        itemsIndexed(categories, key = { _, category -> category.first }) { index, (id, name) ->
                            PanelRow(
                                selected = id == selectedId,
                                onClick = { openCategory(id) },
                                modifier = if (index == selectedIndex) Modifier.focusRequester(categoryFocus) else Modifier,
                            ) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .width(380.dp)
                    .fillMaxHeight()
                    .padding(
                        start = if (categoriesOpen) 12.dp else TvSafeArea.horizontal - 12.dp,
                        end = 12.dp,
                        top = TvSafeArea.vertical,
                    ),
            ) {
                val title = shownCategoryId?.let { id -> categories.firstOrNull { it.first == id }?.second }
                PanelLabel(if (title != null) title.uppercase() else "SENDER", hint = if (categoriesProvider != null && !categoriesOpen) "◀ Kategorien" else null)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp),
                ) {
                    itemsIndexed(shownGroups, key = { _, group -> group.key }) { index, group ->
                        val channel = group.best
                        val program = programs[channel.streamId]
                        PanelRow(
                            selected = group.contains(currentStreamId),
                            onClick = { onSelect(group, shownCategoryId) },
                            modifier = Modifier
                                .onFocusChanged { if (it.isFocused) focusedGroup = group }
                                .then(if (index == focusIndex) Modifier.focusRequester(listFocus) else Modifier),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(Color.White.copy(alpha = 0.9f), StreamHubShapes.field)
                                    .padding(3.dp),
                            ) {
                                ChannelLogo(url = channel.streamIcon, name = group.displayName, onLight = true, modifier = Modifier.fillMaxSize())
                            }
                            Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
                                Text(
                                    text = channelLabel(channel.num, group.label, LocalAppSettings.current),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (program != null) {
                                    Text(
                                        text = program.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            val archiveSource = archiveSources[channel.streamId]
                            if (archiveSource != null) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_fast_rewind),
                                    contentDescription = "Catch-up verfügbar",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 6.dp).size(13.dp),
                                )
                                if (archiveSource.archiveDays > 0) {
                                    Text(
                                        text = "${archiveSource.archiveDays} T",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(start = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                // Jetzt/Danach für den markierten Sender.
                if (upcoming.isNotEmpty()) {
                    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
                    Column(modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = TvSafeArea.vertical)) {
                        upcoming.forEachIndexed { i, info ->
                            Text(
                                text = "${if (i == 0) "Jetzt" else "Danach"} ${timeFormat.format(Date(info.startMillis))}  ${info.title}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (i == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Box(modifier = Modifier.padding(bottom = TvSafeArea.vertical))
                }
            }
        }
    }
}

@Composable
private fun PanelLabel(text: String, hint: String? = null) {
    Row(modifier = Modifier.padding(start = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.12.em),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

/** Eine Zeile im Panel (Sender oder Kategorie); [selected] = laufender Sender bzw. gewählte Kategorie. */
@Composable
private fun PanelRow(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.field),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
            contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            pressedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            pressedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = StreamHubFocus.surfaceBorder(StreamHubShapes.field),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            content = content,
        )
    }
}

@Composable
private fun PlayerHeader(
    target: WatchTarget,
    title: String,
    variantLabel: String?,
    isLive: Boolean,
    /** Zeitversetzt: so viele Minuten hinter Live; null = keine zeitversetzte Wiedergabe. */
    timeshiftBehind: Long?,
    videoInfo: String?,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (isLive) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(Color.White.copy(alpha = 0.92f), StreamHubShapes.field)
                    .padding(4.dp),
            ) {
                ChannelLogo(url = target.imageUrl, name = title, onLight = true, modifier = Modifier.fillMaxSize())
            }
            Spacer(modifier = Modifier.width(14.dp))
        }
        Column(modifier = Modifier.widthIn(max = 620.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = target.subtitle
            if (!isLive && subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isLive || timeshiftBehind != null || videoInfo != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    if (isLive && timeshiftBehind == null) Badge(text = "LIVE", gold = true)
                    if (timeshiftBehind != null) {
                        Badge(text = if (timeshiftBehind > 0) "ZEITVERSETZT  −$timeshiftBehind Min" else "ZEITVERSETZT", gold = true)
                    }
                    if (variantLabel != null) Badge(text = variantLabel)
                    if (videoInfo != null) Badge(text = videoInfo)
                }
            }
        }
    }
}

@Composable
private fun PlayerMessage(title: String, text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.widthIn(max = 520.dp),
        shape = StreamHubShapes.chrome,
        colors = SurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun LiveProgramInfo(nowPlaying: NowPlayingInfo?) {
    if (nowPlaying == null) return
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    Text(
        text = nowPlaying.title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    val window = "${timeFormat.format(Date(nowPlaying.startMillis))} – ${timeFormat.format(Date(nowPlaying.endMillis))}"
    Text(
        text = listOfNotNull(window, nowPlaying.description?.takeIf { it.isNotBlank() }).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 2.dp),
    )
    val total = (nowPlaying.endMillis - nowPlaying.startMillis).coerceAtLeast(1)
    val elapsed = (System.currentTimeMillis() - nowPlaying.startMillis).coerceIn(0, total)
    ProgressBar(
        fraction = elapsed.toFloat() / total.toFloat(),
        height = 4.dp,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
    )
}

@Composable
private fun VodProgress(positionMs: Long, durationMs: Long, isPlaying: Boolean, clock: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(if (isPlaying) R.drawable.ic_play else R.drawable.ic_pause),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = formatTime(positionMs),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 10.dp, end = 14.dp),
        )
        ProgressBar(
            fraction = if (durationMs > 0) positionMs.toFloat() / durationMs.toFloat() else 0f,
            height = 4.dp,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = if (durationMs > 0) formatTime(durationMs) else "--:--",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 14.dp),
        )
        val endsAt = remember(positionMs / 30_000, durationMs, clock) {
            if (durationMs > 0) endsAtLabel(durationMs - positionMs, prefix = "bis") else null
        }
        if (endsAt != null) {
            Text(
                text = endsAt,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

@Composable
private fun PlayerActionButton(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Nur das Symbol - die Beschriftung klappt am fokussierten Knopf auf. Mit allen Beschriftungen
    // passten bei Live-Sendern mit Archiv nicht mehr alle Knöpfe nebeneinander.
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        colors = StreamHubButtons.secondary(),
        shape = StreamHubButtons.shape(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Icon(painter = painterResource(iconRes), contentDescription = label, modifier = Modifier.size(20.dp))
        AnimatedVisibility(
            visible = focused,
            enter = expandHorizontally() + fadeIn(),
            exit = shrinkHorizontally() + fadeOut(),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun TrackMenuPanel(title: String, entries: List<TrackEntry>, modifier: Modifier = Modifier) {
    val initialFocus = remember { FocusRequester() }
    // Nicht auf die Liste selbst hören: sie wird bei jeder Neuzeichnung neu gebaut, und solange das
    // Overlay sichtbar ist, zeichnet der Fortschritts-Ticker zweimal pro Sekunde neu - der Fokus
    // sprang dann immer wieder auf den ersten Eintrag zurück, man kam im Archiv nicht nach unten.
    // Neu fokussiert wird nur, wenn ein anderes Menü aufgeht oder die Einträge nachgeladen sind.
    LaunchedEffect(title, entries.size) {
        withFrameNanos { }
        runCatching { initialFocus.requestFocus() }
    }
    val focusIndex = entries.indexOfFirst { it.selected }.takeIf { it >= 0 } ?: 0

    Surface(
        modifier = modifier.width(380.dp),
        shape = StreamHubShapes.chrome,
        colors = SurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        // Begrenzte Höhe und scrollbar: Ton und Untertitel sind kurz, das Archiv hat über hundert
        // Einträge. Der Fokus zieht den jeweiligen Eintrag selbst ins Bild.
        Column(
            modifier = Modifier
                .heightIn(max = 330.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 10.dp, horizontal = 8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.12.em),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
            )
            if (entries.isEmpty()) {
                Text(
                    text = "Keine Spuren verfügbar",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            entries.forEachIndexed { index, entry ->
                Surface(
                    onClick = entry.apply,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (index == focusIndex) Modifier.focusRequester(initialFocus) else Modifier),
                    shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.field),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContentColor = MaterialTheme.colorScheme.onSurface,
                        pressedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        pressedContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    border = StreamHubFocus.surfaceBorder(StreamHubShapes.field),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = if (entry.selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/** "Heute 20:15", "Gestern 20:15", sonst "Di 30.09. 20:15". */
private fun archiveTimeLabel(startMillis: Long): String {
    val start = Calendar.getInstance().apply { timeInMillis = startMillis }
    val today = Calendar.getInstance()
    val daysBack = today.get(Calendar.DAY_OF_YEAR) - start.get(Calendar.DAY_OF_YEAR)
    val sameYear = today.get(Calendar.YEAR) == start.get(Calendar.YEAR)
    val time = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(startMillis))
    return when {
        sameYear && daysBack == 0 -> "Heute $time"
        sameYear && daysBack == 1 -> "Gestern $time"
        else -> SimpleDateFormat("EEE dd.MM. HH:mm", Locale.GERMANY).format(Date(startMillis))
    }
}

private fun audioEntries(tracks: Tracks, onChoose: (TrackSelectionOverride) -> Unit): List<TrackEntry> =
    buildList {
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (index in 0 until group.length) {
                if (!group.isTrackSupported(index)) continue
                val override = TrackSelectionOverride(group.mediaTrackGroup, index)
                add(
                    TrackEntry(
                        label = AudioTrackPolicy.describe(group.getTrackFormat(index)),
                        selected = group.isTrackSelected(index),
                        apply = { onChoose(override) },
                    ),
                )
            }
        }
    }

private fun subtitleEntries(tracks: Tracks, player: ExoPlayer, onDone: () -> Unit): List<TrackEntry> {
    val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    if (textGroups.isEmpty()) return emptyList()
    val disabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    val anySelected = textGroups.any { group -> (0 until group.length).any { group.isTrackSelected(it) } }
    return buildList {
        add(
            TrackEntry(
                label = "Aus",
                selected = disabled || !anySelected,
                apply = {
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                    onDone()
                },
            ),
        )
        for (group in textGroups) {
            for (index in 0 until group.length) {
                if (!group.isTrackSupported(index)) continue
                val override = TrackSelectionOverride(group.mediaTrackGroup, index)
                add(
                    TrackEntry(
                        label = AudioTrackPolicy.describeText(group.getTrackFormat(index)),
                        selected = !disabled && group.isTrackSelected(index),
                        apply = {
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(override)
                                .build()
                            onDone()
                        },
                    ),
                )
            }
        }
    }
}

/** "50", "23,976", "59,94" - ganze Raten ohne Nachkommastellen. */
private fun formatFrameRate(fps: Float): String =
    String.format(Locale.GERMANY, "%.3f", fps).trimEnd('0').trimEnd(',')

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.GERMANY, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.GERMANY, "%02d:%02d", minutes, seconds)
    }
}
