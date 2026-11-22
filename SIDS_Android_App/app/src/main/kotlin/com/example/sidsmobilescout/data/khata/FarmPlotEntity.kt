package com.example.sidsmobilescout.data.khata

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Room entity representing an agricultural field plot managed by the farmer.
 */
@Entity(tableName = "farm_plots")
data class FarmPlotEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "crop_type")
    val cropType: String,

    @ColumnInfo(name = "acreage")
    val acreage: Double,

    @ColumnInfo(name = "sowing_date")
    val sowingDate: Long,

    @ColumnInfo(name = "gps_coordinates")
    val gpsCoordinates: String = "31.4504, 73.1350",

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis()
) {
    fun isValid(): Boolean = name.isNotBlank() && cropType.isNotBlank() && acreage > 0.0
}
