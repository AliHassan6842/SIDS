package com.example.sidsmobilescout.khata

import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.khata.*
import com.example.sidsmobilescout.ui.khata.FarmerKhataViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.random.Random

/**
 * Adversarial Empirical Stress Test Harness for Milestone 3: Automated Farmer Khata (CRM & Ledger) System.
 *
 * Stress Scenarios Covered:
 * 1. High-Concurrency Ingestion: 60 concurrent coroutines inserting observations, treatments, and manual ledger entries.
 *    Asserts zero data corruption, zero lost updates, and deterministic count matching.
 * 2. Cascade Integrity Invariance: N treatments with randomized PKR costs ($100 to $50,000).
 *    Asserts exactly N cascaded PESTICIDE EXPENSE entries with matching sums down to 0.001 cent precision.
 * 3. Financial Net Balance Arithmetic: 120+ mixed income and expense transactions.
 *    Asserts total income, total expenses, net profit/loss, and CSV financial summary exactness with zero sign/rounding errors.
 * 4. Pre-Harvest Interval (PHI) Boundary Conditions: Timestamps at safeHarvestDate - 1ms, safeHarvestDate, and safeHarvestDate + 1ms.
 *    Asserts safe harvest days countdown rounding and active treatment query boundary transitions.
 * 5. Rapid Plot Switching & Reactive Filtering: Rapid selection switching between plots.
 *    Asserts reactive flow updates without stale emission leaks or cross-plot data bleeding.
 */
class AdversarialKhataConcurrencyStressTest {

    companion object {
        const val MILLIS_PER_DAY = 86_400_000L
    }

    private lateinit var database: SidsDatabase
    private lateinit var repository: KhataRepository

    @Before
    fun setup() {
        database = SidsDatabase.createInMemory()
        repository = KhataRepository.forTest(database)
    }

