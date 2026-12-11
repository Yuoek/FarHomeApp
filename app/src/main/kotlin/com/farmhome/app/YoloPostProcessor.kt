package com.farmhome.app

import kotlin.math.exp
import kotlin.math.max

data class RawYoloOutput(
    val values: FloatArray,
    val height: Int,
    val width: Int,
    val channels: Int,
)

data class YoloDetection(
    val classId: Int,
    val label: String,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val isPerson: Boolean get() = classId == PERSON_CLASS_ID
    val isPoultry: Boolean get() = classId in POULTRY_CLASS_IDS

    companion object {
        const val PERSON_CLASS_ID = 0
        val POULTRY_CLASS_IDS = setOf(14)
    }
}

data class DetectionInference(
    val detections: List<YoloDetection>,
    val inferenceMs: Long,
    val postprocessMs: Long,
) {
    val persons: Int get() = detections.count { it.isPerson }
    val poultry: Int get() = detections.count { it.isPoultry }
}

object YoloPostProcessor {
    private val anchors = arrayOf(
        arrayOf(floatArrayOf(10f, 13f), floatArrayOf(16f, 30f), floatArrayOf(33f, 23f)),
        arrayOf(floatArrayOf(30f, 61f), floatArrayOf(62f, 45f), floatArrayOf(59f, 119f)),
        arrayOf(floatArrayOf(116f, 90f), floatArrayOf(156f, 198f), floatArrayOf(373f, 326f)),
    )
    private val strides = intArrayOf(8, 16, 32)
    private val labels = arrayOf(
        "person", "bicycle", "car", "motorbike", "aeroplane", "bus", "train",
        "truck", "boat", "traffic light", "fire hydrant", "stop sign", "parking meter",
        "bench", "bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear",
        "zebra", "giraffe", "backpack", "umbrella", "handbag", "tie", "suitcase",
        "frisbee", "skis", "snowboard", "sports ball", "kite", "baseball bat",
        "baseball glove", "skateboard", "surfboard", "tennis racket", "bottle",
        "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
        "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut",
        "cake", "chair", "sofa", "pottedplant", "bed", "diningtable", "toilet",
        "tvmonitor", "laptop", "mouse", "remote", "keyboard", "cell phone",
        "microwave", "oven", "toaster", "sink", "refrigerator", "book", "clock",
        "vase", "scissors", "teddy bear", "hair drier", "toothbrush",
    )

    fun decode(
        outputs: List<RawYoloOutput>,
        inputSize: Int,
        confidenceThreshold: Float,
        iouThreshold: Float = 0.45f,
        maxDetections: Int = 80,
    ): List<YoloDetection> {
        require(inputSize > 0) { "inputSize must be positive" }
        require(confidenceThreshold in 0f..1f) { "confidenceThreshold must be in 0..1" }
        require(iouThreshold in 0f..1f) { "iouThreshold must be in 0..1" }

        val candidates = ArrayList<YoloDetection>()
        outputs.forEachIndexed { outputIndex, output ->
            val level = outputLevel(output.height, inputSize, outputIndex)
            val stride = strides[level]
            val levelAnchors = anchors[level]
            require(output.channels >= 85) { "YOLO output must contain 85 values per anchor" }
            val expectedChannels = 3 * 85
            require(output.channels >= expectedChannels) { "YOLO output must contain three anchors" }

            for (row in 0 until output.height) {
                for (column in 0 until output.width) {
                    for (anchor in 0..2) {
                        val offset = ((row * output.width + column) * output.channels) + anchor * 85
                        var bestClass = 0
                        var bestClassScore = output.values[offset + 5]
                        for (classId in 1 until 80) {
                            val score = output.values[offset + 5 + classId]
                            if (score > bestClassScore) {
                                bestClassScore = score
                                bestClass = classId
                            }
                        }
                        val confidence = sigmoid(output.values[offset + 4]) * sigmoid(bestClassScore)
                        if (confidence < confidenceThreshold) continue

                        val centerX = (sigmoid(output.values[offset]) * 2f - 0.5f + column) * stride
                        val centerY = (sigmoid(output.values[offset + 1]) * 2f - 0.5f + row) * stride
                        val width = square(sigmoid(output.values[offset + 2])) * 4f * levelAnchors[anchor][0]
                        val height = square(sigmoid(output.values[offset + 3])) * 4f * levelAnchors[anchor][1]
                        val left = ((centerX - width / 2f) / inputSize).coerceIn(0f, 1f)
                        val top = ((centerY - height / 2f) / inputSize).coerceIn(0f, 1f)
                        val right = ((centerX + width / 2f) / inputSize).coerceIn(0f, 1f)
                        val bottom = ((centerY + height / 2f) / inputSize).coerceIn(0f, 1f)
                        if (right - left < 0.002f || bottom - top < 0.002f) continue

                        candidates += YoloDetection(
                            classId = bestClass,
                            label = labels.getOrElse(bestClass) { "class $bestClass" },
                            confidence = confidence,
                            left = left,
                            top = top,
                            right = right,
                            bottom = bottom,
                        )
                    }
                }
            }
        }

        val selected = ArrayList<YoloDetection>(maxDetections)
        candidates.sortedByDescending { it.confidence }.forEach { candidate ->
            if (selected.none {
                    it.classId == candidate.classId &&
                        intersectionOverUnion(candidate, it) > iouThreshold
                }
            ) {
                selected += candidate
            }
        }
        return selected.take(maxDetections)
    }

    internal fun intersectionOverUnion(first: YoloDetection, second: YoloDetection): Float {
        val intersectionLeft = max(first.left, second.left)
        val intersectionTop = max(first.top, second.top)
        val intersectionRight = minOf(first.right, second.right)
        val intersectionBottom = minOf(first.bottom, second.bottom)
        val intersectionWidth = (intersectionRight - intersectionLeft).coerceAtLeast(0f)
        val intersectionHeight = (intersectionBottom - intersectionTop).coerceAtLeast(0f)
        val intersection = intersectionWidth * intersectionHeight
        val firstArea = (first.right - first.left) * (first.bottom - first.top)
        val secondArea = (second.right - second.left) * (second.bottom - second.top)
        val union = firstArea + secondArea - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    private fun outputLevel(height: Int, inputSize: Int, fallback: Int): Int =
        when (height) {
            inputSize / 8 -> 0
            inputSize / 16 -> 1
            inputSize / 32 -> 2
            else -> fallback.coerceIn(0, 2)
        }

    private fun sigmoid(value: Float): Float =
        if (value >= 0f) {
            1f / (1f + exp(-value))
        } else {
            val exponent = exp(value)
            exponent / (1f + exponent)
        }

    private fun square(value: Float): Float = value * value
}
