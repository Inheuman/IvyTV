package com.noircipher.ivytv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
import kotlinx.coroutines.flow.collectLatest
import androidx.tv.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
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
    channelName: String,
    channelGroup: String,
    favorite: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onFavoriteClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onTracksClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onGoLive: () -> Unit,
) {
    val playPauseFocus = remember { FocusRequester() }

    // Focus play/pause as soon as it is attached, without waiting for the fade to finish.
    LaunchedEffect(visible) {
        if (visible) playPauseFocus.requestWhenReady()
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

            // YouTube-style vignettes, top and bottom. They fade in and out with the controls.
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(0.35f)
                    .background(TopVignette)
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.55f)
                    .background(BottomVignette)
            )

            Column(Modifier.align(Alignment.TopStart).padding(horizontal = SAFE_H, vertical = 32.dp)) {
                Text(channelName, color = Color.White, fontSize = TextSize.Headline, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(channelGroup, color = Color(0xFFCCCCCC), fontSize = TextSize.Label, maxLines = 1)
            }

            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(start = SAFE_H, end = SAFE_H, bottom = SAFE_BOTTOM)
            ) {
                SeekSection(
                    progress = progress,
                    onSeekTo = onSeekTo,
                    onTogglePlay = onPlayPauseClick,
                    onGoLive = onGoLive,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(60.dp)) {
                    Row(
                        Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassButton(onPrevious, Modifier.size(48.dp)) {
                            ControlIcon(R.drawable.ic_previous, "Previous channel")
                        }
                        GlassButton(onPlayPauseClick, Modifier.size(60.dp).focusRequester(playPauseFocus)) {
                            ControlIcon(if (paused) R.drawable.ic_play else R.drawable.ic_pause,
                                if (paused) "Play" else "Pause", 30)
                        }
                        GlassButton(onNext, Modifier.size(48.dp)) {
                            ControlIcon(R.drawable.ic_next, "Next channel")
                        }
                    }
                    // Grouped pill: its own translucent backing, with transparent buttons inside.
                    Row(
                        Modifier.align(Alignment.CenterEnd)
                            .background(GlassFill, RoundedCornerShape(50))
                            .background(GlassShine, RoundedCornerShape(50))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        GlassButton(onFavoriteClick, Modifier.size(40.dp), grouped = true) {
                            ControlIcon(if (favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart,
                                if (favorite) "Remove from favourites" else "Add to favourites", 22)
                        }
                        GlassButton(onTracksClick, Modifier.size(40.dp), grouped = true) {
                            ControlIcon(R.drawable.ic_subtitles, "Audio and subtitles", 22)
                        }
                    }
                }
            }
        }
    }
}

// Several stops give a soft falloff with no visible edge. Tune the darkness here.
private val TopVignette = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.80f),
    0.35f to Color.Black.copy(alpha = 0.55f),
    0.65f to Color.Black.copy(alpha = 0.25f),
    1f to Color.Transparent,
)
private val BottomVignette = Brush.verticalGradient(
    0f to Color.Transparent,
    0.30f to Color.Black.copy(alpha = 0.25f),
    0.60f to Color.Black.copy(alpha = 0.60f),
    1f to Color.Black.copy(alpha = 0.90f),
)

// Player glass style. Tune the transparency here.
internal val GlassFill = Color.White.copy(alpha = 0.15f)
internal val GlassShine = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.20f), 0.5f to Color.Transparent, 1f to Color.Transparent)
internal val GlassEdge = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.40f), Color.White.copy(alpha = 0.05f)))
internal val SelectedContent = Surface1

