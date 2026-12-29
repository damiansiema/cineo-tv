import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.chaquopy)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

/** true when a release / bundle task was requested (the APK for TV boxes: no x86). */
val releaseBuild = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) || it.contains("bundle", ignoreCase = true) }

android {
    // the instrumented test reads the same shared language cases as the JVM test (app/src/test/resources)
    sourceSets.getByName("androidTest").assets.srcDir("src/test/resources")
    namespace = "com.tvplayer.poc"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.tvplayer.poc"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "1.8.0-beta"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "TMDB_TOKEN", "\"${localProps.getProperty("TMDB_TOKEN", "")}\"")
        // optional: IMDb / Rotten Tomatoes scores on the details screen (free key from omdbapi.com)
        buildConfigField("String", "OMDB_KEY", "\"${localProps.getProperty("OMDB_KEY", "")}\"")

        ndk {
            // x86 only for non-release builds (the emulator). Chaquopy reads its ABIs from defaultConfig only - an
            // abiFilters in buildTypes.debug is ignored and leaves the emulator without Python - so this picks by task name.
            abiFilters += if (releaseBuild) listOf("armeabi-v7a", "arm64-v8a") else listOf("x86", "armeabi-v7a", "arm64-v8a")
        }

    }

    val releaseKeys = listOf("RELEASE_STORE_FILE", "RELEASE_STORE_PASSWORD", "RELEASE_KEY_ALIAS", "RELEASE_KEY_PASSWORD")
    val hasReleaseKey = releaseKeys.all { !localProps.getProperty(it).isNullOrBlank() }
    signingConfigs {
        if (hasReleaseKey) create("release") {
            storeFile = rootProject.file(localProps.getProperty("RELEASE_STORE_FILE"))
            storePassword = localProps.getProperty("RELEASE_STORE_PASSWORD")
            keyAlias = localProps.getProperty("RELEASE_KEY_ALIAS")
            keyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            // Cineo account server in debug builds: the emulator reaches the host's `wrangler pages dev` at 10.0.2.2:8788.
            // Override with -PcineoServerUrl=... or in ~/.gradle/gradle.properties (a plain-http host must also be allowed in
            // src/debug/res/xml/network_security_config.xml).
            val server = (project.findProperty("cineoServerUrl") as String?)?.trim().orEmpty().ifEmpty { "http://10.0.2.2:8788" }
            buildConfigField("String", "CINEO_SERVER_URL", "\"${server.trimEnd('/')}\"")
        }
        release {
            buildConfigField("String", "CINEO_SERVER_URL", "\"https://cineo-tv.pages.dev\"")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // never falls back to the debug key: without RELEASE_* in local.properties the release build fails (see below)
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

if (!listOf("RELEASE_STORE_FILE", "RELEASE_STORE_PASSWORD", "RELEASE_KEY_ALIAS", "RELEASE_KEY_PASSWORD").all { !localProps.getProperty(it).isNullOrBlank() }) {
    tasks.matching { it.name.contains("Release") && (it.name.startsWith("assemble") || it.name.startsWith("bundle") || it.name.startsWith("package")) }
        .configureEach { doFirst { throw GradleException("Brak RELEASE_STORE_FILE / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD w local.properties — build release wymaga klucza release.") } }
}

chaquopy {
    defaultConfig {
        version = "3.11"
        (project.findProperty("buildPython") as String?)?.let { buildPython(it) }
        pip {
            install("requests")
            install("beautifulsoup4")
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.tv.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.tvprovider)
    // installs the baseline profile (src/main/baseline-prof.txt + the libraries' own) on sideloaded installs too
    implementation(libs.androidx.profileinstaller)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.org.json) // android.jar stubs org.json in unit tests
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}