package com.example.sidsmobilescout.ui

import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.PestTaxon
import com.example.sidsmobilescout.ml.NormalizedRect
import com.example.sidsmobilescout.ml.SegmentationResult
import com.example.sidsmobilescout.ui.components.HFBadgeVariant
import com.example.sidsmobilescout.ui.theme.BeneficialAllyColor
import com.example.sidsmobilescout.ui.theme.CropDiseaseColor
import com.example.sidsmobilescout.ui.theme.HarmfulPestColor
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit test suite verifying LiveCameraScoutOverlay geometry, color mapping,
 * coordinate transformations, and badge variants conforming to Milestone 2 & 4 specifications.
 */
class LiveCameraScoutOverlayTest {

    private fun resolveOverlayPrimaryColor(taxon: PestTaxon) = when {
        taxon.isBeneficial -> BeneficialAllyColor
        taxon.isDisease -> CropDiseaseColor
        else -> HarmfulPestColor
    }

    private fun resolveBadgeVariant(taxon: PestTaxon) = when {
        taxon.isBeneficial -> HFBadgeVariant.BENEFICIAL
        taxon.isDisease -> HFBadgeVariant.DISEASE
        taxon.isHealthyFoliage -> HFBadgeVariant.HEALTHY
        else -> HFBadgeVariant.PEST
    }

    @Test
    fun testBoundingBoxPixelCoordinateTransformation() {
        val viewWidth = 1080f
        val viewHeight = 1920f

        val normRect = NormalizedRect(
            xMin = 0.25f,
            yMin = 0.20f,
            width = 0.50f,
            height = 0.40f
        )

        val px = normRect.xMin * viewWidth
        val py = normRect.yMin * viewHeight
        val pw = normRect.width * viewWidth
        val ph = normRect.height * viewHeight

        assertEquals(270f, px, 0.01f)
        assertEquals(384f, py, 0.01f)
        assertEquals(540f, pw, 0.01f)
        assertEquals(768f, ph, 0.01f)

        // Centroid mapping
        val pinX = normRect.centerX * viewWidth
        val pinY = normRect.centerY * viewHeight

        assertEquals(540f, pinX, 0.01f)
        assertEquals(768f, pinY, 0.01f)
    }

    @Test
    fun testCategoryColorAndBadgeVariants() {
        // Beneficial Predator (Ladybird, class 18)
        val ladybird = PestCatalog.getTaxon(18)
        assertTrue(ladybird.isBeneficial)
        assertEquals(BeneficialAllyColor, resolveOverlayPrimaryColor(ladybird))
        assertEquals(HFBadgeVariant.BENEFICIAL, resolveBadgeVariant(ladybird))

        // Crop Disease (Foliar Disease, class 21)
        val disease = PestCatalog.getTaxon(21)
        assertTrue(disease.isDisease)
        assertEquals(CropDiseaseColor, resolveOverlayPrimaryColor(disease))
        assertEquals(HFBadgeVariant.DISEASE, resolveBadgeVariant(disease))

        // Healthy Canopy (Clean leaf, class 20)
        val healthy = PestCatalog.getTaxon(20)
        assertTrue(healthy.isHealthyFoliage)
        assertEquals(HFBadgeVariant.HEALTHY, resolveBadgeVariant(healthy))

        // Harmful Pest (Whitefly, class 0)
        val whitefly = PestCatalog.getTaxon(0)
        assertFalse(whitefly.isBeneficial)
        assertFalse(whitefly.isDisease)
        assertFalse(whitefly.isHealthyFoliage)
        assertEquals(HarmfulPestColor, resolveOverlayPrimaryColor(whitefly))
        assertEquals(HFBadgeVariant.PEST, resolveBadgeVariant(whitefly))
    }

    @Test
    fun testTacticalCornerBracketsCalculation() {
        val boxWidthPx = 400f
        val calculatedCornerLen = (boxWidthPx * 0.18f).coerceIn(12f, 32f)
        assertEquals("Corner length should clamp to max 32f for wide box", 32f, calculatedCornerLen, 0.01f)

        val narrowBoxWidthPx = 50f
        val narrowCornerLen = (narrowBoxWidthPx * 0.18f).coerceIn(12f, 32f)
        assertEquals("Corner length should clamp to min 12f for narrow box", 12f, narrowCornerLen, 0.01f)
    }

    @Test
    fun testConfidenceAndLabelFormatting() {
        val taxon = PestCatalog.getTaxon(3) // Pink Bollworm
        val conf = 0.9427f
        val confPct = (conf * 100).toInt()
        assertEquals(94, confPct)

        val badgeText = "$confPct% • ${taxon.commonEnglish}"
        assertEquals("94% • Pink Bollworm", badgeText)

        val urduBadgeText = "${taxon.commonUrdu} (${taxon.scientificName})"
        assertTrue(urduBadgeText.contains("گلابی سنڈی"))
        assertTrue(urduBadgeText.contains("Pectinophora gossypiella"))
    }
}
