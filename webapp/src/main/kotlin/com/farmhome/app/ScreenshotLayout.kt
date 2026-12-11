package com.farmhome.app

/**
 * Screenshot previews are dialogs rather than full-screen pages. The dialog is
 * based on the host width and reserves a 16:9 image viewport.
 */
object ScreenshotLayout {
    private const val WIDTH_FRACTION = 0.92f

    fun dialogWidth(screenWidthPx: Int): Int =
        (screenWidthPx * WIDTH_FRACTION).toInt().coerceAtLeast(1)

    fun imageHeight(imageWidthPx: Int): Int =
        (imageWidthPx * 9 / 16).coerceAtLeast(1)
}
