package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplaySettingsTest {
    @Test
    fun defaultsToFourByThreeAndAutomaticOrientation() {
        assertEquals(
            VideoAspectRatio.FOUR_THREE,
            VideoAspectRatio.fromStorage(null),
        )
        assertEquals(
            AppOrientationMode.AUTO,
            AppOrientationMode.fromStorage("unsupported"),
        )
    }

    @Test
    fun restoresEverySupportedAspectRatio() {
        VideoAspectRatio.entries.forEach { ratio ->
            assertEquals(ratio, VideoAspectRatio.fromStorage(ratio.storageValue))
        }
    }

    @Test
    fun restoresEverySupportedOrientationMode() {
        AppOrientationMode.entries.forEach { mode ->
            assertEquals(mode, AppOrientationMode.fromStorage(mode.storageValue))
        }
    }

    @Test
    fun wideRatioUsesFullWidthWhenHeightAllowsIt() {
        val size = PreviewSizing.fit(
            maxWidth = 1200,
            maxHeight = 1000,
            ratio = VideoAspectRatio.FOUR_THREE,
        )

        assertEquals(PreviewSize(1200, 900), size)
    }

    @Test
    fun tallRatioUsesAvailableHeightWhenWidthWouldOverflow() {
        val size = PreviewSizing.fit(
            maxWidth = 1200,
            maxHeight = 1000,
            ratio = VideoAspectRatio.NINE_SIXTEEN,
        )

        assertEquals(PreviewSize(562, 1000), size)
    }

    @Test
    fun everyRatioKeepsItsRequestedShape() {
        VideoAspectRatio.entries.forEach { ratio ->
            val size = PreviewSizing.fit(
                maxWidth = 1080,
                maxHeight = 1600,
                ratio = ratio,
            )
            assertEquals(
                ratio.value,
                size.width.toFloat() / size.height.toFloat(),
                0.002f,
            )
        }
    }
}
