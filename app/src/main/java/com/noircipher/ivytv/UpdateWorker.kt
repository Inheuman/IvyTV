package com.noircipher.ivytv

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class UpdateWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("iptv", Context.MODE_PRIVATE)

        val info = UpdateChecker.check(applicationContext) ?: return Result.success()

        val lastNotifiedHash = prefs.getString("last_notified_apk_hash", null)
        if (lastNotifiedHash == info.apkHash) return Result.success()

        UpdateNotification.show(applicationContext, info)
        prefs.edit().putString("last_notified_apk_hash", info.apkHash).apply()

        return Result.success()
    }
}
