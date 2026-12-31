import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
}

// Read version name and code from version.properties at the repo root.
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

val fileVersionCode: Int = run {
    val propsFile = rootProject.file("version.properties")
    if (!propsFile.exists()) {
        1
    } else {
        val props = Properties()
        propsFile.inputStream().use { props.load(it) }
        props.getProperty("versionCode")?.trim()?.toIntOrNull() ?: 1
    }
}

// Every GitHub build gets a higher number than the last, so it installs as an update.
val appVersionCode: Int = maxOf(fileVersionCode, (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0) + 1)

// Unit tests load the Rust library built for the computer running them.
tasks.withType<Test>().configureEach {
    systemProperty("java.library.path", rootDir.resolve("rust/target/debug").absolutePath)
}

android {
    namespace = "com.noircipher.ivytv"
    // Compose 1.13 needs API 37.1.
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = 1 }
    }
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.noircipher.ivytv"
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
            // 👇 REMOVED: isDebuggable = true (This was a security risk)
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    // The profile build needs a signature, and CI has no release keystore for it.
    buildTypes.configureEach {
        if (name == "nonMinifiedRelease") signingConfig = signingConfigs.getByName("debug")
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    baselineProfile(project(":baselineprofile"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.activity.compose)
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

    testImplementation(libs.junit)
}
