package com.noircipher.ivytv

import android.os.PowerManager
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

    /** While an app is being brought back, window changes are not recorded and Ivy TV stays out of the way. */
    private var restoreUntil = 0L
    private val restore = Runnable { resumeLastApp() }

    private val longPress = Runnable {
        longPressed = true
        openStockHome(this)
    }

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            HomeSignal.visitingStock = false
            if (!on()) return
            // A moment later, so the TV has finished waking and does not cover us again.
            if (prefs().resumeApp != null) {
                restoreUntil = SystemClock.elapsedRealtime() + 12_000L
                handler.postDelayed(restore, 1_000L)
            } else {
                handler.postDelayed({ open() }, 1_000L)
            }
        }
    }

    private fun prefs() = getSharedPreferences(Keys.FILE, Context.MODE_PRIVATE)
    private fun on() = prefs().launcherMode

    override fun onServiceConnected() {
        HomeSignal.connected = true
        prefs().homeOverrideUsed = true
        homes = stockHomes(this).map { it.packageName }.toSet()
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))

        // Just booted. The service may open the app without the "Display over other apps" permission.
        val wanted = on() || prefs().startOnBoot
        if (SystemClock.elapsedRealtime() < 180_000L) {
            if (on() && prefs().resumeApp != null) {
                // Tried twice: on some TVs the home screen appears late and would cover the app.
                restoreUntil = SystemClock.elapsedRealtime() + 20_000L
                handler.postDelayed(restore, 3_000L)
                handler.postDelayed(restore, 10_000L)
            } else if (wanted) {
                open()
            }
        }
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
                forgetApp() // Home means the viewer left the app on purpose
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
        // Screens that change while the TV is going to sleep say nothing about what the viewer was doing.
        if (!getSystemService(PowerManager::class.java).isInteractive) return
        if (SystemClock.elapsedRealtime() < restoreUntil) return
        track(app, event.className?.toString())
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

    /** Remembers which other app is on screen. */
    private fun track(app: String, screen: String?) {
        when {
            app == packageName -> forgetApp()
            app in homes -> if (!on() || HomeSignal.visitingStock) forgetApp()
            app == "com.android.systemui" || app.endsWith(".settings") -> Unit
            // Only a real screen of an app that can be started: not a pop-up, a keyboard or a toast.
            screen != null && launchIntent(app) != null &&
                runCatching { packageManager.getActivityInfo(ComponentName(app, screen), 0) }.isSuccess ->
                if (prefs().resumeApp != app) prefs().resumeApp = app
        }
    }

    private fun forgetApp() {
        handler.removeCallbacks(restore)
        restoreUntil = 0L
        if (prefs().resumeApp != null) prefs().resumeApp = null
    }

    private fun launchIntent(app: String): Intent? =
        packageManager.getLeanbackLaunchIntentForPackage(app) ?: packageManager.getLaunchIntentForPackage(app)

    /** Brings back the app that was open when the TV was switched off. */
    private fun resumeLastApp() {
        val app = prefs().resumeApp ?: return
        val intent = launchIntent(app)
        if (intent == null) { // uninstalled or disabled since
            forgetApp()
            open()
            return
        }
        HomeSignal.visitingStock = false
        runCatching {
            startActivity(
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            )
        }.onFailure { open() }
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
        Notices.show(ctx.getString(R.string.notice_no_stock_home))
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
