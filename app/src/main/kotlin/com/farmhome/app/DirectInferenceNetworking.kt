package com.farmhome.app

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object InferenceNodeUrls {
    val scanPorts: List<Int> = listOf(8090, 8080)

    fun base(rawUrl: String): String {
        val value = rawUrl.trim()
        require(value.isNotBlank()) { "推理节点地址不能为空" }
        val withScheme = if ("://" in value) value else "http://$value"
        val uri = URI(withScheme)
        require(uri.scheme == "http" || uri.scheme == "https") {
            "推理节点地址必须使用 http 或 https"
        }
        require(!uri.host.isNullOrBlank()) { "推理节点地址缺少主机名" }
        return URI(
            uri.scheme,
            null,
            uri.host,
            uri.port,
            uri.path.orEmpty().trimEnd('/'),
            null,
            null,
        ).toString()
    }

    fun endpoint(rawUrl: String, path: String): String =
        base(rawUrl).trimEnd('/') + "/" + path.trimStart('/')

    fun detectUrl(rawUrl: String, confidence: Float): String {
        val value = String.format(Locale.US, "%.2f", confidence.coerceIn(0.1f, 0.95f))
        return endpoint(rawUrl, "/api/detect?confidence=$value")
    }
}

object DirectInferenceClient {
    private const val MAX_PROBE_SIZE = 1 shl 20
    private const val MAX_RESULT_SIZE = 2 shl 20

    fun probeUrl(mode: InferenceMode, rawUrl: String): InferenceNode {
        require(mode.isRemote) { "只有 NPU/GPU 节点可以扫描" }
        val url = runCatching { InferenceNodeUrls.base(rawUrl) }.getOrElse { error ->
            return InferenceNode(
                mode = mode,
                name = defaultName(mode),
                url = rawUrl,
                direct = true,
                detail = error.message ?: "节点地址无效",
            )
        }
        val result = runCatching {
            val primary = requestJson(url, "/api/inference")
            if (primary.first == HttpURLConnection.HTTP_NOT_FOUND) {
                requestJson(url, "/api/status")
            } else {
                primary
            }
        }.getOrElse { error ->
            return InferenceNode(
                mode = mode,
                name = defaultName(mode),
                url = url,
                direct = true,
                detail = error.message ?: "节点不可达",
            )
        }
        val (status, json) = result
        if (status !in 200..299 || json == null) {
            return InferenceNode(
                mode = mode,
                name = defaultName(mode),
                url = url,
                direct = true,
                detail = "节点返回 HTTP $status",
            )
        }
        val reported = reportedMode(json)
        if (reported != null && reported != mode) {
            return InferenceNode(
                mode = mode,
                name = defaultName(mode),
                url = url,
                direct = true,
                detail = "节点报告为 ${reported.name}，与配置不一致",
            )
        }
        if (reported == null) {
            return InferenceNode(
                mode = mode,
                name = defaultName(mode),
                url = url,
                direct = true,
                detail = "节点未声明 NPU/GPU 引擎",
            )
        }
        if (json.has("available") && !json.optBoolean("available", true)) {
            return InferenceNode(
                mode = mode,
                name = defaultName(mode),
                url = url,
                direct = true,
                detail = "节点在线，但推理模型尚未就绪",
            )
        }
        val backend = firstString(
            json,
            "backend",
            "inference_backend",
            "compute_device",
        ).ifBlank { reported.name }
        return InferenceNode(
            mode = mode,
            name = "${reported.name} · ${URI(url).host}",
            url = url,
            direct = true,
            available = true,
            detail = "节点在线 · $backend",
        )
    }

    fun scanHost(host: String): List<InferenceNode> =
        InferenceNodeUrls.scanPorts.mapNotNull { port ->
            scanUrl("http://$host:$port")
        }

    private fun scanUrl(url: String): InferenceNode? {
        val discovered = runCatching { requestJson(url, "/api/inference") }.getOrNull()
            ?: return null
        if (discovered.first !in 200..299) return null
        val mode = discovered.second?.let(::reportedMode) ?: return null
        return probeUrl(mode, url).takeIf { it.available }
    }

