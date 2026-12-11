package com.farmhome.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.Switch
import android.widget.TextView
import java.util.Locale

enum class WebPage { HOME, MONITOR, DEVICES }

/**
 * Native design tokens copied from the Go console's mobile CSS. This file is
 * intentionally independent from the legacy main screen so future UI changes
 * cannot alter camera, inference or networking behaviour.
 */
object WebUi {
    const val PAGE_SCROLL_TAG = "farmhome.page.scroll"

    fun palette(dark: Boolean): Palette = if (dark) {
        Palette(
            background = Color.rgb(27, 34, 29),
            backgroundAlt = Color.rgb(31, 40, 34),
            card = Color.argb(184, 39, 48, 41),
            cardAlt = Color.argb(142, 47, 58, 49),
            text = Color.rgb(239, 241, 232),
            muted = Color.rgb(172, 182, 169),
            primary = Color.rgb(183, 207, 159),
            primaryDark = Color.rgb(204, 226, 178),
            accent = Color.rgb(224, 174, 108),
            danger = Color.rgb(239, 145, 132),
            line = Color.argb(42, 222, 235, 214),
            secondary = Color.argb(110, 62, 75, 64),
            button = Color.rgb(92, 120, 80),
            buttonLight = Color.rgb(114, 143, 96),
            buttonInk = Color.rgb(246, 248, 239),
            heroStart = Color.argb(212, 42, 51, 43),
            heroEnd = Color.argb(190, 51, 65, 52),
            accentSoft = Color.argb(84, 84, 63, 38),
            glassInput = Color.argb(72, 27, 35, 29),
            glassHighlight = Color.argb(32, 255, 255, 255),
        )
    } else {
        Palette(
            background = Color.rgb(247, 240, 220),
            backgroundAlt = Color.rgb(249, 246, 232),
            card = Color.argb(176, 255, 252, 244),
            cardAlt = Color.argb(132, 240, 244, 223),
            text = Color.rgb(42, 52, 40),
            muted = Color.rgb(105, 116, 98),
            primary = Color.rgb(102, 125, 82),
            primaryDark = Color.rgb(73, 98, 64),
            accent = Color.rgb(222, 174, 106),
            danger = Color.rgb(193, 87, 72),
            line = Color.argb(48, 93, 116, 72),
            secondary = Color.argb(150, 239, 243, 221),
            button = Color.rgb(193, 214, 158),
            buttonLight = Color.rgb(219, 231, 191),
            buttonInk = Color.rgb(52, 72, 47),
            heroStart = Color.argb(214, 255, 251, 239),
            heroEnd = Color.argb(186, 230, 240, 211),
            accentSoft = Color.argb(100, 248, 231, 194),
            glassInput = Color.argb(82, 255, 255, 255),
            glassHighlight = Color.argb(150, 255, 255, 255),
        )
    }

    fun backdrop(context: Context, palette: Palette): Drawable =
        context.farmBackground(palette)

    fun card(context: Context, palette: Palette, paddingDp: Number = 16): LinearLayout =
        context.vertical(paddingDp).apply {
            setBackgroundColor(Color.TRANSPARENT)
            elevation = 0f
        }

    fun dialogCard(context: Context, palette: Palette, paddingDp: Number = 20): LinearLayout =
        context.vertical(paddingDp).apply {
            background = context.gradient(
                intArrayOf(
                    if (isDark(palette)) Color.argb(218, 42, 51, 44) else Color.argb(224, 255, 253, 247),
                    if (isDark(palette)) Color.argb(198, 34, 43, 37) else Color.argb(204, 249, 248, 236),
                ),
                20,
                strokeColor = palette.glassHighlight,
            )
            elevation = context.dp(4).toFloat()
        }

    fun dropdownFrostSurface(context: Context, palette: Palette): Drawable =
        context.gradient(
            if (isDark(palette)) {
                intArrayOf(
                    Color.argb(222, 48, 60, 50),
                    Color.argb(194, 31, 41, 34),
                )
            } else {
                intArrayOf(
                    Color.argb(226, 255, 254, 248),
                    Color.argb(202, 234, 242, 219),
                )
            },
            16,
            GradientDrawable.Orientation.TOP_BOTTOM,
            strokeColor = palette.glassHighlight,
        )

