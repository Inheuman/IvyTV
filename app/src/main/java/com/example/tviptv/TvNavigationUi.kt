package com.example.tviptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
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

/**
 * YouTube TV style widely-spread gradient.
 * Keeps the center fully transparent (so a white video stays white)
 * while heavily darkening the top and bottom edges for text readability.
 */
private val YouTubeTvScrimStops: Array<Pair<Float, Color>> = arrayOf(
    // Top Edge: Dark, fades out quickly
    0.00f to Color.Black.copy(alpha = 0.80f),
    0.15f to Color.Black.copy(alpha = 0.40f),
    0.30f to Color.Transparent, // Fully transparent by 30% down

    // Center: Completely clear (0% opacity) so the video is bright
    0.50f to Color.Transparent,

    // Bottom Edge: Fades back in for controls
    0.70f to Color.Transparent,
    0.85f to Color.Black.copy(alpha = 0.50f),
    1.00f to Color.Black.copy(alpha = 0.90f)
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvNavigationUi(
    channels: List<Channel>,
    currentUrl: String,
    favs: Set<String>,
    query: String,
    groupNames: List<String>,
    group: String,
    recent: List<String>,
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
    onDismiss: () -> Unit,
) {
    val categoryRowState = rememberLazyListState()
    val playlistRowState = rememberLazyListState()
    val bottomColumnState = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }
    val searchResultsState = rememberLazyListState()

    val channelFocusRequesters = remember(channels) {
        channels.map { FocusRequester() }
    }

    val filteredChannels = remember(channels, query) {
        if (query.isEmpty()) emptyList()
        else channels.filter {
            it.name.contains(query, ignoreCase = true) ||
            it.group.contains(query, ignoreCase = true)
        }
    }

    var searchOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val targetIndex = initialFocusUrl
            ?.let { url -> channels.indexOfFirst { it.url == url } }
            ?.takeIf { it >= 0 }
            ?: channels.indexOfFirst { it.url == currentUrl }.coerceAtLeast(0)
        channelFocusRequesters.getOrNull(targetIndex)?.requestWhenReady()
    }

    LaunchedEffect(currentUrl) {
        val index = channels.indexOfFirst { it.url == currentUrl }
        if (index >= 0) {
            channelRowState.animateScrollToItem(index)
        }
    }

    LaunchedEffect(query) {
        searchOpen = query.isNotEmpty()
    }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) onUserActivity()
                false
            }
    ) {
        // Base scrim — uses the YouTube TV wide spread gradient.
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(colorStops = YouTubeTvScrimStops))
        )

        Column(Modifier.fillMaxSize()) {
            // Top bar — natural height. No weighted spacer here.
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp, vertical = 24.dp)
            ) {
                TopBar(
                    nowPlaying = channels.firstOrNull { it.url == currentUrl },
                    onOpenSettings = onOpenSettings
                )
            }

            // Search bar (centered).
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                YuTubeSearchBar(
                    query = query,
                    onQuery = {
                        onQueryChange(it)
                        searchOpen = it.isNotEmpty()
                    },
                    searchFocus = searchFocus,
                    modifier = Modifier.width(520.dp)
                )
            }

            // Search results dropdown.
            AnimatedVisibility(
                visible = searchOpen && filteredChannels.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .padding(horizontal = 48.dp, vertical = 12.dp)
                        .background(Color(0xFF1A1A1A), RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    LazyColumn(
                        state = searchResultsState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredChannels, key = { it.url }) { channel ->
                            SearchResultItem(
                                channel = channel,
                                isSelected = channel.url == currentUrl,
                                onClick = {
                                    onChannelSelected(channel)
                                    onQueryChange("")
                                    searchOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // This spacer pushes everything below it to the bottom of the screen
            Spacer(Modifier.weight(1f))

            if (!searchOpen) {
                // Unified vertical scroller for all three rails.
                // No bottom padding here — we want the content to extend to the edge.
                LazyColumn(
                    state = bottomColumnState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            drawContent()

                            val sideFadePx = 120.dp.toPx()
                            val bottomFadePx = 64.dp.toPx()

                            // Right fade.
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0.00f to Color.Transparent,
                                    1.00f to Color(0xAA000000),
                                    startX = size.width - sideFadePx,
                                    endX = size.width
                                ),
                                topLeft = Offset(size.width - sideFadePx, 0f),
                                size = Size(sideFadePx, size.height)
                            )

                            // Left fade.
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0.00f to Color(0xAA000000),
                                    1.00f to Color.Transparent,
                                    startX = 0f,
                                    endX = sideFadePx
                                ),
                                topLeft = Offset.Zero,
                                size = Size(sideFadePx, size.height)
                            )

                            // Bottom fade.
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.Transparent,
                                    1.00f to Color(0xAA000000),
                                    startY = size.height - bottomFadePx,
                                    endY = size.height
                                ),
                                topLeft = Offset(0f, size.height - bottomFadePx),
                                size = Size(size.width, bottomFadePx)
                            )
                        },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 1. CHANNEL RAIL
                    item {
                        FadingRail(state = channelRowState) {
                            itemsIndexed(channels, key = { _, ch -> ch.url }) { index, channel ->
                                val isLastChannel = index == channels.lastIndex
                                
                                ChannelCard(
                                    channel = channel,
                                    number = index + 1,
                                    isCurrent = channel.url == currentUrl,
                                    isFav = channel.url in favs,
                                    focusRequester = channelFocusRequesters.getOrNull(index),
                                    onFocus = { onChannelFocused(channel.url) },
                                    onClick = { onChannelSelected(channel) },
                                    onLong = { onFavToggle(channel) },
                                    modifier = if (isLastChannel) {
                                        Modifier.focusProperties { right = FocusRequester.Cancel }
                                    } else Modifier
                                )
                            }
                        }
                    }

                    // 2. CATEGORY RAIL - Aligned via contentPadding
                    item {
                        LazyRow(
                            state = categoryRowState,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            // 👇 FIX: Use 4-param overload with top/bottom instead of vertical
                            contentPadding = PaddingValues(
                                start = 68.dp,
                                end = 52.dp,
                                top = 6.dp,
                                bottom = 6.dp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRestorer()
                        ) {
                            items(groupNames, key = { it }) { g ->
                                val label =
                                    if (g == "Favorites") "★ Favorites (${favs.size})" else g
                                val isLastCategory = g == groupNames.lastOrNull()
                                PillTile(
                                    label = label,
                                    isSelected = g == group,
                                    leadingIcon = null,
                                    onClick = { onGroupSelect(g) },
                                    modifier = if (isLastCategory) {
                                        Modifier.focusProperties { right = FocusRequester.Cancel }
                                    } else Modifier
                                )
                            }
                        }
                    }

                    // 3. PLAYLIST RAIL - Aligned via contentPadding
                    item {
                        LazyRow(
                            state = playlistRowState,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            // 👇 FIX: Use 4-param overload with top/bottom instead of vertical
                            contentPadding = PaddingValues(
                                start = 68.dp,
                                end = 52.dp,
                                top = 6.dp,
                                bottom = 6.dp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRestorer()
                        ) {
                            itemsIndexed(playlists, key = { _, p -> p.url }) { index, pl ->
                                val isLastPlaylist = index == playlists.lastIndex
                                PillTile(
                                    label = pl.name,
                                    isSelected = index == active,
                                    leadingIcon = null,
                                    onClick = { onPlaylistSelected(index) },
                                    modifier = if (isLastPlaylist) {
                                        Modifier.focusProperties { right = FocusRequester.Cancel }
                                    } else Modifier
                                )
                            }
                            item(key = "__add__") {
                                PillTile(
                                    label = "Add playlist",
                                    isSelected = false,
                                    leadingIcon = Icons.Default.Add,
                                    onClick = onAddPlaylist,
                                    modifier = Modifier.focusProperties { right = FocusRequester.Cancel }
                                )
                            }
                        }
                    }

                    // Safe-zone spacer at the very bottom.
                    item {
                        Spacer(Modifier.height(32.dp))
                    }
                }
            }
        }

        // Top fade overlay — drawn last so it sits above the top bar and search bar.
        Box(
            Modifier
                .fillMaxWidth()
                .height(180.dp)
                .align(Alignment.TopCenter)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.00f to Color(0x88000000),
                            1.00f to Color.Transparent,
                            startY = 0f,
                            endY = size.height
                        ),
                        topLeft = Offset.Zero,
                        size = size
                    )
                }
        )
    }

    BackHandler(enabled = true) { onDismiss() }
}

