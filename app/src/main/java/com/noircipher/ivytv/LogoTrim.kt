package com.noircipher.ivytv

import android.graphics.Bitmap
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.transformations
import coil3.size.Dimension
import coil3.size.Size
import coil3.transform.Transformation
import java.nio.ByteBuffer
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

/** The native functions of rust/src/trim.rs. */
private object NativeTrim {
    init { System.loadLibrary("ivytv_core") }

    /** [left, top, right, bottom, isClearBackground]; left is -1 when there is nothing to trim. */
    @JvmStatic external fun rect(pixels: ByteBuffer, width: Int, height: Int): IntArray
}

/** One reusable direct buffer per decode thread, so steady-state logo decoding allocates nothing. */
private val scanBuffers = ThreadLocal<ByteBuffer>()

private fun scanBuffer(pixels: Int): ByteBuffer {
    val bytes = pixels * 4
    val buffer = scanBuffers.get()
    if (buffer != null && buffer.capacity() >= bytes) return buffer
    return ByteBuffer.allocateDirect(bytes).also { scanBuffers.set(it) }
}

/**
 * Cuts away empty margins: transparent, near-white or near-black. Coloured backgrounds are part of a logo.
 * The pixel scan runs in rust/src/trim.rs over the bitmap's own bytes, copied once into the thread's direct
 * buffer, so the Java heap never holds a per-logo pixel array.
 */
private class TrimMargins(private val boxW: Int, private val boxH: Int) : Transformation() {
    override val cacheKey = "trim-margins-${boxW}x$boxH"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        // Coil hands transformations software bitmaps, and these requests decode as ARGB_8888; any other
        // config (a request would have to opt into RGB_565) is copied over once, pixel-identical to what
        // getPixels would have read.
        val source = if (input.config == Bitmap.Config.ARGB_8888) input else input.copy(Bitmap.Config.ARGB_8888, false)
        val w = source.width
        val h = source.height
        val buffer = scanBuffer(w * h)
        buffer.clear()
        source.copyPixelsToBuffer(buffer)
        buffer.clear()
        val rect = NativeTrim.rect(buffer, w, h)

        var out = input
        if (rect[0] >= 0) {
            // A boxed logo keeps a thin border of its box.
            val pad = if (rect[4] != 0) 0 else max(rect[2] - rect[0], rect[3] - rect[1]) / 20 + 1
            val x = (rect[0] - pad).coerceAtLeast(0)
            val y = (rect[1] - pad).coerceAtLeast(0)
            out = Bitmap.createBitmap(source, x, y, minOf(w, rect[2] + pad + 1) - x, minOf(h, rect[3] + pad + 1) - y)
        }
        val scale = minOf(boxW.toFloat() / out.width, boxH.toFloat() / out.height)
        if (scale >= 1f) return out
        return Bitmap.createScaledBitmap(
            out, max(1, (out.width * scale).toInt()), max(1, (out.height * scale).toInt()), true
        )
    }
}