    fun detectFrame(
        node: InferenceNode,
        jpeg: ByteArray,
        confidence: Float,
    ): DetectionInference {
        require(node.mode.isRemote) { "CPU 推理在手机内执行" }
        require(node.url.isNotBlank()) { "${node.mode.name} 节点尚未配置地址" }
        val connection = open(
            InferenceNodeUrls.detectUrl(node.url, confidence),
            method = "POST",
            body = jpeg,
            contentType = "image/jpeg",
            readTimeout = 20_000,
            connectTimeout = 4_000,
        )
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException(
                    "${node.mode.name} 推理节点返回 HTTP $status: " +
                        readResponse(connection.errorStream, MAX_RESULT_SIZE),
                )
            }
            val content = readResponse(connection.inputStream, MAX_RESULT_SIZE)
            return parseDetectionInference(
                if (content.isBlank()) JSONObject() else JSONObject(content),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun requestJson(
        baseUrl: String,
        path: String,
    ): Pair<Int, JSONObject?> {
        val connection = open(
            InferenceNodeUrls.endpoint(baseUrl, path),
            method = "GET",
            connectTimeout = 1_500,
            readTimeout = 2_000,
        )
        try {
            val status = connection.responseCode
            val content = readResponse(
                if (status in 200..299) connection.inputStream else connection.errorStream,
                MAX_PROBE_SIZE,
            )
            return status to runCatching {
                if (content.isBlank()) JSONObject() else JSONObject(content)
            }.getOrNull()
        } finally {
            connection.disconnect()
        }
    }

    private fun open(
        url: String,
        method: String,
        connectTimeout: Int,
        readTimeout: Int,
        body: ByteArray? = null,
        contentType: String? = null,
    ): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = connectTimeout
        connection.readTimeout = readTimeout
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-store")
        connection.setRequestProperty("User-Agent", "FarmHome-Android-Inference/1.0")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty(
                "Content-Type",
                contentType ?: "application/octet-stream",
            )
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
        }
        if (connection is HttpsURLConnection &&
            LanAddress.isPrivateIPv4(url)
        ) {
            connection.sslSocketFactory = trustedLanSocketFactory
            connection.hostnameVerifier = { _, _ -> true }
        }
        connection.connect()
        return connection
    }

    private fun readResponse(stream: java.io.InputStream?, maxBytes: Int): String {
        if (stream == null) return ""
        return stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (total < maxBytes) {
                val count = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                if (count < 0) break
                output.write(buffer, 0, count)
                total += count
            }
            output.toString(StandardCharsets.UTF_8.name())
        }
    }

    private fun reportedMode(json: JSONObject): InferenceMode? {
        firstString(
            json,
            "engine",
            "inference_engine",
            "backend_type",
            "inference_backend",
            "compute_device",
            "backend",
        ).let { label ->
            val normalized = label.lowercase()
            return when {
                "npu" in normalized ||
                    "ascend" in normalized ||
                    "cann" in normalized ||
                    "neural" in normalized ||
                    "tpu" in normalized -> InferenceMode.NPU
                "gpu" in normalized ||
                    "cuda" in normalized ||
                    "opencl" in normalized ||
                    "vulkan" in normalized -> InferenceMode.GPU
                else -> null
            }
        }
    }

    private fun firstString(json: JSONObject, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            json.optString(key).trim().takeIf { it.isNotEmpty() }
        }.orEmpty()

    private fun defaultName(mode: InferenceMode): String =
        if (mode == InferenceMode.NPU) "NPU 推理节点" else "GPU 推理节点"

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

object LanInferenceScanner {
    fun scan(
        localCidrs: List<String>,
        maxHosts: Int = 254,
    ): List<InferenceNode> {
        val hosts = LanAddress.scanHostAddresses(localCidrs, maxHosts)
        if (hosts.isEmpty()) return emptyList()
        val executor = Executors.newFixedThreadPool(minOf(64, hosts.size))
        return try {
            val tasks = hosts.map { host ->
                Callable { DirectInferenceClient.scanHost(host) }
            }
            val completed = executor.invokeAll(tasks, 30, TimeUnit.SECONDS)
            val nodes = completed.flatMap { future ->
                if (future.isCancelled) emptyList()
                else runCatching { future.get() }.getOrDefault(emptyList())
            }
            nodes
                .filter { it.available }
                .distinctBy { it.mode }
        } finally {
            executor.shutdownNow()
        }
    }

    fun probe(nodes: List<InferenceNode>): List<InferenceNode> {
        if (nodes.isEmpty()) return emptyList()
        val executor = Executors.newFixedThreadPool(minOf(4, nodes.size))
        return try {
            val tasks = nodes.map { node ->
                Callable { DirectInferenceClient.probeUrl(node.mode, node.url) }
            }
            executor.invokeAll(tasks, 5, TimeUnit.SECONDS).map { future ->
                if (future.isCancelled) null
                else runCatching { future.get() }.getOrNull()
            }.filterNotNull()
        } finally {
            executor.shutdownNow()
        }
    }
}
