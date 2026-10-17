package com.noircipher.ivytv

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath

/**
 * Tuned for live IPTV.
 *
 * Buffer rationale:
 *  - minBufferMs 10_000  — keeps at least 10 s of buffer on hand. Biggest defense
 *    against network jitter causing mid-stream rebuffering.
 *  - maxBufferMs 30_000  — generous headroom; ExoPlayer stops fetching once full.
 *  - bufferForPlaybackMs 2_500 — wait 2.5 s before the first frame. Avoids the
 *    "start → run dry → rebuffer → start" loop on marginal connections.
 *  - bufferForPlaybackAfterRebufferMs 5_000 — after a stall, wait 5 s before
 *    resuming. Prevents post-stall thrash.
 */
fun buildPlayer(ctx: Context): ExoPlayer {
    val http = OkHttpDataSource.Factory(Net.streamClient).setUserAgent("IvyTV")
    val base: DataSource.Factory = DefaultDataSource.Factory(ctx, http)

    val load = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs                      = */ 10_000,
            /* maxBufferMs                      = */ 30_000,
            /* bufferForPlaybackMs              = */ 2_500,
            /* bufferForPlaybackAfterRebufferMs = */ 5_000
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .setBackBuffer(/* backBufferDurationMs = */ 0, /* retainBackBufferFromKeyframe = */ false)
        .build()

    return ExoPlayer.Builder(ctx)
        .setLoadControl(load)
        .setRenderersFactory(EqRenderersFactory(ctx).setEnableDecoderFallback(true))
        .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(base))
        .build()
}

/**
 * Logos: 15% RAM cache + 64 MB disk cache, loaded through the shared OkHttp stack.
 *
 * Note: Coil 3 does not expose a builder-level `crossfade(...)` or
 * `allowHardware(...)` — those are per-request options. The ImageLoader here
 * only sets up caches and the network fetcher; the per-request options live in
 * [ChannelCard] (see TvNavigationUi.kt).
 */
fun buildImageLoader(ctx: Context): ImageLoader = ImageLoader.Builder(ctx)
    .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.15).build() }
    .diskCache {
        DiskCache.Builder()
            .directory(ctx.cacheDir.resolve("logos").toOkioPath())
            .maxSizeBytes(64L * 1024 * 1024)
            .build()
    }
    .components { add(OkHttpNetworkFetcherFactory(callFactory = { Net.logoClient })) }
    .build()


/**
 * One spare, fully built ExoPlayer kept ready so the first channel never waits for player construction
 * (renderers, audio sink, playback thread), plus a one-off codec-list query that otherwise lands on the
 * first zap. All access is on the main thread.
 *
 * The spare is only handed out if the settings that shape a player are unchanged since it was built;
 * otherwise it is released and a fresh one is built, so Settings changes still apply.
 */
object PlayerPool {
    private var spare: ExoPlayer? = null
    private var spareSignature = 0
    private var spareEq: EqualizerProcessor? = null
    private var warmQueued = false

    private fun signature(): Int = AppAdvanced.effectiveDecoder

    /** Returns a player built with the current settings — the spare when it is still valid. */
    fun take(ctx: Context): ExoPlayer {
        val app = ctx.applicationContext
        val s = spare
        spare = null
        val player = if (s != null && spareSignature == signature()) {
            // The spare's equalizer must be the one that receives live EQ changes from now on.
            AppEqualizer.setCurrent(spareEq)
            s
        } else {
            s?.release()
            buildPlayer(app)
        }
        scheduleWarm(app)
        return player
    }

    /** Drops the spare (a setting that shapes the player changed). */
    fun invalidate() {
        if (AppEqualizer.processor() === spareEq) AppEqualizer.setCurrent(null)
        spare?.release()
        spare = null
        spareEq = null
    }

    /** Builds the spare once the main thread is idle, so it never competes with the first frame. */
    fun scheduleWarm(ctx: Context) {
        if (spare != null || warmQueued) return
        warmQueued = true
        val app = ctx.applicationContext
        android.os.Looper.getMainLooper().queue.addIdleHandler {
            warmQueued = false
            if (spare == null) {
                // Building a player registers its equalizer as the live one; keep the playing player's.
                val playing = AppEqualizer.processor()
                runCatching {
                    spare = buildPlayer(app)
                    spareSignature = signature()
                    spareEq = AppEqualizer.processor()
                }
                AppEqualizer.setCurrent(playing)
            }
            false
        }
    }

    /** Fills the decoder-info cache off the main thread so the first prepare() doesn't pay for the query. */
    fun warmCodecs() {
        Thread {
            runCatching {
                for (mime in listOf("video/avc", "video/hevc", "audio/mp4a-latm", "audio/ac3", "audio/mpeg")) {
                    AppDecoderSelector.getDecoderInfos(mime, false, false)
                }
            }
        }.apply { priority = Thread.MIN_PRIORITY; isDaemon = true; start() }
    }
}
