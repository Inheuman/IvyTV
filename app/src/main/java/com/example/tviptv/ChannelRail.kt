package com.example.tviptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

/**
 * Bottom horizontal rail of channel cards. Focus moves left/right through the cards. Moving
 * focus onto a card triggers a preview (the caller listens via onPreview) so the video can
 * swap before the user commits with OK.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ChannelRail(
    channels: List<Channel>,
    currentUrl: String,
    previewUrl: String?,
    favs: Set<String>,
    listState: LazyListState,
    railFocus: FocusRequester,
    focusCurrentTrigger: Boolean,
    onFocusDone: () -> Unit,
    onPreview: (Channel) -> Unit,
    onCommit: (Channel) -> Unit,
    onFavToggle: (Channel) -> Unit
) {
    // When the caller asks focus to land on the current channel, scroll to it and request it.
    val currentItemFocus = remember { FocusRequester() }

    LaunchedEffect(focusCurrentTrigger, currentUrl, channels) {
        if (focusCurrentTrigger && channels.any { it.url == currentUrl }) {
            val i = channels.indexOfFirst { it.url == currentUrl }
            listState.scrollToItem(i)
            currentItemFocus.requestWhenReady()
            onFocusDone()
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
            .padding(vertical = 24.dp)
    ) {
        if (channels.isEmpty()) {
            Text(
                "No channels in this list.",
                color = Color.Gray,
                fontSize = 15.sp,
                modifier = Modifier.padding(horizontal = 64.dp, vertical = 20.dp)
            )
        } else {
            LazyRow(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(railFocus)
                    .focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 60.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(channels, key = { _, ch -> ch.url }) { index, ch ->
                    ChannelTile(
                        channel = ch,
                        channelNumber = index + 1,
                        isCurrent = ch.url == currentUrl,
                        isPreviewing = ch.url == previewUrl,
                        isFav = ch.url in favs,
                        focusRequester = if (ch.url == currentUrl) currentItemFocus else null,
                        onFocus = { onPreview(ch) },
                        onClick = { onCommit(ch) },
                        onLong = { onFavToggle(ch) }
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
    channelNumber: Int,
    isCurrent: Boolean,
    isPreviewing: Boolean,
    isFav: Boolean,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLong: () -> Unit
) {
    // Logo request: decoded at the draw size to avoid over-allocation during scroll.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val logoPx = with(density) { 56.dp.roundToPx() }
    val logoRequest: ImageRequest? = if (channel.logo == null) null else {
        ImageRequest.Builder(ctx)
            .data(channel.logo)
            .size(logoPx, logoPx)
            .build()
    }

    val colors = ClickableSurfaceDefaults.colors(
        containerColor = when {
            isCurrent -> Color(0xFF2B2B2B)
            else -> Color(0x22FFFFFF)
        },
        contentColor = Color.White,
        focusedContainerColor = Color.White,
        focusedContentColor = Color.Black,
    )
    val shape = RoundedCornerShape(12.dp)

    Surface(
        onClick = onClick,
        onLongClick = onLong,
        colors = colors,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = androidx.compose.foundation.BorderStroke(
                    width = 2.dp,
                    color = Color.White
                ),
                shape = shape
            )
        ),
        modifier = Modifier
            .width(200.dp)
            .height(140.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                if (it.isFocused) onFocus()
            }
    ) {
        Column(
            Modifier.padding(12.dp)
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (logoRequest != null) {
                    AsyncImage(
                        model = logoRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(56.dp)
                    )
                } else {
                    // Placeholder: initials of the channel name.
                    Text(
                        channel.name.take(2).uppercase(),
                        fontSize = 28.sp,
                        color = Color(0x88FFFFFF)
                    )
                }

                if (isFav) {
                    Text(
                        "★",
                        fontSize = 14.sp,
                        color = Color(0xFFFFFFFF),
                        modifier = Modifier.align(Alignment.TopEnd)
                    )
                }

                if (isCurrent) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .background(Color(0xFFE53935), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("LIVE", fontSize = 9.sp, color = Color.White)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                channel.name,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "#$channelNumber",
                fontSize = 10.sp,
                color = Color(0x99FFFFFF),
                maxLines = 1
            )
        }
    }
}
