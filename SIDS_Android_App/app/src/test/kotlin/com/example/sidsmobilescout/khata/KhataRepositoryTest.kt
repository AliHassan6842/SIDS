package com.example.sidsmobilescout.khata

import android.graphics.Bitmap
import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.khata.*
import com.example.sidsmobilescout.ml.NormalizedRect
import com.example.sidsmobilescout.ml.SegmentationResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * Comprehensive Unit Test Suite for Milestone 3: Automated Farmer Khata System.
 * Verifies:
 * 1. Room Plot creation, pre-population, and retrieval
 * 2. 1-tap Observation persistence and encounter linking
 * 3. Automated treatment-to-ledger expense cascade
 * 4. Pre-Harvest Interval (PHI) safety countdown calculations
 * 5. Active PHI treatment queries
 * 6. Financial balance aggregation (Income vs Expenses)
 * 7. RFC-4180 CSV export correctness and string escaping
 */
class KhataRepositoryTest {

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

    @Test
    fun testPrepopulatedPlotsInitialization() = runTest {
        val plots = repository.getAllPlots().first()
        assertEquals("Must contain 3 pre-populated Pakistani farm plots", 3, plots.size)

        val names = plots.map { it.name }
        assertTrue(names.contains("Chak 128-JB Cotton"))
        assertTrue(names.contains("Chak 45-RB Wheat"))
        assertTrue(names.contains("Chak 10-ML Sugarcane"))

        val totalAcreage = plots.sumOf { it.acreage }
        assertEquals(25.5, totalAcreage, 0.01)

        val cottonPlot = plots.find { it.name == "Chak 128-JB Cotton" }
        assertNotNull(cottonPlot)
        assertEquals("Cotton", cottonPlot?.cropType)
        assertEquals(5.0, cottonPlot?.acreage ?: 0.0, 0.01)
        assertTrue(cottonPlot?.isValid() == true)
    }

    @Test
    fun testPlotInsertionAndRetrieval() = runTest {
        val newPlot = FarmPlotEntity(
            id = "PLOT-72GB-RICE",
            name = "Chak 72-GB Basmati Rice",
            cropType = "Rice",
            acreage = 6.0,
            sowingDate = System.currentTimeMillis() - 30 * MILLIS_PER_DAY,
            gpsCoordinates = "31.4200, 73.1100"
        )
        repository.insertPlot(newPlot)

        val plots = repository.getAllPlots().first()
        assertEquals(4, plots.size)

        val retrieved = repository.getPlotById("PLOT-72GB-RICE")
        assertNotNull(retrieved)
        assertEquals("Chak 72-GB Basmati Rice", retrieved?.name)
        assertEquals("Rice", retrieved?.cropType)
        assertEquals(6.0, retrieved?.acreage ?: 0.0, 0.01)
    }

    @Test
    fun testObservationPersistenceAndEncounterLinking() = runTest {
        val request = SaveObservationRequest(
            plotId = "PLOT-128JB-COTTON",
            primaryTaxonId = 0, // Cotton Whitefly
            taxonName = "Cotton Whitefly",
            count = 12,
            isEtlBreached = true,
            prescribedAction = "Pyriproxyfen 10.8% EC @ 500ml/acre",
            scoutMode = "LIVE_CAM",
            notes = "High density on lower leaf canopy"
        )

        val logId = repository.saveObservation(request)
        assertNotNull(logId)
        assertTrue(logId.isNotBlank())

        val logs = repository.getAllScoutingLogs().first()
        assertEquals(1, logs.size)
        val log = logs.first()
        assertEquals("PLOT-128JB-COTTON", log.plotId)
        assertEquals(0, log.primaryTaxonId)
        assertTrue(log.etlBreached)
        assertEquals("LIVE_CAM", log.scoutMode)
        assertEquals("LOCAL_ONLY", log.syncStatus)

        // Verify linked pest encounters
        val encounters = database.scoutingDao().getEncountersForLog(logId).first()
        assertEquals(1, encounters.size)
        val enc = encounters.first()
        assertEquals(logId, enc.scoutingLogId)
        assertEquals(0, enc.taxonId)
        assertEquals(12, enc.specimenCount)
        assertEquals("CRITICAL", enc.severityLevel)
        assertTrue(enc.taxonNameUrdu.isNotBlank())
    }

