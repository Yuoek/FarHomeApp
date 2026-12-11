package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectCameraNetworkingTest {
    @Test
    fun detectsIpCameraOnSameSubnet() {
        val local = listOf("192.168.1.37/24")
        assertTrue(LanAddress.isSameSubnet("https://192.168.1.101:4444", local))
        assertTrue(LanAddress.isSameSubnet("192.168.1.100:4444", local))
        assertFalse(LanAddress.isSameSubnet("192.168.2.101:4444", local))
    }

    @Test
    fun honorsNonSlash24Prefixes() {
        val local = listOf("10.20.0.10/16")
        assertTrue(LanAddress.isSameSubnet("https://10.20.201.4:4444", local))
        assertFalse(LanAddress.isSameSubnet("https://10.21.201.4:4444", local))
    }

    @Test
    fun buildsDirectInfoAndStreamUrlsWithoutGoProxy() {
        val root = "https://192.168.1.101:4444"
        assertEquals(
            "https://192.168.1.101:4444/video/mjpeg",
            CameraDirectUrls.streamUrl(root),
        )
        assertEquals(
            "https://192.168.1.101:4444/info.json",
            CameraDirectUrls.infoUrl(root),
        )
        assertEquals(
            "https://192.168.1.101:4444/info.json",
            CameraDirectUrls.infoUrl("$root/video/mjpeg"),
        )
    }

    @Test
    fun buildsDirectRawStreamForRosVideoBridge() {
        val camera = Camera(
            id = "ros-direct",
            name = "PC ROS",
            url = "http://192.168.1.102:8095",
            mode = "ros",
            rosTopic = "/image_raw",
            direct = true,
        )
        assertEquals(
            "http://192.168.1.102:8095/raw",
            CameraDirectUrls.streamUrl(camera),
        )
        assertEquals(
            "http://192.168.1.102:8095/api/ros/topics",
            CameraDirectUrls.rosTopicsUrl(camera.url),
        )
        assertEquals(
            "http://192.168.1.102:8095/api/status",
            CameraDirectUrls.statusUrl(camera.url),
        )
    }

    @Test
    fun buildsBoundedScanHostsForWideSubnets() {
        val hosts = LanAddress.scanHostAddresses(listOf("10.20.30.40/16"), maxHosts = 254)
        assertTrue(hosts.size <= 254)
        assertTrue("10.20.30.40" in hosts)
        assertFalse("10.20.0.1" in hosts)
        assertFalse("10.21.0.1" in hosts)
    }

    @Test
    fun marksSameLanCameraAsDirect() {
        val camera = Camera(
            id = "server-camera",
            name = "IP camera",
            url = "https://192.168.1.100:4444",
            mode = "mjpeg",
        )
        val direct = CameraTransportPolicy.markDirect(camera, listOf("192.168.1.50/24"))
        assertTrue(direct.direct)
        assertTrue(direct.insecureTls)
        assertFalse(
            CameraTransportPolicy.markDirect(camera, listOf("192.168.9.50/24")).direct,
        )
    }

    @Test
    fun marksSameLanRosVideoBridgeAsDirect() {
        val camera = Camera(
            id = "ros-server",
            name = "PC ROS",
            url = "http://192.168.1.102:8095",
            mode = "ros",
            rosTopic = "/image_raw",
        )
        val direct = CameraTransportPolicy.markDirect(
            camera,
            listOf("192.168.1.50/24"),
        )
        assertTrue(direct.direct)
        assertTrue(CameraTransportPolicy.sameSubnet(direct, listOf("192.168.1.50/24")))
    }
}
