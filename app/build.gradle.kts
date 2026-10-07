import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Read the human-readable version from version.properties at the repo root.
// This is the same file the CI workflow uses to tag releases, so the version
// the app reports (and the update checker compares against) matches the GitHub tag.
val appVersionName: String = run {
    val propsFile = rootProject.file("version.properties")
    if (!propsFile.exists()) {
        "1.0.0"
    } else {
        val props = Properties()
        propsFile.inputStream().use { stream ->
            props.load(stream)
        }
        props.getProperty("version")?.trim()?.ifBlank { null } ?: "1.0.0"
    }
}

android {
    namespace = "com.example.tviptv"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        applicationId = "com.example.tviptv"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.compileSdk.get().toInt()   // always the same as compileSdk

        // versionName mirrors version.properties; versionCode still uses the run number so
        // side-loaded updates overwrite cleanly regardless of how versionName is bumped.
        versionName = appVersionName
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
    }
    signingConfigs {
        create("release") {
            // Read the keystore path and passwords from the environment (set by CI from secrets).
            // Locally these may be unset, so the release build skips signing in that case.
            val ksFile = System.getenv("KEYSTORE_FILE")
            val ksPass = System.getenv("KEYSTORE_PASSWORD")
            val ksAlias = System.getenv("KEY_ALIAS")
            val ksKeyPass = System.getenv("KEY_PASSWORD")

            if (ksFile != null && ksPass != null && ksAlias != null && ksKeyPass != null) {
                storeFile = file(ksFile)
                storePassword = ksPass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            // No minification in debug — makes stack traces readable and avoids R8 issues
            // during development.
            isMinifyEnabled = false
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Media3: HLS, DASH and RTSP, with OkHttp as the network layer
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)

    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.profileinstaller)   // activates baseline profiles on sideloaded installs
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}
