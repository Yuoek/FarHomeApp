package com.farmhome.app

object StartupNavigationPolicy {
    fun shouldCheckSavedSession(
        openDeviceCamera: Boolean,
        directOnlyMode: Boolean,
        baseUrl: String,
    ): Boolean = !openDeviceCamera && !directOnlyMode && baseUrl.isNotBlank()

    fun mayApplySessionResult(
        directOnlyMode: Boolean,
        onLoginScreen: Boolean,
    ): Boolean = !directOnlyMode && onLoginScreen
}

object PreviewStatusPolicy {
    fun shouldDeliver(
        running: Boolean,
        callbackGeneration: Int,
        currentGeneration: Int,
    ): Boolean = running && callbackGeneration == currentGeneration
}

object VideoSourceSelectionPolicy {
    fun shouldHandleCameraSpinner(
        serverSourceActive: Boolean,
        selectedCameraAlreadyActive: Boolean,
    ): Boolean = serverSourceActive && !selectedCameraAlreadyActive
}

object UnauthorizedNavigationPolicy {
    fun shouldShowLogin(
        directOnlyMode: Boolean,
        serverSourceActive: Boolean,
    ): Boolean = !directOnlyMode && serverSourceActive
}
