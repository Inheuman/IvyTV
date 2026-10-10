package com.example.tviptv

import android.content.Context
import coil3.request.ImageRequest

/**
 * Warms the shared Coil memory cache with channel logos at app start, so the
 * first time the user opens the rail, logos are already decoded and ready.
 *
 * Runs off the main thread via Coil's own dispatcher — no UI impact.
 */
object ChannelLogoPrefetcher {

    fun prefetch(
        context: Context,
        channels: List<Channel>,
        limit: Int = 60,
        decodePx: Int = 200,
    ) {
        val loader = AppImageLoader.instance
        channels.asSequence()
            .mapNotNull { it.logo }
            .distinct()
            .take(limit)
            .forEach { url ->
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(decodePx, decodePx)
                    .memoryCacheKey(url)
                    .diskCacheKey(url)
                    .allowHardware(true)
                    .crossfade(false)
                    .build()
                loader.enqueue(request)
            }
    }
}
