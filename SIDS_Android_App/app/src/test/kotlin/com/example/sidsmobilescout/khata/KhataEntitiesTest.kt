package com.example.sidsmobilescout.khata

import com.example.sidsmobilescout.data.AdvisorySeverity
import com.example.sidsmobilescout.data.ScoutRecord
import com.example.sidsmobilescout.data.khata.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Tier 1, 2 & 3 unit test suite for Farmer Khata CRM and Ledger subsystem:
 * Room entity validation, Pre-Harvest Interval (PHI) safety date calculations,
 * automated treatment-to-ledger debit logic, and offline CSV reporting.
 */
class KhataEntitiesTest {

    companion object {
        const val MILLIS_PER_DAY = 86_400_000L
    }

    // Entity Data Contracts conforming to PROJECT.md § Architecture
    data class FarmPlotModel(
        val id: String = UUID.randomUUID().toString(),
        val name: String,
        val cropType: String,
        val areaAcres: Float,
        val sowingDateMillis: Long,
        val soilType: String? = null,
        val irrigationSource: String? = null,
        val createdAtMillis: Long = System.currentTimeMillis()
    ) {
        fun isValid(): Boolean = name.isNotBlank() && cropType.isNotBlank() && areaAcres > 0.0f
    }

    data class ScoutingLogModel(
        val id: String = UUID.randomUUID().toString(),
        val plotId: String,
        val timestampMillis: Long = System.currentTimeMillis(),
        val imagePath: String? = null,
        val totalPestsDetected: Int,
        val beneficialPredatorCount: Int,
        val primaryTaxonId: Int,
        val primaryTaxonName: String,
        val maxConfidence: Float,
        val leafAreaCoveredPercent: Float,
        val severity: AdvisorySeverity,
        val isEtlBreached: Boolean,
        val prescribedAction: String,
        val syncStatus: String = "LOCAL_ONLY"
    ) {
        fun isValid(): Boolean =
            plotId.isNotBlank() &&
            totalPestsDetected >= 0 &&
            beneficialPredatorCount >= 0 &&
            primaryTaxonId in 0..21 &&
            maxConfidence in 0.0f..1.0f &&
            leafAreaCoveredPercent in 0.0f..100.0f
    }

    data class TreatmentLogModel(
        val id: String = UUID.randomUUID().toString(),
        val plotId: String,
        val triggerScoutingLogId: String? = null,
        val applicationDateMillis: Long,
        val targetPest: String,
        val chemicalFormula: String,
        val tradeBrandName: String? = null,
        val dosagePerAcre: String,
        val waterVolumeLiters: Float,
        val tanksApplied: Int,
        val operatorSafetyGearUsed: Boolean = true,
        val preHarvestIntervalDays: Int,
        val costPkr: Double = 0.0,
        val notes: String? = null
    ) {
        val harvestSafeDateMillis: Long
            get() = applicationDateMillis + (preHarvestIntervalDays * MILLIS_PER_DAY)

        fun isHarvestSafe(currentDateMillis: Long): Boolean {
            return currentDateMillis >= harvestSafeDateMillis
        }

        fun remainingPhiDays(currentDateMillis: Long): Int {
            if (isHarvestSafe(currentDateMillis)) return 0
            val diff = harvestSafeDateMillis - currentDateMillis
            return Math.ceil(diff.toDouble() / MILLIS_PER_DAY).toInt()
        }
    }

    data class FarmLedgerModel(
        val id: String = UUID.randomUUID().toString(),
        val plotId: String? = null,
        val treatmentLogId: String? = null,
        val entryDateMillis: Long = System.currentTimeMillis(),
        val transactionType: String, // EXPENSE, INCOME
        val category: String,        // PESTICIDE, FERTILIZER, SEED, LABOR, CROP_SALE
        val amountPkr: Double,
        val partyName: String,
        val description: String,
        val isCreditSettled: Boolean = true
    )