    /**
     * STRESS SCENARIO 1: High-Concurrency Ingestion
     * Launches 60 concurrent coroutines on Dispatchers.Default inserting:
     * - 20 scouting observations
     * - 20 treatments (which trigger 20 automated ledger expense cascades)
     * - 20 direct manual ledger entries
     *
     * Total expected:
     * - 20 scouting logs
     * - 20 treatments
     * - 40 ledger entries (20 cascaded + 20 manual)
     *
     * Invariants asserted:
     * - Zero lost updates (exact count matching)
     * - Zero ID collision or missing IDs
     * - Zero data corruption in fields
     */
    @Test
    fun testStressScenario1_HighConcurrencyIngestion() = runTest {
        val plots = repository.getAllPlots().first()
        assertTrue("Must have at least 3 plots", plots.size >= 3)

        val insertedObsIds = ConcurrentLinkedQueue<String>()
        val insertedTrtIds = ConcurrentLinkedQueue<String>()
        val insertedLedgerIds = ConcurrentLinkedQueue<String>()

        val numConcurrentTasks = 20

        withContext(Dispatchers.Default) {
            coroutineScope {
                val jobs = mutableListOf<Job>()

                // Group 1: 20 concurrent observation insertions
                repeat(numConcurrentTasks) { i ->
                    jobs += launch {
                        val plot = plots[i % plots.size]
                        val taxonId = i % 22
                        val req = SaveObservationRequest(
                            plotId = plot.id,
                            primaryTaxonId = taxonId,
                            count = i + 1,
                            isEtlBreached = (i % 2 == 0),
                            prescribedAction = "High-concurrency treatment protocol $i",
                            scoutMode = if (i % 2 == 0) "LIVE_CAM" else "PHOTO",
                            notes = "Stress test concurrent observation batch #$i"
                        )
                        val logId = repository.saveObservation(req)
                        insertedObsIds.add(logId)
                    }
                }

                // Group 2: 20 concurrent treatment insertions (triggering ledger cascades)
                repeat(numConcurrentTasks) { i ->
                    jobs += launch {
                        val plot = plots[i % plots.size]
                        val trtId = "TRT-STRESS-1-$i-${UUID.randomUUID()}"
                        val trt = TreatmentLogEntity(
                            id = trtId,
                            plotId = plot.id,
                            timestamp = 1700000000000L + (i * 1000L),
                            targetTaxonId = i % 22,
                            chemicalName = "Insecticide-Formula-$i",
                            iracMoa = "Group-${(i % 10) + 1}",
                            acreDose = "${(i + 1) * 100} ml/acre",
                            tankCount = (i % 4) + 1,
                            phiDays = 7 + (i % 14),
                            costPkr = 1250.0 + (i * 175.50),
                            notes = "Stress test treatment #$i"
                        )
                        repository.saveTreatment(trt)
                        insertedTrtIds.add(trtId)
                    }
                }

                // Group 3: 20 concurrent direct ledger entries
                repeat(numConcurrentTasks) { i ->
                    jobs += launch {
                        val plot = plots[i % plots.size]
                        val ledgerId = "LEDGER-STRESS-1-$i-${UUID.randomUUID()}"
                        val entry = FarmLedgerEntity(
                            id = ledgerId,
                            plotId = plot.id,
                            timestamp = 1700000000000L + (i * 1000L),
                            entryType = if (i % 3 == 0) "INCOME" else "EXPENSE",
                            category = if (i % 3 == 0) "HARVEST" else "FERTILIZER",
                            amountPkr = 750.25 + (i * 85.0),
                            partyName = "Dealer #$i",
                            notes = "Stress test manual ledger #$i"
                        )
                        repository.addLedgerEntry(entry)
                        insertedLedgerIds.add(ledgerId)
                    }
                }

                jobs.joinAll()
            }
        }

        // 1. Verify Scouting Logs count and IDs
        val savedLogs = repository.getAllScoutingLogs().first()
        assertEquals("Scouting logs count must deterministically match inserted count", numConcurrentTasks, savedLogs.size)
        val savedLogIds = savedLogs.map { it.id }.toSet()
        assertEquals("All inserted observation IDs must be present in database", insertedObsIds.toSet(), savedLogIds)

        // Verify no corruption in scouting logs
        for (log in savedLogs) {
            assertTrue("Log ID must not be blank", log.id.isNotBlank())
            assertTrue("Plot ID must not be blank", log.plotId.isNotBlank())
            assertTrue("Primary taxon ID must be 0..21", log.primaryTaxonId in 0..21)
            assertTrue("Prescribed action must be populated", log.prescribedAction.isNotBlank())
        }

        // 2. Verify Treatments count and IDs
        val savedTreatments = repository.getAllTreatments().first()
        assertEquals("Treatments count must deterministically match inserted count", numConcurrentTasks, savedTreatments.size)
        val savedTrtIds = savedTreatments.map { it.id }.toSet()
        assertEquals("All inserted treatment IDs must be present in database", insertedTrtIds.toSet(), savedTrtIds)

        // 3. Verify Ledger count (Manual entries + Cascaded treatment entries)
        val savedLedger = repository.getAllLedgerEntries().first()
        val expectedTotalLedger = numConcurrentTasks + numConcurrentTasks // 20 manual + 20 cascaded
        assertEquals("Ledger must contain manual entries plus cascaded treatment expenses", expectedTotalLedger, savedLedger.size)

        // Verify all manual ledger IDs exist
        val savedLedgerIds = savedLedger.map { it.id }.toSet()
        assertTrue("All manual ledger IDs must be present", savedLedgerIds.containsAll(insertedLedgerIds))

        // Verify cascaded entries count and attributes
        val cascadedEntries = savedLedger.filter { it.category == "PESTICIDE" && it.entryType == "EXPENSE" }
        assertEquals("Exactly 20 cascaded pesticide expenses must exist", numConcurrentTasks, cascadedEntries.size)
        for (cascade in cascadedEntries) {
            assertTrue("Cascaded notes must contain 'Automated treatment expense'", cascade.notes?.contains("Automated treatment expense") == true)
        }
    }

