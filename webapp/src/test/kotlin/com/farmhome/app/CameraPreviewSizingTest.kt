package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraPreviewSizingTest {
    @Test
    fun prefersSupportedSixteenByNineOverLargerFourByThree() {
        val selected = CameraPreviewSizing.choose(
            listOf(
                CameraFrameSize(1024, 768),
                CameraFrameSize(1280, 720),
                CameraFrameSize(1920, 1080),
            ),
        )

        assertEquals(CameraFrameSize(1280, 720), selected)
    }

    @Test
    fun keepsLargestSixteenByNineWithinAnalysisBudget() {
        val selected = CameraPreviewSizing.choose(
            listOf(
                CameraFrameSize(640, 360),
                CameraFrameSize(1280, 720),
                CameraFrameSize(1920, 1080),
            ),
        )

        assertEquals(CameraFrameSize(1280, 720), selected)
    }

    @Test
    fun fallsBackToLargestAvailableFourByThree() {
        val selected = CameraPreviewSizing.choose(
            listOf(
                CameraFrameSize(640, 480),
                CameraFrameSize(1024, 768),
                CameraFrameSize(1600, 1200),
            ),
        )

        assertEquals(CameraFrameSize(1024, 768), selected)
    }

    @Test
    fun usesSmallestUsableSizeWhenAllCandidatesExceedBudget() {
        val selected = CameraPreviewSizing.choose(
            listOf(
                CameraFrameSize(1920, 1080),
                CameraFrameSize(3840, 2160),
            ),
        )

        assertEquals(CameraFrameSize(1920, 1080), selected)
    }

    @Test
    fun returnsNullWithoutPositiveSizes() {
        assertNull(
            CameraPreviewSizing.choose(
                listOf(CameraFrameSize(0, 720), CameraFrameSize(1280, -1)),
            ),
        )
    }
}
