package com.farmhome.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import kotlin.math.max

object AlarmSnapshots {
    fun save(
        context: Context,
        source: Bitmap,
        result: DetectionInference,
    ): File {
        val directory = File(context.filesDir, "on_device_alerts").apply { mkdirs() }
        val annotated = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(annotated)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(3f, annotated.width / 220f)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = max(16f, annotated.width / 42f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            color = Color.WHITE
        }
        result.detections.forEach { detection ->
            paint.color =
                if (detection.isPerson) Color.rgb(222, 71, 58) else Color.rgb(63, 143, 92)
            val box = RectF(
                detection.left * annotated.width,
                detection.top * annotated.height,
                detection.right * annotated.width,
                detection.bottom * annotated.height,
            )
            canvas.drawRect(box, paint)
            val label = "${detection.label} ${(detection.confidence * 100).toInt()}%"
            canvas.drawText(
                label,
                box.left + 4f,
                (box.top - 7f).coerceAtLeast(labelPaint.textSize),
                labelPaint,
            )
        }
        val file = File(
            directory,
            "on-device-${System.currentTimeMillis()}-${result.persons}p-${result.poultry}b.jpg",
        )
        file.outputStream().use {
            annotated.compress(Bitmap.CompressFormat.JPEG, 88, it)
        }
        annotated.recycle()
        return file
    }
}
