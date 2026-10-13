package com.example.tviptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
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
import coil3.request.allowHardware
import coil3.request.crossfade
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private val CardColor = Color(0xFF0D0D0D)
private val LOGO_SIZE_DP = 68.dp

/**
 * Exact copy of androidx.compose.foundation.gestures.PivotBringIntoViewSpec,
 * which is what the Android TV framework uses when FEATURE_LEANBACK is present.
 *
 * Values from the AndroidX source:
 *  - parentFraction = 0.3f     → focused item lands 30% from the leading edge
 *  - childFraction  = 0f       → the leading edge of the item aligns to that point
 *  - animation      = 125 ms, CubicBezier(0.25, 0.1, 0.25, 1.0)  → Google's snap
 */
@OptIn(ExperimentalFoundationApi::class)
private class GoogleTvPivotSpec : BringIntoViewSpec {

    private val parentFraction: Float = 0.3f
    private val childFraction: Float = 0f

    override val scrollAnimationSpec = tween<Float>(
        durationMillis = 125,
        easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1.0f),
    )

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
fun TvNavigationUi(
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
    channelRowState: LazyListState,
    initialFocusUrl: String?,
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
    val categoryRowState = rememberLazyListState()
    val playlistRowState = rememberLazyListState()
    val bottomColumnState = rememberLazyListState()

    var lastHorizontalRepeatAt by remember { mutableLongStateOf(0L) }
    var lastVerticalRepeatAt by remember { mutableLongStateOf(0L) }

    // Prefetch logos for ±5 neighbors of the currently focused card.
    val prefetchCtx = LocalContext.current
    LaunchedEffect(currentUrl) {
        val i = channels.indexOfFirst { it.url == currentUrl }
        if (i < 0) return@LaunchedEffect
        val from = (i - 5).coerceAtLeast(0)
        val to = (i + 5).coerceAtMost(channels.lastIndex)
        ChannelLogoPrefetcher.prefetch(
            context = prefetchCtx,
            channels = channels.subList(from, to + 1),
            limit = (to - from) + 1,
            decodePx = 200,
        )
    }

    val pivotSpec = remember { GoogleTvPivotSpec() }

    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF000000))
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    onUserActivity()

                    if (e.nativeKeyEvent.repeatCount > 0) {
                        val now = System.currentTimeMillis()
                        when (e.nativeKeyEvent.keyCode) {
                            android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (now - lastHorizontalRepeatAt < 100L) {
                                    return@onPreviewKeyEvent true
                                }
                                lastHorizontalRepeatAt = now
                            }
                            android.view.KeyEvent.KEYCODE_DPAD_UP,
                            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (now - lastVerticalRepeatAt < 200L) {
                                    return@onPreviewKeyEvent true
                                }
                                lastVerticalRepeatAt = now
                            }
                        }
                    }
                    false
                }
        ) {
            Column(Modifier.fillMaxSize()) {
                TopBarWithSearch(
                    nowPlaying = channels.firstOrNull { it.url == currentUrl },
                    onOpenSearchMode = onOpenSearchMode,
                )

                Spacer(Modifier.weight(1f))

                LazyColumn(
                    state = bottomColumnState,
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 1. CHANNEL RAIL
                    item {
                        LazyRow(
                            state = channelRowState,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(horizontal = 52.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            itemsIndexed(channels, key = { _, ch -> ch.url }) { index, channel ->
                                val isLast = index == channels.lastIndex
                                ChannelCard(
                                    channel = channel,
                                    number = index + 1,
                                    isCurrent = channel.url == currentUrl,
                                    isFav = channel.url in favs,
                                    onFocus = { url -> onChannelFocused(url) },
                                    onClick = { onChannelSelected(channel) },
                                    onLong = { onFavToggle(channel) },
                                    modifier = if (isLast) {
                                        Modifier.focusProperties { right = FocusRequester.Cancel }
                                    } else Modifier,
                                )
                            }
                        }
                    }

                    // 2. CATEGORY RAIL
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
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(groupNames, key = { it }) { g ->
                                val label = if (g == "Favorites") "★ Favorites (${favs.size})" else g
                                val isLast = g == groupNames.lastOrNull()
                                PillTile(
                                    label = label,
                                    isSelected = g == group,
                                    leadingIcon = null,
                                    onClick = { onGroupSelect(g) },
                                    modifier = if (isLast) {
                                        Modifier.focusProperties { right = FocusRequester.Cancel }
                                    } else Modifier,
                                )
                            }
                        }
                    }

                    // 3. PLAYLIST RAIL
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

                    // 4. SETTINGS RAIL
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
                                                // Let the focus system find the nearest
                                                // focusable item (which will be a channel
                                                // card above, since this is the bottom row).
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

    BackHandler(enabled = true) { onDismiss() }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TopBarWithSearch(
    nowPlaying: Channel?,
    onOpenSearchMode: () -> Unit,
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
        Modifier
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

        SearchPill(onOpenSearch = onOpenSearchMode)

        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.width(360.dp),
        ) {
            Text(
                text = nowPlaying?.name ?: "—",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = nowPlaying?.group ?: "",
                fontSize = 12.sp,
                color = Color(0xFFBDBDBD),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
                .allowHardware(true)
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
