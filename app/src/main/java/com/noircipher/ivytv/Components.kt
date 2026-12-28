package com.noircipher.ivytv

import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.core.animateFloatAsState
import android.view.KeyEvent
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

object Design {
    val Corner = 8.dp
    val PadH = 12.dp
    val PadV = 8.dp
    val RowGap = 2.dp
}

private val FocusBg = Color(0xFF333333)
private val SelectedBg = Color(0xFF1C1C1C)
private val RowBorderStroke = BorderStroke(2.dp, Color.White)

suspend fun FocusRequester.requestWhenReady(tries: Int = 20) {
    repeat(tries) {
        if (runCatching { requestFocus() }.isSuccess) return
        withFrameNanos { }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun Row2(
    label: String, selected: Boolean, autoFocus: Boolean = false, fillWidth: Boolean = false,
    onClick: () -> Unit
) {
    val fr = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { fr.requestWhenReady() }

    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)

    Surface(
        onClick = onClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) SelectedBg else Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        modifier = Modifier
            .focusRequester(fr)
            .onFocusChanged { focused = it.isFocused }
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .padding(vertical = Design.RowGap)
    ) {
        Row(
            Modifier.padding(horizontal = Design.PadH, vertical = Design.PadV),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, maxLines = 1, color = if (focused) Color.Black else Color.White)
        }
    }
}

@Composable
fun VideoSurface(exo: ExoPlayer, visible: Boolean = true) {
    AndroidView(
        factory = {
            PlayerView(it).apply {
                useController = false
                // Hold the last frame while the next channel loads instead of flashing black.
                @Suppress("DEPRECATION")
                setKeepContentOnPlayerReset(true)
                player = exo
            }
        },
        update = {
            it.player = exo
            // An invisible SurfaceView drops out of the system compositor altogether. The player keeps
            // decoding into a placeholder surface, so showing it again needs no re-sync or keyframe wait.
            it.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        },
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
        initialValue = 0.0f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 1700
                0.0f at 0    using FastOutSlowInEasing   // starts at the left end
                1.0f at 850  using FastOutSlowInEasing   // right end
                0.0f at 1700 using FastOutSlowInEasing   // back to the left, then repeats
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

/** A setting that is on or off, shown with a slider-style switch. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ToggleRow(label: String, checked: Boolean, autoFocus: Boolean = false, onClick: () -> Unit) {
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { focus.requestWhenReady() }
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(Color.Transparent),
        modifier = Modifier.focusRequester(focus).padding(vertical = Design.RowGap),
    ) {
        val tint = androidx.tv.material3.LocalContentColor.current
        Row(
            Modifier.padding(horizontal = Design.PadH, vertical = Design.PadV),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, maxLines = 1, color = tint)
            Spacer(Modifier.width(20.dp))
            SliderSwitch(checked, tint)
        }
    }
}

/** A thick track with a bar handle: filled and to the right when on, faint and to the left when off. */
@Composable
private fun SliderSwitch(checked: Boolean, color: Color) {
    val position by animateFloatAsState(if (checked) 1f else 0f, tween(150), label = "switch")
    Canvas(Modifier.size(56.dp, 28.dp)) {
        val handle = 4.dp.toPx()
        val gap = 4.dp.toPx()
        val track = 16.dp.toPx()
        val edge = 10.dp.toPx()
        val x = edge + (size.width - 2 * edge) * position
        val top = (size.height - track) / 2f
        val radius = CornerRadius(track / 2f)
        val leftEnd = x - handle / 2f - gap
        if (leftEnd > 0f) {
            drawRoundRect(
                if (checked) color else color.copy(alpha = 0.3f),
                Offset(0f, top), Size(leftEnd, track), radius
            )
        }
        val rightStart = x + handle / 2f + gap
        if (rightStart < size.width) {
            drawRoundRect(color.copy(alpha = 0.3f), Offset(rightStart, top), Size(size.width - rightStart, track), radius)
        }
        drawRoundRect(color, Offset(x - handle / 2f, 0f), Size(handle, size.height), CornerRadius(handle / 2f))
    }
}
