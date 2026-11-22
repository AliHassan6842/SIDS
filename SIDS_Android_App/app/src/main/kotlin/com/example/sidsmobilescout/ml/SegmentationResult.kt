package com.example.sidsmobilescout.ml

import android.graphics.Bitmap
import com.example.sidsmobilescout.data.PestTaxon

/**
 * Normalized bounding box with coordinates in [0.0, 1.0].
 * [xMin, yMin] is the top-left coordinate, [width, height] are dimensions.
 */
data class NormalizedRect(
    val xMin: Float,
    val yMin: Float,
    val width: Float,
    val height: Float
) {
    val xMax: Float get() = (xMin + width).coerceIn(0.0f, 1.0f)
    val yMax: Float get() = (yMin + height).coerceIn(0.0f, 1.0f)
    val centerX: Float get() = (xMin + width / 2f).coerceIn(0.0f, 1.0f)
    val centerY: Float get() = (yMin + height / 2f).coerceIn(0.0f, 1.0f)
}

/**
 * Standard vision segmentation and detection inference result
 * contract conforming to PROJECT.md § Interface Contracts.
 */
data class SegmentationResult(
    val topTaxon: PestTaxon,
    val confidence: Float,
    val boundingBox: NormalizedRect,
    val maskBitmap: Bitmap? = null, // 96x96 ARGB mask overlay
    val coveragePercentage: Float,
    val inferenceTimeMs: Long
)

/**
 * Common vision inference engine interface for on-device ML pipelines.
 */
interface VisionEngine : AutoCloseable {
    fun analyzeBitmap(sourceBitmap: Bitmap): SegmentationResult
    override fun close()
}
