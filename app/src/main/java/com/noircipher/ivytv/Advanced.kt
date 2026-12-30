package com.noircipher.ivytv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/** Always tries the TV's hardware video decoders first. Software ones are only a fallback if hardware fails. */
val AppDecoderSelector = MediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
    val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, requiresSecure, requiresTunneling)
    if (mimeType.startsWith("video/")) all.sortedByDescending { it.hardwareAccelerated } else all
}

// ---------------------------------------------------------------------------------------------
// Start the last channel when the TV turns on.
// Android only lets an app open itself at start-up if "Display over other apps" is allowed.
// ---------------------------------------------------------------------------------------------

fun canOverlay(ctx: Context): Boolean = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(ctx)

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        // The launcher mode opens Ivy TV at boot too. Set as the home app, the system starts it anyway.
        if (!prefs.getBoolean("start_on_boot", false) && !prefs.getBoolean("ivytv_plus", false)) return
        // With the Home button service on, the service opens the app and no overlay permission is needed.
        if (homeOverrideEnabled(ctx) || !canOverlay(ctx)) return
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
