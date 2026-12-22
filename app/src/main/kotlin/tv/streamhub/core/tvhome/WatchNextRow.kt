package tv.streamhub.core.tvhome

import android.annotation.TargetApi
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.tv.TvContract
import android.media.tv.TvContract.WatchNextPrograms
import android.net.Uri
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.streamhub.core.database.WatchHistoryEntity
import tv.streamhub.core.diagnostics.EventLog
import tv.streamhub.core.remote.RemoteCommand

/**
 * "Weiterschauen" auf dem Startbildschirm des Fernsehers (Android TV: die Zeile mit angefangenen
 * Titeln aller Apps). Ein Klick dort öffnet StreamHub und spielt an der alten Stelle weiter - über
 * denselben Weg wie ein Sprachbefehl ([RemoteCommand.Resume]).
 *
 * Nur ab Android 8. Fire TV nicht: dessen Startseite liest diese Zeile nicht, Amazon verlangt Titel
 * aus dem eigenen Katalog.
 */
class WatchNextRow(
    private val context: Context,
    history: Flow<List<WatchHistoryEntity>>,
    enabled: Flow<Boolean>,
) {
    private val items: Flow<List<WatchNextItem>> =
        combine(history.map(WatchNextRules::select), enabled.distinctUntilChanged()) { items, on -> if (on) items else emptyList() }
    private val lock = Mutex()

    /**
     * Läuft, solange die App läuft. Hier zählt nur, welche Titel in der Zeile stehen - ihr Stand
     * ändert sich beim Schauen alle paar Sekunden und wird erst beim Verlassen nachgetragen ([refresh]).
     */
    suspend fun keepUpdated() {
        if (!isSupported(context)) return
        items.distinctUntilChanged { old, new -> old.map { it.key to it.nextUp } == new.map { it.key to it.nextUp } }
            .collectLatest {
                delay(SETTLE_MS)
                refresh()
            }
    }

    suspend fun refresh() {
        if (!isSupported(context)) return
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    publish(items.first())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Je nach Hersteller darf die App hier nicht schreiben - StreamHub läuft auch ohne.
                    EventLog.log("tv-startseite", "nicht aktualisiert: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
                }
            }
        }
    }

    private class Row(val id: Long, val key: String?, val visible: Boolean, val watchedAt: Long)

    @TargetApi(Build.VERSION_CODES.O)
    private suspend fun publish(wanted: List<WatchNextItem>) {
        val resolver = context.contentResolver
        val rows = rows()
        val keys = wanted.mapTo(HashSet()) { it.key }
        rows.filter { it.key !in keys }.forEach { resolver.delete(TvContract.buildWatchNextProgramUri(it.id), null, null) }
        val byKey = rows.associateBy { it.key }
        val posters = mutableSetOf<String>()
        for (item in wanted) {
            val name = posterName(item)
            posters += name
            val row = byKey[item.key]
            // Unverändert. Das gilt auch für einen Titel, den man am Fernseher aus der Zeile genommen
            // hat: der bleibt weg, bis man ihn wirklich weiterschaut.
            if (row != null && row.watchedAt >= item.watchedAt) continue
            val landscape = savePoster(item, name) ?: continue
            val values = valuesOf(item, name, landscape)
            if (row != null && row.visible) {
                resolver.update(TvContract.buildWatchNextProgramUri(row.id), values, null, null)
            } else {
                // Sichtbar machen darf eine App nicht - deshalb neu anlegen.
                if (row != null) resolver.delete(TvContract.buildWatchNextProgramUri(row.id), null, null)
                resolver.insert(WatchNextPrograms.CONTENT_URI, values)
            }
        }
        WatchNextPosters.folder(context).listFiles()?.filter { it.name !in posters }?.forEach { it.delete() }
    }

    /** Die eigenen Einträge - fremde zeigt das System einer App nicht. */
    @TargetApi(Build.VERSION_CODES.O)
    private fun rows(): List<Row> = buildList {
        val columns = arrayOf(
            WatchNextPrograms._ID,
            WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            WatchNextPrograms.COLUMN_BROWSABLE,
            WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
        )
        context.contentResolver.query(WatchNextPrograms.CONTENT_URI, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                add(Row(cursor.getLong(0), cursor.getString(1), visible = cursor.getInt(2) != 0, watchedAt = cursor.getLong(3)))
            }
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private fun valuesOf(item: WatchNextItem, posterName: String, landscape: Boolean) = ContentValues().apply {
        put(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, item.key)
        put(
            WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
            if (item.nextUp) WatchNextPrograms.WATCH_NEXT_TYPE_NEXT else WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
        )
        put(WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, item.watchedAt)
        put(WatchNextPrograms.COLUMN_TITLE, item.title)
        put(WatchNextPrograms.COLUMN_TYPE, if (item.episode == null) WatchNextPrograms.TYPE_MOVIE else WatchNextPrograms.TYPE_TV_EPISODE)
        item.episode?.let {
            put(WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, it.season.toString())
            put(WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, it.number.toString())
            put(WatchNextPrograms.COLUMN_EPISODE_TITLE, it.title)
        }
        // Ausdrücklich 0 bei der nächsten Folge: beim Aktualisieren bliebe sonst der alte Stand stehen.
        put(WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, item.positionMs.toInt())
        put(WatchNextPrograms.COLUMN_DURATION_MILLIS, item.durationMs.toInt())
        put(WatchNextPrograms.COLUMN_POSTER_ART_URI, WatchNextPosters.uri(context, posterName).toString())
        put(
            WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            if (landscape) WatchNextPrograms.ASPECT_RATIO_16_9 else WatchNextPrograms.ASPECT_RATIO_2_3,
        )
        put(WatchNextPrograms.COLUMN_INTENT_URI, resumeIntent(item.key).toUri(Intent.URI_INTENT_SCHEME))
    }

    private fun resumeIntent(key: String) = Intent(
        Intent.ACTION_VIEW,
        Uri.Builder().scheme(RemoteCommand.SCHEME).authority(RemoteCommand.HOST)
            .appendQueryParameter("aktion", "fortsetzen")
            .appendQueryParameter("eintrag", key)
            .build(),
    ).setPackage(context.packageName)

    private fun posterName(item: WatchNextItem): String =
        MessageDigest.getInstance("SHA-256").digest((item.key + "\n" + item.images.joinToString("\n")).toByteArray())
            .joinToString("") { "%02x".format(it) } + ".jpg"

    /**
     * Bild ablegen, falls es noch fehlt. true = Querformat, null = keins zu bekommen. Der
     * Startbildschirm bekommt nie die Adresse des Servers: darin steht beim Medienserver der
     * Zugangsschlüssel, und über http lädt er ohnehin nichts.
     */
    private suspend fun savePoster(item: WatchNextItem, name: String): Boolean? {
        val file = File(WatchNextPosters.folder(context), name)
        if (file.exists()) WatchNextPosters.isLandscape(file)?.let { return it }
        for (url in item.images) {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(POSTER_PX)
                .allowHardware(false)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
            val result = withTimeoutOrNull(POSTER_TIMEOUT_MS) { context.imageLoader.execute(request) } as? SuccessResult ?: continue
            val bitmap = result.drawable.toBitmap()
            // Erst fertig schreiben, dann umbenennen - ein halbes Bild bliebe sonst für immer stehen.
            val part = File(file.path + ".neu")
            part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (part.renameTo(file)) return bitmap.width > bitmap.height
        }
        return null
    }

    companion object {
        private const val SETTLE_MS = 3_000L
        private const val POSTER_PX = 720
        private const val POSTER_TIMEOUT_MS = 10_000L

        fun isSupported(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val packages = context.packageManager
            return packages.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
                !packages.hasSystemFeature("amazon.hardware.fire_tv") &&
                packages.resolveContentProvider(TvContract.AUTHORITY, 0) != null
        }
    }
}
