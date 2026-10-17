package com.noircipher.ivytv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

private val CardColor = Color(0xFF0D0D0D)
private val LOGO_SIZE_DP = CHANNEL_LOGO_DP.dp

// Held-key pacing: one focus step per HELD_STEP_MS, animated over the same span (see GoogleTvPivotSpec).
private const val HELD_STEP_MS = 90L
private const val HELD_STEP_VERTICAL_MS = 160L

// Holding left/right on the channel row speeds up: one extra card per step after the first threshold, two
// after the second.
private const val ACCEL_FIRST_MS = 900L
private const val ACCEL_SECOND_MS = 2200L

// Predictive prefetch window, in cards, ahead of / behind the direction of travel.
private const val PREFETCH_AHEAD = 14
private const val PREFETCH_BEHIND = 4

/**
 * Google-TV style pivot for the horizontal rows: the focused item settles at 30% of the row. A single press
 * glides with a soft decelerating curve; while a key is held ([fast][0]) every step is a short linear tween,
 * so consecutive steps chain into one continuous glide instead of a stop-start stutter.
 */
@OptIn(ExperimentalFoundationApi::class)
private class GoogleTvPivotSpec(private val fast: BooleanArray) : BringIntoViewSpec {
    private val parentFraction: Float = 0.3f
    private val childFraction: Float = 0f

    private val tap = tween<Float>(durationMillis = 240, easing = Motion.Standard)
    private val held = tween<Float>(durationMillis = HELD_STEP_MS.toInt(), easing = LinearEasing)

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

/**
 * Vertical movement between rails: scroll only as far as needed to bring the row into view (no pivot — a
 * pivot belongs to a horizontal strip), with a slower settle than the horizontal glide.
 */
@OptIn(ExperimentalFoundationApi::class)
private class RailVerticalSpec : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 300, easing = Motion.Standard)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailingEdge = offset + size
        return when {
            offset >= 0f && trailingEdge <= containerSize -> 0f
            offset < 0f && trailingEdge > containerSize -> 0f
            abs(offset) < abs(trailingEdge - containerSize) -> offset
            else -> trailingEdge - containerSize
        }
    }
}

/** A short nudge in the direction pressed when a row has nowhere further to go. */
private class EdgeBounce {
    val offset = Animatable(0f)

