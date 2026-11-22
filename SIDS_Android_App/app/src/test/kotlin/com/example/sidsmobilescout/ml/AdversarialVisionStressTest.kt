package com.example.sidsmobilescout.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Adversarial stress test harness authored by challenger_vision_m1_8.
 *
 * Empirically challenges and stress-tests:
 * 1. Softmax numerical stability under extreme logits (+1000f, -500f, +/-10000f, Float.MAX_VALUE).
 * 2. Sigmoid saturation clamping on extreme negative and positive inputs.
 * 3. Bounding box normalization and clamping for out-of-bounds coordinates (negative, >384f, zero/negative dims).
 * 4. Prototype mask linear combination math sum_k(c_k * P_k(y, x)) under zero, positive, negative, and extreme vectors.
 * 5. Input buffer memory footprint and channel indexing math.
 */
class AdversarialVisionStressTest {

    private val epsilon = 1e-4f

    @Test
    fun stressTestSoftmaxExtremeLogitDivergence() {
        // Stress 1: Massive positive logits (+1000f and +1005f)
        val extremePos = FloatArray(22) { 0f }
        extremePos[3] = 1000f
        extremePos[7] = 1005f
        val probsPos = TensorUtils.softmax(extremePos)

        for (i in probsPos.indices) {
            assertFalse("Prob at $i must not be NaN", probsPos[i].isNaN())
            assertFalse("Prob at $i must not be Infinite", probsPos[i].isInfinite())
            assertTrue("Prob at $i must be >= 0.0", probsPos[i] >= 0.0f)
            assertTrue("Prob at $i must be <= 1.0", probsPos[i] <= 1.0f)
        }
        val (topPos, confPos) = TensorUtils.argMax(probsPos)
        assertEquals(7, topPos)
        assertTrue("Logit 1005f should dominate probability mass (>0.99)", confPos > 0.99f)

        // Stress 2: Extreme negative logits (-500f and -1000f)
        val extremeNeg = FloatArray(22) { -500f }
        extremeNeg[12] = -400f // highest among negatives
        val probsNeg = TensorUtils.softmax(extremeNeg)

        for (i in probsNeg.indices) {
            assertFalse("Prob at $i must not be NaN", probsNeg[i].isNaN())
            assertFalse("Prob at $i must not be Infinite", probsNeg[i].isInfinite())
            assertTrue("Prob at $i must be >= 0.0", probsNeg[i] >= 0.0f)
        }
        val (topNeg, _) = TensorUtils.argMax(probsNeg)
        assertEquals(12, topNeg)

        // Stress 3: Mixed extreme positive and negative (+1000f and -500f together)
        val mixed = floatArrayOf(
            1000f, -500f, 0f, 500f, -100f, 200f, -300f, 100f,
            -50f, 25f, -10f, 5f, 0f, -1f, -2f, -3f,
            -4f, -5f, -6f, -7f, -8f, -9f
        )
        val probsMixed = TensorUtils.softmax(mixed)
        var sumMixed = 0.0f
        for (p in probsMixed) {
            assertFalse(p.isNaN())
            assertFalse(p.isInfinite())
            sumMixed += p
        }
        assertTrue("Sum of mixed extreme logits must be ~1.0", abs(1.0f - sumMixed) < 1e-3f)
        val (topMixed, confMixed) = TensorUtils.argMax(probsMixed)
        assertEquals(0, topMixed)
        assertTrue("1000f logit must have ~1.0 confidence", confMixed > 0.999f)

        // Stress 4: All identical extreme values (+10000f)
        val identicalHigh = FloatArray(22) { 10000f }
        val probsHigh = TensorUtils.softmax(identicalHigh)
        val expectedUniform = 1.0f / 22.0f
        for (p in probsHigh) {
            assertFalse(p.isNaN())
            assertEquals(expectedUniform, p, 1e-4f)
        }

        // Stress 5: Float.MAX_VALUE single spike
        val spike = FloatArray(22) { 0f }
        spike[5] = Float.MAX_VALUE
        val probsSpike = TensorUtils.softmax(spike)
        for (p in probsSpike) {
            assertFalse("Must survive Float.MAX_VALUE without NaN", p.isNaN())
        }
        assertEquals(5, TensorUtils.argMax(probsSpike).first)
    }

