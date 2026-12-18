package tv.streamhub.core.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Bild einer App: ihr Fernseher-Banner (16:9) oder ihr Symbol; null = sie bringt keins mit. */
class AppArt(val image: ImageBitmap?, val isBanner: Boolean)

/** Woher die Leiste ihre Bilder nimmt. */
interface AppArtSource {
    fun cached(app: InstalledApp): AppArt?
    suspend fun load(app: InstalledApp): AppArt
}

/**
 * Die startbaren Apps dieses Geräts samt ihren eigenen Bildern - StreamHub bringt keine fremden
 * Logos mit. Sichtbar sind sie ab Android 11 nur dank der beiden `<intent>`-Einträge unter
 * `<queries>` im Manifest.
 */
class InstalledApps(context: Context, private val scope: CoroutineScope) : AppArtSource {

    private val context = context.applicationContext
    private val packages = this.context.packageManager
    private val _apps = MutableStateFlow<List<InstalledApp>?>(null)
    private val art = ConcurrentHashMap<InstalledApp, AppArt>()

    /** null = noch nicht gelesen. */
    val apps: StateFlow<List<InstalledApp>?> = _apps

    /** Neu einlesen - bei jeder Rückkehr in die App, so wirkt eine Installation ohne Neustart. */
    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val found = runCatching { read() }.getOrNull()
            // Fehlschlag: den letzten Stand behalten; gab es keinen, ist es eine leere Liste.
            _apps.value = found ?: _apps.value.orEmpty()
            if (found != null) art.keys.retainAll(found.toSet())
        }
    }

    private fun read(): List<InstalledApp> {
        val before = _apps.value.orEmpty().associateBy { it.packageName }
        fun entries(category: String, leanback: Boolean, skip: Set<String>) = query(category).mapNotNull { info ->
            val activity = info.activityInfo?.takeIf { it.packageName != context.packageName && it.packageName !in skip }
                ?: return@mapNotNull null
            val stamp = activity.applicationInfo?.sourceDir.orEmpty()
            // Der Name steckt in den Ressourcen der fremden App - nur lesen, wenn sie neu ist.
            before[activity.packageName]?.takeIf { it.stamp == stamp && it.activityName == activity.name && it.leanback == leanback }
                ?: InstalledApp(activity.packageName, info.loadLabel(packages).toString(), activity.name, leanback, stamp)
        }
        val tv = entries(Intent.CATEGORY_LEANBACK_LAUNCHER, true, emptySet())
        return (tv + entries(Intent.CATEGORY_LAUNCHER, false, tv.map { it.packageName }.toSet()))
            .distinctBy { it.packageName }
    }

    @Suppress("DEPRECATION")
    private fun query(category: String): List<ResolveInfo> =
        packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)

    override fun cached(app: InstalledApp): AppArt? = art[app]

    override suspend fun load(app: InstalledApp): AppArt = art[app] ?: withContext(Dispatchers.IO) {
        (runCatching { loadArt(app) }.getOrNull() ?: AppArt(null, isBanner = false)).also { art[app] = it }
    }

    private fun loadArt(app: InstalledApp): AppArt? {
        val activity = ComponentName(app.packageName, app.activityName)
        val banner = runCatching { packages.getActivityBanner(activity) }.getOrNull()
            ?: runCatching { packages.getApplicationBanner(app.packageName) }.getOrNull()
        // Manche Apps tragen als Banner ihr quadratisches Symbol ein - das gestreckt sähe schief aus.
        if (banner != null && banner.ratio() in BANNER_RATIOS) {
            return AppArt(banner.toBitmap(BANNER_WIDTH, (BANNER_WIDTH / banner.ratio()).toInt()).asImageBitmap(), isBanner = true)
        }
        val icon = runCatching { packages.getActivityIcon(activity) }.getOrNull() ?: banner ?: return null
        return AppArt(icon.toBitmap(ICON_SIZE, ICON_SIZE).asImageBitmap(), isBanner = false)
    }

    private fun Drawable.ratio(): Float =
        if (intrinsicWidth > 0 && intrinsicHeight > 0) intrinsicWidth.toFloat() / intrinsicHeight else 1f

    /** false = die App ließ sich nicht starten (etwa gerade deinstalliert). */
    fun open(app: InstalledApp): Boolean {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(if (app.leanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.packageName, app.activityName))
            // Wie vom Startbildschirm des Geräts: eine laufende App kommt dort nach vorn, wo sie war.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    private companion object {
        const val BANNER_WIDTH = 320
        const val ICON_SIZE = 96
        val BANNER_RATIOS = 1.4f..2.4f
    }
}
