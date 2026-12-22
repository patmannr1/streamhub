package tv.streamhub.core.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.ChannelStreamUrl
import tv.streamhub.core.database.LiveCategoryEntity
import tv.streamhub.core.database.LiveChannelEntity
import tv.streamhub.core.database.VodItemEntity
import tv.streamhub.core.description.ExternalPlots
import tv.streamhub.core.livetv.M3uEntry
import tv.streamhub.core.livetv.M3uPlaylist
import tv.streamhub.core.network.XtreamApiService
import tv.streamhub.core.network.XtreamEpisodeDto
import tv.streamhub.core.network.XtreamLiveCategoryDto
import tv.streamhub.core.network.XtreamLiveStreamDto
import tv.streamhub.core.network.XtreamLoginResponse
import tv.streamhub.core.network.XtreamSeriesInfoResponse
import tv.streamhub.core.network.XtreamServerInfo
import tv.streamhub.core.network.XtreamUserInfo
import tv.streamhub.core.network.XtreamVodCategoryDto
import tv.streamhub.core.network.XtreamVodInfoResponse
import tv.streamhub.core.network.XtreamVodStreamDto
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.security.XtreamCredentials
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation

/** Zwei Anbieter nebeneinander, die dieselben Nummern vergeben - Datenbank und Schnittstelle nachgestellt. */
class XtreamProvidersTest {
    private val a = TvProvider(0, XtreamCredentials("http://a.tv:80", "max", "pa"))
    private val b = TvProvider(3, XtreamCredentials("http://b.tv/", "eva", "pb"))
    private fun inB(original: Int) = ProviderIds.id(3, original)!!

    private val channels = LinkedHashMap<Int, LiveChannelEntity>()
    private val categories = MutableStateFlow<List<LiveCategoryEntity>>(emptyList())
    private val films = LinkedHashMap<Int, VodItemEntity>()

    /** Anfragen an die Anbieter: "b.tv getVodInfo 7". */
    private val calls = ArrayList<String>()

    /** Server, die gerade nicht antworten. */
    private val down = HashSet<String>()
    private var whileLoading: (host: String) -> Unit = {}

    private val repository = XtreamRepository(
        liveTvDao = fake { name, args ->
            when (name) {
                "replaceCatalog" -> {
                    val slot = args[0] as Int
                    categories.value = categories.value.filter { ProviderIds.slotOf(it.categoryId) != slot } + args.list<LiveCategoryEntity>(1)
                    channels.keys.removeAll { ProviderIds.slotOf(it) == slot }
                    args.list<LiveChannelEntity>(2).associateByTo(channels) { it.streamId }
                }
                "observeCategories" -> categories
                "streamUrls" -> channels.values.mapNotNull { c -> c.streamUrl?.let { ChannelStreamUrl(c.streamId, it) } }
                "epgChannelIds" -> channels.values.mapNotNull { it.epgChannelId }
                else -> error(name)
            }
        },
        epgDao = fake { name, _ -> error(name) },
        listPrefDao = fake { name, _ -> error(name) },
        syncDao = fake { name, _ -> error(name) },
        vodDao = fake { name, args ->
            when (name) {
                "replaceCatalog" -> {
                    films.keys.removeAll { ProviderIds.slotOf(it) == args[0] }
                    args.list<VodItemEntity>(2).associateByTo(films) { it.streamId }
                }
                else -> error(name)
            }
        },
        seriesDao = fake { name, _ -> if (name == "replaceCatalog") Unit else error(name) },
        apiFactory = { url -> server(TvProvider.hostOf(url)) },
        externalPlots = ExternalPlots(fake { name, _ -> error(name) }, fake { name, _ -> error(name) }, fake { name, _ -> error(name) }, { false }),
    )

