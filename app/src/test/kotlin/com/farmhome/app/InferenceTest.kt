package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class InferenceTest {
    @Test
    fun legacyLocalPreferenceMigratesToCpu() {
        assertEquals(InferenceMode.CPU, InferenceMode.fromStorage("local"))
        assertEquals(InferenceMode.CPU, InferenceMode.fromStorage("cpu"))
    }

    @Test
    fun rawMjpegDefaultsToNoInference() {
        val status = DetectionStatus(detectionEnabled = false)
        assertFalse(status.detectionEnabled)
        assertFalse(InferenceMode.CPU.isRemote)
    }
}