    /**
     * STRESS SCENARIO 2: Cascade Integrity Invariance
     * Inserts N = 50 treatments with randomized costs ($100 to $50,000 PKR).
     *
     * Invariants asserted:
     * - Exactly N ledger entries of category PESTICIDE and entryType EXPENSE are created.
     * - The exact sum of treatment costs matches the sum of cascaded ledger amounts down to 0.001 PKR.
     * - 1-to-1 deterministic correspondence between treatment details and ledger records.
     */
    @Test
    fun testStressScenario2_CascadeIntegrityInvariance() = runTest {
        val n = 50
        val plots = listOf("PLOT-128JB-COTTON", "PLOT-45RB-WHEAT", "PLOT-10ML-SUGARCANE")
        val random = Random(42)

        val generatedTreatments = mutableListOf<TreatmentLogEntity>()
        var expectedTotalCost = 0.0

        for (i in 1..n) {
            // Generate randomized PKR cost between 100.00 and 50,000.00 with 2 decimal places
            val rawCost = random.nextDouble(100.0, 50000.0)
            val costPkr = Math.round(rawCost * 100.0) / 100.0
            expectedTotalCost += costPkr

            val plotId = plots[i % plots.size]
            val taxonId = i % 22
            val chemical = "Agro-Shield-${i}"

            val trt = TreatmentLogEntity(
                id = "TRT-CASCADE-$i",
                plotId = plotId,
                timestamp = 1700000000000L + (i * 60_000L),
                targetTaxonId = taxonId,
                chemicalName = chemical,
                iracMoa = "Group-${(i % 12) + 1}",
                acreDose = "${(i % 5) + 1}00 ml/acre",
                tankCount = (i % 6) + 1,
                phiDays = 14,
                costPkr = costPkr,
                notes = "Cascade test spray $i"
            )
            generatedTreatments.add(trt)
            repository.saveTreatment(trt)
        }

        // Verify treatments saved
        val savedTreatments = repository.getAllTreatments().first()
        assertEquals(n, savedTreatments.size)

        // Query all ledger entries
        val allLedger = repository.getAllLedgerEntries().first()
        val pesticideExpenses = allLedger.filter { it.category == "PESTICIDE" && it.entryType == "EXPENSE" }

        // Invariance 1: Exactly N ledger entries created
        assertEquals("Must create exactly N cascaded pesticide expense entries", n, pesticideExpenses.size)

        // Invariance 2: Sum matches down to exact cent
        val actualLedgerTotal = pesticideExpenses.sumOf { it.amountPkr }
        assertEquals("Cascaded ledger sum must match treatment costs sum down to the cent", expectedTotalCost, actualLedgerTotal, 0.001)

        // Invariance 3: 1-to-1 correspondence verification
        for (trt in generatedTreatments) {
            val matchingLedger = pesticideExpenses.find {
                it.plotId == trt.plotId &&
                Math.abs(it.amountPkr - trt.costPkr) < 0.001 &&
                it.timestamp == trt.timestamp
            }
            assertNotNull("Each treatment must have a corresponding cascaded ledger debit", matchingLedger)
            assertTrue("Ledger notes must reference chemical name", matchingLedger?.notes?.contains(trt.chemicalName) == true)
            assertTrue("Ledger notes must reference target taxon ID", matchingLedger?.notes?.contains("Taxon ${trt.targetTaxonId}") == true)
        }
    }

