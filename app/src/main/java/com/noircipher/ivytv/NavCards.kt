package com.noircipher.ivytv

import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.activity.compose.BackHandler
import androidx.tv.material3.Border
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal val CardColor = Surface1

internal val LOGO_SIZE_DP = CHANNEL_LOGO_DP.dp

/** Muted tints for initials tiles: eight of them, chosen from the name so a channel always keeps its colour. */
private val PlaceholderHues = floatArrayOf(18f, 40f, 160f, 190f, 210f, 260f, 300f, 340f)

/** Built once, not for every card. */
private val SPACES = Regex("\\s+")

/** Initials on a tinted tile — shown until a logo has loaded, and for channels with no logo (or a broken one). */
@Composable
internal fun LogoPlaceholder(name: String, size: androidx.compose.ui.unit.Dp) {
    val hue = remember(name) {
        PlaceholderHues[(name.hashCode().toLong().let { abs(it) } % PlaceholderHues.size).toInt()]
    }
    val initials = remember(name) {
        val words = name.trim().split(SPACES).filter { it.isNotEmpty() && it[0].isLetterOrDigit() }
        when {
            words.isEmpty() -> "?"
            words.size == 1 -> words[0].take(2)
            else -> "${words[0][0]}${words[1][0]}"
        }.uppercase()
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(Corner.Large))
            .background(Color.hsv(hue, 0.35f, 0.30f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, fontSize = TextSize.Headline, fontWeight = FontWeight.Bold, color = Color.hsv(hue, 0.30f, 0.92f))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ChannelCard(
    channel: Channel,
    isCurrent: Boolean,
    isFav: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val thumbWidth = 132.dp
    val thumbHeight = 64.dp
    val logoSize = LOGO_SIZE_DP
    val logoPx = with(density) { logoSize.roundToPx() }
    val logoWidthPx = with(density) { CHANNEL_LOGO_WIDTH_DP.dp.roundToPx() }

    val logoRequest: ImageRequest? = remember(channel.logo, logoPx) {
        channel.logo?.let {
            ImageRequest.Builder(ctx)
                .data(it)
                .size(logoWidthPx, logoPx) // must match ChannelLogoPrefetcher
                .crossfade(false)
                .build()
        }
    }
    var logoLoaded by remember(channel.logo) { mutableStateOf(false) }

    val shape = RoundedCornerShape(Corner.Card)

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
            colors = focusRingColors(container = CardColor),
            border = focusRingBorder(shape),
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
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        onSuccess = { logoLoaded = true },
                        onError = { logoLoaded = false },
                        modifier = Modifier.size(CHANNEL_LOGO_WIDTH_DP.dp, logoSize),
                    )
                }
                if (isCurrent) {
                    StreamBadge(Modifier.align(Alignment.BottomEnd).padding(Space.S))
                }
                if (isFav) {
                    // On a dark chip, so the heart reads over a white logo as well as over the card.
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(Space.S)
                            .background(MarkChip, RoundedCornerShape(Corner.Small))
                            .padding(Space.Xs),
                    ) {
                        Icon(
                            Icons.Filled.Favorite,
                            contentDescription = androidx.compose.ui.res.stringResource(R.string.card_favourite),
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.S))
        // One line, like the recents cards: a rail is as tall as its tallest *visible* card, so a name that
        // wraps would make the rail grow and shrink while scrolling, shifting it up and down.
        Text(
            channel.name,
            fontSize = TextSize.Label,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

    }
}

/** A still, red "streaming" symbol on a white chip at the playing channel's bottom-right corner. */
@Composable
internal fun StreamBadge(modifier: Modifier = Modifier) {
    Canvas(
        modifier
            .background(BadgeChip, RoundedCornerShape(Corner.Small))
            .padding(2.5.dp)
            .size(12.dp, 10.dp)
    ) {
        val red = LiveColor
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = 1.25.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        drawCircle(red, 1.5.dp.toPx(), center)
        for (radius in listOf(3.25.dp.toPx(), 5.25.dp.toPx())) {
            for (start in listOf(-45f, 135f)) {
                drawArc(
                    red, start, 90f, useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2, radius * 2), style = stroke
                )
            }
        }
    }
}

/** A shorter card for the recents rail: logo and a one-line name. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun RecentCard(
    channel: Channel,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Corner.Card)
    var logoLoaded by remember(channel.logo) { mutableStateOf(false) }
    Column(Modifier.onFocusChanged { if (it.hasFocus) onFocused() }.width(132.dp).then(modifier)) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = focusRingColors(container = CardColor),
            border = focusRingBorder(shape),
            modifier = Modifier.width(132.dp).height(64.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (!logoLoaded) LogoPlaceholder(channel.name, 48.dp)
                if (channel.logo != null) {
                    AsyncImage(
                        model = channel.logo,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        onSuccess = { logoLoaded = true },
                        modifier = Modifier.size(96.dp, 48.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(Space.S))
        Text(channel.name, fontSize = TextSize.Label, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
