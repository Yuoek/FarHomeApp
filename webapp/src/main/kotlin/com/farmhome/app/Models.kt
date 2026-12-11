package com.farmhome.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class DeviceDetectionUpdate(
    val inference: DetectionInference,
    val consecutiveFrames: Int,
    val requiredFrames: Int,
    val fps: Double,
    val framesAnalyzed: Long,
    val startedAtElapsed: Long,
    val snapshot: File?,
)

data class Camera(
    val id: String,
    val name: String,
    val url: String,
    val mode: String,
    val rosTopic: String = "",
    val hasCredentials: Boolean = false,
    val direct: Boolean = false,
    val insecureTls: Boolean = false,
    val username: String = "",
    val password: String = "",
) {
    val isMjpeg: Boolean get() = mode == "mjpeg"
    val isRos: Boolean get() = mode == "ros"
}

enum class PhoneCameraLens(val storageValue: String, val label: String) {
    BACK("back", "后置"),
    FRONT("front", "前置"),
    ;

    companion object {
        val DEFAULT = BACK

        fun fromStorage(value: String?): PhoneCameraLens =
            entries.firstOrNull { it.storageValue == value?.lowercase() } ?: DEFAULT
    }
}

data class RosTopic(
    val name: String,
    val type: String = "",
    val publishers: List<String> = emptyList(),
    val available: Boolean = false,
    val ambiguous: Boolean = publishers.size > 1,
) {
    val publisherLabel: String
        get() = publishers.joinToString(", ").ifBlank { if (available) "发布者在线" else "暂无发布者" }
}

data class RosDiscovery(
    val source: String = "",
    val currentTopic: String = "",
    val topics: List<RosTopic> = emptyList(),
    val detail: String = "",
)

object RosTopicSelection {
    /**
     * Prefer the detector's current topic, then the dedicated farm-camera
     * publisher. Ambiguous topics are never assigned automatically because
     * their frames can alternate between multiple physical cameras.
     */
    fun best(discovery: RosDiscovery): String? {
        val candidates = discovery.topics.filter {
            it.available && !it.ambiguous && it.name.isNotBlank()
        }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { it.name == discovery.currentTopic }?.name
            ?: candidates.minByOrNull { score(it.name) }?.name
    }

    private fun score(topic: String): Int {
        val normalized = topic.lowercase()
        return when {
            "farm_camera" in normalized -> 0
            normalized.endsWith("/image_raw") -> 1
            "camera" in normalized -> 2
            "image" in normalized -> 3
            else -> 4
        }
    }
}

data class DetectionSettings(
    val debounceFrames: Int = 3,
    val alertCooldown: Double = 8.0,
    val confidence: Double = 0.4,
)

data class AlertLog(
    val id: String,
    val time: String,
    val snap: String,
    val count: Int,
    val cameraId: String = "",
) {
    val key: String get() = if (id.isNotBlank()) id else "$time|$snap"
}

data class DetectionStatus(
    val persons: Int = 0,
    val alertActive: Boolean = false,
    val lastTime: String = "",
    val consecutiveFrames: Int = 0,
    val debounceFrames: Int = 3,
    val cameraOnline: Boolean = false,
    val detectionEnabled: Boolean = true,
    val alertsToday: Int = 0,
    val totalAlerts: Int = 0,
    val framesAnalyzed: Long = 0,
    val fps: Double = 0.0,
    val inferenceMs: Double = 0.0,
    val uptimeSeconds: Long = 0,
    val statusText: String = "",
    val lastEvent: AlertLog? = null,
    val settings: DetectionSettings? = null,
    val videoSource: String = "",
    val rosTopic: String = "",
)

data class DeviceSession(
    val id: String,
    val name: String,
    val ip: String,
    val createdAt: String,
    val lastSeenAt: String,
    val current: Boolean,
    val expiresInHours: Int,
)

data class SensorMetric(
    val key: String,
    val unit: String,
)

data class SensorStats(
    val min: Double,
    val max: Double,
    val average: Double,
    val latest: Double,
    val change: Double,
    val samples: Int,
)

