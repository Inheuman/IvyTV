package com.example.tviptv

import android.content.SharedPreferences
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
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

private const val OVERLAY_REOPEN_GRACE_MS = 2000L
private const val CONTROLS_HIDE_DELAY_MS = 3000L

private val UiFadeSpec = tween<Float>(
    durationMillis = 320,
    easing = FastOutSlowInEasing
)

private val ControlsFadeSpec = tween<Float>(
    durationMillis = 200,
    easing = FastOutSlowInEasing
)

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
    onExitApp: () -> Unit,
) {
    if (channels.isEmpty()) return

    val pk = remember { (playlists.getOrNull(plIndex)?.url ?: "").hashCode() }

    var recent by remember {
        mutableStateOf(
            prefs.getString("recent", "")!!.split("\n").filter { it.isNotBlank() }
        )
    }
    var recentSearches by remember {
        mutableStateOf(
            prefs.getString("recent_searches", "")
                ?.split("\n")
                ?.filter { it.isNotBlank() }
                ?: emptyList()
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

    var railOpen by remember { mutableStateOf(false) }
    var searchModeOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }
    var confirmFromList by remember { mutableStateOf(false) }
    var exitConfirmOpen by remember { mutableStateOf(false) }
    var playerEpoch by remember { mutableIntStateOf(0) }

    // Player controls (back button + play/pause indicator) shown on D-pad activity.
    var controlsVisible by remember { mutableStateOf(false) }
    var lastControlActivityAt by remember { mutableLongStateOf(0L) }

    // Manual pause state, toggled by OK on the D-pad while watching.
    var manualPaused by remember { mutableStateOf(false) }

    val channelRowState = rememberLazyListState()
    var lastFocusedUrl by remember { mutableStateOf<String?>(null) }
    var lastClosedAt by remember { mutableLongStateOf(0L) }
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

    LaunchedEffect(current.url) {
        LastChannelStore.save(prefs, current)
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

    // Pause the player whenever any overlay is on top. Resume when all are closed,
    // unless the user explicitly paused via OK.
    LaunchedEffect(railOpen, searchModeOpen, settingsOpen, exitConfirmOpen) {
        val overlayOnTop = railOpen || searchModeOpen || settingsOpen || exitConfirmOpen
        if (overlayOnTop) {
            player.pause()
        } else {
            if (!manualPaused) player.play()
        }
    }

    // Toggle play/pause when manualPaused changes.
    LaunchedEffect(manualPaused) {
        val overlayOnTop = railOpen || searchModeOpen || settingsOpen || exitConfirmOpen
        if (!overlayOnTop) {
            if (manualPaused) player.pause() else player.play()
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
        manualPaused = false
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

    LaunchedEffect(railOpen) {
        if (railOpen) {
            activity.onStart { emit(Unit) }.collectLatest {
                delay(6000L)
                if (!settingsOpen && !exitConfirmOpen) railOpen = false
            }
        }
    }

    LaunchedEffect(railOpen) {
        if (!railOpen) {
            root.requestWhenReady()
            settingsOpen = false
            confirmRemove = null
            exitConfirmOpen = false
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
                searchModeOpen = false
            }
        }
    }

    // Back behavior is state-dependent. See behavior map in the design.
    BackHandler(enabled = exitConfirmOpen) { exitConfirmOpen = false }
    BackHandler(enabled = confirmRemove != null) {
        confirmRemove = null
        if (confirmFromList) {
            confirmFromList = false
            settingsOpen = false
        }
    }
    BackHandler(enabled = settingsOpen && !exitConfirmOpen) { settingsOpen = false }
    BackHandler(enabled = searchModeOpen && !settingsOpen) { searchModeOpen = false }
    BackHandler(enabled = railOpen && !searchModeOpen && !settingsOpen) {
        exitConfirmOpen = true
    }
    BackHandler(enabled = !railOpen && !searchModeOpen && !settingsOpen) {
        // Back on the player opens the nav UI.
        railOpen = true
    }

    fun toggleFav(url: String) {
        val n = if (url in favs) favs - url else favs + url
        prefs.edit().putStringSet("favs", n).apply()
        favs = n
    }

    fun addRecentSearch(url: String) {
        val updated = (listOf(url) + recentSearches.filter { it != url }).take(4)
        recentSearches = updated
        prefs.edit().putString("recent_searches", updated.joinToString("\n")).apply()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {

        VideoSurface(player)

        BufferingOverlay(visible = buffering && !railOpen && !searchModeOpen && !settingsOpen)

        // Player controls overlay — back button + pause indicator. Fades in on
        // D-pad activity, fades out after 3 s of inactivity.
        AnimatedVisibility(
            visible = controlsVisible && !railOpen && !searchModeOpen && !settingsOpen && !exitConfirmOpen,
            enter = fadeIn(animationSpec = ControlsFadeSpec),
            exit = fadeOut(animationSpec = ControlsFadeSpec),
        ) {
            PlayerControlsOverlay(
                paused = manualPaused,
                onBackClick = { railOpen = true },
            )
        }

        AnimatedVisibility(
            visible = railOpen && !searchModeOpen,
            enter = fadeIn(animationSpec = UiFadeSpec),
            exit = fadeOut(animationSpec = UiFadeSpec),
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
                recentSearches = recentSearches,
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
                    addRecentSearch(ch.url)
                    prefs.edit()
                        .putString("ctx_$pk", if (group == "Search") "All" else group)
                        .apply()
                    railOpen = false
                },
                onFavToggle = { ch -> toggleFav(ch.url) },
                onPlaylistSelected = { i -> onSelectPlaylist(i) },
                onAddPlaylist = { onAddPlaylist() },
                onOpenSettings = { settingsOpen = true },
                onRecentSearchPicked = { url ->
                    val ch = channels.firstOrNull { it.url == url }
                    if (ch != null) {
                        playingUrl = ch.url
                        queue = channels
                        playingGroup = "All"
                        addRecentSearch(ch.url)
                        railOpen = false
                    }
                },
                onOpenSearchMode = {
                    railOpen = false
                    searchModeOpen = true
                },
                onDismiss = { railOpen = false }
            )
        }

        AnimatedVisibility(
            visible = searchModeOpen,
            enter = fadeIn(animationSpec = UiFadeSpec),
            exit = fadeOut(animationSpec = UiFadeSpec),
            modifier = Modifier.fillMaxSize()
        ) {
            SearchModeOverlay(
                channels = channels,
                currentUrl = current.url,
                recentSearches = recentSearches,
                onChannelPicked = { ch ->
                    playingUrl = ch.url
                    addRecentSearch(ch.url)
                    searchModeOpen = false
                },
                onRecentPicked = { url ->
                    val ch = channels.firstOrNull { it.url == url }
                    if (ch != null) {
                        playingUrl = ch.url
                        addRecentSearch(ch.url)
                    }
                    searchModeOpen = false
                },
                onClose = { searchModeOpen = false }
            )
        }

        // Root key handler — only active when everything is closed.
        if (!railOpen && !searchModeOpen && !settingsOpen && !exitConfirmOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(root)
                    .focusable()
                    .onKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (e.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER -> {
                                if (e.nativeKeyEvent.repeatCount == 0) {
                                    manualPaused = !manualPaused
                                    controlsVisible = true
                                    lastControlActivityAt = System.currentTimeMillis()
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_LEFT,
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                // Any direction shows the controls for a moment; up/down/left/right
                                // also enter the nav UI. The user's remote may send only one event
                                // per press, so we show controls and open the rail on the same press.
                                if (e.nativeKeyEvent.repeatCount == 0) {
                                    controlsVisible = true
                                    lastControlActivityAt = System.currentTimeMillis()
                                    railOpen = true
                                }
                                true
                            }
                            KeyEvent.KEYCODE_MENU -> {
                                if (e.nativeKeyEvent.repeatCount == 0) railOpen = true
                                true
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

        // Exit confirmation dialog. Default focus on Cancel.
        AnimatedVisibility(
            visible = exitConfirmOpen,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
        ) {
            ExitConfirmDialog(
                onCancel = { exitConfirmOpen = false },
                onConfirm = {
                    exitConfirmOpen = false
                    onExitApp()
                },
            )
        }
    }
}
