package com.arzip.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCompressionPlannerTest {
    @Test
    fun videoPlanNeverUpscalesAndReducesBitrate() {
        val info = MediaInfo(
            videoMimeType = "video/avc",
            audioMimeType = "audio/aac",
            videoWidth = 1920,
            videoHeight = 1080,
            videoBitrateBps = 5_000_000,
            audioBitrateBps = 192_000
        )

        val plan = MediaCompressionPlanner.create(
            info,
            MediaCompressionOptions(MediaQuality.BALANCED, targetVideoHeight = 720)
        )

        assertEquals(720, plan.outputVideoHeight)
        assertNotNull(plan.targetVideoBitrateBps)
        assertTrue(plan.targetVideoBitrateBps!! < info.videoBitrateBps)
        assertTrue(plan.targetAudioBitrateBps!! <= info.audioBitrateBps)
    }

    @Test
    fun smallerSourceIsNeverUpscaled() {
        val info = MediaInfo(
            videoMimeType = "video/avc",
            videoWidth = 854,
            videoHeight = 480,
            videoBitrateBps = 1_200_000
        )

        val plan = MediaCompressionPlanner.create(
            info,
            MediaCompressionOptions(targetVideoHeight = 1080)
        )

        assertEquals(480, plan.outputVideoHeight)
    }

    @Test
    fun audioOnlyPlanDoesNotRequestVideoEncoding() {
        val info = MediaInfo(
            audioMimeType = "audio/mpeg",
            audioBitrateBps = 320_000
        )

        val plan = MediaCompressionPlanner.create(info, MediaCompressionOptions())

        assertEquals(0, plan.outputVideoHeight)
        assertNull(plan.targetVideoBitrateBps)
        assertEquals(112_000, plan.targetAudioBitrateBps)
    }

    @Test
    fun videoWithoutBitrateUsesBoundedEstimate() {
        val info = MediaInfo(
            videoMimeType = "video/avc",
            videoWidth = 1280,
            videoHeight = 720
        )

        val plan = MediaCompressionPlanner.create(info, MediaCompressionOptions())

        assertTrue(plan.videoBitrateEstimated)
        assertTrue(plan.targetVideoBitrateBps in 64_000..30_000_000)
    }

    @Test
    fun videoTargetSizeAllocatesBitrateBudgetAndKeepsCodecMinimums() {
        val info = MediaInfo(
            videoMimeType = "video/avc",
            audioMimeType = "audio/aac",
            videoWidth = 1920,
            videoHeight = 1080,
            videoBitrateBps = 5_000_000,
            audioBitrateBps = 192_000,
            durationMs = 60_000
        )
        val targetBytes = 5L * 1024L * 1024L
        val plan = MediaCompressionPlanner.create(
            info,
            MediaCompressionOptions(targetSizeBytes = targetBytes)
        )

        assertEquals(targetBytes, plan.targetSizeBytes)
        assertTrue(plan.targetSizeFeasible == true)
        assertTrue(plan.targetTotalBitrateBps!! in 600_000..800_000)
        assertTrue(plan.targetVideoBitrateBps!! >= 64_000)
        assertTrue(plan.targetAudioBitrateBps!! >= 32_000)
        assertTrue(plan.targetVideoBitrateBps!! < info.videoBitrateBps)
    }

    @Test
    fun audioOnlyTargetSizeUsesDurationBasedBitrateBudget() {
        val info = MediaInfo(
            audioMimeType = "audio/mpeg",
            audioBitrateBps = 320_000,
            durationMs = 60_000
        )
        val plan = MediaCompressionPlanner.create(
            info,
            MediaCompressionOptions(targetSizeBytes = 1L * 1024L * 1024L)
        )

        assertNull(plan.targetVideoBitrateBps)
        assertTrue(plan.targetSizeFeasible == true)
        assertTrue(plan.targetAudioBitrateBps!! in 32_000..140_000)
    }

    @Test
    fun impossibleMediaTargetIsReportedInsteadOfRequestingUnsupportedBitrate() {
        val info = MediaInfo(
            videoMimeType = "video/avc",
            audioMimeType = "audio/aac",
            videoWidth = 1920,
            videoHeight = 1080,
            videoBitrateBps = 5_000_000,
            audioBitrateBps = 128_000,
            durationMs = 600_000
        )
        val plan = MediaCompressionPlanner.create(
            info,
            MediaCompressionOptions(targetSizeBytes = 1L * 1024L * 1024L)
        )

        assertTrue(plan.targetSizeFeasible == false)
        assertTrue(plan.targetVideoBitrateBps!! >= 64_000)
        assertTrue(plan.targetAudioBitrateBps!! >= 32_000)
    }

    @Test
    fun targetSizeWithoutDurationIsMarkedAsUnestimable() {
        val info = MediaInfo(
            audioMimeType = "audio/aac",
            audioBitrateBps = 128_000,
            durationMs = 0L
        )
        val plan = MediaCompressionPlanner.create(
            info,
            MediaCompressionOptions(targetSizeBytes = 2L * 1024L * 1024L)
        )

        assertTrue(plan.targetSizeFeasible == false)
        assertNull(plan.targetTotalBitrateBps)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMediaTargetOutsideSafeBounds() {
        MediaCompressionOptions(targetSizeBytes = 512L * 1024L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsupportedEmptyMediaIsRejected() {
        MediaCompressionPlanner.create(MediaInfo(), MediaCompressionOptions())
    }
}
