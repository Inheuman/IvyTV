package com.noircipher.ivytv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(
    channels: List<Channel>,
    prefs: android.content.SharedPreferences,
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
    val ctx = LocalContext.current

    var currentUrl by remember { mutableStateOf(prefs.getString("lasturl_$plIndex", null)) }
    var group by remember { mutableStateOf(prefs.getString("ctx_$plIndex", "All") ?: "All") }
    var query by remember { mutableStateOf("") }
    var favs by remember { mutableStateOf(prefs.getStringSet("favs", emptySet()) ?: emptySet()) }
    var recent by remember {
        mutableStateOf(
            prefs.getString("recent", "")?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
        )
    }

    var navOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var exitConfirmOpen by remember { mutableStateOf(false) }
    var searchModeOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }
    var epoch by remember { mutableStateOf(0) }

    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val currentChannel = channels.firstOrNull { it.url == currentUrl } ?: channels.firstOrNull()

    // Key presses only reach the handler below if something in this screen has focus. While no overlay is
    // open and the controls are hidden, nothing else does, so the screen keeps one focus target of its own.
    val root = remember { FocusRequester() }
    val overlayOpen = navOpen || settingsOpen || searchModeOpen || exitConfirmOpen
    LaunchedEffect(overlayOpen, controlsVisible) {
        if (!overlayOpen && !controlsVisible) root.requestWhenReady()
    }

    LaunchedEffect(currentChannel) {
        currentChannel?.let {
            LastChannelStore.save(prefs, it)
            prefs.edit().putString("lasturl_$plIndex", it.url).apply()
        }
    }

    LaunchedEffect(currentUrl) {
        val url = currentUrl ?: return@LaunchedEffect
        val updated = (listOf(url) + recent).distinct().take(50)
        if (updated != recent) {
            recent = updated
            prefs.edit().putString("recent", updated.joinToString("\n")).apply()
        }
    }

    val (player, retries) = rememberAppPlayer(epoch)

    LaunchedEffect(currentChannel, player) {
        val ch = currentChannel ?: return@LaunchedEffect
        retries[0] = 0
        val mediaItem = androidx.media3.common.MediaItem.fromUri(ch.url)
        player.setMediaItem(mediaItem)
        player.prepare()
        player.playWhenReady = true
    }

    HomeRowsEffect(channels, recent)

    LaunchedEffect(controlsVisible, lastInteractionTime, navOpen, settingsOpen, searchModeOpen, exitConfirmOpen) {
        if (controlsVisible && !navOpen && !settingsOpen && !searchModeOpen && !exitConfirmOpen) {
            delay(3000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(controlsVisible) {
        if (controlsVisible) lastInteractionTime = System.currentTimeMillis()
    }

    val groupNames = remember(channels) {
        listOf("All", "Favorites", "Recent") + channels.map { it.group }.distinct().sorted()
    }

    val filteredChannels = remember(group, channels, recent, query, favs) {
        filterChannels(group, channels, recent, query, favs)
    }

    val recentSearches = remember(searchModeOpen) {
        prefs.getString("recent_searches", "")
            ?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
    }

    BackHandler(enabled = true) {
        when {
            exitConfirmOpen -> exitConfirmOpen = false
            confirmRemove != null -> confirmRemove = null
            settingsOpen -> settingsOpen = false
            searchModeOpen -> searchModeOpen = false
            navOpen -> navOpen = false
            controlsVisible -> controlsVisible = false
            else -> navOpen = true
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                    val anyOverlayOpen = navOpen || settingsOpen || searchModeOpen || exitConfirmOpen
                    if (anyOverlayOpen) return@onPreviewKeyEvent false

                    val kc = event.nativeKeyEvent.keyCode
                    val isRevealKey = kc == KeyEvent.KEYCODE_DPAD_UP ||
                            kc == KeyEvent.KEYCODE_DPAD_DOWN ||
                            kc == KeyEvent.KEYCODE_DPAD_LEFT ||
                            kc == KeyEvent.KEYCODE_DPAD_RIGHT ||
                            kc == KeyEvent.KEYCODE_DPAD_CENTER ||
                            kc == KeyEvent.KEYCODE_ENTER ||
                            kc == KeyEvent.KEYCODE_NUMPAD_ENTER

                    if (!controlsVisible && isRevealKey) {
                        controlsVisible = true
                        lastInteractionTime = System.currentTimeMillis()
                        return@onPreviewKeyEvent true   // this press only shows the controls
                    }

                    if (controlsVisible) {
                        lastInteractionTime = System.currentTimeMillis()
                        if (kc == KeyEvent.KEYCODE_BACK) {
                            controlsVisible = false
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                }
                .focusRequester(root)
                .focusable()
        ) {
            VideoSurface(exo = player)

            val buffering = player.playbackState == Player.STATE_BUFFERING
            BufferingOverlay(visible = buffering)

            val showControls = controlsVisible &&
                    !navOpen && !settingsOpen && !searchModeOpen && !exitConfirmOpen
            PlayerControlsOverlay(
                visible = showControls,
                paused = !player.playWhenReady,
                onBackClick = {
                    controlsVisible = false
                    navOpen = true
                },
                onPlayPauseClick = {
                    if (player.playWhenReady) player.pause() else player.play()
                    lastInteractionTime = System.currentTimeMillis()
                }
            )
        }

        // Stays composed for the duration of the exit animation; TvNavigationUi animates its own children.
        AnimatedVisibility(
            visible = navOpen,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
        ) {
            TvNavigationUi(
                channels = filteredChannels,
                currentUrl = currentUrl ?: "",
                favs = favs,
                query = query,
                groupNames = groupNames,
                group = group,
                recent = recent,
                recentSearches = recentSearches,
                playlists = playlists,
                active = plIndex,
                onChannelFocused = { },
                onUserActivity = { },
                onQueryChange = { query = it },
                onGroupSelect = { g ->
                    group = g
                    prefs.edit().putString("ctx_$plIndex", g).apply()
                },
                onChannelSelected = { ch ->
                    currentUrl = ch.url
                    navOpen = false
                    controlsVisible = false
                },
                onFavToggle = { ch ->
                    favs = if (ch.url in favs) favs - ch.url else favs + ch.url
                    prefs.edit().putStringSet("favs", favs).apply()
                },
                onPlaylistSelected = { i ->
                    onSelectPlaylist(i)
                    navOpen = false
                },
                onAddPlaylist = {
                    navOpen = false
                    onAddPlaylist()
                },
                onOpenSettings = {
                    navOpen = false
                    settingsOpen = true
                },
                onRecentSearchPicked = { q -> query = q },
                onOpenSearchMode = {
                    navOpen = false
                    searchModeOpen = true
                },
                onDismiss = { navOpen = false }
            )
        }

        if (settingsOpen) {
            SettingsWindow(
                prefs = prefs,
                playlists = playlists,
                active = plIndex,
                confirm = confirmRemove,
                onRefresh = onRefresh,
                onEdit = {
                    settingsOpen = false
                    onEditPlaylist(plIndex)
                },
                onAskRemove = { confirmRemove = it },
                onCancel = { confirmRemove = null },
                onConfirm = { i ->
                    confirmRemove = null
                    settingsOpen = false
                    onRemovePlaylist(i)
                },
                onClose = { settingsOpen = false },
                onPlayerSettingsChanged = {
                    PlayerPool.invalidate()
                    epoch++
                }
            )
        }

        if (searchModeOpen) {
            SearchModeOverlay(
                channels = channels,
                currentUrl = currentUrl ?: "",
                recentSearches = recentSearches,
                onChannelPicked = { ch ->
                    currentUrl = ch.url
                    searchModeOpen = false
                    controlsVisible = false

                    if (query.isNotBlank()) {
                        val existing = prefs.getString("recent_searches", "")
                            ?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
                        val updated = (listOf(query) + existing).distinct().take(10)
                        prefs.edit().putString("recent_searches", updated.joinToString("\n")).apply()
                    }
                },
                onRecentPicked = { url ->
                    currentUrl = url
                    searchModeOpen = false
                    controlsVisible = false
                },
                onClose = { searchModeOpen = false }
            )
        }

        if (exitConfirmOpen) {
            ExitConfirmDialog(
                onCancel = { exitConfirmOpen = false },
                onConfirm = onExitApp
            )
        }
    }

}
