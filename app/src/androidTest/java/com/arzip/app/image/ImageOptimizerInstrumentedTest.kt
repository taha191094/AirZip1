package com.arzip.app.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageOptimizerInstrumentedTest {
    @Test
    fun webpOptimizationActuallyResizesAndProducesDecodableImage() {
        val source = Bitmap.createBitmap(2400, 1200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 110, 190))
        }
        val input = ByteArrayOutputStream().also {
            source.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        source.recycle()

        val output = ByteArrayOutputStream()
        val result = ImageOptimizer.optimize(
            openInput = { ByteArrayInputStream(input) },
            output = output,
            options = ImageOptions(1280, 85, ImageOutputFormat.WEBP)
        )
        val decoded = BitmapFactory.decodeByteArray(output.toByteArray(), 0, output.size())

        assertEquals(1280, result.outputWidth)
        assertEquals(640, result.outputHeight)
        assertEquals(output.size().toLong(), result.outputBytes)
        assertNotNull(decoded)
        assertEquals(1280, decoded.width)
        assertEquals(640, decoded.height)
        decoded.recycle()
    }

    @Test
    fun targetSizeModeProducesDecodableImageWithinRequestedBudgetWhenPossible() {
        val width = 768
        val height = 512
        val random = java.util.Random(42L)
        val pixels = IntArray(width * height) {
            Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
        }
        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
        val input = ByteArrayOutputStream().also {
            source.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        source.recycle()

        val targetBytes = 96L * 1024L
        val output = ByteArrayOutputStream()
        val result = ImageOptimizer.optimize(
            openInput = { ByteArrayInputStream(input) },
            output = output,
            options = ImageOptions(
                maxDimension = 1024,
                quality = 90,
                format = ImageOutputFormat.JPEG,
                targetSizeBytes = targetBytes
            )
        )
        val encoded = output.toByteArray()
        val decoded = BitmapFactory.decodeByteArray(encoded, 0, encoded.size)

        assertTrue("The requested target size should be met for this test image.", result.targetSizeAchieved == true)
        assertTrue("The output must not exceed the requested byte budget.", result.outputBytes <= targetBytes)
        assertNotNull(decoded)
        decoded.recycle()
    }

    @Test
    fun jpegOutputFlattensTransparentPixelsOnWhiteBackground() {
        val source = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            for (y in 8 until 24) {
                for (x in 8 until 24) setPixel(x, y, Color.RED)
            }
        }
        val input = ByteArrayOutputStream().also {
            source.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        source.recycle()

        val output = ByteArrayOutputStream()
        ImageOptimizer.optimize(
            openInput = { ByteArrayInputStream(input) },
            output = output,
            options = ImageOptions(1280, 100, ImageOutputFormat.JPEG)
        )
        val decoded = BitmapFactory.decodeByteArray(output.toByteArray(), 0, output.size())
        assertNotNull(decoded)
        val transparentArea = decoded.getPixel(1, 1)
        val redArea = decoded.getPixel(16, 16)
        assertTrue(Color.red(transparentArea) > 230)
        assertTrue(Color.green(transparentArea) > 230)
        assertTrue(Color.blue(transparentArea) > 230)
        assertTrue(Color.red(redArea) > 180)
        assertTrue(Color.green(redArea) < 90)
        decoded.recycle()
    }
}
