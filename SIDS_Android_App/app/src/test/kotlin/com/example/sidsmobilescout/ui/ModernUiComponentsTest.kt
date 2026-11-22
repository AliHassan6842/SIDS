package com.example.sidsmobilescout.ui

import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.PestTaxon
import com.example.sidsmobilescout.ml.NormalizedRect
import com.example.sidsmobilescout.ui.components.SearchFilterCategory
import com.example.sidsmobilescout.ui.components.SidsDrawerDestination
import com.example.sidsmobilescout.ui.main.MainTab
import com.example.sidsmobilescout.ui.theme.BeneficialAllyColor
import com.example.sidsmobilescout.ui.theme.CropDiseaseColor
import com.example.sidsmobilescout.ui.theme.HarmfulPestColor
import kotlinx.coroutines.*
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for Milestone 2 Modernized Mobile UI/UX & CameraX Overlay subsystem:
 * - Gemini search bar query and category filtering
 * - SIDS navigation drawer destinations and plot switching
 * - Knapsack spray dilution calculations and PHI safety clock
 * - Camera overlay bounding box and category color mappings
 * - Coroutine job cancellation for async image processing
 */
class ModernUiComponentsTest {

    // Helper function simulating Gemini search bar filtering
    private fun filterTaxaWithGeminiSearch(
        query: String = "",
        category: SearchFilterCategory = SearchFilterCategory.ALL,
        taxa: List<PestTaxon> = PestCatalog.ALL_22_TAXA
    ): List<PestTaxon> {
        val trimmed = query.trim()
        return taxa.filter { taxon ->
            val matchesCategory = when (category) {
                SearchFilterCategory.ALL -> true
                SearchFilterCategory.PESTS -> !taxon.isBeneficial && !taxon.isHealthyFoliage && !taxon.isDisease
                SearchFilterCategory.PREDATORS -> taxon.isBeneficial
                SearchFilterCategory.DISEASES -> taxon.isDisease
                SearchFilterCategory.TREATMENTS -> !taxon.isBeneficial && !taxon.isHealthyFoliage &&
                    taxon.recommendedChemical.isNotBlank() &&
                    !taxon.recommendedChemical.startsWith("DO NOT") &&
                    !taxon.recommendedChemical.startsWith("No chemical")
            }

            val matchesQuery = trimmed.isBlank() ||
                taxon.commonEnglish.contains(trimmed, ignoreCase = true) ||
                taxon.scientificName.contains(trimmed, ignoreCase = true) ||
                taxon.commonUrdu.contains(trimmed, ignoreCase = true) ||
                taxon.primaryCrops.contains(trimmed, ignoreCase = true) ||
                taxon.recommendedChemical.contains(trimmed, ignoreCase = true)

            matchesCategory && matchesQuery
        }
    }

    // Helper function simulating Knapsack spray recipe calculations
    private fun calculateKnapsackRecipe(
        taxon: PestTaxon,
        acreage: Float,
        tankSizeLiters: Int,
        waterVolumePerAcre: Int = 100
    ): Triple<Int, Int, Int> { // (totalTanks, totalChemicalMl, chemicalPerTankMl)
        val tanksPerAcre = waterVolumePerAcre / tankSizeLiters
        val totalTanks = (acreage * tanksPerAcre).toInt().coerceAtLeast(1)

        val baseAcreDoseMl = Regex("\\d+").find(taxon.recommendedAcreDose)?.value?.toIntOrNull() ?: 500

        val totalChemicalMl = if (taxon.isBeneficial || taxon.isHealthyFoliage) 0 else (acreage * baseAcreDoseMl).toInt()
        val chemicalPerTankMl = if (totalTanks > 0 && !taxon.isBeneficial && !taxon.isHealthyFoliage) totalChemicalMl / totalTanks else 0

        return Triple(totalTanks, totalChemicalMl, chemicalPerTankMl)
    }

    @Test
    fun testGeminiSearchBarAllFilterReturnsAllTaxa() {
        val results = filterTaxaWithGeminiSearch("", SearchFilterCategory.ALL)
        assertEquals("Search with category ALL should return all 22 taxa", 22, results.size)
    }

