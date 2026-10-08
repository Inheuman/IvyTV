package com.example.tviptv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface

/**
 * Vertical TV layout with YouTube-style peek and snap navigation.
 * Video stream remains tuned to the active channel while browsing the channel list.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvNavigationUi(
    initialChannel: Channel,
    channels: List<Channel>,
    recentlyWatched: List<Channel>,
    categories: List<String>,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // Playback state remains locked on tuned channel until explicit click/OK press
    var currentlyPlayingChannel by remember { mutableStateOf(initialChannel) }
    
    // Active section state for dynamic dimming and visual depth
    var focusedSection by remember { mutableIntStateOf(0) } // 0: Channel Browser, 1: Recently Watched, 2: Categories

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 48.dp, end = 48.dp, top = 27.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp),
        contentPadding = PaddingValues(bottom = 48.dp)
    ) {
        // SECTION 1: Channel List Browser & Currently Playing Video Stream Frame
        item {
            val sectionAlpha by animateFloatAsState(
                targetValue = if (focusedSection == 0) 1.0f else 0.5f,
                animationSpec = tween(300),
                label = "section0Alpha"
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(540.dp) // Leaves peek space at screen bottom for Recently Watched
                    .alpha(sectionAlpha),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // Left Pane: Channel List Navigation
                Column(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "All Channels",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRestorer()
                    ) {
                        items(channels) { channel ->
                            val isTunedChannel = channel.id == currentlyPlayingChannel.id

                            Surface(
                                onClick = { 
                                    // Updates video playback ONLY when selected
                                    currentlyPlayingChannel = channel 
                                },
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = if (isTunedChannel) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    focusedContainerColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    focusedBorder = Border(
                                        border = BorderStroke(
                                            2.dp, 
                                            MaterialTheme.colorScheme.primary
                                        )
                                    )
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { if (it.isFocused) focusedSection = 0 }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = channel.name,
                                        fontSize = 15.sp,
                                        fontWeight = if (isTunedChannel) FontWeight.Bold else FontWeight.Normal,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (isTunedChannel) {
                                        Text(
                                            text = "PLAYING",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Right Pane: Playing Video Surface
                Column(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Tuned Stream: ${currentlyPlayingChannel.name}",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Metadata Badges
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = currentlyPlayingChannel.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        StreamBadge(text = "1080p")
                        StreamBadge(text = "60 FPS")
                        StreamBadge(text = "Dolby 5.1")
                    }
                }
            }
        }

        // SECTION 2: Recently Watched Carousel (Peeked at bottom edge)
        item {
            val sectionAlpha by animateFloatAsState(
                targetValue = if (focusedSection == 1) 1.0f else 0.6f,
                animationSpec = tween(300),
                label = "section1Alpha"
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(sectionAlpha),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Recently Watched",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(recentlyWatched) { channel ->
                        Surface(
                            onClick = { currentlyPlayingChannel = channel },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(
                                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                )
                            ),
                            modifier = Modifier
                                .width(200.dp)
                                .height(110.dp)
                                .onFocusChanged { if (it.isFocused) focusedSection = 1 }
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = channel.name,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // SECTION 3: Categories Carousel
        item {
            val sectionAlpha by animateFloatAsState(
                targetValue = if (focusedSection == 2) 1.0f else 0.6f,
                animationSpec = tween(300),
                label = "section2Alpha"
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(sectionAlpha),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Categories",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(categories) { category ->
                        Surface(
                            onClick = { onCategorySelected(category) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(
                                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                )
                            ),
                            modifier = Modifier
                                .width(160.dp)
                                .height(80.dp)
                                .onFocusChanged { if (it.isFocused) focusedSection = 2 }
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = category,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