    private fun server(host: String): XtreamApiService = fake { name, args ->
        calls += (listOf(host, name) + args.filterIsInstance<Int>()).joinToString(" ")
        if (host in down) error("Zeitüberschreitung")
        when (name) {
            "login" -> XtreamLoginResponse(
                XtreamUserInfo(auth = 1, status = "Active", maxConnections = if (host == "a.tv") "1" else "2"),
                XtreamServerInfo(timezone = if (host == "a.tv") "Europe/Berlin" else "America/New_York"),
            )
            "getLiveCategories" -> listOf(XtreamLiveCategoryDto("1", "Deutschland $host"))
            "getLiveStreams" -> {
                whileLoading(host)
                listOf(XtreamLiveStreamDto(101, "ARD HD", categoryId = "1", epgChannelId = JsonPrimitive("ard.de")))
            }
            "getVodCategories" -> listOf(XtreamVodCategoryDto("9", "Neu"))
            "getVodStreams" -> listOf(XtreamVodStreamDto(7, "Film $host", categoryId = "9"))
            "getVodInfo" -> XtreamVodInfoResponse(buildJsonObject { put("genre", JsonPrimitive(host)) })
            "getSeriesInfo" -> XtreamSeriesInfoResponse(episodes = mapOf("1" to listOf(XtreamEpisodeDto("55", containerExtension = "mkv"))))
            else -> error(name)
        }
    }

    @Test
    fun sameNumbersStayApart() = runBlocking {
        repository.bind(listOf(a, b))
        assertEquals(emptyList<String>(), repository.syncLiveCatalog().getOrThrow())
        assertEquals(setOf(101, inB(101)), channels.keys)
        assertEquals(listOf("1", "@3:1"), repository.observeCategories().first().map { it.categoryId })
        assertEquals(listOf("ard.de", "@3:ard.de"), listOf(101, inB(101)).map { channels[it]?.epgChannelId })
        assertEquals("http://a.tv:80/live/max/pa/101.ts", repository.buildStreamUrl(101))
        assertEquals("http://b.tv/live/eva/pb/101.ts", repository.buildStreamUrl(inB(101)))
        assertNull("Platz ohne Anbieter", repository.buildStreamUrl(ProviderIds.id(5, 101)!!))
    }

    @Test
    fun orderFollowsTheProviders() = runBlocking {
        repository.bind(listOf(b, a))
        repository.syncLiveCatalog()
        assertEquals(listOf("@3:1", "1"), repository.observeCategories().first().map { it.categoryId })
        assertEquals(mapOf(3 to "b.tv", 0 to "a.tv"), repository.observeProviderLabels().first())
        repository.bind(listOf(a))
        assertTrue("mit einem Anbieter wie immer", repository.observeProviderLabels().first().isEmpty())
        assertNull(repository.providerLabel(0))
    }

    @Test
    fun oneFailureLeavesTheOthersAlone() = runBlocking {
        repository.bind(listOf(a, b))
        repository.syncLiveCatalog()
        down += "b.tv"
        assertEquals(listOf("b.tv: Zeitüberschreitung"), repository.syncLiveCatalog().getOrThrow())
        assertEquals("alte Senderliste bleibt", setOf(101, inB(101)), channels.keys)
        assertEquals(listOf("b.tv: Zeitüberschreitung"), repository.syncVodCatalog().getOrThrow())
        assertEquals(setOf(7), films.keys)

        down += "a.tv"
        assertEquals("a.tv: Zeitüberschreitung\nb.tv: Zeitüberschreitung", repository.syncLiveCatalog().exceptionOrNull()?.message)
        repository.bind(listOf(a))
        assertEquals("Zeitüberschreitung", repository.syncLiveCatalog().exceptionOrNull()?.message)
        repository.bind(emptyList())
        assertTrue(repository.syncLiveCatalog().isFailure)
    }

    @Test
    fun freshCatalogsAreNotLoadedAgain() = runBlocking {
        repository.bind(listOf(a))
        repository.syncVodCatalog()
        repository.syncLiveCatalog()
        calls.clear()
        // Der zweite Anbieter kommt dazu: nur seine Kataloge fehlen noch.
        repository.bind(listOf(a, b))
        repository.syncVodCatalog()
        repository.syncLiveCatalogIfStale(60_000)
        assertTrue(calls.toString(), calls.isNotEmpty() && calls.all { it.startsWith("b.tv ") })
        assertEquals(setOf(7, inB(7)), films.keys)
    }

    @Test
    fun removalDuringLoadingWins() = runBlocking {
        repository.bind(listOf(a, b))
        whileLoading = { host ->
            if (host == "b.tv") runBlocking { repository.forget(3) { channels.keys.removeAll { ProviderIds.slotOf(it) == 3 } } }
        }
        repository.syncLiveCatalog()
        assertEquals("nichts kommt zurück", setOf(101), channels.keys)
        assertEquals(listOf(a), repository.providers.value)
        assertNull(repository.buildStreamUrl(inB(101)))
    }

