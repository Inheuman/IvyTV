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

private val CardColor = Surface1
private val LOGO_SIZE_DP = CHANNEL_LOGO_DP.dp

// Held-key pacing: one focus step per HELD_STEP_MS, animated over the same span (see GoogleTvPivotSpec). Compose
// scales that glide by the animator duration scale, so the pacing is scaled with it (MotionScale.pace), and the
// steps chain into one continuous glide at every scale instead of stopping and starting between them.
private const val HELD_STEP_MS = 90L
private const val HELD_STEP_VERTICAL_MS = 160L

// Holding left/right on the channel row speeds up: one extra card per step after the first threshold, two
// after the second.
private const val ACCEL_FIRST_MS = 1200L
private const val ACCEL_SECOND_MS = 3000L

// Predictive prefetch window, in cards, ahead of / behind the direction of travel.
private const val PREFETCH_AHEAD = 14
private const val PREFETCH_BEHIND = 4

// Category-switch transition of the channel rail.
private const val RAIL_FADE_OUT_MS = 90
private const val RAIL_FADE_IN_MS = 200
private const val RAIL_RISE_DP = 14f

/**
 * Google-TV style pivot for the horizontal rows: the focused item settles at 30% of the row. A single press
 * glides with a soft decelerating curve; while a key is held ([fast][0]) every step is a short linear tween,
 * so consecutive steps chain into one continuous glide instead of a stop-start stutter.
 *
 * Keys repeat in real time, but the TV's "Animator duration scale" shortens or stretches animations. The held
 * step is divided by that [scale], so it still lasts until the next step; otherwise the row stops and starts.
 */
@OptIn(ExperimentalFoundationApi::class)
private class GoogleTvPivotSpec(private val fast: BooleanArray, scale: Float) : BringIntoViewSpec {
    private val parentFraction: Float = 0.3f
    private val childFraction: Float = 0f

    private val tap = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    private val held = tween<Float>(
        durationMillis = (HELD_STEP_MS / if (scale > 0f) scale else 1f).toInt(),
        easing = LinearEasing
    )

    override val scrollAnimationSpec: AnimationSpec<Float>
        get() = if (fast[0]) held else tap

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        val leadingEdge = offset
        val sizeOfItem = size
        val childSmallerThanParent = sizeOfItem <= containerSize

        val initialTargetForLeadingEdge =
            parentFraction * containerSize - (childFraction * sizeOfItem)

        val spaceAvailable = containerSize - initialTargetForLeadingEdge
        val targetForLeadingEdge = if (childSmallerThanParent && spaceAvailable < sizeOfItem) {
            containerSize - sizeOfItem
        } else {
            initialTargetForLeadingEdge
        }

        return leadingEdge - targetForLeadingEdge
    }
}

// The bottom area is a stack of panes. Only a window of it is on screen at a time: channels + categories
// with the playlists pane peeking in from the bottom edge; focus on playlists slides everything up so playlists
// are in view and settings peeks; focus on settings slides to the end of the stack; IvyTV+ adds a row of the
// TV's Android apps below it. Same vertical paging as Google TV's home screen, where the focused row decides
// how far the page has scrolled.
private const val PANE_RECENTS = 0
private const val PANE_CHANNELS = 1
private const val PANE_CATEGORIES = 2
private const val PANE_PLAYLISTS = 3
private const val PANE_APPS = 4
private const val PANE_COUNT = 5
private const val MAX_RECENTS = 10

private val PANE_GAP = 12.dp // plus 6dp padding in each row = 24dp between rows
private val RAIL_END_FADE = 48.dp

/** How much of the next pane shows below the last fully visible one. */
private val PANE_PEEK = 30.dp

/** Panes that have slid up past the top edge fade out over this distance instead of being cut off hard. */
private val PANE_TOP_FADE = 44.dp

/**
 * The stack slide. A spring, which the animator duration scale does not touch: at 0.5x the 320 ms tween
 * had ten frames for the whole move and stepped. With animations removed (scale 0) it snaps.
 */
private val PANE_SLIDE: AnimationSpec<Float>
    get() = if (MotionScale.factor <= 0f) snap()
    else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/** Scroll position and measured geometry of the pane stack. Geometry is written during measure, read on focus. */
