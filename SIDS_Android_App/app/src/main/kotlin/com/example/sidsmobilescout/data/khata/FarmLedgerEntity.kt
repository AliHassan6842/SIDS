package com.example.sidsmobilescout.data.khata

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Room entity representing an agricultural financial ledger entry (income or expense)
 * linked to a specific farm plot.
 */
@Entity(
    tableName = "farm_ledger",
    foreignKeys = [
        ForeignKey(
            entity = FarmPlotEntity::class,
            parentColumns = ["id"],
            childColumns = ["plot_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["plot_id"])]
)
data class FarmLedgerEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),

    @ColumnInfo(name = "plot_id")
    val plotId: String,

    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "entry_type")
    val entryType: String, // EXPENSE, INCOME

    @ColumnInfo(name = "category")
    val category: String, // PESTICIDE, FERTILIZER, SEED, LABOR, HARVEST

    @ColumnInfo(name = "amount_pkr")
    val amountPkr: Double,

    @ColumnInfo(name = "party_name")
    val partyName: String = "Agro Dealer",

    @ColumnInfo(name = "notes")
    val notes: String? = null,

    @ColumnInfo(name = "is_credit_settled")
    val isCreditSettled: Boolean = true
)
