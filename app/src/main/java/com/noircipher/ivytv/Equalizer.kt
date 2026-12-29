package com.noircipher.ivytv

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// 31-band equalizer for everything the app plays.
// ---------------------------------------------------------------------------------------------

// ISO 1/3-octave center frequencies, the standard 31-band graphic-EQ grid (20 Hz - 20 kHz).
// 31.5 Hz is rounded to 32 Hz because band centers are stored as whole Hz; every other
// center lands on an integer already.
val EQ_FREQS: IntArray = intArrayOf(
    20, 25, 32, 40, 50, 63, 80, 100, 125, 160,
    200, 250, 315, 400, 500, 630, 800, 1000, 1250, 1600,
    2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000,
    20000
)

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

const val EQ_RANGE = 15f
const val MAX_GAIN_DB = 15f
const val EQ_STEP = 0.5f
private const val EQ_Q = 2.0

val EQ_PRESETS: List<Pair<String, FloatArray>> = listOf(
    "Flat" to FloatArray(31) { 0f },
    "Bass" to floatArrayOf(
        2f, 3f, 4f, 5f, 5f, 5f, 4f, 4f, 3f, 2f,
        1f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
        0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
        0f
    ),
    "Treble" to floatArrayOf(
        0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
        0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
        1f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f, 4.5f, 5f, 5f,
        4f
    ),
    "Vocal" to floatArrayOf(
        -3f, -2.5f, -2.5f, -2f, -2f, -1.5f, -1f, -1f, -0.5f, 0f,
        0.5f, 1f, 1.5f, 2f, 2.5f, 3f, 3f, 3f, 3f, 2.5f,
        2f, 1.5f, 1f, 0.5f, 0f, -0.5f, -1f, -1f, -1f, -0.5f,
        0f
    ),
    "Loud" to floatArrayOf(
        4f, 4.5f, 5f, 4.5f, 4f, 3f, 2f, 1f, 0f, -0.5f,
        -1f, -1f, -1f, -1f, -1f, -1f, -0.5f, 0f, 0.5f, 1f,
        1.5f, 2f, 2.5f, 3f, 3.5f, 4f, 4f, 4f, 3.5f, 3f,
        2.5f
    )
)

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

class EqualizerProcessor : BaseAudioProcessor() {
    @Volatile private var gainsDb = FloatArray(EQ_FREQS.size)
    private var applied: FloatArray? = null
    private var channels = 0
    private var rate = 0
    private val coef = DoubleArray(EQ_FREQS.size * 5)
    private val active = BooleanArray(EQ_FREQS.size)
    private var state = DoubleArray(0)

    fun update(gains: FloatArray) {
        gainsDb = gains.copyOf()
    }

    private var limiter = 0L
    val meters: ByteBuffer = ByteBuffer.allocateDirect(NativeLimiter.METERS * 4).order(ByteOrder.nativeOrder())

    /** Runs after the equalizer, in place on the finished output. */
    private fun limit(out: ByteBuffer, bytes: Int) {
        val on = AppEqualizer.limiterOn
        if (limiter != 0L && (on || AppEqualizer.metering)) {
            NativeLimiter.process(limiter, out, bytes, on, AppEqualizer.limiterGainDb, meters)
        }
    }

    private fun releaseLimiter() {
        if (limiter != 0L) NativeLimiter.destroy(limiter)
        limiter = 0L
    }

    override fun onReset() = releaseLimiter()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..8) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        rate = inputAudioFormat.sampleRate
        state = DoubleArray(EQ_FREQS.size * channels * 2)
        active.fill(false)
        applied = null
        releaseLimiter()
        limiter = NativeLimiter.create(rate, channels)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val g = gainsDb
        if (g.all { it == 0f }) {
            out.put(inputBuffer)
            out.flip()
            limit(out, size)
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
        limit(out, size)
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

object AppEqualizer {
    @Volatile private var gains = FloatArray(EQ_FREQS.size)
    @Volatile private var current: EqualizerProcessor? = null

    @Volatile var limiterOn = false
    @Volatile var limiterGainDb = 0f
    /** True while the meters are on screen. */
    @Volatile var metering = false

    /** Copies the playing processor's latest levels into [into]. */
    fun readMeters(into: FloatArray): Boolean {
        val buffer = current?.meters ?: return false
        for (i in into.indices) into[i] = buffer.getFloat(i * 4)
        return true
    }

    fun attach(p: EqualizerProcessor) {
        current = p
        p.update(gains)
    }

    fun processor(): EqualizerProcessor? = current

    /** Makes [p] the processor that receives live EQ changes (used when a pre-built player is handed out). */
    fun setCurrent(p: EqualizerProcessor?) {
        current = p
        p?.update(gains)
    }

    fun update(g: FloatArray) {
        gains = g.copyOf()
        current?.update(gains)
    }

    fun load(p: SharedPreferences) {
        // Earlier versions had an on/off switch. If it was off, start flat so the sound does not change.
        if (!p.getBoolean("eq_on", true) || !p.getBoolean("adv_features", true)) {
            p.edit().remove("eq_gains2").apply()
        }
        p.edit().remove("eq_on").remove("adv_features").apply()
        update(parseGains(p.getString("eq_gains2", null)))
        limiterOn = p.getBoolean("lim_on", false)
        limiterGainDb = p.getFloat("lim_gain", 0f).coerceIn(0f, MAX_GAIN_DB)
    }
}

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
        return sink
    }
}