data class SensorReading(
    val time: String,
    val timestamp: Double,
    val values: Map<String, Double>,
)

data class SensorSnapshot(
    val source: String,
    val dataset: String,
    val simulated: Boolean,
    val count: Int,
    val from: String,
    val to: String,
    val sampleIntervalSeconds: Int,
    val metrics: List<SensorMetric>,
    val stats: Map<String, SensorStats>,
    val latest: SensorReading?,
    val readings: List<SensorReading>,
) {
    fun orderedMetrics(): List<SensorMetric> {
        val order = listOf("temperature", "humidity", "nh3", "co2", "light", "illumination")
        return metrics.sortedBy { metric ->
            order.indexOf(metric.key).takeIf { it >= 0 } ?: order.size
        }
    }

    fun trendMetric(): SensorMetric? =
        orderedMetrics().firstOrNull { it.key == "temperature" }
            ?: orderedMetrics().firstOrNull()
}

data class CameraInput(
    val name: String,
    val address: String,
    val port: String,
    val mode: String,
    val username: String,
    val password: String,
    val insecureTls: Boolean,
    val rosTopic: String = "/image_raw",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("address", address)
        if (port.isBlank()) put("port", JSONObject.NULL) else put("port", port.toIntOrNull() ?: port)
        put("mode", mode)
        put("ros_topic", rosTopic)
        put("username", username)
        put("password", password)
        put("insecure_tls", insecureTls)
    }
}

object CameraRelayInput {
    /**
     * Preserve the actual source type when a camera saved on this device is
     * registered with Go for a later cross-subnet session. Treating every
     * saved camera as MJPEG would turn a ROS bridge into a plain video URL.
     */
    fun forGo(camera: Camera): CameraInput = CameraInput(
        name = camera.name,
        address = camera.url,
        port = "",
        mode = when {
            camera.isRos -> "ros"
            camera.isMjpeg -> "mjpeg"
            else -> "detector"
        },
        username = camera.username,
        password = camera.password,
        insecureTls = camera.insecureTls,
        rosTopic = camera.rosTopic,
    )
}

fun parseCamera(json: JSONObject): Camera = Camera(
    id = json.optString("id"),
    name = json.optString("name", "摄像头"),
    url = json.optString("url"),
    mode = json.optString("mode", "detector"),
    rosTopic = json.optString("ros_topic"),
    hasCredentials = json.optBoolean("has_credentials", false),
    direct = json.optBoolean("direct", false),
    insecureTls = json.optBoolean("insecure_tls", false),
)

fun Camera.toLocalJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("url", url)
    put("mode", mode)
    put("ros_topic", rosTopic)
    put("has_credentials", hasCredentials)
    put("direct", direct)
    put("insecure_tls", insecureTls)
    put("username", username)
    put("password", password)
}

fun parseLocalCamera(json: JSONObject): Camera {
    val username = json.optString("username")
    val password = json.optString("password")
    return Camera(
        id = json.optString("id"),
        name = json.optString("name", "IP 摄像头"),
        url = json.optString("url"),
        mode = json.optString("mode", "mjpeg"),
        rosTopic = json.optString("ros_topic"),
        hasCredentials = username.isNotBlank() || password.isNotBlank(),
        direct = true,
        insecureTls = json.optBoolean("insecure_tls", false),
        username = username,
        password = password,
    )
}

fun parseInferenceNode(json: JSONObject): InferenceNode? {
    val mode = InferenceMode.fromStorage(json.optString("engine"))
    if (mode == InferenceMode.NONE) return null
    return InferenceNode(
        mode = mode,
        name = json.optString("name", when (mode) {
            InferenceMode.CPU -> "手机 CPU"
            InferenceMode.NPU -> "NPU 推理节点"
            InferenceMode.GPU -> "GPU 推理节点"
            InferenceMode.NONE -> "未配置"
        }),
        url = json.optString("url"),
        builtin = json.optBoolean("builtin", mode == InferenceMode.CPU),
        available = json.optBoolean("available", mode == InferenceMode.CPU),
        detail = json.optString("detail"),
        hasCredentials = json.optBoolean("has_credentials", false),
    )
}

