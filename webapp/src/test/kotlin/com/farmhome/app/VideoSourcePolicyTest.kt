package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSourcePolicyTest {
    private val ip = Camera("ip", "IP", "http://192.168.1.20:4444", "mjpeg")
    private val ros = Camera(
        "ros",
        "ROS",
        "http://192.168.1.21:8095",
        "ros",
        rosTopic = "/farm_camera/image_raw",
    )

    @Test
    fun everyAppLaunchStartsWithTheLocalCamera() {
        assertTrue(VideoSourcePolicy.startsWithPhoneSource())
    }

    @Test
    fun repeatedSpinnerRestorationDoesNotRestartTheVideoSource() {
        assertFalse(
            VideoSourcePolicy.shouldApplySourceSelection(
                restoring = false,
                selectedKey = "camera:ip",
                activeKey = "camera:ip",
            ),
        )
        assertTrue(
            VideoSourcePolicy.shouldApplySourceSelection(
                restoring = false,
                selectedKey = "camera:ros",
                activeKey = "camera:ip",
            ),
        )
    }

    
    fun directOnlyDoesNotForcePhonePreviewWhenCameraIsSelected() {
        assertFalse(VideoSourcePolicy.shouldStartPhoneCamera(phoneSource = false))
        assertTrue(VideoSourcePolicy.shouldStartPhoneCamera(phoneSource = true))
    }

    @Test
    fun ipAndRosSourcesStayIndependent() {
        val cameras = listOf(ip, ros)
        assertEquals(listOf(ip), VideoSourcePolicy.candidates(cameras, VideoSourceKind.IP))
        assertEquals(listOf(ros), VideoSourcePolicy.candidates(cameras, VideoSourceKind.ROS))
        assertEquals(ros, VideoSourcePolicy.firstCamera(cameras, VideoSourceKind.ROS))
    }
}
