package tv.streamhub.core.provider

import tv.streamhub.core.security.XtreamCredentials
import java.security.MessageDigest

/** Ein eingerichteter Fernsehanbieter (Xtream-Zugang oder M3U-Liste) und sein Platz, siehe [ProviderIds]. */
data class TvProvider(
    val slot: Int,
    val credentials: XtreamCredentials,
    /** Vom Nutzer vergebener Name; null = der Server-Name steht dafür. */
    val name: String? = null,
) {
    val accountKey: String get() = accountKey(credentials)

    companion object {
        /**
         * Kennung eines Kontos, aus der sich weder Adresse noch Benutzer ablesen lassen. Auf jedem Gerät
         * gleich - daran erkennen sich die Geräte, auch wenn der Anbieter dort auf einem anderen Platz liegt.
         */
        fun accountKey(credentials: XtreamCredentials): String {
            val account = "${credentials.serverUrl}|${credentials.username}"
            return MessageDigest.getInstance("SHA-1").digest(account.toByteArray())
                .take(6).joinToString("") { "%02x".format(it) }
        }

        /** "http://line.beispiel.tv:8080/get.php?…" → "line.beispiel.tv" - ohne Zugangsdaten, die in M3U-Adressen stecken. */
        fun hostOf(address: String): String {
            val host = address.trim().substringAfter("://").substringBefore('/').substringBefore('?')
                .substringAfterLast('@').substringBefore(':').lowercase()
            return host.removePrefix("www.").ifEmpty { "Fernsehanbieter" }
        }

        /** Anzeigename je Platz. Heißen zwei gleich (zwei Konten beim selben Anbieter), werden sie durchgezählt. */
        fun labels(providers: List<TvProvider>): Map<Int, String> {
            val plain = providers.map { it.slot to (it.name?.trim()?.takeIf(String::isNotEmpty) ?: hostOf(it.credentials.serverUrl)) }
            val seen = HashMap<String, Int>()
            return plain.associate { (slot, label) ->
                val number = seen.merge(label.lowercase(), 1, Int::plus) ?: 1
                slot to if (number == 1) label else "$label ($number)"
            }
        }

        /**
         * Platz für einen neuen Anbieter: der erste, wenn er frei ist - sonst einer, der sich aus dem Konto
         * ergibt. So liegt derselbe Anbieter auf allen Geräten möglichst auf demselben Platz. null = alle belegt.
         */
        fun slotFor(credentials: XtreamCredentials, taken: Set<Int>): Int? {
            if (ProviderIds.FIRST_SLOT !in taken) return ProviderIds.FIRST_SLOT
            val count = ProviderIds.LAST_SLOT
            val start = accountKey(credentials).take(4).toInt(16) % count
            return (0 until count).map { (start + it) % count + 1 }.firstOrNull { it !in taken }
        }

        /** Dasselbe Konto? Bei einer M3U-Liste zählt die Adresse, sonst Server und Benutzer - nicht das Passwort. */
        fun sameAccount(a: XtreamCredentials, b: XtreamCredentials): Boolean =
            a.isPlaylist == b.isPlaylist && a.username == b.username &&
                a.serverUrl.trim().trimEnd('/').equals(b.serverUrl.trim().trimEnd('/'), ignoreCase = true)
    }
}
