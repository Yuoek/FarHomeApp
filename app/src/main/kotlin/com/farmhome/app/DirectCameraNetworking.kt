package com.farmhome.app

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object LanAddress {
    fun isSameSubnet(rawAddress: String, localCidrs: List<String>): Boolean {
        val remote = parseIPv4(addressHost(rawAddress)) ?: return false
        return localCidrs.any { cidr ->
            val address = cidr.substringBefore('/')
            val prefix = cidr.substringAfter('/', "32").toIntOrNull() ?: 32
            val local = parseIPv4(address) ?: return@any false
            if (prefix !in 0..32) return@any false
            val mask = if (prefix == 0) 0L else (0xffffffffL shl (32 - prefix)) and 0xffffffffL
            (remote and mask) == (local and mask)
        }
    }

    fun isPrivateIPv4(rawAddress: String): Boolean {
        val value = parseIPv4(addressHost(rawAddress)) ?: return false
        val first = ((value ushr 24) and 0xff).toInt()
        val second = ((value ushr 16) and 0xff).toInt()
        return first == 10 ||
            (first == 172 && second in 16..31) ||
            (first == 192 && second == 168) ||
            first == 127 ||
            (first == 169 && second == 254)
    }

    fun addressHost(rawAddress: String): String {
        val value = rawAddress.trim()
        if ("://" !in value) return value.substringBefore('/').substringBefore(':')
        return runCatching { URI(value).host.orEmpty() }.getOrElse { "" }
    }

    fun scanHostAddresses(localCidrs: List<String>, maxHosts: Int = 254): List<String> {
        val hosts = linkedSetOf<String>()
        localCidrs.forEach { cidr ->
            val local = parseIPv4(cidr.substringBefore('/')) ?: return@forEach
            val prefix = cidr.substringAfter('/', "32").toIntOrNull() ?: 32
            if (prefix !in 8..30) return@forEach
            val network = local and maskForPrefix(prefix)
            val broadcast = network or (maskForPrefix(prefix).inv() and 0xffffffffL)
            var first = network + 1
            var last = broadcast - 1
            if (last < first) return@forEach
            val count = last - first + 1
            if (count > maxHosts) {
                val before = (maxHosts / 2).toLong()
                first = (local - before).coerceAtLeast(first)
                last = (first + maxHosts - 1).coerceAtMost(last)
                first = (last - maxHosts + 1).coerceAtLeast(network + 1)
            }
            var value = first
            while (value <= last && hosts.size < maxHosts) {
                hosts += ipv4String(value)
                value++
            }
        }
        return hosts.toList()
    }

    private fun maskForPrefix(prefix: Int): Long =
        if (prefix == 0) 0L else (0xffffffffL shl (32 - prefix)) and 0xffffffffL

    private fun ipv4String(value: Long): String =
        listOf(24, 16, 8, 0).joinToString(".") {
            ((value ushr it) and 0xff).toString()
        }

    private fun parseIPv4(value: String): Long? {
        val parts = value.trim().removeSurrounding("[", "]").split('.')
        if (parts.size != 4) return null
        var result = 0L
        for (part in parts) {
            val number = part.toIntOrNull() ?: return null
            if (number !in 0..255) return null
            result = (result shl 8) or number.toLong()
        }
        return result
    }
}

object LocalNetwork {
    fun ipv4Cidrs(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces()
            .toList()
            .filter { network ->
                runCatching { network.isUp && !network.isLoopback }.getOrDefault(false)
            }
            .flatMap { network ->
                network.interfaceAddresses.mapNotNull { address ->
                    val inet = address.address
                    if (inet !is Inet4Address || inet.isLoopbackAddress) {
                        null
                    } else {
                        "${inet.hostAddress}/${address.networkPrefixLength}"
                    }
                }
            }
            .distinct()
    }.getOrDefault(emptyList())
}

object CameraDirectUrls {
    fun streamUrl(cameraOrUrl: String): String {
        return replacePath(cameraOrUrl) { path ->
            if (path.isBlank() || path == "/") "/video/mjpeg" else path
        }
    }

    fun infoUrl(cameraOrUrl: String): String {
        return replacePath(cameraOrUrl) { path ->
            when {
                path.isBlank() || path == "/" -> "/info.json"
                path.endsWith("/video/mjpeg") -> path.removeSuffix("/video/mjpeg") + "/info.json"
                else -> path
            }
        }
    }