    fun topbar(
        context: Context,
        palette: Palette,
        headerLabel: String?,
        onSettings: () -> Unit,
    ): LinearLayout = context.vertical().apply {
        background = ColorDrawable(Color.TRANSPARENT)
        addView(
            context.horizontal().apply {
                setPadding(context.dp(12), 0, context.dp(12), 0)
                addView(
                    ImageView(context).apply {
                        setImageResource(R.drawable.farm_guardian_mark)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        background = context.rounded(
                            if (isDark(palette)) Color.argb(170, 45, 56, 47)
                            else Color.argb(194, 255, 253, 247),
                            14,
                            palette.glassHighlight,
                        )
                        clipToOutline = true
                        contentDescription = "洛洛家巴哥守望员"
                    },
                    LinearLayout.LayoutParams(context.dp(WebLayoutPolicy.MOBILE_BRAND_SIZE_DP), context.dp(WebLayoutPolicy.MOBILE_BRAND_SIZE_DP)),
                )
                if (headerLabel.isNullOrBlank()) {
                    addView(Space(context).weight())
                } else {
                    addView(
                        context.text(headerLabel, 14f, palette.text, true).apply {
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            leftMargin = context.dp(10)
                            rightMargin = context.dp(8)
                        },
                    )
                }
                addView(menuButton(context, palette, onSettings))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(WebLayoutPolicy.MOBILE_HEADER_HEIGHT_DP),
            ),
        )
    }

