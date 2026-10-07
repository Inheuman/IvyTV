package com.example.tviptv

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class IvyTVApp : Application() {
    override fun onCreate() {
        super.onCreate()
        scheduleUpdateCheck()
    }

    /**
     * Schedules a daily check for updates. WorkManager handles the batching and lifecycle — we just
     * declare the interval and constraints. Using KEEP so the schedule survives app restarts without
     * being reset (which would push the next run out by another full day each time).
     */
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
