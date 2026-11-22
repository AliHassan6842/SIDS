package com.example.sidsmobilescout.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive agronomic engine tests covering 22 taxa ETL thresholds,
 * beneficial predator spray suppression, foliar pathology distinction,
 * dynamic biological control threshold adjustments, and knapsack tank dosing.
 */
class AgronomyEngineTest {

    @Test
    fun testBeneficialLadybirdSuppression() {
        val ladybird = PestCatalog.getTaxon(18)
        assertTrue(ladybird.isBeneficial)

        val advisory = AgronomyEngine.evaluateAdvisory(
            primaryTaxon = ladybird,
            pestCount = 15,
            beneficialPredatorCount = 5,
            fieldAcres = 2.0f
        )

        assertEquals("Beneficial predator must produce BENEFICIAL severity", AdvisorySeverity.BENEFICIAL, advisory.severity)
        assertTrue("Beneficial protection must be marked active", advisory.beneficialProtectionActive)
        assertEquals("Acre dose must be overridden to 0 ml", "0 ml", advisory.acreDose)
        assertEquals("Pre-harvest interval must be 0 days", 0, advisory.preHarvestIntervalDays)
        assertTrue("Heading must contain DO NOT SPRAY advisory", advisory.heading.contains("DO NOT SPRAY"))
        assertTrue("Chemical formula must instruct conservation", advisory.chemicalFormula.contains("No Chemical Spray"))
        assertTrue("Voice prompt must warn against spraying", advisory.voicePromptShort.contains("Do not spray"))
    }

    @Test
    fun testBeneficialLacewingSuppression() {
        val lacewing = PestCatalog.getTaxon(19)
        assertTrue(lacewing.isBeneficial)

        val advisory = AgronomyEngine.evaluateAdvisory(
            primaryTaxon = lacewing,
            pestCount = 8
        )

        assertEquals(AdvisorySeverity.BENEFICIAL, advisory.severity)
        assertTrue(advisory.beneficialProtectionActive)
        assertEquals("0 ml", advisory.acreDose)
        assertEquals(0, advisory.preHarvestIntervalDays)
        assertTrue(advisory.heading.contains("DO NOT SPRAY"))
    }

    @Test
    fun testHealthyCanopyAdvisory() {
        val healthyCanopy = PestCatalog.getTaxon(20)
        assertTrue(healthyCanopy.isHealthyFoliage)

        val advisory = AgronomyEngine.evaluateAdvisory(
            primaryTaxon = healthyCanopy,
            pestCount = 0
        )

        assertEquals("Clean canopy must produce SAFE severity", AdvisorySeverity.SAFE, advisory.severity)
        assertFalse("No beneficial active flag on clean canopy", advisory.beneficialProtectionActive)
        assertEquals("0 ml", advisory.acreDose)
        assertEquals("No Chemical Required", advisory.chemicalFormula)
        assertEquals(0, advisory.preHarvestIntervalDays)
        assertTrue(advisory.heading.contains("CLEAN CROP CANOPY"))
    }

    @Test
    fun testFoliarDiseasePathologyDistinction() {
        val foliarDisease = PestCatalog.getTaxon(21)
        assertTrue(foliarDisease.isDisease)

        val advisory = AgronomyEngine.evaluateAdvisory(
            primaryTaxon = foliarDisease,
            pestCount = 3 // Exceeds ETL 1.0f
        )

        assertEquals("Foliar disease above ETL must produce CRITICAL severity", AdvisorySeverity.CRITICAL, advisory.severity)
        assertTrue("Must prescribe Fungicide (Difenoconazole/Mancozeb)", advisory.chemicalFormula.contains("Fungicide") || advisory.chemicalFormula.contains("Difenoconazole"))
        assertTrue("IRAC must indicate FRAC fungicide classification", advisory.iracModeOfAction.contains("FRAC"))
        assertEquals("Pre-harvest interval for fungicide must be 14 days", 14, advisory.preHarvestIntervalDays)
    }

    @Test
    fun testAllHarmfulTaxaThresholdLevels() {
        // Classes 0..17 are harmful pests
        for (i in 0..17) {
            val taxon = PestCatalog.getTaxon(i)
            assertFalse("${taxon.commonEnglish} must not be beneficial", taxon.isBeneficial)
            assertFalse("${taxon.commonEnglish} must not be healthy canopy", taxon.isHealthyFoliage)

            // Sub-threshold test (0 count)
            val safeAdvisory = AgronomyEngine.evaluateAdvisory(
                primaryTaxon = taxon,
                pestCount = 0
            )
            assertEquals("${taxon.commonEnglish} at count 0 must be SAFE", AdvisorySeverity.SAFE, safeAdvisory.severity)

            // Critical threshold breached test
            val breachedCount = (taxon.etlNumericThreshold + 5.0f).toInt()
            val criticalAdvisory = AgronomyEngine.evaluateAdvisory(
                primaryTaxon = taxon,
                pestCount = breachedCount
            )
            assertEquals("${taxon.commonEnglish} at count $breachedCount must be CRITICAL", AdvisorySeverity.CRITICAL, criticalAdvisory.severity)
            assertEquals("Chemical must match taxon recommendation", taxon.recommendedChemical, criticalAdvisory.chemicalFormula)
            assertEquals("Acre dose must match taxon recommendation", taxon.recommendedAcreDose, criticalAdvisory.acreDose)
            assertEquals("PHI days must match taxon spec", taxon.preHarvestIntervalDays, criticalAdvisory.preHarvestIntervalDays)
        }
    }

