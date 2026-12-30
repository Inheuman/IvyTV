package com.noircipher.ivytv

import android.graphics.Bitmap
import android.graphics.Color
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.transformations
import coil3.size.Dimension
import coil3.size.Size
import coil3.transform.Transformation
import kotlin.math.abs
import kotlin.math.max

/** Every logo is decoded at twice its slot, trimmed, then scaled back, so trimmed logos stay sharp. */
object LogoTrimInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val w = (chain.size.width as? Dimension.Pixels)?.px ?: return chain.proceed()
        val h = (chain.size.height as? Dimension.Pixels)?.px ?: return chain.proceed()
        val request = chain.request.newBuilder().transformations(TrimMargins(w, h)).build()
        return chain.withRequest(request).withSize(Size(w * 2, h * 2)).proceed()
    }
}

/** Cuts away empty margins: transparent, near-white or near-black. Coloured backgrounds are part of a logo. */
private class TrimMargins(private val boxW: Int, private val boxH: Int) : Transformation() {
    override val cacheKey = "trim-margins-${boxW}x$boxH"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)

        val bg = px[0]
        val clear = Color.alpha(bg) < 16
        val plain = clear || minOf(Color.red(bg), Color.green(bg), Color.blue(bg)) > 235 ||
            maxOf(Color.red(bg), Color.green(bg), Color.blue(bg)) < 20

        fun differs(p: Int): Boolean =
            if (clear) Color.alpha(p) >= 16
            else abs(Color.alpha(p) - Color.alpha(bg)) > 24 || abs(Color.red(p) - Color.red(bg)) > 24 ||
                abs(Color.green(p) - Color.green(bg)) > 24 || abs(Color.blue(p) - Color.blue(bg)) > 24

        var left = w
        var top = h
        var right = -1
        var bottom = -1
        // Only trim when all four corners agree on what the background is.
        if (plain && !differs(px[w - 1]) && !differs(px[w * (h - 1)]) && !differs(px[w * h - 1])) {
            for (y in 0 until h) for (x in 0 until w) {
                if (!differs(px[y * w + x])) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                bottom = y
            }
        }

        var out = input
        if (right >= left && bottom >= top) {
            // A boxed logo keeps a thin border of its box.
            val pad = if (clear) 0 else max(right - left, bottom - top) / 20 + 1
            val x = (left - pad).coerceAtLeast(0)
            val y = (top - pad).coerceAtLeast(0)
            out = Bitmap.createBitmap(input, x, y, minOf(w, right + pad + 1) - x, minOf(h, bottom + pad + 1) - y)
        }
        val scale = minOf(boxW.toFloat() / out.width, boxH.toFloat() / out.height)
        if (scale >= 1f) return out
        return Bitmap.createScaledBitmap(
            out, max(1, (out.width * scale).toInt()), max(1, (out.height * scale).toInt()), true
        )
    }
}