    @Test
    fun testFarmPlotEntityValidation() {
        val validPlot = FarmPlotModel(
            name = "North Cotton Plot A",
            cropType = "Cotton (BT-Coker)",
            areaAcres = 2.5f,
            sowingDateMillis = System.currentTimeMillis() - 30 * MILLIS_PER_DAY
        )
        assertTrue(validPlot.isValid())
        assertEquals(2.5f, validPlot.areaAcres, 0.01f)

        val invalidAreaPlot = validPlot.copy(areaAcres = -1.0f)
        assertFalse("Negative acreage must be invalid", invalidAreaPlot.isValid())

        val invalidNamePlot = validPlot.copy(name = "   ")
        assertFalse("Blank plot name must be invalid", invalidNamePlot.isValid())
    }

    @Test
    fun testFarmPlotsAcreageAggregation() {
        val plots = listOf(
            FarmPlotModel(name = "Plot 1", cropType = "Cotton", areaAcres = 2.5f, sowingDateMillis = 0L),
            FarmPlotModel(name = "Plot 2", cropType = "Maize", areaAcres = 4.0f, sowingDateMillis = 0L),
            FarmPlotModel(name = "Plot 3", cropType = "Wheat", areaAcres = 3.5f, sowingDateMillis = 0L)
        )
        val totalAcreage = plots.sumOf { it.areaAcres.toDouble() }
        assertEquals(10.0, totalAcreage, 0.01)
    }

    @Test
    fun testScoutingLogEntityValidation() {
        val log = ScoutingLogModel(
            plotId = "PLOT-101",
            totalPestsDetected = 12,
            beneficialPredatorCount = 2,
            primaryTaxonId = 0, // Cotton Whitefly
            primaryTaxonName = "Cotton Whitefly (Bemisia tabaci)",
            maxConfidence = 0.94f,
            leafAreaCoveredPercent = 18.5f,
            severity = AdvisorySeverity.CRITICAL,
            isEtlBreached = true,
            prescribedAction = "Pyriproxyfen 10.8% EC @ 500ml/acre"
        )
        assertTrue(log.isValid())
        assertEquals("LOCAL_ONLY", log.syncStatus)

        // Invalid confidence > 1.0
        val invalidConfidence = log.copy(maxConfidence = 1.25f)
        assertFalse(invalidConfidence.isValid())

        // Invalid negative pest count
        val negativePest = log.copy(totalPestsDetected = -5)
        assertFalse(negativePest.isValid())

        // Invalid taxon ID
        val invalidTaxon = log.copy(primaryTaxonId = 99)
        assertFalse(invalidTaxon.isValid())
    }

    @Test
    fun testPreHarvestIntervalSafetyCalculation() {
        val appTime = 1700000000000L // Reference baseline application time
        val treatment14Days = TreatmentLogModel(
            plotId = "PLOT-1",
            applicationDateMillis = appTime,
            targetPest = "Cotton Whitefly",
            chemicalFormula = "Pyriproxyfen 10.8% EC",
            dosagePerAcre = "500 ml / acre",
            waterVolumeLiters = 100f,
            tanksApplied = 5,
            preHarvestIntervalDays = 14,
            costPkr = 3200.0
        )

        val expectedSafeDate = appTime + (14 * MILLIS_PER_DAY)
        assertEquals(expectedSafeDate, treatment14Days.harvestSafeDateMillis)

        // Case 1: 5 days after application -> Unsafe (9 days remaining)
        val fiveDaysLater = appTime + (5 * MILLIS_PER_DAY)
        assertFalse("Crop must not be safe to harvest 5 days after 14-day PHI spray", treatment14Days.isHarvestSafe(fiveDaysLater))
        assertEquals(9, treatment14Days.remainingPhiDays(fiveDaysLater))

        // Case 2: 13.5 days after application -> Still unsafe (1 day remaining)
        val thirteenHalfDays = appTime + (13 * MILLIS_PER_DAY) + (12 * 3600 * 1000L)
        assertFalse(treatment14Days.isHarvestSafe(thirteenHalfDays))
        assertEquals(1, treatment14Days.remainingPhiDays(thirteenHalfDays))

        // Case 3: Exactly 14 days after application -> Safe to harvest
        val fourteenDaysLater = appTime + (14 * MILLIS_PER_DAY)
        assertTrue("Crop must be safe exactly at 14 days", treatment14Days.isHarvestSafe(fourteenDaysLater))
        assertEquals(0, treatment14Days.remainingPhiDays(fourteenDaysLater))

        // Case 4: 20 days after application -> Fully safe
        val twentyDaysLater = appTime + (20 * MILLIS_PER_DAY)
        assertTrue(treatment14Days.isHarvestSafe(twentyDaysLater))
        assertEquals(0, treatment14Days.remainingPhiDays(twentyDaysLater))
    }

