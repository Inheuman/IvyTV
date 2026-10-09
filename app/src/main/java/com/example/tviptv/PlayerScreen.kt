package com.example.tviptv

import android.content.SharedPreferences
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long after closing the overlay the user has to reopen it without losing their place. */
private const val OVERLAY_REOPEN_GRACE_MS = 2000L

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(
    channels: List<Channel>,
    prefs: SharedPreferences,
    plIndex: Int,
    playlists: List<Playlist>,
    deepLink: String?,
    onSelectPlaylist: (Int) -> Unit,
    onAddPlaylist: () -> Unit,
    onRemovePlaylist: (Int) -> Unit,
    onEditPlaylist: (Int) -> Unit,
    onRefresh: suspend () -> Boolean,
) {
    if (channels.isEmpty()) return

    val pk = remember { (playlists.getOrNull(plIndex)?.url ?: "").hashCode() }

    var recent by remember {
        mutableStateOf(
            prefs.getString("recent", "")!!.split("\n").filter { it.isNotBlank() }
        )
    }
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
            prefs.getString("lasturl_$pk", null)
                ?: prefs.getString("lasturl_$plIndex", null)
                ?: channels.getOrNull(prefs.getInt("last_$plIndex", 0))?.url
                ?: channels[0].url
        )
    }

    var favs by remember {
        mutableStateOf(prefs.getStringSet("favs", emptySet())!!.toSet())
    }

    // ── Overlay state ──
    var railOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }
    var confirmFromList by remember { mutableStateOf(false) }
    var playerEpoch by remember { mutableIntStateOf(0) }

    // Hoisted so the rail keeps its scroll position across overlay sessions.
    val channelRowState = rememberLazyListState()

    // The URL of the card the user last had focus on, tracked across sessions.
    var lastFocusedUrl by remember { mutableStateOf<String?>(null) }

    // Timestamp of the last close. Used to decide whether the user reopened
    // within the grace window.
    var lastClosedAt by remember { mutableLongStateOf(0L) }

    // The focus target for the current overlay session.
    var overlayFocusTarget by remember { mutableStateOf<String?>(null) }

    val activity = remember {
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
    }
    val root = remember { FocusRequester() }

    val visible by produceState<List<Channel>>(
        emptyList(), group, recent, query, favs, channels
    ) {
        val g = group
        val r = recent
        val q = query
        if (g == "Search") delay(150)
        value = withContext(Dispatchers.Default) {
            filterChannels(g, channels, r, q, favs)
        }
    }

    val current = remember(playingUrl, channels) {
        channels.firstOrNull { it.url == playingUrl } ?: channels.first()
    }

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
        prefs.edit()
            .putString("lasturl_$pk", current.url)
            .putString("recent", recent.joinToString("\n"))
            .apply()
    }

    LaunchedEffect(current.url, groupNames) {
        if (current.group in groupNames && playingGroup != current.group) {
            playingGroup = current.group
            queue = filterChannels(current.group, channels, recent, "")
            prefs.edit().putString("ctx_$pk", current.group).apply()
        }
    }

    HomeRowsEffect(channels, recent)

    // ── Grace timer ──
    // Fires exactly 2 s after the overlay closes, if it's still closed. Cancelled
    // automatically if the user reopens before the timer completes. This is THE
    // reset point: the rail scrolls to the playing card while the overlay is
    // hidden, so on the next open no motion occurs.
    LaunchedEffect(railOpen) {
        if (!railOpen) {
            lastClosedAt = System.currentTimeMillis()
            delay(OVERLAY_REOPEN_GRACE_MS)
            val i = visible.indexOfFirst { it.url == current.url }
            if (i >= 0) {
                withContext(NonCancellable) { channelRowState.scrollToItem(i) }
            }
            overlayFocusTarget = current.url
            lastFocusedUrl = null
        }
    }

    // ── Open-time bookkeeping ──
    // If the user reopened within the grace window, restore the last focused card.
    // If the grace timer already fired, only correct the target if the playing
    // channel changed while the overlay was closed.
    LaunchedEffect(railOpen) {
        if (railOpen) {
            val withinGrace = System.currentTimeMillis() - lastClosedAt < OVERLAY_REOPEN_GRACE_MS
            if (withinGrace) {
                overlayFocusTarget = lastFocusedUrl ?: current.url
            } else if (overlayFocusTarget != current.url) {
                overlayFocusTarget = current.url
            }
        }
    }

    // Auto-dismiss: 6 s idle then close. Overlay reports every key press via
    // onUserActivity, so the timer only counts idle time.
    LaunchedEffect(railOpen) {
        if (railOpen) {
            activity.onStart { emit(Unit) }.collectLatest {
                delay(6000L)
                if (!settingsOpen) railOpen = false
            }
        }
    }
    LaunchedEffect(railOpen) {
        if (!railOpen) root.requestWhenReady()
    }
    LaunchedEffect(railOpen) {
        if (!railOpen) {
            settingsOpen = false
            confirmRemove = null
        }
    }

    LaunchedEffect(deepLink) {
        deepLink?.let { u ->
            if (channels.any { it.url == u }) {
                playingUrl = u
                queue = channels
                playingGroup = "All"
                group = "All"
                railOpen = false
            }
        }
    }

    BackHandler(enabled = railOpen) { railOpen = false }
    BackHandler(enabled = settingsOpen) { settingsOpen = false }
    BackHandler(enabled = confirmRemove != null) {
        confirmRemove = null
        if (confirmFromList) {
            confirmFromList = false
            settingsOpen = false
        }
    }

    fun zap(d: Int) {
        val q = if (queue.any { it.url == current.url }) queue else channels
        val i = q.indexOfFirst { it.url == current.url }
        playingUrl = q[(i + d + q.size) % q.size].url
    }

    fun toggleFav(url: String) {
        val n = if (url in favs) favs - url else favs + url
        prefs.edit().putStringSet("favs", n).apply()
        favs = n
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {

        VideoSurface(player)

        BufferingOverlay(visible = buffering && !railOpen)

        AnimatedVisibility(
            visible = railOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize()
        ) {
            TvNavigationUi(
                channels = visible,
                currentUrl = current.url,
                favs = favs,
                query = query,
                groupNames = groupNames,
                group = group,
                recent = recent,
                playlists = playlists,
                active = plIndex,
                channelRowState = channelRowState,
                initialFocusUrl = overlayFocusTarget,
                onChannelFocused = { url -> lastFocusedUrl = url },
                onUserActivity = { activity.tryEmit(Unit) },
                onQueryChange = { q ->
                    query = q
                    if (group != "Search" && q.isNotBlank()) group = "Search"
                },
                onGroupSelect = { g -> group = g },
                onChannelSelected = { ch ->
                    playingUrl = ch.url
                    queue = visible
                    playingGroup = group
                    prefs.edit()
                        .putString("ctx_$pk", if (group == "Search") "All" else group)
                        .apply()
                    railOpen = false
                },
                onFavToggle = { ch -> toggleFav(ch.url) },
                onPlaylistSelected = { i -> onSelectPlaylist(i) },
                onAddPlaylist = { onAddPlaylist() },
                onOpenSettings = { settingsOpen = true },
                onDismiss = { railOpen = false }
            )
        }

        if (!railOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(root)
                    .focusable()
                    .onKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (e.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_MENU,
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (e.nativeKeyEvent.repeatCount == 0) railOpen = true
                                true
                            }
                            KeyEvent.KEYCODE_CHANNEL_UP -> {
                                zap(-1); true
                            }
                            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                                zap(1); true
                            }
                            else -> false
                        }
                    }
            )
        }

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
                    if (confirmFromList) {
                        confirmFromList = false
                        settingsOpen = false
                    }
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
