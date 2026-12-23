package tv.streamhub.core.diagnostics

import android.os.Build

/**
 * Behält den Speicher der App im Blick. Ein Fire TV Stick gibt ihr höchstens 192 MB; ist das voll, beendet Android sie.
 * Bis Android 7 liegen darin auch alle geladenen Bilder, danach außerhalb.
 *
 * Vor größeren Arbeiten schafft [makeRoom] Platz: Die Bilder liegen ohnehin auch auf der Platte. Der Absturzbericht nennt
 * den Speicherstand und die letzte dieser Arbeiten ([describe]) - beim vollen Speicher gibt es sonst keinen Hinweis,
 * weil Android dann nicht einmal mehr die Fehlerstelle festhalten kann.
 */
object MemoryGuard {
    /** Bilder zählen auf den Speicher der App. */
    val imagesOnHeap: Boolean = Build.VERSION.SDK_INT < 26

    private const val TIGHT_PERCENT = 35
    private const val LOG_EVERY_MS = 10 * 60_000L

    private var dropImages: (() -> Unit)? = null
    @Volatile private var lastWork: String? = null
    @Volatile private var lastWorkAt = 0L
    @Volatile private var loggedAt = 0L

    fun init(dropImages: () -> Unit) {
        this.dropImages = dropImages
    }

    /** Gleich kommt etwas, das viel Speicher braucht. Ist wenig frei, gehen vorher die Bilder hinaus. */
    fun makeRoom(work: String) {
        if (dropImages == null) return
        lastWork = work
        lastWorkAt = now()
        if (!isTight(usage(), TIGHT_PERCENT)) return
        val before = usage()
        releaseImages()
        if (now() - loggedAt < LOG_EVERY_MS && loggedAt > 0) return
        loggedAt = now()
        EventLog.log("speicher", "Wenig frei vor „$work“: ${before.text} - Bilder aus dem Speicher genommen")
    }

    fun releaseImages() {
        runCatching { dropImages?.invoke() }
    }

    /** Android meldet, dass dem ganzen Gerät der Speicher ausgeht. */
    fun onSystemLow(level: Int) {
        if (now() - loggedAt < LOG_EVERY_MS && loggedAt > 0) return
        loggedAt = now()
        EventLog.log("speicher", "Dem Gerät geht der Speicher aus (Stufe $level). ${describe()}")
    }

    /** "132 von 192 MB belegt, zuletzt „Filmkatalog“ vor 12 s". */
    fun describe(): String = usage().text +
        (lastWork?.let { ", zuletzt „$it“ vor ${(now() - lastWorkAt) / 1000} s" } ?: "")

    private fun usage(): MemoryUsage = Runtime.getRuntime().let { MemoryUsage(it.totalMemory() - it.freeMemory(), it.maxMemory()) }

    private fun now(): Long = System.nanoTime() / 1_000_000
}

internal class MemoryUsage(val used: Long, val max: Long) {
    val text: String get() = "${used / MB} von ${max / MB} MB belegt"

    companion object {
        const val MB = 1024L * 1024
    }
}

/** Weniger als [percent] Prozent frei? */
internal fun isTight(usage: MemoryUsage, percent: Int): Boolean = usage.max - usage.used < usage.max * percent / 100

/**
 * Wie viel ein Film vorgeladen werden darf. Der Player nähme von sich aus bis zu 144 MB - bei Filmen mit hoher Datenrate
 * füllt er das auch, und neben allem anderen passt es nicht in 192 MB.
 */
internal fun movieBufferBytes(maxMemory: Long, imagesOnHeap: Boolean): Int =
    (maxMemory * (if (imagesOnHeap) 35 else 50) / 100)
        .coerceIn(MOVIE_BUFFER_MIN_MB * MemoryUsage.MB, MOVIE_BUFFER_MAX_MB * MemoryUsage.MB)
        .toInt()

private const val MOVIE_BUFFER_MIN_MB = 32
private const val MOVIE_BUFFER_MAX_MB = 144
