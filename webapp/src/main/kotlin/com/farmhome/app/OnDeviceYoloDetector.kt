package com.farmhome.app

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.roundToInt

private data class TensorQuantization(
    val scale: Float,
    val zeroPoint: Int,
)

class OnDeviceYoloDetector(
    context: Context,
    private val confidenceThreshold: Float = 0.4f,
) : AutoCloseable {
    private val interpreter: Interpreter
    private val inputSpec: InputSpec
    private val outputSpecs: List<OutputSpec>

    val inputSize: Int

    init {
        val options = Interpreter.Options()
            .setNumThreads(4)
            .setUseXNNPACK(true)
        interpreter = Interpreter(loadModel(context), options)

        val inputTensor = interpreter.getInputTensor(0)
        val inputShape = inputTensor.shape()
        require(inputShape.size == 4) { "不支持的模型输入形状：${inputShape.contentToString()}" }
        val batch = inputShape[0]
        require(batch == 1) { "模型 batch 必须为 1" }
        inputSpec = if (inputShape[3] == 3) {
            InputSpec(
                height = inputShape[1],
                width = inputShape[2],
                dataType = inputTensor.dataType(),
                quantization = inputTensor.tensorQuantization(),
                channelLast = true,
            )
        } else {
            require(inputShape[1] == 3) { "模型输入必须为 NHWC 或 NCHW 三通道图像" }
            InputSpec(
                height = inputShape[2],
                width = inputShape[3],
                dataType = inputTensor.dataType(),
                quantization = inputTensor.tensorQuantization(),
                channelLast = false,
            )
        }
        require(inputSpec.height == inputSpec.width) { "YOLO 输入必须为正方形" }
        inputSize = inputSpec.height

        outputSpecs = interpreter.outputTensorIndices().map { index ->
            val tensor = interpreter.getOutputTensor(index)
            val shape = tensor.shape()
            require(shape.size == 4 && shape[0] == 1) {
                "不支持的 YOLO 输出形状：${shape.contentToString()}"
            }
            OutputSpec(
                index = index,
                shape = shape,
                dataType = tensor.dataType(),
                quantization = tensor.tensorQuantization(),
            )
        }
    }

    @Synchronized
    fun detect(bitmap: Bitmap, threshold: Float = confidenceThreshold): DetectionInference {
        val started = System.currentTimeMillis()
        val geometry = InferenceInputGeometry(
            inputSize = inputSize,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
        )
        val input = prepareInput(bitmap, geometry)
        val outputBuffers = outputSpecs.associate { spec ->
            spec.index to ByteBuffer.allocateDirect(spec.elementCount * spec.bytesPerElement)
                .order(ByteOrder.nativeOrder())
        }
        val outputArguments: Map<Int, Any> = outputBuffers.mapValues { it.value as Any }
        interpreter.runForMultipleInputsOutputs(
            arrayOf<Any>(input),
            outputArguments,
        )
        val inferenceFinished = System.currentTimeMillis()
        val outputs = outputSpecs.map { spec ->
            val shape = spec.shape
            RawYoloOutput(
                values = readOutput(outputBuffers.getValue(spec.index), spec),
                height = shape[1],
                width = shape[2],
                channels = shape[3],
            )
        }
        val decoded = YoloPostProcessor.decode(
            outputs = outputs,
            inputSize = inputSize,
            confidenceThreshold = threshold.coerceIn(0.1f, 0.95f),
        )
        val detections = geometry.toSource(decoded)
        return DetectionInference(
            detections = detections,
            inferenceMs = inferenceFinished - started,
            postprocessMs = System.currentTimeMillis() - inferenceFinished,
        )
    }

    override fun close() {
        interpreter.close()
    }

    private fun prepareInput(source: Bitmap, geometry: InferenceInputGeometry): ByteBuffer {
        val resized = Bitmap.createBitmap(
            inputSpec.width,
            inputSpec.height,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(resized)
        canvas.drawColor(
            Color.rgb(
                geometry.padColor(),
                geometry.padColor(),
                geometry.padColor(),
            ),
        )
        val target = RectF(
            geometry.contentLeft(),
            geometry.contentTop(),
            geometry.contentRight(),
            geometry.contentBottom(),
        )
        canvas.drawBitmap(
            source,
            null,
            target,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
        val pixels = IntArray(inputSpec.width * inputSpec.height)
        resized.getPixels(
            pixels,
            0,
            inputSpec.width,
            0,
            0,
            inputSpec.width,
            inputSpec.height,
        )
        resized.recycle()

        val buffer = ByteBuffer.allocateDirect(
            inputSpec.width * inputSpec.height * 3 * inputSpec.bytesPerElement,
        ).order(ByteOrder.nativeOrder())
        if (inputSpec.channelLast) {
            for (row in 0 until inputSpec.height) {
                for (column in 0 until inputSpec.width) {
                    val pixel = pixels[row * inputSpec.width + column]
                    putChannel(buffer, (pixel shr 16) and 0xFF)
                    putChannel(buffer, (pixel shr 8) and 0xFF)
                    putChannel(buffer, pixel and 0xFF)
                }
            }
        } else {
            for (channel in 0..2) {
                val shift = when (channel) {
                    0 -> 16
                    1 -> 8
                    else -> 0
                }
                for (pixel in pixels) {
                    putChannel(buffer, (pixel shr shift) and 0xFF)
                }
            }
        }
        buffer.rewind()
        return buffer
    }

    private fun putChannel(buffer: ByteBuffer, value: Int) {
        when (inputSpec.dataType) {
            DataType.FLOAT32 -> buffer.putFloat(value / 255f)
            DataType.UINT8 -> buffer.put(value.toByte())
            DataType.INT8 -> {
                val quantized = quantize(value / 255f, inputSpec.quantization.scale, inputSpec.quantization.zeroPoint)
                buffer.put(quantized)
            }
            else -> throw IllegalArgumentException("不支持的模型输入类型：${inputSpec.dataType}")
        }
    }

    private fun readOutput(buffer: ByteBuffer, spec: OutputSpec): FloatArray {
        buffer.rewind()
        val result = FloatArray(spec.elementCount)
        when (spec.dataType) {
            DataType.FLOAT32 -> {
                val floats = buffer.asFloatBuffer()
                floats.get(result)
            }
            DataType.UINT8 -> {
                for (index in result.indices) {
                    val unsigned = buffer.get(index).toInt() and 0xFF
                    result[index] =
                        (unsigned - spec.quantization.zeroPoint) * spec.quantization.scale
                }
            }
            DataType.INT8 -> {
                for (index in result.indices) {
                    result[index] =
                        (buffer.get(index).toInt() - spec.quantization.zeroPoint) *
                            spec.quantization.scale
                }
            }
            else -> throw IllegalArgumentException("不支持的模型输出类型：${spec.dataType}")
        }
        return result
    }

    private fun quantize(value: Float, scale: Float, zeroPoint: Int): Byte =
        (value / scale + zeroPoint).roundToInt().coerceIn(-128, 127).toByte()

    private data class InputSpec(
        val height: Int,
        val width: Int,
        val dataType: DataType,
        val quantization: TensorQuantization,
        val channelLast: Boolean,
    ) {
        val bytesPerElement: Int
            get() = if (dataType == DataType.FLOAT32) 4 else 1
    }

    private data class OutputSpec(
        val index: Int,
        val shape: IntArray,
        val dataType: DataType,
        val quantization: TensorQuantization,
    ) {
        val elementCount: Int get() = shape.fold(1) { total, value -> total * value }
        val bytesPerElement: Int
            get() = if (dataType == DataType.FLOAT32) 4 else 1
    }

    private companion object {
        const val MODEL_ASSET = "yolov5s_int8_320.tflite"

        fun loadModel(context: Context): MappedByteBuffer {
            val descriptor: AssetFileDescriptor = context.assets.openFd(MODEL_ASSET)
            FileInputStream(descriptor.fileDescriptor).use { stream ->
                return stream.channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    descriptor.startOffset,
                    descriptor.declaredLength,
                )
            }
        }
    }
}

private fun org.tensorflow.lite.Interpreter.outputTensorIndices(): List<Int> =
    (0 until outputTensorCount).toList()

private fun org.tensorflow.lite.Tensor.tensorQuantization(): TensorQuantization {
    val parameters = quantizationParams()
    return TensorQuantization(parameters.scale, parameters.zeroPoint)
}
