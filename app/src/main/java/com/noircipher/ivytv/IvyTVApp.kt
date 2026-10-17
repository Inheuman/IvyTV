package com.noircipher.ivytv

import android.app.Application
import android.util.Log
import androidx.work.Configuration

/**
 * Application class.
 *
 * Keeps onCreate minimal so the first frame reaches the screen fast:
 *  - CrashLogger installs first.
 *  - AppImageLoader installs the shared Coil loader.
 *  - Update check scheduling is deferred to AppRoot after the first frame.
 */
class IvyTVApp : Application(), Configuration.Provider {

    override fun onCreate() {
        super.onCreate()

        try {
            CrashLogger.install(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to install crash logger", t)
        }

        try {
            AppImageLoader.init(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to init image loader", t)
        }

        // scheduleUpdateCheck is now called from AppRoot after the first frame.
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .build()
}
