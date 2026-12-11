package com.farmhome.app

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch

/**
 * Compact sensor readout for the overview page. Only the latest numeric value
 * is shown for each metric; an increase is red and a decrease is green.
 * Temperature history is rendered by the shared trend chart below the values.
 */
class SensorResourceView(
    context: Context,
    private val palette: Palette,
) : LinearLayout(context) {
    var onVisibilityChanged: ((Boolean) -> Unit)? = null

    private val status = context.text("正在读取传感数据…", 9f, palette.muted)
    private val rows = context.vertical()
    private val trend = SensorTrendView(context)
    private val trendValue = context.text("--°C", 11f, palette.muted, true, Gravity.END)
    private val trendBox: LinearLayout
    private val visibilitySwitch = Switch(context).apply {
        text = "传感"
        textSize = 9f
        setTextColor(palette.muted)
        isChecked = true
        isFocusable = false
        isFocusableInTouchMode = false
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        addView(
            context.horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    context.vertical().apply {
                        addView(context.text("环境资源", 9f, palette.primary, true))
                        addView(context.text("洛洛屋实时传感", 15f, palette.text, true).margins(top = 2))
                    }.weight(),
                )
                addView(visibilitySwitch)
            }.matchWidth(),
        )
        addView(status.matchWidth().margins(top = 4))
        addView(rows.matchWidth().margins(top = 6))
        trendBox = context.vertical().apply {
            addView(
                context.horizontal().apply {
                    addView(context.text("温度曲线", 12f, palette.text, true).weight())
                    addView(trendValue)
                }.matchWidth(),
            )
            addView(
                trend,
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(160)).apply {
                    topMargin = context.dp(8)
                },
            )
        }
        addView(trendBox.matchWidth().margins(top = 10))
        visibilitySwitch.setOnCheckedChangeListener { _, checked ->
            setVisible(checked)
            onVisibilityChanged?.invoke(checked)
        }
    }

    fun setVisible(visible: Boolean) {
        visibilitySwitch.isChecked = visible
        rows.visibility = if (visible) View.VISIBLE else View.GONE
        trendBox.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun render(
        snapshot: SensorSnapshot?,
        error: String,
        loading: Boolean,
        visible: Boolean,
        directOnly: Boolean,
    ) {
        setVisible(visible)
        status.text = when {
            !visible -> "传感数据已隐藏"
            directOnly -> "本机巡检模式 · 不连接 Go 传感接口"
            loading && snapshot == null -> "正在读取传感数据…"
            error.isNotBlank() && snapshot == null -> "加载失败：$error"
            snapshot == null -> "等待传感数据…"
            else -> ""
        }
        status.visibility = if (status.text.isBlank()) View.GONE else View.VISIBLE
        status.setTextColor(if (error.isNotBlank()) palette.danger else palette.muted)
        val showReadings = visible && !directOnly
        rows.visibility = if (showReadings) View.VISIBLE else View.GONE
        trendBox.visibility = if (showReadings) View.VISIBLE else View.GONE
        trend.render(snapshot, palette)
        renderMetrics(snapshot)
    }

    private fun renderMetrics(snapshot: SensorSnapshot?) {
        rows.removeAllViews()
        if (snapshot == null) return
        val ordered = snapshot.orderedMetrics()
        if (ordered.isEmpty()) {
            rows.addView(
                context.text("正在等待传感指标…", 11f, palette.muted)
                    .matchWidth()
                    .margins(top = 6, bottom = 6),
            )
            return
        }
        val rowCount = 3
        val baseSize = ordered.size / rowCount
        val largerRows = ordered.size % rowCount
        var cursor = 0
        repeat(rowCount) { rowIndex ->
            val rowSize = baseSize + if (rowIndex < largerRows) 1 else 0
            if (rowSize > 0) {
                val row = context.horizontal().apply {
                    setPadding(0, context.dp(6), 0, context.dp(6))
                }
                repeat(rowSize) { columnIndex ->
                    row.addView(
                        metricCell(snapshot, ordered[cursor++]),
                        LayoutParams(0, context.dp(40), 1f).apply {
                            if (columnIndex < rowSize - 1) rightMargin = context.dp(12)
                        },
                    )
                }
                rows.addView(row.matchWidth())
                if (rowIndex < rowCount - 1) {
                    rows.addView(
                        View(context).apply { setBackgroundColor(palette.line) },
                        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)),
                    )
                }
            }
        }
        val temperature = snapshot.stats["temperature"]
        trendValue.text = if (temperature?.latest?.isFinite() == true) {
            WebUi.number(temperature.latest, 2) + " °C"
        } else {
            "--°C"
        }
        trendValue.setTextColor(changeColor(temperature))
        trendValue.contentDescription = when {
            temperature == null -> "暂无温度"
            temperature.change > 0 -> "温度上升"
            temperature.change < 0 -> "温度下降"
            else -> "温度持平"
        }
    }

    private fun metricCell(snapshot: SensorSnapshot, metric: SensorMetric): LinearLayout {
        val stats = snapshot.stats[metric.key]
        val digits = if (metric.key == "humidity") 1 else 2
        val value = if (stats?.latest?.isFinite() == true) {
            WebUi.number(stats.latest, digits) + " " + metric.unit
        } else {
            "-- " + metric.unit
        }
        return context.horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(
                context.text(metricLabel(metric.key), 10f, palette.muted, true),
                LayoutParams(context.dp(54), LayoutParams.WRAP_CONTENT),
            )
            addView(
                context.text(value.trim(), 14f, changeColor(stats), true, Gravity.START)
                    .margins(left = 8),
            )
        }
    }

    private fun changeColor(stats: SensorStats?): Int = when {
        stats == null || !stats.latest.isFinite() -> palette.muted
        stats.change > 0.0001 -> palette.danger
        stats.change < -0.0001 -> palette.primary
        else -> palette.text
    }

    private fun metricLabel(key: String): String = when (key) {
        "temperature" -> "温度"
        "humidity" -> "湿度"
        "nh3" -> "氨气"
        "co2" -> "二氧化碳"
        "light", "illumination" -> "光照"
        else -> key.replace('_', ' ')
    }
}
