package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewGeometryTest {
    @Test
    fun cameraRotationFollowsPortraitAndLandscapeDisplay() {
        assertEquals(
            90,
            CameraDisplayRotation.clockwise(
                sensorOrientation = 90,
                frontFacing = false,
                displayRotationDegrees = 0,
            ),
        )
        assertEquals(
            0,
            CameraDisplayRotation.clockwise(
                sensorOrientation = 90,
                frontFacing = false,
                displayRotationDegrees = 90,
            ),
        )
        assertEquals(
            180,
            CameraDisplayRotation.clockwise(
                sensorOrientation = 90,
                frontFacing = false,
                displayRotationDegrees = 270,
            ),
        )
    }

    @Test
    fun portraitRotationFitsFourByThreeCameraWithoutStretching() {
        val geometry = PreviewGeometry(
            viewWidth = 360,
            viewHeight = 220,
            sourceWidth = 640,
            sourceHeight = 480,
            sourceRotation = 90,
            fill = false,
        )

        assertEquals(480, geometry.rotatedSourceWidth)
        assertEquals(640, geometry.rotatedSourceHeight)
        assertEquals(165f, geometry.frameWidth, 0.001f)
        assertEquals(220f, geometry.frameHeight, 0.001f)
        assertEquals(0.75f, geometry.frameWidth / geometry.frameHeight, 0.001f)
    }

    @Test
    fun fillModeUsesOneUniformScale() {
        val geometry = PreviewGeometry(
            viewWidth = 360,
            viewHeight = 220,
            sourceWidth = 640,
            sourceHeight = 480,
            sourceRotation = 90,
            fill = true,
        )

        assertEquals(360f, geometry.frameWidth, 0.001f)
        assertEquals(480f, geometry.frameHeight, 0.001f)
        assertEquals(0.75f, geometry.frameWidth / geometry.frameHeight, 0.001f)
    }

    @Test
    fun landscapeAndUpsideDownRotationsPreserveSourceAspect() {
        listOf(0, 180, -90, 450).forEach { rotation ->
            val geometry = PreviewGeometry(
                viewWidth = 300,
                viewHeight = 500,
                sourceWidth = 1280,
                sourceHeight = 720,
                sourceRotation = rotation,
                fill = false,
            )
            val sourceAspect = geometry.rotatedSourceWidth.toFloat() /
                geometry.rotatedSourceHeight.toFloat()
            assertEquals(sourceAspect, geometry.frameWidth / geometry.frameHeight, 0.001f)
        }
    }
}
