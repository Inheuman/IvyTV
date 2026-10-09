package com.example.tviptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface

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
    onQueryChange: (String) -> Unit,
    onGroupSelect: (String) -> Unit,
    onChannelSelected: (Channel) -> Unit,
    onFavToggle: (Channel) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    var focusedSection by remember { mutableIntStateOf(0) }
    val searchFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val channelListFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) { searchFocus.requestWhenReady() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000))
            .focusProperties { canFocus = true }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 27.dp)
        ) {
            // Top bar: search + gear
            Row(
                Modifier.fillMaxWidth().padding(bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SearchField(
                    query = query,
                    onQuery = onQueryChange,
                    searchFocus = searchFocus,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = onOpenSettings,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border.None,
                        focusedBorder = Border(
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(10.dp)
                        )
                    ),
                    modifier = Modifier
                        .focusRequester(settingsFocus)
                        .focusProperties { left = searchFocus }
                ) {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(32.dp),
                contentPadding = PaddingValues(bottom = 48.dp)
            ) {
                // SECTION 1: Channel list (left) + transparent video peek (right)
                item {
                    val sectionAlpha by animateFloatAsState(
                        targetValue = if (focusedSection == 0) 1.0f else 0.5f,
                        animationSpec = tween(300),
                        label = "section0Alpha"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(480.dp)
                            .alpha(sectionAlpha),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.55f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                .padding(16.dp)
                        ) {
                            Text(
                                text = if (group == "Search" && query.isNotBlank()) "Search: \"$query\""
                                       else "Channels · $group  (${channels.size})",
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                            if (channels.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("No channels", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .focusRestorer()
                                        .focusRequester(channelListFocus)
                                ) {
                                    itemsIndexed(channels, key = { _, ch -> ch.url }) { index, channel ->
                                        val isCurrent = channel.url == currentUrl
                                        val isFav = channel.url in favs
                                        ChannelRow(
                                            number = index + 1,
                                            channel = channel,
                                            isCurrent = isCurrent,
                                            isFav = isFav,
                                            onFocus = { focusedSection = 0 },
                                            onClick = { onChannelSelected(channel) },
                                            onLong = { onFavToggle(channel) }
                                        )
                                    }
                                }
                            }
                        }

                        // Right: transparent so the fullscreen video shows through.
                        Box(
                            modifier = Modifier
                                .weight(0.45f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.BottomStart
                        ) {
                            val nowPlaying = channels.firstOrNull { it.url == currentUrl }
                            if (nowPlaying != null) {
                                Column(
                                    Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0x99000000))
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = "NOW PLAYING",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = nowPlaying.name,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = nowPlaying.group,
                                        fontSize = 12.sp,
                                        color = Color(0xFFCCCCCC)
                                    )
                                }
                            }
                        }
                    }
                }

                // SECTION 2: Recently watched
                if (recent.isNotEmpty()) {
                    item {
                        val sectionAlpha by animateFloatAsState(
                            targetValue = if (focusedSection == 1) 1.0f else 0.6f,
                            animationSpec = tween(300),
                            label = "section1Alpha"
                        )
                        Column(
                            Modifier.fillMaxWidth().alpha(sectionAlpha),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Recently Watched",
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val byUrl = channels.associateBy { it.url }
                            val recentChannels = recent.mapNotNull { byUrl[it] }.take(20)
                            if (recentChannels.isNotEmpty()) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(vertical = 8.dp)
                                ) {
                                    items(recentChannels, key = { it.url }) { channel ->
                                        RecentCard(
                                            channel = channel,
                                            onFocus = { focusedSection = 1 },
                                            onClick = { onChannelSelected(channel) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // SECTION 3: Categories / groups
                item {
                    val sectionAlpha by animateFloatAsState(
                        targetValue = if (focusedSection == 2) 1.0f else 0.6f,
                        animationSpec = tween(300),
                        label = "section2Alpha"
                    )
                    Column(
                        Modifier.fillMaxWidth().alpha(sectionAlpha),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Categories",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(groupNames, key = { it }) { g ->
                                val label = if (g == "Favorites") "★ Favorites (${favs.size})" else g
                                CategoryCard(
                                    label = label,
                                    isSelected = g == group,
                                    onFocus = { focusedSection = 2 },
                                    onClick = { onGroupSelect(g) }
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

// ---- Small sub-composables ----

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    searchFocus: FocusRequester,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = { searchFocus.requestFocus() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x33FFFFFF),
            focusedContainerColor = Color(0x66FFFFFF)
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(10.dp)
            )
        ),
        modifier = modifier
            .focusRequester(searchFocus)
            .onFocusChanged { focused = it.isFocused }
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelRow(
    number: Int,
    channel: Channel,
    isCurrent: Boolean,
    isFav: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLong: () -> Unit
) {
    Surface(
        onClick = onClick,
        onLongClick = onLong,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isCurrent)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            else
                MaterialTheme.colorScheme.surface,
            focusedContainerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) onFocus() }
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Text(
                    "#$number",
                    fontSize = 13.sp,
                    color = Color(0xFF9E9E9E),
                    modifier = Modifier.width(48.dp)
                )
                Text(
                    channel.name,
                    fontSize = 15.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                if (isFav) {
                    Spacer(Modifier.width(8.dp))
                    Text("★", color = Color.White, fontSize = 12.sp)
                }
            }
            if (isCurrent) {
                Text(
                    "PLAYING",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RecentCard(
    channel: Channel,
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x33FFFFFF),
            focusedContainerColor = Color.White
        ),
        modifier = Modifier
            .width(200.dp)
            .height(110.dp)
            .onFocusChanged { if (it.isFocused) onFocus() }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(channel.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CategoryCard(
    label: String,
    isSelected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) Color.White else Color(0x33FFFFFF),
            contentColor = if (isSelected) Color.Black else Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        modifier = Modifier
            .width(160.dp)
            .height(80.dp)
            .onFocusChanged { if (it.isFocused) onFocus() }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 2)
        }
    }
}
