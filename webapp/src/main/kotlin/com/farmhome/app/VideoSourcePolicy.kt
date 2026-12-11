package com.farmhome.app

enum class VideoSourceKind {
    PHONE,
    IP,
    ROS,
    ;

    companion object {
        fun forCamera(camera: Camera?): VideoSourceKind =
            when {
                camera == null -> PHONE
                camera.isRos -> ROS
                else -> IP
            }
    }
}

object VideoSourcePolicy {
    /**
     * App startup always starts with the local camera. Saved IP/ROS sources
     * remain available for an explicit switch inside the monitor page.
     */
    fun startsWithPhoneSource() = true

    fun candidates(
        cameras: List<Camera>,
        kind: VideoSourceKind,
    ): List<Camera> = when (kind) {
        VideoSourceKind.PHONE -> emptyList()
        VideoSourceKind.IP -> cameras.filterNot { it.isRos }
        VideoSourceKind.ROS -> cameras.filter { it.isRos }
    }

    fun firstCamera(
        cameras: List<Camera>,
        kind: VideoSourceKind,
        preferredId: String = "",
    ): Camera? {
        val candidates = candidates(cameras, kind)
        return candidates.firstOrNull { it.id == preferredId } ?: candidates.firstOrNull()
    }

    /**
     * directOnly disables Go, but it does not select the phone camera. This
     * distinction keeps saved LAN IP/ROS sources usable without a server.
     */
    fun shouldStartPhoneCamera(phoneSource: Boolean): Boolean = phoneSource

    /** Spinner restoration can dispatch the same item repeatedly. */
    fun shouldApplySourceSelection(
        restoring: Boolean,
        selectedKey: String,
        activeKey: String,
    ): Boolean = !restoring && selectedKey != activeKey
}
