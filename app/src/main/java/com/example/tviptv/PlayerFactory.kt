package com.example.tviptv

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okio.Path.Companion.toOkioPath
import java.io.File

/** Optional on-disk stream cache (Settings > Advanced). Bounded to 256 MB, oldest data goes first. */
object StreamCache {
    @Volatile private var cache: SimpleCache? = null

    fun get(ctx: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(ctx.cacheDir, "streams"),
            LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024),
            StandaloneDatabaseProvider(ctx)
        ).also { cache = it }
    }
}

/**
 * Tuned for live IPTV: starts after ~1 s of data (default 2.5 s), shares one OkHttp stack,
 * plays HLS, DASH, RTSP and plain TS/UDP streams.
 */
fun buildPlayer(ctx: Context): ExoPlayer {
    val http = OkHttpDataSource.Factory(Net.streamClient).setUserAgent("IvyTV")
    val base: DataSource.Factory = DefaultDataSource.Factory(ctx, http)
    val source: DataSource.Factory =
        if (AppAdvanced.effectiveCache) {
            CacheDataSource.Factory()
                .setCache(StreamCache.get(ctx))
                .setUpstreamDataSourceFactory(base)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else base
    val load = DefaultLoadControl.Builder()
        .setBufferDurationsMs(30_000, 50_000, 2_500, 5_000)
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()
    return ExoPlayer.Builder(ctx)
        .setLoadControl(load)
        .setRenderersFactory(EqRenderersFactory(ctx).setEnableDecoderFallback(true))
        .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(source))
        .build()
}

/** Logos: 15% RAM cache + 64 MB disk cache, loaded through the shared OkHttp stack. */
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
