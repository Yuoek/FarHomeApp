package com.farmhome.app

/**
 * Android IP Camera holds the hardware camera while its server is running.
 * In that mode the phone camera source can consume the same physical camera
 * through the local MJPEG server instead of competing for Camera2 access.
 */
object LocalIpCameraFallback {
    const val DISPLAY_NAME = "本地摄像头 · 本机 IP 视频"
    const val PORT = 4444

    fun candidates(localCidrs: List<String>): List<String> {
        val addresses = linkedSetOf<String>()
        localCidrs.forEach { cidr ->
            cidr.substringBefore('/').trim().takeIf { it.isNotBlank() }?.let(addresses::add)
        }
        addresses += "127.0.0.1"
        return buildList {
            addresses.forEach { address ->
                add("https://$address:$PORT")
            }
            addresses.forEach { address ->
                add("http://$address:$PORT")
            }
        }
    }

    fun camera(baseUrl: String): Camera = Camera(
        id = StableId.directCamera("local-ip-camera|$baseUrl"),
        name = DISPLAY_NAME,
        url = baseUrl.trimEnd('/'),
        mode = "mjpeg",
        direct = true,
        insecureTls = true,
    )

    fun probe(localCidrs: List<String> = LocalNetwork.ipv4Cidrs()): Camera? =
        candidates(localCidrs).firstNotNullOfOrNull { baseUrl ->
            val camera = camera(baseUrl)
            runCatching { DirectCameraClient.probe(camera) }.getOrNull()?.let { camera }
        }
}
