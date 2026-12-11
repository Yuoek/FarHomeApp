package com.farmhome.app

enum class InferenceMode(val storageValue: String) {
    NONE("none"),
    CPU("cpu"),
    NPU("npu"),
    GPU("gpu"),
    ;

    val isRemote: Boolean get() = this == NPU || this == GPU
    val isEnabled: Boolean get() = this != NONE

    companion object {
        fun fromStorage(value: String?): InferenceMode =
            when (value?.lowercase()) {
                // "local" was the pre-1.9 name for the on-device CPU engine.
                "local" -> CPU
                else -> entries.firstOrNull { it.storageValue == value?.lowercase() } ?: NONE
            }
    }
}

data class InferenceNode(
    val mode: InferenceMode,
    val name: String,
    val url: String = "",
    val builtin: Boolean = false,
    val available: Boolean = false,
    val detail: String = "",
    val hasCredentials: Boolean = false,
    val direct: Boolean = false,
)

object InferenceNodeCatalog {
    fun cpu(): InferenceNode = InferenceNode(
        mode = InferenceMode.CPU,
        name = "手机 CPU",
        builtin = true,
        available = true,
        detail = "App 内置 TFLite 推理",
    )

    fun withCpu(nodes: Map<InferenceMode, InferenceNode>): Map<InferenceMode, InferenceNode> =
        nodes + (InferenceMode.CPU to cpu())

    /**
     * A node discovered on the local network is used directly. Go remains a
     * fallback for configured nodes that are not reachable from the phone.
     */
    fun merge(
        directNodes: List<InferenceNode>,
        remoteNodes: List<InferenceNode>,
    ): Map<InferenceMode, InferenceNode> {
        val merged = linkedMapOf<InferenceMode, InferenceNode>()
        remoteNodes.forEach { node ->
            if (node.mode != InferenceMode.NONE) merged[node.mode] = node
        }
        directNodes.forEach { node ->
            if (node.mode == InferenceMode.NONE) return@forEach
            val fallback = merged[node.mode]
            if (node.available || fallback?.available != true) {
                merged[node.mode] = node.copy(direct = true)
            }
        }
        return withCpu(merged)
    }

    fun supports(
        mode: InferenceMode,
        nodes: Map<InferenceMode, InferenceNode>,
    ): Boolean = when (mode) {
        InferenceMode.NONE -> true
        InferenceMode.CPU -> true
        InferenceMode.NPU, InferenceMode.GPU -> nodes[mode]?.available == true
    }

    fun resolve(
        preferred: InferenceMode?,
        nodes: Map<InferenceMode, InferenceNode>,
        fallback: InferenceMode = InferenceMode.NONE,
    ): InferenceMode {
        val candidate = preferred ?: fallback
        return candidate.takeIf { supports(it, nodes) } ?: InferenceMode.NONE
    }

    fun availabilitySummary(nodes: Map<InferenceMode, InferenceNode>): String = buildString {
        append("CPU 已配置")
        listOf(InferenceMode.NPU, InferenceMode.GPU).forEach { mode ->
            val node = nodes[mode]
            append(" · ")
            append(mode.name)
            append(' ')
            append(
                when {
                    node == null -> "未配置"
                    node.available -> "节点在线"
                    else -> "节点离线"
                },
            )
        }
    }
}

object RosSubscriptionPolicy {
    fun key(camera: Camera): String =
        "${camera.id}|${camera.rosTopic.ifBlank { "/image_raw" }}"

    /**
     * The PC ROS video bridge owns one active image subscription. If another
     * client switches that subscription, status from the old video topic must
     * not be applied to this screen.
     */
    fun statusMatches(camera: Camera, status: DetectionStatus): Boolean {
        if (!camera.isRos) return true
        if (status.videoSource.isNotBlank() && status.videoSource != "ros") return false
        val expected = camera.rosTopic.ifBlank { "/image_raw" }
        return status.rosTopic.isBlank() || status.rosTopic == expected
    }
}