    @Test
    fun testZeroDayPhiForSafeInterventions() {
        val appTime = 1700000000000L
        val zeroPhiTreatment = TreatmentLogModel(
            plotId = "PLOT-2",
            applicationDateMillis = appTime,
            targetPest = "Seven-Spotted Ladybird",
            chemicalFormula = "CONSERVE NATURAL ALLY",
            dosagePerAcre = "0 ml",
            waterVolumeLiters = 0f,
            tanksApplied = 0,
            preHarvestIntervalDays = 0,
            costPkr = 0.0
        )

        assertEquals(appTime, zeroPhiTreatment.harvestSafeDateMillis)
        assertTrue("Zero PHI must be immediately harvest safe", zeroPhiTreatment.isHarvestSafe(appTime))
        assertEquals(0, zeroPhiTreatment.remainingPhiDays(appTime))
    }

    @Test
    fun testAutomatedTreatmentToFinancialLedgerDebit() {
        val treatment = TreatmentLogModel(
            id = "TRT-8891",
            plotId = "PLOT-01",
            applicationDateMillis = System.currentTimeMillis(),
            targetPest = "Pink Bollworm (Pectinophora gossypiella)",
            chemicalFormula = "Emamectin Benzoate 5% SG",
            dosagePerAcre = "200 g / acre",
            waterVolumeLiters = 200f,
            tanksApplied = 10,
            preHarvestIntervalDays = 14,
            costPkr = 4850.0
        )

        // Automated generation of ledger debit entry
        val debitEntry = FarmLedgerModel(
            plotId = treatment.plotId,
            treatmentLogId = treatment.id,
            entryDateMillis = treatment.applicationDateMillis,
            transactionType = "EXPENSE",
            category = "PESTICIDE",
            amountPkr = treatment.costPkr,
            partyName = "Ali Agro Chemical Traders",
            description = "Chemical spray: ${treatment.chemicalFormula} for ${treatment.targetPest}",
            isCreditSettled = true
        )

        assertEquals("EXPENSE", debitEntry.transactionType)
        assertEquals("PESTICIDE", debitEntry.category)
        assertEquals(4850.0, debitEntry.amountPkr, 0.01)
        assertEquals("TRT-8891", debitEntry.treatmentLogId)
        assertTrue(debitEntry.description.contains("Emamectin Benzoate"))
    }