@Composable
private fun FadingRail(
    state: LazyListState,
    modifier: Modifier = Modifier,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 52.dp, vertical = 6.dp),
        modifier = modifier
            .fillMaxWidth()
            .focusRestorer(),
        content = content
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TopBar(
    nowPlaying: Channel?,
    onOpenSettings: () -> Unit,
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
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = fmt.format(Date(now)),
            fontSize = 40.sp,
            fontWeight = FontWeight.Light,
            color = Color.White,
            style = TextStyle(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.8f),
                    offset = Offset(1.5f, 1.5f),
                    blurRadius = 4f
                )
            )
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = nowPlaying?.name ?: "—",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.8f),
                            offset = Offset(1.5f, 1.5f),
                            blurRadius = 4f
                        )
                    )
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = nowPlaying?.group ?: "",
                    fontSize = 12.sp,
                    color = Color(0xFFBDBDBD),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.7f),
                            offset = Offset(1f, 1f),
                            blurRadius = 3f
                        )
                    )
                )
            }
            Spacer(Modifier.width(14.dp))
            SettingsButton(onClick = onOpenSettings)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingsButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val container = if (focused) Color.White else Color(0x991C1C1C)
    val content = if (focused) Color.Black else Color.White

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = container,
            contentColor = content,
            focusedContainerColor = container,
            focusedContentColor = content,
        ),
        modifier = Modifier
            .size(42.dp)
            .onFocusChanged { focused = it.isFocused }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Default.Settings,
                contentDescription = "Settings",
                tint = content,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun YuTubeSearchBar(
    query: String,
    onQuery: (String) -> Unit,
    searchFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateFloatAsState(
        targetValue = if (focused) 1f else 0.3f,
        label = "searchBorderAlpha"
    )

    val shape = RoundedCornerShape(24.dp)
    Surface(
        onClick = { searchFocus.requestFocus() },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x33000000),
            focusedContainerColor = Color(0x4D000000),
        ),
        modifier = modifier
            .height(44.dp)
            .focusRequester(searchFocus)
            .onFocusChanged { focused = it.isFocused }
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        "Search channels…",
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SearchResultItem(
    channel: Channel,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
        ),
        label = "searchItemScale"
    )

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) Color(0xFF2A2A2A) else Color(0x4D2A2A2A),
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF3A3A3A),
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    channel.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.8f),
                            offset = Offset(1f, 1f),
                            blurRadius = 2f
                        )
                    )
                )
                Text(
                    channel.group,
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.7f),
                            offset = Offset(1f, 1f),
                            blurRadius = 2f
                        )
                    )
                )
            }
            if (isSelected) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(Color.White, RoundedCornerShape(50))
                )
            }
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
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val thumbWidth = 150.dp
    val thumbHeight = 90.dp
    val logoPx = with(density) { 40.dp.roundToPx() }
    val logoRequest: ImageRequest? = channel.logo?.let {
        ImageRequest.Builder(ctx)
            .data(it)
            .size(logoPx, logoPx)
            .crossfade(false)
            .allowHardware(true)
            .build()
    }

    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
        ),
        label = "channelCardScale"
    )

    val shape = RoundedCornerShape(10.dp)

    Column(
        Modifier
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .width(thumbWidth)
            .then(modifier)
    ) {
        Surface(
            onClick = onClick,
            onLongClick = onLong,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color(0xFF1F1F1F),
                contentColor = Color.White,
                focusedContainerColor = Color(0xFF2A2A2A),
                focusedContentColor = Color.White,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border.None,
                focusedBorder = Border(
                    border = BorderStroke(2.dp, Color.White),
                    shape = shape
                )
            ),
            modifier = Modifier
                .width(thumbWidth)
                .height(thumbHeight)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(Color(0xFF161616)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    channel.name.take(2).uppercase(),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0x44FFFFFF)
                )
                if (logoRequest != null) {
                    AsyncImage(
                        model = logoRequest,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(40.dp)
                    )
                }

                if (isCurrent) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp)
                            .background(Color(0xFFE53935), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            "LIVE",
                            fontSize = 9.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (isFav) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .background(Color(0x99000000), RoundedCornerShape(50))
                            .padding(3.dp)
                    ) {
                        Text("★", fontSize = 9.sp, color = Color(0xFFFFD54F))
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        Text(
            channel.name,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 15.sp,
            modifier = Modifier.padding(horizontal = 2.dp),
            style = TextStyle(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.8f),
                    offset = Offset(1f, 1f),
                    blurRadius = 2f
                )
            )
        )

        Spacer(Modifier.height(1.dp))

        Text(
            "#$number",
            fontSize = 10.sp,
            color = Color(0xFFAAAAAA),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
            style = TextStyle(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.8f),
                    offset = Offset(1f, 1f),
                    blurRadius = 2f
                )
            )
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
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) Color(0xFF2A2A2A) else Color(0xFF1A1A1A),
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF2A2A2A),
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = shape
            )
        ),
        modifier = Modifier
            .height(40.dp)
            .then(modifier)
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(
                    leadingIcon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(8.dp))
            } else if (isSelected) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(Color.White, RoundedCornerShape(50))
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                label,
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) Color.White else Color(0xFFDDDDDD),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.8f),
                        offset = Offset(1f, 1f),
                        blurRadius = 2f
                    )
                )
            )
        }
    }
}