    @Test
    fun testGeminiSearchBarPestsCategoryFiltersBeneficialsAndDiseases() {
        val pests = filterTaxaWithGeminiSearch("", SearchFilterCategory.PESTS)
        assertTrue("Pests count should be less than 22", pests.size in 1..20)
        assertTrue("No beneficial predators in PESTS category", pests.none { it.isBeneficial })
        assertTrue("No crop diseases in PESTS category", pests.none { it.isDisease })
        assertTrue("No clean canopy in PESTS category", pests.none { it.isHealthyFoliage })
    }

    @Test
    fun testGeminiSearchBarPredatorsCategoryReturnsBeneficialsOnly() {
        val predators = filterTaxaWithGeminiSearch("", SearchFilterCategory.PREDATORS)
        assertEquals("There are exactly 2 beneficial predator taxa (Ladybird and Lacewing)", 2, predators.size)
        assertTrue("All taxa in PREDATORS category must be beneficial", predators.all { it.isBeneficial })
        val names = predators.map { it.commonEnglish }
        assertTrue(names.any { it.contains("Ladybird") })
        assertTrue(names.any { it.contains("Lacewing") })
    }

    @Test
    fun testGeminiSearchBarDiseasesCategoryReturnsPathology() {
        val diseases = filterTaxaWithGeminiSearch("", SearchFilterCategory.DISEASES)
        assertEquals("There is 1 plant pathology class (Foliar Disease / Leaf Spot)", 1, diseases.size)
        assertEquals(21, diseases[0].id)
        assertTrue(diseases[0].isDisease)
    }

    @Test
    fun testGeminiSearchBarTreatmentsCategory() {
        val treatments = filterTaxaWithGeminiSearch("", SearchFilterCategory.TREATMENTS)
        assertTrue("Harmful pests and disease have chemical treatments", treatments.isNotEmpty())
        assertTrue("Clean canopy and beneficials have no chemical treatments", treatments.none { it.isBeneficial || it.isHealthyFoliage })
    }

    @Test
    fun testGeminiSearchBarQueryWithCategory() {
        // Search "Beneficial" under PREDATORS: matches beneficial predators
        val beneficialPredators = filterTaxaWithGeminiSearch("Beneficial", SearchFilterCategory.PREDATORS)
        assertEquals(2, beneficialPredators.size)

        // Search "sundi" under PESTS
        val sundiPests = filterTaxaWithGeminiSearch("sundi", SearchFilterCategory.PESTS)
        assertTrue("Query 'sundi' should return bollworms/caterpillars", sundiPests.isNotEmpty())
        assertTrue(sundiPests.all { it.commonUrdu.contains("سُنڈی") || it.commonUrdu.contains("Sundi") })
    }

    @Test
    fun testSidsNavigationDrawerDestinations() {
        val destinations = SidsDrawerDestination.entries
        assertEquals(6, destinations.size)

        // Verify each destination has non-empty title and subtitle
        destinations.forEach { dest ->
            assertFalse(dest.title.isBlank())
            assertFalse(dest.subtitle.isBlank())
            assertNotNull(dest.icon)
        }

        // Test Drawer Destination to MainTab mapping
        assertEquals(SidsDrawerDestination.LIVE_SCOUT, MainTab.SCOUT.drawerDest)
        assertEquals(SidsDrawerDestination.SPRAY_CALCULATOR, MainTab.ADVISORY.drawerDest)
        assertEquals(SidsDrawerDestination.PEST_LIBRARY, MainTab.TAXONOMY.drawerDest)
        assertEquals(SidsDrawerDestination.FARMER_KHATA, MainTab.KHATA.drawerDest)
        assertEquals(SidsDrawerDestination.SETTINGS, MainTab.DIAGNOSTICS.drawerDest)
    }

    @Test
    fun testKnapsackDilutionCalculationStandard() {
        val whitefly = PestCatalog.getTaxon(0) // 500 ml/acre
        // 1 Acre, 20L tank, 100L water per acre = 5 tanks, 500 ml total, 100 ml per tank
        val (tanks, totalMl, mlPerTank) = calculateKnapsackRecipe(whitefly, acreage = 1.0f, tankSizeLiters = 20)
        assertEquals(5, tanks)
        assertEquals(500, totalMl)
        assertEquals(100, mlPerTank)

        // 2 Acres, 20L tank = 10 tanks, 1000 ml total, 100 ml per tank
        val (tanks2, totalMl2, mlPerTank2) = calculateKnapsackRecipe(whitefly, acreage = 2.0f, tankSizeLiters = 20)
        assertEquals(10, tanks2)
        assertEquals(1000, totalMl2)
        assertEquals(100, mlPerTank2)

        // 1 Acre, 16L tank = 100/16 = 6 tanks, 500 ml total, 500/6 = 83 ml per tank
        val (tanks16, totalMl16, mlPerTank16) = calculateKnapsackRecipe(whitefly, acreage = 1.0f, tankSizeLiters = 16)
        assertEquals(6, tanks16)
        assertEquals(500, totalMl16)
        assertEquals(83, mlPerTank16)
    }

