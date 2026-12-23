package tv.streamhub.core.repository

/**
 * Gesehen-Stand für Xtream-Filme und -Folgen, abgeleitet aus dem Wiedergabeverlauf (Emby führt
 * seinen eigenen). Ab dieser Grenze gilt ein Titel als gesehen - dieselbe wie bei "Weiterschauen":
 * was dort herausfällt, bekommt den Haken. Der Verlauf wird zwischen den Geräten abgeglichen, die
 * Haken stimmen deshalb auf beiden.
 */
const val WATCHED_FRACTION = 0.95f

/**
 * Abzeichen wie bei Emby-Kacheln; null = nicht (zu Ende) gesehen. [compact] für Kacheln mit
 * Bewertung oben rechts - auf den schmalen Postern überlappte "✓ Gesehen" sonst mit ihr.
 */
fun watchedBadge(fraction: Float?, compact: Boolean = false): String? =
    if (fraction != null && fraction >= WATCHED_FRACTION) (if (compact) "✓" else "✓ Gesehen") else null

/** Fortschrittsbalken nur für angefangene Titel - ein gesehener trägt den Haken stattdessen. */
fun startedFraction(fraction: Float?): Float? = fraction?.takeIf { it > 0.01f && it < WATCHED_FRACTION }

fun vodWatchKey(streamId: Int) = "vod_$streamId"

/**
 * Derselbe Film steht beim Anbieter oft in mehreren Kategorien unter verschiedenen Stream-IDs
 * ("Alle Filme (2026)" und "Neu"). Gesehen ist er trotzdem - deshalb zusätzlich nach Titel, und zwar
 * ohne Qualitätsangabe ("… 4K"), siehe [FilmVersions].
 */
fun vodTitleKey(title: String) = "vodtitle:" + FilmVersions.titleKey(title)

/** Schlüssel nach Titel (Film) bzw. Serie/Staffel/Folge eines Verlaufseintrags - siehe [vodFraction], [episodeFraction]. */
fun watchTitleKey(contentKey: String, title: String, subtitle: String?): String? = when {
    title.isBlank() -> null
    contentKey.startsWith("vod_") -> vodTitleKey(title)
    contentKey.startsWith("episode_") -> episodeTitleKey(title, subtitle)
    else -> null
}

/**
 * Gesehener Anteil eines Films: der weiteste Stand unter allen Fassungen - wer in HD anfängt und in 4K
 * zu Ende schaut, hat ihn gesehen. Ohne Jahr im Titel zählt zuerst der eigene Eintrag ("Halloween").
 */
fun Map<String, Float>.vodFraction(streamId: Int, title: String): Float? {
    val own = this[vodWatchKey(streamId)]
    val film = this[vodTitleKey(title)]
    return if (own != null && film != null) (if (FilmVersions.hasYear(title)) maxOf(own, film) else own) else own ?: film
}

fun episodeWatchKey(episodeId: String) = "episode_$episodeId"

private val EPISODE_CODE = Regex("""Staffel (\d+) · Folge (\d+)""")

/**
 * Folgen zusätzlich nach Serie/Staffel/Folge: der Anbieter stellt Folgen gelegentlich neu ein (bessere
 * Fassung, neuer Titel) und vergibt dabei neue IDs - "Carrie (2026)" Folge 3 war gesehen, hatte aber
 * inzwischen eine andere ID. Dieselbe Folge in "Serien" und "Serien - UHD" zählt damit auch als eine,
 * siehe [SeriesVersions].
 */
fun episodeTitleKey(seriesTitle: String, season: Int, episode: Int) = "eptitle:${SeriesVersions.titleKey(seriesTitle)}|$season|$episode"

/** Aus dem Untertitel eines Verlaufseintrags ("Staffel 1 · Folge 3 · …"); null, wenn er nicht so aussieht. */
fun episodeTitleKey(seriesTitle: String, subtitle: String?): String? =
    subtitle?.let(EPISODE_CODE::find)?.let { episodeTitleKey(seriesTitle, it.groupValues[1].toInt(), it.groupValues[2].toInt()) }

