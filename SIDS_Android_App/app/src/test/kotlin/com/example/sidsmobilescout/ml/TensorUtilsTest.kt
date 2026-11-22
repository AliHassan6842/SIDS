package com.example.sidsmobilescout.ml

import com.example.sidsmobilescout.data.PestCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Unit tests verifying mathematical correctness, numerical stability,
 * and edge cases for the on-device vision pipeline.
 */
class TensorUtilsTest {

    @Test
    fun testSoftmaxSumsToOneAndPreservesOrder() {
        val logits = floatArrayOf(0.5f, 1.2f, 3.8f, -0.4f, 2.1f)
        val probs = TensorUtils.softmax(logits)

        assertEquals(logits.size, probs.size)

        var sum = 0f
        for (p in probs) {
            assertTrue("Probability $p must be non-negative", p >= 0f)
            assertTrue("Probability $p must be <= 1.0", p <= 1f)
            sum += p
        }
        assertTrue("Sum of probabilities must equal 1.0 (got $sum)", abs(1.0f - sum) < 1e-5f)

        // Argmax must be index 2 (logit 3.8f)
        val (topId, maxProb) = TensorUtils.argMax(probs)
        assertEquals(2, topId)
        assertTrue("Top prob must be highest", maxProb > probs[0])
        assertTrue("Top prob must be highest", maxProb > probs[1])
        assertTrue("Top prob must be highest", maxProb > probs[4])
    }

    @Test
    fun testSoftmaxHandlesExtremeValuesWithoutOverflow() {
        val extremeLogits = floatArrayOf(1000f, 500f, -1000f, 0f)
        val probs = TensorUtils.softmax(extremeLogits)

        for (p in probs) {
            assertFalse("Probability must not be NaN", p.isNaN())
            assertFalse("Probability must not be infinite", p.isInfinite())
        }

        val (topId, maxProb) = TensorUtils.argMax(probs)
        assertEquals(0, topId)
        assertTrue("Top prob for extreme logit 1000 must be approx 1.0", abs(1.0f - maxProb) < 1e-4f)
    }

    @Test
    fun testSigmoidActivation() {
        assertEquals(0.5f, TensorUtils.sigmoid(0.0f), 1e-4f)
        assertEquals(1.0f, TensorUtils.sigmoid(100.0f), 1e-4f)
        assertEquals(0.0f, TensorUtils.sigmoid(-100.0f), 1e-4f)
        assertTrue(TensorUtils.sigmoid(2.0f) > TensorUtils.sigmoid(1.0f))
    }

    @Test
    fun testNormalizeBoundingBoxInBounds() {
        // Center at (192, 192), width 96, height 96 on 384x384 image
        val rect = TensorUtils.normalizeBoundingBox(192f, 192f, 96f, 96f, 384f)

        assertEquals(0.375f, rect.xMin, 1e-3f)
        assertEquals(0.375f, rect.yMin, 1e-3f)
        assertEquals(0.25f, rect.width, 1e-3f)
        assertEquals(0.25f, rect.height, 1e-3f)
        assertEquals(0.5f, rect.centerX, 1e-3f)
        assertEquals(0.5f, rect.centerY, 1e-3f)
        assertEquals(0.625f, rect.xMax, 1e-3f)
        assertEquals(0.625f, rect.yMax, 1e-3f)
    }

    @Test
    fun testNormalizeBoundingBoxClampsOutOfBounds() {
        // Coordinate out of bounds
        val rect = TensorUtils.normalizeBoundingBox(-50f, 500f, 400f, 400f, 384f)

        assertTrue(rect.xMin >= 0.0f)
        assertTrue(rect.yMin <= 1.0f)
        assertTrue(rect.xMax <= 1.0f)
        assertTrue(rect.yMax <= 1.0f)
    }