    suspend fun play(direction: Int) {
        offset.animateTo(direction * 9f, tween(60, easing = LinearEasing))
        offset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AnimatedVisibilityScope.TvNavigationUi(
    channels: List<Channel>,
    currentUrl: String,
    favs: Set<String>,
    groupNames: List<String>,
    group: String,
    playlists: List<Playlist>,
    active: Int,
    onGroupSelect: (String) -> Unit,
    onChannelSelected: (Channel) -> Unit,
    onFavToggle: (Channel) -> Unit,
    onPlaylistSelected: (Int) -> Unit,
    onAddPlaylist: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearchMode: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Rows are created already scrolled to the selected item (one item of lead-in, which lands the
    // selection near the pivot), so the rail opens in its final position instead of jumping after a delay.
    val openFocusUrl = remember {
        if (channels.any { it.url == currentUrl }) currentUrl else channels.firstOrNull()?.url
    }
    val openIndex = remember { channels.indexOfFirst { it.url == openFocusUrl }.coerceAtLeast(0) }
    val channelRowState = rememberLazyListState((openIndex - 1).coerceAtLeast(0))
    val categoryRowState = rememberLazyListState((groupNames.indexOf(group) - 1).coerceAtLeast(0))
    val playlistRowState = rememberLazyListState((active - 1).coerceAtLeast(0))
    val bottomColumnState = rememberLazyListState()

    var lastHorizontalRepeatAt by remember { mutableLongStateOf(0L) }
    var lastVerticalRepeatAt by remember { mutableLongStateOf(0L) }

    val searchPillFocus = remember { FocusRequester() }
    val currentChannelFocus = remember { FocusRequester() }
    val currentCategoryFocus = remember { FocusRequester() }
    val currentPlaylistFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    // Index of the card / pill that currently holds focus in each row (-1 = none); read only by key handlers.
    val focusedChannel = remember { intArrayOf(-1) }
    val focusedCategory = remember { intArrayOf(-1) }
    val focusedPlaylist = remember { intArrayOf(-1) }
    val channelBounce = remember { EdgeBounce() }
    val categoryBounce = remember { EdgeBounce() }
    val playlistBounce = remember { EdgeBounce() }
    val holdStartAt = remember { LongArray(1) }

    // Once, when the rail opens: focus the playing channel (or the first card if it isn't in this list).
    // No fixed delay — retry frame by frame until the card is attached.
    LaunchedEffect(Unit) {
        if (openFocusUrl != null) currentChannelFocus.requestFocusWhenAttached()
        else searchPillFocus.requestFocusWhenAttached()
    }

    // Picking another category swaps the channel list under the row; put the row back where a viewer expects
    // it (on the playing channel if it's in the new list, else the start) instead of keeping a stale offset.
    val firstGroupPass = remember { booleanArrayOf(true) }
    LaunchedEffect(group) {
        if (firstGroupPass[0]) { firstGroupPass[0] = false; return@LaunchedEffect }
        val i = channels.indexOfFirst { it.url == currentUrl }
        channelRowState.scrollToItem(if (i < 0) 0 else (i - 1).coerceAtLeast(0))
    }

    // Predictive prefetch: as the row scrolls, decode the logos just beyond the visible window in the direction
    // of travel (plus a few behind). Already-requested logos are skipped.
    val prefetchCtx = LocalContext.current
    val prefetched = remember { HashSet<String>() }
    LaunchedEffect(channels) {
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
                val range = prefetchRange(first, last, forward, channels.lastIndex, PREFETCH_AHEAD, PREFETCH_BEHIND)
                if (range.isEmpty()) return@collect
                val fresh = channels.subList(range.first, range.last + 1)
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
    fun toPlayingChannel() =
        jumpTo(channelRowState, channels.indexOfFirst { it.url == openFocusUrl }, currentChannelFocus)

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
                    action == null -> false
                    repeatCount > 0 -> true
                    else -> action()
                }
            }
            KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> {
                val dir = if (kc == KEYCODE_DPAD_RIGHT) 1 else -1
                val now = System.currentTimeMillis()
                if (repeatCount == 0) {
                    holdStartAt[0] = now
                    val i = focused[0]
                    if (i >= 0 && ((dir > 0 && i >= lastIndex()) || (dir < 0 && i <= 0))) {
                        scope.launch { bounce.play(dir) }
                    }
                } else if (accelerate) {
                    if (holdStartAt[0] == 0L) holdStartAt[0] = now
                    val held = now - holdStartAt[0]
                    val extra = when {
                        held > ACCEL_SECOND_MS -> 2
                        held > ACCEL_FIRST_MS -> 1
                        else -> 0
                    }
                    repeat(extra) {
                        focusManager.moveFocus(if (dir > 0) FocusDirection.Right else FocusDirection.Left)
                    }
                }
                false // the normal one-step move still happens
            }
            else -> false
        }
    }

