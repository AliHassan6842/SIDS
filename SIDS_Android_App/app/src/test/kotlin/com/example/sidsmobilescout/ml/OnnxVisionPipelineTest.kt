package com.example.sidsmobilescout.ml

import com.example.sidsmobilescout.data.EntomologicalOrder
import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.PestTaxon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Tier 1 & Tier 2 unit test suite for ONNX vision pipeline mathematics,
 * decoupled tensor outputs, softmax stability, 22 taxa mappings, and boundary cases.
 */
class OnnxVisionPipelineTest {

    private val epsilon = 1e-4f

    @Test
    fun testModelInputAndPrototypeConstants() {
        assertEquals("Model input dimension must strictly be 384x384", 384, TensorUtils.MODEL_INPUT_SIZE)
        assertEquals("Total taxa classes must be 22", 22, TensorUtils.NUM_CLASSES)
        assertEquals("Prototype mask channels must be 32", 32, TensorUtils.PROTO_CHANNELS)
        assertEquals("Prototype spatial resolution must be 96x96 (384 / 4)", 96, TensorUtils.PROTO_SPATIAL_DIM)
    }

    @Test
    fun testSoftmaxSumToOne() {
        val logits = floatArrayOf(
            2.5f, 1.0f, -0.5f, 0.0f, 3.2f, -1.2f, 0.8f, 1.5f,
            -2.0f, 0.1f, 4.0f, -0.3f, 1.1f, 0.5f, -1.0f, 2.0f,
            0.4f, -0.8f, 1.9f, -1.5f, 0.2f, 3.0f
        )
        assertEquals(22, logits.size)
        val probs = TensorUtils.softmax(logits)
        assertEquals(22, probs.size)

        var sum = 0.0f
        for (p in probs) {
            assertTrue("Probability must be >= 0", p >= 0.0f)
            assertTrue("Probability must be <= 1", p <= 1.0f)
            sum += p
        }
        assertTrue("Softmax probabilities must sum to 1.0 within epsilon (got $sum)", abs(1.0f - sum) < epsilon)

        // ArgMax must correspond to index 10 (highest logit 4.0f)
        val (topId, maxProb) = TensorUtils.argMax(probs)
        assertEquals(10, topId)
        assertTrue(maxProb > 0.3f)
    }

    @Test
    fun testSoftmaxNumericalStabilityWithExtremePositiveLogits() {
        // High logits that would cause exp() overflow if not max-subtracted
        val extremeLogits = FloatArray(22) { 0f }
        extremeLogits[0] = 1000f
        extremeLogits[1] = 1005f
        extremeLogits[2] = 995f

        val probs = TensorUtils.softmax(extremeLogits)
        for (p in probs) {
            assertFalse("Softmax must not produce NaN", p.isNaN())
            assertFalse("Softmax must not produce Infinity", p.isInfinite())
        }

        val (topId, maxProb) = TensorUtils.argMax(probs)
        assertEquals("Highest logit at index 1 must be selected", 1, topId)
        assertTrue("Index 1 should dominate probability mass", maxProb > 0.99f)
    }

    @Test
    fun testSoftmaxNumericalStabilityWithExtremeNegativeLogits() {
        val extremeNegative = FloatArray(22) { -500f }
        extremeNegative[5] = -400f // Relatively highest

        val probs = TensorUtils.softmax(extremeNegative)
        for (p in probs) {
            assertFalse("Must not produce NaN on large negative logits", p.isNaN())
        }

        val (topId, _) = TensorUtils.argMax(probs)
        assertEquals(5, topId)
    }

    @Test
    fun testSoftmaxEmptyAndSingleLogit() {
        val empty = TensorUtils.softmax(FloatArray(0))
        assertEquals(0, empty.size)

        val single = TensorUtils.softmax(floatArrayOf(42.0f))
        assertEquals(1, single.size)
        assertEquals(1.0f, single[0], epsilon)
    }

    @Test
    fun testSoftmaxUniformDistribution() {
        val uniformLogits = FloatArray(22) { 0.0f }
        val probs = TensorUtils.softmax(uniformLogits)
        val expectedProb = 1.0f / 22.0f

        for (i in 0 until 22) {
            assertEquals("Equal logits must produce uniform distribution", expectedProb, probs[i], epsilon)
        }
    }

