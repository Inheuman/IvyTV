package com.noircipher.ivytv

import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.activity.compose.BackHandler
import androidx.tv.material3.Border
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch


// Holding left/right on the channel row speeds up: one extra card per step after the first threshold, two
// after the second.
private const val ACCEL_FIRST_MS = 1200L

private const val ACCEL_SECOND_MS = 3000L

// Predictive prefetch window, in cards, ahead of / behind the direction of travel.
private const val PREFETCH_AHEAD = 14
private const val PREFETCH_ON_SWITCH = 8 // fewer decodes while a new list is fading in

private const val PREFETCH_BEHIND = 4

// Category-switch transition of the channel rail.
private const val RAIL_FADE_OUT_MS = 90

private const val RAIL_FADE_IN_MS = 200

private const val RAIL_RISE_DP = 14f

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AnimatedVisibilityScope.TvNavigationUi(
    channels: ChannelList,
    currentUrl: String,

    favs: Set<String>,
    groupNames: List<String>,
    recentChannels: ChannelList,
    apps: List<AppEntry>?,
    showExit: Boolean,
    prefs: android.content.SharedPreferences,
    loadError: String?,
    loadErrorDetail: String? = null,
    loadInProgress: Boolean,
    onRetryLoad: () -> Unit,
    pinnedGroups: List<String>,
    hiddenGroups: List<String>,
    onTogglePin: (String) -> Unit,
    onHide: (String) -> Unit,
    onUnhide: (String) -> Unit,
    group: String,
    playlists: List<Playlist>,
    active: Int,
    onGroupSelect: (String) -> Unit,
    onChannelSelected: (Channel) -> Unit,
    onFavToggle: (Channel) -> Unit,
    onPlaylistSelected: (Int) -> Unit,
    onAddPlaylist: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: (voice: Boolean) -> Unit,
    onOpenExit: () -> Unit,
    onOpenAndroidSettings: () -> Unit,
    onOpenApp: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
    startOnExit: Boolean = false,
) {
    // Rows are created already scrolled to the selected item (one item of lead-in, which lands the
    // selection near the pivot), so the rail opens in its final position instead of jumping after a delay.
    val playlistKey = playlists.getOrNull(active)?.url.orEmpty()
    val lastByGroup = remember(playlistKey) { NavMemory.open(playlistKey) }
    DisposableEffect(Unit) { onDispose { NavMemory.close() } }
    // Open on the remembered card, else the playing channel, else the first.
    val openIndex = remember {
        var i = lastByGroup[group]?.let { channels.indexOfUrl(it) } ?: -1
        if (i < 0) i = channels.indexOfUrl(currentUrl)
        i.coerceAtLeast(0).coerceAtMost(channels.lastIndex.coerceAtLeast(0)) // 0 for an empty list
    }
    val openFocusUrl = remember { if (channels.isEmpty()) null else channels.urlAt(openIndex) }
    val channelRowState = rememberLazyListState((openIndex - 1).coerceAtLeast(0))
    val categoryRowState = rememberLazyListState((groupNames.indexOf(group) - 1).coerceAtLeast(0))
    val playlistRowState = rememberLazyListState((active - 1).coerceAtLeast(0))

    var managedGroup by remember { mutableStateOf<String?>(null) }
    var showHidden by remember { mutableStateOf(false) }
    val menuWasOpen = remember { BooleanArray(1) }
    var lastHorizontalRepeatAt by remember { mutableLongStateOf(0L) }
    var lastVerticalRepeatAt by remember { mutableLongStateOf(0L) }

    val currentChannelFocus = remember { FocusRequester() }
    val currentCategoryFocus = remember { FocusRequester() }
    val currentPlaylistFocus = remember { FocusRequester() }
    val exitFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    // Index of the card / pill that currently holds focus in each row (-1 = none); read only by key handlers.
    val focusedChannel = remember { intArrayOf(-1) }
    val focusedCategory = remember { intArrayOf(-1) }
    val focusedPlaylist = remember { intArrayOf(-1) }
    val channelBounce = remember { EdgeBounce() }
    val categoryBounce = remember { EdgeBounce() }
    val playlistBounce = remember { EdgeBounce() }
    val addPlaylistFocus = remember { FocusRequester() }
    val holdStartAt = remember { LongArray(1) }
    val holdSteps = remember { IntArray(1) }

    var targetUrl by remember { mutableStateOf(openFocusUrl) } // the card that takes focus when asked
    var typedNumber by remember { mutableStateOf("") }

    // Rebuilt when the history or channel list arrives or changes; built only once, it could stay empty.
    val recents = remember(playlistKey, recentChannels) {
        recentChannels.window(0, MAX_RECENTS + 1).filter { it.url != currentUrl }.take(MAX_RECENTS)
    }
    val recentRowState = rememberLazyListState()
    val recentFocus = remember { FocusRequester() }
    val focusedRecent = remember { intArrayOf(-1) }
    val recentBounce = remember { EdgeBounce() }
    val appsRowState = rememberLazyListState()
    val appsFocus = remember { FocusRequester() }
    val focusedApp = remember { intArrayOf(-1) }
    val appsBounce = remember { EdgeBounce() }

    // Once, when the rail opens: focus the playing channel (or the first card if it isn't in this list).
    // If the list is empty (e.g. an empty Favorites), land on the selected category instead. Never on the
    // search pill: focusing it opens search.
    // No fixed delay — retry frame by frame until the card is attached.
    LaunchedEffect(Unit) {
        when {
            startOnExit -> exitFocus.requestFocusWhenAttached() // coming back from the exit dialog
            openFocusUrl != null -> currentChannelFocus.requestFocusWhenAttached()
            else -> currentCategoryFocus.requestFocusWhenAttached()
        }
    }

    // Which pane holds focus decides how far the stack has slid. Written from focus callbacks and read through
    // snapshotFlow, so changing pane never recomposes this screen. The first value is applied without animation
    // (the rail opens already in place); after that every change slides.
    val stack = remember { PaneStack() }
    val paneState = remember {
        mutableIntStateOf(
            when {
                startOnExit -> PANE_PLAYLISTS
                openFocusUrl != null -> PANE_CHANNELS
                else -> PANE_CATEGORIES
            }
        )
    }
    LaunchedEffect(Unit) {
        var first = true
        snapshotFlow { paneState.intValue }.distinctUntilChanged().collectLatest { pane ->
            while (stack.viewportHeight <= 0) androidx.compose.runtime.withFrameNanos { } // wait for first measure
            val target = stack.targetFor(pane)
            if (first) {
                first = false
                stack.offset.snapTo(target)
            } else {
                stack.offset.animateTo(target, PANE_SLIDE)
            }
        }
    }

    val prefetchCtx = LocalContext.current
    val prefetched = remember { HashSet<String>() }

    // The IvyTV+ apps row: what is shown, in which order, and the long-press menu (see NavApps.kt).
    val rail = remember(prefs) { AppRailState(prefs) }
    val extraApps by produceState<List<AppEntry>>(emptyList(), apps, rail.disabled) {
        val known = apps.orEmpty().map { it.packageName }.toSet()
        value = rail.disabled.filter { it !in known }.mapNotNull { pkg -> disabledApp(prefetchCtx, pkg) }
    }
    val visibleApps = rail.visible(apps.orEmpty())
    val removedApps = rail.removed(apps.orEmpty())
    // Item numbers in the apps row: its settings tile, the apps, the "Add apps" tile when there are any to add, then the apps that are switched off.
    val appRowsCount = 1 + visibleApps.size + (if (removedApps.isNotEmpty()) 1 else 0) + extraApps.size
    val addAppsFocus = remember { FocusRequester() }


    // Picking another category: the channel rail changes like Google TV's tab switches (a fade-through). The old
    // row fades out quickly, the new list is swapped in while the row is invisible and put where a viewer
    // expects it (on the playing channel if it's in the new list, else the start), then it fades in with a small
    // rise. Other list changes (a favourite toggled, a playlist refresh) are not category switches and apply
    // at once, without any of this.
    val railAlpha = remember { Animatable(1f) }
    val railRise = remember { Animatable(0f) } // dp
    var shownGroup by remember { mutableStateOf(group) }
    val switching = shownGroup != group
    val lastShown = remember { arrayOf(channels) }
    if (!switching) lastShown[0] = channels
    val shownChannels = if (switching) lastShown[0] else channels // what the rail displays right now
    val latestChannels by rememberUpdatedState(channels)
    val latestCurrentUrl by rememberUpdatedState(currentUrl)
    LaunchedEffect(group) {
        if (shownGroup != group) {
            railAlpha.animateTo(0f, motionTween(RAIL_FADE_OUT_MS))
            shownGroup = group
            androidx.compose.runtime.withFrameNanos { } // let the new list compose while it can't be seen
            val list = latestChannels
            var i = list.indexOfUrl(lastByGroup[group] ?: "")
            if (i < 0) i = list.indexOfUrl(latestCurrentUrl)
            val from = if (i < 0) 0 else (i - 1).coerceAtLeast(0)
            channelRowState.scrollToItem(from)
            // Warm the logos that are about to appear so they aren't popping in during the fade.
            val firstVisible = list.window(from, PREFETCH_ON_SWITCH)
            firstVisible.forEach { ch -> ch.logo?.let { prefetched.add(it) } }
            ChannelLogoPrefetcher.prefetch(prefetchCtx, firstVisible, limit = firstVisible.size)
            railRise.snapTo(RAIL_RISE_DP)
        }
        launch { railRise.animateTo(0f, tween(RAIL_FADE_IN_MS + 60, easing = Motion.Decelerate)) }
        railAlpha.animateTo(1f, tween(RAIL_FADE_IN_MS, easing = LinearEasing))
    }

    // Predictive prefetch: as the row scrolls, decode the logos just beyond the visible window in the direction
    // of travel (plus a few behind). Already-requested logos are skipped.
    LaunchedEffect(shownChannels) {
        var lastFirst = -1
        var covered = IntRange.EMPTY // positions already looked at, so each is copied out of the table once
        snapshotFlow {
            val v = channelRowState.layoutInfo.visibleItemsInfo
            if (v.isEmpty()) null else v.first().index to v.last().index
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (first, last) ->
                val forward = lastFirst < 0 || first >= lastFirst
                lastFirst = first
                // A new list starts small; scrolling then looks further ahead.
                val ahead = if (covered.isEmpty()) PREFETCH_ON_SWITCH else PREFETCH_AHEAD
                val range = prefetchRange(first, last, forward, shownChannels.lastIndex, ahead, PREFETCH_BEHIND)
                if (range.isEmpty()) return@collect
                val fresh = range.filter { it !in covered }
                    .map { shownChannels[it] }
                    .filter { ch -> ch.logo?.let { prefetched.add(it) } == true }
                covered = range
                if (fresh.isNotEmpty()) {
                    ChannelLogoPrefetcher.prefetch(prefetchCtx, fresh, limit = fresh.size)
                }
            }
    }

    // Moves focus to a specific item of another row (scrolling it into view first if needed).
    fun jumpTo(state: LazyListState, index: Int, target: FocusRequester): Boolean {
        if (index < 0) return false
        scope.launch {
            if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
            target.requestFocusWhenAttached()
        }
        return true
    }

    // Vertical moves between rails land on the *selected* item of the target row: down from channels → the
    // selected category, down from categories → the selected playlist, and the mirror image going up.
    fun toCategory() = jumpTo(categoryRowState, groupNames.indexOf(group), currentCategoryFocus)
    fun toPlaylist() = jumpTo(playlistRowState, active, currentPlaylistFocus)
    /** Scrolls to the card at [index] of the current list and focuses it. */
    fun focusChannel(index: Int) {
        if (index !in 0..shownChannels.lastIndex) return
        val url = shownChannels.urlAt(index)
        targetUrl = url
        scope.launch {
            if (channelRowState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                channelRowState.scrollToItem((index - 1).coerceAtLeast(0))
            }
            // Give the focus target time to move to the new card.
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            currentChannelFocus.requestFocusWhenAttached()
        }
    }

    // Up from the categories: the last card focused here, else the playing channel, else the first.
    fun toChannel(): Boolean {
        if (shownGroup != group) return true // the list is still changing
        if (shownChannels.isEmpty()) {
            // Nothing in this pane to focus while it fills; without a load error the key is left to the
            // focus system (which finds nothing above), and with one it finds the Retry row above.
            return loadError == null
        }
        var index = shownChannels.indexOfUrl(lastByGroup[group] ?: "")
        if (index < 0) index = shownChannels.indexOfUrl(latestCurrentUrl)
        focusChannel(index.coerceAtLeast(0))
        return true
    }

    // Typing a number on the remote jumps to that card once the typing stops.
    LaunchedEffect(typedNumber) {
        if (typedNumber.isEmpty()) return@LaunchedEffect
        delay(1500)
        val number = typedNumber.toInt()
        if (number > 0) focusChannel(minOf(number, shownChannels.size) - 1)
        typedNumber = ""
    }

    // Removing the last favorite empties the row, so move focus somewhere visible.
    LaunchedEffect(shownChannels.isEmpty()) {
        if (shownChannels.isEmpty() && paneState.intValue == PANE_CHANNELS) {
            currentCategoryFocus.requestFocusWhenAttached()
        }
    }

    // Always lands on the first card, so Up then OK returns to the previous channel.
    fun toRecents(): Boolean {
        scope.launch {
            recentRowState.scrollToItem(0)
            recentFocus.requestFocusWhenAttached()
        }
        return true
    }

    fun toApps(): Boolean = apps != null && jumpTo(appsRowState, 0, appsFocus)

    // Down from the playlist pills: the Exit pill, or the Apps row in launcher mode.
    fun downFromPlaylists(): Boolean {
        if (showExit) {
            scope.launch { exitFocus.requestFocusWhenAttached() }
            return true
        }
        return toApps()
    }

    // Up from the Apps row: back to the Exit pill, or to the playlists.
    fun upFromApps(): Boolean {
        if (showExit) {
            scope.launch { exitFocus.requestFocusWhenAttached() }
            return true
        }
        return toPlaylist()
    }

    // Down from the settings and exit pills: the Android apps of IvyTV+.

    // Key handling shared by the rails. Held vertical keys don't skip rows; a fresh left/right press at either
    // end bounces; and on the channel row a long hold adds extra steps.
    fun railKeys(
        bounce: EdgeBounce,
        focused: IntArray,
        lastIndex: () -> Int,
        accelerate: Boolean,
        up: (() -> Boolean)?,
        down: (() -> Boolean)?,
    ): (KeyEvent) -> Boolean = handler@{ e ->
        if (e.type != KeyEventType.KeyDown) return@handler false
        val kc = e.nativeKeyEvent.keyCode
        val repeatCount = e.nativeKeyEvent.repeatCount
        when (kc) {
            KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> {
                val action = if (kc == KEYCODE_DPAD_DOWN) down else up
                when {
                    // A held key stops at the top rail instead of running on into search.
                    action == null -> repeatCount > 0
                    else -> action()
                }
            }
            KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> {
                val dir = if (kc == KEYCODE_DPAD_RIGHT) 1 else -1
                val now = System.currentTimeMillis()
                if (repeatCount == 0) {
                    holdStartAt[0] = now
                    holdSteps[0] = 0
                    val i = focused[0]
                    if (i >= 0 && ((dir > 0 && i >= lastIndex()) || (dir < 0 && i <= 0))) {
                        scope.launch { bounce.play(dir) }
                    }
                } else if (accelerate) {
                    if (holdStartAt[0] == 0L) holdStartAt[0] = now
                    val held = now - holdStartAt[0]
                    // At most one extra card per step: every other step at first, then every step.
                    holdSteps[0]++
                    val extra = held > MotionScale.pace(ACCEL_SECOND_MS) ||
                        (held > MotionScale.pace(ACCEL_FIRST_MS) && holdSteps[0] % 2 == 0)
                    if (extra) {
                        focusManager.moveFocus(if (dir > 0) FocusDirection.Right else FocusDirection.Left)
                    }
                }
                false // the normal one-step move still happens
            }
            else -> false
        }
    }

    val fastScroll = remember { BooleanArray(1) }
    val resolver = LocalContext.current.contentResolver
    // Read each time the navigation UI opens, so a change in developer options is picked up.
    val animationScale = remember {
        android.provider.Settings.Global.getFloat(resolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }
    val pivotSpec = remember { GoogleTvPivotSpec(fastScroll, animationScale) }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                // A held key switches scrolling to the short linear glide; a fresh press to the soft tap curve.
                fastScroll[0] = e.nativeKeyEvent.repeatCount > 0
                val code = e.nativeKeyEvent.keyCode
                val digit = when (code) {
                    in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 ->
                        code - android.view.KeyEvent.KEYCODE_0
                    in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 ->
                        code - android.view.KeyEvent.KEYCODE_NUMPAD_0
                    else -> -1
                }
                if (digit >= 0) {
                    if (e.nativeKeyEvent.repeatCount == 0 && typedNumber.length < 6) typedNumber += digit
                    return@onPreviewKeyEvent true
                }

                if (e.nativeKeyEvent.repeatCount > 0) {
                    val now = System.currentTimeMillis()
                    when (e.nativeKeyEvent.keyCode) {
                        KEYCODE_DPAD_LEFT,
                        KEYCODE_DPAD_RIGHT -> {
                            if (now - lastHorizontalRepeatAt < MotionScale.pace(HELD_STEP_MS)) {
                                return@onPreviewKeyEvent true
                            }
                            lastHorizontalRepeatAt = now
                        }
                        KEYCODE_DPAD_UP,
                        KEYCODE_DPAD_DOWN -> {
                            if (now - lastVerticalRepeatAt < MotionScale.pace(HELD_STEP_VERTICAL_MS)) {
                                return@onPreviewKeyEvent true
                            }
                            lastVerticalRepeatAt = now
                        }
                    }
                }
                false
            }
    ) {
        // Backdrop fades in over the video (and out again), the content follows it a beat later.
        Box(
            Modifier
                .fillMaxSize()
                .animateEnterExit(
                    enter = fadeIn(tween(180, easing = LinearEasing)),
                    exit = fadeOut(tween(140, easing = LinearEasing)),
                )
                .background(Color.Black)
        )

        Column(Modifier.fillMaxSize()) {
            TopBar(
                onSearch = onOpenSearch,
                onSettings = onOpenSettings,
                modifier = Modifier.animateEnterExit(
                    enter = fadeIn(tween(200, delayMillis = 40, easing = LinearEasing)),
                    exit = fadeOut(motionTween(100)),
                ),
            )

            Spacer(Modifier.weight(1f))

            PaneStackLayout(
                stack = stack,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateEnterExit(
                        enter = fadeIn(tween(220, delayMillis = 30, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(260, easing = Motion.Decelerate)) { it / 14 },
                        exit = fadeOut(motionTween(110)) +
                            slideOutVertically(tween(140, easing = FastOutLinearInEasing)) { it / 16 },
                    ),
            ) {
                // ── Recents (above the channels) ────────────────────────────────────
                if (recents.isEmpty()) {
                    Spacer(Modifier)
                } else {
                    Column {
                        Text(
                            stringResource(R.string.nav_recent),
                            fontSize = TextSize.Title,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            modifier = Modifier.padding(start = SAFE_H, bottom = Space.S),
                        )
                    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                        LazyRow(
                            state = recentRowState,
                            horizontalArrangement = Arrangement.spacedBy(Space.Row),
                            contentPadding = PaddingValues(horizontal = SAFE_H, vertical = Space.S),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.hasFocus) paneState.intValue = PANE_RECENTS }
                                .graphicsLayer { translationX = recentBounce.offset.value * density }
                                .onPreviewKeyEvent(
                                    railKeys(
                                        bounce = recentBounce,
                                        focused = focusedRecent,
                                        lastIndex = { recents.lastIndex },
                                        accelerate = false,
                                        up = null,
                                        down = ::toChannel,
                                    )
                                ),
                        ) {
                            itemsIndexed(recents, key = { _, ch -> ch.url }) { index, channel ->
                                RecentCard(
                                    channel = channel,
                                    onFocused = { focusedRecent[0] = index },
                                    onClick = { onChannelSelected(channel) },
                                    modifier = (if (index == 0) Modifier.focusRequester(recentFocus) else Modifier)
                                        .then(edgeLock(first = index == 0, last = index == recents.lastIndex)),
                                )
                            }
                        }
                    }
                    }
                }

                // ── Pane 0: Channels ──────────────────────────────────────────────────────
                Column {
                    // The row's heading names what it shows: the category, and how many channels are in it.
                    val rowName = if (shownGroup == "All") stringResource(R.string.nav_all_channels) else shownGroup
                    val rowSize = shownChannels.size
                    Text(
                        "$rowName · " + pluralStringResource(R.plurals.nav_channel_count, rowSize, rowSize),
                        fontSize = TextSize.Title,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        modifier = Modifier.padding(start = SAFE_H, bottom = Space.S),
                    )
                    Box {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                            LazyRow(
                                state = channelRowState,
                                horizontalArrangement = Arrangement.spacedBy(Space.Row),
                                contentPadding = PaddingValues(horizontal = SAFE_H, vertical = Space.S),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 100.dp) // keeps the panes still when the list is empty
                                    .onFocusChanged { if (it.hasFocus) paneState.intValue = PANE_CHANNELS }
                                    .graphicsLayer {
                                        translationX = channelBounce.offset.value * density
                                        translationY = railRise.value * density
                                        alpha = railAlpha.value
                                    }
                                    .onPreviewKeyEvent(
                                        railKeys(
                                            bounce = channelBounce,
                                            focused = focusedChannel,
                                            lastIndex = { shownChannels.lastIndex },
                                            accelerate = true,
                                            up = if (recents.isEmpty()) null else ::toRecents,
                                            down = ::toCategory,
                                        )
                                    ),
                            ) {
                                items(
                                    count = shownChannels.size,
                                    contentType = { "channel" },
                                ) { index ->
                                    // Copied out of the table once per card, and kept until the list changes.
                                    val channel = remember(shownChannels, index) { shownChannels[index] }
                                    val isLast = index == shownChannels.lastIndex
                                    ChannelCard(
                                        channel = channel,
                                        isCurrent = channel.url == currentUrl,
                                        isFav = channel.url in favs,
                                        onFocused = {
                                            focusedChannel[0] = index
                                            lastByGroup[shownGroup] = channel.url
                                        },
                                        onClick = { onChannelSelected(channel) },
                                        onLong = { onFavToggle(channel) },
                                        modifier = (
                                            if (channel.url == targetUrl) Modifier.focusRequester(currentChannelFocus)
                                            else Modifier
                                            ).then(edgeLock(first = index == 0, last = isLast)),
                                    )
                                }
                            }
                        }

                        // ── Pane 1: Categories ────────────────────────────────────────────────────
                        // While the first playlist of the session loads, the row shows empty cards in its own size,
                        // so the rail is in place before its channels arrive.
                        if (loadInProgress && shownChannels.isEmpty() && loadError == null) {
                            SkeletonCards()
                        }
                        if (shownChannels.isEmpty() && !loadInProgress) {
                            Column(
                                Modifier.align(Alignment.Center).padding(horizontal = SAFE_H),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                when {
                                    loadError != null -> {
                                        Text(
                                            loadError,
                                            fontSize = TextSize.Title,
                                            fontWeight = FontWeight.Medium,
                                            color = Color.White,
                                        )
                                        loadErrorDetail?.let {
                                            Spacer(Modifier.height(Space.S))
                                            Text(it, fontSize = TextSize.Label, color = TextSecondary, maxLines = 2)
                                        }
                                        Spacer(Modifier.height(Space.M))
                                        Box(Modifier.width(320.dp)) {
                                            Row2(stringResource(R.string.action_retry), false, fillWidth = true) { onRetryLoad() }
                                        }
                                    }
                                    else -> Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(Space.M),
                                    ) {
                                        // What is missing, and the way to fix it, instead of a bare sentence.
                                        Icon(
                                            if (shownGroup == "Favourites") Icons.Filled.Favorite else Icons.Filled.Search,
                                            contentDescription = null,
                                            tint = TextSecondary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Text(
                                            stringResource(
                                                when (shownGroup) {
                                                    "Favourites" -> R.string.nav_empty_favourites
                                                    "Recent" -> R.string.nav_empty_recent
                                                    else -> R.string.nav_empty_group
                                                }
                                            ),
                                            fontSize = TextSize.Title,
                                            color = TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                    LazyRow(
                        state = categoryRowState,
                        horizontalArrangement = Arrangement.spacedBy(Space.M),
                        contentPadding = PaddingValues(horizontal = SAFE_H, vertical = Space.S),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.hasFocus) paneState.intValue = PANE_CATEGORIES }
                            .graphicsLayer { translationX = categoryBounce.offset.value * density }
                            .onPreviewKeyEvent(
                                railKeys(
                                    bounce = categoryBounce,
                                    focused = focusedCategory,
                                    lastIndex = { groupNames.lastIndex + if (hiddenGroups.isEmpty()) 0 else 1 },
                                    accelerate = true,
                                    up = ::toChannel,
                                    down = ::toPlaylist,
                                )
                            ),
                    ) {
                        itemsIndexed(groupNames, key = { _, g -> g }, contentType = { _, _ -> "pill" }) { index, g ->
                            // The built-in categories are stored under English keys; their names come from resources.
                            val label = when (g) {
                                "All" -> stringResource(R.string.nav_all)
                                "Favourites" -> stringResource(R.string.nav_favourites)
                                "Recent" -> stringResource(R.string.nav_recent)
                                else -> g
                            }
val isLast = index == groupNames.lastIndex
                            val manageable = g != "All" && g != "Favourites"
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(Space.M),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Divides the built-in and pinned categories from the rest.
                                if (index == 1 + pinnedGroups.size) {
                                    Box(Modifier.width(2.dp).height(20.dp).background(DividerFaint))
                                }
                                PillTile(
                                    label = label,
                                    isSelected = g == group,
                                    leadingIcon = if (g == "Favourites") Icons.Filled.Favorite else null,
                                    onFocused = { focusedCategory[0] = index },
                                    onClick = { onGroupSelect(g) },
                                    onLongClick = if (manageable) ({ managedGroup = g }) else null,
                                    modifier = (if (g == group) Modifier.focusRequester(currentCategoryFocus) else Modifier)
                                        .then(edgeLock(first = index == 0, last = isLast && hiddenGroups.isEmpty())),
                                )
                            }
                        }
                        if (hiddenGroups.isNotEmpty()) {
                            item(key = "__hidden__") {
                                PillTile(
                                    label = stringResource(R.string.nav_hidden),
                                    isSelected = false,
                                    leadingIcon = null,
                                    onFocused = { focusedCategory[0] = groupNames.size },
                                    onClick = { showHidden = true },
                                    modifier = edgeLock(first = false, last = true),
                                )
                            }
                        }
                    }
                }

                // ── Pane 3: Playlists, with Settings and Exit fixed on the right ───────────
                Row(
                    Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.hasFocus) paneState.intValue = PANE_PLAYLISTS },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                        LazyRow(
                            state = playlistRowState,
                            horizontalArrangement = Arrangement.spacedBy(Space.M),
                            contentPadding = PaddingValues(start = SAFE_H, end = RAIL_END_FADE, top = Space.S, bottom = Space.S),
                            modifier = Modifier
                                .weight(1f)
                                // Pills fade out as they reach the fixed buttons.
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    if (playlistRowState.canScrollForward) {
                                        drawRect(
                                            brush = Brush.horizontalGradient(
                                                listOf(Color.Black, Color.Transparent),
                                                startX = size.width - RAIL_END_FADE.toPx(),
                                                endX = size.width,
                                            ),
                                            blendMode = BlendMode.DstIn,
                                        )
                                    }
                                }
                                .graphicsLayer { translationX = playlistBounce.offset.value * density }
                                .onPreviewKeyEvent(
                                    railKeys(
                                        bounce = playlistBounce,
                                        focused = focusedPlaylist,
                                        lastIndex = { playlists.size }, // the last item is "Add playlist"
                                        accelerate = false,
                                        up = ::toCategory,
                                        down = ::downFromPlaylists,
                                    )
                                ),
                        ) {
                            // Keyed by position: two playlists may share a link, and a repeated key throws here.
                            itemsIndexed(playlists) { index, pl ->
                                PillTile(
                                    label = pl.name,
                                    isSelected = index == active,
                                    leadingIcon = null,
                                    onFocused = { focusedPlaylist[0] = index },
                                    onClick = { onPlaylistSelected(index) },
                                    modifier = (
                                        if (index == active) Modifier.focusRequester(currentPlaylistFocus)
                                        else Modifier
                                        ).then(edgeLock(first = index == 0, last = false)),
                                )
                            }
                            item(key = "__add__") {
                                PillTile(
                                    label = stringResource(R.string.nav_add_playlist),
                                    isSelected = false,
                                    leadingIcon = Icons.Default.Add,
                                    onFocused = { focusedPlaylist[0] = playlists.size },
                                    onClick = onAddPlaylist,
                                    modifier = Modifier
                                        .focusRequester(addPlaylistFocus)
                                        .focusProperties { right = if (showExit) exitFocus else FocusRequester.Cancel }
                                        .then(edgeLock(first = playlists.isEmpty(), last = false)),
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Space.M),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(start = Space.S, end = SAFE_H)
                            .onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (e.nativeKeyEvent.keyCode) {
                                    KEYCODE_DPAD_UP -> toCategory()
                                    KEYCODE_DPAD_LEFT ->
                                        if (playlistRowState.layoutInfo.visibleItemsInfo.none { it.index == playlists.size }) {
                                            jumpTo(playlistRowState, playlists.size, addPlaylistFocus)
                                        } else false
                                    KEYCODE_DPAD_DOWN -> toApps() // IvyTV+ puts the apps below
                                    else -> false
                                }
                            },
                    ) {
                        // The top bar has the app's Settings; this row keeps only Exit.
                        // In launcher mode the Home button and the Apps row are the way out,
                        // so an Exit pill would only lead back to Ivy TV itself.
                        if (showExit) {
                            IconPill(
                                icon = Icons.AutoMirrored.Filled.ExitToApp,
                                description = stringResource(R.string.nav_exit),
                                tint = Destructive,
                                onClick = onOpenExit,

                                modifier = Modifier
                                    .focusRequester(exitFocus)
                                    .focusProperties { right = FocusRequester.Cancel },
                            )
                        }
                    }
                }

                // ── Pane 4: Android apps with Android Settings beside them (IvyTV+) ─────────
                if (apps != null) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                        AppsRail(
                            rail = rail,
                            visible = visibleApps,
                            removed = removedApps,
                            extra = extraApps,
                            listState = appsRowState,
                            bounce = appsBounce,
                            focused = focusedApp,
                            settingsFocus = appsFocus,
                            addAppsFocus = addAppsFocus,
                            keys = Modifier.onPreviewKeyEvent(
                                railKeys(
                                            bounce = appsBounce,
                                            focused = focusedApp,
                                            lastIndex = { appRowsCount - 1 }, // item 0 is the settings tile
                                            accelerate = false,
                                            up = ::upFromApps,
                                            down = null, // held Down stops here: this is the bottom rail
                                        ),
                            ),
                            onPaneFocus = { paneState.intValue = PANE_APPS },
                            onOpenApp = onOpenApp,
                            onOpenAndroidSettings = onOpenAndroidSettings,
                        )
                    }
                }
            }
        }
        // The number being typed goes to a channel's place in the row; it reads as part of the UI, on a chip.
        if (typedNumber.isNotEmpty()) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = SAFE_H, vertical = Space.Xl)
                    .background(Surface2, RoundedCornerShape(Corner.Card))
                    .padding(horizontal = Space.L, vertical = Space.S),
            ) {
                Text(typedNumber, fontSize = TextSize.Display, fontWeight = FontWeight.Medium, color = Color.White)
            }

        }

    }

    // While the exit animation plays, Back belongs to the player screen again.
    BackHandler(enabled = transition.targetState == EnterExitState.Visible) { onDismiss() }

    // Composed after the handler above, so Back closes a menu before it closes the navigation.
    val managed = managedGroup
    if (managed != null) {
        CategoryMenu(
            title = managed,
            options = listOf(
                MenuOption(stringResource(if (managed in pinnedGroups) R.string.menu_unpin else R.string.menu_pin)) {
                    onTogglePin(managed); managedGroup = null
                },
                MenuOption(stringResource(R.string.menu_hide)) { onHide(managed); managedGroup = null },
                MenuOption(stringResource(R.string.action_cancel)) { managedGroup = null },
                ),
            onDismiss = { managedGroup = null },
        )
    } else if (showHidden && hiddenGroups.isNotEmpty()) {
        CategoryMenu(
            title = stringResource(R.string.menu_show_hidden),
            options = hiddenGroups.map { g ->
                MenuOption(g) { onUnhide(g); if (hiddenGroups.size == 1) showHidden = false }
            },
            onDismiss = { showHidden = false },
        )
    }

    // Return focus to the selected category when a menu closes.
    // The long-press menu of an app tile.
    val openMenu = rail.menu
    if (openMenu != null) {
        CategoryMenu(
            title = openMenu.app.label,
            options = rail.options(openMenu, prefetchCtx, visibleApps),
            onDismiss = { rail.menu = null },
        )
    }

    // The list of apps taken off the rail, opened from the "Add apps" tile.
    val picking = rail.picking
    var pickingWasOpen by remember { mutableStateOf(false) }
    if (picking && removedApps.isNotEmpty()) {
        CategoryMenu(
            title = stringResource(R.string.apps_add),
            options = removedApps.map { app -> MenuOption(app.label) { rail.add(app.packageName); rail.picking = false } },
            onDismiss = { rail.picking = false },
        )
    }
    LaunchedEffect(picking) {
        if (picking) {
            pickingWasOpen = true
        } else if (pickingWasOpen) {
            pickingWasOpen = false
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            addAppsFocus.requestFocusWhenAttached()
        }
    }

    val menuOpen = managedGroup != null || (showHidden && hiddenGroups.isNotEmpty())
    LaunchedEffect(menuOpen) {
        if (menuOpen) {
            menuWasOpen[0] = true
        } else if (menuWasOpen[0]) {
            menuWasOpen[0] = false
            showHidden = false
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            toCategory()
        }
    }
}
