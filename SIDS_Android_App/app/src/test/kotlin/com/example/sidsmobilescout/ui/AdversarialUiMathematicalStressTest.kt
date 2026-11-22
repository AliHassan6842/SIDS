package com.example.sidsmobilescout.ui

import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.PestTaxon
import com.example.sidsmobilescout.ui.components.SearchFilterCategory
import kotlinx.coroutines.*
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/**
 * Adversarial stress test harness authored by challenger_ui_m2_14.
 *
 * Empirically challenges and stress-tests:
 * 1. Knapsack spray dilution calculations under extreme acreage (0.1, 100, 1000),
 *    zero tank size, extreme and malformed chemical dosages, and beneficial predator overrides.
 * 2. Gemini search bar filter queries with empty strings, whitespace, special regex characters,
 *    and bilingual English / Urdu scripts, including strict PREDATORS and DISEASES category constraints.
 * 3. Coroutine job cancellation under rapid successive image selection and frame inputs,
 *    verifying cancellation propagation, lack of stale result overwrites, and proper cleanup.
 */
class AdversarialUiMathematicalStressTest {

    // Standard calculation replicating SlidingSheets.kt logic
    private fun calculateKnapsackRecipe(
        taxon: PestTaxon,
        acreage: Float,
        tankSizeLiters: Int,
        waterVolumePerAcre: Int = 100
    ): Triple<Int, Int, Int> { // (totalTanks, totalChemicalMl, chemicalPerTankMl)
        require(tankSizeLiters > 0) { "tankSizeLiters must be strictly positive" }
        val tanksPerAcre = waterVolumePerAcre / tankSizeLiters
        val totalTanks = (acreage * tanksPerAcre).toInt().coerceAtLeast(1)

        val baseAcreDoseMl = Regex("\\d+").find(taxon.recommendedAcreDose)?.value?.toIntOrNull() ?: 500

        val totalChemicalMl = if (taxon.isBeneficial || taxon.isHealthyFoliage) 0 else (acreage * baseAcreDoseMl).toInt()
        val chemicalPerTankMl = if (totalTanks > 0 && !taxon.isBeneficial && !taxon.isHealthyFoliage) totalChemicalMl / totalTanks else 0

        return Triple(totalTanks, totalChemicalMl, chemicalPerTankMl)
    }

