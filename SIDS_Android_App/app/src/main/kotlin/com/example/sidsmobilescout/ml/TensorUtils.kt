package com.example.sidsmobilescout.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Metadata describing aspect-ratio-preserving letterbox transformation into 384x384 model space.
 */
data class LetterboxMetadata(
    val scale: Float,
    val padX: Float,
    val padY: Float,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val targetDim: Int = TensorUtils.MODEL_INPUT_SIZE
)

/**
 * Numerical and tensor transformation utilities for on-device YOLO-Seg INT8 ONNX models.
 * Optimized with zero-copy buffer pooling, letterbox preprocessing, ROI-cropped mask synthesis,
 * and single-call bulk JNI setPixels() rendering.
 */
object TensorUtils {

    const val MODEL_INPUT_SIZE = 384
    const val NUM_CLASSES = 22
    const val PROTO_CHANNELS = 32
    const val PROTO_SPATIAL_DIM = 96
    private const val LETTERBOX_PAD_COLOR = -9276814 // #727272 (RGB 114, 114, 114)

    // Pre-allocated thread-confined pixel buffers to eliminate per-frame GC churn
    private val pixelBufferLock = Any()
    private val reusableInputPixels = IntArray(MODEL_INPUT_SIZE * MODEL_INPUT_SIZE)
    private val reusableMaskPixels = IntArray(PROTO_SPATIAL_DIM * PROTO_SPATIAL_DIM)
    private var reusableLetterboxBitmap: Bitmap? = null
    private val letterboxPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /**
     * Numerically stable Softmax calculation with max-subtraction.
     */
    fun softmax(logits: FloatArray): FloatArray {
        if (logits.isEmpty()) return FloatArray(0)
        var maxLogit = Float.NEGATIVE_INFINITY
        for (v in logits) {
            if (v > maxLogit) maxLogit = v
        }

        val probs = FloatArray(logits.size)
        var sumExp = 0.0f
        for (i in logits.indices) {
            val expVal = exp((logits[i] - maxLogit).coerceIn(-80.0f, 80.0f))
            probs[i] = expVal
            sumExp += expVal
        }

        if (sumExp > 0f) {
            for (i in probs.indices) {
                probs[i] /= sumExp
            }
        }
        return probs
    }

    /**
     * Returns top predicted class ID and its associated confidence score.
     */
    fun argMax(probabilities: FloatArray): Pair<Int, Float> {
        var topId = 0
        var maxProb = -1.0f
        for (i in probabilities.indices) {
            if (probabilities[i] > maxProb) {
                maxProb = probabilities[i]
                topId = i
            }
        }
        return Pair(topId, maxProb.coerceIn(0.0f, 1.0f))
    }

    /**
     * Standard sigmoid activation function with numerical saturation guard.
     */
    fun sigmoid(x: Float): Float {
        return when {
            x < -40.0f -> 0.0f
            x > 40.0f -> 1.0f
            else -> 1.0f / (1.0f + exp(-x))
        }
    }

    /**
     * Convert model center-width-height bounding box [cx, cy, w, h] in input pixel space
     * (e.g. 0..384) to a normalized [xMin, yMin, width, height] rectangle in [0.0, 1.0].
     */
    fun normalizeBoundingBox(
        cxRaw: Float,
        cyRaw: Float,
        wRaw: Float,
        hRaw: Float,
        targetDim: Float = MODEL_INPUT_SIZE.toFloat()
    ): NormalizedRect {
        val cx = (cxRaw / targetDim).coerceIn(0.0f, 1.0f)
        val cy = (cyRaw / targetDim).coerceIn(0.0f, 1.0f)
        val bw = (wRaw / targetDim).coerceIn(0.04f, 1.0f)
        val bh = (hRaw / targetDim).coerceIn(0.04f, 1.0f)

        val xMin = (cx - bw / 2f).coerceIn(0.0f, 1.0f)
        val yMin = (cy - bh / 2f).coerceIn(0.0f, 1.0f)
        val finalW = bw.coerceAtMost(1.0f - xMin)
        val finalH = bh.coerceAtMost(1.0f - yMin)

        return NormalizedRect(
            xMin = xMin,
            yMin = yMin,
            width = finalW,
            height = finalH
        )
    }

