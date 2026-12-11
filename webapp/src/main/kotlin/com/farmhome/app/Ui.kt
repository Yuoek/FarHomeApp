package com.farmhome.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView

data class Palette(
    val background: Int,
    val backgroundAlt: Int,
    val card: Int,
    val cardAlt: Int,
    val text: Int,
    val muted: Int,
    val primary: Int,
    val primaryDark: Int,
    val accent: Int,
    val danger: Int,
    val line: Int,
    val secondary: Int,
    val button: Int,
    val buttonLight: Int,
    val buttonInk: Int,
    val heroStart: Int,
    val heroEnd: Int,
    val accentSoft: Int,
    val glassInput: Int,
    val glassHighlight: Int,
)

object Ui {
    val light = Palette(
        background = Color.rgb(243, 247, 229),
        backgroundAlt = Color.rgb(250, 249, 237),
        card = Color.argb(194, 255, 254, 247),
        cardAlt = Color.argb(152, 240, 244, 219),
        text = Color.rgb(63, 73, 53),
        muted = Color.rgb(122, 128, 107),
        primary = Color.rgb(100, 117, 74),
        primaryDark = Color.rgb(67, 82, 47),
        accent = Color.rgb(237, 200, 124),
        danger = Color.rgb(190, 85, 73),
        line = Color.argb(54, 117, 130, 88),
        secondary = Color.argb(214, 239, 243, 221),
        button = Color.rgb(200, 215, 158),
        buttonLight = Color.rgb(227, 235, 196),
        buttonInk = Color.rgb(67, 82, 47),
        heroStart = Color.argb(218, 255, 249, 229),
        heroEnd = Color.argb(194, 226, 237, 206),
        accentSoft = Color.argb(164, 250, 239, 220),
        glassInput = Color.argb(112, 255, 253, 247),
        glassHighlight = Color.argb(118, 255, 255, 255),
    )

    val dark = Palette(
        background = Color.rgb(36, 38, 27),
        backgroundAlt = Color.rgb(48, 50, 37),
        card = Color.argb(184, 54, 57, 42),
        cardAlt = Color.argb(142, 65, 69, 50),
        text = Color.rgb(241, 239, 229),
        muted = Color.rgb(179, 184, 169),
        primary = Color.rgb(221, 229, 199),
        primaryDark = Color.rgb(204, 216, 174),
        accent = Color.rgb(235, 177, 124),
        danger = Color.rgb(239, 130, 116),
        line = Color.argb(36, 205, 217, 176),
        secondary = Color.argb(204, 64, 68, 48),
        button = Color.rgb(104, 120, 78),
        buttonLight = Color.rgb(116, 133, 90),
        buttonInk = Color.rgb(247, 247, 236),
        heroStart = Color.argb(214, 52, 53, 37),
        heroEnd = Color.argb(190, 61, 70, 45),
        accentSoft = Color.argb(150, 63, 54, 38),
        glassInput = Color.argb(96, 29, 39, 32),
        glassHighlight = Color.argb(30, 255, 255, 255),
    )
}

fun Context.dp(value: Number): Int =
    (value.toFloat() * resources.displayMetrics.density).toInt()

fun Context.rounded(color: Int, radiusDp: Number = 14, strokeColor: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

fun Context.gradient(
    colors: IntArray,
    radiusDp: Number = 14,
    orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR,
    strokeColor: Int? = null,
): GradientDrawable = GradientDrawable(orientation, colors).apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = dp(radiusDp).toFloat()
    if (strokeColor != null) setStroke(dp(1), strokeColor)
}

private fun tintWithAlpha(color: Int, alpha: Int): Int =
    Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

fun Context.glassSurface(
    palette: Palette,
    radiusDp: Number = 22,
    soft: Boolean = false,
): GradientDrawable {
    val base = if (soft) palette.cardAlt else palette.card
    val top = tintWithAlpha(base, Color.alpha(base) + 16)
    val bottom = tintWithAlpha(base, Color.alpha(base) - 22)
    return gradient(
        intArrayOf(top, bottom),
        radiusDp,
        strokeColor = palette.line,
    )
}

