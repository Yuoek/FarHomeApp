package com.farmhome.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationPoliciesTest {
    @Test
    fun directPhoneActionDoesNotStartSavedSessionNavigation() {
        assertFalse(
            StartupNavigationPolicy.shouldCheckSavedSession(
                openDeviceCamera = true,
                directOnlyMode = false,
                baseUrl = "http://127.0.0.1:8091",
            ),
        )
    }

    @Test
    fun normalLoginStillChecksConfiguredSavedSession() {
        assertTrue(
            StartupNavigationPolicy.shouldCheckSavedSession(
                openDeviceCamera = false,
                directOnlyMode = false,
                baseUrl = "http://127.0.0.1:8091",
            ),
        )
    }

    @Test
    fun lateSessionResultCannotReplaceUserSelectedPhoneScreen() {
        assertFalse(
            StartupNavigationPolicy.mayApplySessionResult(
                directOnlyMode = false,
                onLoginScreen = false,
            ),
        )
    }

    @Test
    fun onlyCurrentVideoGenerationMayPublishStatus() {
        assertTrue(
            PreviewStatusPolicy.shouldDeliver(
                running = true,
                callbackGeneration = 7,
                currentGeneration = 7,
            ),
        )
        assertFalse(
            PreviewStatusPolicy.shouldDeliver(
                running = true,
                callbackGeneration = 6,
                currentGeneration = 7,
            ),
        )
        assertFalse(
            PreviewStatusPolicy.shouldDeliver(
                running = false,
                callbackGeneration = 7,
                currentGeneration = 7,
            ),
        )
    }

    @Test
    fun hiddenCameraSpinnerCannotReplacePhoneSource() {
        assertFalse(
            VideoSourceSelectionPolicy.shouldHandleCameraSpinner(
                serverSourceActive = false,
                selectedCameraAlreadyActive = false,
            ),
        )
        assertTrue(
            VideoSourceSelectionPolicy.shouldHandleCameraSpinner(
                serverSourceActive = true,
                selectedCameraAlreadyActive = false,
            ),
        )
        assertFalse(
            VideoSourceSelectionPolicy.shouldHandleCameraSpinner(
                serverSourceActive = true,
                selectedCameraAlreadyActive = true,
            ),
        )
    }

    @Test
    fun expiredSessionDoesNotInterruptPhoneCamera() {
        assertFalse(
            UnauthorizedNavigationPolicy.shouldShowLogin(
                directOnlyMode = false,
                serverSourceActive = false,
            ),
        )
        assertTrue(
            UnauthorizedNavigationPolicy.shouldShowLogin(
                directOnlyMode = false,
                serverSourceActive = true,
            ),
        )
        assertFalse(
            UnauthorizedNavigationPolicy.shouldShowLogin(
                directOnlyMode = true,
                serverSourceActive = true,
            ),
        )
    }
}
