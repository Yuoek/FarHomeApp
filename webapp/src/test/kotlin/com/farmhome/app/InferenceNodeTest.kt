package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InferenceNodeTest {
    @Test
    fun remoteEnginesAreSelectableOnlyWhenNodeIsOnline() {
        val cpuOnly = mapOf(InferenceMode.CPU to InferenceNodeCatalog.cpu())
        assertTrue(InferenceNodeCatalog.supports(InferenceMode.CPU, cpuOnly))
        assertFalse(InferenceNodeCatalog.supports(InferenceMode.NPU, cpuOnly))
        assertFalse(InferenceNodeCatalog.supports(InferenceMode.GPU, cpuOnly))
        assertEquals(
            InferenceMode.NONE,
            InferenceNodeCatalog.resolve(InferenceMode.NPU, cpuOnly),
        )

        val onlineGpu = cpuOnly + (
            InferenceMode.GPU to InferenceNode(
                mode = InferenceMode.GPU,
                name = "GPU node",
                url = "http://192.168.0.3:8090",
                available = true,
            )
        )
        assertEquals(
            InferenceMode.GPU,
            InferenceNodeCatalog.resolve(InferenceMode.GPU, onlineGpu),
        )
    }

    @Test
    fun onlineDirectNodeTakesPrecedenceOverGoFallback() {
        val remote = InferenceNode(
            mode = InferenceMode.NPU,
            name = "Go NPU",
            url = "http://gateway:8090",
            available = true,
        )
        val direct = InferenceNode(
            mode = InferenceMode.NPU,
            name = "LAN NPU",
            url = "http://192.168.1.102:8090",
            available = true,
            direct = true,
        )
        val merged = InferenceNodeCatalog.merge(listOf(direct), listOf(remote))
        assertEquals(direct, merged[InferenceMode.NPU])
    }

    @Test
    fun goNodeRemainsWhenDirectProbeIsOffline() {
        val remote = InferenceNode(
            mode = InferenceMode.NPU,
            name = "Go NPU",
            url = "http://gateway:8090",
            available = true,
        )
        val unavailableDirect = InferenceNode(
            mode = InferenceMode.NPU,
            name = "LAN NPU",
            url = "http://192.168.1.102:8090",
            available = false,
            direct = true,
        )
        val merged = InferenceNodeCatalog.merge(
            listOf(unavailableDirect),
            listOf(remote),
        )
        assertEquals(remote, merged[InferenceMode.NPU])
    }

    @Test
    fun buildsDirectInferenceEndpoints() {
        assertEquals(
            "http://192.168.1.102:8090/api/inference",
            InferenceNodeUrls.endpoint("192.168.1.102:8090", "/api/inference"),
        )
        assertEquals(
            "http://192.168.1.102:8090/api/detect?confidence=0.40",
            InferenceNodeUrls.detectUrl("http://192.168.1.102:8090/", 0.4f),
        )
    }
}