fun parseInferenceNodes(json: JSONObject): List<InferenceNode> {
    val array = json.optJSONArray("nodes") ?: return listOf(InferenceNodeCatalog.cpu())
    val parsed = (0 until array.length()).mapNotNull { index ->
        array.optJSONObject(index)?.let(::parseInferenceNode)
    }
    return parsed.ifEmpty { listOf(InferenceNodeCatalog.cpu()) }
}

fun parseDetectionInference(json: JSONObject): DetectionInference {
    val array = json.optJSONArray("detections")
    val detections = (0 until (array?.length() ?: 0)).mapNotNull { index ->
        val item = array?.optJSONObject(index) ?: return@mapNotNull null
        val label = item.optString("label", "class ${item.optInt("class_id", 0)}")
        val classId = if (item.has("class_id")) {
            item.optInt("class_id", 0)
        } else {
            when (label.lowercase()) {
                "person" -> YoloDetection.PERSON_CLASS_ID
                "bird" -> 14
                else -> 999
            }
        }
        YoloDetection(
            classId = classId,
            label = label,
            confidence = item.optDouble("confidence", 0.0).toFloat(),
            left = item.optDouble("left", 0.0).toFloat(),
            top = item.optDouble("top", 0.0).toFloat(),
            right = item.optDouble("right", 0.0).toFloat(),
            bottom = item.optDouble("bottom", 0.0).toFloat(),
        )
    }
    return DetectionInference(
        detections = detections,
        inferenceMs = json.optDouble("inference_ms", 0.0).toLong(),
        postprocessMs = json.optDouble("postprocess_ms", 0.0).toLong(),
    )
}

fun parseRosTopic(json: JSONObject): RosTopic = RosTopic(
    name = json.optString("name"),
    type = json.optString("type"),
    publishers = json.optJSONArray("publishers").stringList(),
    available = json.optBoolean("available", false),
    ambiguous = json.optBoolean(
        "ambiguous",
        json.optJSONArray("publishers")?.length()?.let { it > 1 } ?: false,
    ),
)

fun parseRosDiscovery(json: JSONObject): RosDiscovery = RosDiscovery(
    source = json.optString("source"),
    currentTopic = json.optString("current_topic"),
    topics = (0 until (json.optJSONArray("topics")?.length() ?: 0)).mapNotNull { index ->
        json.optJSONArray("topics")?.optJSONObject(index)?.let(::parseRosTopic)
    },
    detail = json.optString("detail"),
)

private fun JSONArray?.stringList(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { index ->
        optString(index).takeIf { it.isNotBlank() }
    }
}

fun parseLog(json: JSONObject, cameraId: String = ""): AlertLog {
    val idValue = json.opt("id")
    val snapshot = json.optString("snapshot")
        .ifBlank { json.optString("snap").let { if (it.isBlank()) "" else "/$it" } }
    return AlertLog(
        id = idValue?.toString().orEmpty(),
        time = json.optString("time"),
        snap = SnapshotPaths.rewrite(snapshot, cameraId),
        count = json.optInt("count", 0),
        cameraId = cameraId,
    )
}

