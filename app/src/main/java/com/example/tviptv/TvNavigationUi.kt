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
 * TV launcher overlay drawn over the fullscreen video.
 *
 * Three horizontal rails, YouTube-TV style: Channel List (large 16:9 cards),
 * Categories, and Playlists. Every key press is forwarded to [onUserActivity]
 * so the caller can keep the overlay open while the user is navigating.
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
    val channelRailFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }

    val scrimBrush = remember {
        Brush.verticalGradient(
            0.00f to Color(0x00000000),
            0.35f to Color(0x66000000),
            0.70f to Color(0xCC000000),
            1.00f to Color(0xE6000000),
        )
    }

    LaunchedEffect(Unit) { channelRailFocus.requestWhenReady() }

    LaunchedEffect(channels, currentUrl) {
        val i = channels.indexOfFirst { it.url == currentUrl }
        if (i >= 0) channelRowState.scrollToItem(i.coerceAtLeast(0))
    }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) onUserActivity()
                false
            }
    ) {
        Box(Modifier.fillMaxSize().background(scrimBrush))

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 56.dp, vertical = 32.dp)
        ) {
            TopBar(
                nowPlaying = channels.firstOrNull { it.url == currentUrl },
                onOpenSettings = onOpenSettings
            )

            Spacer(Modifier.height(24.dp))

            RailHeader("Channel List")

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
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth().focusRestorer()
            ) {
                itemsIndexed(channels, key = { _, ch -> ch.url }) { index, channel ->
                    ChannelCard(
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

            Spacer(Modifier.height(28.dp))

            RailHeader("Categories")
            LazyRow(
                state = categoryRowState,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(groupNames, key = { it }) { g ->
                    val label = if (g == "Favorites") "★ Favorites (${favs.size})" else g
                    PillTile(
                        label = label,
                        isSelected = g == group,
                        leadingIcon = null,
                        onClick = { onGroupSelect(g) }
                    )
                }
            }

            Spacer(Modifier.height(24.dp))

            RailHeader("Playlists")
            LazyRow(
                state = playlistRowState,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(playlists, key = { _, p -> p.url }) { index, pl ->
                    PillTile(
                        label = pl.name,
                        isSelected = index == active,
                        leadingIcon = null,
                        onClick = { onPlaylistSelected(index) }
                    )
                }
                item(key = "__add__") {
                    PillTile(
                        label = "Add playlist",
                        isSelected = false,
                        leadingIcon = Icons.Default.Add,
                        onClick = onAddPlaylist
                    )
                }
            }
        }
    }

    BackHandler(enabled = true) { onDismiss() }
}

// ─────────────────────────────────────────────────────────────────────────────
// Sub-composables
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun RailHeader(text: String) {
    Text(
        text = text,
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        modifier = Modifier.padding(bottom = 10.dp, start = 4.dp)
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TopBar(
    nowPlaying: Channel?,
    onOpenSettings: () -> Unit,
) {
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
        Text(
            text = fmt.format(Date(now)),
            fontSize = 48.sp,
            fontWeight = FontWeight.Light,
            color = Color.White
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = nowPlaying?.name ?: "—",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = nowPlaying?.group ?: "",
                    fontSize = 15.sp,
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
                modifier = Modifier.size(46.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * YouTube-style channel card: 16:9 thumbnail on top, two-line metadata below.
 * The focused state scales slightly and draws a thin white ring; the container
 * colour shifts gently rather than inverting.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelCard(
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
    val thumbWidth = 240.dp
    val thumbHeight = 135.dp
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

    Column(
        Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .width(thumbWidth)
    ) {
        Surface(
            onClick = onClick,
            onLongClick = onLong,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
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
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0x44FFFFFF)
                )
                if (logoRequest != null) {
                    AsyncImage(
                        model = logoRequest,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(72.dp)
                    )
                }

                // Channel number badge, bottom-right (YouTube duration style).
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        "#$number",
                        fontSize = 10.sp,
                        color = Color.White,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (isCurrent) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .background(Color(0xFFE53935), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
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
                            .padding(6.dp)
                            .background(Color(0x99000000), RoundedCornerShape(50))
                            .padding(4.dp)
                    ) {
                        Text("★", fontSize = 10.sp, color = Color(0xFFFFD54F))
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            channel.name,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            channel.group,
            fontSize = 12.sp,
            color = Color(0xFFAAAAAA),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

/**
 * Compact pill used for categories and playlists. Focused state adds a thin
 * white ring and brightens; the selected state adds a leading dot and bold
 * text, so it reads clearly even when not focused.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PillTile(
    label: String,
    isSelected: Boolean,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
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
        modifier = Modifier.height(48.dp)
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(
                    leadingIcon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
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
                fontSize = 15.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) Color.White else Color(0xFFDDDDDD),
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
