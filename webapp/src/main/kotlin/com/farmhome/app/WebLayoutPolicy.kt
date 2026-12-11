package com.farmhome.app

/**
 * The app uses the same component tree on phones and tablets, but always fills
 * the host display instead of centring a fixed-width phone column.
 */
object WebLayoutPolicy {
    const val MOBILE_HEADER_HEIGHT_DP = 64
    const val MOBILE_BRAND_SIZE_DP = 38
    const val MOBILE_NAV_HEIGHT_DP = 44
    const val MOBILE_SETTINGS_TOUCH_WIDTH_DP = 56
    const val MOBILE_SETTINGS_TOUCH_HEIGHT_DP = 40
    const val SETTINGS_LABEL = "设置"

    fun fullWidthPx(availableWidthPx: Int): Int = availableWidthPx.coerceAtLeast(1)

    fun userLabel(username: String?, signedIn: Boolean): String? =
        if (signedIn) username?.trim()?.takeIf { it.isNotEmpty() } else null

    fun label(page: WebPage): String = when (page) {
        WebPage.HOME -> "实时总览"
        WebPage.MONITOR -> "监控画面"
        WebPage.DEVICES -> "登录设备"
    }
}