    @Test
    fun testTaxonomyCatalogCoversAll22Taxa() {
        assertEquals(22, PestCatalog.ALL_22_TAXA.size)

        // Validate Beneficial Predators
        val ladybird = PestCatalog.getTaxon(18)
        assertEquals("Coccinella septempunctata", ladybird.scientificName)
        assertTrue(ladybird.isBeneficial)
        assertFalse(ladybird.isDisease)

        val lacewing = PestCatalog.getTaxon(19)
        assertEquals("Chrysoperla carnea", lacewing.scientificName)
        assertTrue(lacewing.isBeneficial)

        // Validate Healthy Canopy
        val canopy = PestCatalog.getTaxon(20)
        assertEquals("PLANT_FOLIAGE_HEALTHY_CANOPY", canopy.scientificName)
        assertTrue(canopy.isHealthyFoliage)

        // Validate Foliar Pathology Lesion
        val lesion = PestCatalog.getTaxon(21)
        assertEquals("FOLIAR_DISEASE_AND_ABIOTIC_LESION", lesion.scientificName)
        assertTrue(lesion.isDisease)

        // Verify harmful pest classes (0..17)
        for (i in 0..17) {
            val pest = PestCatalog.getTaxon(i)
            assertFalse("Taxon $i must not be beneficial", pest.isBeneficial)
            assertFalse("Taxon $i must not be disease", pest.isDisease)
            assertTrue("Taxon $i must have an Urdu name", pest.commonUrdu.isNotBlank())
            assertTrue("Taxon $i must have recommended chemical", pest.recommendedChemical.isNotBlank())
        }
    }

    @Test
    fun testUnletterboxBoundingBoxRestoresAspectRatioCoordinates() {
        // 640x480 camera frame letterboxed into 384x384:
        // scale = 384 / 640 = 0.6f -> newW = 384, newH = 288 -> padX = 0f, padY = 48f
        val meta = LetterboxMetadata(
            scale = 0.6f,
            padX = 0f,
            padY = 48f,
            sourceWidth = 640,
            sourceHeight = 480,
            targetDim = 384
        )
        // Center box in 384x384 model space: xMin=0.25, yMin=0.375, width=0.5, height=0.25
        val modelBox = NormalizedRect(xMin = 0.25f, yMin = 0.375f, width = 0.50f, height = 0.25f)
        val unmapped = TensorUtils.unletterboxBoundingBox(modelBox, meta)

        assertEquals(0.25f, unmapped.xMin, 1e-3f)
        // (0.375 * 384 - 48) / 288 = (144 - 48) / 288 = 96 / 288 = 0.3333f
        assertEquals(0.3333f, unmapped.yMin, 1e-3f)
        assertEquals(0.50f, unmapped.width, 1e-3f)
        // (0.25 * 384) / 288 = 96 / 288 = 0.3333f
        assertEquals(0.3333f, unmapped.height, 1e-3f)
    }

    @Test
    fun testAdaptiveFrameThrottlerRateLimitingAndThermalGovernor() {
        val throttler = com.example.sidsmobilescout.camera.AdaptiveFrameThrottler(
            normalTargetFps = 5.0f,
            thermalThrottleFps = 2.0f
        )

        // First frame at t=1000ms acquires lock
        assertTrue(throttler.tryAcquire(nowMs = 1000L))
        // Concurrent frame at t=1016ms must be rejected while lock is held
        assertFalse(throttler.tryAcquire(nowMs = 1016L))

        // Complete frame 1 at t=1080ms (duration 80ms)
        throttler.release(durationMs = 80L, nowMs = 1080L)

        // Next frame arriving too early at t=1150ms (only 70ms elapsed < 200ms 5-FPS interval) is dropped
        assertFalse(throttler.tryAcquire(nowMs = 1150L))

        // Frame arriving at t=1290ms (210ms elapsed >= 200ms) is accepted
        assertTrue(throttler.tryAcquire(nowMs = 1290L))
        throttler.release(durationMs = 90L, nowMs = 1380L)

        // Simulate thermal stress (PowerManager.THERMAL_STATUS_MODERATE = 2) -> drops to 2 FPS (500ms interval)
        throttler.updateThermalStatus(2)
        assertEquals(500L, throttler.currentMinIntervalMs())
        assertFalse(throttler.tryAcquire(nowMs = 1650L)) // 270ms < 500ms
        assertTrue(throttler.tryAcquire(nowMs = 1900L))  // 520ms >= 500ms
        throttler.release(durationMs = 100L, nowMs = 2000L)
    }
}
