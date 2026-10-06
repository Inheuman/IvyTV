package com.example.tviptv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    // The deep link (from the TV home screen rows) is a flow so the UI only collects it while the app is visible.
    private val deepLink = MutableStateFlow<String?>(null)

    private fun read(i: Intent?) {
        val d = i?.data
        deepLink.value = if (d?.host == "play") d.getQueryParameter("u") else null
    }

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)
        SingletonImageLoader.setSafe { buildImageLoader(it) }
        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        AppEqualizer.load(prefs)
        AppAdvanced.load(prefs)
        setContent {
            val link by deepLink.collectAsStateWithLifecycle()
            AppTheme {
                CompositionLocalProvider(LocalBringIntoViewSpec provides QuickScroll) {
                    Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) { App(link) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }
}
