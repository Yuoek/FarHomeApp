package com.farmhome.app

import android.net.Uri
import org.json.JSONObject

data class ScannedCamera(
    val address: String,
    val port: String,
    val name: String,
    val mode: String,
    val username: String,
    val password: String,
    val insecureTls: Boolean,
)

object CameraQR {
    fun parse(rawValue: String): ScannedCamera {
        var raw = rawValue.trim()
        require(raw.isNotEmpty()) { "二维码内容为空" }
        var name = ""
        var port = ""
        var mode = "auto"
        var username = ""
        var password = ""

        if (raw.startsWith("{")) {
            val json = try {
                JSONObject(raw)
            } catch (_: Exception) {
                throw IllegalArgumentException("二维码 JSON 格式不正确")
            }
            raw = listOf("url", "address", "server")
                .map { json.optString(it) }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
            name = json.optString("name", json.optString("device_name"))
            port = json.optString("port")
            mode = json.optString("mode", "auto")
            username = json.optString("username")
            password = json.optString("password")
        } else if (raw.startsWith("farmguard://", ignoreCase = true)) {
            val uri = try {
                Uri.parse(raw)
            } catch (_: Exception) {
                throw IllegalArgumentException("设备链接格式不正确")
            }
            raw = uri.getQueryParameter("url")
                ?: uri.getQueryParameter("address")
                ?: ""
            name = uri.getQueryParameter("name").orEmpty()
            port = uri.getQueryParameter("port").orEmpty()
            mode = uri.getQueryParameter("mode") ?: "auto"
            username = uri.getQueryParameter("username").orEmpty()
            password = uri.getQueryParameter("password").orEmpty()
        }

        require(raw.isNotBlank()) { "二维码中没有设备地址" }
        val normalized = CameraAddress.normalize(raw, port)
        val safeMode = if (mode in setOf("auto", "detector", "mjpeg")) mode else "auto"
        return ScannedCamera(
            address = normalized.url,
            port = port.ifBlank { normalized.port.toString() },
            name = name.take(60),
            mode = safeMode,
            username = username.take(120),
            password = password.take(256),
            insecureTls = normalized.url.startsWith("https://") &&
                Regex("(^|\\.)local$|^https://\\d+\\.\\d+\\.\\d+\\.\\d+")
                    .containsMatchIn(normalized.url),
        )
    }
}