    fun bottomNavigation(
        context: Context,
        palette: Palette,
        active: WebPage,
        onNavigate: (WebPage) -> Unit,
    ): LinearLayout = context.vertical().apply {
        background = barFrostSurface(context, palette)
        elevation = 0f
        addView(
            context.horizontal().apply {
                setPadding(context.dp(10), 0, context.dp(10), 0)
                WebPage.entries.forEach { page ->
                    addView(navTab(context, palette, page, page == active) { onNavigate(page) }.weight())
                }
            }.matchWidth(),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(WebLayoutPolicy.MOBILE_NAV_HEIGHT_DP),
            ),
        )
    }

    private fun barFrostSurface(context: Context, palette: Palette): GradientDrawable =
        context.gradient(
            if (isDark(palette)) {
                intArrayOf(Color.argb(52, 45, 56, 47), Color.argb(18, 31, 41, 34))
            } else {
                intArrayOf(Color.argb(54, 255, 255, 255), Color.argb(20, 239, 247, 228))
            },
            0,
            GradientDrawable.Orientation.TOP_BOTTOM,
        )

    private fun menuButton(context: Context, palette: Palette, onClick: () -> Unit): View =
        context.text(
            WebLayoutPolicy.SETTINGS_LABEL,
            12f,
            palette.primaryDark,
            true,
            Gravity.CENTER,
        ).apply {
            background = ColorDrawable(Color.TRANSPARENT)
            contentDescription = "打开设置"
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                context.dp(WebLayoutPolicy.MOBILE_SETTINGS_TOUCH_WIDTH_DP),
                context.dp(WebLayoutPolicy.MOBILE_SETTINGS_TOUCH_HEIGHT_DP),
            )
        }

    private fun navTab(
        context: Context,
        palette: Palette,
        page: WebPage,
        active: Boolean,
        onClick: () -> Unit,
    ): LinearLayout = context.vertical().apply {
        gravity = Gravity.CENTER
        addView(
            context.text(
                WebLayoutPolicy.label(page),
                13f,
                if (active) palette.primaryDark else palette.muted,
                true,
                Gravity.CENTER,
            ),
        )
        addView(
            View(context).apply {
                setBackgroundColor(if (active) palette.primaryDark else Color.TRANSPARENT)
            },
            LinearLayout.LayoutParams(context.dp(38), context.dp(2)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = context.dp(4)
            },
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun page(context: Context, palette: Palette, active: WebPage?, body: View, headerLabel: String? = null, onSettings: () -> Unit, onNavigate: (WebPage) -> Unit): View {
        val root = context.vertical().apply { background = backdrop(context, palette) }
        root.addView(topbar(context, palette, headerLabel, onSettings))
        val scroll = ScrollView(context).apply {
            tag = PAGE_SCROLL_TAG
            isFillViewport = true
            clipToPadding = false
            isSaveEnabled = false
            isFocusable = false
            isVerticalScrollBarEnabled = false
            isScrollbarFadingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(body)
        }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        if (active != null) {
            root.addView(bottomNavigation(context, palette, active, onNavigate))
        }
        return root
    }

    fun content(context: Context, horizontalDp: Number = 18, topDp: Number = 22): LinearLayout =
        context.vertical().apply {
            setPadding(context.dp(horizontalDp), context.dp(topDp), context.dp(horizontalDp), context.dp(34))
        }

    fun eyebrow(context: Context, palette: Palette, value: String): TextView =
        context.text(value, 12f, palette.primary, true)

    fun kicker(context: Context, palette: Palette, value: String): LinearLayout =
        context.horizontal().apply {
            addView(View(context).apply { setBackgroundColor(palette.accent) }, LinearLayout.LayoutParams(context.dp(34), context.dp(1)).apply { rightMargin = context.dp(10) })
            addView(eyebrow(context, palette, value))
        }

    fun pill(context: Context, palette: Palette, textValue: String, online: Boolean = true): LinearLayout =
        context.horizontal().apply {
            background = ColorDrawable(Color.TRANSPARENT)
            setPadding(0, context.dp(5), 0, context.dp(5))
            addView(dot(context, if (online) palette.primary else palette.muted), LinearLayout.LayoutParams(context.dp(7), context.dp(7)).apply { rightMargin = context.dp(7) })
            addView(context.text(textValue, 10f, if (online) palette.primary else palette.muted, true))
        }

    fun dot(context: Context, color: Int): View = View(context).apply {
        background = context.rounded(color, 999)
    }

    fun quietAction(context: Context, palette: Palette, label: String, onClick: () -> Unit): LinearLayout =
        context.horizontal().apply {
            background = context.phoneWebActionSurface(palette)
            minimumHeight = context.dp(50)
            setPadding(0, context.dp(6), 0, context.dp(6))
            addView(context.text(label, 14f, palette.text, true).weight())
            addView(context.text("→", 20f, palette.text, true))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun button(context: Context, palette: Palette, label: String, primary: Boolean = true, onClick: () -> Unit): TextView =
        context.text(label, 12f, if (primary) palette.buttonInk else palette.text, true, Gravity.CENTER).apply {
            minHeight = context.dp(44)
            setPadding(context.dp(13), context.dp(10), context.dp(13), context.dp(10))
            background = context.phoneWebActionSurface(palette)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun ghostButton(context: Context, palette: Palette, label: String, onClick: () -> Unit): TextView =
        context.text(label, 11f, palette.primaryDark, true, Gravity.CENTER).apply {
            minimumHeight = context.dp(36)
            setPadding(context.dp(10), context.dp(7), context.dp(10), context.dp(7))
            background = ColorDrawable(Color.TRANSPARENT)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun field(context: Context, palette: Palette, label: String, hint: String, password: Boolean = false, numeric: Boolean = false, value: String = ""): Pair<LinearLayout, EditText> {
        val input = context.input(hint, palette, numeric = numeric, password = password).apply {
            setText(value)
            setSelection(text.length)
        }
        val holder = context.vertical().apply {
            addView(context.text(label, 11f, palette.muted, true).margins(bottom = 6))
            addView(input.matchWidth())
        }
        return holder to input
    }

    fun sectionTitle(context: Context, palette: Palette, title: String, subtitle: String = "", action: View? = null): LinearLayout =
        context.vertical().apply {
            addView(
                context.horizontal().apply {
                    addView(
                        context.vertical().apply {
                            addView(context.text(title, 19f, palette.text, true))
                            if (subtitle.isNotBlank()) addView(context.text(subtitle, 11f, palette.muted).margins(top = 4))
                        }.weight(),
                    )
                    if (action != null) addView(action)
                }.matchWidth(),
            )
        }

    fun valueRow(context: Context, palette: Palette, label: String, value: TextView, last: Boolean = false): LinearLayout =
        context.vertical().apply {
            addView(
                context.horizontal().apply {
                    setPadding(0, context.dp(12), 0, context.dp(12))
                    addView(context.text(label, 12f, palette.muted).weight())
                    addView(value.apply { textSize = 13f; setTypeface(Typeface.create("sans", Typeface.BOLD)) })
                }.matchWidth(),
            )
            if (!last) addView(View(context).apply { setBackgroundColor(palette.line) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(1)))
        }

    fun toggle(context: Context, palette: Palette, label: String, checked: Boolean, onChanged: (Boolean) -> Unit): Switch =
        Switch(context).apply {
            text = label
            textSize = 11f
            setTextColor(palette.text)
            isChecked = checked
            isFocusable = false
            isFocusableInTouchMode = false
            setOnCheckedChangeListener { _, value -> onChanged(value) }
        }

    fun horizontalStrip(context: Context, content: View): HorizontalScrollView =
        HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            addView(content)
        }

    fun spacer(context: Context, dp: Number): Space = Space(context).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(dp))
    }

    fun fullWidth(view: View): View = view.apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun number(value: Double?, digits: Int = 1): String =
        value?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.${digits}f", it) } ?: "--"

    private fun isDark(palette: Palette): Boolean = palette.text == Color.rgb(239, 241, 232)
}