    val fastScroll = remember { BooleanArray(1) }
    val pivotSpec = remember { GoogleTvPivotSpec(fastScroll) }
    val verticalSpec = remember { RailVerticalSpec() }

    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalSpec) {
        Box(
            Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                    // A held key switches scrolling to the short linear glide; a fresh press to the soft tap curve.
                    fastScroll[0] = e.nativeKeyEvent.repeatCount > 0

                    if (e.nativeKeyEvent.repeatCount > 0) {
                        val now = System.currentTimeMillis()
                        when (e.nativeKeyEvent.keyCode) {
                            KEYCODE_DPAD_LEFT,
                            KEYCODE_DPAD_RIGHT -> {
                                if (now - lastHorizontalRepeatAt < HELD_STEP_MS) {
                                    return@onPreviewKeyEvent true
                                }
                                lastHorizontalRepeatAt = now
                            }
                            KEYCODE_DPAD_UP,
                            KEYCODE_DPAD_DOWN -> {
                                if (now - lastVerticalRepeatAt < HELD_STEP_VERTICAL_MS) {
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
                TopBarWithSearch(
                    onOpenSearchMode = onOpenSearchMode,
                    searchPillFocus = searchPillFocus,
                    modifier = Modifier.animateEnterExit(
                        enter = fadeIn(tween(200, delayMillis = 40, easing = LinearEasing)),
                        exit = fadeOut(tween(100, easing = LinearEasing)),
                    ),
                )

                Spacer(Modifier.weight(1f))

                LazyColumn(
                    state = bottomColumnState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateEnterExit(
                            enter = fadeIn(tween(220, delayMillis = 30, easing = FastOutSlowInEasing)) +
                                slideInVertically(tween(260, easing = Motion.Decelerate)) { it / 14 },
                            exit = fadeOut(tween(110, easing = LinearEasing)) +
                                slideOutVertically(tween(140, easing = FastOutLinearInEasing)) { it / 16 },
                        ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // ── Channels ──────────────────────────────────────────────────────────────
                    item {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                            LazyRow(
                                state = channelRowState,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                contentPadding = PaddingValues(horizontal = SAFE_H, vertical = 6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { translationX = channelBounce.offset.value * density }
                                    .onPreviewKeyEvent(
                                        railKeys(
                                            bounce = channelBounce,
                                            focused = focusedChannel,
                                            lastIndex = { channels.lastIndex },
                                            accelerate = true,
                                            up = null,
                                            down = ::toCategory,
                                        )
                                    ),
                            ) {
                                itemsIndexed(
                                    channels,
                                    key = { _, ch -> ch.url },
                                    contentType = { _, _ -> "channel" },
                                ) { index, channel ->
                                    val isLast = index == channels.lastIndex
                                    ChannelCard(
                                        channel = channel,
                                        number = index + 1,
                                        isCurrent = channel.url == currentUrl,
                                        isFav = channel.url in favs,
                                        onFocused = { focusedChannel[0] = index },
                                        onClick = { onChannelSelected(channel) },
                                        onLong = { onFavToggle(channel) },
                                        modifier = if (channel.url == openFocusUrl) {
                                            Modifier.focusRequester(currentChannelFocus)
                                        } else if (isLast) {
                                            Modifier.focusProperties { right = FocusRequester.Cancel }
                                        } else Modifier,
                                    )
                                }
                            }
                        }
                    }

                    // ── Categories ────────────────────────────────────────────────────────────
                    item {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                            LazyRow(
                                state = categoryRowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = SAFE_H, vertical = 6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { translationX = categoryBounce.offset.value * density }
                                    .onPreviewKeyEvent(
                                        railKeys(
                                            bounce = categoryBounce,
                                            focused = focusedCategory,
                                            lastIndex = { groupNames.lastIndex },
                                            accelerate = false,
                                            up = ::toPlayingChannel,
                                            down = ::toPlaylist,
                                        )
                                    ),
                            ) {
                                itemsIndexed(groupNames, key = { _, g -> g }, contentType = { _, _ -> "pill" }) { index, g ->
                                    val label = if (g == "Favorites") "★ Favorites (${favs.size})" else g
                                    val isLast = index == groupNames.lastIndex
                                    PillTile(
                                        label = label,
                                        isSelected = g == group,
                                        leadingIcon = null,
                                        onFocused = { focusedCategory[0] = index },
                                        onClick = { onGroupSelect(g) },
                                        modifier = (if (g == group) Modifier.focusRequester(currentCategoryFocus) else Modifier)
                                            .then(
                                                if (isLast) Modifier.focusProperties { right = FocusRequester.Cancel }
                                                else Modifier
                                            ),
                                    )
                                }
                            }
                        }
                    }

                    // ── Playlists ─────────────────────────────────────────────────────────────
                    item {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                            LazyRow(
                                state = playlistRowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = SAFE_H, vertical = 6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { translationX = playlistBounce.offset.value * density }
                                    .onPreviewKeyEvent(
                                        railKeys(
                                            bounce = playlistBounce,
                                            focused = focusedPlaylist,
                                            lastIndex = { playlists.size }, // playlists + the "Add playlist" pill
                                            accelerate = false,
                                            up = ::toCategory,
                                            down = null,
                                        )
                                    ),
                            ) {
                                itemsIndexed(playlists, key = { _, p -> p.url }) { index, pl ->
                                    PillTile(
                                        label = pl.name,
                                        isSelected = index == active,
                                        leadingIcon = null,
                                        onFocused = { focusedPlaylist[0] = index },
                                        onClick = { onPlaylistSelected(index) },
                                        modifier = if (index == active) Modifier.focusRequester(currentPlaylistFocus)
                                        else Modifier,
                                    )
                                }
                                item(key = "__add__") {
                                    PillTile(
                                        label = "Add playlist",
                                        isSelected = false,
                                        leadingIcon = Icons.Default.Add,
                                        onFocused = { focusedPlaylist[0] = playlists.size },
                                        onClick = onAddPlaylist,
                                        modifier = Modifier.focusProperties {
                                            right = FocusRequester.Cancel
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // ── Settings ──────────────────────────────────────────────────────────────
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = SAFE_H, vertical = 6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPreviewKeyEvent(
                                    railKeys(
                                        bounce = playlistBounce,
                                        focused = intArrayOf(-1),
                                        lastIndex = { 0 },
                                        accelerate = false,
                                        up = ::toPlaylist,
                                        down = null,
                                    )
                                ),
                        ) {
                            item(key = "__settings__") {
                                PillTile(
                                    label = "Settings",
                                    isSelected = false,
                                    leadingIcon = Icons.Default.Settings,
                                    onClick = onOpenSettings,
                                    modifier = Modifier
                                        .focusProperties {
                                            right = FocusRequester.Cancel
                                            down = FocusRequester.Cancel
                                        }
                                        .onPreviewKeyEvent { e ->
                                            e.type == KeyEventType.KeyDown &&
                                                e.nativeKeyEvent.keyCode == KEYCODE_DPAD_DOWN &&
                                                e.nativeKeyEvent.repeatCount == 0
                                        },
                                )
                            }
                        }
                    }

                    item { Spacer(Modifier.height(SAFE_BOTTOM)) }
                }
            }
        }
    }

    // While the exit animation plays, Back belongs to the player screen again.
    BackHandler(enabled = transition.targetState == EnterExitState.Visible) { onDismiss() }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TopBarWithSearch(
    onOpenSearchMode: () -> Unit,
    searchPillFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val fmt = remember { SimpleDateFormat("h:mm", Locale.getDefault()) }

    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = SAFE_H, vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = fmt.format(Date(now)),
            fontSize = 40.sp,
            fontWeight = FontWeight.Light,
            color = Color.White,
            modifier = Modifier.width(200.dp),
        )
        SearchPill(
            onOpenSearch = onOpenSearchMode,
            focusRequester = searchPillFocus,
        )
        Box(Modifier.width(200.dp))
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
            .clip(RoundedCornerShape(14.dp))
            .background(Color.hsv(hue, 0.45f, 0.30f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.hsv(hue, 0.30f, 0.92f))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelCard(
    channel: Channel,
    number: Int,
    isCurrent: Boolean,
    isFav: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val thumbWidth = 220.dp
    val thumbHeight = 132.dp
    val logoSize = LOGO_SIZE_DP
    val logoPx = with(density) { logoSize.roundToPx() }

    val logoRequest: ImageRequest? = remember(channel.logo, logoPx) {
        channel.logo?.let {
            ImageRequest.Builder(ctx)
                .data(it)
                .size(logoPx, logoPx)
                .crossfade(false)
                .build()
        }
    }
    var logoLoaded by remember(channel.logo) { mutableStateOf(false) }

    val shape = RoundedCornerShape(12.dp)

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
            colors = ClickableSurfaceDefaults.colors(
                containerColor = CardColor,
                contentColor = Color.White,
                focusedContainerColor = CardColor,
                focusedContentColor = Color.White,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border.None,
                focusedBorder = Border(
                    border = BorderStroke(2.dp, Color.White),
                    shape = shape,
                ),
            ),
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
                        imageLoader = AppImageLoader.instance,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        onSuccess = { logoLoaded = true },
                        onError = { logoLoaded = false },
                        modifier = Modifier.size(logoSize),
                    )
                }
                if (isCurrent) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .background(Color(0xFFE53935), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("LIVE", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                if (isFav) {
                    Text(
                        "★",
                        fontSize = 16.sp,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            channel.name,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "#$number",
            fontSize = 13.sp,
            color = Color(0xFFAAAAAA),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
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
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = CardColor,
            contentColor = Color.White,
            focusedContainerColor = CardColor,
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = shape,
            ),
        ),
        modifier = Modifier
            .height(44.dp)
            .onFocusChanged { if (it.hasFocus) onFocused() }
            .then(modifier),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            } else if (isSelected) {
                Box(Modifier.size(7.dp).background(Color.White, RoundedCornerShape(50)))
                Spacer(Modifier.width(10.dp))
            }
            Text(
                label,
                fontSize = 15.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) Color.White else Color(0xFFDDDDDD),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
