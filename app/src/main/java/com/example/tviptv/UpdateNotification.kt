package com.example.tviptv

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Posts the "Update available" notification. Tapping it opens the app, which shows
 * the About section (the user can trigger the download from there).
 */
object UpdateNotification {

    private const val CHANNEL_ID = "ivytv_updates"
    private const val NOTIFICATION_ID = 1001

    fun show(ctx: Context, info: UpdateInfo) {
        ensureChannel(ctx)

        // Tapping the notification opens MainActivity. The About section is not directly
        // deep-linkable yet; we just bring the app to the foreground.
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            ctx, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Changelog can be long; trim to a sane notification length.
        val body = info.changelog
            .lineSequence()
            .filter { it.isNotBlank() }
            .take(5)
            .joinToString("\n")
            .take(400)
            .ifBlank { "A new version of Ivy TV is available." }

        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Ivy TV ${info.tagName} is available")
            .setContentText("Tap to see what's new.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        try {
            NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // User may have disabled notifications for the app — nothing we can do.
        }
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "App updates",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies when a new version of Ivy TV is available."
        }
        mgr.createNotificationChannel(channel)
    }
}