fun Context.glassDialogSurface(
    palette: Palette,
    radiusDp: Number = 24,
): GradientDrawable {
    val base = if (palette === Ui.dark) {
        Color.argb(238, 38, 49, 40)
    } else {
        Color.argb(240, 255, 253, 247)
    }
    val top = tintWithAlpha(base, Color.alpha(base) + 8)
    val bottom = tintWithAlpha(base, Color.alpha(base) - 8)
    return gradient(
        intArrayOf(top, bottom),
        radiusDp,
        strokeColor = palette.glassHighlight,
    )
}

fun Context.glassControlSurface(
    palette: Palette,
    radiusDp: Number = 14,
    filled: Boolean = false,
): GradientDrawable {
    val base = if (filled) palette.secondary else palette.glassInput
    val top = tintWithAlpha(base, Color.alpha(base) + 10)
    val bottom = tintWithAlpha(base, Color.alpha(base) - 10)
    return gradient(
        intArrayOf(top, bottom),
        radiusDp,
        strokeColor = palette.glassHighlight,
    )
}

fun Context.primarySurface(palette: Palette, radiusDp: Number = 14): GradientDrawable =
    gradient(
        intArrayOf(palette.buttonLight, palette.button),
        radiusDp,
        strokeColor = palette.glassHighlight,
    )

fun Context.selectableSurface(
    palette: Palette,
    selected: Boolean,
    radiusDp: Number = 12,
): Drawable =
    if (selected) {
        primarySurface(palette, radiusDp)
    } else {
        glassControlSurface(palette, radiusDp, filled = true)
    }

fun Context.phoneWebActionSurface(palette: Palette): Drawable {
    val line = GradientDrawable().apply { setColor(palette.line) }
    return LayerDrawable(
        arrayOf(
            ColorDrawable(Color.TRANSPARENT),
            line,
        ),
    ).apply {
        setLayerHeight(1, dp(1))
        setLayerGravity(1, Gravity.BOTTOM)
    }
}

fun Context.phoneWebRailSurface(palette: Palette, active: Boolean): Drawable {
    val edge = GradientDrawable().apply {
        setColor(if (active) palette.primaryDark else palette.line)
    }
    return LayerDrawable(
        arrayOf(
            ColorDrawable(Color.TRANSPARENT),
            edge,
        ),
    ).apply {
        setLayerWidth(1, dp(if (active) 2 else 1))
        setLayerGravity(1, Gravity.LEFT)
    }
}

fun Context.farmBackground(palette: Palette): Drawable {
    val dark = Color.red(palette.background) < 100
    val base = gradient(
        if (dark) {
            intArrayOf(
                Color.argb(228, 17, 25, 21),
                Color.argb(208, 24, 35, 27),
                Color.argb(220, 15, 23, 19),
            )
        } else {
            intArrayOf(
                Color.argb(122, 251, 249, 240),
                Color.argb(94, 237, 245, 221),
                Color.argb(112, 247, 243, 231),
            )
        },
        0,
        GradientDrawable.Orientation.TOP_BOTTOM,
    )
    val artwork = CoverImageDrawable(
        this,
        R.drawable.pug_garden_backdrop_frosted,
        if (dark) 124 else 214,
    )
    val wash = gradient(
        if (dark) {
            intArrayOf(
                Color.argb(66, 8, 15, 11),
                Color.argb(88, 15, 25, 19),
                Color.argb(58, 7, 14, 10),
            )
        } else {
            intArrayOf(
                Color.argb(64, 255, 255, 255),
                Color.argb(44, 231, 241, 215),
                Color.argb(70, 255, 253, 246),
            )
        },
        0,
        GradientDrawable.Orientation.TOP_BOTTOM,
    )
    return LayerDrawable(
        arrayOf(base, artwork, wash, FrostGrainDrawable(dark)),
    )
}

/**
 * The Go console uses CSS `background-size: cover`. Reproduce that center
 * crop so the wide garden artwork also fills tall phone screens.
 */
