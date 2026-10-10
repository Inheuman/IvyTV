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
 * - Initializes the shared Coil [AppImageLoader] so every channel logo goes
 *   through the same memory/disk cache.
 * - Implements [Configuration.Provider] so WorkManager initializes lazily.
 *
 * NOTE: channel logo prefetch happens in AppRoot once channels are loaded —
 *       see ChannelLogoPrefetcher.prefetch(ctx, channels).
 */
class IvyTVApp : Application(), Configuration.Provider {

    override fun onCreate() {
        super.onCreate()

        try {
            AppImageLoader.init(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to init image loader", t)
        }

        try {
            CrashLogger.install(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to install crash logger", t)
        }

        try {
            scheduleUpdateCheck()
        } catch (t: Throwable) {
            Log.w("IvyTVApp", "Update check scheduling failed", t)
            CrashLogger.report(this, "workmanager_init", t)
        }
    }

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
            .setInitialDelay(2, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "ivytv_update_check",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
