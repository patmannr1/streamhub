package tv.streamhub.feature.common

import androidx.compose.runtime.compositionLocalOf
import tv.streamhub.core.security.ConfiguredSources

/**
 * Welche Quellen eingerichtet sind - Kopfzeile, Startseite und Einstellungen blenden danach aus,
 * was ohne die Quelle leer bliebe (ohne IPTV-Anbieter: Live TV, Filme, Serien, Sport).
 * Voreinstellung "alles da", solange der gespeicherte Stand noch lädt - sonst blitzte bei jedem
 * Start eine Kopfzeile ohne Live TV auf.
 */
val LocalSources = compositionLocalOf { ConfiguredSources(iptv = true, mediaServer = true) }
