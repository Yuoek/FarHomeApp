package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenshotLayoutTest {
    @Test
    fun popupUsesMostOfTheScreenWidth() {
        assertEquals(920, ScreenshotLayout.dialogWidth(1000))
    }

    @Test
    fun screenshotViewportIsSixteenByNine() {
        val height = ScreenshotLayout.imageHeight(1600)
        assertEquals(900, height)
        assertEquals(16f / 9f, 1600f / height, 0.001f)
    }
}
