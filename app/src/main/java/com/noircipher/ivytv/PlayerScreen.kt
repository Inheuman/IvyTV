package com.noircipher.ivytv

import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.core.content.ContextCompat
import android.provider.Settings
import android.content.IntentFilter
import android.content.Context
import android.content.BroadcastReceiver
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import android.content.Intent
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun PlayerScreen(
    channels: ChannelList,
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
    startInNav: Boolean = false,
    onStarted: () -> Unit = {},
    loadError: String? = null,
    loadErrorDetail: String? = null,
    loadInProgress: Boolean = false,
    onRetryLoad: () -> Unit = {},
) {
    val ctx = LocalContext.current
    // Stored under the playlist's link, not its position, so removing another playlist changes nothing.
    val playlistId = playlistId(playlists.getOrNull(plIndex)?.url.orEmpty())
    var currentUrl by remember { mutableStateOf(prefs.getString(Keys.lastUrl(playlistId), null)) }
    var group by remember { mutableStateOf(prefs.getString(Keys.context(playlistId), "All") ?: "All") }
    val library = remember(prefs) { UserLibrary(prefs) }
    val favs = library.favourites
    val recent = library.recent
    val recentSearches = library.searchPicks

    // navOpen / searchModeOpen survive the process being killed and restored while a screen is up.
    var navOpen by rememberSaveable { mutableStateOf(startInNav) }
    var settingsOpen by remember { mutableStateOf(false) }
    var exitConfirmOpen by remember { mutableStateOf(false) }
    // Exit is opened from the nav rail; cancelling it returns there, on the Exit pill it was opened from.
    var navStartOnExit by remember { mutableStateOf(false) }
    var searchModeOpen by rememberSaveable { mutableStateOf(false) }
    val searchQuery = rememberSaveable { mutableStateOf("") }
    val search = remember { SearchState(searchQuery) }
    var confirmRemove by remember { mutableStateOf<Int?>(null) }
    // The track picker that is open, by track type (audio or subtitles); null when none is.
    var trackType by remember { mutableStateOf<Int?>(null) }
    // The channel just tuned to, for the banner that names it while the controls are down.
    var zapBannerUrl by remember { mutableStateOf<String?>(null) }

    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // IvyTV+ (Settings > IvyTV+): Ivy TV as the TV launcher. The navigation then has an Apps row.
    var plus by remember { mutableStateOf(prefs.launcherMode) }
    var appsVersion by remember { mutableIntStateOf(0) }
    DisposableEffect(ctx, plus) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                appsVersion++
            }
        }
        if (plus) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }
        onDispose { if (plus) runCatching { ctx.unregisterReceiver(receiver) } }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appsVersion++ }
    val apps by produceState<List<AppEntry>?>(null, plus, appsVersion) {
        value = if (plus) withContext(Dispatchers.IO) { runCatching { tvApps(ctx) }.getOrNull() } else null
    }

    // Warn if the Home button service was working before and the TV has since switched it off or stopped it.
    var homeWarning by remember { mutableStateOf<String?>(null) }
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }
    LaunchedEffect(plus, resumes) {
        homeWarning = null
        if (!plus || !prefs.homeOverrideUsed) return@LaunchedEffect
        delay(5_000) // give the service time to start after a boot
        homeWarning = when {
            !homeOverrideEnabled(ctx) -> ctx.getString(R.string.home_warning_off)
            !HomeSignal.connected -> ctx.getString(R.string.home_warning_not_running)
            else -> null
        }
    }

    LaunchedEffect(Unit) {
        if (startInNav) {
            // Also covers a screen restored by the system with the navigation closed.
            if (!searchModeOpen) navOpen = true
            onStarted()
        }
    }

    var voiceSearch by remember { mutableStateOf(false) }
    val homePresses = HomeSignal.presses.intValue
    LaunchedEffect(homePresses) {
        if (homePresses > 0) {
            settingsOpen = false
            searchModeOpen = false
            navOpen = true
        }
    }

    // The channel of the saved link, else the first one. The link is looked up in the table, which is quick.
    val currentChannel = remember(channels, currentUrl) {
        if (channels.isEmpty()) null
        else channels[(currentUrl?.let { channels.indexOfUrl(it) } ?: -1).coerceAtLeast(0)]
    }

    // A "Recently Watched" card on the TV home screen opens the app on that channel. Each link is applied once:
    // it waits until the channel is in the list, and a later playlist refresh must not replay it.
    var handledLink by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(deepLink, channels) {
        val url = deepLink ?: return@LaunchedEffect
        if (url == handledLink || channels.indexOfUrl(url) < 0) return@LaunchedEffect
        handledLink = url
        currentUrl = url
    }

    // Key presses only reach the handler below if something in this screen has focus. While no overlay is
    // open and the controls are hidden, nothing else does, so the screen keeps one focus target of its own.
    val root = remember { FocusRequester() }
    val overlayOpen = navOpen || settingsOpen || searchModeOpen || exitConfirmOpen || trackType != null || homeWarning != null
    val showControls = controlsVisible && !overlayOpen

    LaunchedEffect(currentChannel) {
        val ch = currentChannel ?: return@LaunchedEffect
        val url = currentUrl ?: return@LaunchedEffect
        // Only a channel the list really has is remembered. The first channel can be a stand-in
        // (nothing saved yet, or a refresh dropped the saved link): playing it is fine, but
        // writing it down would replace the memory of what was actually watched last — and a
        // later refresh that brings the link back could then no longer restore it.
        if (channels.indexOfUrl(url) >= 0) {
            LastChannelStore.save(prefs, ch)
            prefs.edit().putString(Keys.lastUrl(playlistId), ch.url).apply()
        }
    }

    // Every channel change is remembered, and named for a moment by the banner (see ZapBanner).
    LaunchedEffect(currentUrl) {
        val url = currentUrl ?: return@LaunchedEffect
        library.watched(url)
        zapBannerUrl = url
    }
    LaunchedEffect(zapBannerUrl) {
        if (zapBannerUrl != null) {
            delay(ZAP_BANNER_MS)
            zapBannerUrl = null
        }
    }

    val (player, retries) = rememberAppPlayer()
    val playerUi = rememberPlayerUiState(player, active = showControls)
    val progress = rememberPlaybackProgress(player, active = showControls)

    // A failed stream is not announced at once: a short drop and its first retry stay quiet, and only a failure
    // that lasts brings the banner with its ways out.
    val failing = playerUi.error != null
    var errorBannerUp by remember { mutableStateOf(false) }
    LaunchedEffect(failing, currentChannel) {
        if (failing) {
            delay(ERROR_BANNER_DELAY_MS)
            errorBannerUp = true
        } else errorBannerUp = false
    }

    LaunchedEffect(overlayOpen, controlsVisible, errorBannerUp) {
        if (!overlayOpen && !controlsVisible && !errorBannerUp) root.requestWhenReady()
    }


    // One place for every way of pausing/resuming (OK, the remote's play/pause key, the on-screen button).
    fun setPlaying(play: Boolean) {
        if (play) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.play()
        } else {
            player.pause()
        }
        // Move the button at once; the player's own event confirms it, and the poll above re-checks it.
        playerUi.playWhenReady = play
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
        val mediaItem = androidx.media3.common.MediaItem.fromUri(StreamHeaders.apply(ch.url))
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

    HomeRowsEffect(channels.table, recent)

    LaunchedEffect(
        controlsVisible, lastInteractionTime, navOpen, settingsOpen, searchModeOpen, exitConfirmOpen,
        playerUi.playWhenReady,
    ) {
        // Paused: no countdown. It starts (again) the moment playback resumes.
        if (controlsVisible && playerUi.playWhenReady && !navOpen && !settingsOpen && !searchModeOpen && !exitConfirmOpen) {
            delay(3000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(controlsVisible) {
        if (controlsVisible) lastInteractionTime = System.currentTimeMillis()
    }

    // Pinned and hidden categories are saved per playlist.
    val categoryKey = playlists.getOrNull(plIndex)?.url.orEmpty()
    var pinned by remember(categoryKey) {
        mutableStateOf(prefs.getStringSet(Keys.pinned(categoryKey), null).orEmpty().toSet())
    }
    var hidden by remember(categoryKey) {
        mutableStateOf(prefs.getStringSet(Keys.hidden(categoryKey), null).orEmpty().toSet())
    }
    fun saveCategories(newPinned: Set<String>, newHidden: Set<String>) {
        pinned = newPinned
        hidden = newHidden
        prefs.edit().putStringSet(Keys.pinned(categoryKey), newPinned)
            .putStringSet(Keys.hidden(categoryKey), newHidden).apply()
    }

    val builtIn = listOf("All", "Favourites", "Recent")
    val table = channels.table
    val allGroups = remember(table) { table.groupNames() - builtIn.toSet() }
    val pinnedGroups = allGroups.filter { it in pinned && it !in hidden }
    val hiddenGroups = allGroups.filter { it in hidden }
    val groupNames = listOf("Favourites") + pinnedGroups + "All" + allGroups.filter { it !in pinned && it !in hidden }

    // A saved category can vanish when the playlist is refreshed; fall back to "All" instead of an empty list.
    val activeGroup = if (group in groupNames) group else "All"

    // Groups, favourites and recent channels are lists of positions into the table; nothing is copied out
    // until a card is drawn.
    val filteredChannels = remember(activeGroup, table, recent, favs) {
        filterChannels(activeGroup, table, recent, favs)
    }
    val recentChannels = remember(table, recent) { table.withLinks(recent) }


    // Built in the background whenever the channel list changes, so opening search never waits on it.
    val searchIndex by produceState<SearchIndex?>(null, table) {
        value = withContext(Dispatchers.Default) { SearchIndex(table) }
    }
    DisposableEffect(searchIndex) {
        val built = searchIndex
        onDispose { built?.close() }
    }

    fun toggleFavorite(url: String) = library.toggleFavourite(url)

    // Previous / next walk the selected category, or every channel if the current one isn't in it.
    fun zap(step: Int) {
        val link = currentChannel?.url
        val list = filteredChannels.takeIf { link != null && it.indexOfUrl(link) >= 0 } ?: channels
        if (list.isEmpty()) return
        val at = link?.let { list.indexOfUrl(it) }?.coerceAtLeast(0) ?: 0
        currentUrl = list.urlAt((at + step).mod(list.size))
        lastInteractionTime = System.currentTimeMillis()
    }

    BackHandler(enabled = true) {
        when {
            trackType != null -> trackType = null
            homeWarning != null -> homeWarning = null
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

    // OK was consumed on the bare player; its key-up must not reach anything either.
    val okSwallowed = remember { BooleanArray(1) }
    // OK has gone down on the bare player and is waiting to be settled on its release.
    val okArmed = remember { BooleanArray(1) }
    // OK was held until it opened the channel list; it is ignored until it is let go.
    val okLong = remember { BooleanArray(1) }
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
                if (!isMediaKey) return@onPreviewKeyEvent false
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

                    // OK on the bare player is settled on its release: a press plays or pauses, a hold opens the
                    // channel list. Until then nothing below may see the key, whichever opened.
                    if (okLong[0] && isOk) {
                        if (event.type == KeyEventType.KeyUp) okLong[0] = false
                        return@onPreviewKeyEvent true
                    }
                    if (event.type == KeyEventType.KeyUp && isOk && okSwallowed[0]) {
                        okSwallowed[0] = false
                        if (okArmed[0]) {
                            okArmed[0] = false
                            togglePlayback()
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                    val anyOverlayOpen = navOpen || settingsOpen || searchModeOpen || exitConfirmOpen || trackType != null ||
                        homeWarning != null
                    if (anyOverlayOpen) return@onPreviewKeyEvent false

                    // Controls hidden: a press of OK pauses or resumes; holding it opens the channel list. This is
                    // decided here, ahead of whatever still holds focus below (e.g. an overlay button while it fades
                    // out), so a stale focus can never turn OK into a button press. The error banner is the exception:
                    // its buttons must receive OK.
                    if (isOk && !errorBannerUp && (!controlsVisible || rootFocused[0])) {
                        if (event.nativeKeyEvent.repeatCount == 0) {
                            okSwallowed[0] = true
                            okArmed[0] = true
                        } else if (okArmed[0]) {
                            // Still held past the TV's long-press time.
                            okArmed[0] = false
                            okLong[0] = true
                            navOpen = true
                        }
                        return@onPreviewKeyEvent true
                    }

                    // The channel keys, and Up/Down while the controls are down: the next or the previous channel,
                    // named by the banner. Holding the key steps through the channels.
                    val step = when {
                        kc == KeyEvent.KEYCODE_CHANNEL_UP -> 1
                        kc == KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
                        !controlsVisible && kc == KeyEvent.KEYCODE_DPAD_DOWN -> 1
                        !controlsVisible && kc == KeyEvent.KEYCODE_DPAD_UP -> -1
                        else -> 0
                    }
                    if (step != 0) {
                        if (event.nativeKeyEvent.repeatCount == 0) zap(step)
                        return@onPreviewKeyEvent true
                    }

                    val isRevealKey = kc == KeyEvent.KEYCODE_DPAD_LEFT ||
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

            // A still picture while the app reconnects: the activity indicator stays up, so the screen isn't simply frozen.
            BufferingOverlay(visible = playerUi.buffering || (failing && playerUi.playWhenReady && !errorBannerUp))

            AnimatedVisibility(
                visible = zapBannerUrl != null && !showControls && !errorBannerUp,
                enter = fadeIn(tween(200, easing = LinearEasing)),
                exit = fadeOut(motionTween(150)),
            ) {
                currentChannel?.let { ZapBanner(it) }
            }

            PlayerControlsOverlay(
                visible = showControls,
                paused = !playerUi.playWhenReady,
                progress = progress,
                channelName = currentChannel?.name.orEmpty(),
                channelGroup = currentChannel?.group.orEmpty(),
                channelLogo = currentChannel?.logo,
                favorite = currentChannel?.url in favs,
                onPrevious = { zap(-1) },
                onNext = { zap(1) },
                onFavoriteClick = {
                    currentChannel?.let { toggleFavorite(it.url) }
                    lastInteractionTime = System.currentTimeMillis()
                },
                onPlayPauseClick = { togglePlayback() },
                onSubtitlesClick = {
                    controlsVisible = false
                    trackType = C.TRACK_TYPE_TEXT
                },
                onAudioClick = {
                    controlsVisible = false
                    trackType = C.TRACK_TYPE_AUDIO
                },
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

            // A channel that stays failed: the reason and three ways out, in place of the controls.
            if (errorBannerUp && failing && !overlayOpen && !controlsVisible && playerUi.playWhenReady) {
                PlaybackErrorBanner(
                    detail = playerUi.error.orEmpty(),
                    onRetry = {
                        retries[0] = 0
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.play()
                    },
                    onNext = { zap(1) },
                    onList = { navOpen = true },
                )
            }
        }

        trackType?.let { type -> TrackPicker(player, type, onClose = { trackType = null }) }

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
                recentChannels = recentChannels,
                apps = apps,
                showExit = !plus,
                prefs = prefs,
                loadError = loadError,
                loadErrorDetail = loadErrorDetail,
                loadInProgress = loadInProgress,
                onRetryLoad = onRetryLoad,
                pinnedGroups = pinnedGroups,
                hiddenGroups = hiddenGroups,
                onTogglePin = { g -> saveCategories(if (g in pinned) pinned - g else pinned + g, hidden) },
                onHide = { g -> saveCategories(pinned - g, hidden + g) },
                onUnhide = { g -> saveCategories(pinned, hidden - g) },
                group = activeGroup,
                playlists = playlists,
                active = plIndex,
                onGroupSelect = { g ->
                    group = g
                    prefs.edit().putString(Keys.context(playlistId), g).apply()
                },
                onChannelSelected = { ch ->
                    currentUrl = ch.url
                    navOpen = false
                    controlsVisible = false
                    player.playWhenReady = true // picking a channel always starts it, even from a paused state
                },
                onFavToggle = { ch -> toggleFavorite(ch.url) },
                onPlaylistSelected = { i ->
                    onSelectPlaylist(i)
                    navOpen = false
                },
                onAddPlaylist = {
                    navOpen = false
                    onAddPlaylist()
                },
                onOpenSearch = { voice ->
                    searchQuery.value = ""
                    voiceSearch = voice
                    navOpen = false
                    searchModeOpen = true
                },
                onOpenSettings = {
                    navOpen = false
                    settingsOpen = true
                },
                onOpenExit = {
                    navOpen = false
                    exitConfirmOpen = true
                },
                onOpenAndroidSettings = { openAndroidSettings(ctx) },
                onOpenApp = { app ->
                    // Ivy TV pauses while the other app is on top, and carries on on the way back.
                    runCatching { ctx.startActivity(app.launchIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
                onDismiss = { navOpen = false },
                startOnExit = navStartOnExit,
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
                plus = plus,
                channelCount = channels.size,
                hiddenGroups = hiddenGroups,
                onUnhide = { g -> saveCategories(pinned, hidden - g) },
                onClearRecent = { library.clearRecent() },
                onTogglePlus = {
                    plus = it
                    prefs.launcherMode = it
                    applyHomeAlias(ctx, it)
                },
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
                }
            )
        }

        AnimatedVisibility(
            visible = searchModeOpen,
            // Fades in over the navigation UI; the search bar above both stays exactly as it is.
            enter = fadeIn(tween(150, easing = LinearEasing)),
            exit = Motion.overlayExit(),
        ) {
            SearchModeOverlay(
                search = search,
                table = table,
                index = searchIndex,
                recentSearches = recentSearches,
                onListening = { listening -> player.volume = if (listening) 0f else 1f },
                favs = favs,
                onFavToggle = { ch -> toggleFavorite(ch.url) },
                onClearRecent = {
                    library.clearSearchPicks()
                },
                onChannelPicked = { ch ->
                    currentUrl = ch.url
                    searchModeOpen = false
                    controlsVisible = false
                    player.playWhenReady = true

                    // The nav UI opens on the playing channel, but only if the selected category contains
                    // it. A channel found by search can be outside that category (Favorites, a group...),
                    // so fall back to "All", which always has it. ("Recent" is fine as it is: the pick is
                    // added to it right away.)
                    if (activeGroup != "Recent" && filteredChannels.indexOfUrl(ch.url) < 0) {
                        group = "All"
                        prefs.edit().putString(Keys.context(playlistId), "All").apply()
                    }

                    library.pickedInSearch(ch.url)
                },
                autoVoice = voiceSearch,
                onClose = { searchModeOpen = false }
            )
        }

        // One bar for both screens, drawn last so it stays on top while they swap.
        AnimatedVisibility(
            visible = searchModeOpen,
            enter = fadeIn(tween(200, delayMillis = 40, easing = LinearEasing)),
            exit = fadeOut(motionTween(100)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SAFE_H, vertical = SearchBarSpec.VerticalMargin),
                contentAlignment = Alignment.TopCenter,
            ) {
                SharedSearchBar(search, navOpen, searchModeOpen) {
                    if (!searchModeOpen) {
                        searchQuery.value = "" // every visit starts empty, as before
                        navOpen = false
                        searchModeOpen = true
                    }
                }
            }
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

        // Drawn after the navigation and the other screens, so it is in front of them and Back reaches it first.
        homeWarning?.let { message ->
            HomeServiceWarning(
                message,
                onFix = {
                    homeWarning = null
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                },
                onDismiss = { homeWarning = null },
                onStopAsking = {
                    homeWarning = null
                    prefs.homeOverrideUsed = false
                },
            )
        }

        // Short messages (favourites, app actions) above the browser's hint line.
        NoticeHost(Modifier.align(Alignment.BottomCenter).padding(bottom = 56.dp))
    }
}
