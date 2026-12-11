package com.farmhome.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Formatters {
    fun people(count: Int, english: Boolean): String =
        if (english) "$count ${if (count == 1) "person" else "people"}" else "$count 人"

    fun duration(seconds: Long, english: Boolean): String {
        val value = seconds.coerceAtLeast(0)
        return when {
            value < 60 -> if (english) "$value sec" else "$value 秒"
            value < 3600 -> if (english) "${value / 60} min" else "${value / 60} 分钟"
            value < 86400 -> if (english) {
                String.format(Locale.US, "%.1f h", value / 3600.0)
            } else {
                String.format(Locale.US, "%.1f 小时", value / 3600.0)
            }
            else -> if (english) {
                String.format(Locale.US, "%.1f d", value / 86400.0)
            } else {
                String.format(Locale.US, "%.1f 天", value / 86400.0)
            }
        }
    }

    fun isoTime(value: String): String {
        if (value.isBlank()) return "--"
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
        )
        for (pattern in patterns) {
            try {
                val parser = SimpleDateFormat(pattern, Locale.US).apply {
                    if (pattern.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
                }
                val date: Date = parser.parse(value) ?: continue
                return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(date)
            } catch (_: Exception) {
                // Try the next server timestamp shape.
            }
        }
        return value
    }

    fun now(language: String): String {
        val locale = if (language == "en") Locale.ENGLISH else Locale.SIMPLIFIED_CHINESE
        return SimpleDateFormat("MM-dd EEE HH:mm:ss", locale).format(Date())
    }
}