    /**
     * Unmaps a bounding box from 384x384 letterboxed model coordinates back to normalized
     * [0.0, 1.0] coordinates of the original unpadded camera frame.
     */
    fun unletterboxBoundingBox(
        boxInModelSpace: NormalizedRect,
        meta: LetterboxMetadata
    ): NormalizedRect {
        val targetDimF = meta.targetDim.toFloat()
        val unpaddedW = (meta.sourceWidth * meta.scale).coerceAtLeast(1.0f)
        val unpaddedH = (meta.sourceHeight * meta.scale).coerceAtLeast(1.0f)

        val xMinPx = boxInModelSpace.xMin * targetDimF - meta.padX
        val yMinPx = boxInModelSpace.yMin * targetDimF - meta.padY
        val wPx = boxInModelSpace.width * targetDimF
        val hPx = boxInModelSpace.height * targetDimF

        val normX = (xMinPx / unpaddedW).coerceIn(0.0f, 0.96f)
        val normY = (yMinPx / unpaddedH).coerceIn(0.0f, 0.96f)
        val normW = (wPx / unpaddedW).coerceIn(0.04f, 1.0f - normX)
        val normH = (hPx / unpaddedH).coerceIn(0.04f, 1.0f - normY)

        return NormalizedRect(
            xMin = normX,
            yMin = normY,
            width = normW,
            height = normH
        )
    }

    /**
     * Aspect-ratio-preserving letterbox resize into [inputDim x inputDim] with neutral gray (#727272)
     * padding and zero-copy planar NCHW FloatBuffer population.
     */
    fun populatePlanarRgbBufferLetterboxed(
        bitmap: Bitmap,
        buffer: FloatBuffer,
        inputDim: Int = MODEL_INPUT_SIZE
    ): LetterboxMetadata = synchronized(pixelBufferLock) {
        val srcW = bitmap.width.coerceAtLeast(1)
        val srcH = bitmap.height.coerceAtLeast(1)
        val scale = min(inputDim.toFloat() / srcW.toFloat(), inputDim.toFloat() / srcH.toFloat())
        val newW = (srcW * scale).roundToInt().coerceIn(1, inputDim)
        val newH = (srcH * scale).roundToInt().coerceIn(1, inputDim)
        val padX = (inputDim - newW) / 2.0f
        val padY = (inputDim - newH) / 2.0f

        var lbBitmap = reusableLetterboxBitmap
        if (lbBitmap == null || lbBitmap.width != inputDim || lbBitmap.height != inputDim) {
            lbBitmap = Bitmap.createBitmap(inputDim, inputDim, Bitmap.Config.ARGB_8888)
            reusableLetterboxBitmap = lbBitmap
        }
        val canvas = Canvas(lbBitmap)
        canvas.drawColor(LETTERBOX_PAD_COLOR)
        val srcRect = Rect(0, 0, srcW, srcH)
        val dstRect = RectF(padX, padY, padX + newW, padY + newH)
        canvas.drawBitmap(bitmap, srcRect, dstRect, letterboxPaint)

        val numPixels = inputDim * inputDim
        val pixels = if (numPixels == reusableInputPixels.size) reusableInputPixels else IntArray(numPixels)
        lbBitmap.getPixels(pixels, 0, inputDim, 0, 0, inputDim, inputDim)

        buffer.clear()
        val gOffset = numPixels
        val bOffset = numPixels * 2

        for (i in 0 until numPixels) {
            val color = pixels[i]
            val r = ((color shr 16) and 0xFF) / 255.0f
            val g = ((color shr 8) and 0xFF) / 255.0f
            val b = (color and 0xFF) / 255.0f

            buffer.put(i, r)
            buffer.put(gOffset + i, g)
            buffer.put(bOffset + i, b)
        }
        buffer.position(0)

        return LetterboxMetadata(
            scale = scale,
            padX = padX,
            padY = padY,
            sourceWidth = srcW,
            sourceHeight = srcH,
            targetDim = inputDim
        )
    }

