package com.farmhome.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/**
 * Lightweight line chart for the temperature timeline returned by the Go
 * sensor endpoint. It mirrors the web trend card without adding a chart
 * dependency to the Android app.
 */
class SensorTrendView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2.5f).toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(1f).toFloat()
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.dp(10f).toFloat()
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private var points: List<Pair<Long, Double>> = emptyList()
    private var metricUnit = "°C"
    private var palette = Ui.light
    private var accent = Color.rgb(217, 133, 88)

    fun render(
        snapshot: SensorSnapshot?,
        palette: Palette,
    ) {
        this.palette = palette
        val metric = snapshot?.trendMetric()
        metricUnit = metric?.unit.orEmpty()
        accent = if (palette === Ui.dark) Color.rgb(232, 166, 110) else Color.rgb(217, 133, 88)
        points = if (snapshot == null || metric == null) {
            emptyList()
        } else {
            snapshot.readings.mapNotNull { reading ->
                reading.values[metric.key]?.takeIf { it.isFinite() }?.let {
                    reading.timestamp.toLong() to it
                }
            }
        }
        linePaint.color = accent
        fillPaint.color = Color.argb(
            if (palette === Ui.dark) 44 else 58,
            Color.red(accent),
            Color.green(accent),
            Color.blue(accent),
        )
        gridPaint.color = palette.line
        labelPaint.color = palette.muted
        pointPaint.color = accent
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = context.dp(42f).toFloat()
        val right = width - context.dp(10f).toFloat()
        val top = context.dp(12f).toFloat()
        val bottom = height - context.dp(24f).toFloat()
        if (right <= left || bottom <= top) return
        val values = points.map { it.second }
        if (values.size < 2) {
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("正在等待温度采样…", left, top + context.dp(18f).toFloat(), labelPaint)
            return
        }
        var minimum = values.min()
        var maximum = values.max()
        if (minimum == maximum) {
            minimum -= 1.0
            maximum += 1.0
        }
        val padding = (maximum - minimum) * 0.12
        minimum -= padding
        maximum += padding
        val start = points.first().first
        val end = points.last().first.coerceAtLeast(start + 1L)
        val span = (end - start).coerceAtLeast(1L)

        labelPaint.textAlign = Paint.Align.RIGHT
        repeat(4) { index ->
            val ratio = index / 3f
            val y = top + (bottom - top) * ratio
            canvas.drawLine(left, y, right, y, gridPaint)
            val value = maximum - (maximum - minimum) * ratio
            canvas.drawText(
                String.format(java.util.Locale.US, "%.1f", value),
                left - context.dp(6f),
                y + context.dp(3f),
                labelPaint,
            )
        }

        val path = Path()
        var lastX = left
        var lastY = bottom
        points.forEachIndexed { index, (timestamp, value) ->
            val x = left + (right - left) *
                ((timestamp - start).coerceAtLeast(0L) / span.toFloat())
            val y = top + (bottom - top) *
                ((maximum - value) / (maximum - minimum)).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            if (index == points.lastIndex) {
                lastX = x
                lastY = y
            }
        }
        val area = Path(path).apply {
            lineTo(lastX, bottom)
            lineTo(left, bottom)
            close()
        }
        canvas.drawPath(area, fillPaint)
        canvas.drawPath(path, linePaint)
        canvas.drawCircle(lastX, lastY, context.dp(4f).toFloat(), pointPaint)

        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(points.first().first.shortTime(), left, height - context.dp(5f).toFloat(), labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(points.last().first.shortTime(), right, height - context.dp(5f).toFloat(), labelPaint)
        canvas.drawText(
            String.format(java.util.Locale.US, "%.2f %s", points.last().second, metricUnit),
            right,
            (lastY - context.dp(8f)).coerceAtLeast(labelPaint.textSize),
            labelPaint,
        )
    }

    private fun Long.shortTime(): String {
        if (this <= 0L) return "--:--"
        return java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(this * 1000L))
    }
}
