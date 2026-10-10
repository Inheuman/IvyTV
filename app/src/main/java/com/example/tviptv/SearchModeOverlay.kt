package com.example.tviptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import kotlinx.coroutines.delay

private val CardColor = Color(0xFF0D0D0D)
private const val OVERLAY_TIMEOUT_MS = 6000L

/**
 * Full-screen search experience.
 *
 * Layout:
 *   ┌────────────────────────────────────────────────────┐
 *   │  [ read-only display of query ]                     │
 *   │                                                     │
 *   │  ┌──────────────┐    ┌──────────────────────────┐  │
 *   │  │ recents /    │    │  A B C D E F G           │  │
 *   │  │ results      │    │  H I J K L M N           │  │
 *   │  │              │    │  O P Q R S T U           │  │
 *   │  │              │    │  V W X Y Z               │  │
 *   │  │              │    │  SPACE    CLEAR          │  │
 *   │  └──────────────┘    └──────────────────────────┘  │
 *   └────────────────────────────────────────────────────┘
 *
 * Exit: Back button, or 6-second inactivity timeout. Both fade the overlay
 * out and return to the playing channel (nav UI does not reappear).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SearchModeOverlay(
    channels: List<Channel>,
    currentUrl: String,
    recentSearches: List<String>,
    onChannelPicked: (Channel) -> Unit,
    onRecentPicked: (String) -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val listState: LazyListState = rememberLazyListState()
    val searchBarFocus = remember { FocusRequester() }

    // Inactivity timeout — same as the nav UI's auto-hide.
    var lastActivityAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500L)
            if (System.currentTimeMillis() - lastActivityAt >= OVERLAY_TIMEOUT_MS) {
                onClose()
                return@LaunchedEffect
            }
        }
    }

    fun bumpActivity() {
        lastActivityAt = System.currentTimeMillis()
    }

    BackHandler(enabled = true) { onClose() }

    // Initial focus: read-only query display (not the keyboard — user navigates
    // down or right to enter the interactive areas).
    LaunchedEffect(Unit) {
        searchBarFocus.requestWhenReady()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
    ) {
        Column(Modifier.fillMaxSize()) {

            // ── TOP: read-only query display ──
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp, vertical = 24.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Surface(
                    onClick = { bumpActivity() },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = CardColor,
                        contentColor = Color.White,
                        focusedContainerColor = CardColor,
                        focusedContentColor = Color.White,
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border.None,
                        focusedBorder = Border(
                            border = BorderStroke(2.dp, Color.White),
                            shape = RoundedCornerShape(50)
                        )
                    ),
                    modifier = Modifier
                        .width(520.dp)
                        .height(52.dp)
                        .focusRequester(searchBarFocus)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                        }
                        .onFocusChanged { if (it.isFocused) bumpActivity() }
                ) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = if (query.isEmpty()) "Search channels…" else query,
                            color = if (query.isEmpty())
                                Color.White.copy(alpha = 0.5f)
                            else Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // ── MIDDLE: left column (recents/results) + right column (keyboard) ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.Top
            ) {
                // LEFT: list
                Box(
                    Modifier
                        .weight(1f)
                        .height(360.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(CardColor)
                ) {
                    val isShowingRecents = query.isEmpty() && recentSearches.isNotEmpty()
                    val isShowingResults = query.isNotEmpty()

                    val itemsList: List<Channel> = when {
                        isShowingRecents -> recentSearches.mapNotNull { url ->
                            channels.firstOrNull { it.url == url }
                        }
                        isShowingResults -> channels.filter {
                            it.name.contains(query, ignoreCase = true) ||
                                    it.group.contains(query, ignoreCase = true)
                        }.take(20)
                        else -> emptyList()
                    }

                    when {
                        isShowingRecents || isShowingResults -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isShowingRecents) {
                                    item(key = "__recent_header__") {
                                        Text(
                                            text = "Recent",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFF888888),
                                            modifier = Modifier.padding(
                                                start = 12.dp, top = 4.dp, bottom = 4.dp
                                            )
                                        )
                                    }
                                }

                                items(itemsList, key = { it.url }) { ch ->
                                    SearchListItem(
                                        channel = ch,
                                        isSelected = ch.url == currentUrl,
                                        onClick = {
                                            bumpActivity()
                                            if (isShowingRecents) {
                                                onRecentPicked(ch.url)
                                            } else {
                                                onChannelPicked(ch)
                                            }
                                        },
                                        onAnyInteraction = { bumpActivity() },
                                        onReturnToList = { /* handled by grid */ }
                                    )
                                }
                            }
                        }
                        else -> {
                            // Empty state
                            Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Start typing to search",
                                    fontSize = 15.sp,
                                    color = Color.White.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }
                }

                // RIGHT: on-screen keyboard
                KeyboardGrid(
                    onKey = { ch ->
                        bumpActivity()
                        if (query.length < 40) query += ch
                    },
                    onSpace = {
                        bumpActivity()
                        if (query.isNotEmpty() && !query.endsWith(" ")) query += " "
                    },
                    onClear = {
                        bumpActivity()
                        query = ""
                    },
                    onLeftmostLeft = { /* handled by caller focus graph */ },
                )
            }

            Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SearchListItem(
    channel: Channel,
    isSelected: Boolean,
    onClick: () -> Unit,
    onAnyInteraction: () -> Unit,
    onReturnToList: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF1A1A1A),
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(10.dp)
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .onFocusChanged { if (it.isFocused) onAnyInteraction() }
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    channel.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    channel.group,
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isSelected) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(Color.White, RoundedCornerShape(50))
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun KeyboardGrid(
    onKey: (String) -> Unit,
    onSpace: () -> Unit,
    onClear: () -> Unit,
    onLeftmostLeft: () -> Unit,
) {
    // YouTube-TV-ish keyboard layout
    val rows = listOf(
        listOf("A", "B", "C", "D", "E", "F", "G"),
        listOf("H", "I", "J", "K", "L", "M", "N"),
        listOf("O", "P", "Q", "R", "S", "T", "U"),
        listOf("V", "W", "X", "Y", "Z"),
    )

    Column(
        Modifier
            .width(520.dp)
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEach { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                row.forEachIndexed { idx, letter ->
                    KeyboardKey(
                        label = letter,
                        onClick = { onKey(letter) },
                        modifier = if (idx == 0) {
                            // Leftmost column → return to the left list
                            Modifier.focusProperties {
                                left = FocusRequester.Cancel
                            }
                        } else Modifier
                    )
                }
            }
        }

        // Bottom row: SPACE, CLEAR
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KeyboardKey(
                label = "SPACE",
                onClick = onSpace,
                modifier = Modifier
                    .width(240.dp)
                    .focusProperties { left = FocusRequester.Cancel }
            )
            KeyboardKey(
                label = "CLEAR",
                onClick = onClear,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun KeyboardKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF1A1A1A),
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF2A2A2A),
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(10.dp)
            )
        ),
        modifier = modifier.height(48.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
        }
    }
}
