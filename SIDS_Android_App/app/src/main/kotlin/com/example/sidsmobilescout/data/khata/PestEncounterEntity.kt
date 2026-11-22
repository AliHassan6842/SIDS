package com.example.sidsmobilescout.data.khata

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Room entity representing an individual specimen encounter within a scouting session.
 */
@Entity(
    tableName = "pest_encounters",
    foreignKeys = [
        ForeignKey(
            entity = ScoutingLogEntity::class,
            parentColumns = ["id"],
            childColumns = ["scouting_log_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["scouting_log_id"])]
)
data class PestEncounterEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),

    @ColumnInfo(name = "scouting_log_id")
    val scoutingLogId: String,

    @ColumnInfo(name = "taxon_id")
    val taxonId: Int,

    @ColumnInfo(name = "taxon_name_urdu")
    val taxonNameUrdu: String,

    @ColumnInfo(name = "specimen_count")
    val specimenCount: Int,

    @ColumnInfo(name = "severity_level")
    val severityLevel: String // SAFE, WARNING, CRITICAL, BENEFICIAL
)