    @Test
    fun testObservationWithSegmentationResult() = runTest {
        val whiteflyTaxon = PestCatalog.getTaxonById(0)!!
        val segResult = SegmentationResult(
            topTaxon = whiteflyTaxon,
            confidence = 0.94f,
            boundingBox = NormalizedRect(0.2f, 0.2f, 0.4f, 0.4f),
            maskBitmap = null,
            coveragePercentage = 18.5f,
            inferenceTimeMs = 45L
        )

        val request = SaveObservationRequest(
            plotId = "PLOT-45RB-WHEAT",
            segmentationResult = segResult,
            isEtlBreached = true,
            scoutMode = "PHOTO"
        )

        val logId = repository.saveObservation(request)
        val logs = repository.getAllScoutingLogs().first()
        assertEquals(1, logs.size)
        val log = logs.first()
        assertEquals(0.94f, log.confidence, 0.01f)
        assertEquals(18.5f, log.infestationCoveragePct, 0.01f)
        assertEquals(0, log.primaryTaxonId)
        assertEquals("PLOT-45RB-WHEAT", log.plotId)
    }

    @Test
    fun testAutomatedTreatmentToLedgerExpenseCascade() = runTest {
        val appTime = System.currentTimeMillis()
        val treatment = TreatmentLogEntity(
            id = "TRT-8891",
            plotId = "PLOT-128JB-COTTON",
            timestamp = appTime,
            targetTaxonId = 0,
            chemicalName = "Pyriproxyfen 10.8% EC",
            iracMoa = "Group 7C - Pyridine",
            acreDose = "500 ml / acre",
            tankCount = 5,
            phiDays = 14,
            costPkr = 4850.0,
            notes = "Spray completed using knapsack mist-blower"
        )

        val trtId = repository.saveTreatment(treatment)
        assertEquals("TRT-8891", trtId)

        // 1. Verify treatment is persisted
        val treatments = repository.getAllTreatments().first()
        assertEquals(1, treatments.size)
        val savedTrt = treatments.first()
        assertEquals("Pyriproxyfen 10.8% EC", savedTrt.chemicalName)
        assertEquals(4850.0, savedTrt.costPkr, 0.01)

        // 2. Verify automatic cascade to Farm Financial Ledger
        val ledgerEntries = repository.getAllLedgerEntries().first()
        assertEquals("Automated cascade must create 1 ledger entry", 1, ledgerEntries.size)
        val debit = ledgerEntries.first()
        assertEquals("PLOT-128JB-COTTON", debit.plotId)
        assertEquals("EXPENSE", debit.entryType)
        assertEquals("PESTICIDE", debit.category)
        assertEquals(4850.0, debit.amountPkr, 0.01)
        assertTrue("Debit description must mention chemical", debit.notes?.contains("Pyriproxyfen") == true)
    }

