package com.example.tviptv

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// 20-band equalizer for everything the app plays.
// Log-spaced frequencies from 20 Hz to 20 kHz. Each band is a peaking filter
// inside ExoPlayer's audio pipeline, so it works on every device and only
// affects this app's audio.
// ---------------------------------------------------------------------------------------------

// 20 log-spaced bands: 20 * (1000)^(i/19) for i in 0..19 → spans 20 Hz to 20 kHz.
val EQ_FREQS: IntArray = IntArray(20) { i ->
    (20.0 * 1000.0.pow(i / 19.0)).roundToInt().coerceIn(20, 20000)
}

val EQ_LABELS: List<String> = EQ_FREQS.map { hz ->
    when {
        hz >= 1000 -> {
            val k = hz / 1000.0
            val s = if (k % 1.0 == 0.0) k.toInt().toString() else "%.1f".format(k)
            "${s}k"
        }
        else -> hz.toString()
    }
}

const val EQ_RANGE = 12f          // each band can go from -12 dB to +12 dB
const val EQ_STEP = 0.5f          // one key press = 0.5 dB

// Bands are ~0.55 octaves apart at 20 bands, so a higher Q keeps adjacent
// filters from overlapping too much.
private const val EQ_Q = 2.0

val EQ_PRESETS: List<Pair<String, FloatArray>> = listOf(
    "Flat" to FloatArray(20) { 0f },
    "Bass" to floatArrayOf(
        2f, 3f, 4f, 5f, 5f, 4f, 3f, 2f, 1f, 0f,
        0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f
    ),
    "Treble" to floatArrayOf(
        0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
        0f, 0f, 0f, 1f, 1.5f, 2f, 3f, 4f, 5f, 4f
    ),
    "Vocal" to floatArrayOf(
        -3f, -2.5f, -2f, -1.5f, -1f, 0f, 1f, 2f, 3f, 3f,
        3f, 2.5f, 2f, 1f, 0f, -1f, -1.5f, -1f, -0.5f, 0f
    ),
    "Loud" to floatArrayOf(
        4f, 4.5f, 5f, 4.5f, 3f, 1f, 0f, -1f, -1f, -1f,
        -1f, 0f, 0f, 1f, 2f, 3f, 4f, 4f, 3f, 2f
    )
)

/** "+1.5", "-3", "0": what is shown above each band. */
fun formatDb(g: Float): String {
    val t = if (g % 1f == 0f) g.toInt().toString() else g.toString()
    return if (g > 0f) "+$t" else t
}

fun parseGains(s: String?): FloatArray {
    val out = FloatArray(EQ_FREQS.size)
    s?.split(",")?.forEachIndexed { i, v ->
        if (i < out.size) out[i] = (v.toFloatOrNull() ?: 0f).coerceIn(-EQ_RANGE, EQ_RANGE)
    }
    return out
}

fun formatGains(g: FloatArray): String = g.joinToString(",")

/** The audio filter. Works on 16-bit PCM; any other format passes through untouched. */
class EqualizerProcessor : BaseAudioProcessor() {
    @Volatile private var enabled = false
    @Volatile private var gainsDb = FloatArray(EQ_FREQS.size)
    private var applied: FloatArray? = null
    private var channels = 0
    private var rate = 0
    private val coef = DoubleArray(EQ_FREQS.size * 5)
    private val active = BooleanArray(EQ_FREQS.size)
    private var state = DoubleArray(0)

    fun update(on: Boolean, gains: FloatArray) {
        gainsDb = gains.copyOf()
        enabled = on
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..8) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        rate = inputAudioFormat.sampleRate
        state = DoubleArray(EQ_FREQS.size * channels * 2)
        active.fill(false)
        applied = null
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val g = gainsDb
        if (!enabled || g.all { it == 0f }) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (applied !== g) recalc(g)
        val frames = size / (2 * channels)
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                var x = inputBuffer.getShort().toDouble()
                for (b in EQ_FREQS.indices) {
                    if (!active[b]) continue
                    val k = b * 5
                    val s = (b * channels + c) * 2
                    val y = coef[k] * x + state[s]
                    state[s] = coef[k + 1] * x - coef[k + 3] * y + state[s + 1]
                    state[s + 1] = coef[k + 2] * x - coef[k + 4] * y
                    x = y
                }
                out.putShort(soften(x).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }

    private fun soften(x: Double): Double {
        val a = abs(x)
        if (a <= 29491.0) return x
        val y = 29491.0 + 3277.0 * tanh((a - 29491.0) / 3277.0)
        return if (x < 0) -y else y
    }

    private fun recalc(g: FloatArray) {
        val limit = rate * 0.47
        for (i in g.indices) {
            val db = g[i]
            val f0 = EQ_FREQS[i].toDouble()
            val on = db != 0f && f0 < limit
            if (on && !active[i]) state.fill(0.0, i * channels * 2, (i + 1) * channels * 2)
            active[i] = on
            if (!on) continue
            val a = 10.0.pow(db / 40.0)
            val w0 = 2.0 * PI * f0 / rate
            val alpha = sin(w0) / (2.0 * EQ_Q)
            val cw = cos(w0)
            val a0 = 1.0 + alpha / a
            coef[i * 5] = (1.0 + alpha * a) / a0
            coef[i * 5 + 1] = (-2.0 * cw) / a0
            coef[i * 5 + 2] = (1.0 - alpha * a) / a0
            coef[i * 5 + 3] = (-2.0 * cw) / a0
            coef[i * 5 + 4] = (1.0 - alpha / a) / a0
        }
        applied = g
    }
}

