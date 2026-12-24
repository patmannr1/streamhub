package tv.streamhub.core.provider

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import tv.streamhub.core.database.AppDatabase
import tv.streamhub.core.database.ListPrefEntity
import tv.streamhub.core.diagnostics.EventLog
import tv.streamhub.core.epg.EpgImporter
import tv.streamhub.core.livetv.BrokenVariants
import tv.streamhub.core.livetv.FavoriteOrder
import tv.streamhub.core.player.FrameRateMemory
import tv.streamhub.core.repository.SeriesUpdates
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.security.CredentialsStore
import tv.streamhub.core.sync.SyncRepository

/** Einen Fernsehanbieter wieder von diesem Gerät nehmen. */
class ProviderManager(
    private val context: Context,
    private val database: AppDatabase,
    private val credentialsStore: CredentialsStore,
    private val repository: XtreamRepository,
    private val syncRepository: SyncRepository,
    private val seriesUpdates: SeriesUpdates,
    private val epgImporter: EpgImporter,
) {
    /**
     * Zugang, Sender, Filme, Serien, Favoriten, Verlauf und Programm des Anbieters auf [slot] löschen -
     * alles, denn den Platz bekommt vielleicht einmal ein anderer Anbieter, bei dem dieselbe Nummer
     * etwas anderes ist.
     *
     * Nur auf diesem Gerät: in der gemeinsamen Ablage bleibt alles stehen (keine Grabsteine). Andere
     * Geräte behalten den Anbieter, und wer ihn hier neu einrichtet, bekommt seine Favoriten zurück.
     */
    suspend fun remove(slot: Int) = withContext(NonCancellable + Dispatchers.IO) {
        syncRepository.paused {
            repository.forget(slot) {
                credentialsStore.removeProvider(slot)
                database.withTransaction { deleteEntries(slot) }
                seriesUpdates.forget(slot)
                epgImporter.forget(slot)
                FrameRateMemory(context).forget(slot)
                BrokenVariants(context).forget(slot)
            }
        }
        EventLog.log("anbieter", "Anbieter auf Platz $slot entfernt")
    }

    private suspend fun deleteEntries(slot: Int) {
        val live = database.liveTvDao()
        val sync = database.syncDao()
        val range = ProviderIds.range(slot)
        fun belongs(key: String) = ProviderIds.slotOfKey(key) == slot

        // Programm vor den Sendern: die Kennungen stehen nur dort.
        database.epgDao().deleteImportedBefore(slot, Long.MAX_VALUE)
        live.replaceCatalog(slot, emptyList(), emptyList())
        database.vodDao().replaceCatalog(slot, emptyList(), emptyList())
        database.seriesDao().replaceCatalog(slot, emptyList(), emptyList())

        live.favoriteEntries().filter { it.streamId in range }.forEach { live.removeFavorite(it.streamId) }
        live.variantPrefs().filter { ProviderIds.slotOf(it.groupKey) == slot }.forEach { live.removeVariantPref(it.groupKey) }
        database.reminderDao().deleteOf(range.first, range.last)
        database.mediaFavoriteDao().all().filter { belongs(it.key) }.forEach { database.mediaFavoriteDao().delete(it.key) }
        database.watchHistoryDao().all().filter { belongs(it.contentKey) }.forEach { database.watchHistoryDao().delete(it.contentKey) }

        val listPrefs = database.listPrefDao()
        for (pref in listPrefs.all()) {
            if (belongs(pref.key)) {
                listPrefs.delete(pref.key)
            } else if (pref.key == ListPrefEntity.FAVORITE_ORDER_KEY) {
                // Ohne neuen Zeitstempel: auf den anderen Geräten gilt die Reihenfolge weiter.
                val rest = FavoriteOrder.translate(pref.label) { entry -> entry.takeUnless { it.toIntOrNull()?.let { id -> id in range } == true } }
                if (rest != pref.label) listPrefs.upsert(pref.copy(label = rest))
            }
        }
        sync.allTombstones().filter { stone ->
            // Lieblingssender stehen dort nur mit ihrer Nummer, alles andere mit vollem Schlüssel.
            stone.key.toIntOrNull()?.let { it in range } ?: belongs(stone.key)
        }.forEach { sync.removeTombstone(it.kind, it.key) }
    }
}
