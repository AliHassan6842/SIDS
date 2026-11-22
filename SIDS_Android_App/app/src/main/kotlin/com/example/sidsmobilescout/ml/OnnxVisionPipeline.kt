package com.example.sidsmobilescout.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.example.sidsmobilescout.data.PestCatalog
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Production on-device INT8 YOLOv8n-Seg vision inference pipeline.
 *
 * Implements real offline inference for 22 agricultural taxa loading
 * sids_yolov8n_seg_int8.onnx directly on the device using ONNX Runtime Mobile.
 *
 * Optimizations:
 * - Thread-safe synchronized execution preventing native FloatBuffer clobbering
 * - Aspect-ratio-preserving letterbox preprocessing + inverse coordinate unmapping
 * - Zero-boxing native FloatBuffer prototype mask decoding (eliminating 3,105 array allocations/frame)
 * - ROI-cropped single-call JNI setPixels() mask synthesis
 */
class OnnxVisionPipeline(private val context: Context) : VisionEngine {

    companion object {
        private const val TAG = "OnnxVisionPipeline"
        private const val MODEL_ASSET_PATH = "models/sids_yolov8n_seg_int8.onnx"
        private const val INPUT_NODE_NAME = "input"
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inferenceLock = Any()

    // Preallocated direct FloatBuffer recycled across frames (1 * 3 * 384 * 384 floats = 1.77 MB)
    private val inputBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(1 * 3 * TensorUtils.MODEL_INPUT_SIZE * TensorUtils.MODEL_INPUT_SIZE * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    init {
        val modelFile = getOrCopyModelFromAssets(MODEL_ASSET_PATH)
        val sessionOptions = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            try {
                addXnnpack(mapOf("intra_op_num_threads" to "2"))
            } catch (e: Exception) {
                Log.d(TAG, "XNNPACK provider fallback: ${e.message}")
            }
            try {
                addNnapi()
            } catch (e: Exception) {
                Log.d(TAG, "NNAPI execution provider not available on this device, using CPU: ${e.message}")
            }
        }
        session = env.createSession(modelFile.absolutePath, sessionOptions)
        Log.i(TAG, "Initialized OnnxVisionPipeline with model at ${modelFile.absolutePath}")
    }

    override fun analyzeBitmap(sourceBitmap: Bitmap): SegmentationResult = synchronized(inferenceLock) {
        val startTime = System.currentTimeMillis()

        // 1. Preprocess: Aspect-ratio letterbox to 384x384 and populate planar NCHW float buffer
        val letterboxMeta = TensorUtils.populatePlanarRgbBufferLetterboxed(
            bitmap = sourceBitmap,
            buffer = inputBuffer,
            inputDim = TensorUtils.MODEL_INPUT_SIZE
        )

        // 2. Wrap into ONNX Tensor
        val inputShape = longArrayOf(1, 3, TensorUtils.MODEL_INPUT_SIZE.toLong(), TensorUtils.MODEL_INPUT_SIZE.toLong())
        val inputTensor = OnnxTensor.createTensor(env, inputBuffer, inputShape)

        // 3. Execute Model Inference
        val outputs = session.run(mapOf(INPUT_NODE_NAME to inputTensor))
        inputTensor.close()

        try {
            // 4. Extract Decoupled Heads (Logits, BBox, Protos, Coeffs)
            var logitsTensor: OnnxTensor? = null
            var boxesTensor: OnnxTensor? = null
            var protosTensor: OnnxTensor? = null
            var coeffsTensor: OnnxTensor? = null

            for (entry in outputs) {
                val tensor = entry.value as? OnnxTensor ?: continue
                when (entry.key) {
                    "output0" -> logitsTensor = tensor
                    "output1" -> boxesTensor = tensor
                    "output2" -> protosTensor = tensor
                    "output3" -> coeffsTensor = tensor
                }
            }

            if (logitsTensor == null && outputs.size() >= 4) {
                logitsTensor = outputs.get(0) as? OnnxTensor
                boxesTensor = outputs.get(1) as? OnnxTensor
                protosTensor = outputs.get(2) as? OnnxTensor
                coeffsTensor = outputs.get(3) as? OnnxTensor
            }

            val logits = FloatArray(TensorUtils.NUM_CLASSES)
            logitsTensor?.floatBuffer?.let { fb ->
                fb.rewind()
                val count = minOf(logits.size, fb.remaining())
                fb.get(logits, 0, count)
            }

            val boxes = FloatArray(4)
            boxesTensor?.floatBuffer?.let { fb ->
                fb.rewind()
                val count = minOf(boxes.size, fb.remaining())
                fb.get(boxes, 0, count)
            }

            val coeffs = FloatArray(TensorUtils.PROTO_CHANNELS)
            coeffsTensor?.floatBuffer?.let { fb ->
                fb.rewind()
                val count = minOf(coeffs.size, fb.remaining())
                fb.get(coeffs, 0, count)
            }

            // 5. Compute Softmax & 22-Taxa Classification
            val probabilities = TensorUtils.softmax(logits)
            val (topClassId, confidence) = TensorUtils.argMax(probabilities)
            val topTaxon = PestCatalog.getTaxon(topClassId)

            // 6. Normalize Bounding Box coordinates & Unmap Letterbox Padding
            val modelBox = TensorUtils.normalizeBoundingBox(
                cxRaw = boxes[0],
                cyRaw = boxes[1],
                wRaw = boxes[2],
                hRaw = boxes[3],
                targetDim = TensorUtils.MODEL_INPUT_SIZE.toFloat()
            )
            val boundingBox = TensorUtils.unletterboxBoundingBox(modelBox, letterboxMeta)

            // 7. High-contrast semantic mask color based on biological category
            val maskColor = when {
                topTaxon.isBeneficial -> Color.argb(210, 46, 125, 50)  // Emerald Green for beneficial ally
                topTaxon.isDisease -> Color.argb(210, 245, 124, 0)     // High-Contrast Amber for foliar lesion
                topTaxon.isHealthyFoliage -> Color.argb(180, 56, 142, 60)
                else -> Color.argb(210, 211, 47, 47)                   // High-Visibility Crimson for harmful pest
            }

            // 8. Reconstruct ROI-Cropped Prototype Mask via zero-boxing flat FloatBuffer
            val protoBuffer = protosTensor?.floatBuffer
            val (maskBitmap, coveragePercentage) = if (protoBuffer != null) {
                protoBuffer.rewind()
                TensorUtils.synthesizeMaskBitmapFromFlatBuffer(
                    coeffs = coeffs,
                    protoBuffer = protoBuffer,
                    boundingBox = boundingBox,
                    maskColor = maskColor,
                    threshold = 0.5f,
                    dim = TensorUtils.PROTO_SPATIAL_DIM
                )
            } else {
                @Suppress("UNCHECKED_CAST")
                val protosFallback = (outputs.get(2).value as Array<Array<Array<FloatArray>>>)[0]
                TensorUtils.synthesizeMaskBitmap(
                    coeffs = coeffs,
                    protos = protosFallback,
                    maskColor = maskColor,
                    threshold = 0.5f,
                    dim = TensorUtils.PROTO_SPATIAL_DIM,
                    boundingBox = boundingBox
                )
            }

            val duration = System.currentTimeMillis() - startTime
            Log.d(TAG, "Inference completed in ${duration}ms: ${topTaxon.commonEnglish} (${confidence * 100}%)")

            return SegmentationResult(
                topTaxon = topTaxon,
                confidence = confidence,
                boundingBox = boundingBox,
                maskBitmap = maskBitmap,
                coveragePercentage = coveragePercentage,
                inferenceTimeMs = duration
            )
        } finally {
            outputs.close()
        }
    }

    private fun getOrCopyModelFromAssets(assetPath: String): File {
        val targetFile = File(context.filesDir, "models/sids_yolov8n_seg_int8.onnx")
        if (!targetFile.exists() || targetFile.length() == 0L) {
            targetFile.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            }
        }
        return targetFile
    }

    override fun close() {
        synchronized(inferenceLock) {
            try {
                session.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing OrtSession: ${e.message}")
            }
        }
    }
}
