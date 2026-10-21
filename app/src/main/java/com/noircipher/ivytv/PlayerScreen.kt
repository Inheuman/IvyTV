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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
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
    // External storage: the plugged-in drives, and the one whose files are open (id).
    val usbVolumes = rememberUsbVolumes()
    var usbOpenId by remember { mutableStateOf<String?>(null) }
    val usbVolume = usbOpenId?.let { id -> usbVolumes.firstOrNull { it.id == id } }
    val usbOpen = usbOpenId != null
    // Exit is opened from the nav rail; cancelling it returns there, on the Exit pill it was opened from.
    var navStartOnExit by remember { mutableStateOf(false) }
    var searchModeOpen by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }
    var epoch by remember { mutableStateOf(0) }

    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val currentChannel = channels.firstOrNull { it.url == currentUrl } ?: channels.firstOrNull()

    // Key presses only reach the handler below if something in this screen has focus. While no overlay is
    // open and the controls are hidden, nothing else does, so the screen keeps one focus target of its own.
    val root = remember { FocusRequester() }
    val overlayOpen = navOpen || settingsOpen || searchModeOpen || exitConfirmOpen || usbOpen
    LaunchedEffect(overlayOpen, controlsVisible) {
        if (!overlayOpen && !controlsVisible) root.requestWhenReady()
    }
    val showControls = controlsVisible && !overlayOpen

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
    val progress = rememberPlaybackProgress(player, active = showControls)

    // One place for every way of pausing/resuming (OK, the remote's play/pause key, the on-screen button).
    fun setPlaying(play: Boolean) {
        if (play) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.play()
        } else {
            player.pause()
        }
        lastInteractionTime = System.currentTimeMillis()
    }
    fun togglePlayback() = setPlaying(!player.playWhenReady)

    // Paused -> the controls come up and stay up until playback resumes. (Re-keyed on overlayOpen so that
    // closing the rail/search/settings while still paused brings them back; Back still dismisses them.)
    LaunchedEffect(playerUi.playWhenReady, overlayOpen) {
        if (!playerUi.playWhenReady && !overlayOpen) controlsVisible = true
    }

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
    val coversVideo = navOpen || searchModeOpen || settingsOpen || usbOpen
    LaunchedEffect(coversVideo) {
        if (coversVideo) {
            if (!usbOpen) delay(260)
            videoHidden = true
        } else {
            videoHidden = false
        }
    }

    HomeRowsEffect(channels, recent)

    // The live stream stops while the USB player is up (no second stream, no mixed audio) and comes back after.
    val usbWasOpen = remember { BooleanArray(1) }
    LaunchedEffect(usbOpen) {
        if (usbOpen) {
            usbWasOpen[0] = true
            player.stop()
        } else if (usbWasOpen[0]) {
            usbWasOpen[0] = false
            player.prepare()
            player.seekToDefaultPosition()
            player.play()
        }
    }
    // Drive pulled out while its files are open: leave them.
    LaunchedEffect(usbVolumes, usbOpenId) {
        if (usbOpenId != null && usbVolume == null) {
            usbOpenId = null
            android.widget.Toast.makeText(ctx, "USB drive removed", android.widget.Toast.LENGTH_SHORT).show()
            navOpen = true
        }
    }

    LaunchedEffect(
        controlsVisible, lastInteractionTime, navOpen, settingsOpen, searchModeOpen, exitConfirmOpen, usbOpen,
        playerUi.playWhenReady,
    ) {
        // Paused: no countdown. It starts (again) the moment playback resumes.
        if (controlsVisible && playerUi.playWhenReady && !navOpen && !settingsOpen && !searchModeOpen && !exitConfirmOpen && !usbOpen) {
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
            usbOpen -> { usbOpenId = null; navOpen = true }
            exitConfirmOpen -> {
                exitConfirmOpen = false
                navStartOnExit = true
                navOpen = true
            }
            confirmRemove != null -> confirmRemove = null
            settingsOpen -> settingsOpen = false
            searchModeOpen -> searchModeOpen = false
            navOpen -> navOpen = false
            controlsVisible -> controlsVisible = false
            else -> {
                navStartOnExit = false
                navOpen = true
            }
        }
    }

    // OK was consumed on key-down while the controls were hidden; its key-up must not reach anything either.
    val okSwallowed = remember { BooleanArray(1) }
    // True while the screen's own focus target (not a control in the overlay) has focus, e.g. in the quarter
    // second after the controls appear and before the play button has taken focus.
    val rootFocused = remember { BooleanArray(1) }

    Box(
        Modifier
            .fillMaxSize()
            // The remote's play/pause keys work from anywhere in the app, whatever has focus.
            .onPreviewKeyEvent { event ->
                val kc = event.nativeKeyEvent.keyCode
                val isMediaKey = kc == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
                        kc == KeyEvent.KEYCODE_MEDIA_PLAY ||
                        kc == KeyEvent.KEYCODE_MEDIA_PAUSE ||
                        kc == KeyEvent.KEYCODE_HEADSETHOOK
                // While the USB player is up these keys belong to it, not to the (stopped) live stream.
                if (!isMediaKey || usbOpen) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                    when (kc) {
                        KeyEvent.KEYCODE_MEDIA_PLAY -> setPlaying(true)
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> setPlaying(false)
                        else -> togglePlayback()
                    }
                }
                true
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    val kc = event.nativeKeyEvent.keyCode
                    val isOk = kc == KeyEvent.KEYCODE_DPAD_CENTER ||
                            kc == KeyEvent.KEYCODE_ENTER ||
                            kc == KeyEvent.KEYCODE_NUMPAD_ENTER

                    if (event.type == KeyEventType.KeyUp && isOk && okSwallowed[0]) {
                        okSwallowed[0] = false
                        return@onPreviewKeyEvent true
                    }
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                    val anyOverlayOpen = navOpen || settingsOpen || searchModeOpen || exitConfirmOpen || usbOpen
                    if (anyOverlayOpen) return@onPreviewKeyEvent false

                    // Controls hidden: OK pauses/resumes straight away. This is decided here, ahead of whatever
                    // still holds focus below (e.g. the overlay's Back button while it fades out), so a stale
                    // focus can never turn OK into "go back to the rail".
                    if (isOk && (!controlsVisible || rootFocused[0])) {
                        if (event.nativeKeyEvent.repeatCount == 0) togglePlayback()
                        okSwallowed[0] = true
                        return@onPreviewKeyEvent true
                    }

                    val isRevealKey = kc == KeyEvent.KEYCODE_DPAD_UP ||
                            kc == KeyEvent.KEYCODE_DPAD_DOWN ||
                            kc == KeyEvent.KEYCODE_DPAD_LEFT ||
                            kc == KeyEvent.KEYCODE_DPAD_RIGHT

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
                .onFocusChanged { rootFocused[0] = it.isFocused }
                .focusRequester(root)
                .focusable()
        ) {
            VideoSurface(exo = player, visible = !videoHidden)

            BufferingOverlay(visible = playerUi.buffering)

            PlayerControlsOverlay(
                visible = showControls,
                paused = !playerUi.playWhenReady,
                progress = progress,
                onBackClick = {
                    controlsVisible = false
                    navStartOnExit = false
                    navOpen = true
                },
                onPlayPauseClick = { togglePlayback() },
                onSeekTo = { ms ->
                    player.seekTo(ms)
                    lastInteractionTime = System.currentTimeMillis()
                },
                onGoLive = {
                    player.seekToDefaultPosition()
                    player.play()
                    lastInteractionTime = System.currentTimeMillis()
                },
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
                    player.playWhenReady = true // picking a channel always starts it, even from a paused state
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
                onOpenExit = {
                    navOpen = false
                    exitConfirmOpen = true
                },
                onOpenSearchMode = {
                    navOpen = false
                    searchModeOpen = true
                },
                onDismiss = { navOpen = false },
                startOnExit = navStartOnExit,
                usbVolumes = usbVolumes,
                onOpenUsb = { v ->
                    navOpen = false
                    usbOpenId = v.id
                },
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
                    player.playWhenReady = true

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

        // External storage: file browser + the offline player. Its own player and equalizer; IPTV is stopped meanwhile.
        if (usbVolume != null) {
            UsbMediaScreen(
                volume = usbVolume,
                prefs = prefs,
                onClose = {
                    usbOpenId = null
                    navOpen = true
                },
            )
        }

        AnimatedVisibility(
            visible = exitConfirmOpen,
            enter = Motion.overlayEnter(),
            exit = Motion.overlayExit(),
        ) {
            ExitConfirmDialog(
                // Back to the rail, on the Exit pill, where the dialog was opened from.
                onCancel = {
                    exitConfirmOpen = false
                    navStartOnExit = true
                    navOpen = true
                },
                onConfirm = onExitApp
            )
        }
    }
}
