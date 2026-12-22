package tv.streamhub.core.backup

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tv.streamhub.core.database.AppDatabase
import tv.streamhub.core.database.ChannelVariantPrefEntity
import tv.streamhub.core.database.SyncTombstoneEntity
import tv.streamhub.core.diagnostics.EventLog
import tv.streamhub.core.provider.ProviderIds
import tv.streamhub.core.provider.TvProvider
import tv.streamhub.core.repository.EmbyLoginResult
import tv.streamhub.core.repository.EmbyRepository
import tv.streamhub.core.repository.XtreamLoginResult
import tv.streamhub.core.repository.XtreamRepository
import tv.streamhub.core.security.CredentialsStore
import tv.streamhub.core.security.EmbyCredentials
import tv.streamhub.core.settings.AppSettingsStore
import tv.streamhub.core.sync.SyncSettingsStore

/** Ergebnis des Einspielens, fertig formuliert für Fernseher und Handy. */
data class RestoreResult(
    /** Andere Anbieter als vorher: Senderliste, Filme und Serien müssen neu geladen werden. */
    val providerChanged: Boolean,
    /** Mindestens eine Quelle ist eingerichtet - sonst geht es mit der Einrichtung weiter. */
    val ready: Boolean,
    val summary: String,
    val warnings: List<String>,
)

/**
 * Einstellungen, Favoriten, Verlauf und Zugänge in eine Datei sichern und auf diesem oder einem
 * anderen Gerät wieder einspielen. Braucht keinen Server - die Datei liegt auf dem Handy.
 */