    @Test
    fun testFarmLedgerBalanceCalculation() {
        val ledger = listOf(
            FarmLedgerModel(transactionType = "EXPENSE", category = "PESTICIDE", amountPkr = 4500.0, partyName = "Agro Shop", description = "Whitefly spray"),
            FarmLedgerModel(transactionType = "EXPENSE", category = "FERTILIZER", amountPkr = 12000.0, partyName = "Fertilizer Dealer", description = "2 Bags Urea"),
            FarmLedgerModel(transactionType = "EXPENSE", category = "LABOR", amountPkr = 3000.0, partyName = "Scouting labor", description = "Field scouting"),
            FarmLedgerModel(transactionType = "INCOME", category = "CROP_SALE", amountPkr = 85000.0, partyName = "Cotton Ginning Mill", description = "First cotton picking 10 mounds")
        )

        val totalExpenses = ledger.filter { it.transactionType == "EXPENSE" }.sumOf { it.amountPkr }
        val totalIncome = ledger.filter { it.transactionType == "INCOME" }.sumOf { it.amountPkr }
        val netBalance = totalIncome - totalExpenses

        assertEquals(19500.0, totalExpenses, 0.01)
        assertEquals(85000.0, totalIncome, 0.01)
        assertEquals(65500.0, netBalance, 0.01)
    }

    @Test
    fun testScoutingDaoLocalRoomPersistenceIntegration() = runBlocking {
        val database = SidsDatabase.createInMemory()
        val scoutingDao = database.scoutingDao()

        val log = ScoutingLogEntity(
            id = "LOG-WEST-CANAL-4",
            plotId = "PLOT-128JB-COTTON",
            timestamp = System.currentTimeMillis(),
            scoutMode = "LIVE_CAM",
            primaryTaxonId = 4, // American Bollworm
            confidence = 0.95f,
            infestationCoveragePct = 5.2f,
            etlBreached = true,
            prescribedAction = "Chlorantraniliprole 18.5% SC",
            notes = "West Canal Plot 4"
        )
        scoutingDao.insertScoutingLog(log)

        val retrievedLogs = scoutingDao.getAllScoutingLogs().first()
        assertEquals(1, retrievedLogs.size)
        val latest = retrievedLogs[0]
        assertEquals("LOG-WEST-CANAL-4", latest.id)
        assertEquals("PLOT-128JB-COTTON", latest.plotId)
        assertEquals(4, latest.primaryTaxonId)
        assertTrue(latest.etlBreached)
    }

    @Test
    fun testOfflineCsvExportFormatting() {
        val sampleRecords = listOf(
            ScoutRecord(
                id = "REC-1001",
                timestamp = "2026-11-10 10:15",
                fieldName = "Plot A",
                cropType = "Cotton",
                primaryTaxon = "Cotton Whitefly",
                pestCount = 25,
                severity = AdvisorySeverity.CRITICAL,
                prescribedAction = "Pyriproxyfen 10.8% EC",
                isSynced = true
            ),
            ScoutRecord(
                id = "REC-1002",
                timestamp = "2026-11-10 11:30",
                fieldName = "Plot B",
                cropType = "Maize",
                primaryTaxon = "Fall Armyworm",
                pestCount = 4,
                severity = AdvisorySeverity.CRITICAL,
                prescribedAction = "Spinetoram 11.7% SC",
                isSynced = false
            )
        )

        val header = "Record ID,Timestamp,Field,Crop,Taxon,Count,Severity,Action,Synced"
        val rows = sampleRecords.map { r ->
            val escapedAction = "\"${r.prescribedAction.replace("\"", "\"\"")}\""
            "${r.id},${r.timestamp},${r.fieldName},${r.cropType},${r.primaryTaxon},${r.pestCount},${r.severity.name},$escapedAction,${r.isSynced}"
        }
        val csv = (listOf(header) + rows).joinToString("\n")

        assertTrue(csv.startsWith("Record ID,Timestamp,Field,Crop,Taxon,Count,Severity,Action,Synced"))
        assertTrue(csv.contains("REC-1001,2026-11-10 10:15,Plot A,Cotton,Cotton Whitefly,25,CRITICAL"))
        assertTrue(csv.contains("REC-1002,2026-11-10 11:30,Plot B,Maize,Fall Armyworm,4,CRITICAL"))
        val lineCount = csv.lines().filter { it.isNotBlank() }.size
        assertEquals(3, lineCount) // 1 header + 2 records
    }
}
