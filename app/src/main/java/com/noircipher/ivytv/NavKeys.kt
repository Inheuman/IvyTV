package com.noircipher.ivytv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Spaces out the repeats of a held arrow key, so each step has time to glide. */
internal class HeldKeyPacer {
    private var horizontalAt = 0L
    private var verticalAt = 0L

    /** True if this key event comes too soon after the last step and should be dropped. */
    fun swallows(code: Int, repeatCount: Int, now: Long): Boolean {
        if (repeatCount == 0) return false
        when (code) {
            KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> {
                if (now - horizontalAt < MotionScale.pace(HELD_STEP_MS)) return true
                horizontalAt = now
            }
            KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> {
                if (now - verticalAt < MotionScale.pace(HELD_STEP_VERTICAL_MS)) return true
                verticalAt = now
            }
        }
        return false
    }
}

/** Key handling shared by the rails: up and down change rows, and a fresh press past either end bounces. */
internal fun CoroutineScope.railKeys(
    bounce: EdgeBounce,
    focused: IntArray,
    lastIndex: () -> Int,
    up: (() -> Boolean)?,
    down: (() -> Boolean)?,
): (KeyEvent) -> Boolean = handler@{ e ->
    if (e.type != KeyEventType.KeyDown) return@handler false
    val code = e.nativeKeyEvent.keyCode
    val repeatCount = e.nativeKeyEvent.repeatCount
    when (code) {
        KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> {
            val action = if (code == KEYCODE_DPAD_DOWN) down else up
            // A held key stops at the top rail instead of running on into search.
            action?.invoke() ?: (repeatCount > 0)
        }
        KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> {
            val dir = if (code == KEYCODE_DPAD_RIGHT) 1 else -1
            val i = focused[0]
            if (repeatCount == 0 && i >= 0 && ((dir > 0 && i >= lastIndex()) || (dir < 0 && i <= 0))) {
                launch { bounce.play(dir) }
            }
            false // the normal one-step move still happens
        }
        else -> false
    }
}

/** "24 / 310". Takes the position as a lambda so that only this text recomposes as focus moves. */
@Composable
internal fun RowPosition(position: () -> Int, size: Int) {
    if (size > 0) {
        Text("${position().coerceIn(0, size - 1) + 1} / $size", color = TextSecondary, fontSize = TextSize.Body)
    }
}
