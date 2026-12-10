package com.arzip.app.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.os.Build
import androidx.core.graphics.scale
import androidx.core.graphics.createBitmap
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ImageOutputFormat(
    val title: String,
    val extension: String,
    val mimeType: String
) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    WEBP("WebP", "webp", "image/webp"),
    PNG("PNG", "png", "image/png")
}

data class ImageOptions(
    val maxDimension: Int = 1920,
    val quality: Int = 80,
    val format: ImageOutputFormat = ImageOutputFormat.WEBP
) {
    init {
        require(maxDimension in 320..4096) { "حداکثر ضلع تصویر باید بین ۳۲۰ تا ۴۰۹۶ باشد." }
        require(quality in 1..100) { "کیفیت باید بین ۱ تا ۱۰۰ باشد." }
    }
}

data class ImageOptimizationResult(
    val inputWidth: Int,
    val inputHeight: Int,
    val outputWidth: Int,
    val outputHeight: Int,
    val outputBytes: Long
)

object ImageOptimizer {
    /**
     * Re-encodes a still image using a bounded decode size to keep memory use predictable.
     * The source is opened separately for bounds, EXIF orientation, and pixel decoding.
     * EXIF metadata is intentionally not copied to the output (privacy); orientation is applied.
     */
    @Throws(IOException::class)
    fun optimize(
        openInput: () -> InputStream,
        output: OutputStream,
        options: ImageOptions
    ): ImageOptimizationResult {
        checkCancelled()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openInput().use { BitmapFactory.decodeStream(it, null, bounds) }
        val inputWidth = bounds.outWidth
        val inputHeight = bounds.outHeight
        if (inputWidth <= 0 || inputHeight <= 0) {
            throw IOException("این فایل تصویر ثابتِ قابل‌خواندن نیست.")
        }

        checkCancelled()
        val orientation = try {
            openInput().use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateSampleSize(inputWidth, inputHeight, options.maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap: Bitmap? = null
        try {
            bitmap = openInput().use { BitmapFactory.decodeStream(it, null, decodeOptions) }
                ?: throw IOException("رمزگشایی تصویر انجام نشد.")
            val oriented = applyOrientation(bitmap, orientation)
            if (oriented !== bitmap) bitmap.recycle()
            bitmap = oriented
            checkCancelled()

            val target = fitWithinBounds(bitmap.width, bitmap.height, options.maxDimension)
            if (target.first != bitmap.width || target.second != bitmap.height) {
                val scaled = bitmap.scale(target.first, target.second, filter = true)
                if (scaled !== bitmap) bitmap.recycle()
                bitmap = scaled
            }

            checkCancelled()
            if (options.format == ImageOutputFormat.JPEG && bitmap.hasAlpha()) {
                val flattened = createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                Canvas(flattened).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(bitmap, 0f, 0f, null)
                }
                bitmap.recycle()
                bitmap = flattened
            }
            val counter = CountingOutputStream(output)
            val format = when (options.format) {
                ImageOutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ImageOutputFormat.PNG -> Bitmap.CompressFormat.PNG
                ImageOutputFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            }
            checkCancelled()
            if (!bitmap.compress(format, options.quality, counter)) {
                throw IOException("کدگذار تصویر نتوانست فایل خروجی بسازد.")
            }
            counter.flush()
            checkCancelled()
            return ImageOptimizationResult(
                inputWidth, inputHeight, bitmap.width, bitmap.height, counter.bytesWritten
            )
        } catch (error: OutOfMemoryError) {
            throw IOException("حافظهٔ کافی برای این تصویر وجود ندارد؛ اندازهٔ خروجی کوچک‌تری انتخاب کن.", error)
        } finally {
            bitmap?.recycle()
        }
    }

    /** Returns output dimensions without enlarging an image. */
    fun fitWithinBounds(width: Int, height: Int, maxDimension: Int): Pair<Int, Int> {
        require(width > 0 && height > 0)
        require(maxDimension > 0)
        val longest = max(width, height)
        val scale = min(1.0, maxDimension.toDouble() / longest.toDouble())
        return Pair(
            max(1, (width * scale).roundToInt()),
            max(1, (height * scale).roundToInt())
        )
    }

    internal fun calculateSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        require(width > 0 && height > 0 && maxDimension > 0)
        val longest = max(width, height)
        var sample = 1
        while (longest / (sample * 2) >= maxDimension && sample <= (1 shl 29)) {
            sample *= 2
        }
        return sample
    }

    private fun checkCancelled() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedIOException("عملیات توسط کاربر لغو شد.")
        }
    }

    private fun applyOrientation(source: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return source
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private class CountingOutputStream(output: OutputStream) : FilterOutputStream(output) {
        var bytesWritten: Long = 0
            private set

        override fun write(value: Int) {
            out.write(value)
            bytesWritten++
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            out.write(buffer, offset, length)
            bytesWritten += length.toLong()
        }
    }
}
