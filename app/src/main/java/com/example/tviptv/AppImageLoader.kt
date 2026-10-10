package com.example.tviptv

import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.crossfade
import okio.Path.Companion.toPath
import java.io.File

/**
 * Single shared Coil ImageLoader for the whole app.
 * Prevents each AsyncImage from spinning up its own loader (which
 * was causing I/O stalls on the main thread during D-pad navigation).
 *
 * Call once at app start:
 *   AppImageLoader.init(applicationContext)
 * Then reference AppImageLoader.instance from any AsyncImage.
 */
object AppImageLoader {

    private var _instance: ImageLoader? = null
    val instance: ImageLoader
        get() = _instance ?: error("AppImageLoader.init() was not called")

    fun init(context: Context) {
        if (_instance != null) return
        _instance = ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20) // 20% of app memory
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "image_cache").absolutePath.toPath())
                    .maxSizeBytes(50L * 1024 * 1024) // 50 MB
                    .build()
            }
            .crossfade(false) // no crossfade on TV — crossfade adds per-frame work
            .build()
    }
}