private class PaneStack {
    val offset = Animatable(0f)
    val tops = IntArray(PANE_COUNT)
    val heights = IntArray(PANE_COUNT)
    var viewportHeight = 0
    var gap = 0
    var peek = 0
    var bottomPad = 0
    /** The last pane with content: the one that rests above the bottom margin. An IvyTV+ row that is switched off is empty. */
    var lastPane = PANE_PLAYLISTS

    /**
     * Scroll offset (px) that puts [pane] fully in view with the pane after it peeking. The last pane has
     * nothing to peek, so it rests above the bottom safe margin instead. Channels and categories share
     * offset 0: the viewport is exactly as tall as those two panes plus the peek.
     */
    fun targetFor(pane: Int): Float {
        // At rest the recents, channels and categories are all in view, without sliding.
        if (pane == PANE_RECENTS || pane == PANE_CHANNELS) return 0f
        if (pane == PANE_CATEGORIES) {
            return (tops[pane] + heights[pane] - viewportHeight).coerceAtLeast(0).toFloat()
        }
        val last = lastPane
        val bottom = tops[pane] + heights[pane]
        val wantedBottom = if (pane == last) bottom + bottomPad else bottom + gap + peek
        val maxOffset = tops[last] + heights[last] + bottomPad - viewportHeight
        return (wantedBottom - viewportHeight).coerceIn(0, maxOf(0, maxOffset)).toFloat()
    }
}

/**
 * Lays the four panes out one under the other and shows a window of them. The window is as tall as
 * "channels + categories + peek" and is clipped to its bounds, so whatever sits beyond it is simply not shown.
 * The slide is a placement-only change (no recomposition, no re-measure).
 */
