package com.example.tviptv

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath

/**
 * Tuned for live IPTV.
 *
 * Buffer rationale (updated for stability):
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
 * Logos: 15% RAM cache + 64 MB disk cache.
 *
 * Hardware bitmaps are disabled globally via [SoftwareBitmapFactoryDecoder].
 * On Android TV boxes (Amlogic, Rockchip, Realtek) the GPU is shared between
 * the ExoPlayer SurfaceView and the Compose UI. Hardware bitmaps push texture
 * uploads through the same GPU, causing video micro-stutter. Channel logos are
 * 68x68 dp (~200 px on 1080p), so software decoding costs ~160 KB per logo —
 * trivial with a 15% heap cache.
 *
 * Coil 3 has no `ImageLoader.Builder.allowHardware(...)` method. The equivalent
 * is to install a custom decoder that forces `allowHardware = false`.
 */
@OptIn(ExperimentalCoilApi::class)
fun buildImageLoader(ctx: Context): ImageLoader = ImageLoader.Builder(ctx)
    .crossfade(false)
    .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.15).build() }
    .diskCache {
        DiskCache.Builder()
            .directory(ctx.cacheDir.resolve("logos").toOkioPath())
            .maxSizeBytes(64L * 1024 * 1024)
            .build()
    }
    .components {
        add(OkHttpNetworkFetcherFactory(callFactory = { Net.logoClient }))
        add(SoftwareBitmapFactoryDecoder.Factory())
    }
    .build()
