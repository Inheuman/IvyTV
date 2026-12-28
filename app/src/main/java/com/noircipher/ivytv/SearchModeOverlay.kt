package com.noircipher.ivytv

import androidx.compose.runtime.DisposableEffect
import android.view.KeyEvent
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.tv.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * ranked by [index] (built off the main thread by the caller, so opening this screen never waits on it); with
 * an empty query the list shows the channels picked from here most recently ([recentSearches] holds their
 * URLs, newest first).
 *
 * The screen appears at once: the black backdrop and the query bar (which sits exactly where the nav UI's
 * search pill is) are there from the first frame, and only the results panel and keyboard fade in.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SearchModeOverlay(
    channels: List<Channel>,
    index: SearchIndex?,
    currentUrl: String,
    recentSearches: List<String>,
    favs: Set<String>,
    onFavToggle: (Channel) -> Unit,
    onClearRecent: () -> Unit,
    onChannelPicked: (Channel) -> Unit,
    onClose: () -> Unit,
    onListening: (Boolean) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val listState: LazyListState = rememberLazyListState()
    val queryBarFocus = remember { FocusRequester() }

    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(150, easing = LinearEasing)) }

    BackHandler(enabled = true) { onClose() }

    val keyboardFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { queryBarFocus.requestWhenReady() }
    val voice = rememberVoiceSearch { spoken -> query = spoken.take(MAX_QUERY) }
    // Mute playback while the microphone is open, and restore it when listening ends or search closes.
    DisposableEffect(voice.listening) {
        onListening(voice.listening)
        onDispose { onListening(false) }
    }
    LaunchedEffect(query) { listState.scrollToItem(0) }

    // The query that was searched last, with its results.
    val found by produceState("" to emptyList<Channel>(), query, index) {
        val asked = query
        if (asked.isBlank()) {
            value = "" to emptyList()
        } else if (index != null) {
            delay(100) // wait for a pause in typing
            value = asked to withContext(Dispatchers.Default) { index.search(asked, MAX_RESULTS) }
        }
    }
    val results = found.second
    val searching = query.isNotBlank() && found.first != query
    val recents = remember(recentSearches, channels) {
        val byUrl = channels.associateBy { it.url }
        recentSearches.mapNotNull { byUrl[it] }.take(6)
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
                    .padding(vertical = SearchBarSpec.VerticalMargin),
                contentAlignment = Alignment.TopCenter
            ) {
                SearchBar(
                    text = query,
                    onClick = { voice.toggle() },
                    placeholder = if (voice.listening) "Listening…" else "Press OK to speak",
                    modifier = Modifier
                        .focusRequester(queryBarFocus)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                            down = keyboardFocus
                        },
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = reveal.value },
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
                        searching && results.isEmpty() -> CenteredHint("Searching\u2026")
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
                                        searching -> "Searching\u2026"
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
                                    showGroup = !showingRecents,
                                    isFavorite = ch.url in favs,
                                    onClick = { onChannelPicked(ch) },
                                    onLongClick = { onFavToggle(ch) },
                                )
                            }
                            if (showingRecents) {
                                item(key = "__clear__") {
                                    KeyboardKey(
                                        "Clear recent",
                                        {
                                            // The list goes away, so move focus somewhere that stays.
                                            scope.launch {
                                                keyboardFocus.requestWhenReady()
                                                onClearRecent()
                                            }
                                        },
                                        Modifier.fillMaxWidth(),
                                    )
                                }
                                        },
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                    ) { Text("Clear recent", fontSize = 15.sp, color = LocalContentColor.current) }
                                }
                            }
                        }
                    }
                }

                Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    QwertyKeyboard(
                        firstKeyFocus = keyboardFocus,
                        onKey = { typeText(it) },
                        onSpace = { space() },
                        onBackspace = { backspace() },
                        onClear = { query = "" },
                    )
                    Text(
                        voice.status ?: "Hold OK on a channel to add or remove a favourite",
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.6f),
                    )
                }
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
    isFavorite: Boolean,
    showGroup: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = focusRingColors(
            container = Color.Transparent,
            focusedContainer = Color(0xFF1A1A1A),
        ),
        border = focusRingBorder(RoundedCornerShape(10.dp)),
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
                if (showGroup) {
                    Text(
                        channel.group,
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isFavorite) {
                Icon(
                    painterResource(R.drawable.ic_heart_filled),
                    contentDescription = "Favourite",
                    tint = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp).size(18.dp),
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

/** Every key is the same width (a tenth of the top row) and each row is centred. */
@Composable
private fun QwertyKeyboard(
    firstKeyFocus: FocusRequester,
    onKey: (String) -> Unit,
    onSpace: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 6.dp
        val unit = (maxWidth - gap * 9) / 10
        fun span(keys: Int) = unit * keys + gap * (keys - 1)

        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            for (row in listOf("1234567890", "QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { c ->
                        KeyboardKey(
                            label = c.toString(),
                            onClick = { onKey(c.toString()) },
                            modifier = Modifier
                                .width(unit)
                                .then(if (c == 'Q') Modifier.focusRequester(firstKeyFocus) else Modifier),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                KeyboardKey("SPACE", onSpace, Modifier.width(span(6)))
                KeyboardKey("DELETE", onBackspace, Modifier.width(span(2)))
                KeyboardKey("CLEAR", onClear, Modifier.width(span(2)))
            }
        }
    }
}

@Composable
private fun KeyboardKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = focusRingColors(container = Color(0xFF1A1A1A), focusedContainer = Color(0xFF2A2A2A)),
        border = focusRingBorder(shape),
        modifier = modifier.height(50.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = if (label.length > 1) 14.sp else 18.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}
