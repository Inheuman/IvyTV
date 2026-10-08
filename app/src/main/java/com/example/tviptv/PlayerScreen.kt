package com.example.tviptv

import android.content.SharedPreferences
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(
    channels: List<Channel>, prefs: SharedPreferences, plIndex: Int, playlists: List<Playlist>, deepLink: String?,
    onSelectPlaylist: (Int) -> Unit, onAddPlaylist: () -> Unit, onRemovePlaylist: (Int) -> Unit,
    onEditPlaylist: (Int) -> Unit, onRefresh: suspend () -> Boolean
) {
    if (channels.isEmpty()) return

    val pk = remember { (playlists.getOrNull(plIndex)?.url ?: "").hashCode() }
    var recent by remember { mutableStateOf(prefs.getString("recent", "")!!.split("\n").filter { it.isNotBlank() }) }
    var query by remember { mutableStateOf("") }
    val groupNames = remember(channels) {
        (listOf("Favorites", "Recent", "All") + channels.map { it.group }).distinct()
    }
    fun listFor(g: String) = filterChannels(g, channels, recent, query)

    val savedCtx = remember(groupNames) {
        (prefs.getString("ctx_$pk", null) ?: prefs.getString("ctx_$plIndex", null) ?: "All")
            .let { if (it in groupNames) it else "All" }
    }
    var playingGroup by remember { mutableStateOf(savedCtx) }
    var group by remember { mutableStateOf(savedCtx) }
    var queue by remember { mutableStateOf(listFor(savedCtx)) }

    var playingUrl by remember {
        mutableStateOf(
            prefs.getString("lasturl_$pk", null) ?: prefs.getString("lasturl_$plIndex", null)
                ?: channels.getOrNull(prefs.getInt("last_$plIndex", 0))?.url ?: channels[0].url
        )
    }

    var favs by remember { mutableStateOf(prefs.getStringSet("favs", emptySet())!!.toSet()) }

    var railOpen by remember { mutableStateOf(false) }
    var railFocusTrigger by remember { mutableStateOf(false) }
    var searchFocusPending by remember { mutableStateOf(false) }
    var previewUrl by remember { mutableStateOf<String?>(null) }
    var ping by remember { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }
    var confirmFromList by remember { mutableStateOf(false) }
    var playerEpoch by remember { mutableIntStateOf(0) }
    val activity = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val root = remember { FocusRequester() }
    val railFocus = remember { FocusRequester() }
    val chipsFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    val recentKey = if (group == "Recent") recent else null
    val queryKey = if (group == "Favorites") favs else query
    val visible by produceState<List<Channel>>(emptyList(), group, recentKey, queryKey, favs, channels) {
        val g = group
        val r = recent
        val q = query
        if (g == "Search") delay(150)
        value = withContext(Dispatchers.Default) { filterChannels(g, channels, r, q, favs) }
    }
    val current = remember(playingUrl, channels) {
        channels.firstOrNull { it.url == playingUrl } ?: channels.first()
    }

    // ---- playback ----
    val (player, retries) = rememberAppPlayer(playerEpoch)

    var buffering by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        var hideJob: Job? = null
        val scope = CoroutineScope(Dispatchers.Main)
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_BUFFERING) {
                    hideJob?.cancel()
                    buffering = true
                } else if (state == Player.STATE_READY && buffering) {
                    hideJob?.cancel()
                    hideJob = scope.launch {
                        delay(400)
                        buffering = false
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            hideJob?.cancel()
            player.removeListener(listener)
        }
    }

    var switching by remember { mutableStateOf(false) }
    LaunchedEffect(current.url) {
        switching = true
        delay(200)
        switching = false
    }

    val lastUrl = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(current.url, player) {
        retries[0] = 0
        val rapid = lastUrl[0] == current.url
        lastUrl[0] = current.url
        if (rapid) delay(200)
        player.setMediaItem(MediaItem.fromUri(current.url))
        player.prepare()
        player.play()
        recent = (listOf(current.url) + recent.filter { it != current.url }).take(30)
        prefs.edit().putString("lasturl_$pk", current.url).putString("recent", recent.joinToString("\n")).apply()
    }
    LaunchedEffect(current.url, groupNames) {
        if (current.group in groupNames && playingGroup != current.group) {
            playingGroup = current.group
            queue = filterChannels(current.group, channels, recent, "")
            prefs.edit().putString("ctx_$pk", current.group).apply()
        }
    }
    HomeRowsEffect(channels, recent)

    LaunchedEffect(query) { activity.tryEmit(Unit) }
    LaunchedEffect(settingsOpen) { activity.tryEmit(Unit) }
    LaunchedEffect(railOpen) {
        if (railOpen) activity.onStart { emit(Unit) }.collectLatest {
            delay(4500L)
            if (!settingsOpen) railOpen = false
        }
    }
    LaunchedEffect(railOpen) {
        if (railOpen) railFocusTrigger = true
        else root.requestWhenReady()
    }
    LaunchedEffect(group) { listState.scrollToItem(0) }
    LaunchedEffect(railOpen) { if (!railOpen) { settingsOpen = false; confirmRemove = null } }
    LaunchedEffect(deepLink) {
        deepLink?.let { u ->
            if (channels.any { it.url == u }) {
                playingUrl = u; queue = channels; playingGroup = "All"; group = "All"; railOpen = false
            }
        }
    }

    BackHandler(enabled = railOpen) { railOpen = false }
    BackHandler(enabled = settingsOpen) { settingsOpen = false }
    BackHandler(enabled = confirmRemove != null) {
        confirmRemove = null
        if (confirmFromList) { confirmFromList = false; settingsOpen = false }
    }

    fun queueNow() = if (queue.any { it.url == current.url }) queue else channels
    fun zap(d: Int) {
        val q = queueNow()
        val i = q.indexOfFirst { it.url == current.url }
        playingUrl = q[(i + d + q.size) % q.size].url
    }
    fun toggleFav(url: String) {
        val n = if (url in favs) favs - url else favs + url
        prefs.edit().putStringSet("favs", n).apply()
        favs = n
    }

    Box(Modifier.fillMaxSize()) {
        VideoSurface(player)

        AnimatedVisibility(
            visible = switching,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)))
        }

        BufferingOverlay(visible = buffering && !railOpen)

        AnimatedVisibility(
            visible = railOpen,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            ClockText(Modifier.padding(horizontal = 32.dp, vertical = 24.dp))
        }

        // Overlay: top row (gear + search), video spacer, channel rail, chips.
        AnimatedVisibility(
            visible = railOpen,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .focusProperties { canFocus = !settingsOpen }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        if (settingsOpen) return@onPreviewKeyEvent false
                        activity.tryEmit(Unit)
                        false
                    }
            ) {
                // Top: settings gear (left) + search bar (center).
                SearchBar(
                    query = query,
                    onQuery = { query = it; if (group != "Search") group = "Search" },
                    onOpenSettings = { settingsOpen = true },
                    searchFocus = searchFocus,
                    settingsFocus = settingsFocus,
                    autoFocus = searchFocusPending,
                    onFocusChanged = { if (it) searchFocusPending = false }
                )

                // Spacer absorbs the video area so the rail and chips sit at the bottom.
                Box(Modifier.weight(1f).fillMaxWidth())

                // Bottom stack: channel rail directly above group chips.
                Column(
                    Modifier.fillMaxWidth()
                ) {
                    ChannelRail(
                        channels = visible,
                        currentUrl = current.url,
                        previewUrl = previewUrl,
                        favs = favs,
                        listState = listState,
                        railFocus = railFocus,
                        focusCurrentTrigger = railFocusTrigger,
                        onFocusDone = { railFocusTrigger = false },
                        onPreview = { ch -> previewUrl = ch.url },
                        onCommit = { ch ->
                            playingUrl = ch.url
                            queue = visible
                            playingGroup = group
                            prefs.edit().putString("ctx_$pk", if (group == "Search") "All" else group).apply()
                            previewUrl = null
                            railOpen = false
                        },
                        onFavToggle = { ch -> toggleFav(ch.url) }
                    )

                    GroupChips(
                        groupNames = groupNames,
                        group = group,
                        favCount = favs.size,
                        onSelect = { g -> group = g; previewUrl = null },
                        firstChipFocus = chipsFocus,
                        onAnyFocus = { }
                    )
                }
            }
        }

        // Watching (rail closed).
        if (!railOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(root)
                    .focusable()
                    .onKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (e.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_MENU,
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (e.nativeKeyEvent.repeatCount == 0) railOpen = true
                                true
                            }
                            KeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); true }
                            KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); true }
                            else -> false
                        }
                    }
            )
        }

        // Settings overlay.
        AnimatedVisibility(
            visible = settingsOpen,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            SettingsWindow(
                prefs, playlists, plIndex, confirmRemove,
                onRefresh = onRefresh,
                onEdit = { onEditPlaylist(plIndex) },
                onAskRemove = { confirmRemove = it },
                onCancel = {
                    confirmRemove = null
                    if (confirmFromList) { confirmFromList = false; settingsOpen = false }
                },
                onConfirm = { i ->
                    confirmRemove = null
                    confirmFromList = false
                    settingsOpen = false
                    onRemovePlaylist(i)
                },
                onClose = { settingsOpen = false },
                onPlayerSettingsChanged = { playerEpoch++ }
            )
        }
    }
}

@Composable
private fun Footer(shown: Channel, num: Int, previewing: Boolean, playingGroup: String) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        M3Text("$num", fontSize = 28.sp, modifier = Modifier.padding(end = 20.dp), color = Color.White)
        M3Text(shown.name, fontSize = 24.sp, modifier = Modifier.weight(1f), color = Color.White)
        M3Text(
            if (previewing) "OK to watch" else playingGroup,
            fontSize = 14.sp, color = Color.Gray, modifier = Modifier.padding(end = 16.dp)
        )
    }
}