fun parseStatus(json: JSONObject): DetectionStatus {
    val settingsJson = json.optJSONObject("settings")
    val lastEventJson = json.optJSONObject("last_event")
    return DetectionStatus(
        persons = json.optInt("person_count", 0),
        alertActive = json.optBoolean("alert_active", false),
        lastTime = json.optString("last_time"),
        consecutiveFrames = json.optInt("consecutive_frame", 0),
        debounceFrames = json.optInt(
            "debounce_frames",
            settingsJson?.optInt("debounce_frames", 3) ?: 3,
        ),
        cameraOnline = json.optBoolean("camera_online", false),
        detectionEnabled = json.optBoolean("detection_enabled", true),
        alertsToday = json.optInt("alerts_today", 0),
        totalAlerts = json.optInt("total_alerts", 0),
        framesAnalyzed = json.optLong("frames_analyzed", 0),
        fps = json.optDouble("fps", 0.0),
        inferenceMs = json.optDouble("inference_ms", 0.0),
        uptimeSeconds = json.optLong("uptime_seconds", 0),
        statusText = json.optString("status_text"),
        lastEvent = lastEventJson?.let { parseLog(it) },
        settings = settingsJson?.let {
            DetectionSettings(
                debounceFrames = it.optInt("debounce_frames", 3),
                alertCooldown = it.optDouble("alert_cooldown", 8.0),
                confidence = it.optDouble("confidence", 0.4),
            )
        },
        videoSource = json.optString("video_source"),
        rosTopic = json.optString("ros_topic"),
    )
}

fun parseSettings(json: JSONObject): DetectionSettings = DetectionSettings(
    debounceFrames = json.optInt("debounce_frames", 3),
    alertCooldown = json.optDouble("alert_cooldown", 8.0),
    confidence = json.optDouble("confidence", 0.4),
)

fun parseLogs(array: JSONArray, cameraId: String): List<AlertLog> =
    (0 until array.length()).mapNotNull { index ->
        array.optJSONObject(index)?.let { parseLog(it, cameraId) }
    }

fun parseDevices(array: JSONArray): List<DeviceSession> =
    (0 until array.length()).mapNotNull { index ->
        array.optJSONObject(index)?.let {
            DeviceSession(
                id = it.optString("id"),
                name = it.optString("device_name", "浏览器设备"),
                ip = it.optString("ip"),
                createdAt = it.optString("created_at"),
                lastSeenAt = it.optString("last_seen_at"),
                current = it.optBoolean("current", false),
                expiresInHours = it.optInt("expires_in_hours", 0),
            )
        }
    }

fun parseSensorSnapshot(json: JSONObject): SensorSnapshot {
    val metrics = json.optJSONArray("metrics").let { array ->
        (0 until (array?.length() ?: 0)).mapNotNull { index ->
            array?.optJSONObject(index)?.let { item ->
                SensorMetric(
                    key = item.optString("key"),
                    unit = item.optString("unit"),
                )
            }?.takeIf { it.key.isNotBlank() }
        }
    }
    val statsJson = json.optJSONObject("stats") ?: JSONObject()
    val stats = metrics.associate { metric ->
        val item = statsJson.optJSONObject(metric.key) ?: JSONObject()
        metric.key to SensorStats(
            min = item.optDouble("min", 0.0),
            max = item.optDouble("max", 0.0),
            average = item.optDouble("average", 0.0),
            latest = item.optDouble("latest", 0.0),
            change = item.optDouble("change", 0.0),
            samples = item.optInt("samples", 0),
        )
    }
    val readingsJson = json.optJSONArray("readings")
    val readings = (0 until (readingsJson?.length() ?: 0)).mapNotNull { index ->
        readingsJson?.optJSONObject(index)?.let(::parseSensorReading)
    }
    return SensorSnapshot(
        source = json.optString("source"),
        dataset = json.optString("dataset"),
        simulated = json.optBoolean("simulated", false),
        count = json.optInt("count", readings.size),
        from = json.optString("from"),
        to = json.optString("to"),
        sampleIntervalSeconds = json.optInt("sample_interval_seconds", 0),
        metrics = metrics,
        stats = stats,
        latest = json.optJSONObject("latest")?.let(::parseSensorReading),
        readings = readings,
    )
}

private fun parseSensorReading(json: JSONObject): SensorReading {
    val valuesJson = json.optJSONObject("values") ?: JSONObject()
    val values = valuesJson.keys().asSequence().associateWith { key ->
        valuesJson.optDouble(key, Double.NaN)
    }.filterValues { it.isFinite() }
    return SensorReading(
        time = json.optString("time"),
        timestamp = json.optDouble("timestamp", 0.0),
        values = values,
    )
}