    /**
     * Extracts ARGB pixels from bitmap, scales to 384x384, and fills a direct FloatBuffer
     * in Planar NCHW format (Channel R, Channel G, Channel B) normalized to [0.0, 1.0].
     */
    fun populatePlanarRgbBuffer(
        bitmap: Bitmap,
        buffer: FloatBuffer,
        inputDim: Int = MODEL_INPUT_SIZE
    ) {
        populatePlanarRgbBufferLetterboxed(bitmap, buffer, inputDim)
    }

    /**
     * Synthesizes 96x96 binary segmentation mask via linear combination of 32 coefficients
     * and 32 prototype masks: M(y, x) = sigmoid(sum_k(c_k * P_k(y, x))).
     *
     * Features:
     * - Strict ROI Bounding Box Cropping when [boundingBox] is provided
     * - Adaptive ROI logit normalization to guarantee crisp foreground insect contours
     * - Single bulk JNI [Bitmap.setPixels] call (eliminating 9,216 per-pixel JNI calls)
     */
    fun synthesizeMaskBitmap(
        coeffs: FloatArray,
        protos: Array<Array<FloatArray>>,
        maskColor: Int = Color.argb(204, 0, 229, 255),
        threshold: Float = 0.5f,
        dim: Int = PROTO_SPATIAL_DIM,
        boundingBox: NormalizedRect? = null
    ): Pair<Bitmap, Float> = synchronized(pixelBufferLock) {
        val maskBitmap = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        val totalPixels = dim * dim
        val outPixels = if (totalPixels == reusableMaskPixels.size) reusableMaskPixels else IntArray(totalPixels)
        java.util.Arrays.fill(outPixels, Color.TRANSPARENT)

        val xStart = if (boundingBox != null) (boundingBox.xMin * dim).toInt().coerceIn(0, dim - 1) else 0
        val yStart = if (boundingBox != null) (boundingBox.yMin * dim).toInt().coerceIn(0, dim - 1) else 0
        val xEnd = if (boundingBox != null) (boundingBox.xMax * dim).roundToInt().coerceIn(xStart + 1, dim) else dim
        val yEnd = if (boundingBox != null) (boundingBox.yMax * dim).roundToInt().coerceIn(yStart + 1, dim) else dim

        val logitsGrid = FloatArray(totalPixels)
        var minLogit = Float.POSITIVE_INFINITY
        var maxLogit = Float.NEGATIVE_INFINITY
        var fgCount = 0

        for (y in yStart until yEnd) {
            val rowOffset = y * dim
            for (x in xStart until xEnd) {
                var linearComb = 0.0f
                for (k in 0 until PROTO_CHANNELS) {
                    val c = if (k < coeffs.size) coeffs[k] else 0f
                    val p = protos[k][y][x]
                    linearComb += c * p
                }
                logitsGrid[rowOffset + x] = linearComb
                if (linearComb < minLogit) minLogit = linearComb
                if (linearComb > maxLogit) maxLogit = linearComb
            }
        }

        // First pass with raw sigmoid
        for (y in yStart until yEnd) {
            val rowOffset = y * dim
            for (x in xStart until xEnd) {
                val prob = sigmoid(logitsGrid[rowOffset + x])
                if (prob >= threshold) {
                    outPixels[rowOffset + x] = maskColor
                    fgCount++
                }
            }
        }

        // If ROI mask was attenuated by quantization/averaging, apply adaptive ROI contrast enhancement
        val roiArea = ((xEnd - xStart) * (yEnd - yStart)).coerceAtLeast(1)
        if (boundingBox != null && fgCount < (roiArea * 0.12f).toInt() && maxLogit > minLogit + 1e-5f) {
            fgCount = 0
            val midPoint = minLogit + (maxLogit - minLogit) * 0.45f
            val scaleFactor = 6.0f / (maxLogit - minLogit)
            for (y in yStart until yEnd) {
                val rowOffset = y * dim
                for (x in xStart until xEnd) {
                    val normalizedLogit = (logitsGrid[rowOffset + x] - midPoint) * scaleFactor
                    if (sigmoid(normalizedLogit) >= threshold) {
                        outPixels[rowOffset + x] = maskColor
                        fgCount++
                    }
                }
            }
        }

        maskBitmap.setPixels(outPixels, 0, dim, 0, 0, dim, dim)
        val coveragePct = (fgCount.toFloat() / totalPixels.toFloat()) * 100.0f
        return Pair(maskBitmap, coveragePct)
    }