@Composable
private fun PaneStackLayout(
    stack: PaneStack,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val fadePx = with(LocalDensity.current) { PANE_TOP_FADE.toPx() }
    Layout(
        content = content,
        modifier = modifier
            .clipToBounds()
            .graphicsLayer {
                // An offscreen buffer costs memory, so it is only used while the fade is showing.
                compositingStrategy =
                    if (stack.offset.value > 0.5f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                val f = (stack.offset.value / fadePx).coerceIn(0f, 1f)
                if (stack.offset.value > 0.5f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 1f - f),
                            1f to Color.Black,
                            startY = 0f,
                            endY = fadePx,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val childConstraints = Constraints(minWidth = w, maxWidth = w, minHeight = 0, maxHeight = Constraints.Infinity)
        val placeables = measurables.map { it.measure(childConstraints) }

        val gap = PANE_GAP.roundToPx()
        var y = 0
        for (i in 0 until PANE_COUNT) {
            val h = placeables.getOrNull(i)?.height ?: 0
            stack.tops[i] = y
            stack.heights[i] = h
            if (h > 0) y += h + gap // an empty recents pane takes no room at all
        }
        stack.gap = gap
        stack.peek = PANE_PEEK.roundToPx()
        stack.bottomPad = SAFE_BOTTOM.roundToPx()
        stack.lastPane = (PANE_APPS downTo PANE_RECENTS).firstOrNull { stack.heights[it] > 0 } ?: PANE_CHANNELS
        val base = stack.tops[PANE_CATEGORIES] + stack.heights[PANE_CATEGORIES] + gap + stack.peek
        // Take up half of the spare height too, which lifts the whole stack off the bottom edge.
        val viewport = if (constraints.hasBoundedHeight && constraints.maxHeight > base)
            base + (constraints.maxHeight - base) / 2 else constraints.maxHeight
        stack.viewportHeight = viewport

        layout(w, viewport) {
            // Read here, so an animating offset only re-places the panes.
            val off = stack.offset.value.roundToInt()
            placeables.forEachIndexed { i, p -> p.place(0, stack.tops[i] - off) }
        }
    }
}

/** A short nudge in the direction pressed when a row has nowhere further to go. */
private class EdgeBounce {
    val offset = Animatable(0f)

    suspend fun play(direction: Int) {
        // The nudge snaps once the scale would leave it a frame or two; the spring return is not scaled anyway.
        offset.animateTo(direction * 9f, motionTween(60))
        offset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    }
}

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

    // IvyTV+ app rail: apps taken off the rail stay in it, dimmed, so they can be put back; disabled apps
    // stay too, so they can be re-enabled from the same long-press menu. Both survive a restart.
    var appsHidden by remember { mutableStateOf(prefs.getStringSet("apps_hidden", emptySet()).orEmpty()) }
    var appsDisabled by remember { mutableStateOf(prefs.getStringSet("apps_disabled", emptySet()).orEmpty()) }
    var appMenu by remember { mutableStateOf<AppMenu?>(null) }
    fun persistAppSets() {
        prefs.edit().putStringSet("apps_hidden", appsHidden).putStringSet("apps_disabled", appsDisabled).apply()
    }
    val visibleApps = apps.orEmpty().filter { it.packageName !in appsHidden && it.packageName !in appsDisabled }
    val removedApps = apps.orEmpty().filter { it.packageName in appsHidden && it.packageName !in appsDisabled }
    val extraApps by produceState<List<AppEntry>>(emptyList(), apps, appsDisabled) {
        val known = apps.orEmpty().map { it.packageName }.toSet()
        value = appsDisabled.filter { it !in known }.mapNotNull { pkg -> disabledApp(prefetchCtx, pkg) }
    }
    val appRowsCount = 1 + visibleApps.size + removedApps.size + extraApps.size

    fun appMenuOptions(menu: AppMenu): List<Pair<String, () -> Unit>> {
        val app = menu.app
        val options = mutableListOf<Pair<String, () -> Unit>>()
        if (menu.disabled) {
            options += "Enable" to {
                if (app.enable(prefetchCtx)) {
                    appsDisabled = appsDisabled - app.packageName
                    persistAppSets()
                } else {
                    app.openInfo(prefetchCtx)
                }
                appMenu = null
            }
        }
        if (menu.hidden) {
            options += "Add to rail" to {
                appsHidden = appsHidden - app.packageName
                persistAppSets()
                appMenu = null
            }
        } else {
            options += "Remove from rail" to {
                appsHidden = appsHidden + app.packageName
                persistAppSets()
                appMenu = null
            }
        }
        options += "Force stop" to { forceStop(prefetchCtx, app.packageName); appMenu = null }
        if (!menu.disabled) {
            options += "Disable" to {
                if (app.disable(prefetchCtx)) {
                    appsDisabled = appsDisabled + app.packageName
                    persistAppSets()
                } else {
                    app.openInfo(prefetchCtx)
                }
                appMenu = null
            }
        }
        options += "Uninstall" to { app.uninstall(prefetchCtx); appMenu = null }
        options += "App info" to { app.openInfo(prefetchCtx); appMenu = null }
        return options
    }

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
            val firstVisible = list.window(from, PREFETCH_AHEAD)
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
        snapshotFlow {
            val v = channelRowState.layoutInfo.visibleItemsInfo
            if (v.isEmpty()) null else v.first().index to v.last().index
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (first, last) ->
                val forward = lastFirst < 0 || first >= lastFirst
                lastFirst = first
                val range = prefetchRange(first, last, forward, shownChannels.lastIndex, PREFETCH_AHEAD, PREFETCH_BEHIND)
                if (range.isEmpty()) return@collect
                val fresh = shownChannels.window(range.first, range.last - range.first + 1)
                    .filter { ch -> ch.logo?.let { prefetched.add(it) } == true }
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
                .background(Color(0xFF000000))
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
                            "Recent",
                            fontSize = TextSize.Title,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            modifier = Modifier.padding(start = SAFE_H, bottom = 6.dp),
                        )
                    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                        LazyRow(
                            state = recentRowState,
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            contentPadding = PaddingValues(horizontal = SAFE_H, vertical = 6.dp),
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
                Box {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                        LazyRow(
                            state = channelRowState,
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            contentPadding = PaddingValues(horizontal = SAFE_H, vertical = 6.dp),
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
                    if (shownChannels.isEmpty()) {
                        Column(
                            Modifier.align(Alignment.Center).padding(horizontal = SAFE_H),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                when {
                                    loadError != null -> loadError
                                    loadInProgress -> "Loading channels\u2026"
                                    shownGroup == "Favourites" -> "No favourites yet: hold OK on a channel to add to favourites"
                                    shownGroup == "Recent" -> "Nothing watched yet"
                                    else -> "No channels here"
                                },
                                fontSize = TextSize.Title,
                                color = Color(0xFFCCCCCC),
                            )
                            if (loadError != null) {
                                Spacer(Modifier.height(12.dp))
                                Box(Modifier.width(320.dp)) {
                                    Row2("Retry", false, fillWidth = true) { onRetryLoad() }
                                }
                            }
                        }
                    }
                }
                CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                    LazyRow(
                        state = categoryRowState,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = SAFE_H, vertical = 6.dp),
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
                            val label = g
                            val isLast = index == groupNames.lastIndex
                            val manageable = g != "All" && g != "Favourites"
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Divides the built-in and pinned categories from the rest.
                                if (index == 1 + pinnedGroups.size) {
                                    Box(Modifier.width(2.dp).height(20.dp).background(Color.White.copy(alpha = 0.35f)))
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
                                    label = "Hidden",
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
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(start = SAFE_H, end = RAIL_END_FADE, top = 6.dp, bottom = 6.dp),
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
                                    label = "Add playlist",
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
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(start = 8.dp, end = SAFE_H)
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
                                description = "Exit",
                                tint = Color(0xFFFF3B30),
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
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.hasFocus) paneState.intValue = PANE_APPS },
                    ) {
                        Text(
                            "Apps",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            modifier = Modifier.padding(start = SAFE_H),
                        )
                        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                            LazyRow(
                                state = appsRowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(start = SAFE_H, end = SAFE_H, top = 6.dp, bottom = 6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { translationX = appsBounce.offset.value * density }
                                    .onPreviewKeyEvent(
                                        railKeys(
                                            bounce = appsBounce,
                                            focused = focusedApp,
                                            lastIndex = { appRowsCount - 1 }, // item 0 is the settings tile
                                            accelerate = false,
                                            up = ::upFromApps,
                                            down = null, // held Down stops here: this is the bottom rail
                                        )
                                    ),
                            ) {
                                item(key = "__android_settings__") {
                                    SettingsTile(
                                        onClick = onOpenAndroidSettings,
                                        onFocused = { focusedApp[0] = 0 },
                                        modifier = Modifier.focusRequester(appsFocus)
                                            .then(edgeLock(first = true, last = appRowsCount == 1)),
                                    )
                                }
                                itemsIndexed(visibleApps, key = { _, app -> app.packageName }) { index, app ->
                                    AppTile(
                                        app = app,
                                        onClick = { onOpenApp(app) },
                                        onFocused = { focusedApp[0] = 1 + index },
                                        onLongClick = { appMenu = AppMenu(app, hidden = false, disabled = false) },
                                        modifier = Modifier.then(
                                            edgeLock(first = false, last = index == visibleApps.lastIndex && removedApps.isEmpty() && extraApps.isEmpty())),
                                    )
                                }
                                itemsIndexed(removedApps, key = { _, app -> app.packageName }) { index, app ->
                                    AppTile(
                                        app = app,
                                        onClick = { onOpenApp(app) },
                                        onFocused = { focusedApp[0] = 1 + visibleApps.size + index },
                                        onLongClick = { appMenu = AppMenu(app, hidden = true, disabled = false) },
                                        dimmed = true,
                                        modifier = Modifier.then(
                                            edgeLock(first = false, last = index == removedApps.lastIndex && extraApps.isEmpty())),
                                    )
                                }
                                itemsIndexed(extraApps, key = { _, app -> app.packageName }) { index, app ->
                                    AppTile(
                                        app = app,
                                        // A disabled app cannot be started; App info is where it is turned back on.
                                        onClick = { app.openInfo(prefetchCtx) },
                                        onFocused = { focusedApp[0] = 1 + visibleApps.size + removedApps.size + index },
                                        onLongClick = { appMenu = AppMenu(app, hidden = app.packageName in appsHidden, disabled = true) },
                                        dimmed = true,
                                        modifier = Modifier.then(edgeLock(first = false, last = index == extraApps.lastIndex)),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (typedNumber.isNotEmpty()) {
            Text(
                typedNumber,
                fontSize = TextSize.Display,
                color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = SAFE_H, vertical = 24.dp),
            )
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
                (if (managed in pinnedGroups) "Unpin" else "Pin to front") to {
                    onTogglePin(managed); managedGroup = null
                },
                "Hide category" to { onHide(managed); managedGroup = null },
                "Cancel" to { managedGroup = null },
            ),
            onDismiss = { managedGroup = null },
        )
    } else if (showHidden && hiddenGroups.isNotEmpty()) {
        CategoryMenu(
            title = "Show a hidden category",
            options = hiddenGroups.map { g ->
                g to { onUnhide(g); if (hiddenGroups.size == 1) showHidden = false }
            },
            onDismiss = { showHidden = false },
        )
    }

    // Return focus to the selected category when a menu closes.
    // The long-press menu of an app tile.
    val openMenu = appMenu
    if (openMenu != null) {
        CategoryMenu(
            title = openMenu.app.label,
            options = appMenuOptions(openMenu),
            onDismiss = { appMenu = null },
        )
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TopBar(
    onSearch: (voice: Boolean) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val fmt = remember {
        SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "hh:mm a", Locale.getDefault())
    }

    Row(
        modifier.fillMaxWidth().padding(horizontal = SAFE_H, vertical = SearchBarSpec.VerticalMargin)
            .height(SearchBarSpec.Height),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(R.drawable.ivytv_logo),
            contentDescription = "Ivy TV",
            modifier = Modifier.height(32.dp),
        )
        Box(Modifier.width(1.dp).height(24.dp).background(Color(0x55FFFFFF)))
        TopButton("Search", { onSearch(false) }) { Icon(Icons.Default.Search, "Search") }
        TopButton("Voice search", { onSearch(true) }) {
            Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_mic), "Voice search")
        }
        Spacer(Modifier.weight(1f))
        TopButton("Settings", onSettings) {
            Icon(Icons.Default.Settings, null)
            Spacer(Modifier.width(8.dp))
            androidx.tv.material3.Text("Settings")
        }
        Text(fmt.format(Date(now)), fontSize = 18.sp, color = Color.White)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TopButton(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        modifier = Modifier.height(40.dp),
    ) {
        Row(Modifier.fillMaxHeight().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides androidx.tv.material3.LocalContentColor.current
            ) { content() }
        }
    }
}

