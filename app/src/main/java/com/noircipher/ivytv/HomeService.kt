package com.noircipher.ivytv

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.mutableIntStateOf

/** Counts Home presses seen by [HomeService], so the player can open its navigation. */
object HomeSignal {
    val presses = mutableIntStateOf(0)
}

/** In launcher mode, brings Ivy TV forward whenever another home screen appears. */
class HomeService : AccessibilityService() {
    private var homes = emptySet<String>()
    private var last = 0L

    private fun on() = getSharedPreferences("iptv", Context.MODE_PRIVATE).getBoolean("ivytv_plus", false)

    override fun onServiceConnected() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        homes = packageManager.queryIntentActivities(home, 0).map { it.activityInfo.packageName }.toSet() -
            setOf(packageName, "com.android.settings", "com.android.tv.settings")
        if (on() && SystemClock.elapsedRealtime() < 120_000L) open() // just booted
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (event.packageName?.toString() !in homes || !on()) return
        val now = SystemClock.elapsedRealtime()
        if (now - last < 1_000L) return
        last = now
        HomeSignal.presses.intValue++
        open()
    }

    private fun open() = startActivity(
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    override fun onInterrupt() = Unit
}

fun homeOverrideEnabled(ctx: Context): Boolean {
    val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    val mine = ComponentName(ctx, HomeService::class.java)
    return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == mine }
}
