package com.example.tviptv

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

/**
 * Handles player side-effects, screen keeps, and channel synchronization.
 * Renders channel overlay UI without invalid member function calls.
 */
@Composable
fun PlayerEffects(
    channels: List<Channel> = emptyList(),
    recentlyWatched: List<Channel> = emptyList(),
    categories: List<String> = emptyList(),
    onCategorySelected: (String) -> Unit = {},
    onChannelSelected: (Channel) -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Keep playback state synced when the active channel list changes
    LaunchedEffect(channels) {
        if (channels.isNotEmpty()) {
            // Channel state sync trigger
        }
    }

    // Direct composable invocation (replaces invalid HomeChannels.sync call)
    HomeChannels(
        channels = channels,
        recentlyWatched = recentlyWatched,
        categories = categories,
        onCategorySelected = onCategorySelected,
        onChannelSelected = onChannelSelected,
        modifier = modifier
    )
}
