package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CameraAddressTest {
    @Test
    fun normalizesIpAndSeparatePort() {
        val result = CameraAddress.normalize("192.168.1.101", "8080")
        assertEquals("http://192.168.1.101:8080", result.url)
        assertEquals("192.168.1.101", result.host)
        assertEquals(8080, result.port)
    }

    @Test
    fun usesProtocolDefaultPorts() {
        assertEquals(
            "http://camera.lan:8080",
            CameraAddress.normalize("http://camera.lan").url,
        )
        assertEquals(
            "https://camera.example:443",
            CameraAddress.normalize("https://camera.example").url,
        )
    }

    @Test
    fun keepsTokenQueryAndIgnoresTrailingSlash() {
        val result = CameraAddress.normalize("https://camera.example/live/?token=abc123")
        assertEquals("https://camera.example:443/live?token=abc123", result.url)
    }

    @Test
    fun supportsIpv6() {
        val result = CameraAddress.normalize("[fd00::20]", "9000")
        assertEquals("http://[fd00::20]:9000", result.url)
        assertEquals("fd00::20", result.host)
    }

    @Test
    fun infersAndroidCameraMjpegMode() {
        val result = CameraAddress.normalize("https://192.168.1.100:4444")
        assertEquals("mjpeg", result.inferredMode())
    }

    @Test
    fun explicitDetectorModeOverridesPortInference() {
        val result = CameraAddress.normalize("https://camera.example:4444/live")
        assertEquals("detector", CameraAddress.resolveMode("detector", result))
    }

    @Test
    fun rejectsUnsupportedAddresses() {
        assertThrows(IllegalArgumentException::class.java) {
            CameraAddress.normalize("ftp://192.168.1.10")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CameraAddress.normalize("http://user:pass@192.168.1.10")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CameraAddress.normalize("192.168.1.10", "70000")
        }
    }

    @Test
    fun rewritesNestedSnapshotForCameraProxy() {
        val value = SnapshotPaths.rewrite("/snap/2026-12-05_12-00.jpg", "cam 1")
        assertEquals("/api/cameras/cam%201/snap/2026-12-05_12-00.jpg", value)
    }

    @Test
    fun rejectsPathTraversalInSnapshot() {
        assertEquals("", SnapshotPaths.rewrite("/snap/../secret.jpg", "camera"))
    }
}
