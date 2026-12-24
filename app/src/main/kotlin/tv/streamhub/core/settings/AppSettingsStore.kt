package tv.streamhub.core.settings

import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import tv.streamhub.core.apps.StreamingAppChoice
import tv.streamhub.core.player.AudioOutputMode
import tv.streamhub.core.player.SubtitleLook
import tv.streamhub.core.player.TrackLanguages
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.appSettingsDataStore by preferencesDataStore(name = "streamhub_settings")

/**
 * Vorlieben pro Gerät - bewusst nicht im Geräteabgleich: ob die Küche Sendernummern zeigt, muss
 * nicht dasselbe sein wie im Wohnzimmer.
 */
data class AppSettings(
    /**
     * Sendernummer vor dem Namen (Senderkacheln, Senderliste im Player, Programmübersicht). Aus als
     * Voreinstellung - die Nummern des Anbieters sind vierstellig und sagen im Alltag nichts.
     */
    val showChannelNumbers: Boolean = false,
    /** Zwischenüberschriften des Anbieters ("*** SPORT ***") in den Senderlisten weglassen (siehe ChannelSeparators). */
    val hideSeparators: Boolean = true,
    /** Beim App-Start gleich den zuletzt gesehenen Sender abspielen statt auf der Startseite zu landen. */
    val startWithLastChannel: Boolean = false,
    /** Beim Aufwachen und Neustart des Geräts StreamHub öffnen (siehe core/autostart). */
    val autostart: Boolean = false,
    /** Sprachbefehle über Hermes annehmen und Status/Programm dafür in den Redis schreiben. */
    val voiceControl: Boolean = true,
    /** Unter welchem Raum Hermes dieses Gerät anspricht; leer = nach Gerätetyp (siehe RemoteControl). */
    val room: String = "",
    /**
     * Fernseher bei der Wiedergabe auf die Bildrate des Videos umschalten (50 Hz fürs Fernsehen,
     * 23,976 Hz für Filme). Kostet beim Start einen kurzen schwarzen Moment, wenn umgeschaltet wird.
     */
    val matchFrameRate: Boolean = true,
    /**
     * Mit [matchFrameRate]: Auch die Menüs laufen in der Rate der Sender. Dann schaltet der Fernseher einmal beim
     * Öffnen von StreamHub um statt vor jedem Sender (siehe RefreshRates).
     */
    val menusAtChannelRate: Boolean = true,
    /**
     * Ton durchreichen oder selbst dekodieren (siehe [AudioOutputMode]). Ab Werk "Automatisch" auf
     * jedem Gerät - das geht auch, wenn der Receiver mal aus ist.
     */
    val audioOutput: AudioOutputMode = AudioOutputMode.AUTO,
    /**
     * Live-Sender über Dispatcharr abspielen (siehe DispatcharrLive): dann können mehrere Geräte
     * denselben Sender gleichzeitig sehen. Aus = direkt beim Anbieter wie früher.
     */
    val liveViaDispatcharr: Boolean = true,
    /** Reihenfolge im Film- bzw. Serienraster (CatalogSort.name); leer = wie beim Anbieter. */
    val vodSort: String = "",
    val seriesSort: String = "",
    /** Filter "Nur ungesehene" im Film- bzw. Serienraster. */
    val vodUnwatchedOnly: Boolean = false,
    val seriesUnwatchedOnly: Boolean = false,
    /** Reihenfolge/Sichtbarkeit der Startseiten-Zeilen, siehe [HomeLayout]. */
    val homeLayout: HomeLayout = HomeLayout.DEFAULT,
    /** Bildschirmschoner in den Menüs nach so vielen Minuten ohne Tastendruck; 0 = aus. */
    val screensaverMinutes: Int = 5,
    /** Spielstände in der Sport-Übersicht. Ab Werk aus: das Bild liegt bis zu ~30 s hinter dem Live-Stand. */
    val showScores: Boolean = false,
    /** Startseite und Bildschirmschoner zu Weihnachten, Silvester und Ostern schmücken (siehe Festival). */
    val festiveDecor: Boolean = true,
    /** Fehlt beim Anbieter eine Beschreibung, bei Wikipedia und TVmaze nachsehen (siehe ExternalPlots). */
    val externalPlots: Boolean = true,
    /** Angefangene Titel auch auf dem Startbildschirm des Fernsehers zeigen (nur Android TV). */
    val tvHomeRow: Boolean = true,
    /** Welche Apps in der Streaming-Leiste stehen und in welcher Reihenfolge; die ganze Leiste ist eine Zeile in [homeLayout]. */
    val streamingApps: StreamingAppChoice = StreamingAppChoice(),
    /** Größe, Farbe und Hintergrund der Untertitel. */
    val subtitleLook: SubtitleLook = SubtitleLook(),
    /** Sprache von Ton und Untertiteln. */
    val trackLanguages: TrackLanguages = TrackLanguages(),
)

class AppSettingsStore(private val context: Context) {

