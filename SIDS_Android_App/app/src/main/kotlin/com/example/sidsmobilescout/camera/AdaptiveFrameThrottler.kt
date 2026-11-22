package com.example.sidsmobilescout.camera

import android.os.PowerManager
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Atomic, thermal-aware frame rate limiter for CameraX ImageAnalysis.
 *
 * Eliminates the 30-60 FPS coroutine livelock by holding an exclusive atomic lock across
 * the entire synchronous ONNX inference duration and enforcing an adaptive cooldown interval
 * (default 5.0 FPS normal, scaling down to 2.0 FPS under moderate/severe thermal stress).
 */
class AdaptiveFrameThrottler(
    private val normalTargetFps: Float = 5.0f,
    private val thermalThrottleFps: Float = 2.0f
) {
    private val isProcessing = AtomicBoolean(false)
    private val lastCompletedTimeMs = AtomicLong(0L)
    private val lastInferenceDurationMs = AtomicLong(120L)
    private val thermalStatus = AtomicInteger(PowerManager.THERMAL_STATUS_NONE)
    private val droppedFramesCount = AtomicLong(0L)
    private val processedFramesCount = AtomicLong(0L)

    /**
     * Updates the current device thermal status from PowerManager.OnThermalStatusChangedListener.
     */
    fun updateThermalStatus(status: Int) {
        thermalStatus.set(status)
    }

    /**
     * Computes minimum inter-frame interval in milliseconds based on thermal state and last inference latency.
     */
    fun currentMinIntervalMs(): Long {
        val activeFps = if (thermalStatus.get() >= PowerManager.THERMAL_STATUS_MODERATE) {
            thermalThrottleFps
        } else {
            normalTargetFps
        }
        val baseInterval = (1000.0f / activeFps.coerceAtLeast(0.5f)).toLong()
        val adaptiveCooldown = (lastInferenceDurationMs.get() * 1.15).toLong()
        return maxOf(baseInterval, adaptiveCooldown)
    }

    /**
     * Attempts to acquire the exclusive frame-processing lock.
     * Returns true ONLY if no inference is currently in-flight AND the adaptive cooldown has elapsed.
     */
    fun tryAcquire(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val elapsedSinceLast = nowMs - lastCompletedTimeMs.get()
        if (elapsedSinceLast < currentMinIntervalMs()) {
            droppedFramesCount.incrementAndGet()
            return false
        }
        val acquired = isProcessing.compareAndSet(false, true)
        if (!acquired) {
            droppedFramesCount.incrementAndGet()
        }
        return acquired
    }

    /**
     * Releases the exclusive frame-processing lock after inference finishes.
     */
    fun release(durationMs: Long, nowMs: Long = SystemClock.elapsedRealtime()) {
        lastInferenceDurationMs.set(durationMs.coerceAtLeast(10L))
        lastCompletedTimeMs.set(nowMs)
        processedFramesCount.incrementAndGet()
        isProcessing.set(false)
    }

    /**
     * Force-resets the lock (e.g. when stopping the camera or on exception).
     */
    fun reset() {
        isProcessing.set(false)
    }

    fun getProcessedFramesCount(): Long = processedFramesCount.get()
    fun getDroppedFramesCount(): Long = droppedFramesCount.get()
}
