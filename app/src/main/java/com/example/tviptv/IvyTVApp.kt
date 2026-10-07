package com.example.tviptv

import android.app.Application
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class IvyTVApp : Application() {
    override fun onCreate() {
        super.onCreate()

        // Install the crash logger FIRST so anything that fails below is captured.
        try {
            CrashLogger.install(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to install crash logger", t)
        }

        // Then schedule the daily update check.
        try {
            scheduleUpdateCheck()
        } catch (t: Throwable) {
            Log.w("IvyTVApp", "Update check scheduling failed", t)
            CrashLogger.report(this, "workmanager_init", t)
        }
    }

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
