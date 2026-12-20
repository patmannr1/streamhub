package tv.streamhub.feature.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.streamhub.core.phone.PhoneRequest

class SetupPhonePagesTest {
    private val submitted = mutableListOf<Pair<SetupSource, Map<String, String>>>()
    private val pages = SetupPhonePages { source, fields -> submitted += source to fields }

    private fun get(path: String = "") = pages.respond(PhoneRequest("GET", path), "/k")
    private fun post(path: String, vararg fields: Pair<String, String>) = pages.respond(PhoneRequest("POST", path, fields.toMap()), "/k")

    @Test fun offersEverySourceAndFollowsTheTv() {
        val choice = get().body
        SetupSource.entries.forEach { source ->
            assertTrue(source.form.title in choice)
            val path = Regex("""href="/k/([a-z-]+)"><b>${Regex.escape(source.form.title)}""").find(choice)!!.groupValues[1]
            assertTrue(source.form.fields.all { "name=\"${it.name}\"" in get(path).body })
        }
        pages.preselected = SetupSource.MEDIA_SERVER
        assertTrue("name=\"benutzer\"" in get().body)
        assertTrue("vom Formular zurück zur Auswahl", "M3U-Wiedergabeliste" in get("auswahl").body)
        assertEquals(404, get("unsinn").status)
    }

    @Test fun failedLoginKeepsTheInputButNotThePassword() {
        val answer = post("iptv", "adresse" to "http://a\"b", "benutzer" to "max", "passwort" to "geheim")
        assertEquals("/k/ergebnis", answer.headers["Location"])
        assertEquals(SetupSource.IPTV, submitted.single().first)
        pages.onResult(SetupUiState.Loading)
        assertTrue("http-equiv=\"refresh\"" in get("ergebnis").body)
        assertTrue(pages.awaitingResult)

        pages.onResult(SetupUiState.Error("Passwort <falsch>"))
        val form = get("ergebnis").body
        assertTrue("Passwort &lt;falsch&gt;" in form && "value=\"http://a&quot;b\"" in form && "value=\"max\"" in form)
        assertFalse("geheim" in form)
        assertFalse(pages.awaitingResult)
    }

    @Test fun ignoresASecondTapWhileChecking() {
        post("iptv", "benutzer" to "a")
        post("iptv", "benutzer" to "b")
        assertEquals(1, submitted.size)
    }

    @Test fun showsSuccessUntilTheNextVisit() {
        post("playlist", "adresse" to "http://a/liste.m3u")
        pages.onResult(SetupUiState.Success(SetupSource.PLAYLIST))
        pages.onResult(SetupUiState.Idle)
        assertTrue("Geschafft" in get("ergebnis").body && "Geschafft" in get().body)
        assertTrue(pages.awaitingResult)
        pages.onOpen()
        assertTrue("Was möchtest du einrichten" in get().body)
        assertFalse("http://a/liste.m3u" in get("playlist").body)
    }

    @Test fun resultsFromTheTvItselfDoNotConcernThePhone() {
        pages.onResult(SetupUiState.Error("am Fernseher vertippt"))
        assertFalse("vertippt" in get("ergebnis").body)
    }
}
