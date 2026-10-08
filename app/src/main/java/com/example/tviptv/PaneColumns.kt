package com.example.tviptv

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Wrapper function that delegates directly to TvNavigationUi in TvNavigationUi.kt
 */
@Composable
fun PaneColumns(
    initialChannel: Channel,
    channels: List<Channel>,
    recentlyWatched: List<Channel>,
    categories: List<String>,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    TvNavigationUi(
        initialChannel = initialChannel,
        channels = channels,
        recentlyWatched = recentlyWatched,
        categories = categories,
        onCategorySelected = onCategorySelected,
        modifier = modifier
    )
}
