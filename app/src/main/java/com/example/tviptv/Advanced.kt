package com.example.tviptv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

// ---------------------------------------------------------------------------------------------
// Settings that only apply while "Advanced features" is on.
// ---------------------------------------------------------------------------------------------

object AppAdvanced {
    @Volatile var enabled = false
    @Volatile var decoderMode = 0        // 0 = automatic, 1 = hardware first, 2 = software first
    @Volatile var audioDelayMs = 0       // -500..+500 ms; positive = sound later, negative = sound earlier
    @Volatile var diskCache = false      // keep recent stream data on disk (bounded)

    val effectiveDecoder: Int get() = if (enabled) decoderMode else 0
    val effectiveDelayUs: Long get() = if (enabled) audioDelayMs * 1000L else 0L
    val effectiveCache: Boolean get() = enabled && diskCache

    fun load(p: SharedPreferences) {
        enabled = p.getBoolean("adv_features", false)
        decoderMode = p.getInt("decoder_mode", 0).coerceIn(0, 2)
        audioDelayMs = p.getInt("audio_delay_ms", 0).coerceIn(-500, 500)
        diskCache = p.getBoolean("disk_cache", false)
    }
}

/** Orders the video decoders the player may use. Takes effect whenever a new player is built. */
val AppDecoderSelector = MediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
    val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, requiresSecure, requiresTunneling)
    if (!mimeType.startsWith("video/")) all
    else when (AppAdvanced.effectiveDecoder) {
        1 -> all.sortedByDescending { it.hardwareAccelerated }
        2 -> all.sortedByDescending { it.softwareOnly }
        else -> all
    }
}

/**
 * Audio sync delay. The video follows the audio clock, so reporting the audio position slightly ahead
 * (or behind) moves the picture against the sound without touching the audio itself.
 */
class DelayedAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val p = super.getCurrentPositionUs(sourceEnded)
        val d = AppAdvanced.effectiveDelayUs
        return if (p == AudioSink.CURRENT_POSITION_NOT_SET || d == 0L) p else p + d
    }
}

// ---------------------------------------------------------------------------------------------
// Start the last channel when the TV turns on.
// Android only lets an app open itself at start-up if "Display over other apps" is allowed.
// ---------------------------------------------------------------------------------------------

fun canOverlay(ctx: Context): Boolean = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(ctx)

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("start_on_boot", false)) return
        if (!canOverlay(ctx)) return
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
