package tv.streamhub.core.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingAppsTest {

    private fun app(pkg: String, label: String = pkg) = InstalledApp(pkg, label, "$pkg.Main")

    private fun names(vararg apps: InstalledApp, choice: StreamingAppChoice = StreamingAppChoice()) =
        StreamingApps.shown(apps.toList(), choice).map { it.name }

    @Test
    fun knownServicesAppearInCatalogOrder() {
        assertEquals(
            listOf("Netflix", "Prime Video", "Disney+", "Paramount+", "ZDF"),
            names(
                app("com.zdf.android.mediathek"), app("com.cbs.ca"), app("com.example.game", "Ein Spiel"),
                app("com.disney.disneyplus"), app("com.amazon.firebat"), app("com.netflix.ninja"),
            ),
        )
    }

    @Test
    fun unknownPackageIsRecognizedByItsLabel() {
        assertEquals(listOf("Paramount+"), names(app("com.unbekannt.fernseher", "Paramount+")))
        assertEquals(listOf("ZDF"), names(app("com.unbekannt.zdf", "ZDF-Mediathek")))
        // "Disney" ohne Plus und Allerweltsnamen zählen nicht.
        assertEquals(emptyList<String>(), names(app("a.b", "Disney"), app("c.d", "Player"), app("e.f", "NOW")))
    }

    @Test
    fun oneTilePerService() {
        val arranged = StreamingApps.arrange(
            listOf(app("com.netflix.mediaclient", "Netflix"), app("com.netflix.ninja", "Netflix"), app("x.y", "Netflix")),
        )
        assertEquals(listOf("com.netflix.ninja"), arranged.filter { it.known }.map { it.packageName })
        assertEquals(3, arranged.size)
    }

    @Test
    fun youTubeAndSmartTubeAreSeparate() {
        assertEquals(
            listOf("YouTube", "SmartTube"),
            names(app("org.smarttube.beta", "SmartTube beta"), app("com.amazon.firetv.youtube", "YouTube")),
        )
    }

    @Test
    fun hideKnownAndAddOther() {
        val choice = StreamingAppChoice().with("com.netflix.ninja", false).with("com.plexapp.android", true)
        val apps = arrayOf(app("com.netflix.ninja"), app("com.dazn"), app("com.plexapp.android", "Plex"), app("a.b", "Anderes"))
        assertEquals(listOf("DAZN", "Plex"), names(*apps, choice = choice))
        assertEquals(choice, StreamingAppChoice.parse(choice.serialize()))
    }

    @Test
    fun laterInstalledServiceAppearsDespiteStoredChoice() {
        val stored = StreamingAppChoice.parse("-com.netflix.ninja")
        assertEquals(listOf("Disney+"), names(app("com.netflix.ninja"), app("com.disney.disneyplus"), choice = stored))
    }

    @Test
    fun brokenChoiceIsHarmless() {
        listOf(null, "", ",", "-", " , -,").forEach { assertTrue(StreamingAppChoice.parse(it).overrides.isEmpty()) }
        assertFalse(StreamingAppChoice.parse(" -a.b ").overrides.getValue("a.b"))
    }
}
