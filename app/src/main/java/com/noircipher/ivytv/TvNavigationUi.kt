package com.noircipher.ivytv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

private val CardColor = Color(0xFF0D0D0D)
private val LOGO_SIZE_DP = CHANNEL_LOGO_DP.dp

// Held-key pacing: one focus step per HELD_STEP_MS, animated over the same span (see GoogleTvPivotSpec).
private const val HELD_STEP_MS = 90L
private const val HELD_STEP_VERTICAL_MS = 160L

// Predictive prefetch window, in cards, ahead of / behind the direction of travel.
private const val PREFETCH_AHEAD = 14
private const val PREFETCH_BEHIND = 4

/**
 * Google-TV style pivot: the focused item settles at 30% of the row. A single press glides with a soft
 * decelerating curve; while a key is held ([fast][0]) every step is a short linear tween, so consecutive
 * steps chain into one continuous glide instead of a stop-start stutter.
 */
@OptIn(ExperimentalFoundationApi::class)
private class GoogleTvPivotSpec(private val fast: BooleanArray) : BringIntoViewSpec {
    private val parentFraction: Float = 0.3f
    private val childFraction: Float = 0f

    private val tap = tween<Float>(durationMillis = 240, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
    private val held = tween<Float>(durationMillis = HELD_STEP_MS.toInt(), easing = LinearEasing)

    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float>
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

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AnimatedVisibilityScope.TvNavigationUi(
    channels: List<Channel>,
    currentUrl: String,
    favs: Set<String>,
    query: String,
    groupNames: List<String>,
    group: String,
    recent: List<String>,
    recentSearches: List<String>,
    playlists: List<Playlist>,
    active: Int,
    onChannelFocused: (String) -> Unit,
    onUserActivity: () -> Unit,
    onQueryChange: (String) -> Unit,
    onGroupSelect: (String) -> Unit,
    onChannelSelected: (Channel) -> Unit,
    onFavToggle: (Channel) -> Unit,
    onPlaylistSelected: (Int) -> Unit,
    onAddPlaylist: () -> Unit,
    onOpenSettings: () -> Unit,
    onRecentSearchPicked: (String) -> Unit,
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

    // Once, when the rail opens: focus the playing channel (or the first card if it isn't in this list).
    // No fixed delay — retry frame by frame until the card is attached.
    LaunchedEffect(Unit) {
        if (openFocusUrl != null) currentChannelFocus.requestFocusWhenAttached()
        else searchPillFocus.requestFocusWhenAttached()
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
                val range = if (forward) {
                    (first - PREFETCH_BEHIND).coerceAtLeast(0)..(last + PREFETCH_AHEAD).coerceAtMost(channels.lastIndex)
                } else {
                    (first - PREFETCH_AHEAD).coerceAtLeast(0)..(last + PREFETCH_BEHIND).coerceAtMost(channels.lastIndex)
                }
                if (range.isEmpty()) return@collect
                val fresh = channels.subList(range.first, range.last + 1)
                    .filter { ch -> ch.logo?.let { prefetched.add(it) } == true }
                if (fresh.isNotEmpty()) {
                    ChannelLogoPrefetcher.prefetch(prefetchCtx, fresh, limit = fresh.size)
                }
            }
    }

    // Down from the channel row lands on the selected category, down from the category row on the selected
    // playlist (scrolling it into view first if it's off-screen). Held keys don't skip rows.
    fun jumpDown(
        state: LazyListState,
        index: Int,
        target: FocusRequester,
    ): Boolean {
        if (index < 0) return false
        scope.launch {
            if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
            target.requestFocusWhenAttached()
        }
        return true
    }
    val groupIndex = groupNames.indexOf(group)

    val fastScroll = remember { BooleanArray(1) }
    val pivotSpec = remember { GoogleTvPivotSpec(fastScroll) }

    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
        Box(
            Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    onUserActivity()

                    // A held key switches scrolling to the short linear glide; a fresh press to the soft tap curve.
                    fastScroll[0] = e.nativeKeyEvent.repeatCount > 0

                    if (e.nativeKeyEvent.repeatCount > 0) {
                        val now = System.currentTimeMillis()
                        when (e.nativeKeyEvent.keyCode) {
                            android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (now - lastHorizontalRepeatAt < HELD_STEP_MS) {
                                    return@onPreviewKeyEvent true
                                }
                                lastHorizontalRepeatAt = now
                            }
                            android.view.KeyEvent.KEYCODE_DPAD_UP,
                            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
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
                                slideInVertically(tween(260, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))) { it / 14 },
                            exit = fadeOut(tween(110, easing = LinearEasing)) +
                                slideOutVertically(tween(140, easing = FastOutLinearInEasing)) { it / 16 },
                        ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item {
                        LazyRow(
                            state = channelRowState,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(horizontal = 52.dp, vertical = 6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown &&
                                        e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                                    ) {
                                        if (e.nativeKeyEvent.repeatCount > 0) true
                                        else jumpDown(categoryRowState, groupIndex, currentCategoryFocus)
                                    } else false
                                },
                        ) {
                            itemsIndexed(channels, key = { _, ch -> ch.url }, contentType = { _, _ -> "channel" }) { index, channel ->
                                val isLast = index == channels.lastIndex
                                ChannelCard(
                                    channel = channel,
                                    number = index + 1,
                                    isCurrent = channel.url == currentUrl,
                                    isFav = channel.url in favs,
                                    onFocus = { url -> onChannelFocused(url) },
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

                    item {
                        LazyRow(
                            state = categoryRowState,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(
                                start = 68.dp,
                                end = 52.dp,
                                top = 6.dp,
                                bottom = 6.dp,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown &&
                                        e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                                    ) {
                                        if (e.nativeKeyEvent.repeatCount > 0) true
                                        else jumpDown(playlistRowState, active, currentPlaylistFocus)
                                    } else false
                                },
                        ) {
                            items(groupNames, key = { it }, contentType = { "pill" }) { g ->
                                val label = if (g == "Favorites") "★ Favorites (${favs.size})" else g
                                val isLast = g == groupNames.lastOrNull()
                                PillTile(
                                    label = label,
                                    isSelected = g == group,
                                    leadingIcon = null,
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

                    item {
                        LazyRow(
                            state = playlistRowState,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(
                                start = 68.dp,
                                end = 52.dp,
                                top = 6.dp,
                                bottom = 6.dp,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            itemsIndexed(playlists, key = { _, p -> p.url }) { index, pl ->
                                PillTile(
                                    label = pl.name,
                                    isSelected = index == active,
                                    leadingIcon = null,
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
                                    onClick = onAddPlaylist,
                                    modifier = Modifier.focusProperties {
                                        right = FocusRequester.Cancel
                                    },
                                )
                            }
                        }
                    }

                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(
                                start = 68.dp,
                                end = 52.dp,
                                top = 6.dp,
                                bottom = 6.dp,
                            ),
                            modifier = Modifier.fillMaxWidth(),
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
                                            if (e.type == KeyEventType.KeyDown &&
                                                e.nativeKeyEvent.keyCode ==
                                                android.view.KeyEvent.KEYCODE_DPAD_DOWN &&
                                                e.nativeKeyEvent.repeatCount == 0
                                            ) {
                                                true
                                            } else false
                                        },
                                )
                            }
                        }
                    }

                    item { Spacer(Modifier.height(32.dp)) }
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
            .padding(horizontal = 48.dp, vertical = 24.dp),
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelCard(
    channel: Channel,
    number: Int,
    isCurrent: Boolean,
    isFav: Boolean,
    onFocus: (String) -> Unit,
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

    val shape = RoundedCornerShape(12.dp)

    Column(
        Modifier
            .onFocusChanged { if (it.isFocused) onFocus(channel.url) }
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
                if (logoRequest != null) {
                    AsyncImage(
                        model = logoRequest,
                        imageLoader = AppImageLoader.instance,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(logoSize),
                    )
                }
                if (isCurrent) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .background(Color(0xFFE53935), RoundedCornerShape(4.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text("LIVE", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                if (isFav) {
                    Text(
                        "★",
                        fontSize = 14.sp,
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
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "#$number",
            fontSize = 11.sp,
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
            .height(40.dp)
            .then(modifier),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(8.dp))
            } else if (isSelected) {
                Box(Modifier.size(6.dp).background(Color.White, RoundedCornerShape(50)))
                Spacer(Modifier.width(10.dp))
            }
            Text(
                label,
                fontSize = 13.sp,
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
