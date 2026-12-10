package com.arzip.app.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageOptimizerTest {
    @Test
    fun landscapeImageFitsInsideMaximumEdge() {
        assertEquals(Pair(1920, 1080), ImageOptimizer.fitWithinBounds(3840, 2160, 1920))
    }

    @Test
    fun portraitImageFitsInsideMaximumEdge() {
        assertEquals(Pair(1080, 1920), ImageOptimizer.fitWithinBounds(2160, 3840, 1920))
    }

    @Test
    fun smallImageIsNeverEnlarged() {
        assertEquals(Pair(640, 480), ImageOptimizer.fitWithinBounds(640, 480, 1920))
    }

    @Test
    fun squareImageKeepsItsAspectRatio() {
        assertEquals(Pair(1200, 1200), ImageOptimizer.fitWithinBounds(4000, 4000, 1200))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTargetSizeBelowSafeMinimum() {
        ImageOptions(targetSizeBytes = 1024L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTargetSizeAboveSafeMaximum() {
        ImageOptions(targetSizeBytes = 21L * 1024L * 1024L)
    }

    @Test
    fun sampleSizeAvoidsDecodingMuchMoreThanNeeded() {
        assertEquals(2, ImageOptimizer.calculateSampleSize(4032, 3024, 1920))
        assertEquals(1, ImageOptimizer.calculateSampleSize(1280, 720, 1920))
    }
}