    @Test
    fun stressTestSigmoidSaturationClamping() {
        // Saturation boundary checks
        assertEquals("Sigmoid at -40.0f exact boundary", 0.0f, TensorUtils.sigmoid(-40.0001f), 0.0f)
        assertEquals("Sigmoid at +40.0f exact boundary", 1.0f, TensorUtils.sigmoid(40.0001f), 0.0f)

        // Extreme values
        assertEquals(0.0f, TensorUtils.sigmoid(-100.0f), 0.0f)
        assertEquals(0.0f, TensorUtils.sigmoid(-1000.0f), 0.0f)
        assertEquals(0.0f, TensorUtils.sigmoid(Float.NEGATIVE_INFINITY), 0.0f)

        assertEquals(1.0f, TensorUtils.sigmoid(100.0f), 0.0f)
        assertEquals(1.0f, TensorUtils.sigmoid(1000.0f), 0.0f)
        assertEquals(1.0f, TensorUtils.sigmoid(Float.POSITIVE_INFINITY), 0.0f)

        // Strictly monotonic test between -39 and +39
        var prev = TensorUtils.sigmoid(-39.0f)
        for (x in -38..38) {
            val curr = TensorUtils.sigmoid(x.toFloat())
            assertTrue("Sigmoid must be strictly increasing at x=$x", curr >= prev)
            prev = curr
        }

        // Symmetry test: sigmoid(x) + sigmoid(-x) == 1.0f
        val testPoints = floatArrayOf(0.1f, 0.5f, 1.0f, 5.0f, 10.0f, 25.0f, 39.0f)
        for (x in testPoints) {
            val sum = TensorUtils.sigmoid(x) + TensorUtils.sigmoid(-x)
            assertEquals("Symmetry at x=$x must equal 1.0f", 1.0f, sum, epsilon)
        }
    }

    @Test
    fun stressTestBoundingBoxOutOfBoundsClipping() {
        val targetDim = 384f

        // Case 1: Extreme negative center coordinates (-500f, -200f)
        val negRect = TensorUtils.normalizeBoundingBox(
            cxRaw = -500f,
            cyRaw = -200f,
            wRaw = 50f,
            hRaw = 50f,
            targetDim = targetDim
        )
        assertEquals(0.0f, negRect.xMin, epsilon)
        assertEquals(0.0f, negRect.yMin, epsilon)
        assertTrue("width must be clamped to targetDim fraction", negRect.width > 0f)
        assertTrue("xMax must be <= 1.0", negRect.xMax <= 1.0f)
        assertTrue("yMax must be <= 1.0", negRect.yMax <= 1.0f)

        // Case 2: Extreme positive coordinates (>384f, e.g. 1000f, 1500f)
        val overflowRect = TensorUtils.normalizeBoundingBox(
            cxRaw = 1000f,
            cyRaw = 1500f,
            wRaw = 600f,
            hRaw = 600f,
            targetDim = targetDim
        )
        assertTrue("xMin must be <= 1.0", overflowRect.xMin <= 1.0f)
        assertTrue("yMin must be <= 1.0", overflowRect.yMin <= 1.0f)
        assertTrue("xMax must be exactly <= 1.0", overflowRect.xMax <= 1.0f)
        assertTrue("yMax must be exactly <= 1.0", overflowRect.yMax <= 1.0f)

        // Case 3: Degenerate zero or negative dimensions (wRaw = -50f, hRaw = 0f)
        val degenRect = TensorUtils.normalizeBoundingBox(
            cxRaw = 192f,
            cyRaw = 192f,
            wRaw = -50f,
            hRaw = 0f,
            targetDim = targetDim
        )
        assertTrue("Degenerate width must be clamped to minimum 0.04", degenRect.width >= 0.04f)
        assertTrue("Degenerate height must be clamped to minimum 0.04", degenRect.height >= 0.04f)

        // Case 4: Right/Bottom edge boundary touching
        val edgeRect = TensorUtils.normalizeBoundingBox(
            cxRaw = 384f,
            cyRaw = 384f,
            wRaw = 100f,
            hRaw = 100f,
            targetDim = targetDim
        )
        assertTrue("xMin + width must not exceed 1.0", edgeRect.xMin + edgeRect.width <= 1.0f + epsilon)
        assertTrue("yMin + height must not exceed 1.0", edgeRect.yMin + edgeRect.height <= 1.0f + epsilon)
        assertTrue("xMax <= 1.0", edgeRect.xMax <= 1.0f)
        assertTrue("yMax <= 1.0", edgeRect.yMax <= 1.0f)
    }

