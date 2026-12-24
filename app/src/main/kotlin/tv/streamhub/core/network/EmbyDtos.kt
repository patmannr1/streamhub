package tv.streamhub.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class EmbyAuthRequest(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val password: String,
)

@Serializable
data class EmbyAuthResponse(
    @SerialName("User") val user: EmbyUserDto? = null,
    @SerialName("AccessToken") val accessToken: String? = null,
)

@Serializable
data class EmbyUserDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String? = null,
)

@Serializable
data class EmbyItemsResponse(
    @SerialName("Items") val items: List<EmbyItemDto> = emptyList(),
)

/** Ein Emby-"Item" ist je nach Kontext eine Bibliothek (View), ein Film/Album/Foto oder eine Episode. */
@Serializable
data class EmbyItemDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String? = null,
    @SerialName("CollectionType") val collectionType: String? = null,
    @SerialName("Overview") val overview: String? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ImageTags") val imageTags: EmbyImageTagsDto? = null,
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("CommunityRating") val communityRating: Double? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("BackdropImageTags") val backdropImageTags: List<String> = emptyList(),
    @SerialName("RemoteTrailers") val remoteTrailers: List<EmbyRemoteTrailerDto> = emptyList(),
    /** Mitwirkende - liefern Emby und Jellyfin nur beim Abruf eines einzelnen Titels. */
    @SerialName("People") val people: List<EmbyPersonDto>? = null,
    /** Nutzerbezogener Stand (gesehen/Fortsetzen-Punkt) - von /Users/{id}/Items standardmäßig mitgeliefert. */
    @SerialName("UserData") val userData: EmbyUserDataDto? = null,
    /** Nur auf Anfrage (Fields=Chapters): Kapitel samt der Marken für den Vorspann, siehe IntroSpan. */
    @SerialName("Chapters") val chapters: List<EmbyChapterDto>? = null,
)

@Serializable
data class EmbyPersonDto(
    @SerialName("Name") val name: String? = null,
    /** "Actor", "Director", "Writer", "Producer" … */
    @SerialName("Type") val type: String? = null,
)

@Serializable
data class EmbyChapterDto(
    @SerialName("StartPositionTicks") val startPositionTicks: Long? = null,
    /** "Chapter", "IntroStart", "IntroEnd" oder "CreditsStart"; Jellyfin kennt das Feld nicht. */
    @SerialName("MarkerType") val markerType: String? = null,
)

/** Antwort von Jellyfins /MediaSegments/{id} (ab 10.10). */
@Serializable
data class JellyfinSegmentsResponse(
    @SerialName("Items") val items: List<JellyfinSegmentDto> = emptyList(),
)

@Serializable
data class JellyfinSegmentDto(
    /** "Intro", "Outro", "Recap", "Preview", "Commercial" oder "Unknown". */
    @SerialName("Type") val type: String? = null,
    @SerialName("StartTicks") val startTicks: Long? = null,
    @SerialName("EndTicks") val endTicks: Long? = null,
)

@Serializable
data class EmbyUserDataDto(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0L,
    @SerialName("Played") val played: Boolean = false,
)

/**
 * Wiedergabe-Meldung an /Sessions/Playing[/Progress|/Stopped]. Bewusst OHNE Default-Werte: das
 * Json-Setup der App kodiert Defaults nicht (encodeDefaults = false) - ein Feld mit Default würde
 * im Request schlicht fehlen.
 */
@Serializable
data class EmbyPlaybackReport(
    @SerialName("ItemId") val itemId: String,
    // Pflicht für /Sessions/Playing und /Progress: ohne sie antwortet Emby mit 400
    // "Value cannot be null. (Parameter 'key')" - nur /Stopped kommt ohne aus.
    @SerialName("MediaSourceId") val mediaSourceId: String,
    @SerialName("PlaySessionId") val playSessionId: String,
    @SerialName("PositionTicks") val positionTicks: Long,
    @SerialName("IsPaused") val isPaused: Boolean,
    @SerialName("CanSeek") val canSeek: Boolean,
    @SerialName("PlayMethod") val playMethod: String,
)

@Serializable
data class EmbyPlaybackInfoResponse(
    @SerialName("MediaSources") val mediaSources: List<EmbyMediaSourceDto> = emptyList(),
    @SerialName("PlaySessionId") val playSessionId: String? = null,
)

@Serializable
data class EmbyMediaSourceDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("MediaStreams") val mediaStreams: List<EmbyMediaStreamDto> = emptyList(),
)

/** Eine Spur der Datei - hier nur für die Bildrate des Videos gebraucht. */
@Serializable
data class EmbyMediaStreamDto(
    @SerialName("Type") val type: String? = null,
    @SerialName("RealFrameRate") val realFrameRate: Float? = null,
    @SerialName("AverageFrameRate") val averageFrameRate: Float? = null,
)

@Serializable
data class EmbyImageTagsDto(
    @SerialName("Primary") val primary: String? = null,
)

@Serializable
data class EmbyRemoteTrailerDto(
    @SerialName("Url") val url: String? = null,
    @SerialName("Name") val name: String? = null,
)
