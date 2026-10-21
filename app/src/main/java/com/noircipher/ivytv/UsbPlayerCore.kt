package com.noircipher.ivytv

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

// ---------------------------------------------------------------------------------------------
// Everything the external-storage player owns: its own equalizer, audio delay, resume positions
// and its own ExoPlayer. Nothing here touches AppEqualizer / AppAdvanced (the IPTV settings).
// ---------------------------------------------------------------------------------------------

/** The equalizer of the external-storage player. Separate state, separate prefs keys from [AppEqualizer]. */
object UsbEqualizer {
    @Volatile var on = false
        private set
    @Volatile var gains = FloatArray(EQ_FREQS.size)
        private set
    @Volatile private var current: EqualizerProcessor? = null

    fun attach(p: EqualizerProcessor) {
        current = p
        p.update(on, gains)
    }

    fun detach(p: EqualizerProcessor) {
        if (current === p) current = null
    }

    fun update(enabled: Boolean, g: FloatArray) {
        on = enabled
        gains = g.copyOf()
        current?.update(on, gains)
    }

    fun load(p: SharedPreferences) = update(p.getBoolean("usb_eq_on", false), parseGains(p.getString("usb_eq_gains", null)))

    fun save(p: SharedPreferences) {
        p.edit().putBoolean("usb_eq_on", on).putString("usb_eq_gains", formatGains(gains)).apply()
    }
}

/** Audio sync delay of the external-storage player (ms; positive = sound later). Not the IPTV one. */
object UsbAudioDelay {
    @Volatile var ms = 0
    fun load(p: SharedPreferences) { ms = p.getInt("usb_audio_delay_ms", 0).coerceIn(-500, 500) }
    fun save(p: SharedPreferences) { p.edit().putInt("usb_audio_delay_ms", ms).apply() }
}

private class UsbDelayedAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val p = super.getCurrentPositionUs(sourceEnded)
        val d = UsbAudioDelay.ms * 1000L
        return if (p == AudioSink.CURRENT_POSITION_NOT_SET || d == 0L) p else p + d
    }
}

private class UsbRenderersFactory(ctx: Context) : DefaultRenderersFactory(ctx) {
    var eq: EqualizerProcessor? = null

    override fun buildAudioSink(
        context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
    ): AudioSink? {
        val p = EqualizerProcessor()
        eq = p
        UsbEqualizer.attach(p)
        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf<AudioProcessor>(p))
            .build()
        return UsbDelayedAudioSink(sink)
    }
}

/** A player for local files only. Its audio goes through [UsbEqualizer]. */
class UsbPlayerHandle(val player: ExoPlayer, private val factory: Any) {
    fun release() {
        (factory as? UsbRenderersFactory)?.eq?.let { UsbEqualizer.detach(it) }
        player.release()
    }
}

fun buildUsbPlayer(ctx: Context): UsbPlayerHandle {
    val factory = UsbRenderersFactory(ctx).setEnableDecoderFallback(true)
    val player = ExoPlayer.Builder(ctx)
        .setRenderersFactory(factory)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()
    return UsbPlayerHandle(player, factory)
}

/** Where each file was left, so it resumes next time. Keyed by [UsbEntry.key] (path + size). */
object UsbResume {
    private fun k(key: String) = "usb_pos_" + key.hashCode()

    fun get(p: SharedPreferences, key: String): Long = p.getLong(k(key), 0L)

    fun put(p: SharedPreferences, key: String, posMs: Long, durMs: Long) {
        val e = p.edit()
        // Near the start or the end counts as "not started" / "finished".
        if (posMs < 10_000L || (durMs > 0 && posMs > durMs - 15_000L)) e.remove(k(key)) else e.putLong(k(key), posMs)
        e.apply()
    }
}
