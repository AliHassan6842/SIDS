package com.example.sidsmobilescout.data.khata

import com.example.sidsmobilescout.ml.SegmentationResult

/**
 * Data contract for requesting an atomic 1-tap save of a scouting observation
 * into the durable Khata database.
 */
data class SaveObservationRequest(
    val plotId: String,
    val imagePath: String? = null,
    val segmentationResult: SegmentationResult? = null,
    val primaryTaxonId: Int? = null,
    val taxonName: String? = null,
    val count: Int = 1,
    val isEtlBreached: Boolean = false,
    val prescribedAction: String = "",
    val scoutMode: String = "PHOTO",
    val notes: String? = null
)