/** Remembers the settings and hands them to the player that is currently running. */
object AppEqualizer {
    @Volatile private var on = false
    @Volatile private var gains = FloatArray(EQ_FREQS.size)
    @Volatile private var current: EqualizerProcessor? = null

    fun attach(p: EqualizerProcessor) {
        current = p
        p.update(on, gains)
    }

    fun update(enabled: Boolean, g: FloatArray) {
        on = enabled
        gains = g.copyOf()
        current?.update(on, gains)
    }

    fun load(p: SharedPreferences) =
        update(
            p.getBoolean("adv_features", false) && p.getBoolean("eq_on", false),
            parseGains(p.getString("eq_gains2", null))
        )
}

/** Same as the normal renderers, but the audio goes through the equalizer first. */
class EqRenderersFactory(ctx: Context) : DefaultRenderersFactory(ctx) {
    init { setMediaCodecSelector(AppDecoderSelector) }

    override fun buildAudioSink(
        context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
    ): AudioSink? {
        val eq = EqualizerProcessor()
        AppEqualizer.attach(eq)
        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf<AudioProcessor>(eq))
            .build()
        return DelayedAudioSink(sink)
    }
}

// ---------------------------------------------------------------------------------------------
// Screen (shown from Settings, only when "Advanced features" is on)
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EqualizerView(
    eqOn: Boolean, gains: FloatArray,
    onToggle: () -> Unit, onGains: (FloatArray) -> Unit, onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val bandRowState = rememberLazyListState()

    Column {
        Text(
            "Equalizer",
            color = Color.Gray,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 12.dp, bottom = 6.dp)
        )
        Row2("Equalizer: ${if (eqOn) "ON" else "OFF"}", false, null, autoFocus = true) { onToggle() }
        Spacer(Modifier.height(8.dp))

        // Single scrollable row of 20 bands.
        // Each band is 84dp wide → ~10 fit on screen at typical TV density.
        // The trailing inset (end = 120.dp) reserves space on the right so
        // the 11th band peeks in on the right edge of the screen, signalling
        // that there's more content to scroll through.
        LazyRow(
            state = bandRowState,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 120.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(EQ_LABELS) { i, label ->
                EqBand(
                    label = label,
                    gain = gains[i],
                    on = eqOn,
                    modifier = Modifier.width(84.dp),
                    onFocused = {
                        scope.launch {
                            bandRowState.animateScrollToItem((i - 1).coerceAtLeast(0))
                        }
                    },
                    onChange = { v -> onGains(gains.copyOf().also { it[i] = v }) }
                )
            }
        }

        Text(
            if (eqOn) "OK on a band, then ▲▼ to adjust it in 0.5 dB steps. OK again when done."
            else "The equalizer is off. Turn it on above to hear your changes.",
            color = Color.Gray,
            fontSize = 12.sp,
            modifier = Modifier.padding(12.dp)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            EQ_PRESETS.forEach { (name, values) ->
                Box(Modifier.weight(1f)) {
                    Row2(name, values.contentEquals(gains), null) { onGains(values.copyOf()) }
                }
            }
        }
        Row2("Back", false, null) { onBack() }
    }
}

/** One band: OK starts adjusting it, ▲▼ change the level in 0.5 dB steps, OK (or moving left/right) ends it. */
@Composable
private fun EqBand(
    label: String,
    gain: Float,
    on: Boolean,
    modifier: Modifier,
    onFocused: () -> Unit,
    onChange: (Float) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }

    Column(
        modifier.height(190.dp)
            .drawBehind {
                if (focused) drawRoundRect(
                    if (editing) Color(0xFF4A4A4A) else Color(0xFF333333),
                    cornerRadius = CornerRadius(8.dp.toPx())
                )
            }
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) editing = false
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val k = e.nativeKeyEvent.keyCode
                when {
                    k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER -> {
                        if (e.nativeKeyEvent.repeatCount == 0) editing = !editing
                        true
                    }
                    editing && k == KeyEvent.KEYCODE_DPAD_UP -> {
                        onChange((gain + EQ_STEP).coerceAtMost(EQ_RANGE)); true
                    }
                    editing && k == KeyEvent.KEYCODE_DPAD_DOWN -> {
                        onChange((gain - EQ_STEP).coerceAtLeast(-EQ_RANGE)); true
                    }
                    else -> false
                }
            }
            .focusable(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            formatDb(gain),
            fontSize = 11.sp,
            color = if (editing) Color.White else Color.Gray,
            modifier = Modifier.padding(top = 4.dp)
        )
        Canvas(Modifier.weight(1f).width(14.dp).padding(vertical = 6.dp)) {
            val mid = size.height / 2f
            val per = mid / EQ_RANGE
            drawRoundRect(Color(0xFF2A2A2A), cornerRadius = CornerRadius(3.dp.toPx()))
            val y = mid - gain * per
            drawRect(
                if (on) Color.White else Color(0xFF777777),
                topLeft = Offset(0f, minOf(y, mid)),
                size = Size(size.width, abs(y - mid))
            )
            drawRect(
                Color(0xFF9E9E9E),
                topLeft = Offset(-4.dp.toPx(), mid - 1f),
                size = Size(size.width + 8.dp.toPx(), 2f)
            )
        }
        Text(
            label,
            fontSize = 11.sp,
            color = Color.White,
            modifier = Modifier.padding(bottom = 4.dp)
        )
    }
}
