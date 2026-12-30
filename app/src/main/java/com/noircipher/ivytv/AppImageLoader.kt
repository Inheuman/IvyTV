package com.noircipher.ivytv

import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okio.Path.Companion.toPath
import java.io.File

/**
 * The app's single Coil image loader, used for every channel logo: a 20% memory cache, a 50 MB disk cache and
 * the shared OkHttp stack ([Net.logoClient]). Per-request options (size, scale) live at the call sites.
 */
object AppImageLoader {

    /** Installs the loader as Coil's singleton. Call once, from [IvyTVApp.onCreate]. */
    fun init(context: Context) {
        SingletonImageLoader.setSafe { build(context) }
    }

    private fun build(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.20).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "image_cache").absolutePath.toPath())
                    .maxSizeBytes(50L * 1024 * 1024)
                    .build()
            }
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { Net.logoClient }))
                add(LogoTrimInterceptor) // empty margins are cut, so logos look the same size
            }
            .build()
}
