package com.example.sidsmobilescout.data.khata

import kotlinx.coroutines.flow.Flow

/**
 * Interface contract defining all data operations exposed by the Khata persistence subsystem.
 * Conforms to PROJECT.md § Interface Contracts.
 */
interface KhataRepositoryContract {
    fun getAllPlots(): Flow<List<FarmPlotEntity>>
    fun getPlotById(plotId: String): FarmPlotEntity?
    fun getScoutingLogsForPlot(plotId: String): Flow<List<ScoutingLogEntity>>
    fun getAllScoutingLogs(): Flow<List<ScoutingLogEntity>>
    fun getTreatmentsForPlot(plotId: String): Flow<List<TreatmentLogEntity>>
    fun getAllTreatments(): Flow<List<TreatmentLogEntity>>
    fun getActiveTreatmentsInPhi(currentTime: Long = System.currentTimeMillis()): Flow<List<TreatmentLogEntity>>
    fun getLedgerEntriesForPlot(plotId: String): Flow<List<FarmLedgerEntity>>
    fun getAllLedgerEntries(): Flow<List<FarmLedgerEntity>>
    fun getTotalExpenses(plotId: String): Flow<Double?>
    fun getTotalIncome(plotId: String): Flow<Double?>
    fun getOverallBalance(): Flow<Double>
    suspend fun insertPlot(plot: FarmPlotEntity)
    suspend fun saveObservation(request: SaveObservationRequest): String
    suspend fun saveTreatment(treatment: TreatmentLogEntity): String
    suspend fun addLedgerEntry(entry: FarmLedgerEntity): String
    suspend fun exportKhataCsv(): String
}
