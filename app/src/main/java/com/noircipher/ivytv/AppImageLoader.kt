package com.noircipher.ivytv

import android.app.ActivityManager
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
 * The app's single Coil image loader, used for every channel logo: a memory cache of 20% of the app's memory
 * (12% on low-RAM devices), a 50 MB disk cache and
 * the shared OkHttp stack ([Net.logoClient]). Per-request options (size, scale) live at the call sites.
 */
object AppImageLoader {

    /** Installs the loader as Coil's singleton. Call once, from [IvyTVApp.onCreate]. */
    fun init(context: Context) {
        SingletonImageLoader.setSafe { build(context) }
    }

    private fun memoryShare(context: Context): Double {
        val activity = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return if (activity.isLowRamDevice) 0.12 else 0.20
    }

    private fun build(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, memoryShare(context)).build() }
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