// ---------------------------------------------------------------------------------------------
// Screen (shown from Settings > Audio)
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EqualizerView(
    gains: FloatArray,
    onGains: (FloatArray) -> Unit, onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val bandRowState = rememberLazyListState()
    val firstBand = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstBand.requestWhenReady() }

    Column {
        // Single scrollable row of 31 bands, each 84dp wide. The trailing
        // inset (end = 120.dp) guarantees the next unseen band peeks in on
        // the right edge of the screen so the user knows there's more content.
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
                    isFirst = i == 0,
                    isLast = i == EQ_LABELS.size - 1,
                    modifier = Modifier.width(84.dp)
                        .then(if (i == 0) Modifier.focusRequester(firstBand) else Modifier),
                    onFocused = {
                        scope.launch {
                            bandRowState.animateScrollToItem((i - 1).coerceAtLeast(0))
                        }
                    },
                    onChange = { v -> onGains(gains.copyOf().also { it[i] = v }) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            EQ_PRESETS.forEach { (name, values) ->
                Box(Modifier.weight(1f)) {
                    Row2(name, values.contentEquals(gains), fillWidth = true) { onGains(values.copyOf()) }
                }
            }
        }
        Row2("Back", false) { onBack() }
    }
}

/**
 * One band: OK starts adjusting it, ▲▼ change the level in 0.5 dB steps, OK
 * (or moving left/right) ends it.
 *
 * Draw-time constants (colors, radii) are hoisted out of the draw lambdas so
 * we don't allocate Color and CornerRadius instances on every frame.
 */
@Composable
private fun EqBand(
    label: String,
    gain: Float,
    modifier: Modifier,
    isFirst: Boolean,
    isLast: Boolean,
    onFocused: () -> Unit,
    onChange: (Float) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }

    val content = if (focused) Color.Black else Color.White

    Column(
        modifier.height(190.dp)
            .drawBehind {
                if (focused) drawRoundRect(Color.White, cornerRadius = CornerRadius(12.dp.toPx()))
            }
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) editing = false
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val k = e.nativeKeyEvent.keyCode
                // A held key stops at the first or last band instead of running out of the row.
                val held = e.nativeKeyEvent.repeatCount > 0
                when {
                    held && ((isFirst && k == KeyEvent.KEYCODE_DPAD_LEFT) ||
                        (isLast && k == KeyEvent.KEYCODE_DPAD_RIGHT)) -> true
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
            if (editing) "\u2195 ${formatDb(gain)}" else formatDb(gain),
            fontSize = 11.sp,
            fontWeight = if (editing) FontWeight.Bold else FontWeight.Normal,
            color = content,
            modifier = Modifier.padding(top = 4.dp)
        )
        BandSlider(gain, content, editing, Modifier.weight(1f).width(40.dp).padding(vertical = 6.dp))
        Text(
            label,
            fontSize = 11.sp,
            color = content,
            modifier = Modifier.padding(bottom = 4.dp)
        )
    }
}

/** Android 17 style vertical slider: thick track, bar handle with a gap around it, filled from the middle. */
@Composable
private fun BandSlider(gain: Float, color: Color, editing: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val track = 16.dp.toPx()
        val handle = 4.dp.toPx()
        val gap = 4.dp.toPx()
        val handleWidth = if (editing) size.width else size.width * 0.8f
        val inset = handle / 2f + gap
        val mid = size.height / 2f
        val y = mid - gain / EQ_RANGE * (mid - inset)
        val left = (size.width - track) / 2f
        val outer = CornerRadius(track / 2f)
        val inner = CornerRadius(2.dp.toPx())

        fun part(top: Float, bottom: Float, topCorner: CornerRadius, bottomCorner: CornerRadius) {
            if (bottom <= top) return
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        Rect(left, top, left + track, bottom),
                        topLeft = topCorner, topRight = topCorner,
                        bottomRight = bottomCorner, bottomLeft = bottomCorner
                    )
                )
            }
            drawPath(path, color.copy(alpha = 0.25f))
            // The stretch between the middle (0 dB) and the handle is solid.
            clipRect(top = minOf(mid, y), bottom = maxOf(mid, y)) { drawPath(path, color) }
        }

        part(0f, y - inset, outer, inner)
        part(y + inset, size.height, inner, outer)
        drawRoundRect(
            color,
            topLeft = Offset((size.width - handleWidth) / 2f, y - handle / 2f),
            size = Size(handleWidth, handle),
            cornerRadius = CornerRadius(handle / 2f)
        )
    }
}
