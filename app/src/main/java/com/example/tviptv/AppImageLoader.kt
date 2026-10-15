package com.example.tviptv

import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import okio.Path.Companion.toPath
import java.io.File

/**
 * Single shared Coil ImageLoader for the whole app.
 *
 * Call once at app start:
 *   AppImageLoader.init(applicationContext)
 *
 * [init] also registers the loader as Coil's process-wide singleton, so bare
 * AsyncImage calls (without an explicit loader) route through the same
 * memory/disk caches.
 *
 * Hardware bitmaps are disabled per-request in [ChannelCard] (see TvNavigationUi.kt)
 * rather than globally here, because Coil 3 does not expose a builder-level
 * `allowHardware(...)` flag.
 */
object AppImageLoader : SingletonImageLoader.Factory {

    private var _instance: ImageLoader? = null
    val instance: ImageLoader
        get() = _instance ?: error("AppImageLoader.init() was not called")

    fun init(context: Context) {
        if (_instance != null) return
        val built = build(context)
        _instance = built
        SingletonImageLoader.setSafe { built }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = build(context)

    private fun build(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "image_cache").absolutePath.toPath())
                    .maxSizeBytes(50L * 1024 * 1024)
                    .build()
            }
            .build()
}
