package com.example.tviptv

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Design {
    val Corner = 8.dp
    val PadH = 12.dp
    val PadV = 8.dp
    val RowGap = 2.dp
    val LogoSize = 36.dp
    val ChannelNumberWidth = 48.dp
}

private val FocusBg = Color(0xFF333333)
private val SelectedBg = Color(0xFF1C1C1C)
private val ChannelNumberColor = Color(0xFFAAAAAA)
private val RowBorderStroke = BorderStroke(2.dp, Color.White)

@OptIn(ExperimentalFoundationApi::class)
val QuickScroll = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 80, easing = LinearEasing)
}

suspend fun FocusRequester.requestWhenReady(tries: Int = 20) {
    repeat(tries) {
        if (runCatching { requestFocus() }.isSuccess) return
        withFrameNanos { }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun Row2(
    label: String, selected: Boolean, logo: String?, onLong: (() -> Unit)? = null,
    autoFocus: Boolean = false, onFocus: (() -> Unit)? = null, focusRequester: FocusRequester? = null,
    channelNumber: Int? = null,
    onClick: () -> Unit
) {
    val own = remember { FocusRequester() }
    val fr = focusRequester ?: own
    if (autoFocus) LaunchedEffect(Unit) { fr.requestWhenReady() }

    var focused by remember { mutableStateOf(false) }

    // The parent's onFocus callback writes state (e.g. the current group in ListsColumn).
    // Run it from an effect keyed on `focused` so the write happens after composition
    // settles, not mid-focus-pass. Writing from inside onFocusChanged invalidates the
    // focused node and drops the highlight until the next key press.
    LaunchedEffect(focused) {
        if (focused) onFocus?.invoke()
    }

    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "rowScale"
    )

    // ClickableSurfaceDefaults.colors / .border are @Composable functions in TV Material,
    // so they cannot be wrapped in a remember { } block. Call them inline.
    val shape = remember { RoundedCornerShape(Design.Corner) }
    val colors = ClickableSurfaceDefaults.colors(
        containerColor = if (selected) SelectedBg else Color.Transparent,
        contentColor = Color.White,
        focusedContainerColor = FocusBg,
        focusedContentColor = Color.White,
    )
    val border = ClickableSurfaceDefaults.border(
        focusedBorder = Border(
            border = RowBorderStroke,
            shape = shape
        )
    )

    // Image request — built inline to avoid a Compose compiler scope issue with
    // remember + composition locals. Row2 only recomposes when its params change.
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val logoSizePx = with(density) { Design.LogoSize.roundToPx() }
    val logoRequest: ImageRequest? = if (logo == null) {
        null
    } else {
        ImageRequest.Builder(ctx)
            .data(logo)
            .size(logoSizePx, logoSizePx)
            .build()
    }

    Surface(
        onClick = onClick,
        onLongClick = onLong,
        colors = colors,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = border,
        modifier = Modifier
            // Focus modifiers must be the outermost ones in the chain so they attach
            // directly to the surface's focus node. Any layout modifier placed before
            // them (graphicsLayer, padding, fillMaxWidth) causes the focus signal to
            // bypass the surface's internal focused state tracking, leaving the row
            // focused but visually un-highlighted.
            .onFocusChanged { focused = it.isFocused }
            .focusRequester(fr)
            .fillMaxWidth()
            .padding(vertical = Design.RowGap)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            Modifier.padding(horizontal = Design.PadH, vertical = Design.PadV),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (channelNumber != null) {
                Text(
                    "$channelNumber",
                    fontSize = 14.sp,
                    color = ChannelNumberColor,
                    maxLines = 1,
                    modifier = Modifier.width(Design.ChannelNumberWidth)
                )
            }
            if (logoRequest != null) {
                AsyncImage(
                    model = logoRequest,
                    contentDescription = null,
                    modifier = Modifier.size(Design.LogoSize).padding(end = 8.dp)
                )
            }
            Text(label, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AdjustRow(label: String, onStep: (Int) -> Unit, onReset: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = Design.RowGap)
            .drawBehind {
                if (focused) drawRoundRect(
                    FocusBg,
                    cornerRadius = CornerRadius(Design.Corner.toPx())
                )
            }
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> { onStep(-1); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { onStep(1); true }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (e.nativeKeyEvent.repeatCount == 0) onReset()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .padding(horizontal = Design.PadH, vertical = Design.PadV),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, maxLines = 1)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ClockText(modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val fmt = remember { SimpleDateFormat("h:mm", Locale.getDefault()) }
    Text(
        fmt.format(Date(now)),
        fontSize = 32.sp,
        modifier = modifier
    )
}

@Composable
fun VideoSurface(exo: ExoPlayer) {
    AndroidView(
        factory = { PlayerView(it).apply { useController = false; player = exo } },
        update = { it.player = exo },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
fun BufferingBar(
    modifier: Modifier = Modifier,
    trackWidth: Dp = 220.dp,
    trackHeight: Dp = 4.dp,
    squareSize: Dp = 24.dp,
    gap: Dp = 8.dp,
    color: Color = Color.White,
) {
    val transition = rememberInfiniteTransition(label = "buffering")
    val progress by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0.5f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 1700
                0.5f at 0    using FastOutSlowInEasing
                0.0f at 425  using FastOutSlowInEasing
                1.0f at 1275 using FastOutSlowInEasing
                0.5f at 1700 using FastOutSlowInEasing
            }
        ),
        label = "bufferingProgress"
    )

    val density = LocalDensity.current
    val trackWidthPx = with(density) { trackWidth.toPx() }
    val squareSizePx = with(density) { squareSize.toPx() }
    val gapPx = with(density) { gap.toPx() }

    val travelRange = (trackWidthPx - 3 * squareSizePx).coerceAtLeast(0f)
    val squareLeftPx = squareSizePx + travelRange * progress

    val leftSegmentEndPx = squareLeftPx - gapPx
    val rightSegmentStartPx = squareLeftPx + squareSizePx + gapPx

    Box(
        modifier
            .width(trackWidth)
            .height(squareSize),
        contentAlignment = Alignment.CenterStart
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val centerY = size.height / 2f
            val lineTop = centerY - trackHeight.toPx() / 2f
            val lineHeight = trackHeight.toPx()

            if (leftSegmentEndPx > 0f) {
                drawRect(
                    color = color,
                    topLeft = Offset(0f, lineTop),
                    size = Size(leftSegmentEndPx, lineHeight)
                )
            }

            val rightWidth = size.width - rightSegmentStartPx
            if (rightWidth > 0f) {
                drawRect(
                    color = color,
                    topLeft = Offset(rightSegmentStartPx, lineTop),
                    size = Size(rightWidth, lineHeight)
                )
            }

            drawRoundRect(
                color = color,
                topLeft = Offset(squareLeftPx, 0f),
                size = Size(squareSizePx, size.height),
                cornerRadius = CornerRadius(3.dp.toPx())
            )
        }
    }
}

@Composable
fun BufferingOverlay(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(200))
    ) {
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            BufferingBar()
        }
    }
}
