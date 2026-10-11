package com.example.tviptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import kotlinx.coroutines.delay

private val SearchOverlayCard = Color(0xFF0D0D0D)
private const val OVERLAY_TIMEOUT_MS = 6000L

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
    val queryBarFocus = remember { FocusRequester() }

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

    LaunchedEffect(Unit) {
        queryBarFocus.requestWhenReady()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
    ) {
        Column(Modifier.fillMaxSize()) {

            // ── TOP: read-only query bar (slides down) ──
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(
                    animationSpec = tween(300, delayMillis = 0, easing = FastOutSlowInEasing)
                ) + slideInVertically(
                    animationSpec = tween(300, delayMillis = 0, easing = FastOutSlowInEasing),
                    initialOffsetY = { -it }
                )
            ) {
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
                            containerColor = SearchOverlayCard,
                            contentColor = Color.White,
                            focusedContainerColor = SearchOverlayCard,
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
                            .focusRequester(queryBarFocus)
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
            }

            // ── MIDDLE: left list + right QWERTY keyboard ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.Top
            ) {
                // LEFT: list
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn(
                        animationSpec = tween(300, delayMillis = 80, easing = FastOutSlowInEasing)
                    ) + slideInHorizontally(
                        animationSpec = tween(300, delayMillis = 80, easing = FastOutSlowInEasing),
                        initialOffsetX = { -it / 3 }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(360.dp)
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(24.dp))
                            .background(SearchOverlayCard)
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
                                        SearchOverlayItem(
                                            channel = ch,
                                            isSelected = ch.url == currentUrl,
                                            onClick = {
                                                bumpActivity()
                                                if (isShowingRecents) onRecentPicked(ch.url)
                                                else onChannelPicked(ch)
                                            },
                                            onFocus = { bumpActivity() }
                                        )
                                    }
                                }
                            }
                            else -> {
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
                }

                // RIGHT: QWERTY keyboard
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn(
                        animationSpec = tween(300, delayMillis = 80, easing = FastOutSlowInEasing)
                    ) + slideInHorizontally(
                        animationSpec = tween(300, delayMillis = 80, easing = FastOutSlowInEasing),
                        initialOffsetX = { it / 3 }
                    ),
                    modifier = Modifier.width(680.dp)
                ) {
                    QwertyKeyboard(
                        onKey = {
                            bumpActivity()
                            if (query.length < 40) query += it
                        },
                        onSpace = {
                            bumpActivity()
                            if (query.isNotEmpty() && !query.endsWith(" ")) query += " "
                        },
                        onClear = {
                            bumpActivity()
                            query = ""
                        }
                    )
                }
            }

            Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SearchOverlayItem(
    channel: Channel,
    isSelected: Boolean,
    onClick: () -> Unit,
    onFocus: () -> Unit,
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
            .onFocusChanged { if (it.isFocused) onFocus() }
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

/**
 * QWERTY keyboard grid.
 *
 * Row 1: Q W E R T Y U I O P
 * Row 2: A S D F G H J K L       (offset with leading spacer)
 * Row 3: Z X C V B N M           (offset with leading spacer)
 * Row 4: SPACE            CLEAR
 *
 * 10-column grid. Rows 2 and 3 have leading spacers to stagger the layout
 * like a real keyboard.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun QwertyKeyboard(
    onKey: (String) -> Unit,
    onSpace: () -> Unit,
    onClear: () -> Unit,
) {
    val columns = 10

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: QWERTYUIOP (10 keys)
        val row1 = listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            row1.forEachIndexed { idx, letter ->
                KeyboardKey(
                    label = letter,
                    onClick = { onKey(letter) },
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (idx == 0) {
                                Modifier.focusProperties { left = FocusRequester.Cancel }
                            } else Modifier
                        )
                )
            }
        }

        // Row 2: ASDFGHJKL (9 keys, offset by 0.5 column)
        val row2 = listOf("A", "S", "D", "F", "G", "H", "J", "K", "L")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(0.5f))  // leading offset
            row2.forEachIndexed { idx, letter ->
                KeyboardKey(
                    label = letter,
                    onClick = { onKey(letter) },
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (idx == 0) {
                                Modifier.focusProperties { left = FocusRequester.Cancel }
                            } else Modifier
                        )
                )
            }
            Spacer(Modifier.weight(0.5f))  // trailing balance
        }

        // Row 3: ZXCVBNM (7 keys, offset by 1.5 columns)
        val row3 = listOf("Z", "X", "C", "V", "B", "N", "M")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(1.5f))  // leading offset
            row3.forEachIndexed { idx, letter ->
                KeyboardKey(
                    label = letter,
                    onClick = { onKey(letter) },
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (idx == 0) {
                                Modifier.focusProperties { left = FocusRequester.Cancel }
                            } else Modifier
                        )
                )
            }
            Spacer(Modifier.weight(1.5f))  // trailing balance
        }

        // Row 4: SPACE + CLEAR
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KeyboardKey(
                label = "SPACE",
                onClick = onSpace,
                modifier = Modifier
                    .weight(6f)
                    .focusProperties { left = FocusRequester.Cancel }
            )
            KeyboardKey(
                label = "CLEAR",
                onClick = onClear,
                modifier = Modifier.weight(4f)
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
        modifier = modifier.height(52.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
        }
    }
}
