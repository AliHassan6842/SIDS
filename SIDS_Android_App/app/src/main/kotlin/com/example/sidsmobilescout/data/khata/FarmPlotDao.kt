package com.example.sidsmobilescout.data.khata

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Farm Plot entities.
 */
@Dao
interface FarmPlotDao {
    @Query("SELECT * FROM farm_plots ORDER BY name ASC")
    fun getAllPlots(): Flow<List<FarmPlotEntity>>

    @Query("SELECT * FROM farm_plots WHERE id = :id LIMIT 1")
    fun getPlotById(id: String): FarmPlotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertPlot(plot: FarmPlotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertPlots(plots: List<FarmPlotEntity>)

    @Update
    fun updatePlot(plot: FarmPlotEntity)

    @Delete
    fun deletePlot(plot: FarmPlotEntity)
}
