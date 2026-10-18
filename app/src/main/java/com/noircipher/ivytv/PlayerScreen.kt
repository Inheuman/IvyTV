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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
    var favs by remember { mutableStateOf(prefs.getStringSet("favs", emptySet()) ?: emptySet()) }
    var recent by remember {
        mutableStateOf(
            prefs.getString("recent", "")?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
        )
    }

    // navOpen / searchModeOpen survive the process being killed and restored while a screen is up.
    var navOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var exitConfirmOpen by remember { mutableStateOf(false) }
    var searchModeOpen by rememberSaveable { mutableStateOf(false) }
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
    val playerUi = rememberPlayerUiState(player)

    LaunchedEffect(currentChannel, player) {
        val ch = currentChannel ?: return@LaunchedEffect
        retries[0] = 0
        val mediaItem = androidx.media3.common.MediaItem.fromUri(ch.url)
        player.setMediaItem(mediaItem)
        player.prepare()
        player.playWhenReady = true
    }

    // While the navigation rail is fully open its opaque black backdrop covers the video, so stop compositing
    // the video layer under it: the rail's animations then only have to blend against black. The short delay
    // lets the backdrop finish fading in first; on close the video comes back at once.
    // The search and settings screens are opaque too, and going nav -> search/settings must not bring the video
    // back for a moment underneath them, so the layer stays hidden across those hand-overs.
    var videoHidden by remember { mutableStateOf(false) }
    val coversVideo = navOpen || searchModeOpen || settingsOpen
    LaunchedEffect(coversVideo) {
        if (coversVideo) {
            delay(260)
            videoHidden = true
        } else {
            videoHidden = false
        }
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

    // A saved category can vanish when the playlist is refreshed; fall back to "All" instead of an empty list.
    val activeGroup = if (group in groupNames) group else "All"

    val filteredChannels = remember(activeGroup, channels, recent, favs) {
        filterChannels(activeGroup, channels, recent, "", favs)
    }

    // Built in the background whenever the channel list changes, so opening search never waits on it.
    val searchIndex by produceState<SearchIndex?>(null, channels) {
        value = withContext(Dispatchers.Default) { SearchIndex(channels) }
    }

    // Channels picked from the search screen, newest first (URLs). Held in state so a pick shows up at once.
    var recentSearches by remember {
        mutableStateOf(
            prefs.getString("recent_searches", "")
                ?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
        )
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
            VideoSurface(exo = player, visible = !videoHidden)

            BufferingOverlay(visible = playerUi.buffering)

            val showControls = controlsVisible &&
                    !navOpen && !settingsOpen && !searchModeOpen && !exitConfirmOpen
            PlayerControlsOverlay(
                visible = showControls,
                paused = !playerUi.playWhenReady,
                onBackClick = {
                    controlsVisible = false
                    navOpen = true
                },
                onPlayPauseClick = {
                    if (playerUi.playWhenReady) player.pause() else player.play()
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
                groupNames = groupNames,
                group = activeGroup,
                playlists = playlists,
                active = plIndex,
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
                onOpenSearchMode = {
                    navOpen = false
                    searchModeOpen = true
                },
                onDismiss = { navOpen = false }
            )
        }

        AnimatedVisibility(
            visible = settingsOpen,
            enter = Motion.overlayEnter(),
            exit = Motion.overlayExit(),
        ) {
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
                onPlayerSettingsChanged = {
                    PlayerPool.invalidate()
                    epoch++
                }
            )
        }

        AnimatedVisibility(
            visible = searchModeOpen,
            // No enter animation: the query bar must already be sitting where the nav UI's search pill was.
            // The overlay fades in its own results panel and keyboard.
            enter = EnterTransition.None,
            exit = Motion.overlayExit(),
        ) {
            SearchModeOverlay(
                channels = channels,
                index = searchIndex,
                currentUrl = currentUrl ?: "",
                recentSearches = recentSearches,
                onChannelPicked = { ch ->
                    currentUrl = ch.url
                    searchModeOpen = false
                    controlsVisible = false

                    // The nav UI opens on the playing channel, but only if the selected category contains
                    // it. A channel found by search can be outside that category (Favorites, a group...),
                    // so fall back to "All", which always has it. ("Recent" is fine as it is: the pick is
                    // added to it right away.)
                    if (activeGroup != "Recent" && filteredChannels.none { it.url == ch.url }) {
                        group = "All"
                        prefs.edit().putString("ctx_$plIndex", "All").apply()
                    }

                    val updated = (listOf(ch.url) + recentSearches).distinct().take(10)
                    recentSearches = updated
                    prefs.edit().putString("recent_searches", updated.joinToString("\n")).apply()
                },
                onClose = { searchModeOpen = false }
            )
        }

        AnimatedVisibility(
            visible = exitConfirmOpen,
            enter = Motion.overlayEnter(),
            exit = Motion.overlayExit(),
        ) {
            ExitConfirmDialog(
                onCancel = { exitConfirmOpen = false },
                onConfirm = onExitApp
            )
        }
    }
}