private class CoverImageDrawable(
    context: Context,
    drawableRes: Int,
    imageAlpha: Int,
) : Drawable() {
    private val bitmap: Bitmap? = BitmapFactory.decodeResource(
        context.resources,
        drawableRes,
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = imageAlpha.coerceIn(0, 255)
    }
    private val destination = RectF()

    override fun draw(canvas: Canvas) {
        val source = bitmap ?: return
        val targetWidth = bounds.width().toFloat()
        val targetHeight = bounds.height().toFloat()
        if (targetWidth <= 0f || targetHeight <= 0f) return
        val scale = maxOf(
            targetWidth / source.width.toFloat(),
            targetHeight / source.height.toFloat(),
        )
        val drawWidth = source.width * scale
        val drawHeight = source.height * scale
        destination.set(
            bounds.left + (targetWidth - drawWidth) / 2f,
            bounds.top + (targetHeight - drawHeight) / 2f,
            bounds.left + (targetWidth + drawWidth) / 2f,
            bounds.top + (targetHeight + drawHeight) / 2f,
        )
        canvas.drawBitmap(source, null, destination, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

private class FrostGrainDrawable(dark: Boolean) : Drawable() {
    private val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply {
        val random = java.util.Random(0x5EEDL)
        val pixels = IntArray(width * height)
        pixels.indices.forEach { index ->
            val alpha = when (random.nextInt(12)) {
                0 -> 20
                1 -> 12
                else -> 0
            }
            val tone = if (dark) 236 else 58
            pixels[index] = Color.argb(alpha, tone, tone, tone)
        }
        setPixels(pixels, 0, width, 0, 0, width, height)
    }
    private val paint = Paint(Paint.DITHER_FLAG).apply {
        shader = BitmapShader(
            bitmap,
            android.graphics.Shader.TileMode.REPEAT,
            android.graphics.Shader.TileMode.REPEAT,
        )
        alpha = if (dark) 112 else 92
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRect(bounds, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

fun Context.homeBackdrop(palette: Palette): GradientDrawable =
    gradient(
        if (palette === Ui.dark) {
            intArrayOf(
                Color.rgb(29, 37, 31),
                Color.rgb(26, 33, 28),
                Color.rgb(31, 43, 33),
            )
        } else {
            intArrayOf(
                Color.rgb(247, 242, 221),
                Color.rgb(244, 238, 220),
                Color.rgb(238, 246, 220),
            )
        },
        0,
        GradientDrawable.Orientation.TOP_BOTTOM,
    )

fun Context.homeCanvasSurface(palette: Palette, radiusDp: Number = 34): GradientDrawable =
    gradient(
        if (palette === Ui.dark) {
            intArrayOf(
                Color.argb(214, 52, 57, 42),
                Color.argb(198, 43, 48, 36),
                Color.argb(186, 34, 42, 34),
            )
        } else {
            intArrayOf(
                Color.argb(214, 255, 252, 241),
                Color.argb(194, 248, 246, 231),
                Color.argb(184, 229, 238, 211),
            )
        },
        radiusDp,
        strokeColor = if (palette === Ui.dark) palette.line else palette.glassHighlight,
    )

fun Context.homeTopbarSurface(palette: Palette): GradientDrawable =
    gradient(
        if (palette === Ui.dark) {
            intArrayOf(Color.argb(26, 39, 43, 30), Color.argb(26, 39, 43, 30))
        } else {
            intArrayOf(Color.argb(20, 255, 254, 246), Color.argb(20, 255, 254, 246))
        },
        0,
        GradientDrawable.Orientation.TOP_BOTTOM,
    )

fun Context.heroSurface(palette: Palette, radiusDp: Number = 28): GradientDrawable =
    gradient(
        intArrayOf(palette.heroStart, palette.heroEnd),
        radiusDp,
        strokeColor = palette.glassHighlight,
    )

fun Context.alertSurface(
    palette: Palette,
    alarming: Boolean,
    radiusDp: Number = 22,
): GradientDrawable =
    if (alarming) {
        gradient(
            intArrayOf(Color.rgb(211, 107, 91), Color.rgb(168, 67, 56)),
            radiusDp,
        )
    } else {
        gradient(
            intArrayOf(palette.card, palette.accentSoft),
            radiusDp,
            strokeColor = palette.line,
        )
    }

fun Context.text(
    value: CharSequence,
    size: Float = 15f,
    color: Int = Ui.light.text,
    bold: Boolean = false,
    gravity: Int = Gravity.START,
): TextView = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(color)
    this.gravity = gravity
    includeFontPadding = false
    if (bold) setTypeface(Typeface.create("sans", Typeface.BOLD))
}

fun Context.vertical(
    paddingDp: Number = 0,
    background: Int? = null,
    spacingDp: Number = 0,
): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp))
    if (background != null) setBackgroundColor(background)
    if (spacingDp.toFloat() > 0f) {
        // Spacing is applied by childLayout(); this keeps the helper compact.
    }
}

fun Context.horizontal(
    paddingDp: Number = 0,
    background: Int? = null,
): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp))
    if (background != null) setBackgroundColor(background)
}

