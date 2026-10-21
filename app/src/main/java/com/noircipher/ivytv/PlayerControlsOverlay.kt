package com.noircipher.ivytv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** A fresh press moves 10 s; holding the key speeds that up, like the seek bar on Google TV / YouTube. */
private fun seekStepMs(repeatCount: Int): Long = when {
    repeatCount < 6 -> 10_000L
    repeatCount < 18 -> 30_000L
    else -> 60_000L
}

/** Pressing Left/Right again within this time keeps scrubbing; the jump is made once it goes quiet. */
private const val SCRUB_COMMIT_MS = 450L

/** At or within this far of the live edge the stream counts as "live". */
private const val AT_LIVE_MS = 5_000L

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PlayerControlsOverlay(
    visible: Boolean,
    paused: Boolean,
    progress: PlaybackProgress,
    onBackClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onGoLive: () -> Unit,
    /** Extra controls for media played from external storage. null (IPTV) = none of them are shown. */
    offline: OfflineControls? = null,
) {
    val playPauseFocus = remember { FocusRequester() }

    // Delay matches the enter animation so the Surface is laid out
    // and focusable before we try to grab focus.
    LaunchedEffect(visible) {
        if (visible) {
            delay(250)
            runCatching { playPauseFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 250)),
        exit = fadeOut(animationSpec = tween(durationMillis = 300)),
    ) {
        Box(Modifier.fillMaxSize()) {
            // Invisible focusable backdrop so the first D-pad press always has
            // a target even before the Play/Pause button is ready. OK on it still toggles playback.
            Box(
                Modifier
                    .fillMaxSize()
                    .onKeyEvent { e ->
                        val kc = e.nativeKeyEvent.keyCode
                        val isOk = kc == KEYCODE_DPAD_CENTER || kc == KEYCODE_ENTER || kc == KEYCODE_NUMPAD_ENTER
                        if (isOk && e.type == KeyEventType.KeyDown) {
                            if (e.nativeKeyEvent.repeatCount == 0) onPlayPauseClick()
                            true
                        } else false
                    }
                    .focusable()
            )

            // Darkens the bottom so the seek bar and times stay readable over any picture.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(200.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
            )

            Surface(
                onClick = onBackClick,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = focusRingColors(container = Color(0xCC1C1C1C)),
                border = focusRingBorder(RoundedCornerShape(50)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(24.dp)
                    .size(48.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.ArrowBack,
                        contentDescription = "Back to navigation",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            if (offline == null) {
                PlayPauseButton(
                    paused = paused,
                    onClick = onPlayPauseClick,
                    focus = playPauseFocus,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                // Offline media: previous / back 10 s / play / forward 10 s / next around the play button.
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TransportButton("⏮", "Previous", offline.hasPrev, offline.onPrev)
                    TransportButton("−10", "Back 10 seconds", true, offline.onRewind)
                    PlayPauseButton(paused = paused, onClick = onPlayPauseClick, focus = playPauseFocus)
                    TransportButton("+10", "Forward 10 seconds", true, offline.onForward)
                    TransportButton("⏭", "Next", offline.hasNext, offline.onNext)
                }
                Text(
                    offline.title,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 34.dp, start = 96.dp, end = 96.dp),
                )
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = SAFE_H, end = SAFE_H, bottom = SAFE_BOTTOM),
            ) {
                if (offline != null) {
                    OfflineOptionsRow(offline.options)
                    Spacer(Modifier.height(10.dp))
                }
                SeekSection(
                    progress = progress,
                    onSeekTo = onSeekTo,
                    onTogglePlay = onPlayPauseClick,
                    onGoLive = onGoLive,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** The seek bar with its time labels (and, on a live stream you can rewind, a LIVE chip that jumps back to the edge). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SeekSection(
    progress: PlaybackProgress,
    onSeekTo: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onGoLive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var scrubMs by remember { mutableStateOf<Long?>(null) }

    // Scrubbing moves only the thumb; the actual seek happens once the key goes quiet, so holding Right
    // doesn't fire a seek (and a segment download) per key repeat. The thumb stays where it was put until the
    // player has actually arrived there, rather than snapping back to the old position first.
    LaunchedEffect(scrubMs) {
        val target = scrubMs ?: return@LaunchedEffect
        delay(SCRUB_COMMIT_MS)
        onSeekTo(target)
        withTimeoutOrNull(1500L) { snapshotFlow { progress.positionMs }.first { abs(it - target) < 1500L } }
        scrubMs = null
    }

    val duration = progress.durationMs
    val canSeek = progress.seekable && duration > 0
    val shownPos = scrubMs ?: progress.positionMs
    val fraction = when {
        duration > 0 -> (shownPos.toFloat() / duration).coerceIn(0f, 1f)
        else -> 1f // live without a rewind buffer: the bar is just "you are here, at the edge"
    }
    val bufferedFraction = if (duration > 0) (progress.bufferedMs.toFloat() / duration).coerceIn(0f, 1f) else 1f

    // While scrubbing, "how far behind live" follows the thumb instead of the player.
    val behind = if (scrubMs != null) (progress.behindLiveMs + (progress.positionMs - shownPos)).coerceAtLeast(0L)
    else progress.behindLiveMs
    val atLive = progress.live && behind < AT_LIVE_MS

    Column(modifier) {
        SeekBar(
            fraction = fraction,
            bufferedFraction = bufferedFraction,
            enabled = canSeek,
            onScrub = { dir, repeatCount ->
                val base = scrubMs ?: progress.positionMs
                scrubMs = (base + dir * seekStepMs(repeatCount)).coerceIn(0L, duration)
            },
            onTogglePlay = onTogglePlay,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val left = when {
                progress.live -> if (!atLive && canSeek) "-" + formatTime(behind) else ""
                else -> formatTime(shownPos)
            }
            Text(left, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            if (progress.live) {
                LiveChip(atLive = atLive, onClick = if (canSeek) onGoLive else null)
            } else if (duration > 0) {
                Text(formatTime(duration), color = Color(0xFFCCCCCC), fontSize = 15.sp)
            }
        }
    }
}

/**
 * Thin track that thickens and grows a thumb when focused. Left/Right scrub, OK toggles play/pause (so OK
 * behaves the same wherever it is pressed). [enabled] = false is a read-only bar that can't take focus.
 */
@Composable
private fun SeekBar(
    fraction: Float,
    bufferedFraction: Float,
    enabled: Boolean,
    onScrub: (direction: Int, repeatCount: Int) -> Unit,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val trackHeight by animateDpAsState(if (focused) 8.dp else 4.dp, tween(120), label = "seekTrack")
    val thumbRadius by animateDpAsState(if (focused) 11.dp else 0.dp, tween(120), label = "seekThumb")

    Canvas(
        modifier
            .height(28.dp)
            .onKeyEvent { e ->
                if (!enabled) return@onKeyEvent false
                val kc = e.nativeKeyEvent.keyCode
                when (kc) {
                    KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> {
                        if (e.type == KeyEventType.KeyDown) {
                            onScrub(if (kc == KEYCODE_DPAD_RIGHT) 1 else -1, e.nativeKeyEvent.repeatCount)
                        }
                        true
                    }
                    KEYCODE_DPAD_CENTER, KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER -> {
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onTogglePlay()
                        true
                    }
                    else -> false
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .focusable(enabled = enabled)
    ) {
        val h = trackHeight.toPx()
        val cy = size.height / 2f
        val top = cy - h / 2f
        val corner = CornerRadius(h / 2f, h / 2f)

        drawRoundRect(Color(0x40FFFFFF), Offset(0f, top), Size(size.width, h), corner)
        if (bufferedFraction > 0f) {
            drawRoundRect(Color(0x66FFFFFF), Offset(0f, top), Size(size.width * bufferedFraction, h), corner)
        }
        if (fraction > 0f) {
            drawRoundRect(Color.White, Offset(0f, top), Size(size.width * fraction, h), corner)
        }
        val r = thumbRadius.toPx()
        if (r > 0f) {
            drawCircle(Color.White, radius = r, center = Offset(size.width * fraction, cy))
        }
    }
}

/** "● LIVE": red dot at the live edge, grey once you've rewound. Focusable (jumps to live) only if rewinding is possible. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LiveChip(atLive: Boolean, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(50)
    val dot = if (atLive) Color(0xFFE53935) else Color(0xFF9E9E9E)
    val content: @Composable () -> Unit = {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(dot, RoundedCornerShape(50)))
            Spacer(Modifier.width(8.dp))
            Text("LIVE", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (onClick == null) {
        Box(Modifier.background(Color(0x66000000), shape)) { content() }
    } else {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = focusRingColors(container = Color(0x66000000)),
            border = focusRingBorder(shape),
        ) { content() }
    }
}

/** One option chip in the offline controls (speed, audio, subtitles, ...). */
class OfflineOption(val label: String, val value: String, val onClick: () -> Unit)

/** Everything the offline (external storage) controls need. Passed only by the USB player. */
class OfflineControls(
    val title: String,
    val hasPrev: Boolean,
    val hasNext: Boolean,
    val onPrev: () -> Unit,
    val onNext: () -> Unit,
    val onRewind: () -> Unit,
    val onForward: () -> Unit,
    val options: List<OfflineOption>,
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlayPauseButton(
    paused: Boolean,
    onClick: () -> Unit,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = focusRingColors(container = Color(0xAA000000)),
        border = focusRingBorder(RoundedCornerShape(50)),
        modifier = modifier
            .size(72.dp)
            .focusRequester(focus),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (paused) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(8.dp).height(32.dp).background(Color.White, RoundedCornerShape(2.dp)))
                    Box(Modifier.width(8.dp).height(32.dp).background(Color.White, RoundedCornerShape(2.dp)))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TransportButton(glyph: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = { if (enabled) onClick() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = focusRingColors(container = Color(0xAA000000)),
        border = focusRingBorder(RoundedCornerShape(50)),
        modifier = Modifier.size(52.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                glyph,
                color = if (enabled) Color.White else Color(0x66FFFFFF),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun OfflineOptionsRow(options: List<OfflineOption>) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(options) { o ->
            val shape = RoundedCornerShape(50)
            Surface(
                onClick = o.onClick,
                shape = ClickableSurfaceDefaults.shape(shape),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = focusRingColors(container = Color(0xAA000000)),
                border = focusRingBorder(shape),
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(o.label, color = Color(0xFFCCCCCC), fontSize = 14.sp)
                    if (o.value.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(o.value, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
