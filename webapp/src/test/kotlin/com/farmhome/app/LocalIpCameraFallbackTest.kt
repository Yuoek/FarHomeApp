package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalIpCameraFallbackTest {
    @Test
    fun prefersTheCurrentLanAddressBeforeLoopback() {
        assertEquals(
            listOf(
                "https://192.168.26.52:4444",
                "https://127.0.0.1:4444",
                "http://192.168.26.52:4444",
                "http://127.0.0.1:4444",
            ),
            LocalIpCameraFallback.candidates(listOf("192.168.26.52/24")),
        )
    }

    @Test
    fun localFallbackUsesDirectMjpegWithoutGo() {
        val camera = LocalIpCameraFallback.camera("https://127.0.0.1:4444")
        assertTrue(camera.direct)
        assertTrue(camera.insecureTls)
        assertTrue(camera.isMjpeg)
    }
}
