package com.noircipher.ivytv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
    val scope = rememberCoroutineScope()

    // --- Saved state ---
    var currentUrl by remember { mutableStateOf(prefs.getString("lasturl_$plIndex", null)) }
    var group by remember { mutableStateOf(prefs.getString("ctx_$plIndex", "All") ?: "All") }
    var query by remember { mutableStateOf("") }
    var favs by remember { mutableStateOf(prefs.getStringSet("favs", emptySet()) ?: emptySet()) }
    var recent by remember {
        mutableStateOf(
            prefs.getString("recent", "")?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
        )
    }

    // --- Navigation / overlay state ---
    var navOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var exitConfirmOpen by remember { mutableStateOf(false) }
    var searchModeOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }
    var epoch by remember { mutableStateOf(0) } // Bumped to rebuild the player

    // --- Player controls visibility (auto-hide) ---
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // --- Resolve the current channel ---
    val currentChannel = channels.firstOrNull { it.url == currentUrl } ?: channels.firstOrNull()

    // --- Persist last channel ---
    LaunchedEffect(currentChannel) {
        currentChannel?.let {
            LastChannelStore.save(prefs, it)
            prefs.edit().putString("lasturl_$plIndex", it.url).apply()
        }
    }

    // --- Recent list maintenance ---
    LaunchedEffect(currentUrl) {
        val url = currentUrl ?: return@LaunchedEffect
        val updated = (listOf(url) + recent).distinct().take(50)
        if (updated != recent) {
            recent = updated
            prefs.edit().putString("recent", updated.joinToString("\n")).apply()
        }
    }

    // --- Build the ExoPlayer ---
    val (player, retries) = rememberAppPlayer(epoch)

    // --- Load the current channel into the player ---
    LaunchedEffect(currentChannel, player) {
        val ch = currentChannel ?: return@LaunchedEffect
        val mediaItem = androidx.media3.common.MediaItem.fromUri(ch.url)
        player.setMediaItem(mediaItem)
        player.prepare()
        player.playWhenReady = true
    }

    // --- Home screen row sync ---
    HomeRowsEffect(channels, recent)

    // --- Auto-hide timer for controls ---
    // Hides the controls 3 seconds after the last user interaction, matching
    // Google TV / YouTube TV behavior. Only runs while no overlay is open.
    LaunchedEffect(controlsVisible, lastInteractionTime, navOpen, settingsOpen, searchModeOpen, exitConfirmOpen) {
        if (controlsVisible && !navOpen && !settingsOpen && !searchModeOpen && !exitConfirmOpen) {
            delay(3000L)
            controlsVisible = false
        }
    }

    // Reset the timer whenever controls become visible.
    LaunchedEffect(controlsVisible) {
        if (controlsVisible) {
            lastInteractionTime = System.currentTimeMillis()
        }
    }

    // --- Group names for the navigation UI ---
    val groupNames = remember(channels) {
        listOf("All", "Favorites", "Recent") +
                channels.map { it.group }.distinct().sorted()
    }

    val filteredChannels = remember(group, channels, recent, query, favs) {
        filterChannels(group, channels, recent, query, favs)
    }

    // --- Recent searches (used by search mode) ---
    val recentSearches = remember(searchModeOpen) {
        prefs.getString("recent_searches", "")
            ?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
    }

    // --- Back handler priority chain ---
    // 1. Exit confirm dialog is open → close it
    // 2. Remove-confirm is open      → close it
    // 3. Settings is open            → close it
    // 4. Search mode is open         → close it
    // 5. Nav UI is open              → close it
    // 6. Controls are visible        → hide them (handled by onPreviewKeyEvent)
    // 7. Otherwise                   → open the exit confirmation
    BackHandler(enabled = true) {
        when {
            exitConfirmOpen -> exitConfirmOpen = false
            confirmRemove != null -> confirmRemove = null
            settingsOpen -> settingsOpen = false
            searchModeOpen -> searchModeOpen = false
            navOpen -> navOpen = false
            controlsVisible -> controlsVisible = false
            else -> exitConfirmOpen = true
        }
    }

    // --- Main surface ---
    Box(Modifier.fillMaxSize()) {

        // ============================================================
        // VIDEO + CONTROLS LAYER (with auto-hide D-pad interception)
        // ============================================================
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                    // Only auto-show controls when no modal/overlay is open
                    val anyOverlayOpen = navOpen || settingsOpen || searchModeOpen || exitConfirmOpen

                    if (!anyOverlayOpen) {
                        if (!controlsVisible) {
                            // Any D-pad press while hidden → show controls and consume
                            controlsVisible = true
                            lastInteractionTime = System.currentTimeMillis()
                            return@onPreviewKeyEvent true
                        }

                        // Controls are visible → reset the auto-hide timer
                        lastInteractionTime = System.currentTimeMillis()

                        // Smart Back handling: hide controls instead of opening the exit
                        // dialog. The BackHandler above is bypassed because we consume
                        // the event here.
                        if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK) {
                            controlsVisible = false
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                }
        ) {
            // 1. Video surface (always visible)
            VideoSurface(exo = player)

            // 2. Buffering spinner (always visible when buffering)
            val buffering = player.playbackState == Player.STATE_BUFFERING
            BufferingOverlay(visible = buffering)

            // 3. Auto-hiding controls (only when no overlay is open)
            val showControls = controlsVisible &&
                    !navOpen && !settingsOpen && !searchModeOpen && !exitConfirmOpen
            PlayerControlsOverlay(
                visible = showControls,
                paused = !player.playWhenReady,
                onBackClick = {
                    controlsVisible = false
                    navOpen = true
                }
            )
        }

        // ============================================================
        // NAVIGATION UI OVERLAY
        // ============================================================
        if (navOpen) {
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
                channelRowState = androidx.compose.foundation.lazy.rememberLazyListState(),
                initialFocusUrl = currentUrl,
                onChannelFocused = { /* no-op; focused card is tracked internally */ },
                onUserActivity = { /* nav UI is open; don't touch controls here */ },
                onQueryChange = { query = it },
                onGroupSelect = { g ->
                    group = g
                    prefs.edit().putString("ctx_$plIndex", g).apply()
                },
                onChannelSelected = { ch ->
                    currentUrl = ch.url
                    navOpen = false
                    controlsVisible = false
                    epoch++ // Rebuild player to fully reset the stream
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
                onRecentSearchPicked = { q ->
                    query = q
                },
                onOpenSearchMode = {
                    navOpen = false
                    searchModeOpen = true
                },
                onDismiss = { navOpen = false }
            )
        }

        // ============================================================
        // SETTINGS OVERLAY
        // ============================================================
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
                onPlayerSettingsChanged = { epoch++ }
            )
        }

        // ============================================================
        // SEARCH MODE OVERLAY (fullscreen QWERTY)
        // ============================================================
        if (searchModeOpen) {
            SearchModeOverlay(
                channels = channels,
                currentUrl = currentUrl ?: "",
                recentSearches = recentSearches,
                onChannelPicked = { ch ->
                    currentUrl = ch.url
                    searchModeOpen = false
                    controlsVisible = false
                    epoch++

                    // Save the search term as recent.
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
                    epoch++
                },
                onClose = { searchModeOpen = false }
            )
        }

        // ============================================================
        // EXIT CONFIRM DIALOG
        // ============================================================
        if (exitConfirmOpen) {
            ExitConfirmDialog(
                onCancel = { exitConfirmOpen = false },
                onConfirm = onExitApp
            )
        }
    }

    // Release the player when the composable leaves.
    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }
}
