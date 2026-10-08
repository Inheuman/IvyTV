package com.example.tviptv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Multi-Pane Column Navigation for IvyTV.
 * Highlights cards immediately when focus changes via D-Pad.
 */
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
    
    val categoryListState = rememberLazyListState()
    val channelListState = rememberLazyListState()

    val categoryFocusRequesters = remember(categories.size) {
        List(categories.size) { FocusRequester() }
    }
    val channelFocusRequesters = remember(channels.size) {
        List(channels.size) { FocusRequester() }
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Column 1: Category Pane
        PaneColumnContainer(
            title = "Categories",
            isActiveColumn = activeFocusedColumn == 0,
            modifier = Modifier
                .weight(0.35f)
                .fillMaxHeight()
        ) {
            LazyColumn(
                state = categoryListState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(
                    items = categories,
                    key = { index, category -> "cat_${index}_$category" }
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
                            .focusRequester(focusRequester)
                            .focusProperties {
                                if (channels.isNotEmpty()) {
                                    right = channelFocusRequesters.getOrNull(selectedChannelIndex.coerceIn(0, channels.size - 1))
                                        ?: channelFocusRequesters.firstOrNull()
                                        ?: FocusRequester.Default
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
                LazyColumn(
                    state = channelListState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = channels,
                        key = { _, channel -> channel.id }
                    ) { index, channel ->
                        val isSelected = index == selectedChannelIndex
                        val focusRequester = channelFocusRequesters.getOrNull(index) ?: remember { FocusRequester() }

                        PaneItemCard(
                            title = channel.name,
                            subtitle = channel.streamUrl,
                            isSelected = isSelected,
                            onFocused = {
                                activeFocusedColumn = 1
                            },
                            onClick = {
                                onChannelSelected(channel)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .focusProperties {
                                    left = categoryFocusRequesters.getOrNull(selectedCategoryIndex.coerceIn(0, categories.size - 1))
                                        ?: categoryFocusRequesters.firstOrNull()
                                        ?: FocusRequester.Default
                                }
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

@Composable
private fun PaneItemCard(
    title: String,
    isSelected: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    var isFocused by remember { mutableStateOf(false) }

    val cardScale by animateFloatAsState(
        targetValue = if (isFocused) 1.02f else 1.0f,
        label = "cardScale"
    )

    val backgroundColor by animateColorAsState(
        targetValue = when {
            isFocused -> MaterialTheme.colorScheme.primaryContainer
            isSelected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
            else -> MaterialTheme.colorScheme.surface
        },
        label = "cardBackgroundColor"
    )

    val contentColor by animateColorAsState(
        targetValue = when {
            isFocused -> MaterialTheme.colorScheme.onPrimaryContainer
            isSelected -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        },
        label = "cardContentColor"
    )

    val borderStrokeColor by animateColorAsState(
        targetValue = when {
            isFocused -> MaterialTheme.colorScheme.primary
            isSelected -> MaterialTheme.colorScheme.secondary
            else -> Color.Transparent
        },
        label = "cardBorderColor"
    )

    Box(
        modifier = modifier
            .scale(cardScale)
            .onFocusChanged { focusState ->
                isFocused = focusState.isFocused
                if (focusState.isFocused) {
                    onFocused()
                }
            }
            .clip(RoundedCornerShape(8.dp))
            .background(backgroundColor)
            .border(
                width = if (isFocused) 2.dp else if (isSelected) 1.dp else 0.dp,
                color = borderStrokeColor,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Column {
            Text(
                text = title,
                color = contentColor,
                fontWeight = if (isFocused || isSelected) FontWeight.Bold else FontWeight.Normal,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = contentColor.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}