    @Test
    fun testPreHarvestIntervalSafetyCalculation() {
        val appTime = 1700000000000L
        val treatment14Days = TreatmentLogEntity(
            plotId = "PLOT-1",
            timestamp = appTime,
            targetTaxonId = 0,
            chemicalName = "Pyriproxyfen 10.8% EC",
            iracMoa = "Group 7C",
            acreDose = "500 ml / acre",
            tankCount = 5,
            phiDays = 14,
            safeHarvestDate = appTime + (14 * MILLIS_PER_DAY),
            costPkr = 3200.0
        )

        // 5 days later: unsafe (9 days remaining)
        val fiveDaysLater = appTime + (5 * MILLIS_PER_DAY)
        assertFalse(treatment14Days.isHarvestSafe(fiveDaysLater))
        assertEquals(9, treatment14Days.remainingPhiDays(fiveDaysLater))

        // 13.5 days later: unsafe (1 day remaining)
        val thirteenHalfDays = appTime + (13 * MILLIS_PER_DAY) + (12 * 3600 * 1000L)
        assertFalse(treatment14Days.isHarvestSafe(thirteenHalfDays))
        assertEquals(1, treatment14Days.remainingPhiDays(thirteenHalfDays))

        // 14 days later: safe (0 days remaining)
        val fourteenDaysLater = appTime + (14 * MILLIS_PER_DAY)
        assertTrue(treatment14Days.isHarvestSafe(fourteenDaysLater))
        assertEquals(0, treatment14Days.remainingPhiDays(fourteenDaysLater))

        // 20 days later: fully safe
        val twentyDaysLater = appTime + (20 * MILLIS_PER_DAY)
        assertTrue(treatment14Days.isHarvestSafe(twentyDaysLater))
        assertEquals(0, treatment14Days.remainingPhiDays(twentyDaysLater))
    }

    @Test
    fun testActiveTreatmentsInPhiQuery() = runTest {
        val currentTime = 1700000000000L

        // Treatment 1: Safe harvest in future (+10 days) -> Active in PHI
        val activeTrt = TreatmentLogEntity(
            id = "TRT-ACTIVE",
            plotId = "PLOT-128JB-COTTON",
            timestamp = currentTime - (4 * MILLIS_PER_DAY),
            targetTaxonId = 0,
            chemicalName = "Pyriproxyfen",
            iracMoa = "Group 7C",
            acreDose = "500 ml",
            tankCount = 5,
            phiDays = 14,
            safeHarvestDate = currentTime + (10 * MILLIS_PER_DAY),
            costPkr = 3500.0
        )

        // Treatment 2: Safe harvest in past (-3 days) -> Expired / Harvest Safe
        val expiredTrt = TreatmentLogEntity(
            id = "TRT-EXPIRED",
            plotId = "PLOT-45RB-WHEAT",
            timestamp = currentTime - (17 * MILLIS_PER_DAY),
            targetTaxonId = 1,
            chemicalName = "Difenoconazole",
            iracMoa = "Group 3",
            acreDose = "200 ml",
            tankCount = 4,
            phiDays = 14,
            safeHarvestDate = currentTime - (3 * MILLIS_PER_DAY),
            costPkr = 2800.0
        )

        database.treatmentDao().insertTreatment(activeTrt)
        database.treatmentDao().insertTreatment(expiredTrt)

        val activeList = repository.getActiveTreatmentsInPhi(currentTime).first()
        assertEquals(1, activeList.size)
        assertEquals("TRT-ACTIVE", activeList.first().id)
        assertEquals("Pyriproxyfen", activeList.first().chemicalName)
    }

    @Test
    fun testFinancialBalanceAggregationAcrossPlots() = runTest {
        // Plot 1 transactions
        repository.addLedgerEntry(
            FarmLedgerEntity(
                plotId = "PLOT-128JB-COTTON",
                entryType = "EXPENSE",
                category = "PESTICIDE",
                amountPkr = 4500.0
            )
        )
        repository.addLedgerEntry(
            FarmLedgerEntity(
                plotId = "PLOT-128JB-COTTON",
                entryType = "EXPENSE",
                category = "FERTILIZER",
                amountPkr = 12000.0
            )
        )
        repository.addLedgerEntry(
            FarmLedgerEntity(
                plotId = "PLOT-128JB-COTTON",
                entryType = "INCOME",
                category = "HARVEST",
                amountPkr = 85000.0
            )
        )

        // Plot 2 transactions
        repository.addLedgerEntry(
            FarmLedgerEntity(
                plotId = "PLOT-45RB-WHEAT",
                entryType = "EXPENSE",
                category = "LABOR",
                amountPkr = 3000.0
            )
        )

        val plot1Exp = repository.getTotalExpenses("PLOT-128JB-COTTON").first()
        val plot1Inc = repository.getTotalIncome("PLOT-128JB-COTTON").first()
        assertEquals(16500.0, plot1Exp ?: 0.0, 0.01)
        assertEquals(85000.0, plot1Inc ?: 0.0, 0.01)

        val plot2Exp = repository.getTotalExpenses("PLOT-45RB-WHEAT").first()
        assertEquals(3000.0, plot2Exp ?: 0.0, 0.01)

        val overallBalance = repository.getOverallBalance().first()
        // Total Income: 85,000 - Total Expenses: (16,500 + 3,000 = 19,500) = 65,500
        assertEquals(65500.0, overallBalance, 0.01)
    }

