package com.farmhome.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import java.net.HttpCookie
import java.util.UUID

class Preferences(context: Context) {
    private val values: SharedPreferences =
        context.getSharedPreferences("farm_home", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = values.getString("base_url", BuildConfig.FARMHOME_API_BASE_URL).orEmpty().trim().trimEnd('/')
        set(value) = values.edit().putString("base_url", value).apply()

    var hugoApiBaseUrl: String
        get() = values.getString(
            "hugo_api_base_url",
            HugoApiEndpoints.defaultBaseUrl,
        ).orEmpty().ifBlank { HugoApiEndpoints.defaultBaseUrl }
        set(value) {
            values.edit().putString(
                "hugo_api_base_url",
                HugoApiEndpoints.normalizeBaseUrl(value) ?: HugoApiEndpoints.defaultBaseUrl,
            ).apply()
        }

    var language: String
        get() = values.getString("language", "zh-CN").orEmpty()
        set(value) = values.edit().putString("language", value).apply()

    var darkTheme: Boolean
        get() = values.getBoolean("dark_theme", false)
        set(value) = values.edit().putBoolean("dark_theme", value).apply()

    var illustrationOpacity: Float
        get() = values.getFloat("illustration_opacity", 1f).coerceIn(0.2f, 1f)
        set(value) = values.edit().putFloat(
            "illustration_opacity",
            value.coerceIn(0.2f, 1f),
        ).apply()

    var selectedCameraId: String
        get() = values.getString("camera_id", "").orEmpty()
        set(value) = values.edit().putString("camera_id", value).apply()

    var lanOnlyMode: Boolean
        get() = values.getBoolean("lan_only_mode", false)
        set(value) = values.edit().putBoolean("lan_only_mode", value).apply()

    var phoneOnlyMode: Boolean
        get() = values.getBoolean("phone_only_mode", false)
        set(value) = values.edit().putBoolean("phone_only_mode", value).apply()

    var videoAspectRatio: VideoAspectRatio
        get() = VideoAspectRatio.fromStorage(
            values.getString("video_aspect_ratio", VideoAspectRatio.DEFAULT.storageValue),
        )
        set(value) =
            values.edit().putString("video_aspect_ratio", value.storageValue).apply()

    var orientationMode: AppOrientationMode
        get() = AppOrientationMode.fromStorage(
            values.getString("orientation_mode", AppOrientationMode.DEFAULT.storageValue),
        )
        set(value) =
            values.edit().putString("orientation_mode", value.storageValue).apply()

    var soundAlerts: Boolean
        get() = values.getBoolean("sound_alerts", true)
        set(value) = values.edit().putBoolean("sound_alerts", value).apply()

    var notifications: Boolean
        get() = values.getBoolean("notifications", false)
        set(value) = values.edit().putBoolean("notifications", value).apply()

    var sensorsVisible: Boolean
        get() = values.getBoolean("sensors_visible", true)
        set(value) = values.edit().putBoolean("sensors_visible", value).apply()

    var appNewsSeenKey: String
        get() = values.getString("app_news_seen_key", "").orEmpty()
        set(value) = values.edit().putString("app_news_seen_key", value).apply()

    var onDeviceConfidence: Float
        get() = values.getFloat("on_device_confidence", 0.40f).coerceIn(0.10f, 0.95f)
        set(value) = values.edit().putFloat(
            "on_device_confidence",
            value.coerceIn(0.10f, 0.95f),
        ).apply()

    var onDeviceDebounceFrames: Int
        get() = values.getInt("on_device_debounce_frames", 3).coerceIn(1, 10)
        set(value) = values.edit().putInt(
            "on_device_debounce_frames",
            value.coerceIn(1, 10),
        ).apply()

    var onDeviceCooldownSeconds: Int
        get() = values.getInt("on_device_cooldown_seconds", 8).coerceIn(2, 60)
        set(value) = values.edit().putInt(
            "on_device_cooldown_seconds",
            value.coerceIn(2, 60),
        ).apply()

    var phoneInferenceMode: InferenceMode
        get() = InferenceMode.fromStorage(
            values.getString("phone_inference_mode", InferenceMode.NONE.storageValue),
        )
        set(value) = values.edit().putString("phone_inference_mode", value.storageValue).apply()

    var phoneCameraLens: PhoneCameraLens
        get() = PhoneCameraLens.fromStorage(
            values.getString("phone_camera_lens", PhoneCameraLens.DEFAULT.storageValue),
        )
        set(value) =
            values.edit().putString("phone_camera_lens", value.storageValue).apply()

    fun directCameras(): List<Camera> {
        val encoded = values.getString("direct_cameras", "").orEmpty()
        if (encoded.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(encoded)
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let(::parseLocalCamera)
                    ?.takeIf { it.url.isNotBlank() && it.id.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    fun saveDirectCamera(camera: Camera) {
        val cameras = directCameras()
            .filterNot { it.id == camera.id || it.url.equals(camera.url, ignoreCase = true) }
            .toMutableList()
        cameras.add(camera.copy(direct = true))
        val array = JSONArray()
        cameras.forEach { array.put(it.toLocalJson()) }
        values.edit().putString("direct_cameras", array.toString()).commit()
    }

    fun removeDirectCamera(cameraId: String) {
        val array = JSONArray()
        directCameras().filterNot { it.id == cameraId }.forEach { array.put(it.toLocalJson()) }
        values.edit().putString("direct_cameras", array.toString()).commit()
    }

    fun inferenceOverride(cameraId: String): InferenceMode? {
        if (cameraId.isBlank()) return null
        return values.getString("inference_mode:$cameraId", null)
            ?.let(InferenceMode::fromStorage)
    }

    fun setInferenceOverride(cameraId: String, mode: InferenceMode) {
        if (cameraId.isBlank()) {
            phoneInferenceMode = mode
        } else {
            values.edit().putString("inference_mode:$cameraId", mode.storageValue).apply()
        }
    }

    fun clearInferenceOverride(cameraId: String) {
        if (cameraId.isBlank()) {
            values.edit().remove("phone_inference_mode").apply()
        } else {
            values.edit().remove("inference_mode:$cameraId").apply()
        }
    }

    fun directInferenceNodes(): List<InferenceNode> {
        val encoded = values.getString("direct_inference_nodes", "").orEmpty()
        if (encoded.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(encoded)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val mode = InferenceMode.fromStorage(item.optString("engine"))
                val url = item.optString("url").trim()
                if (!mode.isRemote || url.isBlank()) return@mapNotNull null
                InferenceNode(
                    mode = mode,
                    name = item.optString("name").ifBlank {
                        if (mode == InferenceMode.NPU) "NPU 推理节点" else "GPU 推理节点"
                    },
                    url = url,
                    available = item.optBoolean("available", false),
                    detail = item.optString("detail"),
                    direct = true,
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveDirectInferenceNode(node: InferenceNode) {
        if (!node.mode.isRemote || node.url.isBlank()) return
        val nodes = directInferenceNodes()
            .filterNot { it.mode == node.mode }
            .toMutableList()
        nodes.add(node.copy(direct = true))
        writeDirectInferenceNodes(nodes)
    }

    fun removeDirectInferenceNode(mode: InferenceMode) {
        writeDirectInferenceNodes(directInferenceNodes().filterNot { it.mode == mode })
    }

    private fun writeDirectInferenceNodes(nodes: List<InferenceNode>) {
        val array = JSONArray()
        nodes.filter { it.mode.isRemote && it.url.isNotBlank() }.forEach { node ->
            array.put(org.json.JSONObject().apply {
                put("engine", node.mode.storageValue)
                put("name", node.name)
                put("url", node.url)
                put("available", node.available)
                put("detail", node.detail)

            })
        }
        values.edit().putString("direct_inference_nodes", array.toString()).commit()
    }

    var username: String
        get() = values.getString("username", "").orEmpty()
        set(value) = values.edit().putString("username", value.take(32)).apply()

    var deviceName: String
        get() = values.getString("device_name", "").orEmpty()
        set(value) = values.edit().putString("device_name", value.take(80)).apply()

    val deviceId: String by lazy {
        values.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            values.edit().putString("device_id", it).apply()
        }
    }

    fun loadCookies(origin: String): List<HttpCookie> =
        values.getString("cookies:$origin", "").orEmpty()
            .split('\n')
            .flatMap { line ->
                if (line.isBlank()) emptyList() else HttpCookie.parse(line)
            }

    fun saveCookies(origin: String, cookies: List<HttpCookie>) {
        values.edit().putString(
            "cookies:$origin",
            cookies.filter { it.maxAge != 0L }.joinToString("\n") { it.toString() },
        ).apply()
    }

    fun clearCookies(origin: String) {
        values.edit().remove("cookies:$origin").apply()
    }
}
