package com.example.tviptv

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
 * Tuned for live IPTV: starts after ~2.5 s of data, shares one OkHttp stack,
 * plays HLS, DASH, RTSP and plain TS/UDP streams.
 */
fun buildPlayer(ctx: Context): ExoPlayer {
    val http = OkHttpDataSource.Factory(Net.streamClient).setUserAgent("IvyTV")
    val base: DataSource.Factory = DefaultDataSource.Factory(ctx, http)

    val load = DefaultLoadControl.Builder()
        .setBufferDurationsMs(30_000, 50_000, 2_500, 5_000)
        .setPrioritizeTimeOverSizeThresholds(true)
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
 * Coil 3 moved crossfade and per-request cache policies to the ImageLoader. Turning
 * crossfade off here means images appear instantly when a row comes into view, which is
 * what we want on TV — no fade animation competing with the row's own focus animation.
 * Both memory and disk caches are enabled by default; requests use them automatically.
 */
fun buildImageLoader(ctx: Context): ImageLoader = ImageLoader.Builder(ctx)
    .crossfade(false)
    .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.15).build() }
    .diskCache {
        DiskCache.Builder()
            .directory(ctx.cacheDir.resolve("logos").toOkioPath())
            .maxSizeBytes(64L * 1024 * 1024)
            .build()
    }
    .components { add(OkHttpNetworkFetcherFactory(callFactory = { Net.logoClient })) }
    .build()
