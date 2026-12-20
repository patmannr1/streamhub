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

    private val installed = listOf(
        app("com.netflix.ninja"), app("com.amazon.firebat"), app("com.disney.disneyplus"), app("com.dazn"), app("a.b", "Anderes"),
    )

    /** Verschiebt [pkg] schrittweise und gibt die Leiste danach zurück. */
    private fun moved(pkg: String, vararg steps: Int, start: StreamingAppChoice = StreamingAppChoice()): StreamingAppChoice =
        steps.fold(start) { choice, delta -> StreamingApps.move(installed, choice, pkg, delta) }

    private fun row(choice: StreamingAppChoice, apps: List<InstalledApp> = installed) = StreamingApps.shown(apps, choice).map { it.name }

    @Test
    fun appMovesStepByStepAndStopsAtTheEnds() {
        assertEquals(listOf("Netflix", "Disney+", "Prime Video", "DAZN"), row(moved("com.amazon.firebat", 1)))
        assertEquals(listOf("DAZN", "Netflix", "Prime Video", "Disney+"), row(moved("com.dazn", -1, -1, -1, -1, -1)))
        assertEquals(listOf("Prime Video", "Disney+", "DAZN", "Netflix"), row(moved("com.netflix.ninja", 1, 1, 1, 1)))
        assertEquals(listOf("Netflix", "Prime Video", "Disney+", "DAZN"), row(moved("com.dazn", -1, 1)))
        // Am Rand oder unbekannt: nichts zu speichern.
        assertEquals(StreamingAppChoice(), moved("com.netflix.ninja", -1))
        assertEquals(StreamingAppChoice(), moved("nicht.da", 1))
    }

    @Test
    fun orderSurvivesStorage() {
        val choice = moved("com.dazn", -1, -1, start = StreamingAppChoice().with("a.b", true))
        val stored = StreamingAppChoice.parse(choice.serialize(), choice.serializeOrder())
        assertEquals(choice, stored)
        assertEquals(listOf("Netflix", "DAZN", "Prime Video", "Disney+", "Anderes"), row(stored))
        // Ein- und Ausblenden rührt die Reihenfolge nicht an, Zurücksetzen nicht die Auswahl.
        assertEquals(choice.order, stored.with("com.dazn", false).order)
        assertEquals(listOf("Netflix", "Prime Video", "Disney+", "DAZN", "Anderes"), row(stored.copy(order = emptyList())))
    }

    @Test
    fun hiddenAppsAreSkippedAndKeepTheirPlace() {
        val hidden = StreamingAppChoice().with("com.amazon.firebat", false)
        // Ein Druck nach rechts geht an der ausgeblendeten App vorbei zur nächsten sichtbaren.
        val choice = moved("com.netflix.ninja", 1, start = hidden)
        assertEquals(listOf("Disney+", "Netflix", "DAZN"), row(choice))
        assertEquals(listOf("Prime Video", "Disney+", "Netflix", "DAZN"), row(choice.with("com.amazon.firebat", true)))
    }

    @Test
    fun laterInstalledServiceLinesUpBehindOwnOrder() {
        val choice = moved("com.dazn", -1, -1, -1)
        assertEquals(
            listOf("DAZN", "Netflix", "Prime Video", "Disney+", "Paramount+", "ZDF"),
            row(choice, installed + app("com.zdf.android.mediathek") + app("com.cbs.ca")),
        )
        // Deinstalliertes in der gespeicherten Reihenfolge stört nicht.
        assertEquals(listOf("DAZN", "Disney+"), row(choice, listOf(app("com.disney.disneyplus"), app("com.dazn"))))
    }

    @Test
    fun brokenChoiceIsHarmless() {
        listOf(null, "", ",", " , ,").forEach { assertTrue(StreamingAppChoice.parse(null, it).order.isEmpty()) }
        assertEquals(listOf("a", "b"), StreamingAppChoice.parse(null, "a, b,a").order)
        listOf(null, "", ",", "-", " , -,").forEach { assertTrue(StreamingAppChoice.parse(it).overrides.isEmpty()) }
        assertFalse(StreamingAppChoice.parse(" -a.b ").overrides.getValue("a.b"))
    }
}
