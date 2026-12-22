package tv.streamhub.core.player

import android.content.Context
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.repository.WatchTarget
import tv.streamhub.core.repository.liveStreamId
import tv.streamhub.core.repository.timeshiftStreamId

/**
 * Zuletzt gemessene Bildrate je Sender bzw. Film. Damit kann der Fernseher schon VOR dem ersten Bild
 * umschalten, statt ~6 s nach dem Start mitten im Programm (kurz schwarz, Ton weg - bei Dolby-Filmen
 * sogar ein Neuaufbau des Players, siehe onAudioOutputLost).
 *
 * Pro Gerät (SharedPreferences): die Messung hängt am Stream, nicht am Nutzer - kein Geräteabgleich.
 */
class FrameRateMemory(context: Context) {
    private val prefs = context.getSharedPreferences("frame_rates", Context.MODE_PRIVATE)

    fun get(target: WatchTarget): Float? = prefs.getFloat(keyOf(target), 0f).takeIf { it > 0f }

    fun put(target: WatchTarget, fps: Float) {
        val key = keyOf(target)
        if (prefs.getFloat(key, 0f) != fps) prefs.edit().putFloat(key, fps).apply()
    }

    /** Der Anbieter auf [slot] ist entfernt - seine Nummern bekommt vielleicht einmal ein anderer. */
    fun forget(slot: Int) {
        val keys = prefs.all.keys.filter { ProviderIds.slotOfKey(it) == slot }
        prefs.edit().apply { keys.forEach(::remove) }.apply()
    }

    /** Zeitversetzt und aus dem Archiv kommt dasselbe Bild wie live - dieselbe Messung. */
    private fun keyOf(target: WatchTarget): String =
        (target.liveStreamId() ?: target.timeshiftStreamId())?.let { "live_$it" }
            ?: target.contentKey.takeIf { it.startsWith("archive_") }?.split('_')?.getOrNull(1)?.let { "live_$it" }
            ?: target.contentKey
}