    fun statusUrl(cameraOrUrl: String): String =
        replacePath(cameraOrUrl) { "/api/status" }

    fun rosTopicsUrl(cameraOrUrl: String): String =
        replacePath(cameraOrUrl) { "/api/ros/topics" }

    fun rosTopicUrl(cameraOrUrl: String): String =
        replacePath(cameraOrUrl) { "/api/ros/topic" }

    fun streamUrl(camera: Camera): String =
        if (camera.isRos) {
            replacePath(camera.url) { "/raw" }
        } else {
            streamUrl(camera.url)
        }

    private fun replacePath(raw: String, desired: (String) -> String): String {
        val uri = URI(raw)
        val path = desired(uri.path.orEmpty())
        return URI(
            uri.scheme,
            uri.userInfo,
            uri.host,
            uri.port,
            path,
            uri.query,
            uri.fragment,
        ).toString()
    }
}

object CameraTransportPolicy {
    fun markDirect(camera: Camera, localCidrs: List<String>): Camera {
        if (!LanAddress.isSameSubnet(camera.url, localCidrs) ||
            (camera.hasCredentials && camera.username.isBlank())
        ) {
            return if (camera.direct) camera.copy(direct = false) else camera
        }
        return camera.copy(
            direct = true,
            insecureTls = camera.insecureTls || LanAddress.isPrivateIPv4(camera.url),
        )
    }

    fun sameSubnet(camera: Camera, localCidrs: List<String>): Boolean =
        LanAddress.isSameSubnet(camera.url, localCidrs)

    fun merge(local: List<Camera>, remote: List<Camera>): List<Camera> {
        val localUrls = local.map { it.url.lowercase() }.toSet()
        return local + remote.filter { it.url.lowercase() !in localUrls }
    }
}

object DirectCameraClient {
    private const val MAX_INFO_SIZE = 1L shl 20

    fun openStream(camera: Camera): HttpURLConnection =
        open(camera, CameraDirectUrls.streamUrl(camera), readTimeout = 20_000)

