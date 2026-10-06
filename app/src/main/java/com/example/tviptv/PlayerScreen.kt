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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext

/**
 * The playing screen: video, the channel footer, the navigation pane and the settings window.
 * The video layer is a constant sibling underneath; every overlay and the key handling sit above it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(
    channels: List<Channel>, prefs: SharedPreferences, plIndex: Int, playlists: List<Playlist>, deepLink: String?,
    onSelectPlaylist: (Int) -> Unit, onAddPlaylist: () -> Unit, onRemovePlaylist: (Int) -> Unit,
    onEditPlaylist: (Int) -> Unit, onRefresh: suspend () -> Boolean
) {
    // Saved state follows the playlist (not its position in the list).
    val pk = remember { (playlists.getOrNull(plIndex)?.url ?: "").hashCode() }
    var recent by remember { mutableStateOf(prefs.getString("recent", "")!!.split("\n").filter { it.isNotBlank() }) }
    var query by remember { mutableStateOf("") }
    val groupNames = remember(channels) { (listOf("Search", "Recent", "All") + channels.map { it.group }).distinct() }
    fun listFor(g: String) = filterChannels(g, channels, recent, query)

    val savedCtx = remember(groupNames) {
        (prefs.getString("ctx_$pk", null) ?: prefs.getString("ctx_$plIndex", null) ?: "All")
            .let { if (it in groupNames) it else "All" }
    }
    var playingGroup by remember { mutableStateOf(savedCtx) }   // the list the playing channel was picked from
    var group by remember { mutableStateOf(savedCtx) }          // the list shown in the pane
    var queue by remember { mutableStateOf(listFor(savedCtx)) } // what Left/Right/CH+/CH- cycle through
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
    var playerEpoch by remember { mutableIntStateOf(0) }   // bumped when a setting needs a fresh player
    val activity = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val root = remember { FocusRequester() }
    val listState = rememberLazyListState()

    // Filtering runs off the UI thread; search is debounced so typing and the D-pad never wait on it.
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
    val current = remember(playingUrl, channels) { channels.firstOrNull { it.url == playingUrl } ?: channels[0] }

    // ---- playback ----
    val (player, retries) = rememberAppPlayer(playerEpoch)
    val lastSwitch = remember { longArrayOf(0L) }
    LaunchedEffect(current.url, player) {
        retries[0] = 0
        val now = SystemClock.elapsedRealtime()
        val rapid = now - lastSwitch[0] < 400
        lastSwitch[0] = now
        if (rapid) delay(200)   // holding Left/Right: skip the channels you pass over
        player.setMediaItem(MediaItem.fromUri(current.url))
        player.prepare()
        player.play()
        recent = (listOf(current.url) + recent.filter { it != current.url }).take(30)
        prefs.edit().putString("lasturl_$pk", current.url).putString("recent", recent.joinToString("\n")).apply()
    }
    // Keep the playing group in sync with the actual playing channel's group, so the pane
    // always highlights the correct category when opened.
    LaunchedEffect(current.url, groupNames) {
        if (current.group in groupNames && playingGroup != current.group) {
            playingGroup = current.group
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

    // ---- footer and pane timing ----
    LaunchedEffect(current.url, ping) { banner = true; delay(3500); banner = false; delay(300); previewUrl = null }
    LaunchedEffect(current.url, panel) { previewUrl = null }
    // Key presses and typing send a signal (no recomposition); each signal restarts the 3.5 s countdown.
    LaunchedEffect(query) { activity.tryEmit(Unit) }
    LaunchedEffect(settingsOpen) { activity.tryEmit(Unit) }
    LaunchedEffect(panel) {
        if (panel) activity.onStart { emit(Unit) }.collectLatest { delay(3500L); if (!settingsOpen) panel = false }
    }
    // A list you browsed to stays selected for 5 s after the pane is gone, then snaps back to the playing list.
    LaunchedEffect(panel, group, playingGroup) {
        if (!panel && group != playingGroup) { delay(5000); group = playingGroup }
    }
    LaunchedEffect(group) { listState.scrollToItem(0) }
    LaunchedEffect(panel) {
        if (panel) {
            paneFocusPending = true
        } else {
            root.requestWhenReady()
        }
    }
    LaunchedEffect(panel) { if (!panel) { settingsOpen = false; confirmRemove = null } }

    // Back: the most recently registered handler wins.
    BackHandler(enabled = panel) { panel = false }
    BackHandler(enabled = settingsOpen) { settingsOpen = false; settingsReturn = true }
    BackHandler(enabled = confirmRemove != null) {
        confirmRemove = null
        if (confirmFromList) { confirmFromList = false; settingsOpen = false; settingsReturn = true }
    }

    // ---- channel switching ----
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

        // Key handling while watching (the pane has its own focus).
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
            Row(
                Modifier.fillMaxSize().background(Color.Black)
                    .focusProperties { canFocus = !settingsOpen }   // focus stays in the settings window while it is open
                    .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) activity.tryEmit(Unit); false }
                    .onFocusChanged { if (it.hasFocus) { settingsReturn = false } }
            ) {
                PlaylistColumn(
                    playlists, plIndex, focusSettings = settingsReturn,
                    onSelect = onSelectPlaylist, onAdd = onAddPlaylist,
                    onOpenSettings = { settingsOpen = true },
                    onAskRemove = { i -> confirmRemove = i; confirmFromList = true; settingsOpen = true }
                )
                ListsColumn(groupNames, group, autoFocusSelected = false, onSelect = { group = it })
                ChannelsColumn(
                    group = group, query = query, onQuery = { query = it },
                    visible = visible, currentUrl = current.url,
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
                InfoColumn(current)
            }
        }

        // Full-screen settings window over the pane: stays until closed, same fade as the other overlays.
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
        Text("$num", fontSize = 28.sp, modifier = Modifier.padding(end = 20.dp))
        Text(shown.name, fontSize = 24.sp, modifier = Modifier.weight(1f))
        Text(
            if (previewing) "OK to watch" else playingGroup,
            fontSize = 14.sp, color = Color.Gray, modifier = Modifier.padding(end = 16.dp)
        )
    }
}
