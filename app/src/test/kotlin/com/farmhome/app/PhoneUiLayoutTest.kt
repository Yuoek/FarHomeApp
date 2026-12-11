package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneUiLayoutTest {
    @Test
    fun phoneWidthUsesTheFullAvailableColumn() {
        assertEquals(393, PhoneUiLayout.pageWidthDp(393))
    }

    @Test
    fun tabletWidthIsCappedToThePhoneConsole() {
        assertEquals(PhoneUiLayout.MAX_PAGE_WIDTH_DP, PhoneUiLayout.pageWidthDp(787))
    }

    @Test
    fun orientationCycleExposesPortraitFromAutomaticMode() {
        assertEquals(
            AppOrientationMode.PORTRAIT,
            PhoneUiLayout.nextOrientation(AppOrientationMode.AUTO),
        )
        assertEquals(
            AppOrientationMode.LANDSCAPE,
            PhoneUiLayout.nextOrientation(AppOrientationMode.PORTRAIT),
        )
        assertEquals(
            AppOrientationMode.AUTO,
            PhoneUiLayout.nextOrientation(AppOrientationMode.LANDSCAPE),
        )
    }
}
