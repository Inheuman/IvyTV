package com.noircipher.ivytv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val deepLink = MutableStateFlow<String?>(null)

    private fun read(i: Intent?) {
        val d = i?.data
        // Only the app's own tviptv://play links are deep links; a link of some other scheme that
        // happens to carry the same host must not reach the player.
        deepLink.value = if (d?.scheme == "tviptv" && d.host == "play") d.getQueryParameter("u") else null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)

        val prefs = getSharedPreferences(Keys.FILE, Context.MODE_PRIVATE)
        try {
            AppEqualizer.load(prefs)
        } catch (t: Throwable) {
            CrashLogger.report(this, "settings_load", t)
        }

        // Build a spare player and query the codec list while the playlist loads.
        PlayerPool.warmCodecs()
        PlayerPool.scheduleWarm(applicationContext)

        setContent {
            val link by deepLink.collectAsStateWithLifecycle()
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
                    App(link)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        HomeSignal.visitingStock = false // back in Ivy TV
        // If an update install is waiting for the "install unknown apps" grant and it was just
        // given, the installer opens now, without a second tap on "Install update".
        UpdateChecker.resumeInstall(this)
        // Read the animator duration scale again: a change made in the developer options (or by the accessibility
        // setting "Remove animations") reaches the app the moment it returns to the foreground, as Compose's own
        // scaling does.
        MotionScale.refresh(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        // The spare player exists for the next play; with the activity gone it would only leak.
        PlayerPool.releaseSpare()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }
}
