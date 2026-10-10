package com.example.tviptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.launch

private val CardColor = Color(0xFF0D0D0D)

private const val HORIZONTAL_REPEAT_THROTTLE_MS = 200L
private const val VERTICAL_REPEAT_THROTTLE_MS = 400L

private val LOGO_SIZE_DP = 68.dp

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
    onDismiss: () -> Unit,
) {
    val categoryRowState = rememberLazyListState()
    val playlistRowState = rememberLazyListState()
    val bottomColumnState = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }
    val searchResultsState = rememberLazyListState()
    val scope = rememberCoroutineScope()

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
    var searchFocused by remember { mutableStateOf(false) }
    var lastHorizontalRepeatAt by remember { mutableLongStateOf(0L) }
    var lastVerticalRepeatAt by remember { mutableLongStateOf(0L) }

    // The search bar lifts up when focused, making room for the results/recents list below.
    val searchLift by animateDpAsState(
        targetValue = if (searchFocused) 120.dp else 0.dp,
        animationSpec = tween(durationMillis = 220),
        label = "searchLift"
    )

    // Rails hide while the user is searching (typed or focused).
    val railsVisible = !searchOpen && !searchFocused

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

    // Keep the channel rail aligned with the currently-playing channel
    // when search is closed.
    LaunchedEffect(currentUrl, searchOpen) {
        if (!searchOpen && !searchFocused) {
            val i = channels.indexOfFirst { it.url == currentUrl }
            if (i >= 0 && channelRowState.firstVisibleItemIndex != i) {
                channelRowState.scrollToItem(i)
            }
        }
    }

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
                            if (now - lastHorizontalRepeatAt < HORIZONTAL_REPEAT_THROTTLE_MS) {
                                return@onPreviewKeyEvent true
                            }
                            lastHorizontalRepeatAt = now
                        }
                        android.view.KeyEvent.KEYCODE_DPAD_UP,
                        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (now - lastVerticalRepeatAt < VERTICAL_REPEAT_THROTTLE_MS) {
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
            // TOP BAR — stays put; only the search bar lifts.
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(animationSpec = tween(220, delayMillis = 40)) +
                        slideInVertically(
                            animationSpec = tween(220, delayMillis = 40),
                            initialOffsetY = { -it / 4 }
                        ),
                exit = fadeOut(animationSpec = tween(180)) +
                        slideOutVertically(
                            animationSpec = tween(180),
                            targetOffsetY = { -it / 4 }
                        )
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 24.dp)
                ) {
                    TopBar(
                        nowPlaying = channels.firstOrNull { it.url == currentUrl }
                    )
                }
            }

            // SEARCH BAR + DROPDOWN
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (searchFocused || searchOpen) 344.dp else 60.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                // Lifted search bar
                Box(
                    Modifier
                        .fillMaxWidth()
                        .offset(y = -searchLift)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    YuTubeSearchBar(
                        query = query,
                        onQuery = {
                            onQueryChange(it)
                            searchOpen = it.isNotEmpty()
                        },
                        searchFocus = searchFocus,
                        onSearchFocusChange = { searchFocused = it },
                        modifier = Modifier.width(520.dp)
                    )
                }

                // Results / recent searches dropdown
                AnimatedVisibility(
                    visible = searchFocused &&
                            (query.isNotBlank() || recentSearches.isNotEmpty()),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = 60.dp - searchLift)
                        .width(520.dp)
                        .height(300.dp)
                ) {
                    val isShowingRecents = query.isBlank() && recentSearches.isNotEmpty()
                    val itemsList: List<Channel> = if (isShowingRecents) {
                        recentSearches.mapNotNull { url ->
                            channels.firstOrNull { it.url == url }
                        }
                    } else {
                        filteredChannels
                    }

                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(24.dp))
                            .background(CardColor)
                    ) {
                        if (itemsList.isNotEmpty()) {
                            LazyColumn(
                                state = searchResultsState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 12.dp, bottom = 8.dp, start = 8.dp, end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isShowingRecents) {
                                    item(key = "__recents_header__") {
                                        Text(
                                            text = "Recent",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFF888888),
                                            modifier = Modifier.padding(
                                                start = 12.dp, top = 4.dp, bottom = 4.dp
                                            )
                                        )
                                    }
                                }

                                items(itemsList, key = { it.url }) { channel ->
                                    SearchResultItem(
                                        channel = channel,
                                        isSelected = channel.url == currentUrl,
                                        onClick = {
                                            if (isShowingRecents) {
                                                onRecentSearchPicked(channel.url)
                                            } else {
                                                onChannelSelected(channel)
                                            }
                                            onQueryChange("")
                                            searchOpen = false
                                            searchFocused = false

                                            // Silent scroll: bring the picked channel to the
                                            // front of the channel rail while the nav UI is closing.
                                            scope.launch {
                                                delay(150)
                                                val i = channels.indexOfFirst {
                                                    it.url == channel.url
                                                }
                                                if (i >= 0) channelRowState.scrollToItem(i)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // RAILS — hidden while search is focused or has text.
            AnimatedVisibility(
                visible = railsVisible,
                enter = fadeIn(animationSpec = tween(220, delayMillis = 60)) +
                        slideInVertically(
                            animationSpec = tween(220, delayMillis = 60),
                            initialOffsetY = { it / 3 }
                        ),
                exit = fadeOut(animationSpec = tween(180)) +
                        slideOutVertically(
                            animationSpec = tween(180),
                            targetOffsetY = { it / 3 }
                        )
            ) {
                LazyColumn(
                    state = bottomColumnState,
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 1. CHANNEL RAIL
                    item {
                        LazyRow(
                            state = channelRowState,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(horizontal = 52.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(channels, key = { _, ch -> ch.url }) { index, channel ->
                                val isLastChannel = index == channels.lastIndex
                                ChannelCard(
                                    channel = channel,
                                    number = index + 1,
                                    isCurrent = channel.url == currentUrl,
                                    isFav = channel.url in favs,
                                    focusRequester = channelFocusRequesters.getOrNull(index),
                                    onFocus = { url ->
                                        onChannelFocused(url)
                                        scope.launch {
                                            val i = channels.indexOfFirst { it.url == url }
                                            if (i >= 0) channelRowState.animateScrollToItem(i)
                                        }
                                    },
                                    onClick = { onChannelSelected(channel) },
                                    onLong = { onFavToggle(channel) },
                                    modifier = if (isLastChannel) {
                                        Modifier.focusProperties { right = FocusRequester.Cancel }
                                    } else Modifier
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
                                bottom = 6.dp
                            ),
                            modifier = Modifier.fillMaxWidth()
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

                    // 3. PLAYLIST RAIL — last pill no longer traps right
                    item {
                        LazyRow(
                            state = playlistRowState,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(
                                start = 68.dp,
                                end = 52.dp,
                                top = 6.dp,
                                bottom = 6.dp
                            ),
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
                                    onClick = onAddPlaylist,
                                    modifier = Modifier.focusProperties { right = FocusRequester.Cancel }
                                )
                            }
                        }
                    }

                    // 4. SETTINGS RAIL — separate row, right-trap, down → first visible card
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(
                                start = 68.dp,
                                end = 52.dp,
                                top = 6.dp,
                                bottom = 6.dp
                            ),
                            modifier = Modifier.fillMaxWidth()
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
                                                val firstVisible =
                                                    channelRowState.firstVisibleItemIndex
                                                val target = channelFocusRequesters
                                                    .getOrNull(firstVisible)
                                                if (target != null) {
                                                    target.requestFocus()
                                                    scope.launch {
                                                        channelRowState.animateScrollToItem(
                                                            firstVisible
                                                        )
                                                    }
                                                    true
                                                } else false
                                            } else false
                                        }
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
private fun TopBar(
    nowPlaying: Channel?,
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
            color = Color.White
        )

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = nowPlaying?.name ?: "—",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = nowPlaying?.group ?: "",
                fontSize = 12.sp,
                color = Color(0xFFBDBDBD),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
    onSearchFocusChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val textFieldFocus = remember { FocusRequester() }

    val shape = RoundedCornerShape(24.dp)
    Surface(
        onClick = {
            textFieldFocus.requestFocus()
            keyboard?.show()
        },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xCC0D0D0D),
            focusedContainerColor = Color(0xE60D0D0D),
        ),
        modifier = modifier
            .height(44.dp)
            .focusRequester(searchFocus)
            .onFocusChanged {
                focused = it.isFocused
                onSearchFocusChange(it.isFocused)
            }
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
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { keyboard?.hide() }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(textFieldFocus)
                        .onFocusChanged { state ->
                            if (state.isFocused) keyboard?.show() else keyboard?.hide()
                        }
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
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) CardColor else Color(0x4D0D0D0D),
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF1A1A1A),
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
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
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    channel.group,
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
            .onFocusChanged {
                if (it.isFocused) onFocus(channel.url)
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .width(thumbWidth)
            .then(modifier)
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
                    .background(CardColor),
                contentAlignment = Alignment.Center
            ) {
                if (logoRequest != null) {
                    AsyncImage(
                        model = logoRequest,
                        imageLoader = AppImageLoader.instance,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(logoSize)
                    )
                }

                if (isCurrent) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .background(Color(0xFFE53935), RoundedCornerShape(4.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            "LIVE",
                            fontSize = 11.sp,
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
                        Text("★", fontSize = 11.sp, color = Color(0xFFFFD54F))
                    }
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
            modifier = Modifier.padding(horizontal = 2.dp)
        )

        Spacer(Modifier.height(2.dp))

        Text(
            "#$number",
            fontSize = 11.sp,
            color = Color(0xFFAAAAAA),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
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
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
