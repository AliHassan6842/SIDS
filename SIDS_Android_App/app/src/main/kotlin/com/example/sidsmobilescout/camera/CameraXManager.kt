package com.example.sidsmobilescout.camera

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * CameraX Manager managing camera lifecycle, 640x480 ResolutionSelector,
 * thermal governor, and AdaptiveFrameThrottler (5 FPS normal / 2 FPS thermal cap).
 *
 * Crucially, `throttler.tryAcquire()` runs BEFORE `imageProxy.toBitmap()`, ensuring that
 * skipped frames close their ImageProxy immediately with ZERO heap bitmap allocations.
 */
class CameraXManager(
    private val context: Context
) {
    private var cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SidsVisionDaemon").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageAnalysis: ImageAnalysis? = null
    val throttler = AdaptiveFrameThrottler(normalTargetFps = 5.0f, thermalThrottleFps = 2.0f)

    private val thermalListener: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        PowerManager.OnThermalStatusChangedListener { status ->
            throttler.updateThermalStatus(status)
        }
    } else null

    /**
     * Bind CameraX Preview and rate-limited ImageAnalysis to the given lifecycle owner and PreviewView.
     */
    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int = CameraSelector.LENS_FACING_BACK,
        onFrameBitmap: ((Bitmap) -> Unit)? = null,
        onError: ((Throwable) -> Unit)? = null
    ) {
        registerThermalGovernor()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                val provider = cameraProviderFuture.get()
                cameraProvider = provider

                val preview = Preview.Builder()
                    .build()
                    .also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                val cameraSelector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()

                provider.unbindAll()

                if (onFrameBitmap != null) {
                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()

                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()

                    analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                        val nowMs = SystemClock.elapsedRealtime()
                        if (!throttler.tryAcquire(nowMs)) {
                            // Fast-path drop: zero Bitmap allocation!
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val t0 = SystemClock.elapsedRealtime()
                        try {
                            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                            val bitmap = imageProxy.toBitmap()
                            imageProxy.close()
                            onFrameBitmap(bitmap)
                        } catch (e: Exception) {
                            Log.e(TAG, "Frame analysis exception", e)
                            try {
                                imageProxy.close()
                            } catch (_: Exception) {}
                        } finally {
                            val duration = SystemClock.elapsedRealtime() - t0
                            throttler.release(duration)
                        }
                    }
                    imageAnalysis = analysis
                    // Bind only Preview + ImageAnalysis (2 streams instead of 3) to reduce Camera HAL overhead
                    provider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, analysis)
                } else {
                    provider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
                }
            } catch (exc: Exception) {
                Log.e(TAG, "Use case binding failed", exc)
                onError?.invoke(exc)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun registerThermalGovernor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListener != null) {
            try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.addThermalStatusListener(
                    cameraExecutor,
                    thermalListener as PowerManager.OnThermalStatusChangedListener
                )
            } catch (_: Exception) {}
        }
    }

    private fun unregisterThermalGovernor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListener != null) {
            try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.removeThermalStatusListener(
                    thermalListener as PowerManager.OnThermalStatusChangedListener
                )
            } catch (_: Exception) {}
        }
    }

    /**
     * Stop and unbind all CameraX use cases.
     */
    fun stopCamera() {
        unregisterThermalGovernor()
        throttler.reset()
        try {
            cameraProvider?.unbindAll()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to unbind camera use cases", e)
        }
    }

    /**
     * Shutdown background executor.
     */
    fun shutdown() {
        stopCamera()
        cameraExecutor.shutdown()
    }

    companion object {
        private const val TAG = "CameraXManager"
    }
}
