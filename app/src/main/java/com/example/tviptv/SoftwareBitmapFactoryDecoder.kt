package com.example.tviptv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import okio.BufferedSource
import okio.buffer

/**
 * Forces software decoding (allowHardware = false) for every bitmap Coil loads.
 *
 * Why: on Android TV, hardware bitmaps share the GPU with ExoPlayer's
 * SurfaceView. Decoding channel logos as hardware bitmaps causes visible video
 * micro-stutter. Software decoding of 200px logos costs ~160 KB each — trivial
 * with a memory cache.
 *
 * Coil 3 does not expose a global hardware-bitmap flag on `ImageLoader.Builder`.
 * This decoder is the recommended way to force it.
 */
@OptIn(ExperimentalCoilApi::class)
class SoftwareBitmapFactoryDecoder(
    private val source: ImageSource,
    private val options: Options,
) : Decoder {

    override suspend fun decode(): DecodeResult {
        val buffered: BufferedSource = source.source().buffer()
        val bytes = buffered.peek().readByteArray()

        // First pass: read bounds only, no pixel allocation.
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

        val outWidth = options.size.widthPx(options.scale)
        val outHeight = options.size.heightPx(options.scale)

        val decodeOptions = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
            inSampleSize = DecodeUtils.calculateInSampleSize(
                srcWidth = bounds.outWidth,
                srcHeight = bounds.outHeight,
                dstWidth = outWidth,
                dstHeight = outHeight,
                scale = options.scale,
            )
        }

        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
            ?: error("Failed to decode bitmap from ${options}")

        return DecodeResult(
            image = bitmap.asImage(),
            isSampled = decodeOptions.inSampleSize > 1,
            dataSource = DataSource.DISK,
        )
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            // Only handle plain bitmap formats. GIF/SVG/video fall through to
            // the default registry so Coil can handle them normally.
            if (DecodeUtils.isSvg(result.mimeType) || DecodeUtils.isGif(result.mimeType)) {
                return null
            }
            return SoftwareBitmapFactoryDecoder(result.source, options)
        }
    }
}
