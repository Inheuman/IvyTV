import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Read version name and code from version.properties at the repo root.
// Falls back to sensible defaults if the file is missing or malformed.
val appVersionName: String = run {
    val propsFile = rootProject.file("version.properties")
    if (!propsFile.exists()) {
        "1.0.0"
    } else {
        val props = Properties()
        propsFile.inputStream().use { props.load(it) }
        props.getProperty("version")?.trim()?.ifBlank { null } ?: "1.0.0"
    }
}

val appVersionCode: Int = run {
    val propsFile = rootProject.file("version.properties")
    if (!propsFile.exists()) {
        1
    } else {
        val props = Properties()
        propsFile.inputStream().use { props.load(it) }
        props.getProperty("versionCode")?.trim()?.toIntOrNull() ?: 1
    }
}

android {
    namespace = "com.example.tviptv"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.example.tviptv"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.compileSdk.get().toInt()

        versionName = appVersionName
        versionCode = appVersionCode
    }

    signingConfigs {
        create("release") {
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
            isDebuggable = true   // 👈 ADD THIS LINE — enables logcat + run-as
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.activity.compose)
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)

    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}
