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
    val groupNames = remember(channels) { (listOf("Search", "Recent", "All") + channels.map { it.group }).distinct() }
    fun listFor(g: String) = filterChannels(g, channels, recent, query)

    val savedCtx = remember(groupNames) {
        (prefs.getString("ctx_$pk", null) ?: prefs.getString("ctx_$plIndex", null) ?: "All")
            .let { if (it in groupNames) it else "All" }
    }
    var playingGroup by remember { mutableStateOf(savedCtx) }
    var group by remember { mutableStateOf(savedCtx) }
    var queue by remember { mutableStateOf(listFor(savedCtx)) }
    var panel by remember {
        mutableStateOf(!prefs.contains("lasturl_$pk") && !prefs.contains("lasturl_$plIndex") && !prefs.contains("last_$plIndex"))
    }
    var playingUrl by remember {
        mutableStateOf(
            prefs.getString("lasturl_$pk", null) ?: prefs.getString("lasturl_$plIndex", null)
                ?: channels.getOrNull(prefs.getInt("last_$plIndex", 0))?.url ?: channels[0].url
        )
    }
    var banner by remember { mutableStateOf(false) }
    var previewUrl by remember { mutableStateOf<String?>(null) }
    var ping by remember { mutableIntStateOf(0) }
    var paneFocusPending by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsReturn by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }
    var confirmFromList by remember { mutableStateOf(false) }
    var playerEpoch by remember { mutableIntStateOf(0) }
    val activity = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val root = remember { FocusRequester() }
    val listState = rememberLazyListState()

    // Focus requesters for the three pane columns. Used to route Left/Right
    // deterministically so focus never relies on geometric traversal between columns.
    val playlistColumnFocus = remember { FocusRequester() }
    val listsColumnFocus = remember { FocusRequester() }
    val channelsColumnFocus = remember { FocusRequester() }

    val firstList = remember { listFor(group) }
    val recentKey = if (group == "Recent") recent else null
    val queryKey = if (group == "Search") query else null
    val visible by produceState(firstList, group, recentKey, queryKey, channels) {
        val g = group
        val r = recent
        val q = query
        if (g == "Search") delay(150)
        value = withContext(Dispatchers.Default) { filterChannels(g, channels, r, q) }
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
    LaunchedEffect(deepLink) {
        deepLink?.let { u ->
            if (channels.any { it.url == u }) {
                playingUrl = u; queue = channels; playingGroup = "All"; group = "All"; panel = false
            }
        }
    }

    LaunchedEffect(current.url, ping) { banner = true; delay(3500); banner = false; delay(300); previewUrl = null }
    LaunchedEffect(current.url, panel) { previewUrl = null }
    LaunchedEffect(query) { activity.tryEmit(Unit) }
    LaunchedEffect(settingsOpen) { activity.tryEmit(Unit) }
    LaunchedEffect(panel) {
        if (panel) activity.onStart { emit(Unit) }.collectLatest { delay(3500L); if (!settingsOpen) panel = false }
    }
    LaunchedEffect(panel, group, playingGroup) {
        if (!panel && group != playingGroup) { delay(5000); group = playingGroup }
    }
    LaunchedEffect(group) { listState.scrollToItem(0) }
    LaunchedEffect(panel) {
        if (panel) paneFocusPending = true
        else root.requestWhenReady()
    }
    LaunchedEffect(panel) { if (!panel) { settingsOpen = false; confirmRemove = null } }

    BackHandler(enabled = panel) { panel = false }
    BackHandler(enabled = settingsOpen) { settingsOpen = false; settingsReturn = true }
    BackHandler(enabled = confirmRemove != null) {
        confirmRemove = null
        if (confirmFromList) { confirmFromList = false; settingsOpen = false; settingsReturn = true }
    }

    fun queueNow() = if (queue.any { it.url == current.url }) queue else channels
    fun zap(d: Int) {
        val q = queueNow()
        val i = q.indexOfFirst { it.url == current.url }
        playingUrl = q[(i + d + q.size) % q.size].url
    }
    fun browse(d: Int) {
        val q = queueNow()
        val base = q.indexOfFirst { it.url == previewUrl }.takeIf { it >= 0 } ?: q.indexOfFirst { it.url == current.url }
        previewUrl = q[(base + d + q.size) % q.size].url
    }
    fun switchBy(d: Int) {
        browse(d)
        previewUrl?.let { playingUrl = it }
        previewUrl = null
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

        BufferingOverlay(visible = buffering && !panel)

        if (!panel) {
            Box(
                Modifier.fillMaxSize().focusRequester(root).focusable().onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || panel) return@onKeyEvent false
                    when (e.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (e.nativeKeyEvent.repeatCount == 0) {
                                val target = previewUrl
                                if (banner && target != null && target != current.url) { playingUrl = target; previewUrl = null }
                                else if (banner) panel = true
                                else ping++
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> { if (banner) switchBy(-1); ping++; true }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> { if (banner) switchBy(1); ping++; true }
                        KeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); true }
                        KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); true }
                        KeyEvent.KEYCODE_DPAD_UP -> { if (banner) browse(-1); ping++; true }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { if (banner) browse(1); ping++; true }
                        else -> false
                    }
                }
            )
        }

        AnimatedVisibility(
            visible = banner && !panel,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
            enter = fadeIn(tween(150)), exit = fadeOut(tween(150))
        ) {
            val shown = channels.firstOrNull { it.url == previewUrl } ?: current
            Footer(shown, queueNow().indexOfFirst { it.url == shown.url } + 1, shown.url != current.url, playingGroup)
        }

        AnimatedVisibility(visible = panel, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
            // Which column currently has focus. Updated by each column's onFocusChanged
            // on the LazyColumn modifier. 0=playlists, 1=lists, 2=channels.
            var activeColumn by remember { mutableIntStateOf(2) }

            Row(
                Modifier.fillMaxSize().background(Color.Black)
                    .focusProperties { canFocus = !settingsOpen }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        if (settingsOpen) return@onPreviewKeyEvent false

                        when (e.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                when (activeColumn) {
                                    2 -> {
                                        runCatching { listsColumnFocus.requestFocus() }
                                        activeColumn = 1
                                        true
                                    }
                                    1 -> {
                                        runCatching { playlistColumnFocus.requestFocus() }
                                        activeColumn = 0
                                        true
                                    }
                                    else -> false
                                }
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                when (activeColumn) {
                                    0 -> {
                                        runCatching { listsColumnFocus.requestFocus() }
                                        activeColumn = 1
                                        true
                                    }
                                    1 -> {
                                        runCatching { channelsColumnFocus.requestFocus() }
                                        activeColumn = 2
                                        true
                                    }
                                    else -> false
                                }
                            }
                            else -> false
                        }
                    }
                    .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) activity.tryEmit(Unit); false }
            ) {
                PlaylistColumn(
                    playlists, plIndex,
                    columnFocus = playlistColumnFocus,
                    columnFocusChanged = { if (it) activeColumn = 0 },
                    focusSettings = settingsReturn,
                    settingsFocusDone = { settingsReturn = false },
                    onSelect = onSelectPlaylist, onAdd = onAddPlaylist,
                    onOpenSettings = { settingsOpen = true },
                    onAskRemove = { i -> confirmRemove = i; confirmFromList = true; settingsOpen = true }
                )
                ListsColumn(
                    groupNames, group,
                    columnFocus = listsColumnFocus,
                    columnFocusChanged = { if (it) activeColumn = 1 },
                    autoFocusSelected = false,
                    onSelect = { group = it }
                )
                ChannelsColumn(
                    group = group, query = query, onQuery = { query = it },
                    visible = visible, currentUrl = current.url,
                    columnFocus = channelsColumnFocus,
                    columnFocusChanged = { if (it) activeColumn = 2 },
                    listState = listState,
                    focusCurrent = paneFocusPending,
                    onFocusDone = { paneFocusPending = false },
                    onPick = { ch ->
                        playingUrl = ch.url
                        queue = visible
                        playingGroup = group
                        prefs.edit().putString("ctx_$pk", if (group == "Search") "All" else group).apply()
                        panel = false
                    }
                )
                InfoColumn()
            }
        }

        AnimatedVisibility(visible = settingsOpen, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
            SettingsWindow(
                prefs, playlists, plIndex, confirmRemove,
                onRefresh = onRefresh,
                onEdit = { onEditPlaylist(plIndex) },
                onAskRemove = { confirmRemove = it },
                onCancel = {
                    confirmRemove = null
                    if (confirmFromList) { confirmFromList = false; settingsOpen = false; settingsReturn = true }
                },
                onConfirm = { i -> confirmRemove = null; confirmFromList = false; settingsOpen = false; onRemovePlaylist(i) },
                onClose = { settingsOpen = false; settingsReturn = true },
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
