package com.example.tviptv

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Application class.
 *
 * Performance:
 *  - Initializes a single shared Coil [AppImageLoader] for the whole app, so every
 *    channel logo goes through the same memory/disk cache instead of each AsyncImage
 *    spinning up its own loader (which caused I/O stalls during D-pad navigation).
 *  - Implements [Configuration.Provider] so WorkManager is initialized lazily —
 *    only when [WorkManager.getInstance] is first called — instead of during the
 *    default startup phase. This keeps disk I/O and database setup off the critical
 *    app-launch path.
 */
class IvyTVApp : Application(), Configuration.Provider {

    override fun onCreate() {
        super.onCreate()

        // Shared image loader — must be initialized before any AsyncImage runs.
        // No disk I/O on the main thread beyond a one-time cache-directory check.
        try {
            AppImageLoader.init(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to init image loader", t)
        }

        // Install the crash logger next so anything that fails below is captured.
        // This only registers a Thread handler — no disk I/O on the main thread.
        try {
            CrashLogger.install(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to install crash logger", t)
        }

        // Schedule the daily update check. WorkManager is now initialized lazily on
        // this first call (see Configuration.Provider above), not during app startup.
        try {
            scheduleUpdateCheck()
        } catch (t: Throwable) {
            Log.w("IvyTVApp", "Update check scheduling failed", t)
            CrashLogger.report(this, "workmanager_init", t)
        }
    }

    /** Called by WorkManager the first time it needs to run. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .build()

    private fun scheduleUpdateCheck() {
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInitialDelay(2, TimeUnit.MINUTES)   // don't compete with app startup
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "ivytv_update_check",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
