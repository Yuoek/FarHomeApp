package com.farmhome.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

class MjpegView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val api: ApiClient? = (context.applicationContext as? FarmApplication)?.apiClient
    private var frameWorker = newFrameWorker()
    private val frameBusy = AtomicBoolean(false)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(220, 230, 220)
        textSize = 15f * resources.displayMetrics.scaledDensity
        typeface = Typeface.create("sans", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                scale = (scale * detector.scaleFactor).coerceIn(0.5f, 3f)
                notifyTransform()
                invalidate()
                return true
            }
        },
    )

    @Volatile private var frame: Bitmap? = null
    @Volatile private var detections: List<YoloDetection> = emptyList()
    @Volatile private var frameListener: ((ByteArray) -> Unit)? = null
    @Volatile private var statusListener: ((String, Boolean) -> Unit)? = null
    @Volatile private var running = false
    @Volatile private var acceptingFrames = false
    private var streamThread: Thread? = null
    private var connection: java.net.HttpURLConnection? = null
    private var generation = 0
    private var streamUrl = ""
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private var rotation = 0
    private var sourceRotation = 0
    private var mirrored = false
    private var fillMode = false
    private var previousX = 0f
    private var previousY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var lastError = "正在等待监控画面"
    private var lastFrameCallbackAt = 0L
    private val detectionBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val frameMatrix = Matrix()
    private val sourceBox = RectF()
    private val detectionBox = RectF()
    private val detectionTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18f
        typeface = Typeface.create("sans", Typeface.BOLD)
    }

    var transformListener: (() -> Unit)? = null

    init {
        setBackgroundColor(Color.rgb(15, 24, 18))
    }

    fun start(url: String, directCamera: Camera? = null) {
        if (url == streamUrl && running) return
        stop()
        streamUrl = url
        running = true
        acceptingFrames = true
        sourceRotation = 0
        lastError = "正在连接监控画面"
        val token = ++generation
        if (url.isBlank() || (directCamera == null && api == null)) {
            running = false
            invalidate()
            return
        }
        streamThread = Thread {
            var retryDelay = 800L
            while (running && token == generation) {
                val extractor = JpegFrameExtractor()
                var streamConnection: java.net.HttpURLConnection? = null
                try {
                    streamConnection = if (directCamera != null) {
                        DirectCameraClient.openStream(directCamera)
                    } else {
                        api!!.openStream(url)
                    }
                    connection = streamConnection
                    retryDelay = 800L
                    val stream = streamConnection.inputStream
                    val buffer = ByteArray(32 * 1024)
                    var reportedOnline = false
                    while (running && token == generation) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        extractor.feed(buffer, 0, count).forEach { jpeg ->
                            if (!reportedOnline) {
                                reportedOnline = true
                                notifyStatus(
                                    token,
                                    if (directCamera != null) "同网段直连在线" else "视频流在线",
                                    false,
                                )
                            }
                            submitFrame(jpeg, token)
                        }
                    }
                } catch (error: Exception) {
                    lastError = error.message ?: "监控画面连接失败"
                    notifyStatus(
                        token,
                        if (directCamera != null) {
                            "同网段直连失败：$lastError"
                        } else {
                            "视频流连接失败：$lastError"
                        },
                        true,
                    )
                    postInvalidateOnAnimation()
                } finally {
                    try {
                        streamConnection?.disconnect()
                    } catch (_: Exception) {
                        // The connection may already be closed by stop().
                    }
                    if (connection === streamConnection) connection = null
                }
                if (running && token == generation) {
                    SystemClock.sleep(retryDelay)
                    retryDelay = min(10_000L, retryDelay * 2)
                }
            }
        }.apply {
            name = "farm-mjpeg"
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        acceptingFrames = false
        generation++
        streamUrl = ""
        statusListener = null
        detections = emptyList()
        frame?.recycle()
        frame = null
        invalidate()
        val activeConnection = connection
        connection = null
        if (activeConnection != null) {
            // HttpsURLConnection.disconnect() may block on a live TLS MJPEG
            // socket. Never wait for it on the UI thread during page changes.
            Thread {
                try {
                    activeConnection.disconnect()
                } catch (_: Exception) {
                    // Ignore a connection that has already been closed.
                }
            }.apply {
                name = "farm-mjpeg-disconnect"
                isDaemon = true
                start()
            }
        }
    }

    /**
     * Uses the same JPEG decode and Canvas renderer for the phone camera that is
     * used for server MJPEG streams. [sourceRotation] only describes the sensor
     * orientation; user rotation, mirroring, zoom and fill remain shared.
     */
    fun prepareDevicePreview(sourceRotation: Int) {
        stop()
        updateDeviceSourceRotation(sourceRotation)
        acceptingFrames = true
        lastError = "正在准备手机摄像头…"
        invalidate()
    }

    /**
     * A sensor rotation refresh must not invalidate an in-flight JPEG. Camera
     * frames can arrive while the display reports a transient rotation; keeping
     * the same generation prevents otherwise valid frames from being dropped.
     */
    fun updateDeviceSourceRotation(sourceRotation: Int) {
        this.sourceRotation = normalizeRotation(sourceRotation)
        invalidate()
    }

    fun submitDeviceFrame(jpeg: ByteArray) {
        submitFrame(jpeg, generation)
    }

    private fun submitFrame(jpeg: ByteArray, token: Int) {
        if (!acceptingFrames || token != generation) return
        if (!frameBusy.compareAndSet(false, true)) return
        try {
            worker().execute {
                try {
                    if (!acceptingFrames || token != generation) return@execute
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastFrameCallbackAt >= 250L) {
                        lastFrameCallbackAt = now
                        frameListener?.invoke(jpeg)
                    }
                    val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                        ?: return@execute
                    post {
                        if (!acceptingFrames || token != generation) {
                            decoded.recycle()
                            return@post
                        }
                        val old = frame
                        frame = decoded
                        lastError = ""
                        old?.recycle()
                        invalidate()
                    }
                } finally {
                    frameBusy.set(false)
                }
            }
        } catch (_: RejectedExecutionException) {
            frameBusy.set(false)
            // The view is being detached and no longer accepts frames.
        }
    }

    fun setZoom(value: Float) {
        scale = value.coerceIn(0.5f, 3f)
        notifyTransform()
        invalidate()
    }

    fun resetTransform() {
        scale = 1f
        offsetX = 0f
        offsetY = 0f
        rotation = 0
        mirrored = false
        notifyTransform()
        invalidate()
    }

    fun rotate() {
        rotation = (rotation + 90) % 360
        notifyTransform()
        invalidate()
    }

    fun mirror() {
        mirrored = !mirrored
        notifyTransform()
        invalidate()
    }

    fun toggleFit() {
        fillMode = !fillMode
        notifyTransform()
        invalidate()
    }

    val isFill: Boolean get() = fillMode
    val zoomPercent: Int get() = (scale * 100).toInt()

    fun setFrameListener(listener: ((ByteArray) -> Unit)?) {
        frameListener = listener
        lastFrameCallbackAt = 0L
    }

    fun setStatusListener(listener: ((String, Boolean) -> Unit)?) {
        statusListener = listener
    }

    private fun notifyStatus(token: Int, message: String, isError: Boolean) {
        post {
            if (PreviewStatusPolicy.shouldDeliver(running, token, generation)) {
                statusListener?.invoke(message, isError)
            }
        }
    }

    fun setDetections(value: List<YoloDetection>) {
        detections = value
        postInvalidateOnAnimation()
    }

    private fun notifyTransform() {
        transformListener?.invoke()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                previousX = event.x
                previousY = event.y
                downX = event.x
                downY = event.y
                dragging = true
                isClickable = true
            }
            MotionEvent.ACTION_MOVE -> if (dragging && !scaleDetector.isInProgress) {
                offsetX += event.x - previousX
                offsetY += event.y - previousY
                previousX = event.x
                previousY = event.y
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                dragging = false
                if (kotlin.math.hypot(event.x - downX, event.y - downY) <
                    android.view.ViewConfiguration.get(context).scaledTouchSlop
                ) {
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = frame
        if (bitmap == null || bitmap.isRecycled) {
            val message = lastError.ifBlank { "正在等待监控画面" }
            val horizontalPadding = context.dp(22).toFloat()
            val lines = wrapErrorLines(
                message,
                (width - horizontalPadding * 2f).coerceAtLeast(1f),
            )
            val lineHeight = emptyPaint.textSize * 1.45f
            val firstY = height / 2f - (lines.size - 1) * lineHeight / 2f
            lines.forEachIndexed { index, line ->
                canvas.drawText(line, width / 2f, firstY + index * lineHeight, emptyPaint)
            }
            return
        }
        val displayRotation = normalizeRotation(sourceRotation + rotation)
        val baseScale = PreviewGeometry.calculateScale(
            viewWidth = width,
            viewHeight = height,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            sourceRotation = displayRotation,
            fill = fillMode,
        )
        frameMatrix.reset()
        frameMatrix.postTranslate(-bitmap.width / 2f, -bitmap.height / 2f)
        frameMatrix.postScale(
            baseScale * scale * if (mirrored) -1f else 1f,
            baseScale * scale,
        )
        frameMatrix.postRotate(displayRotation.toFloat())
        frameMatrix.postTranslate(width / 2f + offsetX, height / 2f + offsetY)
        canvas.drawBitmap(bitmap, frameMatrix, paint)
        detections.forEach { detection ->
            detectionBoxPaint.color =
                if (detection.isPerson) Color.rgb(232, 74, 58) else Color.rgb(76, 177, 112)
            sourceBox.set(
                detection.left * bitmap.width,
                detection.top * bitmap.height,
                detection.right * bitmap.width,
                detection.bottom * bitmap.height,
            )
            frameMatrix.mapRect(detectionBox, sourceBox)
            canvas.drawRect(detectionBox, detectionBoxPaint)
            val label = "${detection.label} ${(detection.confidence * 100).toInt()}%"
            val labelWidth = detectionTextPaint.measureText(label)
            val textX = (detectionBox.left + 4f)
                .coerceIn(3f, (width - labelWidth - 3f).coerceAtLeast(3f))
            val textY = (detectionBox.top - 7f)
                .coerceIn(detectionTextPaint.textSize + 3f, height - 3f)
            detectionTextPaint.color = Color.WHITE
            canvas.drawText(label, textX, textY, detectionTextPaint)
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        frame?.recycle()
        frame = null
        frameWorker.shutdownNow()
        super.onDetachedFromWindow()
    }

    private fun wrapErrorLines(value: String, maxWidth: Float): List<String> {
        val normalized = value.replace("\n", " ").trim()
        if (normalized.isEmpty()) return listOf("正在等待监控画面")
        val lines = mutableListOf<String>()
        val current = StringBuilder()
        normalized.forEach { character ->
            val candidate = current.toString() + character
            if (current.isNotEmpty() && emptyPaint.measureText(candidate) > maxWidth) {
                lines += current.toString()
                current.setLength(0)
            }
            current.append(character)
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines
    }

    private fun normalizeRotation(value: Int): Int = ((value % 360) + 360) % 360

    @Synchronized
    private fun worker(): ExecutorService {
        if (frameWorker.isShutdown) frameWorker = newFrameWorker()
        return frameWorker
    }

    private fun newFrameWorker(): ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "farm-preview-frame").apply { isDaemon = true }
        }
}

interface ApiClientProvider {
    fun apiClientProvider(): ApiClient
}

open class FarmApplication : android.app.Application(), ApiClientProvider {
    lateinit var preferences: Preferences
    lateinit var apiClient: ApiClient

    override fun onCreate() {
        super.onCreate()
        preferences = Preferences(this)
        apiClient = ApiClient(preferences)
        apiClient.startup()
    }

    override fun apiClientProvider(): ApiClient = apiClient
}
