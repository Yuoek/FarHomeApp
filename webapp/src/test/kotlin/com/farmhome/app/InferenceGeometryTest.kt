package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Test

class InferenceGeometryTest {
    @Test
    fun letterboxesLandscapeFrameWithoutStretching() {
        val geometry = InferenceInputGeometry(
            inputSize = 320,
            sourceWidth = 1280,
            sourceHeight = 720,
        )

        assertEquals(0.25f, geometry.scale, 0.0001f)
        assertEquals(320f, geometry.contentWidth, 0.0001f)
        assertEquals(180f, geometry.contentHeight, 0.0001f)
        assertEquals(0f, geometry.offsetX, 0.0001f)
        assertEquals(70f, geometry.offsetY, 0.0001f)
    }

    @Test
    fun mapsLandscapeDetectionBackToSourceFrame() {
        val geometry = InferenceInputGeometry(320, 1280, 720)
        val mapped = geometry.toSource(detection(left = 0.10f, top = 0.50f, right = 0.20f, bottom = 0.60f))

        assertEquals(0.10f, mapped.left, 0.0001f)
        assertEquals(0.20f, mapped.right, 0.0001f)
        assertEquals(0.50f, mapped.top, 0.0001f)
        assertEquals(488f / 720f, mapped.bottom, 0.0001f)
    }

    @Test
    fun letterboxesPortraitFrameAndClipsPadding() {
        val geometry = InferenceInputGeometry(320, 720, 1280)
        val mapped = geometry.toSource(detection(left = 0.10f, top = 0.10f, right = 0.90f, bottom = 0.90f))

        assertEquals(70f, geometry.offsetX, 0.0001f)
        assertEquals(0f, geometry.offsetY, 0.0001f)
        assertEquals(0f, mapped.left, 0.0001f)
        assertEquals(1f, mapped.right, 0.0001f)
        assertEquals(0.10f, mapped.top, 0.0001f)
        assertEquals(0.90f, mapped.bottom, 0.0001f)
    }

    private fun detection(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ) = YoloDetection(
        classId = 0,
        label = "person",
        confidence = 0.9f,
        left = left,
        top = top,
        right = right,
        bottom = bottom,
    )
}