class BackupManager(
    private val database: AppDatabase,
    private val credentialsStore: CredentialsStore,
    private val appSettingsStore: AppSettingsStore,
    private val syncSettingsStore: SyncSettingsStore,
    private val repository: XtreamRepository,
    private val embyRepository: EmbyRepository,
    private val version: String,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Verschlüsselte Sicherung als Text - Inhalt der Datei. */
    suspend fun create(password: String): String = withContext(Dispatchers.Default) {
        BackupCrypto.seal(json.encodeToString(collect()), password)
    }

    private suspend fun collect(): BackupData {
        val providers = credentialsStore.providers.first()
        val first = providers.firstOrNull { it.slot == ProviderIds.FIRST_SLOT }
        val token = embyRepository.currentToken
        val secrets = secretsByKey(providers, token)
        return BackupData(
            createdAt = System.currentTimeMillis(),
            version = version,
            provider = first?.credentials,
            providerName = first?.name,
            moreProviders = providers.filter { it != first }.map { BackupProvider(it.slot, it.name, it.credentials) },
            mediaServer = credentialsStore.embyCredentials.first(),
            mediaServerToken = token,
            share = credentialsStore.shareCredentials.first(),
            homeServer = syncSettingsStore.settings.first().address,
            settings = appSettingsStore.export(),
            favorites = database.liveTvDao().favoriteEntries().sortedBy { it.addedAt }.map { it.streamId },
            variants = database.liveTvDao().variantPrefs().associate { it.groupKey to it.streamId },
            listPrefs = database.listPrefDao().all().map { BackupListPref(it.key, it.hidden, it.pinned, it.label) },
            mediaFavorites = database.mediaFavoriteDao().all().sortedBy { it.addedAt }.map {
                BackupMediaFavorite(it.key, it.kind, it.refId, it.title, it.imageUrl?.let(secrets(it.key)::hide), it.embyType)
            },
            history = database.watchHistoryDao().all().map {
                val hidden = secrets(it.contentKey)
                BackupHistory(
                    key = it.contentKey,
                    type = it.sourceType,
                    title = it.title,
                    position = it.positionMs,
                    duration = it.durationMs,
                    updatedAt = it.updatedAt,
                    url = hidden.hide(it.resumeStreamUrl),
                    image = it.imageUrl?.let(hidden::hide),
                    backdrop = it.backdropUrl?.let(hidden::hide),
                    subtitle = it.subtitle,
                )
            },
        )
    }

    /** Zu einem Schlüssel aus Merkliste oder Verlauf die Zugangsdaten, die in seinen Adressen stecken können. */
    private fun secretsByKey(providers: List<TvProvider>, token: String?): (String) -> UrlSecrets {
        val bySlot = providers.associate { it.slot to UrlSecrets(it.credentials.username.ifEmpty { null }, it.credentials.password.ifEmpty { null }, token) }
        val others = UrlSecrets(null, null, token)
        return { key -> ProviderIds.slotOfKey(key)?.let(bySlot::get) ?: others }
    }

    /**
     * Sicherung lesen und übernehmen. [takeAccess]: auch die Zugänge - Medienserver und Freigabe ersetzen
     * die hiesigen, Fernsehanbieter kommen zu ihnen dazu.
     * @throws BackupException falsches Passwort, falsche oder beschädigte Datei - dann ist hier nichts verändert
     */
    suspend fun restore(text: String, password: String, takeAccess: Boolean): RestoreResult = withContext(Dispatchers.Default) {
        val data = try {
            json.decodeFromString<BackupData>(BackupCrypto.open(text, password))
        } catch (e: IllegalArgumentException) {
            throw BackupException("Diese Sicherung lässt sich nicht lesen.")
        }
        // Ab hier zu Ende bringen, auch wenn am Fernseher jemand Zurück drückt - halb eingespielt hilft niemandem.
        withContext(NonCancellable) { takeOver(data, takeAccess) }
    }

    private suspend fun takeOver(data: BackupData, takeAccess: Boolean): RestoreResult {
        val warnings = mutableListOf<String>()
        val savedProviders = data.providers()
        val providersBefore = credentialsStore.providers.first()
        val providers = if (takeAccess) chooseProviders(savedProviders, providersBefore, warnings) else providersBefore
        val mediaServerBefore = credentialsStore.embyCredentials.first()
        val mediaServer = if (takeAccess) chooseMediaServer(data.mediaServer, mediaServerBefore, warnings) else mediaServerBefore
        val shareBefore = credentialsStore.shareCredentials.first()
        val share = if (takeAccess) data.share ?: shareBefore else shareBefore

        val slots = BackupSlots.match(savedProviders, providers)
        val scope = BackupScope.of(data, mediaServer, share)
        val secrets = secretsByKey(providers.ifEmpty { savedProviders }, embyRepository.currentToken ?: data.mediaServerToken)
        val counts = merge(BackupSlots.move(data, slots), scope, secrets)
        appSettingsStore.import(data.settings)

        if (takeAccess) {
            val homeServer = syncSettingsStore.settings.first()
            if (data.homeServer.isNotBlank() && !homeServer.hasServer) syncSettingsStore.setAddress(data.homeServer)
            // Die Zugänge zuletzt: mit ihnen verlässt die App von selbst die Einrichtung.
            if (share != null && share != shareBefore) credentialsStore.saveShareCredentials(share)
            if (mediaServer != null && mediaServer != mediaServerBefore) credentialsStore.saveEmbyCredentials(mediaServer)
            if (providers != providersBefore) {
                credentialsStore.saveProviders(providers)
                repository.bind(credentialsStore.providers.first())
            }
        }

        val labels = TvProvider.labels(savedProviders)
        savedProviders.filter { it.slot !in slots }.forEach {
            warnings += "Lieblingssender und Verlauf von „${labels[it.slot]}“ wurden ausgelassen: Dieser Anbieter ist hier nicht eingerichtet."
        }
        if (!scope.mediaServer) warnings += "Favoriten und Verlauf des Medienservers wurden ausgelassen: Hier ist ein anderer Server eingerichtet."
        EventLog.log("sicherung", "eingespielt (Version ${data.version}), ${warnings.size} Hinweise")
        return RestoreResult(
            providerChanged = providers != providersBefore,
            ready = providers.isNotEmpty() || mediaServer != null || share != null,
            summary = counts.describe(),
            warnings = warnings,
        )
    }

    /**
     * Welche Anbieter danach gelten: die hiesigen, dazu die gesicherten, die es hier noch nicht gibt. Ein
     * abgelehnter Zugang ersetzt nie einen, der hier läuft.
     */
    private suspend fun chooseProviders(saved: List<TvProvider>, here: List<TvProvider>, warnings: MutableList<String>): List<TvProvider> {
        val labels = TvProvider.labels(saved)
        var result = here
        for (provider in saved) {
            val label = if (saved.size > 1) "Fernsehanbieter „${labels[provider.slot]}“" else "Fernsehanbieter"
            val known = result.firstOrNull { TvProvider.sameAccount(it.credentials, provider.credentials) }
            if (known != null && known.credentials == provider.credentials) continue
            val taken = result.mapTo(HashSet()) { it.slot }
            // Möglichst der Platz von früher - auf einem frischen Gerät passt dann alles ohne Umrechnen.
            val slot = known?.slot ?: provider.slot.takeIf { it !in taken } ?: TvProvider.slotFor(provider.credentials, taken)
            if (slot == null) {
                warnings += "$label: Es sind schon ${taken.size} Anbieter eingerichtet, mehr gehen nicht."
                continue
            }
            val playlist = if (provider.credentials.isPlaylist) repository.checkPlaylist(provider.credentials) else null
            val problem = if (playlist != null) {
                playlist.exceptionOrNull()?.let { Problem(rejected = false, it.message) }
            } else {
                (repository.login(provider.credentials) as? XtreamLoginResult.Failure)?.let { Problem(it.rejected, it.message) }
            }
            val credentials = choose(label, provider.credentials, known?.credentials, problem, warnings) ?: continue
            playlist?.getOrNull()?.let { repository.adoptPlaylist(slot, it) }
            result = result.filterNot { it.slot == slot } + TvProvider(slot, credentials, known?.name ?: provider.name)
        }
        return result.sortedBy { provider -> here.indexOfFirst { it.slot == provider.slot }.takeIf { it >= 0 } ?: Int.MAX_VALUE }
    }

    private suspend fun chooseMediaServer(saved: EmbyCredentials?, here: EmbyCredentials?, warnings: MutableList<String>): EmbyCredentials? {
        if (saved == null || saved == here) return here
        val result = embyRepository.login(saved.serverUrl, saved.username, saved.password)
        val problem = (result as? EmbyLoginResult.Failure)?.let { Problem(it.rejected, it.message) }
        return choose("Medienserver", saved, here, problem, warnings)
    }

    private class Problem(val rejected: Boolean, val message: String?)

    private fun <T> choose(name: String, saved: T, here: T?, problem: Problem?, warnings: MutableList<String>): T? = when {
        problem == null -> saved
        here != null -> {
            warnings += "$name: Die Anmeldung mit dem gesicherten Zugang hat nicht geklappt, der hier eingerichtete bleibt. (${problem.message})"
            here
        }
        problem.rejected -> {
            warnings += "$name: Der gesicherte Zugang wurde abgelehnt. Bitte neu einrichten. (${problem.message})"
            null
        }
        // Nur gerade nicht erreichbar: übernehmen, sonst müsste man alles noch einmal eintippen.
        else -> {
            warnings += "$name: gerade nicht erreichbar, der Zugang ist aber gespeichert. (${problem.message})"
            saved
        }
    }

    private class Counts(val channels: Int, val titles: Int, val history: Int) {
        fun describe(): String {
            val parts = listOfNotNull(
                channels.takeIf { it > 0 }?.let { "$it Lieblingssender" },
                titles.takeIf { it > 0 }?.let { if (it == 1) "1 Favorit bei Filmen und Serien" else "$it Favoriten bei Filmen und Serien" },
                history.takeIf { it > 0 }?.let { if (it == 1) "1 Eintrag im Verlauf" else "$it Einträge im Verlauf" },
            )
            return if (parts.isEmpty()) {
                "Die Einstellungen sind übernommen. Favoriten und Verlauf waren hier schon auf diesem Stand."
            } else {
                "Die Einstellungen sind übernommen. Neu dazugekommen: ${parts.joinToString(", ")}."
            }
        }
    }

    /** [data] schon auf die hiesigen Plätze umgeschrieben ([BackupSlots.move]). */
    private suspend fun merge(data: BackupData, scope: BackupScope, secrets: (String) -> UrlSecrets): Counts = database.withTransaction {
        val now = System.currentTimeMillis()
        val live = database.liveTvDao()
        val sync = database.syncDao()

        val channels = BackupMerge.favorites(data.favorites, live.favoriteEntries().mapTo(HashSet()) { it.streamId }, now)
        channels.forEach {
            live.addFavorite(it)
            sync.removeTombstone(SyncTombstoneEntity.KIND_FAVORITE, it.streamId.toString())
        }
        val variants = live.variantPrefs().associate { it.groupKey to it.streamId }
        data.variants.filter { (key, streamId) -> variants[key] != streamId }
            .forEach { (key, streamId) -> live.setVariantPref(ChannelVariantPrefEntity(key, streamId, now)) }

        BackupMerge.listPrefs(data.listPrefs, database.listPrefDao().all().associateBy { it.key }, now)
            .forEach { database.listPrefDao().upsert(it) }

        val media = database.mediaFavoriteDao()
        val titles = BackupMerge.mediaFavorites(data.mediaFavorites.filter(scope::covers), media.all().mapTo(HashSet()) { it.key }, secrets, now)
        titles.forEach {
            media.upsert(it)
            sync.removeTombstone(SyncTombstoneEntity.KIND_MEDIA_FAVORITE, it.key)
        }

        val history = BackupMerge.history(
            saved = data.history.filter(scope::covers),
            here = database.watchHistoryDao().all().associateBy { it.contentKey },
            removed = sync.tombstones(SyncTombstoneEntity.KIND_HISTORY).associate { it.key to it.deletedAt },
            secrets = secrets,
        )
        history.forEach {
            database.watchHistoryDao().upsert(it)
            sync.removeTombstone(SyncTombstoneEntity.KIND_HISTORY, it.contentKey)
        }
        Counts(channels.size, titles.size, history.size)
    }
}
