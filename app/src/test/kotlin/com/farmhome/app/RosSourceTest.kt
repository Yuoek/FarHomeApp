package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RosSourceTest {
    @Test
    fun explicitRosModeIsPreserved() {
        val address = CameraAddress.normalize("192.168.0.2", "8090")
        assertEquals("ros", CameraAddress.resolveMode("ros", address))
    }

    @Test
    fun rosCameraDistinguishesSourceMode() {
        val camera = Camera(
            id = "ros-1",
            name = "PC ROS camera",
            url = "http://192.168.0.2:8090",
            mode = "ros",
            rosTopic = "/image_raw",
        )
        assertTrue(camera.isRos)
        assertFalse(camera.isMjpeg)
        assertEquals("/image_raw", camera.rosTopic)
    }

    @Test
    fun topicsExposePublisherState() {
        val discovery = RosDiscovery(
            source = "ros",
            currentTopic = "/image_raw",
            topics = listOf(
                RosTopic(
                    name = "/image_raw",
                    type = "sensor_msgs/msg/Image",
                    publishers = listOf("/pc_camera"),
                    available = true,
                ),
                RosTopic(
                    name = "/camera/preview",
                    type = "sensor_msgs/msg/Image",
                    available = false,
                ),
            ),
        )
        assertEquals("/image_raw", discovery.currentTopic)
        assertEquals(2, discovery.topics.size)
        assertEquals("/pc_camera", discovery.topics.first().publisherLabel)
        assertTrue(discovery.topics.first().available)
        assertFalse(discovery.topics.last().available)
    }

    @Test
    fun statusFromAnotherRosTopicIsRejected() {
        val camera = Camera(
            id = "ros-kitchen",
            name = "Kitchen",
            url = "http://192.168.0.2:8090",
            mode = "ros",
            rosTopic = "/kitchen/image",
        )
        val matching = DetectionStatus(videoSource = "ros", rosTopic = "/kitchen/image")
        val oldCamera = DetectionStatus(videoSource = "ros", rosTopic = "/barn/image")
        val mjpeg = DetectionStatus(videoSource = "mjpeg", rosTopic = "")

        assertTrue(RosSubscriptionPolicy.statusMatches(camera, matching))
        assertFalse(RosSubscriptionPolicy.statusMatches(camera, oldCamera))
        assertFalse(RosSubscriptionPolicy.statusMatches(camera, mjpeg))
        assertEquals("ros-kitchen|/kitchen/image", RosSubscriptionPolicy.key(camera))
    }

    @Test
    fun topicWithMultiplePublishersIsMarkedAmbiguous() {
        val shared = RosTopic(
            name = "/image_raw",
            publishers = listOf("/usb_cam", "/farm_camera_publisher"),
            available = true,
        )
        val isolated = RosTopic(
            name = "/farm_camera/image_raw",
            publishers = listOf("/farm_camera_publisher"),
            available = true,
        )

        assertTrue(shared.ambiguous)
        assertFalse(isolated.ambiguous)
    }

    @Test
    fun automaticallyAssignsDedicatedFarmCameraTopic() {
        val discovery = RosDiscovery(
            currentTopic = "/image_raw",
            topics = listOf(
                RosTopic(
                    name = "/image_raw",
                    publishers = listOf("/usb_cam", "/farm_camera_publisher"),
                    available = true,
                ),
                RosTopic(
                    name = "/farm_camera/image_raw",
                    publishers = listOf("/farm_camera_publisher"),
                    available = true,
                ),
            ),
        )
        assertEquals("/farm_camera/image_raw", RosTopicSelection.best(discovery))
    }

    @Test
    fun automaticRosSelectionRefusesAmbiguousTopics() {
        val discovery = RosDiscovery(
            topics = listOf(
                RosTopic(
                    name = "/image_raw",
                    publishers = listOf("/usb_cam", "/farm_camera_publisher"),
                    available = true,
                ),
            ),
        )
        assertEquals(null, RosTopicSelection.best(discovery))
    }

    @Test
    fun crossSubnetRelayRegistrationPreservesSourceType() {
        val ros = CameraRelayInput.forGo(
            Camera(
                id = "ros-remote",
                name = "Remote ROS",
                url = "http://192.168.0.2:8095",
                mode = "ros",
                rosTopic = "/farm_camera/image_raw",
                username = "operator",
                password = "secret",
                insecureTls = true,
            ),
        )
        assertEquals("ros", ros.mode)
        assertEquals("/farm_camera/image_raw", ros.rosTopic)
        assertEquals("operator", ros.username)
        assertEquals("secret", ros.password)
        assertTrue(ros.insecureTls)

        val mjpeg = CameraRelayInput.forGo(
            Camera(
                id = "ip-remote",
                name = "Remote IP",
                url = "https://192.168.0.3:4444",
                mode = "mjpeg",
            ),
        )
        assertEquals("mjpeg", mjpeg.mode)

        val detector = CameraRelayInput.forGo(
            Camera(
                id = "detector-remote",
                name = "Remote detector",
                url = "http://192.168.0.4:8080",
                mode = "detector",
            ),
        )
        assertEquals("detector", detector.mode)
    }
}
