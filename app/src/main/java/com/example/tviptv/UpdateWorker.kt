package com.example.tviptv

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Runs the daily update check on a background thread. If a newer version exists,
 * posts a notification and remembers the last notified version so the user isn't
 * spammed every day for the same release.
 */
class UpdateWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val currentVersion = prefs.getString("app_version_name", null) ?: return Result.success()

        val info = UpdateChecker.check(currentVersion) ?: return Result.success()

        // Only notify once per version. If the user already saw a notification for v1.3.0,
        // don't show it again tomorrow.
        val lastNotified = prefs.getString("last_notified_version", null)
        if (lastNotified == info.version) return Result.success()

        UpdateNotification.show(applicationContext, info)
        prefs.edit().putString("last_notified_version", info.version).apply()

        return Result.success()
    }
}