    /**
     * STRESS SCENARIO 3: Financial Net Balance Arithmetic
     * Simulates 120 mixed income and expense transactions across all 5 standard categories
     * (PESTICIDE, FERTILIZER, SEED, LABOR, HARVEST).
     *
     * Invariants asserted:
     * - Total plot expenses and total plot income match exact arithmetic sums.
     * - getOverallBalance() produces mathematically exact net profit/loss (Income - Expenses) with zero rounding drift.
     * - Negative net balance (loss) is correctly represented with proper sign.
     * - RFC-4180 CSV export financial summary strings match exact values down to cent formatting.
     */
    @Test
    fun testStressScenario3_FinancialNetBalanceArithmetic() = runTest {
        val plots = listOf("PLOT-128JB-COTTON", "PLOT-45RB-WHEAT", "PLOT-10ML-SUGARCANE")
        val categories = listOf("PESTICIDE", "FERTILIZER", "SEED", "LABOR", "HARVEST")
        val random = Random(1337)

        val totalTxCount = 120
        var expectedOverallIncome = 0.0
        var expectedOverallExpense = 0.0

        val expectedPlotIncome = mutableMapOf<String, Double>()
        val expectedPlotExpense = mutableMapOf<String, Double>()
        plots.forEach {
            expectedPlotIncome[it] = 0.0
            expectedPlotExpense[it] = 0.0
        }

        for (i in 1..totalTxCount) {
            val plotId = plots[i % plots.size]
            val cat = categories[i % categories.size]

            // HARVEST represents crop sale (INCOME); all others represent farm EXPENSES
            val isIncome = (cat == "HARVEST")
            val entryType = if (isIncome) "INCOME" else "EXPENSE"

            // Amount with varied cents (e.g., 1450.75 PKR)
            val cents = random.nextInt(10, 99)
            val wholePkr = random.nextInt(500, 25000)
            val amount = wholePkr + (cents / 100.0)

            if (isIncome) {
                expectedOverallIncome += amount
                expectedPlotIncome[plotId] = expectedPlotIncome.getValue(plotId) + amount
            } else {
                expectedOverallExpense += amount
                expectedPlotExpense[plotId] = expectedPlotExpense.getValue(plotId) + amount
            }

            val entry = FarmLedgerEntity(
                id = "TX-$i",
                plotId = plotId,
                timestamp = 1700000000000L + (i * 3600_000L),
                entryType = entryType,
                category = cat,
                amountPkr = amount,
                partyName = "Dealer/Buyer-$i",
                notes = "Arithmetic stress test tx #$i"
            )
            repository.addLedgerEntry(entry)
        }

        val expectedOverallNet = expectedOverallIncome - expectedOverallExpense

        // 1. Verify per-plot income and expenses
        for (plotId in plots) {
            val exp = repository.getTotalExpenses(plotId).first() ?: 0.0
            val inc = repository.getTotalIncome(plotId).first() ?: 0.0
            assertEquals("Plot $plotId total expense must match exact sum", expectedPlotExpense.getValue(plotId), exp, 0.001)
            assertEquals("Plot $plotId total income must match exact sum", expectedPlotIncome.getValue(plotId), inc, 0.001)
        }

        // 2. Verify overall balance arithmetic
        val actualOverallNet = repository.getOverallBalance().first()
        assertEquals("Overall balance must equal (Total Income - Total Expenses) down to 0.001 PKR", expectedOverallNet, actualOverallNet, 0.001)

        // 3. Verify RFC-4180 CSV export financial summary exactness
        val csv = repository.exportKhataCsv()
        val expectedIncStr = "Total Income," + String.format(Locale.US, "%.2f", expectedOverallIncome)
        val expectedExpStr = "Total Expenses," + String.format(Locale.US, "%.2f", expectedOverallExpense)
        val expectedNetStr = "Net Profit / Loss," + String.format(Locale.US, "%.2f", expectedOverallNet)

        assertTrue("CSV must contain exact formatted Total Income line: $expectedIncStr", csv.contains(expectedIncStr))
        assertTrue("CSV must contain exact formatted Total Expenses line: $expectedExpStr", csv.contains(expectedExpStr))
        assertTrue("CSV must contain exact formatted Net Profit / Loss line: $expectedNetStr", csv.contains(expectedNetStr))

        // 4. Test negative net balance edge case (Loss scenario)
        // Add a giant expense to force net profit/loss into negative territory
        val giantExpense = expectedOverallNet + 50000.0 // Guarantees negative net by -50,000.0 PKR
        repository.addLedgerEntry(
            FarmLedgerEntity(
                id = "TX-GIANT-EXPENSE",
                plotId = "PLOT-128JB-COTTON",
                entryType = "EXPENSE",
                category = "FERTILIZER",
                amountPkr = giantExpense,
                notes = "Tractor overhaul expense"
            )
        )
        val negativeNet = repository.getOverallBalance().first()
        assertTrue("Net balance must be strictly negative when expenses exceed income", negativeNet < 0.0)
        assertEquals("Negative net balance must equal -50,000.0 PKR", -50000.0, negativeNet, 0.001)
    }

