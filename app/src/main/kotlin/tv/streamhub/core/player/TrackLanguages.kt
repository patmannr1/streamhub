package tv.streamhub.core.player

import java.util.Locale

/** Wann Untertitel von selbst erscheinen. */
enum class SubtitleMode(val label: String) {
    AUTO("automatisch"),
    FOREIGN("bei fremdsprachigem Ton"),
    ALWAYS("immer"),
    NEVER("nie"),
}

/**
 * Welche Tonspur von selbst läuft und welche Untertitel erscheinen. Ab Werk Deutsch, sonst Englisch, und
 * Untertitel nur dort, wo der Film sie selbst vorgibt. Im Player lässt sich beides jederzeit umstellen.
 *
 * Sprachen als Kürzel, wie Media3 sie nach dem Vereinheitlichen liefert ("deu" und "ger" → "de").
 */
data class TrackLanguages(
    /** Kürzel oder [ORIGINAL]. */
    val audio: String = GERMAN,
    val subtitleMode: SubtitleMode = SubtitleMode.AUTO,
    val subtitles: String = GERMAN,
) {
    private val fallbacks = listOf(audio, GERMAN, ENGLISH).distinct()

    /** Für die erste Auswahl durch ExoPlayer, die wichtigste zuerst. */
    val preferredAudio: List<String> get() = if (audio == ORIGINAL) ORIGINAL_CODES + ENGLISH else fallbacks

    /**
     * Wie gut eine Tonspur passt, je höher desto besser; 0 = gar nicht.
     *
     * Originalton: welche Spur das ist, steht in kaum einer Datei. Gekennzeichnet ist er höchstens bei
     * Fernsehsendern ("qaa", "mul"), sonst gilt Englisch und danach jede andere Sprache als Original -
     * Deutsch erst, wenn es nichts anderes gibt.
     */
    fun audioRank(language: String?): Int = when {
        audio != ORIGINAL -> fallbacks.indexOf(language).let { if (it < 0) 0 else fallbacks.size - it }
        language == null || language in UNKNOWN_CODES -> 0
        language in ORIGINAL_CODES -> 4
        language == ENGLISH -> 3
        language == GERMAN -> 1
        else -> 2
    }

    /** Untertitel in dieser Sprache einschalten; null = nichts vorgeben. [audioLanguage]: der laufende Ton, null = unbekannt. */
    fun subtitlesFor(audioLanguage: String?): String? = when (subtitleMode) {
        SubtitleMode.ALWAYS -> subtitles
        SubtitleMode.FOREIGN -> subtitles.takeIf { audioLanguage != null && audioLanguage !in UNKNOWN_CODES && audioLanguage != it }
        SubtitleMode.AUTO, SubtitleMode.NEVER -> null
    }

    companion object {
        const val ORIGINAL = "original"
        private const val GERMAN = "de"
        private const val ENGLISH = "en"

        private val ORIGINAL_CODES = listOf("qaa", "mul")

        /** Ohne Sprache; "mis" senden ARD und ZDF bei der Hörfassung. */
        private val UNKNOWN_CODES = setOf("und", "mis", "zxx")

        /** Kroatisch, Serbisch und Bosnisch fasst Media3 unter einem Kürzel zusammen. */
        private const val SERBO_CROATIAN = "hbs"

        val SUBTITLE_CHOICES = listOf(GERMAN, ENGLISH, "tr", "ru", "uk", "pl", "ar", "fr", "it", "es", "pt", "nl", "ro", "el", SERBO_CROATIAN)
        val AUDIO_CHOICES = listOf(GERMAN, ORIGINAL) + SUBTITLE_CHOICES.drop(1)

        fun name(code: String): String = when (code) {
            ORIGINAL -> "Originalton"
            SERBO_CROATIAN -> "Kroatisch, Serbisch, Bosnisch"
            else -> Locale(code).getDisplayLanguage(Locale.GERMAN).ifBlank { code.uppercase() }
        }

        fun parse(audio: String?, mode: String?, subtitles: String?) = TrackLanguages(
            audio = audio?.takeIf { it in AUDIO_CHOICES } ?: GERMAN,
            subtitleMode = SubtitleMode.entries.firstOrNull { it.name == mode } ?: SubtitleMode.AUTO,
            subtitles = subtitles?.takeIf { it in SUBTITLE_CHOICES } ?: GERMAN,
        )
    }
}
