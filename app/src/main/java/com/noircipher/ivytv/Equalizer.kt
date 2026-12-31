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
import kotlin.math.roundToInt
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
const val MAX_GAIN_DB = 20f
const val EQ_STEP = 0.5f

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

    fun update(gains: FloatArray) {
        gainsDb = gains.copyOf()
    }

    private var limiter = 0L
    private var channels = 1
    /** True when the sink hands over float samples; the DSP itself always runs on 16-bit. */
    private var floatPcm = false
    /** Scratch buffer with the same samples as 16-bit, for the Rust DSP to work on. */
    private var intPcm = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    val meters: ByteBuffer = ByteBuffer.allocateDirect(NativeLimiter.METERS * 4).order(ByteOrder.nativeOrder())

    private fun releaseLimiter() {
        if (limiter != 0L) NativeLimiter.destroy(limiter)
        limiter = 0L
    }

    override fun onReset() = releaseLimiter()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        // 16-bit is what the sink hands over normally. Float is accepted too, so a device (or a
        // future sink setting) that plays in float still gets the equalizer instead of no sound.
        floatPcm = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && !floatPcm ||
            inputAudioFormat.channelCount !in 1..8
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        applied = null
        releaseLimiter()
        limiter = NativeLimiter.create(inputAudioFormat.sampleRate, channels)
        return inputAudioFormat
    }

    /** The maths is done in Rust, in place on a copy of the input: equalizer first, then the limiter. */
    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val gains = gainsDb
        if (applied !== gains) {
            NativeLimiter.setGains(limiter, gains)
            applied = gains
        }
        if (!floatPcm) {
            val out = replaceOutputBuffer(size)
            out.put(inputBuffer)
            out.flip()
            NativeLimiter.process(limiter, out, size, AppEqualizer.limiterGainDb, meters)
            return
        }
        // Float in, float out, with the DSP run on a 16-bit copy in between.
        val bytes = size / 4 * 2
        if (intPcm.capacity() < bytes) {
            intPcm = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        }
        intPcm.clear().limit(bytes)
        while (intPcm.hasRemaining()) {
            intPcm.putShort((inputBuffer.float * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
        }
        NativeLimiter.process(limiter, intPcm, bytes, AppEqualizer.limiterGainDb, meters)
        val out = replaceOutputBuffer(size)
        intPcm.flip()
        while (out.hasRemaining()) out.putFloat(intPcm.short / 32768f)
    }
}

object AppEqualizer {
    @Volatile private var gains = FloatArray(EQ_FREQS.size)
    @Volatile private var current: EqualizerProcessor? = null

    @Volatile var limiterGainDb = 0f
    /** True while the meters are on screen. */
    @Volatile var metering = false

    /** Copies the playing processor's latest levels into [into]. */
    fun readMeters(into: FloatArray): Boolean {
        val buffer = current?.meters ?: return false
        // The native side publishes exactly METERS floats; never read past them.
        for (i in 0 until minOf(into.size, NativeLimiter.METERS)) into[i] = buffer.getFloat(i * 4)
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
        // Earlier versions had on/off switches. One edit commits everything: if a switch was off,
        // the saved value starts flat; the switches themselves go.
        val legacyEq = !p.getBoolean("eq_on", true) || !p.getBoolean("adv_features", true)
        val legacyLimiter = !p.getBoolean("lim_on", true)
        val e = p.edit()
        if (legacyEq) e.remove(Keys.EQ_GAINS)
        if (legacyLimiter) e.remove(Keys.LIMITER_GAIN)
        e.remove("eq_on").remove("adv_features").remove("lim_on").apply()
        update(parseGains(p.getString(Keys.EQ_GAINS, null)))
        limiterGainDb = p.getFloat(Keys.LIMITER_GAIN, 0f).coerceIn(0f, MAX_GAIN_DB)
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
            horizontalArrangement = Arrangement.spacedBy(Space.Xs),
            contentPadding = PaddingValues(start = Space.Xs, end = 120.dp),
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

        Spacer(Modifier.height(Space.M))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.Xs)) {
            EQ_PRESETS.forEach { (name, values) ->
                Box(Modifier.weight(1f)) {
                    Row2(name, values.contentEquals(gains), fillWidth = true) { onGains(values.copyOf()) }
                }
            }
        }
        Row2(androidx.compose.ui.res.stringResource(R.string.action_back), false) { onBack() }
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
            fontSize = TextSize.Small,
            fontWeight = if (editing) FontWeight.Bold else FontWeight.Normal,
            color = content,
            modifier = Modifier.padding(top = Space.Xs)
        )
        BandSlider(gain, content, editing, Modifier.weight(1f).width(40.dp).padding(vertical = Space.S))
        Text(
            label,
            fontSize = TextSize.Small,
            color = content,
            modifier = Modifier.padding(bottom = Space.Xs)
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
