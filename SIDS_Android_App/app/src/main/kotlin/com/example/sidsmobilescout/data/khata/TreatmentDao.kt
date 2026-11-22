package com.example.sidsmobilescout.data.khata

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Chemical and Biological Treatment logs.
 */
@Dao
interface TreatmentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertTreatment(treatment: TreatmentLogEntity)

    @Query("SELECT * FROM treatment_logs WHERE plot_id = :plotId ORDER BY timestamp DESC")
    fun getTreatmentsForPlot(plotId: String): Flow<List<TreatmentLogEntity>>

    @Query("SELECT * FROM treatment_logs ORDER BY timestamp DESC")
    fun getAllTreatments(): Flow<List<TreatmentLogEntity>>

    @Query("SELECT * FROM treatment_logs WHERE safe_harvest_date > :currentTime ORDER BY safe_harvest_date ASC")
    fun getActiveTreatmentsInPhi(currentTime: Long): Flow<List<TreatmentLogEntity>>

    @Delete
    fun deleteTreatment(treatment: TreatmentLogEntity)
}
