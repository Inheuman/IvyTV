package com.noircipher.ivytv

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Scale
import kotlin.math.roundToInt

/** Logo box used by the channel cards (dp), matching the recents cards. Prefetch decodes at exactly this
 *  size so it hits the memory cache. */
const val CHANNEL_LOGO_DP = 48
const val CHANNEL_LOGO_WIDTH_DP = 96 // wide logos get wide room

/**
 * Warms Coil's caches with channel logos so cards appear already decoded.
 *
 * The request is built exactly like the one in ChannelCard (same data, same pixel size, same scale, default
 * cache keys) — an earlier version used a custom key and a different size, so nothing it loaded was ever
 * reused by the cards. Runs on Coil's own dispatcher, never blocks the UI.
 */
object ChannelLogoPrefetcher {

    fun logoPx(context: Context): Int =
        (CHANNEL_LOGO_DP * context.resources.displayMetrics.density).roundToInt()

    fun prefetch(
        context: Context,
        channels: List<Channel>,
        limit: Int = 60,
    ) {
        val loader = SingletonImageLoader.get(context)
        val px = logoPx(context)
        val widthPx = (CHANNEL_LOGO_WIDTH_DP * context.resources.displayMetrics.density).roundToInt()
        channels.asSequence()
            .mapNotNull { it.logo }
            .distinct()
            .take(limit)
            .forEach { url ->
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .size(widthPx, px)
                        .scale(Scale.FIT)
                        .build()
                )
            }
    }
}
