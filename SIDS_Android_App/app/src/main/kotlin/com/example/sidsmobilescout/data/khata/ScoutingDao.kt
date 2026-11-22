package com.example.sidsmobilescout.data.khata

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Scouting Logs and Pest Encounters.
 */
@Dao
interface ScoutingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertScoutingLog(log: ScoutingLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertEncounters(encounters: List<PestEncounterEntity>)

    @Query("SELECT * FROM scouting_logs WHERE plot_id = :plotId ORDER BY timestamp DESC")
    fun getScoutingLogsForPlot(plotId: String): Flow<List<ScoutingLogEntity>>

    @Query("SELECT * FROM scouting_logs ORDER BY timestamp DESC")
    fun getAllScoutingLogs(): Flow<List<ScoutingLogEntity>>

    @Query("SELECT * FROM pest_encounters WHERE scouting_log_id = :scoutingLogId")
    fun getEncountersForLog(scoutingLogId: String): Flow<List<PestEncounterEntity>>

    @Query("SELECT * FROM pest_encounters")
    fun getAllEncounters(): Flow<List<PestEncounterEntity>>

    @Delete
    fun deleteScoutingLog(log: ScoutingLogEntity)
}
