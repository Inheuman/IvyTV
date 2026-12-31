package com.noircipher.ivytv

import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SearchOverlayCard = Surface1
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
    search: SearchState,
    table: ChannelTable,
    index: SearchIndex?,
    recentSearches: List<String>,
    favs: Set<String>,
    onFavToggle: (Channel) -> Unit,
    onClearRecent: () -> Unit,
    onChannelPicked: (Channel) -> Unit,
    onClose: () -> Unit,
    onListening: (Boolean) -> Unit,
    autoVoice: Boolean = false,
) {
    var query by search.query
    val listState: LazyListState = rememberLazyListState()

    BackHandler(enabled = true) { onClose() }

    val keyboardFocus = search.keyboardFocus
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { search.barFocus.requestWhenReady() }
    val voice = rememberVoiceSearch { spoken -> query = spoken.take(MAX_QUERY) }
    LaunchedEffect(Unit) { if (autoVoice) voice.toggle() } // opened from the mic button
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
            value = asked to withContext(Dispatchers.Default) {
                // The index reads channels out of a table that a playlist refresh can retire and
                // close underneath it. That race is near-impossible but would throw here, and an
                // exception in produceState takes the app down — so it degrades to no results.
                runCatching { index.search(asked, MAX_RESULTS) }.getOrDefault(emptyList())
            }
        }
    }
    val results = found.second
val searching = query.isNotBlank() && found.first != query
val startTyping = stringResource(R.string.search_start)
val searchingLabel = stringResource(R.string.search_searching)
val noMatch = stringResource(R.string.search_no_match)
    val recents = remember(recentSearches, table) { table.withLinks(recentSearches).window(0, 6) }

    fun typeText(s: String) { if (query.length < MAX_QUERY) query += s }
    fun space() { if (query.isNotEmpty() && !query.endsWith(" ")) query += " " }
    fun backspace() { if (query.isNotEmpty()) query = query.dropLast(1) }

    val typing: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = typing@{ e: androidx.compose.ui.input.key.KeyEvent ->
        if (e.type != KeyEventType.KeyDown) return@typing false
        val kc = e.nativeKeyEvent.keyCode
        when (kc) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { typeText(('0' + (kc - KeyEvent.KEYCODE_0)).toString()); true }
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> { typeText(('A' + (kc - KeyEvent.KEYCODE_A)).toString()); true }
            KeyEvent.KEYCODE_SPACE -> { space(); true }
            KeyEvent.KEYCODE_DEL -> { backspace(); true }
            else -> false
        }
    }
    SideEffect {
        search.listening = voice.listening
        search.onVoice = { voice.toggle() }
        search.onTyping = typing
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent(typing)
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
                // Room for the shared search bar, which PlayerScreen draws on top.
                Spacer(Modifier.height(SearchBarSpec.Height))
            }

            Row(
                Modifier
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.Xl),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    Modifier
                        .weight(2f)
                        .height(380.dp)
                        .clip(RoundedCornerShape(Corner.Large))
                        .background(SearchOverlayCard)
                ) {
                    val showingRecents = query.isBlank() && recents.isNotEmpty()
                    val shown: List<Channel> = if (showingRecents) recents else results

                    when {
                        query.isBlank() && recents.isEmpty() -> CenteredHint(startTyping)
                        searching && results.isEmpty() -> CenteredHint(searchingLabel)
                        query.isNotBlank() && results.isEmpty() -> CenteredHint(String.format(noMatch, query.trim()))
                        else -> LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(Space.M),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            item(key = "__header__") {
                                Text(
    text = when {
        showingRecents -> stringResource(R.string.nav_recent)
        searching -> searchingLabel
        results.size >= MAX_RESULTS -> stringResource(R.string.search_many_results, MAX_RESULTS)
        else -> pluralStringResource(R.plurals.search_results, results.size, results.size)
    },
    fontSize = TextSize.Label,
    fontWeight = FontWeight.Medium,
    color = TextSecondary,
                                    modifier = Modifier.padding(start = Space.M, top = Space.Xs, bottom = Space.Xs)
                                )
                            }
                            items(shown, key = { it.url }) { ch ->
                                SearchOverlayItem(
                                    channel = ch,

                                    isFavorite = ch.url in favs,
                                    onClick = { onChannelPicked(ch) },
                                    onLongClick = { onFavToggle(ch) },
                                )
                            }
                            if (showingRecents) {
                                item(key = "__clear__") {
                                    KeyboardKey(
    stringResource(R.string.search_clear_recent),
                                        {
                                            // The list goes away, so move focus somewhere that stays.
                                            scope.launch {
                                                keyboardFocus.requestWhenReady()
                                                onClearRecent()
                                            }
                                        },
                                        Modifier.width(160.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(Space.M)) {
                    QwertyKeyboard(
                        firstKeyFocus = keyboardFocus,
                        onKey = { typeText(it) },
                        onSpace = { space() },
                        onBackspace = { backspace() },
                        onClear = { query = "" },
                    )
                    Text(
    voice.status ?: stringResource(R.string.search_hint),
    fontSize = TextSize.Label,
    color = TextSecondary,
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
        Text(text = text, fontSize = TextSize.Title, color = TextSecondary)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SearchOverlayItem(
    channel: Channel,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(Corner.Card)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(Color.Transparent),
        border = focusRingBorder(RoundedCornerShape(Corner.Card)),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
) {
    val tint = androidx.tv.material3.LocalContentColor.current
    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = Space.L),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The channel's logo leads every list in the app; search results are no different.
        if (channel.logo != null) {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(CHANNEL_LOGO_WIDTH_DP.dp / 2, CHANNEL_LOGO_DP.dp / 2).padding(end = Space.M),
            )
        }
        Column(Modifier.weight(1f)) {
                Text(
                    channel.name,
                    fontSize = TextSize.Body,
                    fontWeight = FontWeight.Medium,
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (channel.group.isNotBlank()) {
                    Text(
                        channel.group,
                        fontSize = TextSize.Label,
                        color = tint.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isFavorite) {
                Icon(
                    painterResource(R.drawable.ic_heart_filled),
                    contentDescription = stringResource(R.string.card_favourite),
                    tint = tint,
                    modifier = Modifier.padding(horizontal = Space.S).size(18.dp),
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
            verticalArrangement = Arrangement.spacedBy(Space.S),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Letters first, where the eye and the remote start; the digits have a row of their own below them.
            for (row in listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM", "1234567890")) {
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
                KeyboardKey(stringResource(R.string.keyboard_space), onSpace, Modifier.width(span(6)))
                KeyboardKey(stringResource(R.string.keyboard_delete), onBackspace, Modifier.width(span(2)))
                KeyboardKey(stringResource(R.string.keyboard_clear), onClear, Modifier.width(span(2)))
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
    val shape = RoundedCornerShape(Corner.Card)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(Surface1),
        border = focusRingBorder(shape),
        modifier = modifier.height(50.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = if (label.length > 1) TextSize.Label else TextSize.Title,
                fontWeight = FontWeight.Medium,
                color = androidx.tv.material3.LocalContentColor.current,
                maxLines = 1,
            )
        }
    }
}
