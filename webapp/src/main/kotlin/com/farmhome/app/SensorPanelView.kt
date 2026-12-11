package com.farmhome.app

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.util.Locale

/**
 * Responsive sensor section used by the overview page. It follows the same
 * information hierarchy as the web console and keeps the toggle shared with
 * the monitor overlay through the Activity preference.
 */
class SensorPanelView(
    context: Context,
    private val palette: Palette,
    private val compact: Boolean,
) : LinearLayout(context) {
    var onVisibilityChanged: ((Boolean) -> Unit)? = null

    private val status = context.text("正在读取模拟传感数据…", 11f, palette.muted)
    private val metrics = context.vertical(0)
    private val latest = context.text("最新采样：--", 11f, palette.muted, true)
    private val chart = SensorTrendView(context)
    private val content = context.vertical(12)
    private val visibilitySwitch = Switch(context).apply {
        text = "显示传感数据"
        textSize = 11f
        setTextColor(palette.text)
        isChecked = true
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        addView(
            context.horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    context.vertical().apply {
                        addView(context.text("环境感知", 9f, palette.primary, true))
                        addView(context.text("洛洛屋传感数据", 18f, palette.text, true).margins(top = 4))
                    }.weight(),
                )
                addView(visibilitySwitch)
            }.matchWidth(),
        )
        addView(
            context.text(
                "温度、湿度与气体读数每 3 秒更新；同一开关也控制监控画面右上角读数。",
                11f,
                palette.muted,
            ).margins(top = 7),
        )
        addView(status.matchWidth().margins(top = 8))
        content.addView(metrics.matchWidth())
        content.addView(
            context.vertical(12).apply {
                addView(
                    context.horizontal().apply {
                        addView(context.text("温度变化曲线", 15f, palette.text, true).weight())
                        addView(latest)
                    }.matchWidth(),
                )
                addView(
                    chart,
                    LayoutParams(
                        LayoutParams.MATCH_PARENT,
                        context.dp(if (compact) 176 else 220),
                    ).apply { topMargin = context.dp(10) },
                )
            }.matchWidth().margins(top = 12),
        )
        addView(content.matchWidth())
        visibilitySwitch.setOnCheckedChangeListener { _, checked ->
            content.visibility = if (checked) View.VISIBLE else View.GONE
            onVisibilityChanged?.invoke(checked)
        }
    }

    fun setVisible(visible: Boolean) {
        visibilitySwitch.isChecked = visible
        content.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun render(
        snapshot: SensorSnapshot?,
        error: String,
        loading: Boolean,
        visible: Boolean,
        directOnly: Boolean,
    ) {
        setVisible(visible)
        content.visibility = if (visible && !directOnly) View.VISIBLE else View.GONE
        status.text = when {
            !visible -> "传感数据已隐藏 · 可在上方重新显示"
            directOnly -> "纯局域网模式不连接 Go，无法读取传感数据"
            loading && snapshot == null -> "正在读取模拟传感数据…"
            error.isNotBlank() && snapshot == null -> "传感数据加载失败：$error"
            snapshot == null -> "正在等待传感数据…"
            else -> {
                val source = snapshot.dataset.ifBlank { snapshot.source }
                "$source · ${snapshot.count} 个采样 · 每 ${snapshot.sampleIntervalSeconds} 秒"
            }
        }
        status.setTextColor(if (error.isNotBlank()) palette.danger else palette.muted)
        chart.render(snapshot, palette)
        latest.text = if (snapshot?.to.isNullOrBlank()) "最新采样：--" else "最新 ${snapshot.to}"
        metrics.removeAllViews()
        val ordered = snapshot?.orderedMetrics().orEmpty()
        if (ordered.isEmpty()) {
            metrics.addView(
                context.text(
                    if (error.isBlank()) "正在等待传感指标…" else error,
                    13f,
                    if (error.isBlank()) palette.muted else palette.danger,
                ).matchWidth().margins(top = 8, bottom = 8),
            )
            return
        }
        if (compact) {
            ordered.forEach { metric ->
                metrics.addView(metricCard(snapshot!!, metric).matchWidth())
            }
        } else {
            ordered.chunked(2).forEach { row ->
                val line = context.horizontal()
                row.forEachIndexed { index, metric ->
                    line.addView(metricCard(snapshot!!, metric).weight())
                    if (index == 0 && row.size > 1) {
                        line.addView(
                            View(context).apply { setBackgroundColor(palette.line) },
                            LayoutParams(context.dp(1), LayoutParams.MATCH_PARENT).apply {
                                setMargins(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
                            },
                        )
                    }
                }
                metrics.addView(line.matchWidth())
            }
        }
    }

    private fun metricCard(snapshot: SensorSnapshot, metric: SensorMetric): LinearLayout {
        val stats = snapshot.stats[metric.key]
        val digits = when (metric.key) {
            "temperature" -> 2
            "humidity" -> 1
            else -> 1
        }
        val change = stats?.change ?: 0.0
        val changeText = when {
            kotlin.math.abs(change) < 0.0001 -> "持平"
            change > 0 -> "↑ ${number(change, digits)}"
            else -> "↓ ${number(kotlin.math.abs(change), digits)}"
        }
        val card = context.vertical(12).apply {
            minimumHeight = context.dp(if (compact) 108 else 132)
            addView(
                context.horizontal().apply {
                    addView(context.text(metricTag(metric.key), 10f, palette.primary, true))
                    addView(context.text(metricLabel(metric.key), 12f, palette.muted, true).margins(left = 8).weight())
                    addView(context.text(changeText, 10f, palette.primary, true))
                }.matchWidth(),
            )
            addView(
                context.horizontal().apply {
                    addView(context.text(number(stats?.latest, digits), 30f, palette.text, true))
                    addView(context.text("  ${metric.unit}", 11f, palette.muted).margins(top = 12))
                }.matchWidth().margins(top = 8),
            )
            addView(
                context.text(
                    "均值 ${number(stats?.average, digits)} ${metric.unit}  ·  " +
                        "范围 ${number(stats?.min, digits)}–${number(stats?.max, digits)}",
                    10f,
                    palette.muted,
                ).margins(top = 4),
            )
        }
        return card
    }

    private fun number(value: Double?, digits: Int): String =
        value?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.${digits}f", it) } ?: "--"

    private fun metricTag(key: String): String = when (key) {
        "temperature" -> "T"
        "humidity" -> "H"
        "nh3" -> "NH₃"
        "co2" -> "CO₂"
        "light", "illumination" -> "L"
        else -> "S"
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
