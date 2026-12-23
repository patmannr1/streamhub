package tv.streamhub.core.repository

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.database.SeriesEntity
import tv.streamhub.core.description.ExternalPlots
import tv.streamhub.core.provider.ProviderIds
import java.lang.reflect.Proxy

/** "Neue Folgen" gelten je Serie: 100 ist "Serien", 200 dieselbe in "Serien - UHD", mit eigenen Folgennummern. */
class SeriesUpdatesTest {

    private val prefs = MemoryPrefs()
    private val updates = SeriesUpdates(prefs, unusedRepository())
    private val both = listOf(100, 200)

    /** Folgen 1 bis [count] der ersten Staffel; die Nummern beginnen mit [prefix]. */
    private fun season(prefix: String, count: Int) =
        SeriesDetail(mapOf(1 to (1..count).map { SeriesEpisodeInfo("$prefix$it", "Folge $it", 1, it, "mkv") }))

    @Test
    fun newEpisodesOfASingleSeries() {
        updates.remember(1, season("a", 3), listOf(1), 1)
        assertEquals(emptyMap<Int, Int>(), updates.newCounts.value)
        updates.remember(1, season("a", 5), listOf(1), 2)
        assertEquals(mapOf(1 to 2), updates.newCounts.value)
        assertEquals(mapOf(1 to (1 to 4)), updates.firstNew.value)
        assertEquals("a4", updates.firstNewEpisode(1, season("a", 5))?.episodeId)
        assertEquals(setOf("a4", "a5"), updates.openSeries(1, season("a", 5), listOf(1)))
        assertEquals(emptyMap<Int, Int>(), updates.newCounts.value)
        assertEquals(mapOf(1 to 5), updates.episodeCounts.value)
        assertEquals(emptySet<String>(), updates.openSeries(1, season("a", 5), listOf(1)))
    }

    @Test
    fun theHintShowsOnEveryVersion() {
        updates.remember(100, season("h", 3), both, 1)
        updates.remember(100, season("h", 4), both, 2)
        assertEquals(mapOf(100 to 1, 200 to 1), updates.newCounts.value)
        assertEquals(mapOf(100 to 4, 200 to 4), updates.episodeCounts.value)
        // Auch die nie geöffnete UHD-Fassung weiß, welche Folge neu ist - unter ihrer eigenen Nummer.
        assertEquals("u4", updates.firstNewEpisode(200, season("u", 4))?.episodeId)
        updates.dismiss(200)
        assertEquals(emptyMap<Int, Int>(), updates.newCounts.value)
        assertNull(updates.firstNewEpisode(200, season("u", 4)))
    }

    @Test
    fun openingOneVersionSettlesTheOther() {
        updates.remember(100, season("h", 3), both, 1)
        updates.remember(100, season("h", 4), both, 2)
        assertEquals(setOf("u4"), updates.openSeries(200, season("u", 4), both))
        assertEquals(emptyMap<Int, Int>(), updates.newCounts.value)
        assertEquals(emptySet<String>(), updates.openSeries(100, season("h", 4), both))
        // UHD war voraus: was man dort schon gesehen hat, meldet die andere Fassung später nicht als neu.
        updates.openSeries(200, season("u", 6), both)
        updates.remember(100, season("h", 6), both, 3)
        assertEquals(emptyMap<Int, Int>(), updates.newCounts.value)
        updates.remember(100, season("h", 7), both, 4)
        assertEquals(mapOf(100 to 1, 200 to 1), updates.newCounts.value)
    }

    @Test
    fun theHintStaysIfTheOpenedVersionLacksTheEpisode() {
        updates.remember(100, season("h", 3), both, 1)
        updates.remember(100, season("h", 4), both, 2)
        assertEquals(emptySet<String>(), updates.openSeries(200, season("u", 3), both))
        assertEquals(1, updates.newCounts.value[100])
        assertEquals(setOf("h4"), updates.openSeries(100, season("h", 4), both))
    }

    @Test
    fun dataOfEarlierVersionsKeepsWorking() {
        // So lag es bis 0.9.27 im Speicher: nur Nummern, weder Staffel und Folge noch Fassungen.
        prefs.edit().putStringSet("seen_100", setOf("h1", "h2")).putStringSet("known_100", setOf("h1", "h2", "h3")).putString("firstnew_100", "1|3").apply()
        val updated = SeriesUpdates(prefs, unusedRepository())
        assertEquals(mapOf(100 to 1), updated.newCounts.value)
        assertEquals("h3", updated.firstNewEpisode(100, season("h", 3))?.episodeId)
        updated.remember(100, season("h", 3), both, 5)
        assertEquals(mapOf(100 to 1, 200 to 1), updated.newCounts.value)
        assertEquals(setOf("u3"), updated.openSeries(200, season("u", 3), both))
        assertEquals(emptyMap<Int, Int>(), updated.newCounts.value)
    }

    @Test
    fun episodesWithoutNumbersGoById() {
        fun loose(vararg ids: String) = SeriesDetail(mapOf(0 to ids.map { SeriesEpisodeInfo(it, it, 0, 0, "mkv") }))
        updates.openSeries(1, loose("a", "b"), listOf(1))
        updates.remember(1, loose("a", "b", "c"), listOf(1), 1)
        assertEquals(mapOf(1 to 1), updates.newCounts.value)
        assertEquals(setOf("c"), updates.openSeries(1, loose("a", "b", "c"), listOf(1)))
    }

    @Test
    fun rememberedVersionAndForgottenProvider() {
        fun series(id: Int) = SeriesEntity(id, "Beispielserie (2022)", "1", null, null, null)
        val versions = both.map(::series)
        assertNull(updates.chosenVersion(versions))
        updates.chooseVersion(200)
        assertEquals(200, updates.chosenVersion(versions)?.seriesId)
        assertNull(updates.chosenVersion(listOf(series(100))))
        updates.openSeries(200, season("u", 3), both)
        assertTrue(updates.knowsEpisode(200, "u2"))
        val other = ProviderIds.id(2, 7)!!
        updates.openSeries(other, season("x", 2), listOf(other))
        updates.forget(ProviderIds.FIRST_SLOT)
        assertEquals(mapOf(other to 2), updates.episodeCounts.value)
        assertNull(updates.chosenVersion(versions))
    }

    private fun unusedRepository(): XtreamRepository = XtreamRepository(
        none(), none(), none(), none(), none(), none(), { error("kein Netz") }, ExternalPlots(none(), none(), none(), { false }),
    )

    private inline fun <reified T> none(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error(method.name) } as T
}

/** SharedPreferences im Speicher; [apply] wirkt sofort, wie auf dem Gerät. */
private class MemoryPrefs : SharedPreferences {
    private val values = HashMap<String, Any>()

    override fun getAll(): Map<String, *> = HashMap(values)
    override fun contains(key: String) = key in values
    override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?) = values[key] as Set<String>? ?: defValues
    override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

    override fun edit() = object : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private fun put(key: String, value: Any?) = apply { changes[key] = value }
        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, value: Set<String>?) = put(key, value?.toSet())
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = put(key, null)
        override fun clear() = apply { values.keys.forEach { changes[it] = null } }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() = changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
    }
}