    @Test
    fun detailsComeFromTheRightProvider() = runBlocking {
        repository.bind(listOf(a, b))
        assertEquals("a.tv", repository.fetchVodDetail(7)?.genre)
        assertEquals("b.tv", repository.fetchVodDetail(inB(7))?.genre)
        assertEquals(listOf("a.tv getVodInfo 7", "b.tv getVodInfo 7"), calls)
        assertEquals("http://b.tv/movie/eva/pb/7.mkv", repository.buildVodStreamUrl(inB(7), "mkv"))

        val episode = repository.fetchSeriesDetail(inB(8))!!.episodesBySeason.getValue(1).single()
        assertEquals("b.tv getSeriesInfo 8", calls.last())
        assertEquals("@3:55", episode.episodeId)
        assertEquals("http://b.tv/series/eva/pb/55.mkv", repository.buildEpisodeStreamUrl(episode.episodeId, "mkv"))
    }

    @Test
    fun accountsAndServerTimesAreKeptApart() = runBlocking {
        listOf(a, b).forEach { assertTrue(repository.login(it.credentials) is XtreamLoginResult.Success) }
        repository.bind(listOf(a, b))
        val noon = 1_766_318_400_000L // 21.12.2025 12:00 UTC
        val end = noon + 90 * 60_000
        assertEquals("http://a.tv:80/timeshift/max/pa/90/2025-12-21:13-00/101.ts", repository.buildTimeshiftUrl(101, noon, end))
        assertEquals("http://b.tv/timeshift/eva/pb/90/2025-12-21:07-00/101.ts", repository.buildTimeshiftUrl(inB(101), noon, end))
        assertEquals(mapOf(0 to 1, 3 to 2), repository.refreshAccountInfo().mapValues { it.value.maxConnections })
        down += "a.tv"
        assertEquals(setOf(3), repository.refreshAccountInfo().keys)
        assertEquals("letzter Stand bleibt", setOf(0, 3), repository.accountInfo.keys)
    }

    @Test
    fun playlistNextToXtream() = runBlocking {
        val list = TvProvider(5, XtreamCredentials("http://listen.example/tv.m3u", "", "", playlistUrl = "http://listen.example/tv.m3u"))
        repository.bind(listOf(a))
        repository.syncLiveCatalog()
        repository.adoptPlaylist(5, M3uPlaylist(listOf(M3uEntry("ARD HD", "http://x.example/1", "Deutschland", null, "ard.de")), epgUrl = null))
        repository.bind(listOf(a, list))
        val channel = channels.values.single { ProviderIds.slotOf(it.streamId) == 5 }
        assertEquals("@5:Deutschland", channel.categoryId)
        assertEquals("@5:ard.de", channel.epgChannelId)
        assertEquals("http://x.example/1", repository.buildStreamUrl(channel.streamId))
        assertEquals("http://a.tv:80/live/max/pa/101.ts", repository.buildStreamUrl(101))
        assertNull("eine Liste hat keine Filme", repository.fetchVodDetail(ProviderIds.id(5, 7)!!))
        assertEquals("Filme nur vom Xtream-Anbieter", emptyList<String>(), repository.syncVodCatalog().getOrThrow())
        assertEquals(setOf(7), films.keys)
    }

    @Test
    fun changedAccessKeepsTheNumbers() = runBlocking {
        repository.bind(listOf(a, b))
        repository.bind(listOf(a, b.copy(credentials = b.credentials.copy(password = "neu"))))
        assertEquals("http://b.tv/live/eva/neu/101.ts", repository.buildStreamUrl(inB(101)))
        assertEquals("http://a.tv:80/live/max/pa/101.ts", repository.buildStreamUrl(101))
    }

    private companion object {
        /** Schnittstelle nachstellen: [answer] bekommt Name und Werte jedes Aufrufs. */
        inline fun <reified T : Any> fake(noinline answer: (name: String, args: List<Any?>) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
                val values = args.orEmpty().filterNot { it is Continuation<*> }
                answer(method.name, values).let { if (method.name == "replaceCatalog") Unit else it }
            } as T

        @Suppress("UNCHECKED_CAST")
        fun <T> List<Any?>.list(index: Int): List<T> = this[index] as List<T>
    }
}
