package com.example.sidsmobilescout.data.khata

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Farm Ledger (Income and Expense) entries.
 */
@Dao
interface FarmLedgerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertEntry(entry: FarmLedgerEntity)

    @Query("SELECT * FROM farm_ledger WHERE plot_id = :plotId ORDER BY timestamp DESC")
    fun getEntriesForPlot(plotId: String): Flow<List<FarmLedgerEntity>>

    @Query("SELECT * FROM farm_ledger ORDER BY timestamp DESC")
    fun getAllEntries(): Flow<List<FarmLedgerEntity>>

    @Query("SELECT SUM(amount_pkr) FROM farm_ledger WHERE plot_id = :plotId AND entry_type = 'EXPENSE'")
    fun getTotalExpenses(plotId: String): Flow<Double?>

    @Query("SELECT SUM(amount_pkr) FROM farm_ledger WHERE plot_id = :plotId AND entry_type = 'INCOME'")
    fun getTotalIncome(plotId: String): Flow<Double?>

    @Query("SELECT SUM(amount_pkr) FROM farm_ledger WHERE entry_type = 'EXPENSE'")
    fun getAllTotalExpenses(): Flow<Double?>

    @Query("SELECT SUM(amount_pkr) FROM farm_ledger WHERE entry_type = 'INCOME'")
    fun getAllTotalIncome(): Flow<Double?>

    @Delete
    fun deleteEntry(entry: FarmLedgerEntity)
}
