package com.noircipher.ivytv

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.compose.runtime.mutableIntStateOf

/** What the Home button service and the screens share. */
object HomeSignal {
    /** Counts Home presses seen by [HomeService], so the player can open its navigation. */
    val presses = mutableIntStateOf(0)

    /** True while the service is actually running, not merely switched on. */
    @Volatile var connected = false

    /** Set while the viewer is visiting the TV's own home screen on purpose. */
    @Volatile var visitingStock = false
}

/**
 * In launcher mode: takes the Home button, brings Ivy TV forward after start-up and standby, and steps in if
 * another home screen appears anyway. Holding Home opens the TV's own home screen.
 */
class HomeService : AccessibilityService() {
    private var homes = emptySet<String>()
    private var last = 0L
    private var longPressed = false
    private var homeDown = false
    private val handler = Handler(Looper.getMainLooper())

    private val longPress = Runnable {
        longPressed = true
        openStockHome(this)
    }

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            HomeSignal.visitingStock = false
            // A moment later, so the TV has finished waking and does not cover us again.
            if (on()) handler.postDelayed({ open() }, 1_000L)
        }
    }

    private fun prefs() = getSharedPreferences("iptv", Context.MODE_PRIVATE)
    private fun on() = prefs().getBoolean("ivytv_plus", false)

    override fun onServiceConnected() {
        HomeSignal.connected = true
        prefs().edit().putBoolean("home_override_used", true).apply()
        homes = stockHomes(this).map { it.packageName }.toSet()
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))

        // Just booted. The service may open the app without the "Display over other apps" permission.
        val wanted = on() || prefs().getBoolean("start_on_boot", false)
        if (wanted && SystemClock.elapsedRealtime() < 180_000L) open()
    }

    /** Takes the Home button before the TV's own launcher can react, so that it does not flash up. */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME || !on()) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) {
                homeDown = true
                longPressed = false
                handler.postDelayed(longPress, 800L)
            }
        } else if (event.action == KeyEvent.ACTION_UP && homeDown) {
            homeDown = false
            handler.removeCallbacks(longPress)
            if (!longPressed) {
                HomeSignal.visitingStock = false
                HomeSignal.presses.intValue++
                open()
            }
        }
        return true
    }

    /** The fallback for TVs that never hand the Home button to the service. */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val app = event.packageName?.toString() ?: return
        if (app !in homes) {
            // Opening any other app ends a visit to the TV's home screen.
            if (app != packageName && app != "com.android.systemui") HomeSignal.visitingStock = false
            return
        }
        if (!on() || HomeSignal.visitingStock) return
        val now = SystemClock.elapsedRealtime()
        if (now - last < 1_000L) return
        last = now
        HomeSignal.presses.intValue++
        open()
    }

    private fun open() {
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        HomeSignal.connected = false
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenOn) }
        return super.onUnbind(intent)
    }
}

/** The home screens of other apps: not Ivy TV, not Settings and not set-up wizards. */
private fun stockHomes(ctx: Context): List<ComponentName> {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return ctx.packageManager.queryIntentActivities(home, 0)
        .sortedByDescending { it.priority }
        .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        .filter {
            it.packageName != ctx.packageName && !it.packageName.endsWith(".settings") &&
                !it.packageName.contains("setup")
        }
}

/** Opens the TV's own home screen and stops Ivy TV from pushing it away until Home is pressed. */
fun openStockHome(ctx: Context) {
    val target = stockHomes(ctx).firstOrNull()
    if (target == null) {
        Toast.makeText(ctx, "No other home screen was found", Toast.LENGTH_SHORT).show()
        return
    }
    HomeSignal.visitingStock = true
    runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setComponent(target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { HomeSignal.visitingStock = false }
}

/** Offers Ivy TV as a home app only while launcher mode is on. */
fun applyHomeAlias(ctx: Context, enabled: Boolean) {
    val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    runCatching {
        ctx.packageManager.setComponentEnabledSetting(
            ComponentName(ctx.packageName, "com.noircipher.ivytv.HomeAlias"), state, PackageManager.DONT_KILL_APP
        )
    }
}

fun homeOverrideEnabled(ctx: Context): Boolean {
    val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    val mine = ComponentName(ctx, HomeService::class.java)
    return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == mine }
}
