package com.example.tviptv

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
 * TV launcher-style overlay sitting on top of the fullscreen video.
 *
 * Layout (top → bottom, revealed by scrolling):
 *   1. Top bar: clock left, currently-playing channel + category right, gear icon.
 *   2. "Channel List"   — horizontal rail of channel tiles.
 *   3. "Categories"     — horizontal rail of group tiles.
 *   4. "Playlists"      — horizontal rail of playlist tiles + an "Add" tile.
 *
 * The overlay tells its owner when the user is still navigating via [onUserActivity],
 * so the auto-dismiss timer only counts idle time.
 */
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
    val channelRowState = rememberLazyListState()
    val categoryRowState = rememberLazyListState()
    val playlistRowState = rememberLazyListState()
    val columnState = rememberLazyListState()
    val channelRailFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }

    // Autofocus the first channel tile so the first D-pad press is useful.
    LaunchedEffect(Unit) { channelRailFocus.requestWhenReady() }

    // Scroll the channel rail to the currently-playing item when the overlay opens.
    LaunchedEffect(channels, currentUrl) {
        val i = channels.indexOfFirst { it.url == currentUrl }
        if (i >= 0) channelRowState.scrollToItem(i.coerceAtLeast(0))
    }

    Box(
        Modifier
            .fillMaxSize()
            // Every key press inside the overlay resets the auto-dismiss timer.
            // Not consumed (returns false), so children still handle the event.
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) onUserActivity()
                false
            }
    ) {

        // ── Scrim: transparent at the top, opaque at the bottom ──
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color(0x00000000),
                        0.35f to Color(0x66000000),
                        0.70f to Color(0xCC000000),
                        1.00f to Color(0xE6000000),
                    )
                )
        )

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 56.dp, vertical = 32.dp)
        ) {

            // ── Top bar ──
            TopBar(
                nowPlaying = channels.firstOrNull { it.url == currentUrl },
                onOpenSettings = onOpenSettings
            )

            Spacer(Modifier.height(24.dp))

            // ── Scrolling stack of rails. Rails below the fold peek at the
            //    bottom edge so the user knows there's more to scroll to. ──
            LazyColumn(
                state = columnState,
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(28.dp)
            ) {

                // ── Row 1: Channel List ──
                item {
                    Column {
                        Text(
                            text = "Channel List",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )

                        if (query.isNotEmpty() || group == "Search") {
                            SearchField(
                                query = query,
                                onQuery = onQueryChange,
                                searchFocus = searchFocus,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                            )
                        }

                        LazyRow(
                            state = channelRowState,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth().focusRestorer()
                        ) {
                            itemsIndexed(channels, key = { _, ch -> ch.url }) { index, channel ->
                                ChannelTile(
                                    channel = channel,
                                    number = index + 1,
                                    isCurrent = channel.url == currentUrl,
                                    isFav = channel.url in favs,
                                    focusRequester = if (index == 0) channelRailFocus else null,
                                    onClick = { onChannelSelected(channel) },
                                    onLong = { onFavToggle(channel) }
                                )
                            }
                        }
                    }
                }

                // ── Row 2: Categories ──
                item {
                    Column {
                        Text(
                            text = "Categories",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                        LazyRow(
                            state = categoryRowState,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(groupNames, key = { it }) { g ->
                                val label =
                                    if (g == "Favorites") "★ Favorites (${favs.size})" else g
                                CategoryTile(
                                    label = label,
                                    isSelected = g == group,
                                    onClick = { onGroupSelect(g) }
                                )
                            }
                        }
                    }
                }

                // ── Row 3: Playlists (with an Add tile, same size as the rest) ──
                item {
                    Column {
                        Text(
                            text = "Playlists",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                        LazyRow(
                            state = playlistRowState,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(playlists, key = { _, p -> p.url }) { index, pl ->
                                PlaylistTile(
                                    label = pl.name,
                                    isSelected = index == active,
                                    isAddTile = false,
                                    onClick = { onPlaylistSelected(index) }
                                )
                            }
                            item(key = "__add__") {
                                PlaylistTile(
                                    label = "Add playlist",
                                    isSelected = false,
                                    isAddTile = true,
                                    onClick = onAddPlaylist
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    BackHandler(enabled = true) { onDismiss() }
}

// ─────────────────────────────────────────────────────────────────────────────
// Sub-composables
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TopBar(nowPlaying: Channel?, onOpenSettings: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Clock
        Text(
            text = fmt.format(Date(now)),
            fontSize = 48.sp,
            fontWeight = FontWeight.Light,
            color = Color.White
        )

        // Channel + category + gear
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = nowPlaying?.name ?: "—",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = nowPlaying?.group ?: "",
                    fontSize = 16.sp,
                    color = Color(0xFFBDBDBD),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(16.dp))
            Surface(
                onClick = onOpenSettings,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color(0x33FFFFFF),
                    focusedContainerColor = Color.White
                ),
                border = ClickableSurfaceDefaults.border(
                    border = Border.None,
                    focusedBorder = Border(
                        border = BorderStroke(3.dp, Color.White),
                        shape = RoundedCornerShape(10.dp)
                    )
                ),
                modifier = Modifier.size(48.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelTile(
    channel: Channel,
    number: Int,
    isCurrent: Boolean,
    isFav: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    onLong: () -> Unit,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val logoPx = with(density) { 72.dp.roundToPx() }
    val logoRequest: ImageRequest? = channel.logo?.let {
        ImageRequest.Builder(ctx)
            .data(it)
            .size(logoPx, logoPx)
            .crossfade(false)
            .allowHardware(true)
            .build()
    }

    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        onLongClick = onLong,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.10f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isCurrent) Color(0xFF2A2A2A) else Color(0x33000000),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(3.dp, Color.White),
                shape = shape
            )
        ),
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .width(180.dp)
            .height(160.dp)
    ) {
        Column(
            Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x22000000)),
                contentAlignment = Alignment.Center
            ) {
                // Placeholder always underneath; AsyncImage covers it once loaded.
                Text(
                    channel.name.take(2).uppercase(),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xCCFFFFFF)
                )
                if (logoRequest != null) {
                    AsyncImage(
                        model = logoRequest,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(72.dp)
                    )
                }
                if (isFav) {
                    Text(
                        "★",
                        fontSize = 14.sp,
                        color = Color(0xFFFFD54F),
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                    )
                }
                if (isCurrent) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .background(Color(0xFFE53935), RoundedCornerShape(3.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text("LIVE", fontSize = 8.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                channel.name,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "#$number",
                fontSize = 11.sp,
                color = Color(0x99FFFFFF),
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CategoryTile(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) Color.White else Color(0x33FFFFFF),
            contentColor = if (isSelected) Color.Black else Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(3.dp, Color.White),
                shape = shape
            )
        ),
        modifier = Modifier
            .width(200.dp)
            .height(72.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlaylistTile(
    label: String,
    isSelected: Boolean,
    isAddTile: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) Color.White else Color(0x33FFFFFF),
            contentColor = if (isSelected) Color.Black else Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(3.dp, Color.White),
                shape = shape
            )
        ),
        modifier = Modifier
            .width(200.dp)
            .height(72.dp)
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isAddTile) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                label,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    searchFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = { searchFocus.requestFocus() },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x66000000),
            focusedContainerColor = Color(0x88000000),
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = shape
            )
        ),
        modifier = modifier.focusRequester(searchFocus)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("Search channels…", color = Color(0x99FFFFFF), fontSize = 14.sp)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
