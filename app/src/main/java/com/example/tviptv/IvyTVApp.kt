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
        try {
            scheduleUpdateCheck()
        } catch (t: Throwable) {
            // WorkManager may not be ready on every device/version combination. If scheduling
            // fails, skip the update check for this launch rather than crashing the whole app.
            Log.w("IvyTVApp", "Update check scheduling failed", t)
        }
    }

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
