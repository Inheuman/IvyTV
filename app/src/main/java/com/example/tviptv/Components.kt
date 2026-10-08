package com.example.tviptv

import android.view.KeyEvent
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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

    Surface(
        onClick = onClick,
        onLongClick = onLong,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0xFF1C1C1C) else Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF333333),
            focusedContentColor = Color.White,
        ),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(Design.Corner)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(Design.Corner)
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Design.RowGap)
            .onFocusChanged { if (it.isFocused) onFocus?.invoke() }
            .focusRequester(fr)
    ) {
        Row(
            Modifier.padding(horizontal = Design.PadH, vertical = Design.PadV),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (channelNumber != null) {
                Text(
                    "$channelNumber",
                    fontSize = 14.sp,
                    color = Color(0xFFAAAAAA),
                    maxLines = 1,
                    modifier = Modifier.width(Design.ChannelNumberWidth)
                )
            }
            if (logo != null) {
                AsyncImage(logo, null, Modifier.size(Design.LogoSize).padding(end = 8.dp))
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
    Text(fmt.format(Date(now)), fontSize = 22.sp, modifier = modifier)
}

@Composable
fun VideoSurface(exo: ExoPlayer) {
    AndroidView(
        factory = { PlayerView(it).apply { useController = false; player = exo } },
        update = { it.player = exo },
        modifier = Modifier.fillMaxSize()
    )
}