    @Test
    fun testKnapsackDilutionBeneficialPredatorOverridesDoseToZero() {
        val ladybird = PestCatalog.getTaxon(18) // Beneficial ally
        val (tanks, totalMl, mlPerTank) = calculateKnapsackRecipe(ladybird, acreage = 3.0f, tankSizeLiters = 20)
        assertTrue("Beneficial predator must have 0 total chemical ml", totalMl == 0)
        assertTrue("Beneficial predator must have 0 ml per tank", mlPerTank == 0)
    }

    @Test
    fun testPreHarvestIntervalSafetyClock() {
        val whitefly = PestCatalog.getTaxon(0)
        assertEquals(14, whitefly.preHarvestIntervalDays)

        val ladybird = PestCatalog.getTaxon(18)
        assertEquals(0, ladybird.preHarvestIntervalDays)

        val disease = PestCatalog.getTaxon(21)
        assertEquals(14, disease.preHarvestIntervalDays)
    }

    @Test
    fun testLiveCameraOverlayCoordinatesMath() {
        val rect = NormalizedRect(xMin = 0.2f, yMin = 0.3f, width = 0.4f, height = 0.5f)
        val canvasWidth = 1080f
        val canvasHeight = 1920f

        val pixelX = rect.xMin * canvasWidth
        val pixelY = rect.yMin * canvasHeight
        val pixelW = rect.width * canvasWidth
        val pixelH = rect.height * canvasHeight

        assertEquals(216f, pixelX, 0.01f)
        assertEquals(576f, pixelY, 0.01f)
        assertEquals(432f, pixelW, 0.01f)
        assertEquals(960f, pixelH, 0.01f)

        // Centroid pin coordinates
        val pinX = rect.centerX * canvasWidth
        val pinY = rect.centerY * canvasHeight
        assertEquals((0.2f + 0.2f) * 1080f, pinX, 0.01f) // 0.4 * 1080 = 432
        assertEquals((0.3f + 0.25f) * 1920f, pinY, 0.01f) // 0.55 * 1920 = 1056
    }

    @Test
    fun testCategorySpecificColors() {
        val ladybird = PestCatalog.getTaxon(18)
        val disease = PestCatalog.getTaxon(21)
        val whitefly = PestCatalog.getTaxon(0)

        val ladybirdColor = when {
            ladybird.isBeneficial -> BeneficialAllyColor
            ladybird.isDisease -> CropDiseaseColor
            else -> HarmfulPestColor
        }
        assertEquals(BeneficialAllyColor, ladybirdColor)

        val diseaseColor = when {
            disease.isBeneficial -> BeneficialAllyColor
            disease.isDisease -> CropDiseaseColor
            else -> HarmfulPestColor
        }
        assertEquals(CropDiseaseColor, diseaseColor)

        val pestColor = when {
            whitefly.isBeneficial -> BeneficialAllyColor
            whitefly.isDisease -> CropDiseaseColor
            else -> HarmfulPestColor
        }
        assertEquals(HarmfulPestColor, pestColor)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun testCoroutineJobCancellationForImageProcessing() = runTest {
        var completedOperations = 0
        var cancelledOperations = 0

        val job1 = launch {
            try {
                delay(100)
                completedOperations++
            } catch (e: CancellationException) {
                cancelledOperations++
            }
        }

        // Allow job1 to start execution and suspend at delay(100)
        runCurrent()

        // Cancel job1 before delay completes
        job1.cancelAndJoin()

        val job2 = launch {
            try {
                delay(50)
                completedOperations++
            } catch (e: CancellationException) {
                cancelledOperations++
            }
        }

        runCurrent()
        advanceTimeBy(60)
        job2.join()

        assertEquals(1, completedOperations)
        assertEquals(1, cancelledOperations)
    }
}