fun Context.card(
    palette: Palette,
    paddingDp: Number = 16,
    alternate: Boolean = false,
): LinearLayout = vertical(paddingDp).apply {
    background = glassSurface(palette, 22, soft = alternate)
    elevation = dp(1.5f).toFloat()
}

fun Context.button(
    label: String,
    palette: Palette,
    primary: Boolean = true,
): Button = Button(this).apply {
    val phoneWeb = true
    text = label
    isAllCaps = false
    textSize = if (phoneWeb) 12f else 13f
    minHeight = 0
    minimumHeight = dp(48)
    setPadding(
        dp(if (phoneWeb) 4 else 16),
        dp(if (phoneWeb) 0 else 10),
        dp(if (phoneWeb) 4 else 16),
        dp(if (phoneWeb) 0 else 10),
    )
    setTextColor(if (phoneWeb) palette.text else if (primary) palette.buttonInk else palette.text)
    setTypeface(Typeface.create("sans", Typeface.BOLD))
    background = if (phoneWeb) {
        phoneWebActionSurface(palette)
    } else if (primary) {
        primarySurface(palette, 14)
    } else {
        glassControlSurface(palette, 14, filled = true)
    }
    if (phoneWeb) gravity = Gravity.START or Gravity.CENTER_VERTICAL
    elevation = 0f
}

fun Context.input(
    hint: String,
    palette: Palette,
    numeric: Boolean = false,
    password: Boolean = false,
): EditText = EditText(this).apply {
    val phoneWeb = true
    this.hint = hint
    textSize = 14f
    setSingleLine(true)
    setTextColor(palette.text)
    setHintTextColor(palette.muted)
    minimumHeight = dp(48)
    setPadding(dp(if (phoneWeb) 12 else 14), dp(10), dp(12), dp(10))
    background = if (phoneWeb) {
        gradient(
            intArrayOf(
                Color.argb(10, 191, 214, 161),
                Color.argb(10, 191, 214, 161),
            ),
            8,
            strokeColor = if (palette === Ui.dark) {
                Color.argb(46, 221, 235, 209)
            } else {
                Color.argb(58, 139, 177, 116)
            },
        )
    } else {
        glassControlSurface(palette, 14)
    }
    inputType = when {
        password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        numeric -> InputType.TYPE_CLASS_NUMBER
        else -> InputType.TYPE_CLASS_TEXT
    }
}

fun <T : View> T.margins(
    left: Number = 0,
    top: Number = 0,
    right: Number = 0,
    bottom: Number = 0,
): T {
    val params = layoutParams as? ViewGroup.MarginLayoutParams
        ?: ViewGroup.MarginLayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    params.setMargins(
        context.dp(left),
        context.dp(top),
        context.dp(right),
        context.dp(bottom),
    )
    layoutParams = params
    return this
}

fun <T : View> T.wrapContentWidth(): T {
    layoutParams = (layoutParams ?: ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )).apply {
        width = ViewGroup.LayoutParams.WRAP_CONTENT
    }
    return this
}

fun <T : View> T.matchWidth(): T {
    layoutParams = (layoutParams ?: ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )).apply {
        width = ViewGroup.LayoutParams.MATCH_PARENT
    }
    return this
}

fun <T : View> T.weight(value: Float = 1f): T {
    val params = (layoutParams as? LinearLayout.LayoutParams)
        ?: LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT)
    params.width = 0
    params.weight = value
    layoutParams = params
    return this
}

fun spacer(context: Context, heightDp: Number): Space = Space(context).apply {
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        context.dp(heightDp),
    )
}