    private val showChannelNumbersKey = booleanPreferencesKey("show_channel_numbers")
    private val hideSeparatorsKey = booleanPreferencesKey("hide_separators")
    private val autostartKey = booleanPreferencesKey("autostart")
    private val startWithLastChannelKey = booleanPreferencesKey("start_with_last_channel")
    private val voiceControlKey = booleanPreferencesKey("voice_control")
    private val roomKey = stringPreferencesKey("voice_room")
    private val matchFrameRateKey = booleanPreferencesKey("match_frame_rate")
    private val menusAtChannelRateKey = booleanPreferencesKey("menus_at_channel_rate")
    private val audioOutputKey = stringPreferencesKey("audio_output")
    private val liveViaDispatcharrKey = booleanPreferencesKey("live_via_dispatcharr")
    private val vodSortKey = stringPreferencesKey("vod_sort")
    private val seriesSortKey = stringPreferencesKey("series_sort")
    private val vodUnwatchedOnlyKey = booleanPreferencesKey("vod_unwatched_only")
    private val seriesUnwatchedOnlyKey = booleanPreferencesKey("series_unwatched_only")
    private val homeLayoutKey = stringPreferencesKey("home_layout")
    private val screensaverMinutesKey = intPreferencesKey("screensaver_minutes")
    private val showScoresKey = booleanPreferencesKey("show_scores")
    private val festiveDecorKey = booleanPreferencesKey("festive_decor")
    private val externalPlotsKey = booleanPreferencesKey("external_plots")
    private val tvHomeRowKey = booleanPreferencesKey("tv_home_row")
    private val streamingAppsKey = stringPreferencesKey("streaming_apps")
    private val streamingAppOrderKey = stringPreferencesKey("streaming_app_order")
    private val subtitleSizeKey = stringPreferencesKey("subtitle_size")
    private val subtitleColorKey = stringPreferencesKey("subtitle_color")
    private val subtitleBackgroundKey = stringPreferencesKey("subtitle_background")
    private val audioLanguageKey = stringPreferencesKey("audio_language")
    private val subtitleModeKey = stringPreferencesKey("subtitle_mode")
    private val subtitleLanguageKey = stringPreferencesKey("subtitle_language")

    val settings: Flow<AppSettings> = context.appSettingsDataStore.data.map { prefs ->
        AppSettings(
            showChannelNumbers = prefs[showChannelNumbersKey] ?: false,
            hideSeparators = prefs[hideSeparatorsKey] ?: true,
            startWithLastChannel = prefs[startWithLastChannelKey] ?: false,
            autostart = prefs[autostartKey] ?: false,
            voiceControl = prefs[voiceControlKey] ?: true,
            room = prefs[roomKey] ?: "",
            matchFrameRate = prefs[matchFrameRateKey] ?: true,
            menusAtChannelRate = prefs[menusAtChannelRateKey] ?: true,
            audioOutput = AudioOutputMode.parse(prefs[audioOutputKey]),
            liveViaDispatcharr = prefs[liveViaDispatcharrKey] ?: true,
            vodSort = prefs[vodSortKey] ?: "",
            seriesSort = prefs[seriesSortKey] ?: "",
            vodUnwatchedOnly = prefs[vodUnwatchedOnlyKey] ?: false,
            seriesUnwatchedOnly = prefs[seriesUnwatchedOnlyKey] ?: false,
            homeLayout = HomeLayout.parse(prefs[homeLayoutKey]),
            screensaverMinutes = prefs[screensaverMinutesKey] ?: 5,
            showScores = prefs[showScoresKey] ?: false,
            festiveDecor = prefs[festiveDecorKey] ?: true,
            externalPlots = prefs[externalPlotsKey] ?: true,
            tvHomeRow = prefs[tvHomeRowKey] ?: true,
            streamingApps = StreamingAppChoice.parse(prefs[streamingAppsKey], prefs[streamingAppOrderKey]),
            subtitleLook = SubtitleLook.of(prefs[subtitleSizeKey], prefs[subtitleColorKey], prefs[subtitleBackgroundKey]),
            trackLanguages = TrackLanguages.parse(prefs[audioLanguageKey], prefs[subtitleModeKey], prefs[subtitleLanguageKey]),
        )
    }

    /**
     * Was mit einer Sicherung auf ein anderes Gerät umzieht. Nicht dabei: Raum, Sprachsteuerung,
     * Tonausgabe, Bildwiederholrate, Startbildschirm, Autostart und Dispatcharr - das hängt am Gerät und am Fernseher davor.
     */
    private val portableSwitches = listOf(
        showChannelNumbersKey, startWithLastChannelKey, vodUnwatchedOnlyKey, seriesUnwatchedOnlyKey, showScoresKey,
        festiveDecorKey, externalPlotsKey, hideSeparatorsKey,
    )
    private val portableTexts = listOf(
        vodSortKey, seriesSortKey, homeLayoutKey, streamingAppsKey, streamingAppOrderKey,
        subtitleSizeKey, subtitleColorKey, subtitleBackgroundKey, audioLanguageKey, subtitleModeKey, subtitleLanguageKey,
    )

