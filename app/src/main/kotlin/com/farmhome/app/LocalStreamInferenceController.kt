package com.farmhome.app

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Consumes JPEG frames from the video view and runs YOLO independently. The
 * stream view never waits for inference, and disabling inference leaves the
 * same video connection running.
 */
class LocalStreamInferenceController(
    private val context: Context,
    confidenceThreshold: Float,
    requiredFrames: Int,
    cooldownMillis: Long,
    private val inferenceMode: InferenceMode = InferenceMode.CPU,
    private val remoteDetector: ((ByteArray, Float) -> DetectionInference)? = null,
    private val sourceName: String = "视频流",
    private val onStatus: (String, Boolean) -> Unit,
    private val onUpdate: (DeviceDetectionUpdate) -> Unit,
) : AutoCloseable {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private var detector: OnDeviceYoloDetector? = null
    private var debouncer = OnDeviceDebouncer(requiredFrames, cooldownMillis)
    private var confidence = confidenceThreshold.coerceIn(0.1f, 0.95f)
    private var lastAnalysisAt = 0L
    private var framesAnalyzed = 0L
    private var startedAtElapsed = 0L
    private var lastStatusAt = 0L
    @Volatile private var closed = false

    fun submitJpeg(
        jpeg: ByteArray,
        sourceRotation: Int = 0,
        detections: (List<YoloDetection>, Int) -> Unit,
    ) {
        if (closed || !busy.compareAndSet(false, true)) return
        val payload = jpeg.copyOf()
        val analyzedRotation = sourceRotation
        try {
            worker.execute {
                var bitmap: android.graphics.Bitmap? = null
                try {
                    val result = if (inferenceMode.isRemote) {
                        val remote = remoteDetector
                            ?: error("远端推理节点尚未连接")
                        remote(payload, confidence)
                    } else {
                        bitmap = BitmapFactory.decodeByteArray(payload, 0, payload.size)
                            ?: return@execute
                        if (closed) return@execute
                        val activeDetector = detector ?: OnDeviceYoloDetector(context, confidence)
                            .also { detector = it }
                        activeDetector.detect(bitmap, confidence)
                    }
                    val now = SystemClock.elapsedRealtime()
                    val previous = lastAnalysisAt
                    lastAnalysisAt = now
                    if (startedAtElapsed == 0L) startedAtElapsed = now
                    framesAnalyzed += 1
                    val debounce = debouncer.onFrame(result.persons, now)
                    val snapshot = if (debounce.triggered) {
                        if (bitmap == null) {
                            bitmap = BitmapFactory.decodeByteArray(
                                payload,
                                0,
                                payload.size,
                            )
                        }
                        AlarmSnapshots.save(context, bitmap, result)
                    } else {
                        null
                    }
                    val fps = if (previous == 0L) {
                        0.0
                    } else {
                        1_000.0 / (now - previous).coerceAtLeast(1L)
                    }
                    val update = DeviceDetectionUpdate(
                        inference = result,
                        consecutiveFrames = debounce.consecutiveFrames,
                        requiredFrames = debouncer.requiredFrames,
                        fps = fps,
                        framesAnalyzed = framesAnalyzed,
                        startedAtElapsed = startedAtElapsed,
                        snapshot = snapshot,
                    )
                    mainHandler.post {
                        if (!closed) {
                            detections(result.detections, analyzedRotation)
                            onUpdate(update)
                        }
                    }
                    if (now - lastStatusAt >= 5_000L) {
                        lastStatusAt = now
                        mainHandler.post {
                            if (!closed) {
                                onStatus(
                                    "${sourceName}在线 · ${inferenceMode.name} YOLO 推理中",
                                    false,
                                )
                            }
                        }
                    }
                } catch (error: Throwable) {
                    mainHandler.post {
                        if (!closed) onStatus(error.message ?: "CPU YOLO 推理失败", true)
                    }
                } finally {
                    bitmap?.recycle()
                    busy.set(false)
                }
            }
        } catch (_: RejectedExecutionException) {
            busy.set(false)
        }
    }

    fun updateSettings(
        confidenceThreshold: Float,
        requiredFrames: Int,
        cooldownMillis: Long,
    ) {
        if (closed) return
        confidence = confidenceThreshold.coerceIn(0.1f, 0.95f)
        try {
            worker.execute {
                debouncer = OnDeviceDebouncer(
                    requiredFrames.coerceIn(1, 10),
                    cooldownMillis.coerceIn(2_000L, 60_000L),
                )
            }
        } catch (_: RejectedExecutionException) {
            busy.set(false)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        val activeDetector = detector
        detector = null
        try {
            worker.execute { activeDetector?.close() }
        } catch (_: RejectedExecutionException) {
            activeDetector?.close()
        }
        worker.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
    }
}
