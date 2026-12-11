package com.farmhome.app

enum class AppOrientationMode(
    val storageValue: String,
    val label: String,
) {
    AUTO("auto", "自动"),
    PORTRAIT("portrait", "竖屏"),
    LANDSCAPE("landscape", "横屏"),
    ;

    companion object {
        val DEFAULT = AUTO

        fun fromStorage(value: String?): AppOrientationMode =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}

object PhoneUiLayout {
    const val MAX_PAGE_WIDTH_DP = 520

    /**
     * Phones and tablets share the same single-column console. Wider screens
     * center that console instead of switching to a separate tablet layout.
     */
    fun pageWidthDp(screenWidthDp: Int): Int =
        screenWidthDp.coerceAtMost(MAX_PAGE_WIDTH_DP).coerceAtLeast(1)

    fun nextOrientation(current: AppOrientationMode): AppOrientationMode = when (current) {
        AppOrientationMode.AUTO -> AppOrientationMode.PORTRAIT
        AppOrientationMode.PORTRAIT -> AppOrientationMode.LANDSCAPE
        AppOrientationMode.LANDSCAPE -> AppOrientationMode.AUTO
    }
}

enum class VideoAspectRatio(
    val numerator: Int,
    val denominator: Int,
    val storageValue: String,
) {
    FOUR_THREE(4, 3, "4:3"),
    THREE_FOUR(3, 4, "3:4"),
    SIXTEEN_NINE(16, 9, "16:9"),
    NINE_SIXTEEN(9, 16, "9:16"),
    ;

    val label: String get() = storageValue
    val value: Float get() = numerator.toFloat() / denominator.toFloat()

    companion object {
        val DEFAULT = FOUR_THREE

        fun fromStorage(value: String?): VideoAspectRatio =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}

data class PreviewSize(
    val width: Int,
    val height: Int,
)

object PreviewSizing {
    /**
     * Fits a requested aspect ratio inside the available display area. Both
     * dimensions are positive and at least one side reaches its limit.
     */
    fun fit(
        maxWidth: Int,
        maxHeight: Int,
        ratio: VideoAspectRatio,
    ): PreviewSize {
        val widthLimit = maxWidth.coerceAtLeast(1)
        val heightLimit = maxHeight.coerceAtLeast(1)
        val heightAtFullWidth = (widthLimit / ratio.value).toInt().coerceAtLeast(1)
        return if (heightAtFullWidth <= heightLimit) {
            PreviewSize(widthLimit, heightAtFullWidth)
        } else {
            PreviewSize(
                width = (heightLimit * ratio.value).toInt().coerceAtLeast(1),
                height = heightLimit,
            )
        }
    }
}