    /** Nur ausdrücklich Eingestelltes - was auf Werkseinstellung steht, fehlt. */
    suspend fun export(): Map<String, String> {
        val prefs = context.appSettingsDataStore.data.first()
        return (portableSwitches + portableTexts + screensaverMinutesKey)
            .mapNotNull { key -> prefs[key]?.let { key.name to it.toString() } }
            .toMap()
    }

    /** Gegenstück zu [export]; Unbekanntes (aus einer neueren Version) wird übergangen. */
    suspend fun import(values: Map<String, String>) {
        context.appSettingsDataStore.edit { prefs ->
            portableSwitches.forEach { key -> values[key.name]?.toBooleanStrictOrNull()?.let { prefs[key] = it } }
            portableTexts.forEach { key -> values[key.name]?.let { prefs[key] = it } }
            values[screensaverMinutesKey.name]?.toIntOrNull()?.let { prefs[screensaverMinutesKey] = it }
        }
    }

    suspend fun setVoiceControl(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[voiceControlKey] = enabled }
    }

    suspend fun setRoom(room: String) {
        context.appSettingsDataStore.edit { it[roomKey] = room }
    }

    suspend fun setShowChannelNumbers(show: Boolean) {
        context.appSettingsDataStore.edit { it[showChannelNumbersKey] = show }
    }

    suspend fun setStartWithLastChannel(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[startWithLastChannelKey] = enabled }
    }

    suspend fun setHideSeparators(hide: Boolean) {
        context.appSettingsDataStore.edit { it[hideSeparatorsKey] = hide }
    }

    suspend fun setAutostart(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[autostartKey] = enabled }
    }

    suspend fun setMatchFrameRate(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[matchFrameRateKey] = enabled }
    }

    suspend fun setMenusAtChannelRate(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[menusAtChannelRateKey] = enabled }
    }

    suspend fun setAudioOutput(mode: AudioOutputMode) {
        context.appSettingsDataStore.edit { it[audioOutputKey] = mode.name }
    }

    suspend fun setLiveViaDispatcharr(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[liveViaDispatcharrKey] = enabled }
    }

    suspend fun setVodSort(sort: String) {
        context.appSettingsDataStore.edit { it[vodSortKey] = sort }
    }

    suspend fun setSeriesSort(sort: String) {
        context.appSettingsDataStore.edit { it[seriesSortKey] = sort }
    }

    suspend fun setVodUnwatchedOnly(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[vodUnwatchedOnlyKey] = enabled }
    }

    suspend fun setShowScores(show: Boolean) {
        context.appSettingsDataStore.edit { it[showScoresKey] = show }
    }

    suspend fun setFestiveDecor(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[festiveDecorKey] = enabled }
    }

    suspend fun setExternalPlots(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[externalPlotsKey] = enabled }
    }

    suspend fun setTvHomeRow(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[tvHomeRowKey] = enabled }
    }

    suspend fun setStreamingAppShown(packageName: String, shown: Boolean) {
        context.appSettingsDataStore.edit { prefs ->
            prefs[streamingAppsKey] = StreamingAppChoice.parse(prefs[streamingAppsKey]).with(packageName, shown).serialize()
        }
    }

    /** Leer = wieder die Reihenfolge ab Werk. */
    suspend fun setStreamingAppOrder(order: List<String>) {
        context.appSettingsDataStore.edit { it[streamingAppOrderKey] = StreamingAppChoice(order = order).serializeOrder() }
    }

    suspend fun setSubtitleLook(look: SubtitleLook) {
        context.appSettingsDataStore.edit {
            it[subtitleSizeKey] = look.size.name
            it[subtitleColorKey] = look.color.name
            it[subtitleBackgroundKey] = look.background.name
        }
    }

    suspend fun setTrackLanguages(languages: TrackLanguages) {
        context.appSettingsDataStore.edit {
            it[audioLanguageKey] = languages.audio
            it[subtitleModeKey] = languages.subtitleMode.name
            it[subtitleLanguageKey] = languages.subtitles
        }
    }

    suspend fun setScreensaverMinutes(minutes: Int) {
        context.appSettingsDataStore.edit { it[screensaverMinutesKey] = minutes }
    }

    suspend fun setHomeLayout(layout: HomeLayout) {
        context.appSettingsDataStore.edit { it[homeLayoutKey] = layout.serialize() }
    }

    suspend fun setSeriesUnwatchedOnly(enabled: Boolean) {
        context.appSettingsDataStore.edit { it[seriesUnwatchedOnlyKey] = enabled }
    }
}

/**
 * Anzeige-Vorlieben für Stellen tief in der Oberfläche (Senderkachel, Senderliste, EPG-Zeile) -
 * statt sie durch ein halbes Dutzend Funktionssignaturen zu reichen.
 */
val LocalAppSettings = compositionLocalOf { AppSettings() }

/** "12  Das Erste" oder nur "Das Erste", je nach Einstellung. */
fun channelLabel(num: Int?, name: String, settings: AppSettings): String =
    if (num != null && settings.showChannelNumbers) "$num  $name" else name
