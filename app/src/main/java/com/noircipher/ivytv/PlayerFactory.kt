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
