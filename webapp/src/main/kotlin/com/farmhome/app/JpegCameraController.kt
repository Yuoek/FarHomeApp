package com.farmhome.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures the phone camera as a sequence of JPEG frames.
 *
 * Rendering and optional local inference then use exactly the same frame format
 * as IP/MJPEG cameras. Keeping only JPEG as the output also avoids maintaining a
 * second TextureView transform for the phone camera.
 */
class JpegCameraController(
    private val context: Context,
    private val lens: PhoneCameraLens,
    onStatus: (message: String, isError: Boolean) -> Unit,
    onFrame: (jpeg: ByteArray, sourceRotation: Int) -> Unit,
) : AutoCloseable {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraThread = HandlerThread("farm-device-camera").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private val framePending = AtomicBoolean(false)

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var sensorOrientation = 90
    private var lensFacing = CameraCharacteristics.LENS_FACING_BACK
    @Volatile
    private var closed = false
    @Volatile
    private var wantsPreview = false
    private var openingCamera = false
    @Volatile
    private var onStatus = onStatus
    @Volatile
    private var onFrame = onFrame

    fun updateCallbacks(
        onStatus: (message: String, isError: Boolean) -> Unit,
        onFrame: (jpeg: ByteArray, sourceRotation: Int) -> Unit,
    ) {
        this.onStatus = onStatus
        this.onFrame = onFrame
    }

    fun start() {
        if (closed) return
        wantsPreview = true
        cameraHandler.post { startCameraWhenReady() }
    }

    fun pause(onClosed: (() -> Unit)? = null) {
        wantsPreview = false
        cameraHandler.post {
            closeCameraNow()
            if (onClosed != null) mainHandler.post(onClosed)
        }
    }

    fun resume() {
        if (closed) return
        wantsPreview = true
        cameraHandler.post { startCameraWhenReady() }
    }

    override fun close() {
        if (closed) return
        closed = true
        wantsPreview = false
        cameraHandler.post { closeCameraNow() }
        cameraHandler.postDelayed({ cameraThread.quitSafely() }, 750L)
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun startCameraWhenReady() {
        if (closed || !wantsPreview || cameraDevice != null || openingCamera) return
        if (context.checkSelfPermission(Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            status("需要摄像头权限才能显示手机摄像头画面", true)
            return
        }

        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            val cameraIds = manager.cameraIdList
            if (cameraIds.isEmpty()) {
                status("未找到可用的手机摄像头", true)
                return
            }
            val requestedFacing = when (lens) {
                PhoneCameraLens.BACK -> CameraCharacteristics.LENS_FACING_BACK
                PhoneCameraLens.FRONT -> CameraCharacteristics.LENS_FACING_FRONT
            }
            val cameraId = cameraIds.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == requestedFacing
            } ?: run {
                status(
                    if (lens == PhoneCameraLens.FRONT) {
                        "未找到可用的前置摄像头"
                    } else {
                        "未找到可用的后置摄像头"
                    },
                    true,
                )
                return
            }
            val characteristics = manager.getCameraCharacteristics(cameraId)
            sensorOrientation =
                characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            lensFacing = characteristics.get(CameraCharacteristics.LENS_FACING)
                ?: CameraCharacteristics.LENS_FACING_BACK
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: throw IllegalStateException("手机摄像头不支持图像输出")
            val size = choosePreviewSize(map)
            imageReader?.close()
            imageReader = ImageReader.newInstance(
                size.width,
                size.height,
                ImageFormat.JPEG,
                2,
            ).apply {
                setOnImageAvailableListener({ reader -> onFrameAvailable(reader) }, cameraHandler)
            }
            status("正在打开手机摄像头…", false)
            openingCamera = true
            @Suppress("DEPRECATION")
            manager.openCamera(cameraId, cameraStateCallback, cameraHandler)
        } catch (error: Exception) {
            openingCamera = false
            status(error.message ?: "手机摄像头启动失败", true)
        }
    }

    private val cameraStateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            openingCamera = false
            if (closed || !wantsPreview) {
                camera.close()
                return
            }
            cameraDevice = camera
            createCaptureSession(camera)
        }

        override fun onDisconnected(camera: CameraDevice) {
            openingCamera = false
            camera.close()
            cameraDevice = null
            status("手机摄像头已断开", true)
        }

        override fun onError(camera: CameraDevice, error: Int) {
            openingCamera = false
            camera.close()
            cameraDevice = null
            status(cameraErrorMessage(error), true)
        }
    }

    private fun createCaptureSession(camera: CameraDevice) {
        val surface = imageReader?.surface ?: return
        try {
            camera.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null || closed || !wantsPreview) {
                            session.close()
                            return
                        }
                        captureSession = session
                        val request = camera.createCaptureRequest(
                            CameraDevice.TEMPLATE_PREVIEW,
                        ).apply {
                            addTarget(surface)
                            set(
                                CaptureRequest.CONTROL_AF_MODE,
                                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                            )
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        }
                        session.setRepeatingRequest(request.build(), null, cameraHandler)
                        status("手机摄像头视频在线", false)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        session.close()
                        status("无法建立手机摄像头预览", true)
                    }
                },
                cameraHandler,
            )
        } catch (error: Exception) {
            status(error.message ?: "无法建立手机摄像头预览", true)
        }
    }

    private fun onFrameAvailable(reader: ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        if (!framePending.compareAndSet(false, true)) {
            image.close()
            return
        }
        try {
            val buffer = image.planes.first().buffer
            if (buffer.remaining() <= 0) {
                framePending.set(false)
                return
            }
            val jpeg = ByteArray(buffer.remaining())
            buffer.get(jpeg)
            val rotation = frameRotation()
            val posted = mainHandler.post {
                try {
                    if (!closed && wantsPreview) onFrame(jpeg, rotation)
                } finally {
                    framePending.set(false)
                }
            }
            if (!posted) framePending.set(false)
        } catch (error: Exception) {
            framePending.set(false)
            status(error.message ?: "手机摄像头帧读取失败", true)
        } finally {
            image.close()
        }
    }

    private fun frameRotation(): Int {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val displayDegrees = when (windowManager.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return CameraDisplayRotation.clockwise(
            sensorOrientation = sensorOrientation,
            frontFacing = lensFacing == CameraCharacteristics.LENS_FACING_FRONT,
            displayRotationDegrees = displayDegrees,
        )
    }

    private fun choosePreviewSize(map: StreamConfigurationMap): Size {
        val jpegSizes = map.getOutputSizes(ImageFormat.JPEG).orEmpty().toList()
        val selected = CameraPreviewSizing.choose(
            jpegSizes.map { CameraFrameSize(it.width, it.height) },
        )
        return selected?.let { Size(it.width, it.height) } ?: Size(640, 480)
    }

    private fun closeCameraNow() {
        openingCamera = false
        try {
            captureSession?.stopRepeating()
        } catch (_: Exception) {
            // The session may already be closed.
        }
        captureSession?.close()
        captureSession = null
        cameraDevice?.close()
        cameraDevice = null
        imageReader?.close()
        imageReader = null
    }

    private fun cameraErrorMessage(error: Int): String = when (error) {
        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE,
        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE,
        -> "手机摄像头被其他应用或本机 IP 摄像头服务占用，请关闭该服务后重试本地摄像头"

        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> "手机摄像头已被系统禁用"
        CameraDevice.StateCallback.ERROR_CAMERA_DEVICE -> "手机摄像头发生硬件错误"
        CameraDevice.StateCallback.ERROR_CAMERA_SERVICE -> "手机摄像头服务暂时不可用"
        else -> "手机摄像头打开失败：$error"
    }

    private fun status(message: String, isError: Boolean) {
        mainHandler.post {
            if (!closed) onStatus(message, isError)
        }
    }
}