    /**
     * STRESS SCENARIO 4: Pre-Harvest Interval (PHI) Countdown Boundary Conditions
     * Rigorously stress tests boundary conditions:
     * - safeHarvestDate - 1 ms (active withholding period, remaining days >= 1)
     * - safeHarvestDate (exact boundary transition, isHarvestSafe == true, remaining days == 0)
     * - safeHarvestDate + 1 ms (expired withholding period, isHarvestSafe == true, remaining days == 0)
     * - safeHarvestDate - 86,400,000 ms (exactly 1 day remaining)
     * - safeHarvestDate - 86,400,001 ms (ceil rounding: exactly 2 days remaining)
     * - Active PHI query repository.getActiveTreatmentsInPhi(t) boundary inclusion/exclusion.
     * - Biological 0-day PHI boundary.
     */
    @Test
    fun testStressScenario4_PhiCountdownBoundaryConditions() = runTest {
        val appTime = 1700000000000L
        val phiDays = 14
        val safeDate = appTime + (phiDays * MILLIS_PER_DAY)

        val treatment = TreatmentLogEntity(
            id = "TRT-BOUNDARY-1",
            plotId = "PLOT-128JB-COTTON",
            timestamp = appTime,
            targetTaxonId = 0,
            chemicalName = "Pyriproxyfen 10.8% EC",
            iracMoa = "Group 7C",
            acreDose = "500 ml/acre",
            tankCount = 5,
            phiDays = phiDays,
            safeHarvestDate = safeDate,
            costPkr = 3800.0
        )
        repository.saveTreatment(treatment)

        // Boundary 1: safeHarvestDate - 1ms
        val tMinusOne = safeDate - 1L
        assertFalse("At safeHarvestDate - 1ms, harvest must NOT be safe", treatment.isHarvestSafe(tMinusOne))
        assertEquals("At safeHarvestDate - 1ms, remaining days must round up to 1", 1, treatment.remainingPhiDays(tMinusOne))

        // Boundary 2: safeHarvestDate (exact boundary instant)
        val tExact = safeDate
        assertTrue("At safeHarvestDate exactly, harvest must be safe", treatment.isHarvestSafe(tExact))
        assertEquals("At safeHarvestDate exactly, remaining days must be 0", 0, treatment.remainingPhiDays(tExact))

        // Boundary 3: safeHarvestDate + 1ms
        val tPlusOne = safeDate + 1L
        assertTrue("At safeHarvestDate + 1ms, harvest must be safe", treatment.isHarvestSafe(tPlusOne))
        assertEquals("At safeHarvestDate + 1ms, remaining days must be 0", 0, treatment.remainingPhiDays(tPlusOne))

        // Boundary 4: Exactly 1 full day before safeHarvestDate (diff = 86,400,000 ms)
        val tExactOneDayBefore = safeDate - MILLIS_PER_DAY
        assertFalse("1 day before safeDate, harvest must NOT be safe", treatment.isHarvestSafe(tExactOneDayBefore))
        assertEquals("Exactly 1 day before safeDate, remaining days must be 1", 1, treatment.remainingPhiDays(tExactOneDayBefore))

        // Boundary 5: 1 day and 1 ms before safeHarvestDate (diff = 86,400,001 ms)
        // Math.ceil(86400001 / 86400000) = Math.ceil(1.00000001157) = 2 days
        val tOneDayPlusOneMsBefore = safeDate - MILLIS_PER_DAY - 1L
        assertFalse("1 day and 1 ms before safeDate, harvest must NOT be safe", treatment.isHarvestSafe(tOneDayPlusOneMsBefore))
        assertEquals("1 day and 1 ms before safeDate, remaining days must round up to 2", 2, treatment.remainingPhiDays(tOneDayPlusOneMsBefore))

        // Boundary 6: Sub-day countdown invariant across all 14 days
        for (day in 1..phiDays) {
            val tAtDay = safeDate - (day * MILLIS_PER_DAY)
            assertEquals("At day $day before safe date, remaining days must be $day", day, treatment.remainingPhiDays(tAtDay))

            val tSlightlyBeforeDay = safeDate - (day * MILLIS_PER_DAY) - 1000L // 1 second before
            if (day < phiDays) {
                assertEquals("1 second before day $day boundary must round up to ${day + 1}", day + 1, treatment.remainingPhiDays(tSlightlyBeforeDay))
            }
        }

        // Boundary 7: Active PHI query transition test
        // At tMinusOne: query safeHarvestDate > tMinusOne is TRUE -> must include treatment
        val activeAtMinusOne = repository.getActiveTreatmentsInPhi(tMinusOne).first()
        assertTrue("getActiveTreatmentsInPhi at safeDate - 1ms must include active treatment", activeAtMinusOne.any { it.id == "TRT-BOUNDARY-1" })

        // At tExact: query safeHarvestDate > safeDate is FALSE -> must NOT include treatment
        val activeAtExact = repository.getActiveTreatmentsInPhi(tExact).first()
        assertFalse("getActiveTreatmentsInPhi at safeDate must exclude expired treatment", activeAtExact.any { it.id == "TRT-BOUNDARY-1" })

        // At tPlusOne: query safeHarvestDate > tPlusOne is FALSE -> must NOT include treatment
        val activeAtPlusOne = repository.getActiveTreatmentsInPhi(tPlusOne).first()
        assertFalse("getActiveTreatmentsInPhi at safeDate + 1ms must exclude expired treatment", activeAtPlusOne.any { it.id == "TRT-BOUNDARY-1" })

        // Boundary 8: Biological / Organic 0-day PHI
        val bioTreatment = TreatmentLogEntity(
            id = "TRT-BIO-0DAY",
            plotId = "PLOT-128JB-COTTON",
            timestamp = appTime,
            targetTaxonId = 18, // Ladybird Beetle
            chemicalName = "Neem Oil 10000 ppm / Biological Release",
            iracMoa = "Biological",
            acreDose = "1 L / acre",
            tankCount = 2,
            phiDays = 0,
            safeHarvestDate = appTime, // safeHarvestDate == timestamp
            costPkr = 1500.0
        )
        // 1 ms before application timestamp: active
        assertFalse("0-day PHI before timestamp is not safe", bioTreatment.isHarvestSafe(appTime - 1L))
        assertEquals(1, bioTreatment.remainingPhiDays(appTime - 1L))
        // At application timestamp: safe immediately
        assertTrue("0-day PHI at timestamp is immediately safe", bioTreatment.isHarvestSafe(appTime))
        assertEquals(0, bioTreatment.remainingPhiDays(appTime))
    }

