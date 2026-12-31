package com.noircipher.ivytv

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

private const val MIN_DB = -48f

@Composable
fun LimiterView(
    gainDb: Float,
    onGain: (Float) -> Unit, onBack: () -> Unit,
) {
    // in L, in R, out L, out R, LUFS, reduction. Null while no audio is arriving.
    var levels by remember { mutableStateOf<FloatArray?>(null) }

    DisposableEffect(Unit) {
        AppEqualizer.metering = true
        onDispose { AppEqualizer.metering = false }
    }
    LaunchedEffect(Unit) {
        val read = FloatArray(NativeLimiter.METERS)
        val check = FloatArray(NativeLimiter.METERS)
        var last = -1f
        var stale = 0
        while (true) {
            // The audio thread rewrites the meters while they are being copied out. Rust publishes
            // the update counter (element 6) last, so a copy that is torn mid-way can be caught by
            // reading everything twice and comparing: a torn sample is skipped, and the next tick
            // (50 ms) simply redraws.
            val ok = AppEqualizer.readMeters(read)
            val torn = ok && !(AppEqualizer.readMeters(check) && check.contentEquals(read))
            stale = if (ok && !torn && read[6] != last) 0 else stale + 1
            if (ok && !torn) last = read[6]
            levels = if (ok && !torn && stale < 8) read.copyOf() else null
            delay(50)
        }
    }

    Column {
        GainSlider(gainDb, onGain)
        Spacer(Modifier.height(Space.Row))

        val names = listOf(
            androidx.compose.ui.res.stringResource(R.string.limiter_in_l), androidx.compose.ui.res.stringResource(R.string.limiter_in_r),
            androidx.compose.ui.res.stringResource(R.string.limiter_out_l), androidx.compose.ui.res.stringResource(R.string.limiter_out_r),
        )
        names.forEachIndexed { i, name ->
            MeterBar(name, levels?.get(i))
            Spacer(Modifier.height(if (i == 1) 16.dp else 6.dp))
        }
        Spacer(Modifier.height(Space.S))
        val now = levels
        Text(
            if (now == null) androidx.compose.ui.res.stringResource(R.string.limiter_no_audio)
            else String.format(
                Locale.US, "%s LUFS    limiting %.1f dB",
                if (now[4] <= -69.9f) "—" else String.format(Locale.US, "%.1f", now[4]), maxOf(0f, now[5])
            ),
            fontSize = TextSize.Title,
            color = Color.White,
        )
        Spacer(Modifier.height(Space.M))
        Row2(androidx.compose.ui.res.stringResource(R.string.action_back), false) { onBack() }
    }
}

/** ◀ ▶ change the gain in 0.5 dB steps. */
@Composable
private fun GainSlider(gainDb: Float, onGain: (Float) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestWhenReady() }
    var focused by remember { mutableStateOf(false) }
    val content = if (focused) Color.Black else Color.White
    Row(
        Modifier.fillMaxWidth().padding(vertical = Space.Xs)
            .drawBehind {
                if (focused) drawRoundRect(Color.White, cornerRadius = CornerRadius(size.height / 2f))
            }
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                val step = when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> -0.5f
                    KeyEvent.KEYCODE_DPAD_RIGHT -> 0.5f
                    else -> return@onPreviewKeyEvent false
                }
                if (e.type == KeyEventType.KeyDown) onGain((gainDb + step).coerceIn(0f, MAX_GAIN_DB))
                true
            }
            .focusRequester(focus)
            .focusable()
            .padding(horizontal = Space.Row, vertical = Space.M),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.L),
    ) {
        Text(androidx.compose.ui.res.stringResource(R.string.limiter_gain), color = content)
        Canvas(Modifier.weight(1f).height(8.dp)) {
            val r = CornerRadius(size.height / 2f)
            drawRoundRect(content.copy(alpha = 0.25f), cornerRadius = r)
            drawRoundRect(content,
                size = Size(size.width * gainDb / MAX_GAIN_DB, size.height), cornerRadius = r)
        }
        Text("+${formatDb(gainDb).removePrefix("+")} dB", color = content, modifier = Modifier.width(80.dp))
    }
}

@Composable
private fun MeterBar(name: String, db: Float?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = Color.White, fontSize = TextSize.Label, modifier = Modifier.width(56.dp))
        Canvas(Modifier.weight(1f).height(14.dp).background(OutlineFaint, RoundedCornerShape(Corner.Small))) {
            val level = (((db ?: MIN_DB) - MIN_DB) / -MIN_DB).coerceIn(0f, 1f)
            drawRect(if ((db ?: MIN_DB) > -1f) LiveColor else Color.White,
                size = Size(size.width * level, size.height))
            // The limiter's ceiling, -1 dBFS.
            drawRect(LiveColor, Offset(size.width * (-1f - MIN_DB) / -MIN_DB, 0f), Size(2.dp.toPx(), size.height))
        }
    }
}
