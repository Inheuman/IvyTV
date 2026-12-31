package com.noircipher.ivytv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import coil3.compose.AsyncImage

/** How long the banner that names the channel stays after a channel change. */
internal const val ZAP_BANNER_MS = 3500L

/** A failure has to last this long before the error banner appears: a short drop and its first retry stay quiet. */
internal const val ERROR_BANNER_DELAY_MS = 6000L

/** Darkens the top of the picture, so the channel's name can be read over a bright frame. */
private val BannerShade = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.75f),
    1f to Color.Transparent,
)

/**
 * The channel just tuned to: logo, name and group at the top left, where the controls show the same channel
 * when they are up. It asks nothing of the viewer and goes away by itself; the caller decides when it shows.
 */
@Composable
internal fun ZapBanner(channel: Channel) {
    Box(
        Modifier
            .fillMaxSize()
            .background(BannerShade)
    ) {
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = SAFE_H, vertical = Space.Xl),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (channel.logo != null) {
                AsyncImage(
                    model = channel.logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(CHANNEL_LOGO_WIDTH_DP.dp, CHANNEL_LOGO_DP.dp),
                )
                Spacer(Modifier.width(Space.L))
            }
            Column {
                androidx.tv.material3.Text(
                    channel.name,
                    color = Color.White,
                    fontSize = TextSize.Headline,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (channel.group.isNotBlank()) {
                    androidx.tv.material3.Text(
                        channel.group,
                        color = TextSecondary,
                        fontSize = TextSize.Label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * A channel that will not play: what went wrong in one line, and the three ways out. The app keeps retrying
 * behind it on its own; the viewer can retry now, move on, or pick from the list. Retry takes focus when the
 * banner appears, so the way out is never further than OK.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlaybackErrorBanner(detail: String, onRetry: () -> Unit, onNext: () -> Unit, onList: () -> Unit) {
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { retryFocus.requestFocusWhenAttached() }
    val lock = Modifier.focusProperties {
        up = FocusRequester.Cancel
        down = FocusRequester.Cancel
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.tv.material3.Text(
                stringResource(R.string.play_error_title),
                color = Color.White,
                fontSize = TextSize.Headline,
                fontWeight = FontWeight.Medium,
            )
            androidx.tv.material3.Text(
                detail,
                color = TextSecondary,
                fontSize = TextSize.Body,
                modifier = Modifier.padding(top = Space.S, bottom = Space.Xl),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.M),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DialogButton(stringResource(R.string.play_error_retry), onRetry, lock.then(Modifier.focusRequester(retryFocus)))
                DialogButton(stringResource(R.string.play_error_next), onNext, lock)
                DialogButton(stringResource(R.string.play_error_list), onList, lock)
            }
        }
    }
}

/**
 * The channel rail's cards while the first playlist of the session is still loading: six empty cards in the
 * row's own size, so the rail is in place before its channels arrive and nothing jumps when they do.
 */
@Composable
internal fun SkeletonCards(count: Int = 6) {
    Row(
        Modifier.padding(horizontal = SAFE_H, vertical = Space.S),
        horizontalArrangement = Arrangement.spacedBy(Space.Row),
    ) {
        repeat(count) {
            Box(
                Modifier
                    .width(132.dp)
                    .height(64.dp)
                    .background(Surface1, RoundedCornerShape(Corner.Card))
            )
        }
    }
}