    /**
     * STRESS SCENARIO 5: Rapid Plot Switching & Reactive Filtering
     * Creates distinct data sets across Plot 1, Plot 2, and Plot 3.
     * Uses FarmerKhataViewModel to rapidly cycle plot filtering.
     *
     * Invariants asserted:
     * - Filtering by Plot A returns ONLY Plot A records (zero cross-plot leaks).
     * - Filtering by Plot B returns ONLY Plot B records.
     * - Resetting filter to null returns ALL records across all plots.
     * - Rapid oscillation between plots (50 rapid switches) maintains reactive state integrity
     *   without race conditions, stale emissions, or hung StateFlows.
     */
    @Test
    fun testStressScenario5_RapidPlotSwitchingAndReactiveFiltering() = runTest {
        val plot1Id = "PLOT-128JB-COTTON"
        val plot2Id = "PLOT-45RB-WHEAT"
        val plot3Id = "PLOT-10ML-SUGARCANE"

        // Seed Plot 1: 5 logs, 3 treatments, 8 ledger entries
        repeat(5) { i ->
            repository.saveObservation(
                SaveObservationRequest(plotId = plot1Id, primaryTaxonId = 0, count = i + 1, scoutMode = "LIVE_CAM", prescribedAction = "Action P1-$i")
            )
        }
        repeat(3) { i ->
            repository.saveTreatment(
                TreatmentLogEntity(id = "TRT-P1-$i", plotId = plot1Id, targetTaxonId = 0, chemicalName = "Chem-P1-$i", iracMoa = "M1", acreDose = "100ml", tankCount = 1, phiDays = 7, costPkr = 1000.0)
            )
        }
        repeat(5) { i -> // 5 direct + 3 cascaded = 8 total
            repository.addLedgerEntry(
                FarmLedgerEntity(id = "LEDGER-P1-$i", plotId = plot1Id, entryType = "EXPENSE", category = "FERTILIZER", amountPkr = 500.0)
            )
        }

        // Seed Plot 2: 7 logs, 4 treatments, 12 ledger entries
        repeat(7) { i ->
            repository.saveObservation(
                SaveObservationRequest(plotId = plot2Id, primaryTaxonId = 1, count = i + 1, scoutMode = "PHOTO", prescribedAction = "Action P2-$i")
            )
        }
        repeat(4) { i ->
            repository.saveTreatment(
                TreatmentLogEntity(id = "TRT-P2-$i", plotId = plot2Id, targetTaxonId = 1, chemicalName = "Chem-P2-$i", iracMoa = "M2", acreDose = "200ml", tankCount = 2, phiDays = 14, costPkr = 1500.0)
            )
        }
        repeat(8) { i -> // 8 direct + 4 cascaded = 12 total
            repository.addLedgerEntry(
                FarmLedgerEntity(id = "LEDGER-P2-$i", plotId = plot2Id, entryType = "EXPENSE", category = "SEED", amountPkr = 800.0)
            )
        }

        // Seed Plot 3: 10 logs, 5 treatments, 15 ledger entries
        repeat(10) { i ->
            repository.saveObservation(
                SaveObservationRequest(plotId = plot3Id, primaryTaxonId = 2, count = i + 1, scoutMode = "LIVE_CAM", prescribedAction = "Action P3-$i")
            )
        }
        repeat(5) { i ->
            repository.saveTreatment(
                TreatmentLogEntity(id = "TRT-P3-$i", plotId = plot3Id, targetTaxonId = 2, chemicalName = "Chem-P3-$i", iracMoa = "M3", acreDose = "300ml", tankCount = 3, phiDays = 21, costPkr = 2000.0)
            )
        }
        repeat(10) { i -> // 10 direct + 5 cascaded = 15 total
            repository.addLedgerEntry(
                FarmLedgerEntity(id = "LEDGER-P3-$i", plotId = plot3Id, entryType = "INCOME", category = "HARVEST", amountPkr = 5000.0)
            )
        }

        val totalExpectedLogs = 5 + 7 + 10 // 22
        val totalExpectedTrts = 3 + 4 + 5 // 12
        val totalExpectedLedger = 8 + 12 + 15 // 35

        val viewModel = FarmerKhataViewModel(repository)

        // 1. Initial State (null = All Plots)
        val initialLogs = viewModel.scoutingLogs.first { it.size == totalExpectedLogs }
        assertEquals(totalExpectedLogs, initialLogs.size)
        val initialTrts = viewModel.treatments.first { it.size == totalExpectedTrts }
        assertEquals(totalExpectedTrts, initialTrts.size)
        val initialLedger = viewModel.ledgerEntries.first { it.size == totalExpectedLedger }
        assertEquals(totalExpectedLedger, initialLedger.size)

        // 2. Select Plot 1 and verify strict filtering (no leaks from Plot 2 or 3)
        viewModel.selectPlot(plot1Id)
        val p1Logs = viewModel.scoutingLogs.first { it.size == 5 }
        assertTrue("All Plot 1 logs must strictly belong to Plot 1", p1Logs.all { it.plotId == plot1Id })
        val p1Trts = viewModel.treatments.first { it.size == 3 }
        assertTrue("All Plot 1 treatments must strictly belong to Plot 1", p1Trts.all { it.plotId == plot1Id })
        val p1Ledger = viewModel.ledgerEntries.first { it.size == 8 }
        assertTrue("All Plot 1 ledger entries must strictly belong to Plot 1", p1Ledger.all { it.plotId == plot1Id })

        // 3. Select Plot 2 and verify strict filtering
        viewModel.selectPlot(plot2Id)
        val p2Logs = viewModel.scoutingLogs.first { it.size == 7 }
        assertTrue("All Plot 2 logs must strictly belong to Plot 2", p2Logs.all { it.plotId == plot2Id })
        val p2Trts = viewModel.treatments.first { it.size == 4 }
        assertTrue("All Plot 2 treatments must strictly belong to Plot 2", p2Trts.all { it.plotId == plot2Id })
        val p2Ledger = viewModel.ledgerEntries.first { it.size == 12 }
        assertTrue("All Plot 2 ledger entries must strictly belong to Plot 2", p2Ledger.all { it.plotId == plot2Id })

        // 4. Select Plot 3 and verify strict filtering
        viewModel.selectPlot(plot3Id)
        val p3Logs = viewModel.scoutingLogs.first { it.size == 10 }
        assertTrue("All Plot 3 logs must strictly belong to Plot 3", p3Logs.all { it.plotId == plot3Id })
        val p3Trts = viewModel.treatments.first { it.size == 5 }
        assertTrue("All Plot 3 treatments must strictly belong to Plot 3", p3Trts.all { it.plotId == plot3Id })
        val p3Ledger = viewModel.ledgerEntries.first { it.size == 15 }
        assertTrue("All Plot 3 ledger entries must strictly belong to Plot 3", p3Ledger.all { it.plotId == plot3Id })

        // 5. Reset to All Plots (null)
        viewModel.selectPlot(null)
        val resetLogs = viewModel.scoutingLogs.first { it.size == totalExpectedLogs }
        assertEquals(totalExpectedLogs, resetLogs.size)

        // 6. Rapid Plot Switching Stress: 50 switches in rapid succession
        val switchSequence = listOf(plot1Id, plot2Id, plot3Id, null, plot2Id, plot1Id, null, plot3Id)
        for (step in 1..50) {
            val target = switchSequence[step % switchSequence.size]
            viewModel.selectPlot(target)
        }

        // Conclude on Plot 2 and assert deterministic convergence
        viewModel.selectPlot(plot2Id)
        val finalP2Logs = viewModel.scoutingLogs.first { it.size == 7 && it.all { log -> log.plotId == plot2Id } }
        assertEquals("Post-rapid-switch must deterministically converge to exactly 7 logs", 7, finalP2Logs.size)
        assertTrue("All logs must belong to Plot 2 with zero cross-plot pollution", finalP2Logs.all { it.plotId == plot2Id })

        val finalP2Trts = viewModel.treatments.first { it.size == 4 && it.all { trt -> trt.plotId == plot2Id } }
        assertEquals("Post-rapid-switch must deterministically converge to exactly 4 treatments", 4, finalP2Trts.size)

        val finalP2Ledger = viewModel.ledgerEntries.first { it.size == 12 && it.all { l -> l.plotId == plot2Id } }
        assertEquals("Post-rapid-switch must deterministically converge to exactly 12 ledger entries", 12, finalP2Ledger.size)
    }
}
