package com.example.sidsmobilescout.data.khata

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Room entity representing an agrochemical or biological intervention applied to a plot,
 * tracking dosage, IRAC mode of action, cost, and Pre-Harvest Interval (PHI) safety countdown.
 */
@Entity(
    tableName = "treatment_logs",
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
data class TreatmentLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),

    @ColumnInfo(name = "plot_id")
    val plotId: String,

    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "target_taxon_id")
    val targetTaxonId: Int,

    @ColumnInfo(name = "chemical_name")
    val chemicalName: String,

    @ColumnInfo(name = "irac_moa")
    val iracMoa: String,

    @ColumnInfo(name = "acre_dose")
    val acreDose: String,

    @ColumnInfo(name = "tank_count")
    val tankCount: Int,

    @ColumnInfo(name = "phi_days")
    val phiDays: Int,

    @ColumnInfo(name = "safe_harvest_date")
    val safeHarvestDate: Long = timestamp + (phiDays * 86_400_000L),

    @ColumnInfo(name = "cost_pkr")
    val costPkr: Double,

    @ColumnInfo(name = "notes")
    val notes: String? = null
) {
    companion object {
        const val MILLIS_PER_DAY = 86_400_000L
    }

    fun isHarvestSafe(currentTimeMillis: Long = System.currentTimeMillis()): Boolean {
        return currentTimeMillis >= safeHarvestDate
    }

    fun remainingPhiDays(currentTimeMillis: Long = System.currentTimeMillis()): Int {
        if (isHarvestSafe(currentTimeMillis)) return 0
        val diff = safeHarvestDate - currentTimeMillis
        return Math.ceil(diff.toDouble() / MILLIS_PER_DAY).toInt()
    }
}
