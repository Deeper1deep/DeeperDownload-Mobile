plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

// versionCode / versionName come from the CI (-PversionCode=… -PversionName=…).
// Defaults are used for local and debug builds only.
val appVersionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
val appVersionName = (project.findProperty("versionName") as String?) ?: "0.1.0"

// Signing material is read from the environment only. Nothing secret lives in the repo.
val ksPath: String? = System.getenv("KEYSTORE_PATH")
val ksPassword: String? = System.getenv("KEYSTORE_PASSWORD")
val ksAlias: String? = System.getenv("KEY_ALIAS")
val ksKeyPassword: String? = System.getenv("KEY_PASSWORD")
val hasSigning = !ksPath.isNullOrBlank() && !ksPassword.isNullOrBlank() &&
    !ksAlias.isNullOrBlank() && !ksKeyPassword.isNullOrBlank()

android {
    namespace = "com.deeper.download"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.deeper.download"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        // Only the languages the app is translated into; library locales are dropped.
        resourceConfigurations += listOf("ar", "en", "fr", "es", "de", "pt", "tr", "ru")
        // The torrent library ships native code. Only arm64-v8a (current phones) is bundled (torrent library and ffmpeg):
        // older 32-bit phones (armeabi-v7a) and x86_64 (emulators) are not supported
        // by builds from this branch.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    lint {
        disable += "UnsafeOptInUsageError"
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = file(ksPath!!)
                storePassword = ksPassword
                keyAlias = ksAlias
                keyPassword = ksKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipe Extractor needs core library desugaring below minSdk 33.
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    testOptions {
        unitTests.isReturnDefaultValues = false
    }
}

// yt-dlp (finds the video and its qualities on video pages) runs in Python 3.11 inside the app.
// The packages and their exact versions are listed below.
chaquopy {
    defaultConfig {
        version = "3.11"
        pip {
            // Every package is pinned (these are the versions shipped in 1.5.1) so a build never
            // changes by itself. To update: see docs/DEPENDENCIES.md.
            install("yt-dlp==2026.12.6")
            install("certifi==2026.11.20")
            install("charset-normalizer==3.5.3")
            install("idna==3.21")
            install("requests==2.34.2")
            install("urllib3==2.8.0")
            install("websockets==17.4")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Compatibility APIs for the device's WebView (profiles, renderer monitoring, navigation).
    // This is a client library: it does NOT contain or update the Chromium engine, which the device provides.
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.browser:browser:1.8.0")
    // Restarts unfinished downloads after the system kills the process (best effort).
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // YouTube extraction: NewPipe Extractor v0.27.1 (GPL-3.0, same licence as
    // this app — see THIRD_PARTY_NOTICES.md). Via JitPack; see settings.gradle.kts.
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    // Core library desugaring for NewPipe Extractor on minSdk < 33.
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    // Torrent engine: libtorrent4j (MIT) wrapping libtorrent (BSD-3-Clause). One native artifact per ABI.
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-39")
    // ffmpeg for joining VP9/AV1/WebM pictures with sound and for MP3 (LGPL-3.0, see THIRD_PARTY_NOTICES.md).
    // The maintained continuation of ffmpeg-kit; the original was removed from Maven Central.
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-audio:8.1.9")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // The Android jar only has empty org.json stubs in unit tests; use the real implementation there.
    testImplementation("org.json:json:20240303")
}
