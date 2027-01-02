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

// Held-key pacing: one focus step per HELD_STEP_MS, animated over the same span (see GoogleTvPivotSpec). Compose
// scales that glide by the animator duration scale, so the pacing is scaled with it (MotionScale.pace), and the
// steps chain into one continuous glide at every scale instead of stopping and starting between them.
internal const val HELD_STEP_MS = 90L
internal const val HELD_OVERLAP_MS = 20L

internal const val HELD_STEP_VERTICAL_MS = 160L

/**
 * Google-TV style pivot for the horizontal rows: the focused item settles at 30% of the row. A single press
 * glides with a soft decelerating curve; while a key is held ([fast][0]) every step is a short linear tween,
 * so consecutive steps chain into one continuous glide instead of a stop-start stutter.
 *
 * The held step is a little longer than the time between steps. Both are scaled by the TV's "Animator duration
 * scale" (Compose scales the animation, MotionScale.pace the step), so the developer setting applies as it is.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class GoogleTvPivotSpec(private val fast: BooleanArray) : BringIntoViewSpec {
    private val parentFraction: Float = 0.3f
    private val childFraction: Float = 0f

    private val tap = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    private val held = tween<Float>(
        // A little longer than the step, so the next key arrives before the row has come to rest.
        durationMillis = (HELD_STEP_MS + HELD_OVERLAP_MS).toInt(),
        easing = LinearEasing
    )

    override val scrollAnimationSpec: AnimationSpec<Float>
        get() = if (fast[0]) held else tap

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        val leadingEdge = offset
        val sizeOfItem = size
        val childSmallerThanParent = sizeOfItem <= containerSize

        val initialTargetForLeadingEdge =
            parentFraction * containerSize - (childFraction * sizeOfItem)

        val spaceAvailable = containerSize - initialTargetForLeadingEdge
        val targetForLeadingEdge = if (childSmallerThanParent && spaceAvailable < sizeOfItem) {
            containerSize - sizeOfItem
        } else {
            initialTargetForLeadingEdge
        }

        return leadingEdge - targetForLeadingEdge
    }
}

// The bottom area is a stack of panes. Only a window of it is on screen at a time: channels + categories
// with the playlists pane peeking in from the bottom edge; focus on playlists slides everything up so playlists
// are in view and settings peeks; focus on settings slides to the end of the stack; IvyTV+ adds a row of the
// TV's Android apps below it. Same vertical paging as Google TV's home screen, where the focused row decides
// how far the page has scrolled.
internal const val PANE_RECENTS = 0

internal const val PANE_CHANNELS = 1

internal const val PANE_CATEGORIES = 2

internal const val PANE_PLAYLISTS = 3

internal const val PANE_APPS = 4

internal const val PANE_COUNT = 5

internal const val MAX_RECENTS = 12

internal val PANE_GAP = 8.dp // plus 8dp padding in each row = 24dp between rows

internal val RAIL_END_FADE = 48.dp

/** How much of the next pane shows below the last fully visible one. */
internal val PANE_PEEK = 32.dp

/** Panes that have slid up past the top edge fade out over this distance instead of being cut off hard. */
internal val PANE_TOP_FADE = 44.dp

/**
 * The stack slide. A spring, which the animator duration scale does not touch: at 0.5x the 320 ms tween
 * had ten frames for the whole move and stepped. With animations removed (scale 0) it snaps.
 */
internal val PANE_SLIDE: AnimationSpec<Float>
    get() = if (MotionScale.factor <= 0f) snap()
    else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/** Scroll position and measured geometry of the pane stack. Geometry is written during measure, read on focus. */
internal class PaneStack {
    val offset = Animatable(0f)
    val tops = IntArray(PANE_COUNT)
    val heights = IntArray(PANE_COUNT)
    var viewportHeight = 0
    var gap = 0
    var peek = 0
    var bottomPad = 0
    /** The last pane with content: the one that rests above the bottom margin. An IvyTV+ row that is switched off is empty. */
    var lastPane = PANE_PLAYLISTS

