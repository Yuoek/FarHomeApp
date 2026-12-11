package com.farmhome.app

import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class NormalizedCameraAddress(
    val url: String,
    val host: String,
    val port: Int,
) {
    fun inferredMode(): String {
        val lowerPath = URI(url).path.orEmpty().lowercase()
        return if (port == 4444 || lowerPath.endsWith("/video/mjpeg")) "mjpeg" else "detector"
    }
}

object CameraAddress {
    fun normalize(rawAddress: String, rawPort: String = ""): NormalizedCameraAddress {
        var address = rawAddress.trim()
        require(address.isNotEmpty()) { "请输入摄像头 IP 或服务地址" }
        if (!address.contains("://")) address = "http://$address"

        val uri = try {
            URI(address)
        } catch (_: Exception) {
            throw IllegalArgumentException("摄像头地址格式不正确")
        }
        val scheme = uri.scheme?.lowercase() ?: throw IllegalArgumentException("摄像头地址格式不正确")
        require(scheme == "http" || scheme == "https") { "摄像头地址仅支持 http 或 https" }
        require(uri.userInfo == null) { "摄像头地址不能包含用户名或密码" }
        require(uri.fragment == null) { "摄像头地址不能包含片段" }

        val host = uri.host?.removeSurrounding("[", "]")?.trim()?.lowercase()
            ?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("摄像头地址缺少主机名")
        require(!host.any { it.isWhitespace() }) { "摄像头地址格式不正确" }

        var port = when {
            uri.port > 0 -> uri.port
            scheme == "https" -> 443
            else -> 8080
        }
        if (rawPort.isNotBlank()) {
            port = rawPort.trim().toIntOrNull()
                ?: throw IllegalArgumentException("摄像头端口格式不正确")
        }
        require(port in 1..65535) { "摄像头端口必须在 1 到 65535 之间" }

        val authorityHost = if (host.contains(':')) "[$host]" else host
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        return NormalizedCameraAddress(
            url = "$scheme://$authorityHost:$port$path$query",
            host = host,
            port = port,
        )
    }

    fun resolveMode(requested: String, address: NormalizedCameraAddress): String = when (
        requested.trim().lowercase()
    ) {
        "detector" -> "detector"
        "mjpeg" -> "mjpeg"
        "ros" -> "ros"
        "", "auto" -> address.inferredMode()
        else -> throw IllegalArgumentException("摄像头接入模式仅支持自动、检测服务、MJPEG 或 ROS")
    }

    fun defaultName(host: String): String = "摄像头 · $host".take(60)
}

object SnapshotPaths {
    fun rewrite(snapshot: String, cameraId: String): String {
        if (snapshot.isBlank() || cameraId.isBlank()) return ""
        var path = snapshot
        if (path.startsWith("http://") || path.startsWith("https://")) {
            path = try {
                URI(path).path.orEmpty()
            } catch (_: Exception) {
                return ""
            }
        }
        path = path.trimStart('/').removePrefix("snap/")
        if (path.isBlank() || path.contains("..") || path.contains('\\')) return ""
        val encoded = path.split('/').joinToString("/") { segment ->
            java.net.URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")
        }
        return "/api/cameras/${encode(cameraId)}/snap/$encoded"
    }

    fun encode(value: String): String =
        java.net.URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}

object AlarmTracker {
    fun freshAlerts(logs: List<AlertLog>, previousKey: String?): Pair<String?, List<AlertLog>> {
        if (logs.isEmpty()) return (previousKey ?: "") to emptyList()
        val newest = logs.first().key
        if (previousKey == null) return newest to emptyList()
        if (newest == previousKey) return previousKey to emptyList()
        val fresh = logs.takeWhile { it.key != previousKey }
        return newest to fresh
    }
}

object StableId {
    fun deviceId(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
        return "android-" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun directCamera(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
        return "direct-" + digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