    @Test
    fun testSigmoidStandardAndSaturationGuards() {
        // Center point
        assertEquals("sigmoid(0) must equal 0.5", 0.5f, TensorUtils.sigmoid(0.0f), epsilon)

        // Saturation guards
        assertEquals("sigmoid(<-40) must clamp cleanly to 0.0", 0.0f, TensorUtils.sigmoid(-50.0f), 0.0f)
        assertEquals("sigmoid(>40) must clamp cleanly to 1.0", 1.0f, TensorUtils.sigmoid(50.0f), 0.0f)

        // Monotonic property
        assertTrue(TensorUtils.sigmoid(2.0f) > TensorUtils.sigmoid(1.0f))
        assertTrue(TensorUtils.sigmoid(-1.0f) > TensorUtils.sigmoid(-2.0f))

        // Symmetry property: sigmoid(x) + sigmoid(-x) = 1.0
        val x = 2.718f
        val symmetry = TensorUtils.sigmoid(x) + TensorUtils.sigmoid(-x)
        assertEquals(1.0f, symmetry, epsilon)
    }

    @Test
    fun testNormalizeBoundingBoxStandard() {
        // Centered box with width=96, height=96 in 384x384 image
        val rect = TensorUtils.normalizeBoundingBox(
            cxRaw = 192f,
            cyRaw = 192f,
            wRaw = 96f,
            hRaw = 96f,
            targetDim = 384f
        )

        assertEquals("xMin should be (192 - 48)/384 = 0.375", 0.375f, rect.xMin, epsilon)
        assertEquals("yMin should be (192 - 48)/384 = 0.375", 0.375f, rect.yMin, epsilon)
        assertEquals("width should be 96/384 = 0.25", 0.25f, rect.width, epsilon)
        assertEquals("height should be 96/384 = 0.25", 0.25f, rect.height, epsilon)

        // Derived properties
        assertEquals(0.625f, rect.xMax, epsilon)
        assertEquals(0.625f, rect.yMax, epsilon)
        assertEquals(0.5f, rect.centerX, epsilon)
        assertEquals(0.5f, rect.centerY, epsilon)
    }

    @Test
    fun testNormalizeBoundingBoxClamping() {
        // Out-of-bounds negative center coordinates
        val negativeBox = TensorUtils.normalizeBoundingBox(
            cxRaw = -50f,
            cyRaw = -30f,
            wRaw = 50f,
            hRaw = 50f,
            targetDim = 384f
        )
        assertTrue("xMin must not be negative", negativeBox.xMin >= 0.0f)
        assertTrue("yMin must not be negative", negativeBox.yMin >= 0.0f)
        assertTrue("width must be at least minimum 0.04", negativeBox.width >= 0.04f)
        assertTrue("height must be at least minimum 0.04", negativeBox.height >= 0.04f)

        // Huge coordinates exceeding boundary
        val overflowBox = TensorUtils.normalizeBoundingBox(
            cxRaw = 500f,
            cyRaw = 500f,
            wRaw = 200f,
            hRaw = 200f,
            targetDim = 384f
        )
        assertTrue("xMin must be <= 1.0", overflowBox.xMin <= 1.0f)
        assertTrue("yMin must be <= 1.0", overflowBox.yMin <= 1.0f)
        assertTrue("xMax must be <= 1.0", overflowBox.xMax <= 1.0f)
        assertTrue("yMax must be <= 1.0", overflowBox.yMax <= 1.0f)
    }

