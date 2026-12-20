package tv.streamhub.core.network

import android.util.Log
import tv.streamhub.BuildConfig
import tv.streamhub.core.description.TvMazeApi
import tv.streamhub.core.description.WikipediaApi
import tv.streamhub.core.sport.OpenLigaDbApi
import kotlinx.serialization.json.Json
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

object NetworkModule {

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val okHttpClient: OkHttpClient by lazy {
        // OkHttps Default (5 gleichzeitige Verbindungen pro Host) bremst das EPG-Grid aus,
        // wenn Live-TV und Guide zeitgleich Anfragen an denselben Xtream-Server schicken.
        val dispatcher = Dispatcher().apply { maxRequestsPerHost = 12 }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(
                // BASIC loggt die volle URL - bei Xtream stehen Benutzername und Passwort als
                // Query-Parameter darin, bei Emby der api_key. Das hat in logcat nichts verloren,
                // auch nicht im Debug-Build (jede App mit READ_LOGS bzw. adb sieht es).
                HttpLoggingInterceptor { message -> Log.i("OkHttp", redactSecrets(message)) }
                    .apply {
                        level = HttpLoggingInterceptor.Level.BASIC
                        redactHeader("X-Emby-Token")
                        redactHeader("X-Emby-Authorization")
                    },
            )
            .build()
    }

    private val secretQueryParams = Regex("""(?i)([?&](?:password|username|api_key|apikey)=)[^&\s]*""")

    private fun redactSecrets(message: String): String =
        secretQueryParams.replace(message) { "${it.groupValues[1]}***" }

    /** Für Fehlermeldungen, die eine Adresse enthalten könnten - Zugangsdaten unkenntlich. */
    fun redact(message: String): String = redactSecrets(message)

    /** Gemeinsamer Client (Verbindungen, Protokollierung) für Aufrufe außerhalb von Retrofit. */
    val httpClient: OkHttpClient get() = okHttpClient

    fun createXtreamApi(baseUrl: String): XtreamApiService {
        val normalizedBaseUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        return Retrofit.Builder()
            .baseUrl(normalizedBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(XtreamApiService::class.java)
    }

    /**
     * Wikipedia und TVmaze für fehlende Beschreibungen (siehe core/description), beide ohne Konto.
     * Wikipedia verlangt, dass sich ein Programm mit Namen und Kontakt vorstellt - sonst sind nur
     * zehn Anfragen je Minute erlaubt. Als Kontakt dient die Projektseite.
     */
    private val descriptionClient: OkHttpClient by lazy {
        val userAgent = "StreamHub/${BuildConfig.VERSION_NAME} (${BuildConfig.PROJECT_URL}) okhttp/${OkHttp.VERSION}"
        okHttpClient.newBuilder()
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build()) }
            .build()
    }

    fun createWikipediaApi(): WikipediaApi = descriptionApi("https://de.wikipedia.org/").create(WikipediaApi::class.java)

    fun createTvMazeApi(): TvMazeApi = descriptionApi("https://api.tvmaze.com/").create(TvMazeApi::class.java)

    private fun descriptionApi(baseUrl: String): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(descriptionClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    /** Spielpläne für die Sport-Übersicht (siehe core/sport/OpenLigaDb). */
    fun createOpenLigaDbApi(): OpenLigaDbApi =
        Retrofit.Builder()
            .baseUrl("https://api.openligadb.de/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(OpenLigaDbApi::class.java)

    /** [jellyfin]: Anfragen über [JellyfinCompat] auf die Jellyfin-Wege umschreiben. */
    fun createEmbyApi(baseUrl: String, jellyfin: Boolean = false, clientAuth: String = ""): EmbyApiService {
        val normalizedBaseUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val client = if (jellyfin) {
            okHttpClient.newBuilder().addInterceptor(JellyfinCompat(normalizedBaseUrl.toHttpUrl(), clientAuth)).build()
        } else {
            okHttpClient
        }
        return Retrofit.Builder()
            .baseUrl(normalizedBaseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(EmbyApiService::class.java)
    }
}
