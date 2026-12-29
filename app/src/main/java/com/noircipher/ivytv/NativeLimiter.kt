package com.noircipher.ivytv

import java.nio.ByteBuffer

/** The equalizer (rust/src/eq.rs) followed by the limiter and meters (rust/src/limiter.rs). */
internal object NativeLimiter {
    init { System.loadLibrary("ivytv_core") }

    const val METERS = 7 // in L, in R, out L, out R, LUFS, reduction, update count

    @JvmStatic external fun create(rate: Int, channels: Int): Long
    @JvmStatic external fun destroy(handle: Long)
    @JvmStatic external fun setGains(handle: Long, gains: FloatArray)
    @JvmStatic external fun process(
        handle: Long, pcm: ByteBuffer, bytes: Int, enabled: Boolean, gainDb: Float, meters: ByteBuffer
    )
}
