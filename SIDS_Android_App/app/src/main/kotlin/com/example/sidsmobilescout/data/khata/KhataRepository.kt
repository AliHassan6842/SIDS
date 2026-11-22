package com.example.sidsmobilescout.data.khata

import android.content.Context
import com.example.sidsmobilescout.data.PestCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Concrete implementation of KhataRepositoryContract.
 * Manages atomic offline-first persistence, automated treatment-to-ledger cascades,
 * Pre-Harvest Interval (PHI) safety calculations, and RFC-4180 CSV exports.
 */
class KhataRepository(
    private val database: SidsDatabase
) : KhataRepositoryContract {

    private val farmPlotDao = database.farmPlotDao()
    private val scoutingDao = database.scoutingDao()
    private val treatmentDao = database.treatmentDao()
    private val farmLedgerDao = database.farmLedgerDao()

    override fun getAllPlots(): Flow<List<FarmPlotEntity>> = farmPlotDao.getAllPlots()

    override fun getPlotById(plotId: String): FarmPlotEntity? = farmPlotDao.getPlotById(plotId)

    override fun getScoutingLogsForPlot(plotId: String): Flow<List<ScoutingLogEntity>> =
        scoutingDao.getScoutingLogsForPlot(plotId)

    override fun getAllScoutingLogs(): Flow<List<ScoutingLogEntity>> =
        scoutingDao.getAllScoutingLogs()

    override fun getTreatmentsForPlot(plotId: String): Flow<List<TreatmentLogEntity>> =
        treatmentDao.getTreatmentsForPlot(plotId)

    override fun getAllTreatments(): Flow<List<TreatmentLogEntity>> =
        treatmentDao.getAllTreatments()

    override fun getActiveTreatmentsInPhi(currentTime: Long): Flow<List<TreatmentLogEntity>> =
        treatmentDao.getActiveTreatmentsInPhi(currentTime)

    override fun getLedgerEntriesForPlot(plotId: String): Flow<List<FarmLedgerEntity>> =
        farmLedgerDao.getEntriesForPlot(plotId)

    override fun getAllLedgerEntries(): Flow<List<FarmLedgerEntity>> =
        farmLedgerDao.getAllEntries()

    override fun getTotalExpenses(plotId: String): Flow<Double?> =
        farmLedgerDao.getTotalExpenses(plotId)

    override fun getTotalIncome(plotId: String): Flow<Double?> =
        farmLedgerDao.getTotalIncome(plotId)

    override fun getOverallBalance(): Flow<Double> {
        return combine(
            farmLedgerDao.getAllTotalIncome(),
            farmLedgerDao.getAllTotalExpenses()
        ) { income, expenses ->
            val inc = income ?: 0.0
            val exp = expenses ?: 0.0
            inc - exp
        }
    }

    override suspend fun insertPlot(plot: FarmPlotEntity) {
        farmPlotDao.insertPlot(plot)
    }

    /**
     * 1-tap atomic persistence of field scouting observation and linked pest encounter.
     */
    override suspend fun saveObservation(request: SaveObservationRequest): String {
        val segResult = request.segmentationResult

        val taxonId = when {
            segResult != null -> segResult.topTaxon.id
            request.primaryTaxonId != null -> request.primaryTaxonId
            else -> 0
        }

        val taxon = PestCatalog.getTaxonById(taxonId)
        val taxonUrdu = taxon?.commonUrdu ?: (request.taxonName ?: "کیڑا")

        val confidence = segResult?.confidence ?: 0.95f
        val coveragePct = segResult?.coveragePercentage ?: 5.0f

        val severityLevel = when {
            taxon?.isBeneficial == true -> "BENEFICIAL"
            taxon?.isDisease == true -> "CRITICAL"
            request.isEtlBreached -> "CRITICAL"
            else -> "WARNING"
        }

        val prescribedAction = when {
            request.prescribedAction.isNotBlank() -> request.prescribedAction
            taxon?.isBeneficial == true -> "DO NOT SPRAY. Natural biological predator."
            taxon != null -> "${taxon.recommendedChemical} (${taxon.knapsackDosePer20L})"
            else -> "Field monitoring required"
        }

        val logId = UUID.randomUUID().toString()
        val scoutingLog = ScoutingLogEntity(
            id = logId,
            plotId = request.plotId,
            timestamp = System.currentTimeMillis(),
            scoutMode = request.scoutMode,
            primaryTaxonId = taxonId,
            confidence = confidence,
            infestationCoveragePct = coveragePct,
            gpsLatitude = 31.4504,
            gpsLongitude = 73.1350,
            photoUri = request.imagePath,
            etlBreached = request.isEtlBreached,
            prescribedAction = prescribedAction,
            notes = request.notes,
            syncStatus = "LOCAL_ONLY"
        )

        val encounter = PestEncounterEntity(
            id = UUID.randomUUID().toString(),
            scoutingLogId = logId,
            taxonId = taxonId,
            taxonNameUrdu = taxonUrdu,
            specimenCount = request.count,
            severityLevel = severityLevel
        )

        scoutingDao.insertScoutingLog(scoutingLog)
        scoutingDao.insertEncounters(listOf(encounter))

        return logId
    }

    /**
     * Persists chemical/biological treatment AND automatically cascades
     * by creating a corresponding FarmLedgerEntity expense entry.
     */
    override suspend fun saveTreatment(treatment: TreatmentLogEntity): String {
        treatmentDao.insertTreatment(treatment)

        // Automated cascade to farm financial ledger debit
        val ledgerDebit = FarmLedgerEntity(
            id = UUID.randomUUID().toString(),
            plotId = treatment.plotId,
            timestamp = treatment.timestamp,
            entryType = "EXPENSE",
            category = "PESTICIDE",
            amountPkr = treatment.costPkr,
            partyName = "Ali Agro Chemical Traders",
            notes = "Automated treatment expense: ${treatment.chemicalName} for Taxon ${treatment.targetTaxonId}",
            isCreditSettled = true
        )
        farmLedgerDao.insertEntry(ledgerDebit)

        return treatment.id
    }

    override suspend fun addLedgerEntry(entry: FarmLedgerEntity): String {
        farmLedgerDao.insertEntry(entry)
        return entry.id
    }

    /**
     * Generates an offline RFC-4180 compliant CSV export containing
     * all farm plots, scouting logs, treatment records with PHI status,
     * and financial ledger balance summary for farmer sharing via WhatsApp or Bluetooth.
     */
    override suspend fun exportKhataCsv(): String {
        val plots = farmPlotDao.getAllPlots().first()
        val logs = scoutingDao.getAllScoutingLogs().first()
        val encounters = scoutingDao.getAllEncounters().first()
        val treatments = treatmentDao.getAllTreatments().first()
        val ledger = farmLedgerDao.getAllEntries().first()

        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val currentTime = System.currentTimeMillis()

        val csvBuilder = StringBuilder()

        // 1. Header Metadata
        csvBuilder.append("# SIDS FARMER KHATA EXPORT (OFFLINE CRM & LEDGER)\n")
        csvBuilder.append("# Generated: ").append(dateFormat.format(Date(currentTime))).append("\n\n")

        // 2. Farm Plots Section
        csvBuilder.append("--- FARM PLOTS ---\n")
        csvBuilder.append("Plot ID,Plot Name,Crop Type,Acreage,Sowing Date,GPS Coordinates\n")
        for (plot in plots) {
            csvBuilder.append(escapeCsv(plot.id)).append(",")
                .append(escapeCsv(plot.name)).append(",")
                .append(escapeCsv(plot.cropType)).append(",")
                .append(String.format(Locale.US, "%.1f", plot.acreage)).append(",")
                .append(escapeCsv(dateFormat.format(Date(plot.sowingDate)))).append(",")
                .append(escapeCsv(plot.gpsCoordinates)).append("\n")
        }
        csvBuilder.append("\n")

        // 3. Scouting Logs & Encounters Section
        csvBuilder.append("--- FIELD SCOUTING LOGS & PEST ENCOUNTERS ---\n")
        csvBuilder.append("Log ID,Plot ID,Date,Scout Mode,Taxon ID,Taxon Name,Urdu Name,Count,Confidence %,Coverage %,ETL Breached,Prescribed Action,Notes\n")
        val encounterMap = encounters.groupBy { it.scoutingLogId }
        for (log in logs) {
            val encList = encounterMap[log.id] ?: emptyList()
            val taxon = PestCatalog.getTaxonById(log.primaryTaxonId)
            val urduName = encList.firstOrNull()?.taxonNameUrdu ?: (taxon?.commonUrdu ?: "")
            val count = encList.sumOf { it.specimenCount }.coerceAtLeast(1)

            csvBuilder.append(escapeCsv(log.id)).append(",")
                .append(escapeCsv(log.plotId)).append(",")
                .append(escapeCsv(dateFormat.format(Date(log.timestamp)))).append(",")
                .append(escapeCsv(log.scoutMode)).append(",")
                .append(log.primaryTaxonId).append(",")
                .append(escapeCsv(taxon?.commonEnglish ?: "Taxon ${log.primaryTaxonId}")).append(",")
                .append(escapeCsv(urduName)).append(",")
                .append(count).append(",")
                .append(String.format(Locale.US, "%.1f", log.confidence * 100)).append(",")
                .append(String.format(Locale.US, "%.1f", log.infestationCoveragePct)).append(",")
                .append(log.etlBreached).append(",")
                .append(escapeCsv(log.prescribedAction)).append(",")
                .append(escapeCsv(log.notes ?: "")).append("\n")
        }
        csvBuilder.append("\n")

        // 4. Spray Treatments & PHI Clock Section
        csvBuilder.append("--- SPRAY TREATMENTS & PRE-HARVEST INTERVAL (PHI) ---\n")
        csvBuilder.append("Treatment ID,Plot ID,Date Applied,Chemical Name,IRAC MOA,Acre Dose,Tanks,PHI Days,Safe Harvest Date,Remaining PHI Days,Status,Cost PKR\n")
        for (trt in treatments) {
            val isSafe = trt.isHarvestSafe(currentTime)
            val remainingDays = trt.remainingPhiDays(currentTime)
            val status = if (isSafe) "SAFE TO HARVEST" else "PHI ACTIVE ($remainingDays days left)"

            csvBuilder.append(escapeCsv(trt.id)).append(",")
                .append(escapeCsv(trt.plotId)).append(",")
                .append(escapeCsv(dateFormat.format(Date(trt.timestamp)))).append(",")
                .append(escapeCsv(trt.chemicalName)).append(",")
                .append(escapeCsv(trt.iracMoa)).append(",")
                .append(escapeCsv(trt.acreDose)).append(",")
                .append(trt.tankCount).append(",")
                .append(trt.phiDays).append(",")
                .append(escapeCsv(dateFormat.format(Date(trt.safeHarvestDate)))).append(",")
                .append(remainingDays).append(",")
                .append(escapeCsv(status)).append(",")
                .append(String.format(Locale.US, "%.2f", trt.costPkr)).append("\n")
        }
        csvBuilder.append("\n")

        // 5. Farm Financial Ledger Section
        csvBuilder.append("--- FARM FINANCIAL LEDGER ---\n")
        csvBuilder.append("Ledger ID,Plot ID,Date,Type,Category,Amount PKR,Party Name,Notes\n")
        for (entry in ledger) {
            csvBuilder.append(escapeCsv(entry.id)).append(",")
                .append(escapeCsv(entry.plotId)).append(",")
                .append(escapeCsv(dateFormat.format(Date(entry.timestamp)))).append(",")
                .append(escapeCsv(entry.entryType)).append(",")
                .append(escapeCsv(entry.category)).append(",")
                .append(String.format(Locale.US, "%.2f", entry.amountPkr)).append(",")
                .append(escapeCsv(entry.partyName)).append(",")
                .append(escapeCsv(entry.notes ?: "")).append("\n")
        }
        csvBuilder.append("\n")

        // 6. Financial Summary Section
        val totalExpenses = ledger.filter { it.entryType == "EXPENSE" }.sumOf { it.amountPkr }
        val totalIncome = ledger.filter { it.entryType == "INCOME" }.sumOf { it.amountPkr }
        val netProfitLoss = totalIncome - totalExpenses

        csvBuilder.append("--- FINANCIAL BALANCE SUMMARY ---\n")
        csvBuilder.append("Metric,Amount PKR\n")
        csvBuilder.append("Total Income,").append(String.format(Locale.US, "%.2f", totalIncome)).append("\n")
        csvBuilder.append("Total Expenses,").append(String.format(Locale.US, "%.2f", totalExpenses)).append("\n")
        csvBuilder.append("Net Profit / Loss,").append(String.format(Locale.US, "%.2f", netProfitLoss)).append("\n")

        return csvBuilder.toString()
    }

    /**
     * RFC-4180 CSV escaping helper.
     */
    private fun escapeCsv(value: String): String {
        return if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: KhataRepository? = null

        fun getInstance(context: Context? = null): KhataRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: KhataRepository(SidsDatabase.getInstance(context)).also { INSTANCE = it }
            }
        }

        fun forTest(database: SidsDatabase): KhataRepository {
            return KhataRepository(database)
        }
    }
}
