package com.example.tviptv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.media3.exoplayer.ExoPlayer

@Composable
fun PlayerScreen(
    channels: List<Channel>,
    recentlyWatched: List<Channel> = emptyList(),
    categories: List<String> = emptyList(),
    exoPlayer: ExoPlayer? = null,
    modifier: Modifier = Modifier
) {
    var activeChannel by remember { mutableStateOf(channels.firstOrNull()) }

    // Line 163 fix: Safe play state assignment
    LaunchedEffect(activeChannel) {
        exoPlayer?.playWhenReady = true
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Video Player Viewport
        // ... (Your ExoPlayer AndroidView setup)

        // Line 174 fix: Replaces legacy HomeRowEffect with PlayerEffects
        PlayerEffects(
            channels = channels,
            recentlyWatched = recentlyWatched,
            categories = categories,
            onCategorySelected = { /* Filter or update state */ },
            onChannelSelected = { channel ->
                activeChannel = channel
            }
        )
    }
}
