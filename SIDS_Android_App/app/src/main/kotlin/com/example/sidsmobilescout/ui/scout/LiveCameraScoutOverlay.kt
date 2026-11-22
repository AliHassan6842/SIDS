package com.example.sidsmobilescout.ui.scout

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sidsmobilescout.camera.LiveCameraPreview
import com.example.sidsmobilescout.ml.SegmentationResult
import com.example.sidsmobilescout.ui.components.HFBadgeVariant
import com.example.sidsmobilescout.ui.components.HFNeonBadge
import com.example.sidsmobilescout.ui.theme.*

/**
 * Farmer-friendly, high-contrast Live Camera Scout Overlay combining CameraX preview
 * or captured photo with crisp ROI-cropped segmentation masks (85% opacity) and clean
 * bilingual Urdu/English bounding box labels.
 */
@Composable
fun LiveCameraScoutOverlay(
    segmentationResult: SegmentationResult?,
    modifier: Modifier = Modifier,
    isLiveCameraActive: Boolean = false,
    staticBitmap: Bitmap? = null,
    showMasks: Boolean = true,
    showBoxes: Boolean = true,
    showCentroids: Boolean = false,
    onFrameCaptured: ((Bitmap) -> Unit)? = null,
    onCameraError: ((Throwable) -> Unit)? = null
) {
    val cachedStaticImage = remember(staticBitmap) { staticBitmap?.asImageBitmap() }
    val cachedMaskImage = remember(segmentationResult?.maskBitmap) {
        segmentationResult?.maskBitmap?.asImageBitmap()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0B141D))
            .border(2.dp, HFBorderStroke, RoundedCornerShape(18.dp))
    ) {
        // 1. Live Camera Feed or Static Bitmap Background
        if (isLiveCameraActive) {
            LiveCameraPreview(
                modifier = Modifier.fillMaxSize(),
                onFrameBitmap = onFrameCaptured,
                onError = onCameraError
            )
        } else if (cachedStaticImage != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawImage(
                    image = cachedStaticImage,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt())
                )
            }
        }

        // 2. Compose Canvas Overlay for High-Contrast Segmentation Mask & Clean Bounding Box
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            segmentationResult?.let { res ->
                val taxon = res.topTaxon
                val primaryColor = when {
                    taxon.isBeneficial -> BeneficialAllyColor
                    taxon.isDisease -> CropDiseaseColor
                    taxon.isHealthyFoliage -> CleanCanopyColor
                    else -> HarmfulPestColor
                }

                // 2.1 High-Contrast ROI-Cropped Segmentation Mask (Single 0.85f alpha, bilinear upscaling)
                if (showMasks && cachedMaskImage != null) {
                    drawImage(
                        image = cachedMaskImage,
                        dstSize = IntSize(w.toInt(), h.toInt()),
                        alpha = 0.85f,
                        filterQuality = FilterQuality.Medium
                    )
                }

                val bx = res.boundingBox.xMin * w
                val by = res.boundingBox.yMin * h
                val bw = res.boundingBox.width * w
                val bh = res.boundingBox.height * h

                // 2.2 Clean Organic Rounded Bounding Box
                if (showBoxes) {
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.55f),
                        topLeft = Offset(bx, by),
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                        style = Stroke(width = 5.dp.toPx())
                    )
                    drawRoundRect(
                        color = primaryColor,
                        topLeft = Offset(bx, by),
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                        style = Stroke(width = 3.dp.toPx())
                    )
                }

                // 2.3 Optional Centroid Pin
                if (showCentroids) {
                    val pinX = res.boundingBox.centerX * w
                    val pinY = res.boundingBox.centerY * h
                    drawCircle(
                        color = Color.White,
                        radius = 6.dp.toPx(),
                        center = Offset(pinX, pinY)
                    )
                    drawCircle(
                        color = primaryColor,
                        radius = 4.dp.toPx(),
                        center = Offset(pinX, pinY)
                    )
                }
            }
        }

        // 3. Large Bilingual Urdu/English Classification Banner (Top Center)
        segmentationResult?.let { res ->
            val taxon = res.topTaxon
            val badgeVariant = when {
                taxon.isBeneficial -> HFBadgeVariant.BENEFICIAL
                taxon.isDisease -> HFBadgeVariant.DISEASE
                taxon.isHealthyFoliage -> HFBadgeVariant.HEALTHY
                else -> HFBadgeVariant.PEST
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                color = Color(0xE60B141D),
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, HFBorderStroke)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HFNeonBadge(
                        text = "${(res.confidence * 100).toInt()}%",
                        variant = badgeVariant
                    )
                    Column {
                        Text(
                            text = taxon.commonUrdu,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${taxon.commonEnglish} • Mask ${"%.1f".format(res.coveragePercentage)}%",
                            color = HFTextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