    @Test
    fun testRfc4180CsvExportStructureAndFormatting() = runTest {
        // 1. Add sample scout log
        repository.saveObservation(
            SaveObservationRequest(
                plotId = "PLOT-128JB-COTTON",
                primaryTaxonId = 0,
                taxonName = "Cotton Whitefly",
                count = 15,
                isEtlBreached = true,
                prescribedAction = "Pyriproxyfen 10.8% EC",
                scoutMode = "LIVE_CAM"
            )
        )

        // 2. Add sample treatment with automated ledger cascade
        repository.saveTreatment(
            TreatmentLogEntity(
                id = "TRT-9001",
                plotId = "PLOT-128JB-COTTON",
                targetTaxonId = 0,
                chemicalName = "Pyriproxyfen 10.8% EC",
                iracMoa = "Group 7C",
                acreDose = "500 ml/acre",
                tankCount = 5,
                phiDays = 14,
                costPkr = 3400.0
            )
        )

        // 3. Add sample income
        repository.addLedgerEntry(
            FarmLedgerEntity(
                plotId = "PLOT-128JB-COTTON",
                entryType = "INCOME",
                category = "HARVEST",
                amountPkr = 50000.0,
                notes = "Cotton harvest 5 mounds"
            )
        )

        val csv = repository.exportKhataCsv()
        assertNotNull(csv)
        assertTrue(csv.isNotBlank())

        // Validate Section Headers
        assertTrue("Must contain CSV metadata header", csv.contains("# SIDS FARMER KHATA EXPORT"))
        assertTrue("Must contain Farm Plots section", csv.contains("--- FARM PLOTS ---"))
        assertTrue("Must contain Scouting Logs section", csv.contains("--- FIELD SCOUTING LOGS & PEST ENCOUNTERS ---"))
        assertTrue("Must contain Treatments section", csv.contains("--- SPRAY TREATMENTS & PRE-HARVEST INTERVAL (PHI) ---"))
        assertTrue("Must contain Ledger section", csv.contains("--- FARM FINANCIAL LEDGER ---"))
        assertTrue("Must contain Financial Summary section", csv.contains("--- FINANCIAL BALANCE SUMMARY ---"))

        // Validate Contents
        assertTrue(csv.contains("Chak 128-JB Cotton"))
        assertTrue(csv.contains("Pyriproxyfen 10.8% EC"))
        assertTrue(csv.contains("Cotton Whitefly"))
        assertTrue(csv.contains("3400.00"))
        assertTrue(csv.contains("50000.00"))
        assertTrue(csv.contains("Net Profit / Loss"))
    }

    @Test
    fun testCsvEscapingRules() = runTest {
        // Special characters: comma, double quotes, newline
        val complexPlot = FarmPlotEntity(
            id = "PLOT-COMPLEX",
            name = "West Canal \"Special\", Plot 4",
            cropType = "Cotton, BT",
            acreage = 3.5,
            sowingDate = System.currentTimeMillis(),
            gpsCoordinates = "31.4504, 73.1350"
        )
        repository.insertPlot(complexPlot)

        val csv = repository.exportKhataCsv()
        // Escaped: "West Canal ""Special"", Plot 4"
        assertTrue("Comma and quotes must be properly escaped in CSV", csv.contains("\"West Canal \"\"Special\"\", Plot 4\""))
        assertTrue("Comma in crop type must be enclosed in quotes", csv.contains("\"Cotton, BT\""))
    }
}
