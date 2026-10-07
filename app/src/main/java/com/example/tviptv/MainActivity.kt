package com.example.tviptv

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
import coil3.SingletonImageLoader
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val deepLink = MutableStateFlow<String?>(null)

    private fun read(i: Intent?) {
        val d = i?.data
        deepLink.value = if (d?.host == "play") d.getQueryParameter("u") else null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)

        try {
            SingletonImageLoader.setSafe { buildImageLoader(it) }
        } catch (t: Throwable) {
            CrashLogger.report(this, "image_loader_init", t)
        }

        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        try {
            AppEqualizer.load(prefs)
            AppAdvanced.load(prefs)
        } catch (t: Throwable) {
            CrashLogger.report(this, "settings_load", t)
        }

        try {
            setContent {
                val link by deepLink.collectAsStateWithLifecycle()
                AppTheme {
                    Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
                        App(link)
                    }
                }
            }
        } catch (t: Throwable) {
            CrashLogger.report(this, "compose_init", t)
            throw t   // rethrow so the uncaught handler also records it
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }
}
