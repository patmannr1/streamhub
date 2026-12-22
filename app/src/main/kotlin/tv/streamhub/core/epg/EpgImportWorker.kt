package tv.streamhub.core.epg

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import tv.streamhub.StreamHubApplication
import kotlinx.coroutines.flow.first
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Programmdaten im Hintergrund holen: nachts (sofern das Gerät dann wach ist, sonst beim nächsten
 * Aufwachen) und beim App-Start, wenn der letzte Import älter als einen Tag ist.
 *
 * Läuft im App-Prozess, aber nicht zwingend nach einem App-Start - deshalb holt sich der Worker
 * Zugangsdaten und Senderliste selbst.
 */
class EpgImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as StreamHubApplication
        val force = inputData.getBoolean(KEY_FORCE, false)
        val providers = app.credentialsStore.providers.first()
        // Eine M3U-Liste ohne Programmadresse zählt nicht mit: bei ihr gibt es nichts zu holen.
        if (providers.none { !it.credentials.isPlaylist || !it.credentials.epgUrl.isNullOrBlank() }) return Result.success()
        if (!force && !app.epgImporter.isStale(providers)) return Result.success()

        val repository = app.xtreamRepository
        if (!repository.isBound) repository.bind(providers)
        // Die EPG-Kennungen stehen in der Senderliste - nach dem Update auf diese Version fehlen sie,
        // bis die Liste einmal neu geladen wurde. Nachts gleich mit auffrischen.
        repository.syncLiveCatalogIfStale(CATALOG_MAX_AGE_MS)

        return app.epgImporter.import(providers, force).fold(
            onSuccess = {
                // Frisches Programm gleich für Hermes bereitlegen ("Was kommt heute Abend?").
                app.remoteControl.exportIfNeeded()
                Result.success()
            },
            onFailure = { if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure() },
        )
    }

    companion object {
        private const val KEY_FORCE = "force"
        // Neuer Name seit dem Wechsel des Kotlin-Pakets auf tv.streamhub: WorkManager
        // merkt sich den Klassennamen des Workers, der alte Plan fände die Klasse nicht mehr.
        private const val WORK_NIGHTLY = "epg-nightly-2"
        private const val WORK_NIGHTLY_OLD = "epg-nightly"
        private const val WORK_NOW = "epg-now"
        private const val MAX_RETRIES = 2
        private const val NIGHTLY_HOUR = 4
        private const val CATALOG_MAX_AGE_MS = 6 * 60 * 60 * 1000L

        /** Kurz warten: die ersten Sekunden nach dem Start gehören Startseite und Senderliste. */
        private const val START_DELAY_S = 45L

        private val networkConstraint = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /** Täglicher Lauf gegen [NIGHTLY_HOUR] Uhr; mehrfaches Aufrufen ändert nichts am Plan. */
        fun scheduleNightly(context: Context) {
            val request = PeriodicWorkRequestBuilder<EpgImportWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(millisUntilNextNight(), TimeUnit.MILLISECONDS)
                .setConstraints(networkConstraint)
                .build()
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NIGHTLY_OLD)
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NIGHTLY, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Beim App-Start: nur wenn der Vorrat veraltet ist (prüft der Worker selbst). */
        fun runSoonIfStale(context: Context) =
            enqueueNow(context, force = false, delaySeconds = START_DELAY_S, policy = ExistingWorkPolicy.KEEP)

        /** Anbieter hinzugekommen: sofort, aber nur für ihn - das frische Programm der anderen bleibt stehen. */
        fun runMissingNow(context: Context) =
            enqueueNow(context, force = false, delaySeconds = 0L, policy = ExistingWorkPolicy.REPLACE)

        /** Knopf in den Einstellungen. */
        fun runNow(context: Context) =
            enqueueNow(context, force = true, delaySeconds = 0L, policy = ExistingWorkPolicy.REPLACE)

        /**
         * Ein ausdrücklicher Auftrag ersetzt ([ExistingWorkPolicy.REPLACE]) einen wartenden
         * automatischen; läuft schon ein Import, wartet der neue im Importer, bis der alte aufhört.
         */
        private fun enqueueNow(context: Context, force: Boolean, delaySeconds: Long, policy: ExistingWorkPolicy) {
            val request = OneTimeWorkRequestBuilder<EpgImportWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setConstraints(networkConstraint)
                .setInputData(workDataOf(KEY_FORCE to force))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NOW, policy, request)
        }

        private fun millisUntilNextNight(): Long {
            val now = Calendar.getInstance()
            val next = (now.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, NIGHTLY_HOUR)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
            }
            return next.timeInMillis - now.timeInMillis
        }
    }
}