    /**
     * Scroll offset (px) that puts [pane] fully in view with the pane after it peeking. The last pane has
     * nothing to peek, so it rests above the bottom safe margin instead. Channels and categories share
     * offset 0: the viewport is exactly as tall as those two panes plus the peek.
     */
    fun targetFor(pane: Int): Float {
        // At rest the recents, channels and categories are all in view, without sliding.
        if (pane == PANE_RECENTS || pane == PANE_CHANNELS) return 0f
        if (pane == PANE_CATEGORIES) {
            return (tops[pane] + heights[pane] - viewportHeight).coerceAtLeast(0).toFloat()
        }
        val last = lastPane
        val bottom = tops[pane] + heights[pane]
        val wantedBottom = if (pane == last) bottom + bottomPad else bottom + gap + peek
        val maxOffset = tops[last] + heights[last] + bottomPad - viewportHeight
        return (wantedBottom - viewportHeight).coerceIn(0, maxOf(0, maxOffset)).toFloat()
    }
}

/**
 * Lays the four panes out one under the other and shows a window of them. The window is as tall as
 * "channels + categories + peek" and is clipped to its bounds, so whatever sits beyond it is simply not shown.
 * The slide is a placement-only change (no recomposition, no re-measure).
 */
@Composable
internal fun PaneStackLayout(
    stack: PaneStack,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val fadePx = with(LocalDensity.current) { PANE_TOP_FADE.toPx() }
    Layout(
        content = content,
        modifier = modifier
            .clipToBounds()
            .graphicsLayer {
                // An offscreen buffer costs memory, so it is only used while the fade is showing.
                compositingStrategy =
                    if (stack.offset.value > 0.5f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                val f = (stack.offset.value / fadePx).coerceIn(0f, 1f)
                if (stack.offset.value > 0.5f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 1f - f),
                            1f to Color.Black,
                            startY = 0f,
                            endY = fadePx,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val childConstraints = Constraints(minWidth = w, maxWidth = w, minHeight = 0, maxHeight = Constraints.Infinity)
        val placeables = measurables.map { it.measure(childConstraints) }

        val gap = PANE_GAP.roundToPx()
        var y = 0
        for (i in 0 until PANE_COUNT) {
            val h = placeables.getOrNull(i)?.height ?: 0
            stack.tops[i] = y
            stack.heights[i] = h
            if (h > 0) y += h + gap // an empty recents pane takes no room at all
        }
        stack.gap = gap
        stack.peek = PANE_PEEK.roundToPx()
        stack.bottomPad = SAFE_BOTTOM.roundToPx()
        stack.lastPane = (PANE_APPS downTo PANE_RECENTS).firstOrNull { stack.heights[it] > 0 } ?: PANE_CHANNELS
        val base = stack.tops[PANE_CATEGORIES] + stack.heights[PANE_CATEGORIES] + gap + stack.peek
        // Take up half of the spare height too, which lifts the whole stack off the bottom edge.
        val viewport = if (constraints.hasBoundedHeight && constraints.maxHeight > base)
            base + (constraints.maxHeight - base) / 2 else constraints.maxHeight
        stack.viewportHeight = viewport

        layout(w, viewport) {
            // Read here, so an animating offset only re-places the panes.
            val off = stack.offset.value.roundToInt()
            placeables.forEachIndexed { i, p -> p.place(0, stack.tops[i] - off) }
        }
    }
}

/** A short nudge in the direction pressed when a row has nowhere further to go. */
internal class EdgeBounce {
    val offset = Animatable(0f)

    suspend fun play(direction: Int) {
        // The nudge snaps once the scale would leave it a frame or two; the spring return is not scaled anyway.
        offset.animateTo(direction * 9f, motionTween(60))
        offset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    }
}