/** Gesehener Anteil einer Folge: der weiteste Stand unter allen Fassungen, wie bei [vodFraction]. */
fun Map<String, Float>.episodeFraction(episodeId: String, seriesTitle: String, season: Int, episode: Int): Float? {
    val own = this[episodeWatchKey(episodeId)]
    val any = this[episodeTitleKey(seriesTitle, season, episode)]
    return if (own != null && any != null) (if (SeriesVersions.hasYear(seriesTitle)) maxOf(own, any) else own) else own ?: any
}

/** Für das Menü: true = alle Folgen gesehen, false = keine, null = ein Teil. */
fun seriesWatchState(fraction: Float?): Boolean? = when {
    fraction == null || fraction <= 0f -> false
    fraction >= WATCHED_FRACTION -> true
    else -> null
}

/**
 * Wie viel einer Serie gesehen ist: gesehene Folgen (nach Serie/Staffel/Folge gezählt) durch die
 * bekannten (SeriesUpdates: Lieblingsserien und jede hier geöffnete Serie). Ohne bekannte Folgen: null.
 */
class SeriesWatchIndex(private val watchedByTitle: Map<String, Int>, private val episodeCounts: Map<Int, Int>) {
    fun fraction(seriesId: Int, seriesTitle: String): Float? {
        val total = episodeCounts[seriesId]?.takeIf { it > 0 } ?: return null
        val watched = watchedByTitle[SeriesVersions.titleKey(seriesTitle)] ?: return null
        return (watched.toFloat() / total).coerceAtMost(1f)
    }

    companion object {
        val EMPTY = SeriesWatchIndex(emptyMap(), emptyMap())

        fun build(progress: Map<String, Float>, episodeCounts: Map<Int, Int>): SeriesWatchIndex {
            val watched = HashMap<String, Int>()
            for ((key, fraction) in progress) {
                if (!key.startsWith("eptitle:") || fraction < WATCHED_FRACTION) continue
                val series = key.removePrefix("eptitle:").substringBeforeLast('|').substringBeforeLast('|')
                watched[series] = (watched[series] ?: 0) + 1
            }
            return SeriesWatchIndex(watched, episodeCounts)
        }
    }
}

/**
 * Mit welcher Folge es weitergeht ([ordered] in Abspielreihenfolge): eine angefangene nach der
 * letzten gesehenen, sonst die erste ungesehene danach - und ist dahinter alles gesehen (Folgen
 * außer der Reihe), die erste ungesehene überhaupt. null = noch nichts angefangen oder alles
 * gesehen - dann gibt es keinen "Weiter mit"-Knopf.
 */
fun <T> nextEpisode(ordered: List<T>, fraction: (T) -> Float?): T? {
    val lastWatched = ordered.indexOfLast { (fraction(it) ?: 0f) >= WATCHED_FRACTION }
    ordered.withIndex().lastOrNull { (index, episode) -> index > lastWatched && startedFraction(fraction(episode)) != null }
        ?.let { return it.value }
    if (lastWatched < 0) return null
    val unwatched = { episode: T -> (fraction(episode) ?: 0f) < WATCHED_FRACTION }
    return ordered.drop(lastWatched + 1).firstOrNull(unwatched) ?: ordered.firstOrNull(unwatched)
}

/** "Weiter mit Folge 4" bzw. bei mehreren Staffeln "Weiter mit Staffel 2 · Folge 4". */
fun continueLabel(season: Int?, episode: Int?, multipleSeasons: Boolean): String = when {
    episode == null -> "Weiterschauen"
    multipleSeasons && season != null -> "Weiter mit Staffel $season · Folge $episode"
    else -> "Weiter mit Folge $episode"
}