    @Test
    fun testDynamicThresholdAdjustmentWithBeneficialPredators() {
        val whitefly = PestCatalog.getTaxon(0) // ETL = 5.0f
        assertEquals(5.0f, whitefly.etlNumericThreshold, 0.01f)

        // Scenario 1: No beneficial predators, 5 whiteflies -> CRITICAL
        val noPredatorsAdvisory = AgronomyEngine.evaluateAdvisory(
            primaryTaxon = whitefly,
            pestCount = 5,
            beneficialPredatorCount = 0
        )
        assertEquals("5 whiteflies with 0 predators must be CRITICAL", AdvisorySeverity.CRITICAL, noPredatorsAdvisory.severity)
        assertFalse(noPredatorsAdvisory.beneficialProtectionActive)

        // Scenario 2: 2 Ladybirds present -> Dynamic threshold becomes 5 * (1 + 0.5 * 2) = 10.0f
        // Count 5 is now below the dynamic threshold (10.0f), but >= 50% (5.0f) -> WARNING
        val withPredatorsAdvisory = AgronomyEngine.evaluateAdvisory(
            primaryTaxon = whitefly,
            pestCount = 5,
            beneficialPredatorCount = 2
        )
        assertEquals("5 whiteflies with 2 ladybirds must shift to WARNING", AdvisorySeverity.WARNING, withPredatorsAdvisory.severity)
        assertTrue(withPredatorsAdvisory.beneficialProtectionActive)

        // Scenario 3: 4 whiteflies with 2 Ladybirds -> below 50% of 10.0f -> SAFE
        val safeWithPredatorsAdvisory = AgronomyEngine.evaluateAdvisory(
            primaryTaxon = whitefly,
            pestCount = 4,
            beneficialPredatorCount = 2
        )
        assertEquals("4 whiteflies with 2 ladybirds must shift to SAFE", AdvisorySeverity.SAFE, safeWithPredatorsAdvisory.severity)

        // Scenario 4: 12 whiteflies with 2 Ladybirds -> >= 10.0f -> CRITICAL with predator notes
        val criticalWithPredatorsAdvisory = AgronomyEngine.evaluateAdvisory(
            primaryTaxon = whitefly,
            pestCount = 12,
            beneficialPredatorCount = 2
        )
        assertEquals("12 whiteflies must be CRITICAL despite 2 ladybirds", AdvisorySeverity.CRITICAL, criticalWithPredatorsAdvisory.severity)
        assertTrue(criticalWithPredatorsAdvisory.beneficialProtectionActive)
        assertTrue("Advisory details must mention selective IGR note", criticalWithPredatorsAdvisory.details.contains("beneficial ladybirds/lacewings"))
    }

    @Test
    fun testKnapsackCalculationsForVariousAcreages() {
        val whitefly = PestCatalog.getTaxon(0)

        // 1 Acre, 20L tank: 100L total water -> 5 tanks
        val calc1Acre = AgronomyEngine.calculateKnapsack(whitefly, fieldAcres = 1.0f, tankCapacityLiters = 20)
        assertEquals(100.0f, calc1Acre.totalWaterVolumeLiters, 0.01f)
        assertEquals(5, calc1Acre.totalTanksNeeded)
        assertEquals("100 ml per 20L tank", calc1Acre.dosePerTank)

        // 2.5 Acres, 20L tank: 250L total water -> ceil(250 / 20) = 13 tanks
        val calc25Acres = AgronomyEngine.calculateKnapsack(whitefly, fieldAcres = 2.5f, tankCapacityLiters = 20)
        assertEquals(250.0f, calc25Acres.totalWaterVolumeLiters, 0.01f)
        assertEquals(13, calc25Acres.totalTanksNeeded)

        // 0.5 Acres, 20L tank: 50L total water -> ceil(50 / 20) = 3 tanks
        val calcHalfAcre = AgronomyEngine.calculateKnapsack(whitefly, fieldAcres = 0.5f, tankCapacityLiters = 20)
        assertEquals(50.0f, calcHalfAcre.totalWaterVolumeLiters, 0.01f)
        assertEquals(3, calcHalfAcre.totalTanksNeeded)
    }

    @Test
    fun testKnapsackCalculationsForDifferentTankCapacities() {
        val jassid = PestCatalog.getTaxon(1) // Base 12g per 20L

        // 16L Tank: 100L total -> ceil(100 / 16) = 7 tanks
        val calc16L = AgronomyEngine.calculateKnapsack(jassid, fieldAcres = 1.0f, tankCapacityLiters = 16)
        assertEquals(7, calc16L.totalTanksNeeded)
        val expectedDose16L = (12 * (16 / 20.0)).toInt() // 9 g
        assertEquals("$expectedDose16L g per 16L tank", calc16L.dosePerTank)

        // 25L Tank: 100L total -> ceil(100 / 25) = 4 tanks
        val calc25L = AgronomyEngine.calculateKnapsack(jassid, fieldAcres = 1.0f, tankCapacityLiters = 25)
        assertEquals(4, calc25L.totalTanksNeeded)
        val expectedDose25L = (12 * (25 / 20.0)).toInt() // 15 g
        assertEquals("$expectedDose25L g per 25L tank", calc25L.dosePerTank)
    }

    @Test
    fun testAdvisoryVoicePromptIntegrity() {
        val armyworm = PestCatalog.getTaxon(10)
        val advisory = AgronomyEngine.evaluateAdvisory(armyworm, pestCount = 6)

        assertTrue("Full voice prompt must mention common English name", advisory.voicePromptFull.contains(armyworm.commonEnglish))
        assertTrue("Full voice prompt must mention scientific name", advisory.voicePromptFull.contains(armyworm.scientificName))
        assertTrue("Full voice prompt must mention protective gear", advisory.voicePromptFull.contains("protective gloves and mask"))
        assertTrue("Short voice prompt must be concise", advisory.voicePromptShort.length < advisory.voicePromptFull.length)
    }
}
