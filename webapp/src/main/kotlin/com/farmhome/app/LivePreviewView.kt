package com.farmhome.app

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView

/**
 * A single display box for either a server MJPEG stream or the phone's Camera2
 * preview. Keeping both modes here prevents on-device detection from opening a
 * separate screen.
 */
class LivePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    private enum class Mode { NONE, MJPEG, DEVICE }

    private val mjpeg = MjpegView(context)
    private val status = TextView(context).apply {
        textSize = 11f
        setTextColor(Color.WHITE)
        setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
        background = context.rounded(Color.argb(180, 8, 28, 17), 18)
        visibility = GONE
    }
    private var mode = Mode.NONE
    private var controller: JpegCameraController? = null
    private var streamController: LocalStreamInferenceController? = null
    private var detectionListener: ((DeviceDetectionUpdate) -> Unit)? = null
    private var deviceStatusListener: ((String, Boolean) -> Unit)? = null
    private var deviceSourceRotation: Int? = null
    private var deviceLens: PhoneCameraLens? = null
    private var deviceInferenceEnabled = false
    private var streamSourceName = "视频流"
    private var streamConfidenceThreshold = 0.4f
    private var streamRequiredFrames = 3
    private var streamCooldownMillis = 8_000L
    private var streamRemoteDetector: ((ByteArray, Float) -> DetectionInference)? = null
    private var streamDetectionListener: ((DeviceDetectionUpdate) -> Unit)? = null
    private var streamStatusListener: ((String, Boolean) -> Unit)? = null
    private var sourceGeneration = 0

    var transformListener: (() -> Unit)? = null

    init {
        setBackgroundColor(Color.rgb(15, 24, 18))
        addView(mjpeg, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(
            status,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START
                setMargins(context.dp(10), context.dp(10), 0, 0)
            },
        )
        mjpeg.setOnClickListener { performClick() }
    }

    fun start(url: String) {
        startStream(url, InferenceMode.NONE)
    }

    fun startStream(
        url: String,
        inferenceMode: InferenceMode,
        sourceName: String = "视频流",
        directCamera: Camera? = null,
        confidenceThreshold: Float = 0.4f,
        requiredFrames: Int = 3,
        cooldownMillis: Long = 8_000L,
        remoteDetector: ((ByteArray, Float) -> DetectionInference)? = null,
        onUpdate: ((DeviceDetectionUpdate) -> Unit)? = null,
        onStatus: ((String, Boolean) -> Unit)? = null,
    ) {
        closeDeviceController()
        closeLocalStreamController()
        streamSourceName = sourceName
        streamConfidenceThreshold = confidenceThreshold
        streamRequiredFrames = requiredFrames
        streamCooldownMillis = cooldownMillis
        streamRemoteDetector = remoteDetector
        streamDetectionListener = onUpdate
        streamStatusListener = onStatus
        val token = sourceGeneration
        mode = Mode.MJPEG
        mjpeg.visibility = VISIBLE
        status.visibility = if (inferenceMode.isEnabled) VISIBLE else GONE
        mjpeg.setStatusListener { message, isError ->
            if (token == sourceGeneration && mode == Mode.MJPEG) {
                onStatus?.invoke(message, isError)
            }
        }
        if (inferenceMode.isEnabled) {
            status.text = "视频流已加载 · 正在启动 ${inferenceMode.name} YOLO…"
            streamController = LocalStreamInferenceController(
                context = context,
                confidenceThreshold = confidenceThreshold,
                requiredFrames = requiredFrames,
                cooldownMillis = cooldownMillis,
                inferenceMode = inferenceMode,
                remoteDetector = remoteDetector,
                sourceName = sourceName,
                onStatus = statusCallback@{ message, isError ->
                    if (token != sourceGeneration || mode != Mode.MJPEG) return@statusCallback
                    if (isError) mjpeg.setDetections(emptyList())
                    status.text = message
                    status.setTextColor(if (isError) Color.rgb(255, 184, 174) else Color.WHITE)
                    onStatus?.invoke(message, isError)
                },
                onUpdate = updateCallback@{ update ->
                    if (token != sourceGeneration || mode != Mode.MJPEG) return@updateCallback
                    onUpdate?.invoke(update)
                },
            )
            mjpeg.setFrameListener { jpeg ->
                streamController?.submitJpeg(jpeg) { detections, _ ->
                    if (token == sourceGeneration && mode == Mode.MJPEG) {
                        mjpeg.setDetections(detections)
                    }
                }
            }
        }
        if (token == sourceGeneration) mjpeg.start(url, directCamera)
    }

    fun startDeviceCamera(
        confidenceThreshold: Float,
        requiredFrames: Int,
        cooldownMillis: Long,
        inferenceMode: InferenceMode,
        lens: PhoneCameraLens,
        remoteDetector: ((ByteArray, Float) -> DetectionInference)? = null,
        onUpdate: (DeviceDetectionUpdate) -> Unit,
        onStatus: (String, Boolean) -> Unit,
    ) {
        if (deviceLens != null && deviceLens != lens) {
            closeDeviceController()
        }
        val token = if (mode == Mode.DEVICE) {
            sourceGeneration
        } else {
            ++sourceGeneration
        }
        mjpeg.stop()
        closeDeviceInference()
        deviceSourceRotation = null
        deviceLens = lens
        deviceInferenceEnabled = inferenceMode.isEnabled
        mode = Mode.DEVICE
        mjpeg.visibility = VISIBLE
        mjpeg.prepareDevicePreview(0)
        status.visibility = VISIBLE
        status.text = if (inferenceMode.isEnabled) {
            "正在准备手机 ${inferenceMode.name} YOLO…"
        } else {
            "正在准备手机摄像头…"
        }
        detectionListener = onUpdate
        deviceStatusListener = onStatus
        streamConfidenceThreshold = confidenceThreshold
        streamRequiredFrames = requiredFrames
        streamCooldownMillis = cooldownMillis
        streamRemoteDetector = remoteDetector
        if (inferenceMode.isEnabled) {
            streamController = LocalStreamInferenceController(
                context = context,
                confidenceThreshold = confidenceThreshold,
                requiredFrames = requiredFrames,
                cooldownMillis = cooldownMillis,
                inferenceMode = inferenceMode,
                remoteDetector = remoteDetector,
                sourceName = "手机摄像头",
                onStatus = statusCallback@{ message, isError ->
                    if (token != sourceGeneration || mode != Mode.DEVICE) return@statusCallback
                    if (isError) mjpeg.setDetections(emptyList())
                    showStatus(message, isError)
                    deviceStatusListener?.invoke(message, isError)
                },
                onUpdate = updateCallback@{ update ->
                    if (token != sourceGeneration || mode != Mode.DEVICE) return@updateCallback
                    detectionListener?.invoke(update)
                },
            )
        }
        val onCameraStatus: (String, Boolean) -> Unit = statusCallback@{ message, isError ->
            if (token != sourceGeneration || mode != Mode.DEVICE) return@statusCallback
            showStatus(message, isError)
            deviceStatusListener?.invoke(message, isError)
        }
        val onCameraFrame: (ByteArray, Int) -> Unit = frameCallback@{ jpeg, sourceRotation ->
            if (token != sourceGeneration || mode != Mode.DEVICE) return@frameCallback
            if (deviceSourceRotation != sourceRotation) {
                deviceSourceRotation = sourceRotation
                mjpeg.updateDeviceSourceRotation(sourceRotation)
            }
            mjpeg.submitDeviceFrame(jpeg)
            if (!deviceInferenceEnabled) status.visibility = GONE
            streamController?.submitJpeg(jpeg, sourceRotation) { detections, analyzedRotation ->
                if (token == sourceGeneration &&
                    mode == Mode.DEVICE &&
                    deviceSourceRotation == analyzedRotation
                ) {
                    mjpeg.setDetections(detections)
                }
            }
        }
        val active = controller?.also {
            it.updateCallbacks(onCameraStatus, onCameraFrame)
        } ?: JpegCameraController(
            context = context,
            lens = lens,
            onStatus = onCameraStatus,
            onFrame = onCameraFrame,
        ).also { controller = it }
        updateDeviceSettings(confidenceThreshold, requiredFrames, cooldownMillis)
        active.start()
    }

    fun updateDeviceSettings(
        confidenceThreshold: Float,
        requiredFrames: Int,
        cooldownMillis: Long,
    ) {
        streamConfidenceThreshold = confidenceThreshold
        streamRequiredFrames = requiredFrames
        streamCooldownMillis = cooldownMillis
        streamController?.updateSettings(confidenceThreshold, requiredFrames, cooldownMillis)
    }

    /**
     * Replaces only the JPEG consumer. The existing MJPEG connection or
     * Camera2 session remains untouched, so changing CPU/NPU/GPU never changes
     * or reconnects the selected video source.
     */
    fun updateInferenceMode(
        inferenceMode: InferenceMode,
        confidenceThreshold: Float,
        requiredFrames: Int,
        cooldownMillis: Long,
        remoteDetector: ((ByteArray, Float) -> DetectionInference)? = null,
        onUpdate: (DeviceDetectionUpdate) -> Unit,
        onStatus: (String, Boolean) -> Unit,
    ): Boolean {
        if (mode == Mode.NONE) return false
        streamConfidenceThreshold = confidenceThreshold
        streamRequiredFrames = requiredFrames
        streamCooldownMillis = cooldownMillis
        streamRemoteDetector = remoteDetector
        closeInferenceOnly()
        val token = sourceGeneration
        when (mode) {
            Mode.MJPEG -> {
                streamDetectionListener = onUpdate
                streamStatusListener = onStatus
                status.visibility = if (inferenceMode.isEnabled) VISIBLE else GONE
                if (inferenceMode.isEnabled) {
                    status.text = "视频流保持在线 · 正在启动 ${inferenceMode.name} YOLO…"
                    streamController = LocalStreamInferenceController(
                        context = context,
                        confidenceThreshold = confidenceThreshold,
                        requiredFrames = requiredFrames,
                        cooldownMillis = cooldownMillis,
                        inferenceMode = inferenceMode,
                        remoteDetector = remoteDetector,
                        sourceName = streamSourceName,
                        onStatus = statusCallback@{ message, isError ->
                            if (token != sourceGeneration || mode != Mode.MJPEG) {
                                return@statusCallback
                            }
                            if (isError) mjpeg.setDetections(emptyList())
                            showStatus(message, isError)
                            streamStatusListener?.invoke(message, isError)
                        },
                        onUpdate = updateCallback@{ update ->
                            if (token != sourceGeneration || mode != Mode.MJPEG) {
                                return@updateCallback
                            }
                            streamDetectionListener?.invoke(update)
                        },
                    )
                    mjpeg.setFrameListener { jpeg ->
                        streamController?.submitJpeg(jpeg) { detections, _ ->
                            if (token == sourceGeneration && mode == Mode.MJPEG) {
                                mjpeg.setDetections(detections)
                            }
                        }
                    }
                }
            }
            Mode.DEVICE -> {
                deviceInferenceEnabled = inferenceMode.isEnabled
                detectionListener = onUpdate
                deviceStatusListener = onStatus
                status.visibility = if (inferenceMode.isEnabled) VISIBLE else GONE
                if (inferenceMode.isEnabled) {
                    status.text = "手机摄像头保持在线 · 正在启动 ${inferenceMode.name} YOLO…"
                    streamController = LocalStreamInferenceController(
                        context = context,
                        confidenceThreshold = confidenceThreshold,
                        requiredFrames = requiredFrames,
                        cooldownMillis = cooldownMillis,
                        inferenceMode = inferenceMode,
                        remoteDetector = remoteDetector,
                        sourceName = "手机摄像头",
                        onStatus = statusCallback@{ message, isError ->
                            if (token != sourceGeneration || mode != Mode.DEVICE) {
                                return@statusCallback
                            }
                            if (isError) mjpeg.setDetections(emptyList())
                            showStatus(message, isError)
                            deviceStatusListener?.invoke(message, isError)
                        },
                        onUpdate = updateCallback@{ update ->
                            if (token != sourceGeneration || mode != Mode.DEVICE) {
                                return@updateCallback
                            }
                            detectionListener?.invoke(update)
                        },
                    )
                } else {
                    deviceStatusListener?.invoke("手机摄像头视频在线", false)
                }
            }
            Mode.NONE -> return false
        }
        return true
    }

    fun pauseDeviceCamera(onClosed: (() -> Unit)? = null) {
        if (mode == Mode.DEVICE) controller?.pause(onClosed)
    }

    fun resumeDeviceCamera() {
        if (mode == Mode.DEVICE) controller?.resume()
    }

    fun stop() {
        mode = Mode.NONE
        mjpeg.stop()
        closeDeviceController()
        closeLocalStreamController()
    }

    fun setZoom(value: Float) {
        mjpeg.setZoom(value)
        notifyTransform()
    }

    fun resetTransform() {
        mjpeg.resetTransform()
        notifyTransform()
    }

    fun rotate() {
        mjpeg.rotate()
        notifyTransform()
    }

    fun mirror() {
        mjpeg.mirror()
        notifyTransform()
    }

    fun toggleFit() {
        mjpeg.toggleFit()
        notifyTransform()
    }

    val isFill: Boolean get() = mjpeg.isFill

    val zoomPercent: Int get() = mjpeg.zoomPercent

    private fun notifyTransform() {
        transformListener?.invoke()
    }

    private fun closeDeviceController() {
        sourceGeneration++
        detectionListener = null
        deviceStatusListener = null
        deviceSourceRotation = null
        deviceLens = null
        controller?.close()
        controller = null
    }

    private fun closeLocalStreamController() {
        mjpeg.setFrameListener(null)
        mjpeg.setStatusListener(null)
        mjpeg.setDetections(emptyList())
        streamController?.close()
        streamController = null
        status.visibility = GONE
    }

    private fun closeDeviceInference() {
        streamController?.close()
        streamController = null
        mjpeg.setDetections(emptyList())
        mjpeg.setFrameListener(null)
    }

    private fun closeInferenceOnly() {
        streamController?.close()
        streamController = null
        mjpeg.setFrameListener(null)
        mjpeg.setDetections(emptyList())
    }

    private fun showStatus(message: String, isError: Boolean) {
        status.visibility = VISIBLE
        status.text = message
        status.setTextColor(if (isError) Color.rgb(255, 184, 174) else Color.WHITE)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
    }
}