/** Translucent with a top shine at rest; solid white with dark content when selected. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    grouped: Boolean = false,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    // Focus colours: at 0.5x a 50 ms tween is two frames of a half-lit colour, a flicker; they snap instead.
    val fill by animateColorAsState(
        if (focused) Color.White else if (grouped) Color.Transparent else GlassFill, motionTween(100), label = "fill")
    val tint by animateColorAsState(
        if (focused) SelectedContent else Color.White, motionTween(100), label = "tint")
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            // The Box below paints the fill, so it can be animated.
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.Transparent,
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (grouped) Border.None else Border(BorderStroke(1.dp, GlassEdge), shape = shape),
            focusedBorder = Border.None,
        ),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
    ) {
        Box(
            Modifier.fillMaxSize().background(fill).then(
                if (!focused && !grouped) Modifier.background(GlassShine) else Modifier),
            contentAlignment = Alignment.Center,
        ) { CompositionLocalProvider(LocalContentColor provides tint, content = content) }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ControlIcon(id: Int, label: String, size: Int = 24) =
    Icon(painterResource(id), contentDescription = label, modifier = Modifier.size(size.dp))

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

    // The bar's position, eased between the player's 4-per-second samples. Scrubbing and seeks snap.
    val played = remember { Animatable(0f) }
    LaunchedEffect(progress) {
        snapshotFlow {
            val d = progress.durationMs
            val target = if (d > 0) ((scrubMs ?: progress.positionMs).toFloat() / d).coerceIn(0f, 1f) else 1f
            target to (scrubMs != null)
        }.collectLatest { (target, scrubbing) ->
            if (scrubbing || abs(target - played.value) > 0.05f) played.snapTo(target)
            else played.animateTo(target, tween(250, easing = LinearEasing))
        }
    }

    Column(modifier) {
        TimeRow(progress, { scrubMs }, onGoLive)
        SeekBar(
            fraction = { played.value },
            bufferedFraction = {
                val d = progress.durationMs
                if (d > 0) (progress.bufferedMs.toFloat() / d).coerceIn(0f, 1f) else 1f
            },
            enabled = canSeek,
            onScrub = { dir, repeatCount ->
                val base = scrubMs ?: progress.positionMs
                scrubMs = (base + dir * seekStepMs(repeatCount)).coerceIn(0L, progress.durationMs)
            },
            onTogglePlay = onTogglePlay,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The time labels are the only part that recomposes on each progress sample. */
@Composable
private fun TimeRow(progress: PlaybackProgress, scrub: () -> Long?, onGoLive: () -> Unit) {
    val duration = progress.durationMs
    val canSeek = progress.seekable && duration > 0
    val scrubMs = scrub()
    val shownPos = scrubMs ?: progress.positionMs
    // While scrubbing, "how far behind live" follows the thumb instead of the player.
    val behind = if (scrubMs != null) (progress.behindLiveMs + (progress.positionMs - shownPos)).coerceAtLeast(0L)
    else progress.behindLiveMs
    val atLive = progress.live && behind < AT_LIVE_MS

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val left = when {
            progress.live -> if (!atLive && canSeek) "-" + formatTime(behind) else ""
            else -> formatTime(shownPos)
        }
        Text(left, color = Color.White, fontSize = TextSize.Body, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        if (progress.live) {
            LiveChip(atLive = atLive, onClick = if (canSeek) onGoLive else null)
        } else if (duration > 0) {
            Text(formatTime(duration), color = Color(0xFFCCCCCC), fontSize = TextSize.Body)
        }
    }
}

/**
 * Thin track that thickens and grows a thumb when focused. Left/Right scrub, OK toggles play/pause (so OK
 * behaves the same wherever it is pressed). [enabled] = false is a read-only bar that can't take focus.
 */
@Composable
private fun SeekBar(
    fraction: () -> Float,
    bufferedFraction: () -> Float,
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
        // Read while drawing, so a new position repaints the bar without recomposing it.
        val played = fraction()
        val buffered = bufferedFraction()
        val h = trackHeight.toPx()
        val cy = size.height / 2f
        val top = cy - h / 2f
        val corner = CornerRadius(h / 2f, h / 2f)

        drawRoundRect(Color(0x40FFFFFF), Offset(0f, top), Size(size.width, h), corner)
        if (buffered > 0f) {
            drawRoundRect(Color(0x66FFFFFF), Offset(0f, top), Size(size.width * buffered, h), corner)
        }
        if (played > 0f) {
            drawRoundRect(Color.White, Offset(0f, top), Size(size.width * played, h), corner)
        }
        val r = thumbRadius.toPx()
        if (r > 0f) {
            drawCircle(Color.White, radius = r, center = Offset(size.width * played, cy))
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
            Text("Live", fontSize = TextSize.Label, fontWeight = FontWeight.Bold)
        }
    }
    if (onClick == null) {
        Box(Modifier.background(GlassFill, shape)) { content() }
    } else {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = GlassFill, contentColor = Color.White,
                focusedContainerColor = Color.White, focusedContentColor = SelectedContent),
        ) { content() }
    }
}