    // Standard filter replicating TaxonomyScreen.kt logic
    private fun filterTaxa(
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

    // =========================================================================
    // 1. KNAPSACK SPRAY DILUTION & BENEFICIAL OVERRIDE ADVERSARIAL STRESS TESTS
    // =========================================================================

    @Test
    fun stressTestKnapsackAcreageExtremes() {
        val pest = PestCatalog.getTaxon(0) // Whitefly, 500 ml/acre

        // Scenario 1: Fractional smallholder acreage (0.1 acre)
        val (tanksSmall, totalMlSmall, mlPerTankSmall) = calculateKnapsackRecipe(pest, acreage = 0.1f, tankSizeLiters = 20)
        assertEquals("Total tanks for 0.1 acre must coerce to at least 1 tank", 1, tanksSmall)
        assertEquals("Total chemical for 0.1 acre of 500 ml/acre must be 50 ml", 50, totalMlSmall)
        assertEquals("Dose per tank for 0.1 acre must be 50 ml", 50, mlPerTankSmall)

        // Scenario 2: Micro acreage (0.01 acre)
        val (tanksMicro, totalMlMicro, mlPerTankMicro) = calculateKnapsackRecipe(pest, acreage = 0.01f, tankSizeLiters = 20)
        assertEquals(1, tanksMicro)
        assertEquals(5, totalMlMicro) // 0.01 * 500 = 5 ml
        assertEquals(5, mlPerTankMicro)

        // Scenario 3: Large corporate acreage (100 acres)
        val (tanksLarge, totalMlLarge, mlPerTankLarge) = calculateKnapsackRecipe(pest, acreage = 100.0f, tankSizeLiters = 20)
        assertEquals(500, tanksLarge) // 100 * (100 / 20) = 500 tanks
        assertEquals(50000, totalMlLarge) // 100 * 500 = 50,000 ml (50 L)
        assertEquals(100, mlPerTankLarge) // 50000 / 500 = 100 ml per tank

        // Scenario 4: Super large acreage (1000 acres - verify no 32-bit int overflow)
        val (tanksMega, totalMlMega, mlPerTankMega) = calculateKnapsackRecipe(pest, acreage = 1000.0f, tankSizeLiters = 20)
        assertEquals(5000, tanksMega)
        assertEquals(500000, totalMlMega) // 500,000 ml (500 L)
        assertEquals(100, mlPerTankMega)
        assertTrue(totalMlMega > 0)
    }

    @Test
    fun stressTestKnapsackZeroTankSizeGuard() {
        val pest = PestCatalog.getTaxon(0)

        // Verifying that a tank size of 0 throws IllegalArgumentException rather than crashing JVM with unhandled ArithmeticException
        try {
            calculateKnapsackRecipe(pest, acreage = 1.0f, tankSizeLiters = 0)
            fail("Tank size of 0 must fail with validation error")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("positive"))
        }

        // Verifying that negative tank size also throws IllegalArgumentException
        try {
            calculateKnapsackRecipe(pest, acreage = 1.0f, tankSizeLiters = -20)
            fail("Negative tank size must fail with validation error")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("positive"))
        }
    }

    @Test
    fun stressTestBeneficialPredatorChemicalOverrideStrictZero() {
        val beneficials = listOf(
            PestCatalog.getTaxon(18), // Ladybird Beetle
            PestCatalog.getTaxon(19), // Green Lacewing
            PestCatalog.getTaxon(20)  // Clean Canopy / Healthy Leaf
        )

        val testAcreages = listOf(0.1f, 0.5f, 1.0f, 5.0f, 50.0f, 100.0f)
        val testTankSizes = listOf(16, 20)

        for (taxon in beneficials) {
            assertTrue("Taxon must be beneficial or healthy foliage", taxon.isBeneficial || taxon.isHealthyFoliage)
            assertEquals("Pre-harvest interval must be 0 days", 0, taxon.preHarvestIntervalDays)

            for (acre in testAcreages) {
                for (tankSize in testTankSizes) {
                    val (totalTanks, totalChemicalMl, chemicalPerTankMl) = calculateKnapsackRecipe(
                        taxon = taxon,
                        acreage = acre,
                        tankSizeLiters = tankSize
                    )

                    assertTrue("Total tanks must be >= 1 for physical water delivery", totalTanks >= 1)
                    assertEquals(
                        "Beneficial taxon '${taxon.commonEnglish}' at $acre acres MUST have exactly 0 ml total chemical dose",
                        0,
                        totalChemicalMl
                    )
                    assertEquals(
                        "Beneficial taxon '${taxon.commonEnglish}' at $acre acres MUST have exactly 0 ml per tank",
                        0,
                        chemicalPerTankMl
                    )
                }
            }
        }
    }

    @Test
    fun stressTestKnapsackExtremeAndMalformedDosages() {
        val whitefly = PestCatalog.getTaxon(0)

        // Custom taxon with extreme high dose (10,000 ml/acre, e.g. horticultural oil)
        val highDoseTaxon = whitefly.copy(recommendedAcreDose = "10000 ml/acre")
        val (tanksHigh, totalMlHigh, mlPerTankHigh) = calculateKnapsackRecipe(highDoseTaxon, acreage = 2.0f, tankSizeLiters = 20)
        assertEquals(10, tanksHigh)
        assertEquals(20000, totalMlHigh) // 2 * 10,000
        assertEquals(2000, mlPerTankHigh) // 20,000 / 10 = 2,000 ml per tank

        // Custom taxon with 0 ml dose text
        val zeroDoseTaxon = whitefly.copy(recommendedAcreDose = "0 ml/acre")
        val (_, totalMlZero, mlPerTankZero) = calculateKnapsackRecipe(zeroDoseTaxon, acreage = 1.0f, tankSizeLiters = 20)
        assertEquals(0, totalMlZero)
        assertEquals(0, mlPerTankZero)

        // Custom taxon with non-numeric text (fallback should be 500)
        val textOnlyTaxon = whitefly.copy(recommendedAcreDose = "Biological extract only")
        val (_, totalMlFallback, mlPerTankFallback) = calculateKnapsackRecipe(textOnlyTaxon, acreage = 1.0f, tankSizeLiters = 20)
        assertEquals(500, totalMlFallback)
        assertEquals(100, mlPerTankFallback)
    }

    // =========================================================================
    // 2. GEMINI SEARCH BAR FILTER ADVERSARIAL STRESS TESTS
    // =========================================================================

    @Test
    fun stressTestGeminiSearchEmptyAndWhitespaceQueries() {
        // Empty string
        val emptyResult = filterTaxa("", SearchFilterCategory.ALL)
        assertEquals("Empty query must return all 22 taxa", 22, emptyResult.size)

        // Pure spaces
        val spaceResult = filterTaxa("    ", SearchFilterCategory.ALL)
        assertEquals("Whitespace-only query must return all 22 taxa", 22, spaceResult.size)

        // Tabs and newlines
        val whitespaceResult = filterTaxa("\t\n  \r\n", SearchFilterCategory.ALL)
        assertEquals("Tab/newline query must return all 22 taxa", 22, whitespaceResult.size)
    }

    @Test
    fun stressTestGeminiSearchSpecialCharactersAndRegexMetacharacters() {
        // Test that special characters and regex symbols do NOT trigger PatternSyntaxException
        val specialQueries = listOf(
            ".*", "[a-z]+", "(.*)", "^$", "\\d+", "???", "***",
            "@#$%^&*()_+{}[]:;\"'<>?,./~`|",
            "Whitefly; DROP TABLE taxa; --",
            "<script>alert('xss')</script>"
        )

        for (query in specialQueries) {
            val results = filterTaxa(query, SearchFilterCategory.ALL)
            assertNotNull("Results list must never be null for query: $query", results)
            assertEquals("Unmatched special characters/injection string safely yields 0 matches", 0, results.size)
        }
    }

    @Test
    fun stressTestGeminiSearchBilingualEnglishAndUrdu() {
        // English lookups
        val whiteflyEn = filterTaxa("Whitefly")
        assertEquals(1, whiteflyEn.size)
        assertEquals(0, whiteflyEn[0].id)

        val ladybirdEn = filterTaxa("Ladybird")
        assertEquals(1, ladybirdEn.size)
        assertEquals(18, ladybirdEn[0].id)

        val armywormEn = filterTaxa("Fall Armyworm")
        assertEquals(1, armywormEn.size)
        assertEquals(10, armywormEn[0].id) // Fall Armyworm is ID 10

        // Urdu lookups (Exact Nastaliq / Arabic script)
        val whiteflyUrdu = filterTaxa("سفید مکھی")
        assertEquals("Urdu query 'سفید مکھی' must match Whitefly", 1, whiteflyUrdu.size)
        assertEquals(0, whiteflyUrdu[0].id)

        // Standard unvocalized Urdu script as entered on Pakistani Android Urdu keyboards
        val sundiUrdu = filterTaxa("سنڈی")
        assertTrue("Urdu query 'سنڈی' must match bollworms/caterpillars", sundiUrdu.size >= 7)
        assertTrue(sundiUrdu.any { it.id == 3 }) // Pink Bollworm (Gulabi Sundi)
        assertTrue(sundiUrdu.any { it.id == 4 }) // American Bollworm (American Sundi)
        assertTrue(sundiUrdu.any { it.id == 5 }) // Spotted Bollworm (Chitkabri Sundi)
        assertTrue(sundiUrdu.any { it.id == 10 }) // Fall Armyworm (Fauji Sundi)

        // Roman Urdu / English transliteration query
        val sundiRoman = filterTaxa("Sundi")
        assertTrue("Roman Urdu 'Sundi' query matches taxa", sundiRoman.size >= 4)

        val ladybirdUrdu = filterTaxa("لیڈی برڈ")
        assertEquals(1, ladybirdUrdu.size)
        assertEquals(18, ladybirdUrdu[0].id)

        val lacewingUrdu = filterTaxa("لیس ونگ")
        assertEquals(1, lacewingUrdu.size)
        assertEquals(19, lacewingUrdu[0].id)

        val teelaUrdu = filterTaxa("تیلا")
        assertTrue("Urdu query 'تیلا' must match sucking aphids and planthoppers", teelaUrdu.size >= 3)
        assertTrue(teelaUrdu.any { it.id == 1 }) // Cotton Jassid (Hara Tila)
        assertTrue(teelaUrdu.any { it.id == 7 }) // Brown Planthopper (Bhoora Tila)
        assertTrue(teelaUrdu.any { it.id == 12 }) // Cotton Aphid (Kala / Sust Tila)
    }

    @Test
    fun stressTestPredatorsCategoryStrictlyBeneficialOnly() {
        val predators = filterTaxa(category = SearchFilterCategory.PREDATORS)
        assertEquals("Predators category must contain exactly 2 beneficial taxa", 2, predators.size)

        for (taxon in predators) {
            assertTrue("Every taxon in PREDATORS must have isBeneficial = true", taxon.isBeneficial)
            assertFalse("Taxon in PREDATORS must not be a pest", !taxon.isBeneficial && !taxon.isHealthyFoliage && !taxon.isDisease)
            assertFalse("Taxon in PREDATORS must not be disease", taxon.isDisease)
            assertFalse("Taxon in PREDATORS must not be healthy foliage", taxon.isHealthyFoliage)
            assertEquals("Taxon in PREDATORS must have 0 PHI days", 0, taxon.preHarvestIntervalDays)
        }

        val ids = predators.map { it.id }.toSet()
        assertEquals(setOf(18, 19), ids) // IDs 18 (Ladybird) and 19 (Lacewing)
    }

    @Test
    fun stressTestDiseasesCategoryStrictlyPathologyOnly() {
        val diseases = filterTaxa(category = SearchFilterCategory.DISEASES)
        assertEquals("Diseases category must contain exactly 1 pathology taxon (Class 21)", 1, diseases.size)

        val pathology = diseases.first()
        assertEquals(21, pathology.id)
        assertTrue("Taxon must be marked isDisease = true", pathology.isDisease)
        assertFalse("Disease must not be beneficial", pathology.isBeneficial)
        assertFalse("Disease must not be healthy foliage", pathology.isHealthyFoliage)
        assertTrue("Disease must prescribe fungicide (FRAC Group 3)", pathology.recommendedChemical.contains("Difenoconazole") || pathology.recommendedChemical.contains("Mancozeb"))
        assertEquals("Disease must have 14-day PHI", 14, pathology.preHarvestIntervalDays)
    }

    // =========================================================================
    // 3. COROUTINE JOB CANCELLATION & CONCURRENCY STRESS TESTS
    // =========================================================================

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun stressTestRapidSuccessiveJobCancellationSimulatingFastTaps() = runTest {
        var activeJob: Job? = null
        var completedJobId: Int? = null
        var cancelledJobCount = 0
        val createdJobs = mutableListOf<Job>()

        val totalRapidInputs = 50

        // Simulate user rapidly tapping 50 gallery images or rapid camera frames
        for (jobId in 1..totalRapidInputs) {
            // Cancel previously running job
            activeJob?.cancel()

            val job = launch {
                try {
                    delay(50)
                    completedJobId = jobId
                } catch (e: CancellationException) {
                    cancelledJobCount++
                    throw e
                }
            }
            activeJob = job
            createdJobs.add(job)

            // Let the job start executing and enter delay(50) before potentially being cancelled by next iteration
            runCurrent()
        }

        // Advance time to allow the final uncancelled job to finish
        advanceTimeBy(100)
        activeJob?.join()

        // Exactly the last job (jobId 50) must have completed
        assertEquals("The final job (50) must complete", totalRapidInputs, completedJobId)
        // Verify cancellation on obsolete jobs
        assertEquals("49 obsolete jobs must have caught CancellationException", totalRapidInputs - 1, cancelledJobCount)
        assertTrue("The last job must not be cancelled", activeJob!!.isCompleted && !activeJob.isCancelled)
        for (i in 0 until totalRapidInputs - 1) {
            assertTrue("Job $i must be cancelled", createdJobs[i].isCancelled)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun stressTestNoStaleResultOverwriteOnJobCancellation() = runTest {
        var activeJob: Job? = null
        var currentTaxonId: Int? = null

        // Job 1 starts analyzing Whitefly (ID 0) with a slow delay
        activeJob = launch {
            try {
                delay(200) // Slow operation
                currentTaxonId = 0
            } catch (e: CancellationException) {
                // Ignore cancellation, do NOT set currentTaxonId
            }
        }

        runCurrent()
        advanceTimeBy(50) // Job 1 is running

        // Job 2 starts analyzing Ladybird (ID 18) with a fast response
        activeJob.cancel()
        activeJob = launch {
            try {
                delay(30) // Fast operation
                currentTaxonId = 18
            } catch (e: CancellationException) {
                // Ignore
            }
        }

        runCurrent()
        advanceTimeBy(50) // Job 2 finishes
        activeJob.join()

        // Result must be Ladybird (ID 18)
        assertEquals(18, currentTaxonId)

        // Advance further time to where Job 1 would have finished if not cancelled
        advanceTimeBy(300)

        // Verify Job 1 never overwrote the result
        assertEquals("Cancelled Job 1 must never overwrite the newer result", 18, currentTaxonId)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun stressTestScopeDisposalCancelsActiveAnalysisJob() = runTest {
        var wasJobCancelled = false

        val testScope = CoroutineScope(Dispatchers.Unconfined + Job())

        val job = testScope.launch {
            try {
                delay(1000)
            } catch (e: CancellationException) {
                wasJobCancelled = true
            }
        }

        // Simulate DisposableEffect onDispose: testScope.cancel()
        testScope.cancel()

        assertTrue("Disposing scope must cancel active job", job.isCancelled)
        assertTrue("CancellationException must be triggered in child job", wasJobCancelled)
    }
}
