package tv.streamhub.core.epg

import androidx.compose.ui.graphics.Color
import tv.streamhub.core.livetv.ChannelGrouping
import java.util.Calendar

/**
 * Grobe Sparte einer Sendung für die Farben im Programmraster. Der Anbieter liefert im XMLTV keine
 * einzige Genre-Angabe (gezählt: 0 von 201.135 Sendungen) und die Beschreibungen kommen in vielen
 * Sprachen - deshalb abgeleitet: zuerst aus eindeutigen Titeln, dann aus dem Sender, zuletzt lange
 * Abendsendungen als Film. Bewusst vorsichtig: lieber keine Farbe als eine falsche.
 */
enum class ProgramGenre(val label: String, val color: Color) {
    FILM("Film", Color(0xFF3E5C9A)),
    SERIES("Serie", Color(0xFF6B4E99)),
    SPORT("Sport", Color(0xFF2F7D52)),
    NEWS("Nachrichten", Color(0xFF9A4040)),
    DOCUMENTARY("Doku", Color(0xFF2D7C80)),
    KIDS("Kinder", Color(0xFFB0702E)),
    MUSIC("Musik", Color(0xFF8E3F72)),
    ;

    companion object {
        private fun words(vararg patterns: String) =
            Regex("""(?<![\p{L}\d])(?:${patterns.joinToString("|")})(?![\p{L}\d])""", RegexOption.IGNORE_CASE)

        private val NEWS_TITLE = words(
            "tagesschau", "tagesthemen", "heute journal", "heute", "heute xpress", "rtl aktuell", "newstime",
            "nachrichten", "news", "brennpunkt", "morgenmagazin", "mittagsmagazin", "zib \\d*", "wetter",
        )
        private val SPORT_TITLE = words(
            "fußball", "fussball", "bundesliga", "2\\. bundesliga", "champions league", "europa league", "conference league",
            "dfb-pokal", "sportschau", "sportstudio", "formel 1", "motogp", "tennis", "handball", "basketball",
            "eishockey", "nfl", "nhl", "nba", "mlb", "boxen", "darts", "snooker", "radsport", "tour de france",
            "biathlon", "ski alpin", "skispringen", "uefa", "olympia", "live-spiel", "spieltag",
        )
        private val SERIES_MARK = Regex("""\b(?:staffel \d+|folge \d+|episode \d+|s\d{1,2}\s?e\d{1,3})\b""", RegexOption.IGNORE_CASE)
        private val DOCU_TITLE = words("doku", "dokumentation", "reportage", "terra x", "universum", "planet e")

        private val SPORT_CHANNEL = words(
            "sport\\d*", "sports", "dazn", "eurosport", "sportdigital\\w*", "myteamtv", "nfl", "nhl", "nba",
            "f1", "formel 1", "motorvision", "red bull tv", "magenta sport", "sport1",
        )
        private val KIDS_CHANNEL = words(
            "kika", "nick\\w*", "toggo\\w*", "super rtl", "disney\\w*", "cartoon\\w*", "boomerang", "kids",
            "junior", "baby", "fix ?& ?foxi", "rtlkids",
        )
        private val NEWS_CHANNEL = words(
            "n-tv", "ntv", "welt", "tagesschau24", "euronews", "cnn", "bbc news", "cnbc", "bloomberg",
            "france 24", "sky news", "al jazeera", "phoenix",
        )
        private val DOCU_CHANNEL = words(
            "discovery\\w*", "nat ?geo\\w*", "national geographic", "history", "spiegel \\w+", "zdfinfo",
            "animal planet", "crime\\+investigation", "crime & investigation", "dmax", "curiosity", "doku\\w*",
        )
        private val MUSIC_CHANNEL = words("mtv", "deluxe music", "schlager\\w*", "music", "musik", "folx", "volksmusik\\w*", "vh1")
        private val FILM_CHANNEL = words("cinema", "kino", "film", "filme", "movies?", "tnt film", "sky cinema \\w+")

        /** Sparte einer Sendung; null = nicht sicher zuzuordnen. [channelName] mit oder ohne "DE: " und Qualitätszusatz. */
        fun of(title: String, description: String?, startMillis: Long, endMillis: Long, channelName: String): ProgramGenre? {
            if (NEWS_TITLE.containsMatchIn(title)) return NEWS
            if (SPORT_TITLE.containsMatchIn(title)) return SPORT
            if (SERIES_MARK.containsMatchIn(title) || description?.let { SERIES_MARK.containsMatchIn(it.take(80)) } == true) return SERIES
            channelGenre(channelName)?.let { return it }
            if (DOCU_TITLE.containsMatchIn(title)) return DOCUMENTARY
            // Lange Abendsendung ohne andere Zuordnung: meist ein Spielfilm (gelegentlich eine große Show).
            val minutes = (endMillis - startMillis) / 60_000
            val hour = Calendar.getInstance().apply { timeInMillis = startMillis }.get(Calendar.HOUR_OF_DAY)
            if (minutes in 80..200 && (hour >= 19 || hour <= 1)) return FILM
            return null
        }

        private fun channelGenre(channelName: String): ProgramGenre? {
            val name = ChannelGrouping.baseName(channelName).substringAfter(": ")
            return when {
                KIDS_CHANNEL.containsMatchIn(name) -> KIDS
                SPORT_CHANNEL.containsMatchIn(name) -> SPORT
                NEWS_CHANNEL.containsMatchIn(name) -> NEWS
                DOCU_CHANNEL.containsMatchIn(name) -> DOCUMENTARY
                MUSIC_CHANNEL.containsMatchIn(name) -> MUSIC
                FILM_CHANNEL.containsMatchIn(name) -> FILM
                else -> null
            }
        }
    }
}