/** Initials on a tinted tile — shown until a logo has loaded, and for channels with no logo (or a broken one). */
@Composable
private fun LogoPlaceholder(name: String, size: androidx.compose.ui.unit.Dp) {
    val hue = remember(name) { (name.hashCode().toLong().let { abs(it) } % 360L).toFloat() }
    val initials = remember(name) {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && it[0].isLetterOrDigit() }
        when {
            words.isEmpty() -> "?"
            words.size == 1 -> words[0].take(2)
            else -> "${words[0][0]}${words[1][0]}"
        }.uppercase()
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(Corner.Large))
            .background(Color.hsv(hue, 0.45f, 0.30f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, fontSize = TextSize.Headline, fontWeight = FontWeight.Bold, color = Color.hsv(hue, 0.30f, 0.92f))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelCard(
    channel: Channel,
    isCurrent: Boolean,
    isFav: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val thumbWidth = 132.dp
    val thumbHeight = 64.dp
    val logoSize = LOGO_SIZE_DP
    val logoPx = with(density) { logoSize.roundToPx() }
    val logoWidthPx = with(density) { CHANNEL_LOGO_WIDTH_DP.dp.roundToPx() }

    val logoRequest: ImageRequest? = remember(channel.logo, logoPx) {
        channel.logo?.let {
            ImageRequest.Builder(ctx)
                .data(it)
                .size(logoWidthPx, logoPx) // must match ChannelLogoPrefetcher
                .crossfade(false)
                .build()
        }
    }
    var logoLoaded by remember(channel.logo) { mutableStateOf(false) }

    val shape = RoundedCornerShape(Corner.Card)

    Column(
        Modifier
            // hasFocus, not isFocused: the focus target is the Surface inside this Column.
            .onFocusChanged { if (it.hasFocus) onFocused() }
            .width(thumbWidth)
            .then(modifier),
    ) {
        Surface(
            onClick = onClick,
            onLongClick = onLong,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = focusRingColors(container = CardColor),
            border = focusRingBorder(shape),
            modifier = Modifier
                .width(thumbWidth)
                .height(thumbHeight),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(CardColor),
                contentAlignment = Alignment.Center,
            ) {
                if (!logoLoaded) LogoPlaceholder(channel.name, logoSize)
                if (logoRequest != null) {
                    AsyncImage(
                        model = logoRequest,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        onSuccess = { logoLoaded = true },
                        onError = { logoLoaded = false },
                        modifier = Modifier.size(CHANNEL_LOGO_WIDTH_DP.dp, logoSize),
                    )
                }
                if (isCurrent) {
                    StreamBadge(Modifier.align(Alignment.BottomEnd).padding(6.dp))
                }
                if (isFav) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = "Favourite",
                        tint = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(16.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // One line, like the recents cards: a rail is as tall as its tallest *visible* card, so a name that
        // wraps would make the rail grow and shrink while scrolling, shifting it up and down.
        Text(
            channel.name,
            fontSize = TextSize.Label,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

    }
}

/** A still, red "streaming" symbol on a white chip at the playing channel's bottom-right corner. */
@Composable
private fun StreamBadge(modifier: Modifier = Modifier) {
    Canvas(
        modifier
            .background(Color(0xCCFFFFFF), RoundedCornerShape(Corner.Small))
            .padding(2.5.dp)
            .size(12.dp, 10.dp)
    ) {
        val red = Color(0xFFFF3B30)
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = 1.25.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        drawCircle(red, 1.5.dp.toPx(), center)
        for (radius in listOf(3.25.dp.toPx(), 5.25.dp.toPx())) {
            for (start in listOf(-45f, 135f)) {
                drawArc(
                    red, start, 90f, useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2, radius * 2), style = stroke
                )
            }
        }
    }
}

/** A shorter card for the recents rail: logo and a one-line name. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RecentCard(
    channel: Channel,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Corner.Card)
    var logoLoaded by remember(channel.logo) { mutableStateOf(false) }
    Column(Modifier.onFocusChanged { if (it.hasFocus) onFocused() }.width(132.dp).then(modifier)) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = focusRingColors(container = CardColor),
            border = focusRingBorder(shape),
            modifier = Modifier.width(132.dp).height(64.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (!logoLoaded) LogoPlaceholder(channel.name, 48.dp)
                if (channel.logo != null) {
                    AsyncImage(
                        model = channel.logo,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        onSuccess = { logoLoaded = true },
                        modifier = Modifier.size(96.dp, 48.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(channel.name, fontSize = TextSize.Label, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Locks focus at the ends of a rail: Left on the first item and Right on the last do nothing instead of
 * letting the focus search wander off to some other row. (The edge bounce animation is separate, in railKeys.)
 */
private fun edgeLock(first: Boolean, last: Boolean): Modifier =
    if (!first && !last) Modifier
    else Modifier.focusProperties {
        if (first) left = FocusRequester.Cancel
        if (last) right = FocusRequester.Cancel
    }

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PillTile(
    label: String,
    isSelected: Boolean,
    leadingIcon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(CardColor, if (isSelected) Color.White else Color(0xFFDDDDDD)),
        border = focusRingBorder(shape),
        modifier = Modifier
            .height(36.dp)
            .onFocusChanged { if (it.hasFocus) onFocused() }
            .then(modifier),
    ) {
        Row(
            Modifier.fillMaxHeight().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = androidx.tv.material3.LocalContentColor.current, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
            } else if (isSelected) {
                Box(Modifier.size(6.dp).background(androidx.tv.material3.LocalContentColor.current, RoundedCornerShape(50)))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                label,
                fontSize = TextSize.Label,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                color = androidx.tv.material3.LocalContentColor.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A round button with only an icon. [tint] keeps its own colour; null follows the selection colour. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IconPill(
    icon: ImageVector,
    description: String,
    tint: Color?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(CardColor),
        border = focusRingBorder(shape),
        modifier = modifier.size(36.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = description,
                tint = tint ?: androidx.tv.material3.LocalContentColor.current,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Requests focus as soon as the target is attached and laid out, retrying once per frame (no fixed delay). */
private suspend fun FocusRequester.requestFocusWhenAttached(tries: Int = 30) {
    repeat(tries) {
        if (runCatching { requestFocus() }.getOrDefault(false)) return
        androidx.compose.runtime.withFrameNanos { }
    }
}
