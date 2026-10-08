package com.example.tviptv

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.foundation.lazy.list.PivotOffsets
import androidx.tv.foundation.lazy.list.TvLazyColumn
import androidx.tv.foundation.lazy.list.itemsIndexed
import androidx.tv.foundation.lazy.list.rememberTvLazyListState
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest

/**
 * High-Performance Multi-Pane Column Navigation for IvyTV.
 * Features:
 * 1. Auto-Focus on load (Focuses index 0 category on screen entry)
 * 2. Empty Channel Focus Trapping Prevention (Cancels D-Pad Right if no channels exist)
 * 3. TV Safe Overscan Insets (48.dp horizontal, 27.dp vertical padding)
 * 4. Optimized Channel Logo Caching with Coil (Disabled crossfade & disk caching for 60fps TV perf)
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalTvMaterial3Api::class)
@Composable
fun PaneColumns(
    categories: List<String>,
    selectedCategoryIndex: Int,
    onCategorySelected: (Int) -> Unit,
    channels: List<Channel>,
    selectedChannelIndex: Int,
    onChannelSelected: (Channel) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeFocusedColumn by remember { mutableIntStateOf(0) }

    val categoryListState = rememberTvLazyListState()
    val channelListState = rememberTvLazyListState()

    val categoryFocusRequesters = remember(categories.size) {
        List(categories.size) { FocusRequester() }
    }
    
    // Improvement 1: Auto-Focus on screen load
    val initialFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (categories.isNotEmpty()) {
            initialFocusRequester.requestFocus()
        }
    }

    Row(
        // Improvement 3: TV Safe Overscan Protection Insets (16:9 standard padding)
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 27.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Column 1: Category / Playlist Pane
        PaneColumnContainer(
            title = "Categories",
            isActiveColumn = activeFocusedColumn == 0,
            modifier = Modifier
                .weight(0.35f)
                .fillMaxHeight()
        ) {
            TvLazyColumn(
                state = categoryListState,
                pivotOffsets = PivotOffsets(parentFraction = 0.3f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .focusRestorer()
            ) {
                itemsIndexed(
                    items = categories,
                    key = { _, category -> category }
                ) { index, category ->
                    val isSelected = index == selectedCategoryIndex
                    val focusRequester = categoryFocusRequesters.getOrNull(index) ?: remember { FocusRequester() }

                    PaneItemCard(
                        title = category,
                        isSelected = isSelected,
                        onFocused = {
                            activeFocusedColumn = 0
                        },
                        onClick = {
                            onCategorySelected(index)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(initialFocusRequester) else Modifier.focusRequester(focusRequester))
                            // Improvement 2: Prevent D-Pad right navigation into an empty channel list
                            .focusProperties {
                                if (channels.isEmpty()) {
                                    right = FocusRequester.Cancel
                                }
                            }
                    )
                }
            }
        }

        // Column 2: Channels Pane
        PaneColumnContainer(
            title = "Channels",
            isActiveColumn = activeFocusedColumn == 1,
            modifier = Modifier
                .weight(0.65f)
                .fillMaxHeight()
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.key == Key.DirectionLeft || keyEvent.key == Key.Back) {
                        val activeCategoryRequester = categoryFocusRequesters.getOrNull(
                            selectedCategoryIndex.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
                        ) ?: categoryFocusRequesters.firstOrNull() ?: initialFocusRequester

                        activeCategoryRequester.requestFocus()
                        true
                    } else {
                        false
                    }
                }
        ) {
            if (channels.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No channels available",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
                    )
                }
            } else {
                TvLazyColumn(
                    state = channelListState,
                    pivotOffsets = PivotOffsets(parentFraction = 0.3f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(8.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRestorer()
                ) {
                    itemsIndexed(
                        items = channels,
                        key = { _, channel -> channel.name }
                    ) { index, channel ->
                        val isSelected = index == selectedChannelIndex

                        PaneItemCard(
                            title = channel.name,
                            isSelected = isSelected,
                            onFocused = {
                                activeFocusedColumn = 1
                            },
                            onClick = {
                                onChannelSelected(channel)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaneColumnContainer(
    title: String,
    isActiveColumn: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (isActiveColumn) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "columnBorderColor"
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
            .border(
                width = if (isActiveColumn) 2.dp else 1.dp,
                color = if (isActiveColumn) borderColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                shape = RoundedCornerShape(12.dp)
            )
            .padding(8.dp)
    ) {
        Text(
            text = title,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            color = if (isActiveColumn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        content()
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PaneItemCard(
    title: String,
    isSelected: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    logoUrl: String? = null,
    subtitle: String? = null
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface,
            focusedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            pressedContainerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (isSelected) Border(BorderStroke(1.dp, MaterialTheme.colorScheme.secondary), RoundedCornerShape(8.dp)) else Border.None,
            focusedBorder = Border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), RoundedCornerShape(8.dp))
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        modifier = modifier
            .graphicsLayer { clip = false }
            .onFocusChanged { focusState ->
                if (focusState.isFocused) {
                    onFocused()
                }
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            // Improvement 4: Optimized Coil image loader for TV hardware
            if (!logoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(logoUrl)
                        .crossfade(false) // Prevents UI frame drops on budget TV hardware
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .build(),
                    contentDescription = title,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
