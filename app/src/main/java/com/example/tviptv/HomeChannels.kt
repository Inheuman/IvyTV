package com.example.tviptv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Main Home Channels screen composable.
 * Displays channels with focus-driven navigation and decoupled stream playback.
 */
@Composable
fun HomeChannels(
    channels: List<Channel> = emptyList<Channel>(),
    recentlyWatched: List<Channel> = emptyList<Channel>(),
    categories: List<String> = emptyList<String>(),
    onCategorySelected: (String) -> Unit = {},
    onChannelSelected: (Channel) -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Explicit generic type parameters to resolve compiler type inference errors
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var currentPlayingChannel by remember { mutableStateOf<Channel?>(channels.firstOrNull()) }

    // Filter channels based on currently active category
    val filteredChannels = remember(channels, selectedCategory) {
        if (selectedCategory.isNullOrBlank() || selectedCategory == "All") {
            channels
        } else {
            channels.filter { channel ->
                channel.category.equals(selectedCategory, ignoreCase = true) ||
                channel.group.equals(selectedCategory, ignoreCase = true)
            }
        }
    }

    if (channels.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No Channels Available",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    } else {
        val initialChannel = currentPlayingChannel ?: channels.first()

        PaneColumns(
            initialChannel = initialChannel,
            channels = if (filteredChannels.isNotEmpty()) filteredChannels else channels,
            recentlyWatched = recentlyWatched,
            categories = if (categories.isNotEmpty()) categories else listOf("All", "Live TV", "Sports", "Movies", "News"),
            onCategorySelected = { category ->
                selectedCategory = category
                onCategorySelected(category)
            },
            modifier = modifier
        )
    }
}