    fun probe(camera: Camera): String {
        if (camera.isRos) {
            val status = requestJson(camera, CameraDirectUrls.statusUrl(camera.url))
            return if (status.optBoolean("camera_online", false)) {
                status.optString("status_text").ifBlank { "ROS 原始视频在线" }
            } else {
                throw IllegalStateException(
                    status.optString("status_text").ifBlank { "等待 ROS 图像帧" },
                )
            }
        }
        val connection = open(camera, CameraDirectUrls.infoUrl(camera.url), 6_000)
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("摄像头信息接口返回 HTTP $code")
            }
            connection.inputStream.use { input ->
                var total = 0L
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_INFO_SIZE) break
                }
            }
            return "同网段直连在线"
        } finally {
            connection.disconnect()
        }
    }

    fun rosTopics(camera: Camera): RosDiscovery {
        require(camera.isRos) { "只有 ROS 视频才能发现图像话题" }
        return parseRosDiscovery(
            requestJson(camera, CameraDirectUrls.rosTopicsUrl(camera.url)),
        )
    }

    fun switchRosTopic(camera: Camera, topic: String): Camera {
        require(camera.isRos) { "只有 ROS 视频才能切换图像话题" }
        val payload = JSONObject().put("topic", topic).toString()
        requestJson(
            camera,
            CameraDirectUrls.rosTopicUrl(camera.url),
            method = "POST",
            body = payload,
            contentType = "application/json; charset=utf-8",
        )
        return camera.copy(rosTopic = topic)
    }

    private fun requestJson(
        camera: Camera,
        url: String,
        method: String = "GET",
        body: String? = null,
        contentType: String? = null,
        connectTimeout: Int = 5_000,
    ): JSONObject {
        val connection = open(
            camera,
            url,
            method = method,
            body = body,
            contentType = contentType,
            readTimeout = 6_000,
            connectTimeout = connectTimeout,
        )
        try {
            val content = connection.inputStream.bufferedReader().use { it.readText() }
            return if (content.isBlank()) JSONObject() else JSONObject(content)
        } finally {
            connection.disconnect()
        }
    }

    private fun open(
        camera: Camera,
        url: String,
        readTimeout: Int,
        connectTimeout: Int = 5_000,
        method: String = "GET",
        body: String? = null,
        contentType: String? = null,
    ): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = connectTimeout
        connection.readTimeout = readTimeout
        connection.instanceFollowRedirects = false
        connection.setRequestProperty(
            "Accept",
            "multipart/x-mixed-replace,image/*,application/json,*/*",
        )
        connection.setRequestProperty("Cache-Control", "no-store")
        connection.setRequestProperty("User-Agent", "FarmHome-Android-Direct/1.0")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty(
                "Content-Type",
                contentType ?: "application/json; charset=utf-8",
            )
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        if (camera.username.isNotBlank() || camera.password.isNotBlank()) {
            val token = Base64.encodeToString(
                "${camera.username}:${camera.password}".toByteArray(StandardCharsets.UTF_8),
                Base64.NO_WRAP,
            )
            connection.setRequestProperty("Authorization", "Basic $token")
        }
        if (connection is HttpsURLConnection &&
            (camera.insecureTls || LanAddress.isPrivateIPv4(url))
        ) {
            connection.sslSocketFactory = trustedLanSocketFactory
            connection.hostnameVerifier = { _, _ -> true }
        }
        connection.connect()
        if (connection.responseCode !in 200..399) {
            val code = connection.responseCode
            connection.disconnect()
            throw IllegalStateException("摄像头返回 HTTP $code")
        }
        return connection
    }

    fun scanIpCamera(host: String): Camera? = runCatching {
        val url = "https://$host:4444"
        val camera = Camera(
            id = StableId.directCamera(url),
            name = "IP 摄像头 · $host",
            url = url,
            mode = "mjpeg",
            direct = true,
            insecureTls = true,
        )
        val connection = open(
            camera,
            "$url/info.json",
            readTimeout = 1_000,
            connectTimeout = 600,
        )
        try {
            if (connection.responseCode !in 200..299) null else camera
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    fun scanRosCamera(host: String): Camera? = runCatching {
        val url = "http://$host:8095"
        val camera = Camera(
            id = StableId.directCamera("ros|$url"),
            name = "ROS 视频 · $host",
            url = url,
            mode = "ros",
            direct = true,
        )
        val discovery = parseRosDiscovery(
            requestJson(
                camera,
                CameraDirectUrls.rosTopicsUrl(url),
                connectTimeout = 600,
            ),
        )
        val topic = RosTopicSelection.best(discovery) ?: return null
        camera.copy(rosTopic = topic)
    }.getOrNull()

    private val trustedLanSocketFactory by lazy {
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        }
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }.socketFactory
    }
}

data class LanScanResult(
    val ipCameras: List<Camera>,
    val rosCameras: List<Camera>,
    val inferenceNodes: List<InferenceNode> = emptyList(),
) {
    val cameras: List<Camera> get() = ipCameras + rosCameras
}

object LanCameraScanner {
    fun scan(
        localCidrs: List<String>,
        maxHosts: Int = 254,
    ): LanScanResult {
        val hosts = LanAddress.scanHostAddresses(localCidrs, maxHosts)
        if (hosts.isEmpty()) return LanScanResult(emptyList(), emptyList())
        val executor = Executors.newFixedThreadPool(minOf(64, hosts.size))
        return try {
            val tasks = hosts.map { host ->
                java.util.concurrent.Callable {
                    LanHostResult(
                        ipCamera = DirectCameraClient.scanIpCamera(host),
                        rosCamera = DirectCameraClient.scanRosCamera(host),
                        inferenceNodes = DirectInferenceClient.scanHost(host),
                    )
                }
            }
            val completed = executor.invokeAll(tasks, 30, TimeUnit.SECONDS)
            val results = completed.mapNotNull { future ->
                if (future.isCancelled) null else runCatching { future.get() }.getOrNull()
            }
            val cameras = results.flatMap { listOfNotNull(it.ipCamera, it.rosCamera) }
            LanScanResult(
                ipCameras = cameras.filterNot { it.isRos }.distinctBy { it.url },
                rosCameras = cameras.filter { it.isRos }.distinctBy { it.url },
                inferenceNodes = results
                    .flatMap { it.inferenceNodes }
                    .filter { it.available }
                    .distinctBy { it.mode },
            )
        } finally {
            executor.shutdownNow()
        }
    }
}

private data class LanHostResult(
    val ipCamera: Camera?,
    val rosCamera: Camera?,
    val inferenceNodes: List<InferenceNode>,
)
