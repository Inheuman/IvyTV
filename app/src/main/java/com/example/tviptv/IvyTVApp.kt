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
 * Performance: implements [Configuration.Provider] so WorkManager is initialized lazily
 * — only when [WorkManager.getInstance] is first called — instead of during the default
 * startup phase. This keeps disk I/O and database setup off the critical app-launch path.
 *
 * The matching manifest change removes `androidx.work.WorkManagerInitializer` from the
 * `androidx.startup.InitializationProvider` meta-data list so the on-demand path is used.
 */
class IvyTVApp : Application(), Configuration.Provider {

    override fun onCreate() {
        super.onCreate()

        // Install the crash logger first so anything that fails below is captured.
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
