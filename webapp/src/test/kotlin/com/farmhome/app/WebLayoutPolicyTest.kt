package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebLayoutPolicyTest {
    @Test
    fun phoneUsesTheFullHostWidth() {
        assertEquals(1080, WebLayoutPolicy.fullWidthPx(1080))
    }

    @Test
    fun tabletUsesTheFullHostWidthWithoutSideGutters() {
        assertEquals(1968, WebLayoutPolicy.fullWidthPx(1968))
    }

    @Test
    fun navigationComesFromTheGoMobilePages() {
        assertEquals(
            listOf("实时总览", "监控画面", "登录设备"),
            WebPage.entries.map(WebLayoutPolicy::label),
        )
    }

    @Test
    fun bottomNavigationIsSlightlyTallerForTouchTargets() {
        assertEquals(44, WebLayoutPolicy.MOBILE_NAV_HEIGHT_DP)
    }

    @Test
    fun settingsEntryUsesAnExplicitTextLabel() {
        assertEquals("设置", WebLayoutPolicy.SETTINGS_LABEL)
        assertEquals(56, WebLayoutPolicy.MOBILE_SETTINGS_TOUCH_WIDTH_DP)
        assertEquals(40, WebLayoutPolicy.MOBILE_SETTINGS_TOUCH_HEIGHT_DP)
    }

    @Test
    fun signedInUsernameIsAvailableForEveryPageHeader() {
        assertEquals("Yuoek", WebLayoutPolicy.userLabel(" Yuoek ", signedIn = true))
        assertNull(WebLayoutPolicy.userLabel("Yuoek", signedIn = false))
        assertNull(WebLayoutPolicy.userLabel("", signedIn = true))
    }
}
