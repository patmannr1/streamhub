package tv.streamhub.feature.report

import java.net.URLEncoder
import tv.streamhub.core.phone.PhoneHtml
import tv.streamhub.core.phone.PhonePages
import tv.streamhub.core.phone.PhoneRequest
import tv.streamhub.core.phone.PhoneResponse

/**
 * Der Fehlerbericht zum Ansehen, Ergänzen und Weitergeben am Handy. Abgeschickt wird hier nichts - das
 * macht nur, wer den Text selbst irgendwo einfügt. [githubRepo] leer = kein Verweis auf GitHub.
 */
class ReportPhonePages(private val report: String, private val version: String, private val githubRepo: String) : PhonePages {

    override fun respond(request: PhoneRequest, base: String): PhoneResponse = when (request.path) {
        "" -> PhoneResponse.page(page(base))
        FILE -> PhoneResponse(
            status = 200,
            body = report,
            contentType = "text/plain; charset=utf-8",
            headers = mapOf("Content-Disposition" to "attachment; filename=\"$FILE\""),
        )
        else -> PhoneResponse.notFound()
    }

    private fun page(base: String): String = PhoneHtml.page(
        title = "Problem melden",
        body = buildString {
            append("<p>Beschreibe oben im Text kurz, was passiert ist. Verschickt wird nichts von allein: Kopiere den Text und ")
            append(if (githubRepo.isBlank()) "gib ihn weiter.</p>" else "füge ihn auf GitHub ein oder gib ihn dem, der dir StreamHub empfohlen hat.</p>")
            append("""<textarea id="t" spellcheck="false">${PhoneHtml.escape(report)}</textarea><p></p>""")
            append("""<button class="knopf gold" id="k" type="button" onclick="kopieren()">Text kopieren</button>""")
            if (githubRepo.isNotBlank()) {
                val title = URLEncoder.encode("Problem mit StreamHub $version", "UTF-8")
                append("""<a class="knopf" target="_blank" rel="noopener noreferrer" href="https://github.com/${PhoneHtml.escape(githubRepo)}/issues/new?title=$title">Auf GitHub melden</a>""")
            }
            append("""<a class="knopf" href="$base/$FILE" download="$FILE">Als Datei speichern</a>""")
            append("<p>Zugangsdaten, Adressen und Titel sind aus dem Bericht entfernt. Lies ihn trotzdem kurz durch")
            append(if (githubRepo.isBlank()) ".</p>" else " – Meldungen auf GitHub kann jeder lesen, und man braucht dort ein Konto.</p>")
            append("<script>$COPY</script>")
        },
    )

    private companion object {
        const val FILE = "streamhub-bericht.txt"

        /** navigator.clipboard gibt es nur über https - im Heimnetz geht nur der alte Weg über die Auswahl. */
        const val COPY = "function kopieren(){var t=document.getElementById('t'),ok=false;t.focus();t.select();" +
            "t.setSelectionRange(0,t.value.length);try{ok=document.execCommand('copy')}catch(e){}" +
            "document.getElementById('k').textContent=ok?'Kopiert ✓':'Bitte den markierten Text selbst kopieren'}"
    }
}