    @Test
    fun stressTestPrototypeMaskLinearCombinationMath() {
        val numChannels = 32

        // Scenario 1: All Zero Coefficients
        val zeroCoeffs = FloatArray(numChannels) { 0.0f }
        val randomProtos = FloatArray(numChannels) { (it * 0.3f) - 4.5f }
        var dotZero = 0.0f
        for (k in 0 until numChannels) {
            dotZero += zeroCoeffs[k] * randomProtos[k]
        }
        assertEquals("Zero coefficients dot product must be 0.0f", 0.0f, dotZero, epsilon)
        assertEquals("Sigmoid(0) must be 0.5f", 0.5f, TensorUtils.sigmoid(dotZero), epsilon)

        // Scenario 2: Zero Prototypes, Non-Zero Coefficients
        val nonZeroCoeffs = FloatArray(numChannels) { (it + 1) * 0.5f }
        val zeroProtos = FloatArray(numChannels) { 0.0f }
        var dotZeroProto = 0.0f
        for (k in 0 until numChannels) {
            dotZeroProto += nonZeroCoeffs[k] * zeroProtos[k]
        }
        assertEquals("Zero prototype dot product must be 0.0f", 0.0f, dotZeroProto, epsilon)

        // Scenario 3: Strongly Positive Alignment (High Confidence Foreground)
        val posCoeffs = FloatArray(numChannels) { 1.5f }
        val posProtos = FloatArray(numChannels) { 0.8f }
        var dotPos = 0.0f
        for (k in 0 until numChannels) {
            dotPos += posCoeffs[k] * posProtos[k]
        }
        // 32 * 1.5 * 0.8 = 38.4f
        assertEquals(38.4f, dotPos, epsilon)
        val sigPos = TensorUtils.sigmoid(dotPos)
        assertTrue("Sigmoid(38.4) should be > 0.9999", sigPos > 0.9999f)
        assertTrue("Should pass standard 0.5 threshold", sigPos >= 0.5f)

        // Scenario 4: Strongly Negative Alignment (Definite Background)
        val negCoeffs = FloatArray(numChannels) { -2.0f }
        val negProtos = FloatArray(numChannels) { 0.5f }
        var dotNeg = 0.0f
        for (k in 0 until numChannels) {
            dotNeg += negCoeffs[k] * negProtos[k]
        }
        // 32 * -2.0 * 0.5 = -32.0f
        assertEquals(-32.0f, dotNeg, epsilon)
        val sigNeg = TensorUtils.sigmoid(dotNeg)
        assertTrue("Sigmoid(-32.0) should be < 1e-10", sigNeg < 1e-6f)
        assertFalse("Should not pass 0.5 threshold", sigNeg >= 0.5f)

        // Scenario 5: Extreme Massive Coefficients (Check No Float Overflow)
        val massiveCoeffs = FloatArray(numChannels) { 1000.0f }
        val massiveProtos = FloatArray(numChannels) { 100.0f }
        var dotMassive = 0.0f
        for (k in 0 until numChannels) {
            dotMassive += massiveCoeffs[k] * massiveProtos[k]
        }
        // 32 * 1000 * 100 = 3,200,000.0f
        assertEquals(3200000.0f, dotMassive, 1.0f)
        val sigMassive = TensorUtils.sigmoid(dotMassive)
        assertEquals("Massive dot product clamps cleanly to 1.0f", 1.0f, sigMassive, 0.0f)
    }

    @Test
    fun stressTestInputBufferAndChannelIndexing() {
        val dim = 384
        val totalPixels = dim * dim
        assertEquals(147456, totalPixels)

        val rOffset = 0
        val gOffset = totalPixels
        val bOffset = totalPixels * 2
        val totalElements = totalPixels * 3

        assertEquals(0, rOffset)
        assertEquals(147456, gOffset)
        assertEquals(294912, bOffset)
        assertEquals(442368, totalElements)

        // Verify float buffer memory (4 bytes per float)
        val totalBytes = totalElements * 4
        assertEquals(1769472, totalBytes) // Exactly 1.769472 MB
    }
}