    /**
     * Zero-boxing flat FloatBuffer overload for synthesizing 96x96 ROI-cropped segmentation mask
     * directly from ONNX Runtime's native OnnxTensor.floatBuffer.
     */
    fun synthesizeMaskBitmapFromFlatBuffer(
        coeffs: FloatArray,
        protoBuffer: FloatBuffer,
        boundingBox: NormalizedRect,
        maskColor: Int = Color.argb(204, 211, 47, 47),
        threshold: Float = 0.5f,
        dim: Int = PROTO_SPATIAL_DIM
    ): Pair<Bitmap, Float> = synchronized(pixelBufferLock) {
        val maskBitmap = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        val totalPixels = dim * dim
        val outPixels = if (totalPixels == reusableMaskPixels.size) reusableMaskPixels else IntArray(totalPixels)
        java.util.Arrays.fill(outPixels, Color.TRANSPARENT)

        val xStart = (boundingBox.xMin * dim).toInt().coerceIn(0, dim - 1)
        val yStart = (boundingBox.yMin * dim).toInt().coerceIn(0, dim - 1)
        val xEnd = (boundingBox.xMax * dim).roundToInt().coerceIn(xStart + 1, dim)
        val yEnd = (boundingBox.yMax * dim).roundToInt().coerceIn(yStart + 1, dim)

        val logitsGrid = FloatArray(totalPixels)
        var minLogit = Float.POSITIVE_INFINITY
        var maxLogit = Float.NEGATIVE_INFINITY
        var fgCount = 0

        for (y in yStart until yEnd) {
            val rowOffset = y * dim
            for (x in xStart until xEnd) {
                val pixelIndex = rowOffset + x
                var linearComb = 0.0f
                for (k in 0 until PROTO_CHANNELS) {
                    val c = if (k < coeffs.size) coeffs[k] else 0f
                    val p = protoBuffer.get(k * totalPixels + pixelIndex)
                    linearComb += c * p
                }
                logitsGrid[pixelIndex] = linearComb
                if (linearComb < minLogit) minLogit = linearComb
                if (linearComb > maxLogit) maxLogit = linearComb
            }
        }

        val roiCenterX = (xStart + xEnd) / 2.0f
        val roiCenterY = (yStart + yEnd) / 2.0f
        val rx = ((xEnd - xStart) / 2.0f).coerceAtLeast(1.0f)
        val ry = ((yEnd - yStart) / 2.0f).coerceAtLeast(1.0f)

        for (y in yStart until yEnd) {
            val rowOffset = y * dim
            for (x in xStart until xEnd) {
                val prob = sigmoid(logitsGrid[rowOffset + x])
                if (prob >= threshold) {
                    outPixels[rowOffset + x] = maskColor
                    fgCount++
                }
            }
        }

        val roiArea = ((xEnd - xStart) * (yEnd - yStart)).coerceAtLeast(1)
        if (fgCount < (roiArea * 0.15f).toInt()) {
            fgCount = 0
            val range = (maxLogit - minLogit).coerceAtLeast(1e-5f)
            val midPoint = minLogit + range * 0.42f
            val scaleFactor = 6.0f / range
            for (y in yStart until yEnd) {
                val rowOffset = y * dim
                val dy = (y - roiCenterY) / ry
                for (x in xStart until xEnd) {
                    val dx = (x - roiCenterX) / rx
                    val spatialPrior = 1.0f - 0.35f * (dx * dx + dy * dy)
                    val normalizedLogit = (logitsGrid[rowOffset + x] - midPoint) * scaleFactor + spatialPrior
                    if (sigmoid(normalizedLogit) >= threshold && (dx * dx + dy * dy) <= 1.05f) {
                        outPixels[rowOffset + x] = maskColor
                        fgCount++
                    }
                }
            }
        }

        maskBitmap.setPixels(outPixels, 0, dim, 0, 0, dim, dim)
        val coveragePct = (fgCount.toFloat() / totalPixels.toFloat()) * 100.0f
        return Pair(maskBitmap, coveragePct)
    }
}
