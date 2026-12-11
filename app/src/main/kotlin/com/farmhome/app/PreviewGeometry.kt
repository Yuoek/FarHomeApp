package com.farmhome.app

import kotlin.math.abs

data class CameraFrameSize(
    val width: Int,
    val height: Int,
) {
    val area: Long = width.toLong() * height.toLong()
    val shortSide: Int = minOf(width, height)
    val longSide: Int = maxOf(width, height)
}

/**
 * Camera2 often exposes both 16:9 and 4:3 outputs. Prefer a supported 16:9
 * size so the phone preview has the same source ratio as common MJPEG/IP
 * streams. Devices without a 16:9 output still receive the best-size fallback.
 */
object CameraPreviewSizing {
    private const val TARGET_NUMERATOR = 16f
    private const val TARGET_DENOMINATOR = 9f
    private const val ASPECT_TOLERANCE = 0.02f
    private const val MAX_PIXELS = 1_200_000L

    fun choose(candidates: List<CameraFrameSize>): CameraFrameSize? {
        val valid = candidates.filter {
            it.width > 0 && it.height > 0 && it.area <= MAX_PIXELS
        }
        return valid
            .filter(::isSixteenByNine)
            .maxByOrNull { it.area }
            ?: valid.maxByOrNull { it.area }
            ?: candidates.filter { it.width > 0 && it.height > 0 }
                .minByOrNull { it.area }
    }

    private fun isSixteenByNine(size: CameraFrameSize): Boolean {
        val aspect = size.longSide.toFloat() / size.shortSide.toFloat()
        return abs(aspect - TARGET_NUMERATOR / TARGET_DENOMINATOR) <= ASPECT_TOLERANCE
    }
}

object CameraDisplayRotation {
    fun clockwise(
        sensorOrientation: Int,
        frontFacing: Boolean,
        displayRotationDegrees: Int,
    ): Int {
        val sensor = normalize(sensorOrientation)
        val display = normalize(displayRotationDegrees)
        return if (frontFacing) {
            (sensor + display) % 360
        } else {
            (sensor - display + 360) % 360
        }
    }

    private fun normalize(value: Int): Int = ((value % 360) + 360) % 360
}

/**
 * Geometry shared by the Camera2 preview and its unit tests. The source is
 * rotated before fitting, so a portrait display never stretches a landscape
 * sensor buffer.
 */
data class PreviewGeometry(
    val viewWidth: Int,
    val viewHeight: Int,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val sourceRotation: Int,
    val fill: Boolean,
) {
    val normalizedRotation: Int = ((sourceRotation % 360) + 360) % 360
    val quarterTurn: Boolean = normalizedRotation == 90 || normalizedRotation == 270
    val rotatedSourceWidth: Int = if (quarterTurn) sourceHeight else sourceWidth
    val rotatedSourceHeight: Int = if (quarterTurn) sourceWidth else sourceHeight
    val scale: Float = calculateScale(
        viewWidth = viewWidth,
        viewHeight = viewHeight,
        sourceWidth = sourceWidth,
        sourceHeight = sourceHeight,
        sourceRotation = sourceRotation,
        fill = fill,
    )
    val frameWidth: Float = rotatedSourceWidth * scale
    val frameHeight: Float = rotatedSourceHeight * scale

    companion object {
        fun calculateScale(
            viewWidth: Int,
            viewHeight: Int,
            sourceWidth: Int,
            sourceHeight: Int,
            sourceRotation: Int,
            fill: Boolean,
        ): Float {
            val normalized = ((sourceRotation % 360) + 360) % 360
            val rotatedWidth = if (normalized == 90 || normalized == 270) {
                sourceHeight
            } else {
                sourceWidth
            }
            val rotatedHeight = if (normalized == 90 || normalized == 270) {
                sourceWidth
            } else {
                sourceHeight
            }
            return if (fill) {
                maxOf(
                    viewWidth.toFloat() / rotatedWidth.coerceAtLeast(1),
                    viewHeight.toFloat() / rotatedHeight.coerceAtLeast(1),
                )
            } else {
                minOf(
                    viewWidth.toFloat() / rotatedWidth.coerceAtLeast(1),
                    viewHeight.toFloat() / rotatedHeight.coerceAtLeast(1),
                )
            }
        }
    }
}
