package com.noircipher.ivytv

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.dp

/** TV safe area: content stays this far from the left/right edges (overscan-safe) and from the bottom. */
val SAFE_H = 58.dp
val SAFE_BOTTOM = 40.dp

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
