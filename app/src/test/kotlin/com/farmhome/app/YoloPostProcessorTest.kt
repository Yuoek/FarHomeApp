package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YoloPostProcessorTest {
    @Test
    fun decodesOnePersonFromRawYoloTensor() {
        val output = emptyOutput(height = 40, width = 40, logit = -8f)
        val offset = ((10 * 40) + 12) * 255
        output.values[offset] = 0f
        output.values[offset + 1] = 0f
        output.values[offset + 2] = 0f
        output.values[offset + 3] = 0f
        output.values[offset + 4] = 6f
        output.values[offset + 5] = 6f

        val result = YoloPostProcessor.decode(
            outputs = listOf(output),
            inputSize = 640,
            confidenceThreshold = 0.25f,
        )

        assertEquals(1, result.size)
        assertTrue(result.single().isPerson)
        assertEquals("person", result.single().label)
        assertTrue(result.single().confidence > 0.9f)
    }

    @Test
    fun appliesConfidenceThresholdAndNms() {
        val output = emptyOutput(height = 20, width = 20, logit = -8f)
        val offset = 25 * 255
        output.values[offset] = 2f
        output.values[offset + 1] = 2f
        output.values[offset + 2] = 2f
        output.values[offset + 3] = 2f
        output.values[offset + 4] = 6f
        output.values[offset + 5] = 6f
        val low = emptyOutput(height = 20, width = 20, logit = -8f)

        val result = YoloPostProcessor.decode(
            outputs = listOf(output, low),
            inputSize = 640,
            confidenceThreshold = 0.5f,
        )

        assertEquals(1, result.size)
    }

    @Test
    fun debouncerRequiresConsecutiveFramesAndHonorsCooldown() {
        val debouncer = OnDeviceDebouncer(requiredFrames = 3, cooldownMillis = 2_000L)

        assertFalse(debouncer.onFrame(1, 0L).triggered)
        assertFalse(debouncer.onFrame(1, 500L).triggered)
        assertTrue(debouncer.onFrame(1, 1_000L).triggered)
        assertFalse(debouncer.onFrame(1, 1_500L).triggered)
        assertEquals(0, debouncer.onFrame(0, 1_600L).consecutiveFrames)
        assertFalse(debouncer.onFrame(1, 1_700L).triggered)
        assertFalse(debouncer.onFrame(1, 2_200L).triggered)
        assertTrue(debouncer.onFrame(1, 3_100L).triggered)
    }

    private fun emptyOutput(height: Int, width: Int, logit: Float): RawYoloOutput {
        val values = FloatArray(height * width * 255) { logit }
        for (index in values.indices step 255) {
            for (offset in index until index + 255) {
                values[offset] = logit
            }
        }
        return RawYoloOutput(values, height, width, 255)
    }
}
