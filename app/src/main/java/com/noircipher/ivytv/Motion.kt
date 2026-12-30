package com.noircipher.ivytv

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.dp

/** TV safe area: content stays this far from the left/right edges (overscan-safe) and from the bottom. */
val SAFE_H = 48.dp
val SAFE_BOTTOM = 40.dp

/** Below this many effective milliseconds a tween is two or three frames, which reads as a flicker: it snaps instead. */
private const val SNAP_BELOW_MS = 60

/**
 * The animator duration scale of the developer options, which the accessibility setting "Remove animations"
 * drives to 0. Compose scales every tween by it but leaves springs and real-time pacing alone, and the motion
 * here is tuned for 1x: held-key steps are paced to the same span as their glide, and fades under 60 ms only
 * strobe. So the pacing follows the scale, and such fades snap. Refreshed by MainActivity.onResume, which is
 * the moment a change made in the developer options can reach the app.
 */
object MotionScale {
    var factor: Float = 1f
        private set

    fun refresh(ctx: Context) {
        factor = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    /** A span of real time under the same scale as the animation it is paired with, floored so a held key never spins. */
    fun pace(ms: Long): Long = (ms * factor).toLong().coerceAtLeast(16)
}

/** [tween] over [durationMillis], or [snap] once the system scale leaves it too short to read as motion. */
fun <T> motionTween(durationMillis: Int, easing: Easing = LinearEasing): FiniteAnimationSpec<T> =
    if (durationMillis * MotionScale.factor < SNAP_BELOW_MS) snap() else tween(durationMillis, easing = easing)

/** One set of curves and durations for every screen-level transition, so they all move the same way. */
object Motion {
    /** Fast start, long settle: how things arrive. */
    val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Soft in / soft out: scrolling and repositioning. */
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** A full-screen overlay (search, settings, dialogs) arriving: fade plus a small rise. */
    fun overlayEnter(): EnterTransition =
        fadeIn(tween(180, easing = LinearEasing)) +
            slideInVertically(tween(240, easing = Decelerate)) { it / 24 }

    /** The same overlay leaving: quicker than it arrived. */
    fun overlayExit(): ExitTransition =
        fadeOut(tween(120, easing = LinearEasing)) +
            slideOutVertically(tween(140, easing = FastOutLinearInEasing)) { it / 32 }
}
