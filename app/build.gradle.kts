import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Release-Schlüssel der öffentlichen Ausgabe: keystore.properties im Projektordner (nicht im Git),
// siehe README "Öffentliche Ausgabe". Fehlt die Datei, wird mit dem Debug-Schlüssel signiert - zum
// Ausprobieren gut, zum Weitergeben nicht.
val releaseKeystore = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
}

// Werte, die nur die eigene Installation betreffen (Paketname, alter Heimserver), stehen in
// local.properties - nicht im Git. Ohne sie baut "privat" eine eigenständige Testausgabe.
val localProps = rootProject.file("local.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
} ?: Properties()

android {
    namespace = "tv.streamhub"
    compileSdk = 35

    defaultConfig {
        applicationId = "tv.streamhub.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 55
        versionName = "0.9.27"

        // Damit stellt sich die App bei Wikipedia und TVmaze vor (siehe NetworkModule).
        buildConfigField(
            "String",
            "PROJECT_URL",
            "\"https://github.com/" + providers.gradleProperty("streamhub.githubRepo").getOrElse("") + "\"",
        )

        // Nur die beiden Prozessorarten der eigenen Geräte: Shield (arm64-v8a) und Fire TV Stick 4K
        // (Fire OS 6 läuft 32-bittig, armeabi-v7a). Die x86-Kopien der FFmpeg-Bibliothek wären
        // nur Ballast in der App-Datei, die im Redis liegt.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore.getProperty("storeFile"))
                storePassword = releaseKeystore.getProperty("storePassword")
                keyAlias = releaseKeystore.getProperty("keyAlias")
                keyPassword = releaseKeystore.getProperty("keyPassword")
            }
        }
    }

    // Zwei Ausgaben aus demselben Code:
    //  - privat: die eigene Installation - Paketname (local.properties
    //    streamhub.privateApplicationId), Debug-Schlüssel und Updates über den Redis auf dem
    //    Heimserver bleiben wie bisher (sonst müsste man neu installieren und verlöre Zugangsdaten,
    //    Verlauf und Favoriten).
    //  - oeffentlich: zum Weitergeben - eigener Paketname (gradle.properties
    //    streamhub.publicApplicationId), eigener Release-Schlüssel, Updates über GitHub-Releases
    //    (streamhub.githubRepo, leer = keine Update-Prüfung), kein voreingestellter Heimserver.
    flavorDimensions += "ausgabe"
    productFlavors {
        create("privat") {
            dimension = "ausgabe"
            applicationId = localProps.getProperty("streamhub.privateApplicationId") ?: "tv.streamhub.app.privat"
            buildConfigField(
                "String",
                "LEGACY_HOME_SERVER",
                "\"" + localProps.getProperty("streamhub.legacyHomeServer", "") + "\"",
            )
            buildConfigField("String", "UPDATE_GITHUB_REPO", "\"\"")
            signingConfig = signingConfigs.getByName("debug")
        }
        create("oeffentlich") {
            dimension = "ausgabe"
            applicationId = providers.gradleProperty("streamhub.publicApplicationId").getOrElse("tv.streamhub.app")
            buildConfigField("String", "LEGACY_HOME_SERVER", "\"\"")
            buildConfigField(
                "String",
                "UPDATE_GITHUB_REPO",
                "\"" + providers.gradleProperty("streamhub.githubRepo").getOrElse("") + "\"",
            )
            signingConfig = if (releaseKeystore != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    buildTypes {
        release {
            // R8 bleibt vorerst aus: Room, kotlinx.serialization und Media3 brauchen dafür
            // geprüfte Regeln, und der Hauptgewinn kommt ohnehin vom fehlenden Debug-Flag.
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Schlüssel je Ausgabe, siehe productFlavors: privat bleibt beim Debug-Schlüssel - nur so
            // lässt sich der Release-Build über die vorhandene Installation legen.
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.tv.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    // Ton-Decoder als Rückfallebene (DTS, TrueHD, E-AC3 …), wenn weder der HDMI-Ausgang das Format
    // annimmt noch das Gerät selbst einen Decoder dafür hat. Siehe StreamHubRenderersFactory.
    implementation(libs.jellyfin.media3.ffmpeg.decoder)

    // Filme direkt von einer Windows-/NAS-Freigabe (SMB 2/3), siehe core/share.
    implementation(libs.smbj)
    // QR-Code für "Mit dem Handy einrichten" und den Fehlerbericht.
    implementation(libs.zxing.core)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.retrofit.core)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp.core)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