    @Test
    fun testTaxonomy22MappingsCompleteness() {
        val allTaxa = PestCatalog.ALL_22_TAXA
        assertEquals("PestCatalog must contain exactly 22 taxa", 22, allTaxa.size)

        for (i in 0 until 22) {
            val taxon = PestCatalog.getTaxon(i)
            assertEquals("Taxon id must match index", i, taxon.id)
            assertNotNull("Taxon scientific name must not be null", taxon.scientificName)
            assertNotNull("Taxon commonEnglish must not be null", taxon.commonEnglish)
            assertNotNull("Taxon commonUrdu must not be null", taxon.commonUrdu)
            assertTrue("Primary crops must be documented", taxon.primaryCrops.isNotEmpty())
            assertTrue("Economic threshold must be documented", taxon.economicThresholdLevel.isNotEmpty())
            assertTrue("Recommended chemical must be documented", taxon.recommendedChemical.isNotEmpty())
        }

        // Verify specific critical anchor taxa per requirements
        val whitefly = PestCatalog.getTaxon(0)
        assertEquals("Bemisia tabaci", whitefly.scientificName)
        assertEquals(EntomologicalOrder.HEMIPTERA, whitefly.order)
        assertFalse(whitefly.isBeneficial)
        assertFalse(whitefly.isDisease)

        val jassid = PestCatalog.getTaxon(1)
        assertEquals("Amrasca biguttula", jassid.scientificName)

        val ladybird = PestCatalog.getTaxon(18)
        assertEquals("Coccinella septempunctata", ladybird.scientificName)
        assertEquals(EntomologicalOrder.BENEFICIAL, ladybird.order)
        assertTrue("Ladybird must be marked beneficial", ladybird.isBeneficial)
        assertEquals("Ladybird must have 0 PHI days", 0, ladybird.preHarvestIntervalDays)

        val lacewing = PestCatalog.getTaxon(19)
        assertEquals("Chrysoperla carnea", lacewing.scientificName)
        assertEquals(EntomologicalOrder.BENEFICIAL, lacewing.order)
        assertTrue("Lacewing must be marked beneficial", lacewing.isBeneficial)

        val healthyCanopy = PestCatalog.getTaxon(20)
        assertTrue("Canopy must be marked healthy foliage", healthyCanopy.isHealthyFoliage)

        val foliarDisease = PestCatalog.getTaxon(21)
        assertTrue("Class 21 must be marked disease", foliarDisease.isDisease)
        assertEquals(EntomologicalOrder.FOLIAGE_DISEASE, foliarDisease.order)
    }

    @Test
    fun testTaxonomyOutOfBoundsFallback() {
        val fallbackNegative = PestCatalog.getTaxon(-1)
        assertEquals(0, fallbackNegative.id)

        val fallbackLarge = PestCatalog.getTaxon(999)
        assertEquals(0, fallbackLarge.id)
    }

    @Test
    fun testPlanarRgbBufferChannelOffsets() {
        val inputDim = 384
        val totalPixels = inputDim * inputDim
        assertEquals(147456, totalPixels)

        val rOffset = 0
        val gOffset = totalPixels
        val bOffset = totalPixels * 2
        val totalFloats = totalPixels * 3

        assertEquals(0, rOffset)
        assertEquals(147456, gOffset)
        assertEquals(294912, bOffset)
        assertEquals(442368, totalFloats)

        // FloatBuffer memory footprint: 442,368 * 4 bytes = 1.769 MB
        val bufferSizeBytes = totalFloats * 4
        assertEquals(1769472, bufferSizeBytes)
    }

    @Test
    fun testPrototypeMaskLinearCombinationMath() {
        // Pure math verification of dot product sum_k(c_k * P_k(y, x))
        val coeffs = FloatArray(32) { 0.5f }
        val protoPlanes = Array(32) { Array(96) { FloatArray(96) { 0.2f } } }

        var dotProduct = 0.0f
        for (k in 0 until 32) {
            dotProduct += coeffs[k] * protoPlanes[k][0][0]
        }
        // 32 * 0.5 * 0.2 = 3.2f
        assertEquals(3.2f, dotProduct, epsilon)

        val sigmoidVal = TensorUtils.sigmoid(dotProduct)
        assertTrue("Sigmoid(3.2) must be > 0.9", sigmoidVal > 0.9f)
        assertTrue("Binary threshold 0.5 should pass", sigmoidVal >= 0.5f)

        // Strongly negative test
        val negCoeffs = FloatArray(32) { -2.0f }
        var negDot = 0.0f
        for (k in 0 until 32) {
            negDot += negCoeffs[k] * protoPlanes[k][0][0]
        }
        // 32 * -2.0 * 0.2 = -12.8f
        assertEquals(-12.8f, negDot, epsilon)
        val negSigmoid = TensorUtils.sigmoid(negDot)
        assertTrue("Sigmoid(-12.8) must be near 0", negSigmoid < 0.001f)
        assertFalse("Binary threshold 0.5 should reject", negSigmoid >= 0.5f)
    }
}
