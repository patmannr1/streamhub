package tv.streamhub.core.network

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Jellyfin spricht fast dieselbe Schnittstelle wie Emby (es ist daraus hervorgegangen), hat aber
 * mit 12.0 die alten Emby-Wege abgeschafft: keine Adressen unter `/emby/…` mehr und keine Anmeldung
 * per `X-Emby-Token`/`X-Emby-Authorization`. Diese Weiche schreibt die Emby-Anfragen um, statt die
 * ganze Schnittstelle doppelt zu pflegen:
 *
 * - `<basis>/emby/Users/…` → `<basis>/Users/…`
 * - `X-Emby-Authorization` / `X-Emby-Token` → `Authorization: MediaBrowser …, Token="…"`
 *
 * Beides nehmen auch ältere Jellyfin-Versionen (10.x) an.
 */
class JellyfinCompat(baseUrl: HttpUrl, private val clientAuth: String) : Interceptor {

    /** Wie viele Pfadteile die Basisadresse selbst hat (Jellyfin hinter `/jellyfin/` o. ä.). */
    private val basePathSize = baseUrl.pathSegments.count { it.isNotEmpty() }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        val segments = url.pathSegments
        val rewritten = if (segments.getOrNull(basePathSize).equals("emby", ignoreCase = true)) {
            url.newBuilder().removePathSegment(basePathSize).build()
        } else {
            url
        }
        val builder = request.newBuilder().url(rewritten)
        val token = request.header(EMBY_TOKEN)
        val auth = request.header(EMBY_AUTH)
        if (token != null || auth != null) {
            builder.removeHeader(EMBY_TOKEN).removeHeader(EMBY_AUTH)
            val client = auth ?: clientAuth
            builder.header("Authorization", if (token != null) "$client, Token=\"$token\"" else client)
        }
        return chain.proceed(builder.build())
    }

    private companion object {
        const val EMBY_TOKEN = "X-Emby-Token"
        const val EMBY_AUTH = "X-Emby-Authorization"
    }
}
