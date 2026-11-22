package com.example.sidsmobilescout.data.khata

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Room entity representing an on-device field scouting session log.
 */
@Entity(
    tableName = "scouting_logs",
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
data class ScoutingLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),

    @ColumnInfo(name = "plot_id")
    val plotId: String,

    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "scout_mode")
    val scoutMode: String, // LIVE_CAM, PHOTO, GALLERY, DEMO_SWARM

    @ColumnInfo(name = "primary_taxon_id")
    val primaryTaxonId: Int,

    @ColumnInfo(name = "confidence")
    val confidence: Float,

    @ColumnInfo(name = "infestation_coverage_pct")
    val infestationCoveragePct: Float,

    @ColumnInfo(name = "gps_latitude")
    val gpsLatitude: Double = 31.4504,

    @ColumnInfo(name = "gps_longitude")
    val gpsLongitude: Double = 73.1350,

    @ColumnInfo(name = "photo_uri")
    val photoUri: String? = null,

    @ColumnInfo(name = "mask_uri")
    val maskUri: String? = null,

    @ColumnInfo(name = "etl_breached")
    val etlBreached: Boolean = false,

    @ColumnInfo(name = "prescribed_action")
    val prescribedAction: String,

    @ColumnInfo(name = "notes")
    val notes: String? = null,

    @ColumnInfo(name = "sync_status")
    val syncStatus: String = "LOCAL_ONLY"
) {
    fun isValid(): Boolean =
        plotId.isNotBlank() &&
        primaryTaxonId in 0..21 &&
        confidence in 0.0f..1.0f &&
        infestationCoveragePct in 0.0f..100.0f
}
