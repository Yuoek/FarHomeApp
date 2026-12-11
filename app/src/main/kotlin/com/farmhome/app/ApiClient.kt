package com.farmhome.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpCookie
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import java.util.Locale

class ApiException(
    val statusCode: Int,
    message: String,
) : Exception(message)

class ApiClient(
    private val preferences: Preferences,
) {
    private val cookieManager = CookieManager(null, CookiePolicy.ACCEPT_ALL).also {
        CookieHandler.setDefault(it)
    }
    private val onUnauthorized = AtomicReference<(() -> Unit)?>(null)

    var baseUrl: String = preferences.baseUrl.trim().trimEnd('/')
        private set

    fun updateBaseUrl(value: String) {
        val normalized = normalizeServer(value)
        if (normalized == baseUrl) return
        cookieManager.cookieStore.removeAll()
        baseUrl = normalized
        preferences.baseUrl = normalized
        restoreCookies()
    }

    fun setUnauthorizedHandler(handler: (() -> Unit)?) {
        onUnauthorized.set(handler)
    }

    fun absolute(path: String): String {
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return baseUrl + if (path.startsWith('/')) path else "/$path"
    }

    fun login(username: String, password: String, deviceName: String): JSONObject {
        // A stale session cookie can survive a Go restart. Remove it before
        // signing in so CookieManager cannot send the old token alongside the
        // newly issued one.
        clearSession()
        val response = request(
            "POST",
            "/api/auth/login",
            authPayload(username, password, deviceName),
        )
        preferences.username = response.optString("user").trim()
        preferences.deviceName = deviceName.trim()
        persistCookies()
        return response
    }

    fun register(username: String, password: String, deviceName: String): JSONObject {
        clearSession()
        val response = request(
            "POST",
            "/api/auth/register",
            authPayload(username, password, deviceName),
        )
        preferences.username = response.optString("user").trim()
        preferences.deviceName = deviceName.trim()
        persistCookies()
        return response
    }

    fun me(): JSONObject = request("GET", "/api/auth/me").also { response ->
        preferences.username = response.optString("user").trim()
    }

    fun logout() {
        try {
            preferences.username = ""
            request("POST", "/api/auth/logout", "{}")
        } finally {
            cookieManager.cookieStore.removeAll()
            preferences.clearCookies(originKey())
        }
    }

    fun cameras(): List<Camera> {
        val root = request("GET", "/api/cameras")
        val array = root.optJSONArray("cameras") ?: JSONArray()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(::parseCamera)
        }
    }

    fun addCamera(input: CameraInput): Camera {
        val normalized = CameraAddress.normalize(input.address, input.port)
        val mode = CameraAddress.resolveMode(input.mode, normalized)
        val name = input.name.trim().ifBlank {
            CameraAddress.defaultName(normalized.host)
        }
        val payload = input.copy(name = name, mode = mode).toJson()
        return parseCamera(request("POST", "/api/cameras", payload.toString()))
    }

    fun deleteCamera(id: String) {
        request("DELETE", "/api/cameras/${SnapshotPaths.encode(id)}", null)
    }

    fun discoverRosTopics(input: CameraInput): RosDiscovery = parseRosDiscovery(
        request(
            "POST",
            "/api/ros/discover",
            input.copy(mode = "ros").toJson().toString(),
        ),
    )

    fun cameraRosTopics(cameraId: String): RosDiscovery = parseRosDiscovery(
        request("GET", cameraAction(cameraId, "ros-topics")),
    )

    fun updateCameraRosTopic(cameraId: String, topic: String): Camera = parseCamera(
        request(
            "POST",
            cameraAction(cameraId, "ros-topic"),
            JSONObject().put("topic", topic).toString(),
        ),
    )

    fun inferenceNodes(): List<InferenceNode> =
        parseInferenceNodes(request("GET", "/api/inference/nodes"))

    fun saveInferenceNode(
        mode: InferenceMode,
        url: String,
        username: String = "",
        password: String = "",
        insecureTls: Boolean = false,
    ): JSONObject {
        require(mode.isRemote) { "CPU 是 App 内置推理节点" }
        val payload = JSONObject().apply {
            put("name", if (mode == InferenceMode.NPU) "NPU 推理节点" else "GPU 推理节点")
            put("url", url.trim())
            put("username", username)
            put("password", password)
            put("insecure_tls", insecureTls)
        }
        return request(
            "PUT",
            "/api/inference/nodes/${mode.storageValue}",
            payload.toString(),
        )
    }

    fun deleteInferenceNode(mode: InferenceMode) {
        require(mode.isRemote) { "CPU 是 App 内置推理节点" }
        request("DELETE", "/api/inference/nodes/${mode.storageValue}", null)
    }

    fun detectFrame(
        mode: InferenceMode,
        jpeg: ByteArray,
        confidence: Float,
    ): DetectionInference {
        require(mode.isRemote) { "CPU 推理在设备内执行" }
        val path = "/api/inference/detect/${mode.storageValue}" +
            "?confidence=${String.format(Locale.US, "%.2f", confidence)}"
        val connection = openBytes(
            "POST",
            absolute(path),
            jpeg,
            "image/jpeg",
        )
        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                if (responseCode == 401) onUnauthorized.get()?.invoke()
                throw ApiException(responseCode, readError(connection))
            }
            val content = connection.inputStream.bufferedReader().use(BufferedReader::readText)
            return parseDetectionInference(
                if (content.isBlank()) JSONObject() else JSONObject(content),
            )
        } finally {
            persistCookies()
            connection.disconnect()
        }
    }

    fun devices(): List<DeviceSession> {
        val root = request("GET", "/api/devices")
        return parseDevices(root.optJSONArray("devices") ?: JSONArray())
    }

    fun revokeDevice(id: String): Boolean {
        val result = request("DELETE", "/api/devices/${SnapshotPaths.encode(id)}", null)
        return result.optBoolean("current", false)
    }

    fun hasSession(): Boolean =
        baseUrl.isNotBlank() &&
            cookieManager.cookieStore.cookies.any { it.name == "farm_session" && !it.hasExpired() }


    fun sensors(): SensorSnapshot = parseSensorSnapshot(request("GET", "/api/sensors"))

    fun status(cameraId: String): DetectionStatus = parseStatus(
        request("GET", cameraAction(cameraId, "status")),
    )

    fun logs(cameraId: String): List<AlertLog> = parseLogs(
        requestArray("GET", cameraAction(cameraId, "logs")),
        cameraId,
    )

    fun settings(cameraId: String): DetectionSettings = parseSettings(
        request("GET", cameraAction(cameraId, "settings")),
    )

    fun updateSettings(cameraId: String, settings: DetectionSettings): DetectionSettings {
        val payload = JSONObject().apply {
            put("debounce_frames", settings.debounceFrames)
            put("alert_cooldown", settings.alertCooldown)
            put("confidence", settings.confidence)
        }
        return parseSettings(
            request("POST", cameraAction(cameraId, "settings"), payload.toString()),
        )
    }

    fun cameraStreamUrl(cameraId: String): String =
        absolute(cameraAction(cameraId, "stream"))

    fun cameraRawStreamUrl(cameraId: String): String =
        absolute(cameraAction(cameraId, "raw"))

    fun fetchBitmap(path: String): Bitmap? {
        if (path.isBlank()) return null
        val connection = open("GET", absolute(path), null)
        try {
            if (connection.responseCode !in 200..299) {
                throw ApiException(connection.responseCode, "截图加载失败")
            }
            return connection.inputStream.use(BitmapFactory::decodeStream)
        } finally {
            connection.disconnect()
        }
    }

    fun openStream(path: String): HttpURLConnection {
        val connection = open("GET", absolute(path), null)
        connection.setRequestProperty("Accept", "multipart/x-mixed-replace,image/*,*/*")
        connection.readTimeout = 20_000
        connection.connect()
        if (connection.responseCode !in 200..299) {
            val message = readError(connection)
            connection.disconnect()
            throw ApiException(connection.responseCode, message)
        }
        return connection
    }

    private fun cameraAction(cameraId: String, action: String): String =
        "/api/cameras/${SnapshotPaths.encode(cameraId)}/$action"

    private fun authPayload(username: String, password: String, deviceName: String): String =
        JSONObject().apply {
            put("username", username.trim())
            put("password", password)
            put("device_id", preferences.deviceId)
            put("device_name", deviceName.trim())
        }.toString()

    private fun request(method: String, path: String, body: String? = null): JSONObject {
        val connection = open(method, absolute(path), body)
        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                if (responseCode == 401) onUnauthorized.get()?.invoke()
                throw ApiException(responseCode, readError(connection))
            }
            val content = connection.inputStream.bufferedReader().use(BufferedReader::readText)
            return if (content.isBlank()) JSONObject() else JSONObject(content)
        } finally {
            persistCookies()
            connection.disconnect()
        }
    }

    private fun requestArray(method: String, path: String): JSONArray {
        val connection = open(method, absolute(path), null)
        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                if (responseCode == 401) onUnauthorized.get()?.invoke()
                throw ApiException(responseCode, readError(connection))
            }
            val content = connection.inputStream.bufferedReader().use(BufferedReader::readText)
            return if (content.isBlank()) JSONArray() else JSONArray(content)
        } finally {
            persistCookies()
            connection.disconnect()
        }
    }

    private fun open(method: String, url: String, body: String?): HttpURLConnection {
        check(baseUrl.isNotBlank()) { "请先配置服务器地址" }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-store")
        connection.setRequestProperty("User-Agent", "FarmHome-Android/1.0")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        return connection
    }

    private fun openBytes(
        method: String,
        url: String,
        body: ByteArray,
        contentType: String,
    ): HttpURLConnection {
        check(baseUrl.isNotBlank()) { "请先配置服务器地址" }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 8_000
        connection.readTimeout = 20_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-store")
        connection.setRequestProperty("User-Agent", "FarmHome-Android/1.0")
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", contentType)
        connection.setFixedLengthStreamingMode(body.size)
        connection.outputStream.use { it.write(body) }
        return connection
    }

    private fun readError(connection: HttpURLConnection): String {
        val stream = connection.errorStream ?: connection.inputStream ?: return "请求失败"
        val content = stream.bufferedReader().use(BufferedReader::readText)
        return try {
            val json = JSONObject(content)
            json.optString("error").ifBlank {
                json.optString("detail").ifBlank { "HTTP ${connection.responseCode}" }
            }
        } catch (_: Exception) {
            readableHttpError(content, connection.responseCode)
        }
    }

    private fun normalizeServer(value: String): String {
        var raw = value.trim()
        require(raw.isNotEmpty()) { "请输入 Go 服务地址" }
        if (!raw.contains("://")) raw = "http://$raw"
        val uri = URI(raw)
        require(uri.scheme == "http" || uri.scheme == "https") { "服务器地址仅支持 http 或 https" }
        require(!uri.host.isNullOrBlank()) { "服务器地址缺少主机名" }
        require(uri.userInfo == null) { "服务器地址不能包含用户名或密码" }
        val defaultPort = if (uri.scheme == "https") 443 else 8091
        val port = if (uri.port > 0) uri.port else defaultPort
        val host = if (uri.host.contains(':')) "[${uri.host}]" else uri.host
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return "${uri.scheme}://$host:$port$path"
    }

    private fun originKey(): String = URI(baseUrl).authority.orEmpty()

    private fun restoreCookies() {
        if (baseUrl.isBlank()) return
        val origin = try {
            URI("$baseUrl/")
        } catch (_: Exception) {
            return
        }
        preferences.loadCookies(originKey()).forEach { cookie ->
            if (cookie.path.isNullOrBlank()) cookie.path = "/"
            cookieManager.cookieStore.add(origin, cookie)
        }
    }

    private fun persistCookies() {
        if (baseUrl.isBlank()) return
        val cookies = cookieManager.cookieStore.getCookies()
        preferences.saveCookies(originKey(), cookies)
    }

    fun clearSession() {
        cookieManager.cookieStore.removeAll()
        if (baseUrl.isNotBlank()) preferences.clearCookies(originKey())
    }

    fun startup() {
        restoreCookies()
    }
}

internal fun readableHttpError(content: String, statusCode: Int): String =
    content
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(180)
        .ifBlank { "HTTP $statusCode" }
