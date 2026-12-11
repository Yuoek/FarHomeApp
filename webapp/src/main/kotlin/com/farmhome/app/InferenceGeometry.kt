package com.farmhome.app

import kotlin.math.min

/**
 * Maps normalized YOLO coordinates from the padded square network input back
 * to the original camera frame. The source image is letterboxed rather than
 * stretched, so people keep their real proportions during inference.
 */
data class InferenceInputGeometry(
    val inputSize: Int,
    val sourceWidth: Int,
    val sourceHeight: Int,
) {
    init {
        require(inputSize > 0) { "inputSize must be positive" }
        require(sourceWidth > 0 && sourceHeight > 0) { "source dimensions must be positive" }
    }

    val scale: Float = min(
        inputSize.toFloat() / sourceWidth,
        inputSize.toFloat() / sourceHeight,
    )
    val contentWidth: Float = sourceWidth * scale
    val contentHeight: Float = sourceHeight * scale
    val offsetX: Float = (inputSize - contentWidth) / 2f
    val offsetY: Float = (inputSize - contentHeight) / 2f
    private val paddingColor: Int = 114

    fun padColor(): Int = paddingColor

    fun contentLeft(): Float = offsetX

    fun contentTop(): Float = offsetY

    fun contentRight(): Float = offsetX + contentWidth

    fun contentBottom(): Float = offsetY + contentHeight

    fun toSource(detection: YoloDetection): YoloDetection = detection.copy(
        left = mapX(detection.left),
        top = mapY(detection.top),
        right = mapX(detection.right),
        bottom = mapY(detection.bottom),
    )

    fun toSource(detections: List<YoloDetection>): List<YoloDetection> =
        detections.map(::toSource)

    private fun mapX(value: Float): Float =
        ((value * inputSize - offsetX) / scale / sourceWidth).coerceIn(0f, 1f)

    private fun mapY(value: Float): Float =
        ((value * inputSize - offsetY) / scale / sourceHeight).coerceIn(0f, 1f)
}
