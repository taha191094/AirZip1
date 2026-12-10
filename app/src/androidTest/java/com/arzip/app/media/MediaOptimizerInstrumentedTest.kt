package com.arzip.app.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class MediaOptimizerInstrumentedTest {
    @Test
    fun pcmWaveFileIsInspectedAndTranscodedToPlayableM4a() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val input = File.createTempFile("arzip-media-input-", ".wav", context.cacheDir)
        val output = File.createTempFile("arzip-media-output-", ".m4a", context.cacheDir)
        val completed = CountDownLatch(1)
        val didFinish = AtomicBoolean(false)
        val failure = AtomicReference<Throwable?>(null)
        val activeTransformer = AtomicReference<Transformer?>(null)

        try {
            writeMonoPcmWave(input, sampleCount = 22_050)
            val sourceUri = Uri.fromFile(input)
            val info = MediaOptimizer.inspect(context, sourceUri)

            assertTrue("The WAV input should expose an audio track.", info.hasAudio)
            assertFalse("The WAV input must not expose a video track.", info.hasVideo)
            assertTrue("The WAV duration should be available.", info.durationMs >= 400L)

            val plan = MediaCompressionPlanner.create(
                info,
                MediaCompressionOptions(quality = MediaQuality.BALANCED)
            )
            assertNotNull(plan.targetAudioBitrateBps)
            assertFalse(info.hasVideo)

            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val listener = object : Transformer.Listener {
                    override fun onCompleted(
                        composition: androidx.media3.transformer.Composition,
                        result: ExportResult
                    ) {
                        didFinish.set(true)
                        completed.countDown()
                    }

                    override fun onError(
                        composition: androidx.media3.transformer.Composition,
                        result: ExportResult,
                        exception: ExportException
                    ) {
                        failure.set(exception)
                        didFinish.set(true)
                        completed.countDown()
                    }
                }
                val transformer = MediaOptimizer.createTransformer(context, info, plan, listener)
                activeTransformer.set(transformer)
                val item = MediaOptimizer.createEditedMediaItem(sourceUri, info, plan)
                transformer.start(item, output.absolutePath)
            }

            assertTrue(
                "Media3 audio transcoding did not finish in time.",
                completed.await(60, TimeUnit.SECONDS)
            )
            failure.get()?.let { throw AssertionError("Media3 audio transcoding failed.", it) }
            assertTrue("The output M4A file should contain data.", output.length() > 0L)

            val outputInfo = MediaOptimizer.inspect(context, Uri.fromFile(output))
            assertTrue("The output M4A should contain an audio track.", outputInfo.hasAudio)
            assertFalse("The output M4A should not contain a video track.", outputInfo.hasVideo)
        } finally {
            if (!didFinish.get()) {
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    runCatching { activeTransformer.get()?.cancel() }
                }
            }
            input.delete()
            output.delete()
        }
    }

    private fun writeMonoPcmWave(file: File, sampleCount: Int) {
        val sampleRate = 44_100
        val channels = 1
        val bitsPerSample = 16
        val dataBytes = sampleCount * channels * bitsPerSample / 8

        DataOutputStream(FileOutputStream(file)).use { output ->
            output.writeBytes("RIFF")
            writeLittleEndianInt(output, 36 + dataBytes)
            output.writeBytes("WAVE")
            output.writeBytes("fmt ")
            writeLittleEndianInt(output, 16)
            writeLittleEndianShort(output, 1)
            writeLittleEndianShort(output, channels)
            writeLittleEndianInt(output, sampleRate)
            writeLittleEndianInt(output, sampleRate * channels * bitsPerSample / 8)
            writeLittleEndianShort(output, channels * bitsPerSample / 8)
            writeLittleEndianShort(output, bitsPerSample)
            output.writeBytes("data")
            writeLittleEndianInt(output, dataBytes)

            for (index in 0 until sampleCount) {
                val sample = (kotlin.math.sin(2.0 * Math.PI * 440.0 * index / sampleRate) * 8_000.0).toInt()
                writeLittleEndianShort(output, sample)
            }
        }
    }

    private fun writeLittleEndianInt(output: DataOutputStream, value: Int) {
        output.writeByte(value and 0xff)
        output.writeByte((value ushr 8) and 0xff)
        output.writeByte((value ushr 16) and 0xff)
        output.writeByte((value ushr 24) and 0xff)
    }

    private fun writeLittleEndianShort(output: DataOutputStream, value: Int) {
        output.writeByte(value and 0xff)
        output.writeByte((value ushr 8) and 0xff)
    }
}
