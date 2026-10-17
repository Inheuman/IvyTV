package com.noircipher.ivytv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SearchOverlayCard = Color(0xFF0D0D0D)
private const val MAX_QUERY = 40
private const val MAX_RESULTS = 60

/**
 * Full-screen search. It never closes on its own — only Back or picking a channel leaves it.
 *
 * Typing works from the on-screen keyboard and from a remote's number / letter / delete keys. Results are
 * ranked by [SearchIndex]; with an empty query the list shows the channels picked from here most recently
 * ([recentSearches] holds their URLs, newest first).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SearchModeOverlay(
    channels: List<Channel>,
    currentUrl: String,
    recentSearches: List<String>,
    onChannelPicked: (Channel) -> Unit,
    onClose: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val listState: LazyListState = rememberLazyListState()
    val queryBarFocus = remember { FocusRequester() }

    BackHandler(enabled = true) { onClose() }

    LaunchedEffect(Unit) { queryBarFocus.requestWhenReady() }
    LaunchedEffect(query) { listState.scrollToItem(0) }

    val index = remember(channels) { SearchIndex(channels) }
    val results by produceState(initialValue = emptyList<Channel>(), query, index) {
        value = if (query.isBlank()) emptyList()
        else withContext(Dispatchers.Default) { index.search(query, MAX_RESULTS) }
    }
    val recents = remember(recentSearches, channels) {
        val byUrl = channels.associateBy { it.url }
        recentSearches.mapNotNull { byUrl[it] }
    }

    fun typeText(s: String) { if (query.length < MAX_QUERY) query += s }
    fun space() { if (query.isNotEmpty() && !query.endsWith(" ")) query += " " }
    fun backspace() { if (query.isNotEmpty()) query = query.dropLast(1) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val kc = e.nativeKeyEvent.keyCode
                when (kc) {
                    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { typeText(('0' + (kc - KeyEvent.KEYCODE_0)).toString()); true }
                    in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> { typeText(('A' + (kc - KeyEvent.KEYCODE_A)).toString()); true }
                    KeyEvent.KEYCODE_SPACE -> { space(); true }
                    KeyEvent.KEYCODE_DEL -> { backspace(); true }
                    else -> false
                }
            }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = SAFE_H)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Surface(
                    onClick = { },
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
                        .width(560.dp)
                        .height(56.dp)
                        .focusRequester(queryBarFocus)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                        }
                ) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = if (query.isEmpty()) "Search channels…" else query,
                            color = if (query.isEmpty()) Color.White.copy(alpha = 0.5f) else Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    Modifier
                        .weight(2f)
                        .height(380.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(SearchOverlayCard)
                ) {
                    val showingRecents = query.isBlank() && recents.isNotEmpty()
                    val shown: List<Channel> = if (showingRecents) recents else results

                    when {
                        query.isBlank() && recents.isEmpty() -> CenteredHint("Start typing to search")
                        query.isNotBlank() && results.isEmpty() -> CenteredHint("No channels match “${query.trim()}”")
                        else -> LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item(key = "__header__") {
                                Text(
                                    text = when {
                                        showingRecents -> "Recent"
                                        results.size >= MAX_RESULTS -> "$MAX_RESULTS+ results"
                                        results.size == 1 -> "1 result"
                                        else -> "${results.size} results"
                                    },
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFF999999),
                                    modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp)
                                )
                            }
                            items(shown, key = { it.url }) { ch ->
                                SearchOverlayItem(
                                    channel = ch,
                                    isSelected = ch.url == currentUrl,
                                    onClick = { onChannelPicked(ch) },
                                )
                            }
                        }
                    }
                }

                QwertyKeyboard(
                    modifier = Modifier.weight(3f),
                    onKey = { typeText(it) },
                    onSpace = { space() },
                    onBackspace = { backspace() },
                    onClear = { query = "" },
                )
            }

            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun CenteredHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text = text, fontSize = 17.sp, color = Color.White.copy(alpha = 0.5f))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SearchOverlayItem(
    channel: Channel,
    isSelected: Boolean,
    onClick: () -> Unit,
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
            .height(56.dp)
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
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    channel.group,
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isSelected) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(Color.White, RoundedCornerShape(50))
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun QwertyKeyboard(
    onKey: (String) -> Unit,
    onSpace: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        @Composable
        fun letterRow(keys: List<String>, inset: Float) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (inset > 0f) Spacer(Modifier.weight(inset))
                keys.forEach { k ->
                    KeyboardKey(label = k, onClick = { onKey(k) }, modifier = Modifier.weight(1f))
                }
                if (inset > 0f) Spacer(Modifier.weight(inset))
            }
        }

        letterRow(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), 0f)
        letterRow(listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"), 0f)
        letterRow(listOf("A", "S", "D", "F", "G", "H", "J", "K", "L"), 0.5f)
        letterRow(listOf("Z", "X", "C", "V", "B", "N", "M"), 1.5f)

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KeyboardKey(label = "SPACE", onClick = onSpace, modifier = Modifier.weight(5f))
            KeyboardKey(label = "DELETE", onClick = onBackspace, modifier = Modifier.weight(3f))
            KeyboardKey(label = "CLEAR", onClick = onClear, modifier = Modifier.weight(2f))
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
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
        }
    }
}
