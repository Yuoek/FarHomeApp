package com.farmhome.app

import android.Manifest
import android.animation.ObjectAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.integration.android.IntentIntegrator
import com.google.zxing.integration.android.IntentResult
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var preferences: Preferences
    private lateinit var api: ApiClient

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sensorHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(4)
    private val palette: Palette get() = if (preferences.darkTheme) Ui.dark else Ui.light
    private val english: Boolean get() = preferences.language == "en"
    // Both phones and tablets use the phone console. The page is capped and
    // centered by setPage(), so a tablet never falls back to the old wide UI.
    private val compactWidth: Boolean
        get() = true
    private val phoneUiWidthDp: Int
        get() = PhoneUiLayout.pageWidthDp(resources.configuration.screenWidthDp)
    private val illustrationViews = WeakHashMap<ImageView, Unit>()

    private var screen = Screen.LOGIN
    private var cameras: List<Camera> = emptyList()
    private var activeCamera: Camera? = null
    private var status: DetectionStatus? = null
    private var logs: List<AlertLog> = emptyList()
    private var previousAlarmKey: String? = null
    private var polling = false
    private var showingLogin = false
    private var updateCheckStarted = false
    private var updateDialog: Dialog? = null
    private var newsDialog: Dialog? = null
    private var versionInfoDialog: Dialog? = null
    private var latestUpdate: AppUpdateInfo? = null
    private var latestNews: AppNewsInfo? = null
    private var pendingQrFill: ((String) -> Unit)? = null
    private var setupReturnScreen = Screen.LOGIN

    private var currentStream: LivePreviewView? = null
    private var renderedLogsSignature = ""
    private var renderedLocalAlarmSignature = ""
    private var cameraSpinner: Spinner? = null
    private var rosTopicSpinner: Spinner? = null
    private var rosTopicNote: TextView? = null
    private var cameraSourceNote: TextView? = null
    private var previewSourceNote: TextView? = null
    private var videoSourceBadge: TextView? = null
    private var removeCameraButton: Button? = null
    private val videoSourceButtons = linkedMapOf<String, Button>()
    private var dashboardFields: DashboardFields? = null
    private var monitorFields: MonitorFields? = null
    private var sourceMode = SourceMode.PHONE
    private var serverSourceKind = ServerSourceKind.IP
    private var directOnlyMode = false
    private var pageGeneration = 0
    private var rosTopics: List<RosTopic> = emptyList()
    private var rosDiscoveryDetail = ""
    private var updatingRosTopicSelection = false
    private var loadingRosTopics = false
    private var rosSubscriptionReadyKey = ""
    private var rosSubscriptionSyncKey = ""
    private var localAlarms: List<LocalAlarm> = emptyList()
    private var deviceState = DeviceLiveState()
    private var cameraPermissionRequested = false
    private var currentInferenceMode = InferenceMode.NONE
    private var renderedInferenceMode = InferenceMode.NONE
    private var inferenceNodes: Map<InferenceMode, InferenceNode> =
        mapOf(InferenceMode.CPU to InferenceNodeCatalog.cpu())
    private var inferenceNodesLoaded = false
    private var inferenceControl: InferenceControl? = null
    private var phoneLensContainer: LinearLayout? = null
    private var sourcePickerContainer: LinearLayout? = null
    private var rosPickerContainer: LinearLayout? = null
    private var phoneLensButtons: Map<PhoneCameraLens, Button> = emptyMap()
    private var orientationButtons: Map<AppOrientationMode, Button> = emptyMap()
    private var ratioButtons: Map<VideoAspectRatio, Button> = emptyMap()
    private var streamControlsExpanded = true
    private var streamControlSummary: TextView? = null
    private var streamControlToggle: TextView? = null
    private var streamControlBody: LinearLayout? = null
    private var dashboardCameraStrip: LinearLayout? = null
    private var dashboardCameraCount: TextView? = null
    private var renderedCameraRailSignature = ""
    private var monitorCameraSpinner: Spinner? = null
    private var monitorCameraEntries: List<Camera> = emptyList()
    private var sensorSnapshot: SensorSnapshot? = null
    private var sensorPanelView: SensorPanelView? = null
    private var sensorError = ""
    private var sensorLoading = false
    private var sensorLoadedAt = 0L
    private var monitorSensorReadout: TextView? = null
    private var sensorPolling = false
    private var monitorSensorSwitch: Switch? = null

    private enum class Screen {
        SETUP,
        LOGIN,
        REGISTER,
        DASHBOARD,
        MONITOR,
        DEVICES,
    }

    private enum class SourceMode {
        SERVER,
        PHONE,
    }

    private enum class ServerSourceKind {
        IP,
        ROS,
    }

    private data class LocalAlarm(
        val file: File,
        val timeMillis: Long,
        val personCount: Int,
        val poultryCount: Int,
        val time: String,
    )

    private data class DeviceLiveState(
        val persons: Int = 0,
        val poultry: Int = 0,
        val consecutiveFrames: Int = 0,
        val requiredFrames: Int = 3,
        val fps: Double = 0.0,
        val latencyMs: Long = 0L,
        val framesAnalyzed: Long = 0L,
        val startedAtElapsed: Long = 0L,
        val online: Boolean = false,
        val status: String = "正在准备手机摄像头…",
    )

    private data class InferenceControl(
        val buttons: Map<InferenceMode, Button>,
        val summary: TextView,
    )

    private data class DashboardFields(
        val connection: TextView,
        val heroTitle: TextView,
        val heroSubtitle: TextView,
        val persons: TextView,
        val today: TextView,
        val total: TextView,
        val fps: TextView,
        val alertState: TextView,
        val alertTitle: TextView,
        val alertTime: TextView,
        val alertCard: LinearLayout,
        val logsBox: LinearLayout,
    )

    private data class MonitorFields(
        val connection: TextView,
        val heroTitle: TextView,
        val heroSubtitle: TextView,
        val streamMeta: TextView,
        val persons: TextView,
        val alertState: TextView,
        val debounce: TextView,
        val lastCheck: TextView,
        val fps: TextView,
        val latency: TextView,
        val frames: TextView,
        val uptime: TextView,
        val logsBox: LinearLayout,
        val settingsBox: LinearLayout?,
        val debounceInput: EditText?,
        val cooldownInput: EditText?,
        val confidenceInput: EditText?,
        val saveSettings: Button?,
    )

    private val sensorTick = object : Runnable {
        override fun run() {
            if (!sensorPolling || isFinishing || isDestroyed) return
            if (screen == Screen.DASHBOARD || screen == Screen.MONITOR) {
                loadSensors()
            }
            sensorHandler.postDelayed(this, SENSOR_REFRESH_MILLIS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = (application as FarmApplication).preferences
        api = (application as FarmApplication).apiClient
        inferenceNodes = InferenceNodeCatalog.merge(
            preferences.directInferenceNodes().map {
                it.copy(available = false, detail = "等待局域网探测")
            },
            emptyList(),
        )
        directOnlyMode = preferences.lanOnlyMode || preferences.phoneOnlyMode
        applyOrientationMode(preferences.orientationMode, persist = false)
        val openDeviceCamera = intent?.action == ACTION_OPEN_DEVICE_CAMERA
        if (openDeviceCamera) {
            sourceMode = SourceMode.PHONE
        }
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        applyThemeColors()
        api.setUnauthorizedHandler {
            mainHandler.post {
                if (!showingLogin && !directOnlyMode) {
                    api.clearSession()
                    if (UnauthorizedNavigationPolicy.shouldShowLogin(
                            directOnlyMode = directOnlyMode,
                            serverSourceActive = sourceMode == SourceMode.SERVER,
                        )
                    ) {
                        showLogin(
                            message = if (english) {
                                "Your session expired. Please sign in again."
                            } else {
                                "登录已失效，请重新登录"
                            },
                        )
                    } else {
                        toast("登录已失效，手机本机巡检继续运行")
                    }
                }
            }
        }

        if (openDeviceCamera) {
            enterPhoneMode(offline = false)
        } else if (preferences.phoneOnlyMode) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) enterPhoneMode(offline = true)
            }
        } else if (directOnlyMode) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) enterDirectIpMode()
            }
        } else {
            showLogin()
        }
        if (StartupNavigationPolicy.shouldCheckSavedSession(
                openDeviceCamera = openDeviceCamera,
                directOnlyMode = directOnlyMode,
                baseUrl = preferences.baseUrl,
            )
        ) {
            checkSavedSession()
        }
        checkForAppUpdate()
    }

    override fun onDestroy() {
        updateDialog?.dismiss()
        newsDialog?.dismiss()
        versionInfoDialog?.dismiss()
        updateDialog = null
        newsDialog = null
        versionInfoDialog = null
        sensorPolling = false
        sensorHandler.removeCallbacksAndMessages(null)
        stopPolling()
        currentStream?.stop()
        currentStream = null
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onPause() {
        currentStream?.pauseDeviceCamera()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (sourceMode == SourceMode.PHONE) currentStream?.resumeDeviceCamera()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            currentStream?.let { stream ->
                stream.layoutParams = previewLayoutParams()
                stream.requestLayout()
            }
            refreshDisplayControlStyles()
            updateDynamicViews()
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        when (screen) {
            Screen.DASHBOARD, Screen.LOGIN -> super.onBackPressed()
            Screen.REGISTER -> showLogin()
            Screen.SETUP -> showAfterSetup()
            Screen.MONITOR, Screen.DEVICES -> showDashboard()
        }
    }

    private fun checkSavedSession() {
        io(
            { api.me() },
            success = {
                if (!StartupNavigationPolicy.mayApplySessionResult(
                        directOnlyMode = directOnlyMode,
                        onLoginScreen = screen == Screen.LOGIN,
                    )
                ) {
                    return@io
                }
                sourceMode = SourceMode.SERVER
                showDashboard()
            },
            error = { /* Login remains visible. */ },
        )
    }

    private fun showSetup(returnTo: Screen = Screen.LOGIN) {
        stopPolling()
        currentStream?.stop()
        currentStream = null
        setupReturnScreen = returnTo
        showingLogin = false
        screen = Screen.SETUP
        val content = vertical(22).apply { background = farmBackground(palette) }.apply {
            addView(spacer(this@MainActivity, 34))
            addView(
                gardenBackdrop(),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(96),
                ),
            )
            val mascot = illustration(
                R.drawable.farm_guardian_mark,
                ImageView.ScaleType.FIT_CENTER,
            )
            animateMascot(mascot)
            addView(mascot, LinearLayout.LayoutParams(dp(104), dp(104)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            })
            addView(
                text("农家禽监控", 30f, palette.primary, true, Gravity.CENTER).matchWidth()
                    .margins(top = 14),
            )
            addView(
                text(
                    "FARM INTRUSION GUARD",
                    12f,
                    palette.muted,
                    true,
                    Gravity.CENTER,
                ).matchWidth().margins(top = 3),
            )
            addView(spacer(this@MainActivity, 34))
        }

        val card = card(palette, 20).matchWidth().margins(left = 8, right = 8)
        card.addView(text("服务器设置", 21f, palette.text, true))
        card.addView(
            text(
                "服务器地址可以稍后再改。手机摄像头与本机 YOLO 不依赖服务器，也可以先在登录页离线进入。",
                14f,
                palette.muted,
            ).margins(top = 8),
        )
        card.addView(spacer(this@MainActivity, 20))
        val address = input("http://192.168.1.101:8091", palette).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(preferences.baseUrl)
            setSelection(text.length)
        }
        card.addView(address.matchWidth())
        card.addView(
            text(
                "支持 http:// 与 https://；请勿填写摄像头本身的地址。",
                12f,
                palette.muted,
            ).margins(top = 8),
        )
        card.addView(spacer(this@MainActivity, 18))
        card.addView(text("Hugo API · 版本与农棚动态", 14f, palette.text, true))
        card.addView(
            text(
                "当前：${preferences.hugoApiBaseUrl}\n默认连接本地 Hugo，也可以填写局域网 IP；部署后可直接改成域名。",
                12f,
                palette.muted,
            ).margins(top = 6),
        )
        val hugoApi = button("配置 Hugo API", palette, false)
            .matchWidth()
            .margins(top = 10)
        hugoApi.setOnClickListener { showHugoApiSettings() }
        card.addView(hugoApi)
        val connect = button("保存服务器设置", palette).matchWidth().margins(top = 20)
        val back = button(
            if (returnTo == Screen.LOGIN || returnTo == Screen.REGISTER) "返回登录" else "返回监控台",
            palette,
            false,
        ).matchWidth().margins(top = 8)
        card.addView(connect)
        card.addView(back)
        connect.setOnClickListener {
            val value = address.text.toString()
            runCatching { api.updateBaseUrl(value) }
                .onSuccess {
                    api.clearSession()
                    inferenceNodesLoaded = false
                    directOnlyMode = false
                    preferences.lanOnlyMode = false
                    preferences.phoneOnlyMode = false
                    toast("服务器地址已保存")
                    showAfterSetup()
                }
                .onFailure { toast(it.message ?: "服务器地址无效") }
        }
        back.setOnClickListener {
            if (preferences.baseUrl.isBlank() &&
                !directOnlyMode &&
                returnTo != Screen.LOGIN &&
                returnTo != Screen.REGISTER
            ) {
                sourceMode = SourceMode.PHONE
            }
            showAfterSetup()
        }
        content.addView(card)
        content.addView(spacer(this@MainActivity, 20))
        setPage(content)
    }

    private fun showAfterSetup() {
        when (setupReturnScreen) {
            Screen.DASHBOARD -> showDashboard()
            Screen.MONITOR -> showMonitor()
            Screen.DEVICES -> showDevices()
            else -> showLogin()
        }
    }

    private fun showLoginEntry() {
        val root = vertical().apply { background = farmBackground(palette) }
        val header = horizontal()
        val markSize = if (compactWidth) 42 else 44
        header.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.farm_guardian_mark)
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = glassControlSurface(palette, 999)
                clipToOutline = true
            },
            LinearLayout.LayoutParams(dp(markSize), dp(markSize)).apply {
                setMargins(0, 0, dp(9), 0)
            },
        )
        if (compactWidth) {
            header.addView(View(this).weight())
            header.addView(mobileMenuButton())
        } else {
            header.addView(
                vertical().apply {
                    addView(text("农家禽监控", 16f, palette.text, true))
                    addView(text("FARM INTRUSION GUARD", 8f, palette.muted, true).margins(top = 3))
                }.weight(),
            )
            val language = topButton(if (english) "中" else "EN")
            val theme = topButton(if (preferences.darkTheme) "日" else "夜")
            header.addView(language)
            header.addView(theme)
            language.setOnClickListener {
                preferences.language = if (english) "zh-CN" else "en"
                window.decorView.post { recreate() }
            }
            theme.setOnClickListener {
                preferences.darkTheme = !preferences.darkTheme
                applyThemeColors()
                window.decorView.post { recreate() }
            }
        }
        root.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(if (compactWidth) 42 else 44),
            ).apply {
                setMargins(
                    dp(if (compactWidth) 12 else 14),
                    dp(12),
                    dp(12),
                    dp(6),
                )
            },
        )

        val screenWidthDp = phoneUiWidthDp
        val narrowWebWidth = screenWidthDp <= 720
        val centeredScene = screenWidthDp <= 900
        val stage = FrameLayout(this).apply {
            clipChildren = true
            clipToPadding = true
        }
        val rings = ImageView(this).apply {
            background = rounded(Color.TRANSPARENT, 999, palette.glassHighlight)
            alpha = if (preferences.darkTheme) 0.42f else 0.55f
        }
        val outerRingSize = maxOf(
            510,
            minOf((screenWidthDp * 0.56f).toInt(), 790),
        )
        val ringGravity = if (centeredScene) {
            Gravity.CENTER
        } else {
            Gravity.START or Gravity.CENTER_VERTICAL
        }
        val outerRingLeftMargin = if (centeredScene) 0 else {
            ((screenWidthDp * 0.19f) - outerRingSize / 2f).toInt()
        }
        stage.addView(
            rings,
            FrameLayout.LayoutParams(dp(outerRingSize), dp(outerRingSize), ringGravity).apply {
                leftMargin = dp(outerRingLeftMargin)
            },
        )
        val innerRingSize = maxOf(
            440,
            minOf((screenWidthDp * 0.49f).toInt(), 700),
        )
        stage.addView(
            View(this).apply {
                background = rounded(Color.TRANSPARENT, 999, palette.line)
                alpha = if (preferences.darkTheme) 0.34f else 0.48f
            },
            FrameLayout.LayoutParams(
                dp(innerRingSize),
                dp(innerRingSize),
                ringGravity,
            ).apply {
                leftMargin = dp(
                    if (centeredScene) 0 else {
                        ((screenWidthDp * 0.19f) - innerRingSize / 2f).toInt()
                    },
                )
            },
        )
        val mascot = illustration(
            R.drawable.farm_guardian_mark,
            ImageView.ScaleType.FIT_CENTER,
        ).apply {
            adjustViewBounds = true
            alpha = (if (compactWidth) 0.78f else if (centeredScene) 0.50f else 0.75f) *
                preferences.illustrationOpacity
        }
        animateMascot(mascot, 3)
        val pugSize = if (compactWidth) {
            minOf((screenWidthDp * 0.92f).toInt(), 350)
        } else if (centeredScene) {
            minOf((screenWidthDp * 0.84f).toInt(), 610)
        } else {
            maxOf(390, minOf((screenWidthDp * 0.45f).toInt(), 680))
        }
        val sceneLeftMargin = if (centeredScene) 0 else {
            ((screenWidthDp * 0.19f) - pugSize / 2f).toInt()
        }
        val sceneGravity = if (centeredScene) {
            Gravity.CENTER
        } else {
            Gravity.START or Gravity.CENTER_VERTICAL
        }
        stage.addView(
            mascot,
            FrameLayout.LayoutParams(dp(pugSize), dp(pugSize), sceneGravity).apply {
                leftMargin = dp(sceneLeftMargin)
            },
        )
        val entryWidthDp = if (compactWidth) {
            minOf(screenWidthDp - 44, 340)
        } else if (narrowWebWidth) {
            maxOf(145, minOf(230, (screenWidthDp * 0.42f).toInt()))
        } else {
            maxOf(180, minOf(252, (screenWidthDp * 0.34f).toInt()))
        }
        val enter = vertical(11).apply {
            gravity = Gravity.CENTER
            background = glassControlSurface(palette, 999)
            addView(text("ENTER", 20f, palette.text, true, Gravity.CENTER).matchWidth())
            addView(
                text("进入农棚", 10f, palette.muted, true, Gravity.CENTER).matchWidth().margins(top = 4),
            )
            isClickable = true
            isFocusable = true
            contentDescription = "进入农家禽监控登录页"
            setOnClickListener { showLogin(entry = false) }
        }
        val entryCaption = text(
            "实时画面 · 设备状态 · 安全告警",
            8f,
            palette.muted,
            true,
            Gravity.CENTER,
        ).matchWidth().margins(top = 12)
        val entryColumn = vertical().apply {
            addView(enter.matchWidth())
            addView(entryCaption)
        }
        if (compactWidth) {
            stage.addView(
                entryColumn,
                FrameLayout.LayoutParams(
                    dp(entryWidthDp),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                ).apply { bottomMargin = dp(74) },
            )
        } else {
            val entryCenterFraction = if (narrowWebWidth) 0.76f else 0.85f
            val entryRightMarginDp = maxOf(
                8,
                (screenWidthDp * (1f - entryCenterFraction) - entryWidthDp / 2f).toInt(),
            )
            stage.addView(
                entryColumn,
                FrameLayout.LayoutParams(
                    dp(entryWidthDp),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL or Gravity.END,
                ).apply {
                    rightMargin = dp(entryRightMarginDp)
                },
            )
        }
        root.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(
            vertical().apply {
                addView(
                    text("FARMHOME · PRIVATE ACCESS", 9f, palette.primary, true, Gravity.CENTER)
                        .matchWidth(),
                )
                addView(
                    text("实时画面 · 设备状态 · 安全告警", 10f, palette.muted, gravity = Gravity.CENTER)
                        .matchWidth().margins(top = 8, bottom = 12),
                )
            }.matchWidth().margins(18, 0, 18, 16),
        )
        setPage(root)
    }

    private fun showLogin(
        message: String = "",
        entry: Boolean = message.isBlank(),
    ) {
        stopPolling()
        currentStream?.stop()
        currentStream = null
        showingLogin = true
        screen = Screen.LOGIN
        if (entry) {
            showLoginEntry()
            return
        }
        val login = vertical(12).apply {
            addView(spacer(this@MainActivity, if (compactWidth) 4 else 10))
            addView(
                horizontal().apply {
                    addView(
                        ImageView(this@MainActivity).apply {
                            setImageResource(R.drawable.farm_guardian_mark)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            contentDescription = "农家禽监控巴哥守望员标志"
                            background = glassSurface(palette, 999)
                            clipToOutline = true
                        },
                        LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                            setMargins(0, 0, dp(9), 0)
                        },
                    )
                    if (compactWidth) {
                        addView(View(this@MainActivity).weight())
                        addView(mobileMenuButton())
                    } else {
                        addView(
                            vertical().apply {
                                addView(text("农家禽监控", 16f, palette.text, true))
                                addView(
                                    text(
                                        "FARM INTRUSION GUARD",
                                        8f,
                                        palette.muted,
                                        true,
                                    ).margins(top = 3),
                                )
                            }.weight(),
                        )
                        val language = topButton(if (english) "中" else "EN").apply {
                            contentDescription = "切换语言"
                            minWidth = dp(58)
                            setOnClickListener {
                                preferences.language = if (english) "zh-CN" else "en"
                                window.decorView.post { recreate() }
                            }
                        }
                        val theme = topButton(if (preferences.darkTheme) "☀" else "☾").apply {
                            contentDescription = "切换主题"
                            setOnClickListener {
                                preferences.darkTheme = !preferences.darkTheme
                                applyThemeColors()
                                window.decorView.post { recreate() }
                            }
                        }
                        addView(language)
                        addView(theme)
                    }
                }.matchWidth(),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(42),
                ),
            )
            addView(spacer(this@MainActivity, if (compactWidth) 14 else 20))

            val panel = vertical(if (compactWidth) 0 else 22).apply {
                background = if (compactWidth) null else glassSurface(palette, 26)
                addView(
                    text(
                        if (compactWidth) "农场账号验证" else "—  农家禽监控 · 账号验证",
                        if (compactWidth) 9f else 10f,
                        palette.primary,
                        true,
                        Gravity.CENTER,
                    ).matchWidth().margins(top = if (compactWidth) 4 else 0),
                )
                if (!compactWidth) {
                    val mascot = illustration(
                        R.drawable.farm_guardian_mark,
                        ImageView.ScaleType.FIT_CENTER,
                    ).apply { adjustViewBounds = true }
                    animateMascot(mascot, 3)
                    addView(
                        mascot,
                        LinearLayout.LayoutParams(dp(66), dp(66)).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            topMargin = dp(13)
                        },
                    )
                }
                addView(
                    text(
                        "欢迎回来",
                        if (compactWidth) 30f else 27f,
                        palette.text,
                        true,
                        Gravity.CENTER,
                    ).matchWidth().margins(top = if (compactWidth) 12 else 10),
                )
                addView(
                    text(
                        if (compactWidth) {
                            "账号验证后进入实时监控台"
                        } else if (english) {
                            "A gentle pug guardian keeps every little friend in view."
                        } else {
                            "账号验证后进入实时巡检；巴哥守望员把画面与提醒安静收在一处。"
                        },
                        if (compactWidth) 12f else 11f,
                        palette.muted,
                        gravity = Gravity.CENTER,
                    ).matchWidth().margins(top = 6),
                )
                if (!compactWidth) {
                    addView(
                        text(
                            if (preferences.baseUrl.isBlank()) {
                                "尚未设置服务器 · 本机 YOLO 可直接使用"
                            } else {
                                "服务器 ${preferences.baseUrl}"
                            },
                            10f,
                            if (preferences.baseUrl.isBlank()) palette.primary else palette.muted,
                            true,
                            Gravity.CENTER,
                        ).matchWidth().margins(top = 14).apply {
                            background = glassSurface(palette, 999)
                            setPadding(dp(12), dp(8), dp(12), dp(8))
                        },
                    )
                }
                if (message.isNotBlank()) {
                    addView(
                        text(message, 12f, palette.danger, gravity = Gravity.CENTER)
                            .matchWidth().margins(top = 10),
                    )
                }

                val username = input("用户名", palette).apply {
                    setText(if (preferences.baseUrl.isBlank()) "" else "Yuoek")
                    setSelection(text.length)
                }
                val password = input("密码", palette, password = true)
                val deviceName = input("设备名称（可选）", palette).apply {
                    setText(preferences.deviceName)
                    setSelection(text.length)
                }
                val submit = button(if (english) "Sign in and sync" else "登录并同步监控", palette)
                val register = button(if (english) "Create account" else "注册新账号", palette, false)
                val offline = button(
                    if (english) "Enter phone-only mode" else "进入本机巡检",
                    palette,
                    false,
                )
                val directIp = button(
                    if (english) "Same-LAN IP / ROS" else "同网段 IP / ROS",
                    palette,
                    false,
                )
                val server = button(if (english) "Server settings" else "服务器设置", palette, false)
                val appearance = button(
                    if (english) "Image opacity" else "调整图片透明度",
                    palette,
                    false,
                )
                val error = text("", 12f, palette.danger)
                if (compactWidth) {
                    addView(labeledField("用户名", username).matchWidth().margins(top = 24))
                    addView(labeledField("密码", password).matchWidth().margins(top = 18))
                    addView(labeledField("设备名称 · 选填", deviceName).matchWidth().margins(top = 18))
                } else {
                    addView(username.matchWidth().margins(top = 20))
                    addView(password.matchWidth().margins(top = 10))
                    addView(deviceName.matchWidth().margins(top = 10))
                }
                addView(error.matchWidth().margins(top = 8))
                addView(submit.matchWidth().margins(top = 14))
                addView(register.matchWidth().margins(top = 8))
                addView(
                    text("无需账号也可直接巡检", 10f, palette.muted, true)
                        .matchWidth().margins(top = 18, bottom = 7),
                )
                addView(offline.matchWidth())
                addView(directIp.matchWidth().margins(top = 8))
                val utilities = horizontal()
                utilities.addView(server.weight())
                utilities.addView(appearance.weight().margins(left = 8))
                addView(utilities.matchWidth().margins(top = 10))

                submit.setOnClickListener {
                    val user = username.text.toString().trim()
                    val secret = password.text.toString()
                    if (user.isBlank() || secret.isBlank()) {
                        error.text = if (english) {
                            "Enter a username and password."
                        } else {
                            "请输入用户名和密码"
                        }
                        return@setOnClickListener
                    }
                    if (preferences.baseUrl.isBlank()) {
                        error.text = if (english) {
                            "Set a server first, or continue in phone-only mode."
                        } else {
                            "请先设置服务器，或选择离线进入本机巡检"
                        }
                        return@setOnClickListener
                    }
                    submit.isEnabled = false
                    submit.text = if (english) "Signing in..." else "正在登录..."
                    io(
                        { api.login(user, secret, deviceName.text.toString()) },
                        success = {
                            directOnlyMode = false
                            preferences.lanOnlyMode = false
                            preferences.phoneOnlyMode = false
                            sourceMode = SourceMode.SERVER
                            showingLogin = false
                            showDashboard()
                        },
                        error = {
                            submit.isEnabled = true
                            submit.text = if (english) "Sign in and sync" else "登录并同步监控"
                            error.text = loginError(it)
                            password.requestFocus()
                        },
                    )
                }
                register.setOnClickListener { showRegister() }
                offline.setOnClickListener { enterPhoneMode(offline = true) }
                directIp.setOnClickListener { enterDirectIpMode() }
                server.setOnClickListener { showSetup(returnTo = Screen.LOGIN) }
                appearance.setOnClickListener { showAppearanceSettings() }
            }
            val panelWidthDp = if (compactWidth) {
                (phoneUiWidthDp - 32).coerceAtLeast(240)
            } else {
                minOf(phoneUiWidthDp - 20, 452)
            }
            val panelHolder = horizontal().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(
                    panel,
                    LinearLayout.LayoutParams(
                        dp(panelWidthDp),
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            addView(panelHolder.matchWidth().margins(top = 4, left = 2, right = 2))
            addView(
                text(
                    "巴哥守望员 · 正在巡看小院",
                    10f,
                    palette.muted,
                    gravity = Gravity.CENTER,
                ).matchWidth().margins(top = 18, bottom = 16),
            )
        }
        setPage(ScrollView(this).apply {
            background = farmBackground(palette)
            clipToPadding = false
            addView(login)
        })
    }

    private fun showRegister() {
        stopPolling()
        currentStream?.stop()
        currentStream = null
        showingLogin = true
        screen = Screen.REGISTER
        val body = vertical(if (compactWidth) 14 else 20).apply {
            background = farmBackground(palette)
            if (compactWidth) {
                addView(
                    horizontal().apply {
                        addView(
                            ImageView(this@MainActivity).apply {
                                setImageResource(R.drawable.farm_guardian_mark)
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                background = glassControlSurface(palette, 999)
                                clipToOutline = true
                            },
                            LinearLayout.LayoutParams(dp(42), dp(42)),
                        )
                        addView(View(this@MainActivity).weight())
                        addView(mobileMenuButton())
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(42),
                    ).apply { bottomMargin = dp(24) },
                )
            }
        }
        val mascot = illustration(
            R.drawable.farm_guardian_mark,
            ImageView.ScaleType.FIT_CENTER,
        )
        if (!compactWidth) {
            animateMascot(mascot, 3)
            body.addView(
                mascot,
                LinearLayout.LayoutParams(dp(104), dp(104)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )
        }
        body.addView(
            text(
                "创建农家禽账号",
                if (compactWidth) 30f else 27f,
                palette.primary,
                true,
                Gravity.CENTER,
            ).matchWidth().margins(top = if (compactWidth) 0 else 10),
        )
        body.addView(
            text(
                "注册成功会自动登录。服务器地址可稍后在应用内设置。",
                13f,
                palette.muted,
                gravity = Gravity.CENTER,
            ).matchWidth().margins(top = 5, bottom = 16),
        )
        val username = input("用户名（2–32 个字符，可用汉字）", palette)
        val password = input("密码（至少 8 个字符）", palette, password = true)
        val confirm = input("再次输入密码", palette, password = true)
        val deviceName = input("设备名称（可选）", palette).apply {
            setText(preferences.deviceName)
        }
        val error = text("", 13f, palette.danger)
        val submit = button(if (english) "Register and sign in" else "注册并登录", palette)
        val settings = button(if (english) "Server settings" else "服务器设置", palette, false)
        val back = button(if (english) "Back to sign in" else "返回登录", palette, false)
        val card = vertical(if (compactWidth) 0 else 18).apply {
            if (!compactWidth) background = glassSurface(palette, 22)
        }.matchWidth()
        if (compactWidth) {
            card.addView(labeledField("用户名", username).matchWidth())
            card.addView(labeledField("密码", password).matchWidth().margins(top = 18))
            card.addView(labeledField("确认密码", confirm).matchWidth().margins(top = 18))
            card.addView(labeledField("设备名称 · 选填", deviceName).matchWidth().margins(top = 18))
        } else {
            card.addView(username.matchWidth())
            card.addView(password.matchWidth().margins(top = 10))
            card.addView(confirm.matchWidth().margins(top = 10))
            card.addView(deviceName.matchWidth().margins(top = 10))
        }
        card.addView(error.matchWidth().margins(top = 9))
        card.addView(submit.matchWidth().margins(top = 14))
        card.addView(settings.matchWidth().margins(top = 8))
        card.addView(back.matchWidth().margins(top = 8))
        body.addView(card)
        submit.setOnClickListener {
            val user = username.text.toString().trim()
            val secret = password.text.toString()
            if (user.length < 2 || secret.length < 8) {
                error.text = "用户名至少 2 个字符，密码至少 8 个字符"
                return@setOnClickListener
            }
            if (secret != confirm.text.toString()) {
                error.text = "两次输入的密码不一致"
                return@setOnClickListener
            }
            if (preferences.baseUrl.isBlank()) {
                error.text = "注册需要已连接的 Go 服务器；服务器可在应用内设置"
                return@setOnClickListener
            }
            submit.isEnabled = false
            submit.text = "正在创建账号..."
            io(
                { api.register(user, secret, deviceName.text.toString()) },
                success = {
                    directOnlyMode = false
                    preferences.lanOnlyMode = false
                    preferences.phoneOnlyMode = false
                    sourceMode = SourceMode.SERVER
                    showingLogin = false
                    showDashboard()
                },
                error = {
                    submit.isEnabled = true
                    submit.text = if (english) "Register and sign in" else "注册并登录"
                    error.text = it.message ?: "注册失败"
                },
            )
        }
        settings.setOnClickListener { showSetup(returnTo = Screen.REGISTER) }
        back.setOnClickListener { showLogin() }
        setPage(ScrollView(this).apply { addView(body) })
    }

    private fun enterPhoneMode(offline: Boolean = false) {
        if (offline) {
            directOnlyMode = true
            preferences.phoneOnlyMode = true
            preferences.lanOnlyMode = false
        } else if (!directOnlyMode) {
            preferences.phoneOnlyMode = false
            preferences.lanOnlyMode = false
        }
        sourceMode = SourceMode.PHONE
        currentInferenceMode = resolveStoredInference()
        deviceState = DeviceLiveState(
            status = if (currentInferenceMode.isEnabled) {
                "手机 ${currentInferenceMode.name} YOLO"
            } else {
                "手机摄像头 · 推理已关闭"
            },
        )
        showingLogin = false
        showDashboard()
    }

    private fun enterDirectIpMode() {
        directOnlyMode = true
        preferences.lanOnlyMode = true
        preferences.phoneOnlyMode = false
        sourceMode = SourceMode.SERVER
        serverSourceKind = ServerSourceKind.IP
        activeCamera = null
        currentInferenceMode = InferenceMode.CPU
        deviceState = DeviceLiveState(status = "正在查找同网段摄像头与 ROS 视频桥…")
        showingLogin = false
        showDashboard()
    }

    private fun startSensorPolling() {
        if (!sensorPolling) {
            sensorPolling = true
            sensorHandler.removeCallbacks(sensorTick)
            sensorHandler.post(sensorTick)
        }
        loadSensors(force = true)
    }

    private fun loadSensors(force: Boolean = false) {
        if (screen != Screen.DASHBOARD && screen != Screen.MONITOR) return
        if (baseUrlUnavailableForSensors()) {
            sensorLoading = false
            renderSensorViews()
            return
        }
        if (!preferences.sensorsVisible) {
            renderSensorViews()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (sensorLoading || (!force && now - sensorLoadedAt < SENSOR_REFRESH_MILLIS)) return
        sensorLoading = true
        renderSensorViews()
        sensorIo(
            { api.sensors() },
            success = { snapshot ->
                sensorSnapshot = snapshot
                sensorError = ""
                sensorLoadedAt = SystemClock.elapsedRealtime()
                sensorLoading = false
                renderSensorViews()
            },
            error = {
                sensorError = it.message ?: "传感数据加载失败"
                sensorLoadedAt = SystemClock.elapsedRealtime()
                sensorLoading = false
                renderSensorViews()
            },
        )
    }

    private fun baseUrlUnavailableForSensors(): Boolean =
        preferences.baseUrl.isBlank() || !api.hasSession()

    private fun renderSensorViews() {
        val visible = preferences.sensorsVisible
        sensorPanelView?.render(
            snapshot = sensorSnapshot,
            error = sensorError,
            loading = sensorLoading,
            visible = visible,
            directOnly = baseUrlUnavailableForSensors(),
        )
        monitorSensorSwitch?.isChecked = visible
        updateMonitorSensorReadout()
    }

    private fun setSensorsVisible(visible: Boolean) {
        if (preferences.sensorsVisible != visible) {
            preferences.sensorsVisible = visible
        }
        sensorPanelView?.setVisible(visible)
        monitorSensorSwitch?.isChecked = visible
        renderSensorViews()
        if (visible) loadSensors(force = true)
    }

    private fun updateMonitorSensorReadout() {
        val readout = monitorSensorReadout ?: return
        val snapshot = sensorSnapshot
        val metrics = snapshot?.orderedMetrics().orEmpty()
        val temperatureMetric = metrics.firstOrNull { it.key == "temperature" }
        val humidityMetric = metrics.firstOrNull { it.key == "humidity" }
        val values = snapshot?.latest?.values.orEmpty()
        val temperature = values["temperature"]
        if (!preferences.sensorsVisible || baseUrlUnavailableForSensors() || temperature == null || temperatureMetric == null) {
            readout.visibility = View.GONE
            return
        }
        val humidity = values["humidity"]
        val time = snapshot?.to.orEmpty().takeLast(8).ifBlank { "--:--:--" }
        readout.text = buildString {
            append("temp: ")
            append(String.format(Locale.US, "%.2f", temperature))
            append(' ')
            append(temperatureMetric.unit)
            append("\nhum:  ")
            append(if (humidity != null) String.format(Locale.US, "%.1f", humidity) else "--")
            append(" ")
            append(humidityMetric?.unit ?: "%")
            append("\nsim:  ")
            append(time)
        }
        readout.setTextColor(
            when {
                temperature > 25.0 -> Color.rgb(255, 145, 132)
                temperature < 10.0 -> Color.WHITE
                else -> Color.rgb(193, 225, 157)
            },
        )
        readout.visibility = View.VISIBLE
    }

    private fun showDashboard() {
        showingLogin = false
        screen = Screen.DASHBOARD
        monitorSensorReadout = null
        monitorSensorSwitch = null
        if (sourceMode == SourceMode.PHONE) {
            currentInferenceMode = resolveStoredInference()
        }
        renderedInferenceMode = currentInferenceMode
        stopPolling()
        currentStream?.stop()
        status = null
        logs = emptyList()
        previousAlarmKey = null
        renderedLogsSignature = ""
        renderedLocalAlarmSignature = ""
        renderedCameraRailSignature = ""
        val body = vertical()
        val connection = text("正在连接检测服务", 10f, palette.muted, true).apply { maxLines = 2 }
        val persons = text("0", 28f, palette.text, true)
        val today = text("0", 28f, palette.text, true)
        val total = text("0", 28f, palette.text, true)
        val fps = text("0.0", 28f, palette.text, true)
        val alertState = text("巡检正常", 11f, palette.primary, true)
        val alertTitle = text("暂未发现闯入", 20f, palette.text, true)
        val alertTime = text("系统正在持续检测农棚区域", 12f, palette.muted)
        val logsBox = vertical(0)

        val heroTitle = text(
            latestNews?.title?.takeIf { it.isNotBlank() } ?: "我是可爱小洛洛 🐕。",
            if (compactWidth) 36f else 34f,
            palette.text,
            true,
        )
        val heroSubtitle = text(
            latestNews?.news?.takeIf { it.isNotBlank() } ?: "努力，奋斗，你是最棒的！",
            13f,
            palette.muted,
        )
        val heroCopy = vertical(if (compactWidth) 18 else 34).apply {
            val kicker = text("农家禽监控 · 云端巡检", 10f, palette.primary, true)
            val liveChip = text("●  农棚 · 在线巡看", 9f, palette.primary, true).apply {
                if (!compactWidth) {
                    background = glassSurface(palette, 999)
                    setPadding(dp(10), dp(7), dp(10), dp(7))
                }
            }
            if (compactWidth) {
                addView(
                    horizontal().apply {
                        addView(
                            View(this@MainActivity).apply {
                                setBackgroundColor(palette.accent)
                                alpha = 0.8f
                            },
                            LinearLayout.LayoutParams(dp(30), dp(1)).apply {
                                setMargins(0, 0, dp(9), 0)
                            },
                        )
                        addView(kicker)
                    }.matchWidth(),
                )
                addView(liveChip.wrapContentWidth().margins(top = 8))
            } else {
                addView(
                    horizontal().apply {
                        addView(kicker.weight())
                        addView(liveChip)
                    }.matchWidth(),
                )
            }
            heroTitle.apply {
                setLineSpacing(0f, 1.04f)
                letterSpacing = -0.035f
            }
            addView(heroTitle.matchWidth().margins(top = if (compactWidth) 28 else 22))
            addView(
                heroSubtitle.apply {
                    setLineSpacing(0f, 1.55f)
                }.matchWidth().margins(top = 12),
            )
            val addDevice = button("＋  添加设备", palette).apply {
                minimumHeight = dp(48)
                background = primarySurface(palette, 999)
            }
            val openMonitor = button("打开实时画面  →", palette, false).apply {
                minimumHeight = dp(48)
                background = if (compactWidth) {
                    phoneWebActionSurface(palette)
                } else {
                    glassControlSurface(palette, 999, filled = true)
                }
            }
            if (compactWidth) {
                addView(openMonitor.matchWidth().margins(top = 24))
            } else {
                val actions = horizontal().margins(top = 18)
                actions.addView(addDevice.weight())
                actions.addView(openMonitor.weight().margins(left = 8))
                addView(actions.matchWidth())
            }
            val connectionRow = horizontal(if (compactWidth) 0 else 10).margins(top = 18)
            if (!compactWidth) connectionRow.background = glassControlSurface(palette, 999)
            connectionRow.addView(text("●", 10f, palette.primary, true))
            connectionRow.addView(connection.weight().margins(left = 7))
            addView(
                if (compactWidth) connectionRow.matchWidth() else connectionRow.wrapContentWidth(),
            )
            addDevice.setOnClickListener { showAddCameraDialog() }
            openMonitor.setOnClickListener { showMonitor() }
        }

        val heroVisual = FrameLayout(this).apply {
            addView(
                View(this@MainActivity).apply {
                    background = rounded(Color.TRANSPARENT, 999, palette.glassHighlight)
                },
                FrameLayout.LayoutParams(
                    dp(if (compactWidth) 274 else 330),
                    dp(if (compactWidth) 274 else 330),
                    Gravity.CENTER,
                ),
            )
            addView(
                View(this@MainActivity).apply {
                    background = rounded(Color.TRANSPARENT, 999, palette.line)
                },
                FrameLayout.LayoutParams(
                    dp(if (compactWidth) 242 else 292),
                    dp(if (compactWidth) 242 else 292),
                    Gravity.CENTER,
                ),
            )
            val mascot = illustration(
                R.drawable.farm_guardian_mark,
                ImageView.ScaleType.CENTER_CROP,
            ).apply {
                background = glassSurface(palette, 999)
                clipToOutline = true
            }
            animateMascot(mascot, 4)
            addView(
                mascot,
                FrameLayout.LayoutParams(
                    dp(if (compactWidth) 224 else 276),
                    dp(if (compactWidth) 224 else 276),
                    Gravity.CENTER,
                ).apply { topMargin = dp(-12) },
            )
            addView(
                vertical(0).apply {
                    setPadding(dp(16), 0, 0, 0)
                    addView(text("巴哥守望员", 9f, palette.primary, true))
                    addView(
                        text("每一座农棚，都有人帮你看守。", 14f, palette.text, true)
                            .margins(top = 5),
                    )
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM,
                ).apply {
                    setMargins(dp(18), 0, dp(18), dp(18))
                },
            )
        }
        val hero = vertical().apply {
            addView(heroCopy.matchWidth())
            addView(
                heroVisual,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(if (compactWidth) 326 else 390),
                ),
            )
        }
        body.addView(hero.matchWidth())
        body.addView(hairline(bottomMarginDp = 14))

        val cameraRail = vertical(15).apply {
            background = null
            val heading = horizontal()
            heading.addView(
                vertical().apply {
                    addView(text("巡看中的设备", 9f, palette.primary, true))
                    addView(text("监控设备", 18f, palette.text, true).margins(top = 4))
                }.weight(),
            )
            dashboardCameraCount = text("正在查找设备…", 10f, palette.muted)
            heading.addView(dashboardCameraCount)
            addView(heading.matchWidth())
            val strip = horizontal(10)
            dashboardCameraStrip = strip
            addView(
                HorizontalScrollView(this@MainActivity).apply {
                    isHorizontalScrollBarEnabled = false
                    clipToPadding = false
                    addView(strip)
                }.matchWidth().margins(top = 12),
            )
            val actions = horizontal().margins(top = 10)
            val addSource = text("＋ 接入第一台摄像头", 11f, palette.primary, true)
            val refresh = compactButton("刷新")
            addSource.setOnClickListener { showAddCameraDialog() }
            refresh.setOnClickListener { loadCamerasAndStart() }
            actions.addView(addSource.weight())
            actions.addView(refresh)
            addView(actions.matchWidth())
        }
        body.addView(cameraRail.matchWidth())
        body.addView(hairline(bottomMarginDp = 14))

        val sensorPanel = SensorPanelView(this, palette, compactWidth).apply {
            onVisibilityChanged = ::setSensorsVisible
        }
        sensorPanelView = sensorPanel
        body.addView(sensorPanel.matchWidth())
        body.addView(hairline(bottomMarginDp = 14))
        renderSensorViews()

        val stats = webSection(0)
        stats.addView(text("今日巡检数据", 18f, palette.text, true))
        stats.addView(
            text("统计随检测帧实时更新", 11f, palette.muted).margins(top = 4, bottom = 10),
        )
        stats.addView(
            statGrid(
                Triple("当前检测到", persons, "人"),
                Triple("今日闯入", today, "次"),
                Triple("累计告警", total, "次"),
                Triple("分析帧率", fps, "FPS"),
            ).matchWidth(),
        )
        body.addView(stats.matchWidth().margins(bottom = 12))

        val alertCard = vertical(16).apply {
            background = null
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(
                horizontal().apply {
                    addView(text("最近一次事件", 10f, palette.muted, true).weight())
                    addView(alertState)
                }.matchWidth(),
            )
            addView(alertTitle.margins(top = 18))
            addView(alertTime.margins(top = 7))
        }
        body.addView(alertCard.matchWidth().margins(bottom = 12))

        val logCard = webSection(0)
        val logHead = horizontal()
        logHead.addView(text("告警日志", 18f, palette.text, true).weight())
        val allLogs = compactButton("查看全部")
        allLogs.setOnClickListener { showAllAlarmsDialog() }
        allLogs.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dp(38),
        )
        logHead.addView(allLogs)
        logCard.addView(logHead.matchWidth())
        logCard.addView(
            text("点击记录可查看触发时的现场截图", 11f, palette.muted)
                .margins(top = 4, bottom = 8),
        )
        logCard.addView(hairline())
        logCard.addView(logsBox.matchWidth())
        body.addView(logCard.matchWidth().margins(bottom = 12))

        val alarmCard = webSection(0)
        alarmCard.addView(text("告警提醒", 18f, palette.text, true))
        alarmCard.addView(
            text("提醒设置保存在当前 Android 设备", 11f, palette.muted).margins(top = 4),
        )
        val sound = Switch(this).apply {
            text = "声音报警"
            isChecked = preferences.soundAlerts
            setTextColor(palette.text)
            setOnCheckedChangeListener { _, checked -> preferences.soundAlerts = checked }
        }
        val notify = Switch(this).apply {
            text = "系统通知"
            isChecked = preferences.notifications
            setTextColor(palette.text)
            setOnCheckedChangeListener { _, checked ->
                if (checked) requestNotificationPermission() else preferences.notifications = false
            }
        }
        alarmCard.addView(sound.matchWidth().margins(top = 12))
        alarmCard.addView(notify.matchWidth().margins(top = 6))
        val test = button("测试声音与通知", palette, false).matchWidth().margins(top = 12)
        test.setOnClickListener {
            playAlarmSound()
            if (preferences.notifications) sendAlarmNotification(AlertLog("", "刚刚", "", 0))
            toast("告警提醒已触发")
        }
        alarmCard.addView(test)
        body.addView(alarmCard.matchWidth())

        renderDashboardCameraRail()
        dashboardFields = DashboardFields(
            connection = connection,
            heroTitle = heroTitle,
            heroSubtitle = heroSubtitle,
            persons = persons,
            today = today,
            total = total,
            fps = fps,
            alertState = alertState,
            alertTitle = alertTitle,
            alertTime = alertTime,
            alertCard = alertCard,
            logsBox = logsBox,
        )
        setAppPage(Screen.DASHBOARD, body)
        loadCamerasAndStart()
    }

    private fun showMonitor() {
        showingLogin = false
        screen = Screen.MONITOR
        sensorPanelView = null
        currentStream?.stop()
        currentStream = null
        if (sourceMode == SourceMode.PHONE) {
            currentInferenceMode = resolveStoredInference()
        }
        renderedInferenceMode = currentInferenceMode
        stopPolling()
        status = null
        logs = emptyList()
        previousAlarmKey = null
        renderedLogsSignature = ""
        renderedLocalAlarmSignature = ""
        val body = vertical()
        val connection = text("等待监控信号", 12f, palette.muted, true)
        val heroTitle = text(
            latestNews?.subtitle?.takeIf { it.isNotBlank() } ?: "遇光见影，遇你见爱",
            if (compactWidth) 31f else 31f,
            palette.text,
            true,
        )
        val heroSubtitle = text(
            latestNews?.subnews?.takeIf { it.isNotBlank() } ?: "Times waits no one",
            13f,
            palette.muted,
        )
        val monitorCameraPicker = Spinner(this).apply {
            prompt = "选择当前监控设备"
            minimumHeight = dp(42)
            background = if (compactWidth) phoneWebActionSurface(palette) else glassSurface(palette, 10)
        }
        monitorCameraSpinner = monitorCameraPicker
        val streamMeta = text("正在等待监控画面", 13f, palette.muted)
        val stream = LivePreviewView(this).apply {
            background = rounded(Color.rgb(15, 24, 18), if (compactWidth) 0 else 20)
            clipToOutline = true
        }
        currentStream = stream
        body.addView(
            vertical(2).apply {
                addView(text("—  农家禽监控 · 实时监控", 10f, palette.primary, true))
                addView(heroTitle.margins(top = 10))
                addView(heroSubtitle.margins(top = 7))
                val sourceStatus = horizontal(9).margins(top = 15, bottom = 15)
                if (!compactWidth) sourceStatus.background = glassControlSurface(palette, 999)
                sourceStatus.addView(text("●", 9f, palette.primary, true))
                sourceStatus.addView(connection.weight().margins(left = 6))
                addView(sourceStatus.matchWidth())
                addView(text("当前设备", 10f, palette.muted, true).margins(top = 4))
                addView(monitorCameraPicker.matchWidth().margins(top = 5, bottom = 10))
            }.matchWidth(),
        )
        fillMonitorCameraSpinner()
        val viewerCard = vertical().apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        viewerCard.addView(
            vertical().apply {
                val heading = horizontal().apply {
                    addView(
                        vertical().apply {
                            addView(text("实时监控画面", 20f, palette.text, true))
                            addView(text("拖动、缩放并查看实时检测", 11f, palette.muted).margins(top = 5))
                        }.weight(),
                    )
                    val sensorSwitch = Switch(this@MainActivity).apply {
                        text = if (compactWidth) "传感" else "传感数据"
                        textSize = 11f
                        setTextColor(palette.text)
                        isChecked = preferences.sensorsVisible
                        setOnCheckedChangeListener { _, checked -> setSensorsVisible(checked) }
                    }
                    monitorSensorSwitch = sensorSwitch
                    addView(sensorSwitch)
                }
                addView(heading.matchWidth())
            }.matchWidth().margins(16, 15, 16, 0),
        )
        val desiredPreview = previewLayoutParams()
        val streamFrame = FrameLayout(this).apply {
            background = rounded(Color.rgb(15, 24, 18), if (compactWidth) 0 else 20)
            clipToOutline = true
            addView(
                stream,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            val readout = text(
                "temp: --\nhum:  --\nsim:  --:--:--",
                9f,
                Color.rgb(193, 225, 157),
                true,
                Gravity.END,
            ).apply {
                typeface = android.graphics.Typeface.MONOSPACE
                setLineSpacing(0f, 1.18f)
                visibility = View.GONE
            }
            monitorSensorReadout = readout
            addView(
                readout,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END,
                ).apply { setMargins(0, dp(52), dp(14), 0) },
            )
        }
        viewerCard.addView(
            streamFrame,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                desiredPreview.height,
            ).apply { setMargins(dp(10), dp(12), dp(10), 0) },
        )
        viewerCard.addView(
            streamMeta.matchWidth().margins(16, 10, 16, 0).apply {
                setTextColor(palette.muted)
            },
        )
        val zoomRow = horizontal(12)
        val zoomLabel = text("100%", 12f, palette.muted)
        val seek = SeekBar(this).apply {
            max = 250
            progress = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val value = (progress + 50).coerceAtLeast(50) / 100f
                    zoomLabel.text = "${(value * 100).toInt()}%"
                    stream.setZoom(value)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        zoomRow.addView(text("缩放", 12f, palette.muted))
        zoomRow.addView(seek.weight())
        zoomRow.addView(zoomLabel)
        viewerCard.addView(zoomRow.matchWidth())
        val tools = horizontal(12)
        val rotate = compactButton("旋转")
        val mirror = compactButton("镜像")
        val reset = compactButton("复位")
        val fit = compactButton("填充")
        val full = compactButton("全屏")
        tools.addView(rotate.weight())
        tools.addView(mirror.weight())
        tools.addView(reset.weight())
        tools.addView(fit.weight())
        tools.addView(full.weight())
        viewerCard.addView(tools.matchWidth().margins(bottom = 12))
        rotate.setOnClickListener { stream.rotate() }
        mirror.setOnClickListener { stream.mirror() }
        reset.setOnClickListener {
            stream.resetTransform()
            seek.progress = 100
            zoomLabel.text = "100%"
        }
        fit.setOnClickListener {
            stream.toggleFit()
            fit.text = if (stream.isFill) "完整" else "填充"
        }
        full.setOnClickListener { showFullscreenStream() }
        body.addView(viewerCard.matchWidth().margins(bottom = 12))
        body.addView(streamControlsCard().matchWidth().margins(bottom = 12))

        val persons = text("0 人", 18f, palette.text, true)
        val alertState = text("巡检正常", 18f, palette.primary, true)
        val debounce = text("0 / 3 帧", 18f, palette.text, true)
        val lastCheck = text("--", 18f, palette.text, true)
        val fps = text("0.0 FPS", 18f, palette.text, true)
        val latency = text("-- ms", 18f, palette.text, true)
        val frames = text("0", 18f, palette.text, true)
        val uptime = text("--", 18f, palette.text, true)
        val metrics = webSection(12)
        metrics.addView(text("实时检测数据", 18f, palette.text, true))
        metrics.addView(metric("检测人数", persons))
        metrics.addView(metric("防抖进度", debounce))
        metrics.addView(metric("告警状态", alertState))
        metrics.addView(metric("分析帧率", fps))
        metrics.addView(metric("最近检测", lastCheck))
        metrics.addView(metric("推理延迟", latency))
        metrics.addView(metric("累计分析帧", frames))
        metrics.addView(metric("运行时长", uptime))
        body.addView(metrics.matchWidth().margins(bottom = 12))

        val settingsBox = webSection(12)
        if (currentInferenceMode.isEnabled) {
            settingsBox.addView(
                text(
                    if (sourceMode == SourceMode.PHONE) {
                        "手机 ${currentInferenceMode.name} 推理设置"
                    } else {
                        "当前视频 ${currentInferenceMode.name} 推理设置"
                    },
                    18f,
                    palette.text,
                    true,
                ),
            )
            settingsBox.addView(
                text(
                    if (sourceMode == SourceMode.PHONE) {
                        "当前摄像头帧会送入所选推理节点；截图和告警保存在这台手机。"
                    } else {
                        "当前来源只提供原始帧，推理由 ${currentInferenceMode.name} 节点执行；截图和告警保存在这台手机。"
                    },
                    12f,
                    palette.muted,
                ).margins(top = 4, bottom = 10),
            )
            val confidenceLabel = text(
                String.format(
                    Locale.US,
                    "人员置信度 %.2f",
                    preferences.onDeviceConfidence,
                ),
                12f,
                palette.muted,
            )
            val confidenceBar = SeekBar(this).apply {
                max = 85
                progress =
                    ((preferences.onDeviceConfidence * 100f).toInt() - 10).coerceIn(0, 85)
                setOnSeekBarChangeListener(simpleSeekListener { value ->
                    val confidence = (value + 10) / 100f
                    preferences.onDeviceConfidence = confidence
                    confidenceLabel.text =
                        String.format(Locale.US, "人员置信度 %.2f", confidence)
                    updateIntegratedDeviceSettings()
                })
            }
            val debounceLabel = text(
                "连续 ${preferences.onDeviceDebounceFrames} 帧检出人员后告警",
                12f,
                palette.muted,
            )
            val frameBar = SeekBar(this).apply {
                max = 9
                progress = preferences.onDeviceDebounceFrames - 1
                setOnSeekBarChangeListener(simpleSeekListener { value ->
                    val frames = value + 1
                    preferences.onDeviceDebounceFrames = frames
                    debounceLabel.text = "连续 $frames 帧检出人员后告警"
                    updateIntegratedDeviceSettings()
                })
            }
            settingsBox.addView(confidenceLabel)
            settingsBox.addView(confidenceBar.matchWidth())
            settingsBox.addView(debounceLabel.margins(top = 8))
            settingsBox.addView(frameBar.matchWidth())
        } else {
            settingsBox.addView(text("推理已关闭", 18f, palette.text, true))
            settingsBox.addView(
                text(
                    "视频仍会继续播放，不显示检测框，也不会新增告警。可在上方选择已配置的 CPU、NPU 或 GPU 节点。",
                    13f,
                    palette.muted,
                ).margins(top = 6),
            )
        }
        body.addView(settingsBox.matchWidth().margins(bottom = 12))

        val logsBox = vertical(0)
        val logCard = webSection(12)
        logCard.addView(text("告警日志", 18f, palette.text, true))
        logCard.addView(
            text("截图可追溯 · 最近触发记录", 11f, palette.muted)
                .margins(top = 4, bottom = 8),
        )
        logCard.addView(hairline())
        logCard.addView(logsBox.matchWidth())
        body.addView(logCard.matchWidth())

        monitorFields = MonitorFields(
            connection = connection,
            heroTitle = heroTitle,
            heroSubtitle = heroSubtitle,
            streamMeta = streamMeta,
            persons = persons,
            alertState = alertState,
            debounce = debounce,
            lastCheck = lastCheck,
            fps = fps,
            latency = latency,
            frames = frames,
            uptime = uptime,
            logsBox = logsBox,
            settingsBox = settingsBox,
            debounceInput = null,
            cooldownInput = null,
            confidenceInput = null,
            saveSettings = null,
        )
        setAppPage(Screen.MONITOR, body)
        loadCamerasAndStart()
    }

    private fun showDevices() {
        showingLogin = false
        screen = Screen.DEVICES
        stopPolling()
        currentStream?.stop()
        sensorPanelView = null
        monitorSensorReadout = null
        monitorSensorSwitch = null
        currentStream = null
        val body = vertical()
        val subtitle = text("", 13f, palette.muted)
        val list = vertical(0)
        body.addView(
            webSection(18).apply {
                addView(text("账号与访问", 10f, palette.primary, true))
                addView(text("登录设备", 22f, palette.text, true).margins(top = 7))
                addView(
                    text(
                        "同一账号可在多台手机、平板或电脑上同时查看。撤销后该设备需要重新登录。",
                        13f,
                        palette.muted,
                    ).margins(top = 7),
                )
                addView(subtitle.margins(top = 10))
            }.matchWidth().margins(bottom = 12),
        )
        val refresh = compactButton("刷新设备列表")
        val listSection = webSection(0).apply {
            val listHeading = horizontal().apply {
                addView(
                    vertical().apply {
                        addView(text("登录设备", 18f, palette.text, true))
                        addView(text("可在任意终端同时查看", 11f, palette.muted).margins(top = 4))
                    }.weight(),
                )
                addView(refresh)
            }
            addView(listHeading.matchWidth())
            addView(hairline(topMarginDp = 10, bottomMarginDp = 4))
            addView(list.matchWidth())
        }
        body.addView(listSection.matchWidth())
        val loadSessions = {
            refresh.isEnabled = false
            subtitle.text = "正在加载登录设备…"
            io(
                { api.devices() },
                success = { devices ->
                    refresh.isEnabled = true
                    subtitle.text =
                        if (english) "${devices.size} active sessions" else "共 ${devices.size} 个活跃会话"
                    renderDevices(list, devices)
                },
                error = {
                    refresh.isEnabled = true
                    subtitle.text = it.message ?: "设备列表加载失败"
                },
            )
        }
        refresh.setOnClickListener { loadSessions() }
        body.addView(
            webSection(18).apply {
                addView(text("会话安全", 18f, palette.text, true))
                addView(
                    text(
                        "登录凭证由服务器 HttpOnly Cookie 管理。App 只在私有存储中保存已认证 Cookie 以恢复会话；连续登录失败会触发短时限制。",
                        13f,
                        palette.muted,
                    ).margins(top = 6),
                )
            }.matchWidth().margins(top = 12),
        )
        body.addView(
            webSection(18).apply {
                addView(text("当前账号", 18f, palette.text, true))
                addView(
                    text(
                        preferences.username.ifBlank { preferences.deviceName }.ifBlank { "Android 设备" },
                        14f,
                        palette.primaryDark,
                        true,
                    ).margins(top = 7),
                )
                val logout = compactButton("退出登录").matchWidth().margins(top = 12)
                logout.setOnClickListener { requestLogout() }
                addView(logout)
                val server = compactButton("服务器设置").matchWidth().margins(top = 6)
                server.setOnClickListener { showSetup(returnTo = Screen.DEVICES) }
                addView(server)
                val hugoApi = compactButton("Hugo API 设置").matchWidth().margins(top = 6)
                hugoApi.setOnClickListener { showHugoApiSettings() }
                addView(hugoApi)
                val appearance = compactButton("界面外观").matchWidth().margins(top = 6)
                appearance.setOnClickListener { showAppearanceSettings() }
                addView(appearance)
            }.matchWidth().margins(top = 12),
        )
        setAppPage(Screen.DEVICES, body)
        if (directOnlyMode || preferences.baseUrl.isBlank()) {
            refresh.isEnabled = false
            subtitle.text = "纯局域网模式 · 不使用 Go 服务器"
            list.addView(
                webSection(18).apply {
                    addView(text("当前无需服务器会话", 16f, palette.text, true))
                    addView(
                        text(
                            "可继续使用手机摄像头和本机 YOLO。需要多设备同步时，请在本页“应用与连接”中配置服务器并登录。",
                            13f,
                            palette.muted,
                        ).margins(top = 5),
                    )
                }.matchWidth(),
            )
            return
        }
        loadSessions()
    }

    private fun renderDevices(container: LinearLayout, devices: List<DeviceSession>) {
        container.removeAllViews()
        if (devices.isEmpty()) {
            container.addView(
                webSection(18).apply {
                    addView(text("暂无登录设备", 16f, palette.text, true))
                    addView(text("重新登录后会显示当前设备。", 13f, palette.muted).margins(top = 5))
                }.matchWidth(),
            )
            return
        }
        devices.forEach { device ->
            val card = webSection(16).matchWidth().margins(bottom = 10)
            val head = horizontal()
            head.addView(text(device.name.ifBlank { "Android 设备" }, 16f, palette.text, true).weight())
            if (device.current) {
                head.addView(text("当前设备", 11f, palette.primary, true))
            }
            card.addView(head.matchWidth())
            card.addView(
                text(
                    "最近活跃 ${Formatters.isoTime(device.lastSeenAt)} · ${device.ip.ifBlank { "未知地址" }}",
                    12f,
                    palette.muted,
                ).margins(top = 7),
            )
            card.addView(
                text(
                    "登录 ${Formatters.isoTime(device.createdAt)} · 剩余 ${device.expiresInHours} 小时",
                    12f,
                    palette.muted,
                ).margins(top = 3),
            )
            val revoke = button(if (device.current) "退出当前设备" else "撤销会话", palette, false)
                .matchWidth().margins(top = 10)
            revoke.setOnClickListener {
                confirm(
                    if (device.current) "退出当前登录设备？" else "撤销 ${device.name} 的登录会话？",
                ) {
                    revoke.isEnabled = false
                    io(
                        { api.revokeDevice(device.id) },
                        success = { current ->
                            if (current) showLogin("当前设备已退出登录") else showDevices()
                        },
                        error = {
                            revoke.isEnabled = true
                            toast(it.message ?: "撤销失败")
                        },
                    )
                }
            }
            card.addView(revoke)
            container.addView(card)
        }
    }

    private fun showStyledMessageDialog(
        title: String,
        message: String,
        positiveLabel: String = "关闭",
        negativeLabel: String? = null,
        onPositive: (() -> Unit)? = null,
    ) {
        val dialog = themedDialog()
        val content = vertical(20).apply {
            background = glassDialogSurface(palette, 24)
            addView(text("—  农家禽监控 · FARMHOME", 10f, palette.primary, true))
            addView(text(title, 23f, palette.text, true).margins(top = 10))
            addView(text(message, 14f, palette.muted).margins(top = 12))
            val actions = horizontal().margins(top = 20)
            if (negativeLabel != null) {
                val negative = button(negativeLabel, palette, false)
                negative.setOnClickListener { dialog.dismiss() }
                actions.addView(negative.weight())
            }
            val positive = button(positiveLabel, palette)
            positive.setOnClickListener {
                dialog.dismiss()
                onPositive?.invoke()
            }
            actions.addView(
                if (negativeLabel != null) positive.weight().margins(left = 8) else positive.matchWidth(),
            )
            addView(actions.matchWidth())
        }
        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.window?.setLayout(
            phoneDialogWidthPx(),
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        showThemedDialog(dialog)
    }

    private fun showLanOnlyDevices() {
        val direct = preferences.directCameras()
        val content = if (direct.isEmpty()) {
            "尚未添加同网段摄像头。"
        } else {
            direct.joinToString("\n") { camera ->
                "${camera.name} · ${camera.url} · 同网段直连"
            }
        }
        showStyledMessageDialog(
            title = "纯局域网设备",
            message = "$content\n\n此模式不连接 Go 服务器。",
        )
    }

    private fun showDeviceDialog() {
        if (directOnlyMode || preferences.baseUrl.isBlank()) {
            showLanOnlyDevices()
            return
        }
        io(
            { api.devices() },
            success = { devices ->
                val content = if (devices.isEmpty()) {
                    "暂无登录设备"
                } else {
                    devices.joinToString("\n\n") { device ->
                        buildString {
                            append(device.name.ifBlank { "Android 设备" })
                            if (device.current) append(" · 当前设备")
                            append("\n")
                            append(device.ip.ifBlank { "未知地址" })
                            append(" · 剩余 ")
                            append(device.expiresInHours)
                            append(" 小时")
                        }
                    }
                }
                showStyledMessageDialog("登录设备", content)
            },
            error = {
                showStyledMessageDialog(
                    "登录设备",
                    it.message ?: "设备列表加载失败",
                )
            },
        )
    }

    private fun setAppPage(active: Screen, body: LinearLayout) {
        val root = vertical().apply { background = farmBackground(palette) }
        val header = vertical().apply { background = homeTopbarSurface(palette) }
        val top = horizontal().apply {
            setPadding(dp(10), 0, dp(8), 0)
        }
        top.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.farm_guardian_mark)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "农家禽监控巴哥守望员标志"
                background = glassSurface(palette, 999)
                clipToOutline = true
            },
            LinearLayout.LayoutParams(
                dp(if (compactWidth) 42 else 38),
                dp(if (compactWidth) 42 else 38),
            ).apply {
                setMargins(0, 0, dp(9), 0)
            },
        )
        if (compactWidth) {
            top.addView(View(this).weight())
            top.addView(mobileMenuButton())
        } else {
            top.addView(
                vertical().apply {
                    addView(
                        text("农家禽监控", 16f, palette.text, true).apply {
                            maxLines = 1
                        },
                    )
                    addView(
                        text("FARM INTRUSION GUARD", 8f, palette.muted, true)
                            .margins(top = 3),
                    )
                }.weight(),
            )
            val language = topButton(if (english) "中" else "EN").apply {
                contentDescription = "切换语言"
                minWidth = dp(58)
            }
            val theme = topButton(if (preferences.darkTheme) "☀" else "☾").apply {
                contentDescription = if (preferences.darkTheme) "切换浅色模式" else "切换深色模式"
            }
            val logout = topButton("↪").apply { contentDescription = "退出登录" }
            top.addView(language)
            top.addView(theme)
            top.addView(logout)
            language.setOnClickListener {
                preferences.language = if (english) "zh-CN" else "en"
                window.decorView.post { recreate() }
            }
            theme.setOnClickListener {
                preferences.darkTheme = !preferences.darkTheme
                applyThemeColors()
                window.decorView.post { recreate() }
            }
            logout.setOnClickListener { requestLogout() }
        }
        header.addView(
            top,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(if (compactWidth) 58 else 62),
            ),
        )

        val nav = horizontal().apply {
            setPadding(dp(14), 0, dp(14), 0)
            background = null
        }
        nav.addView(
            navButton("实时总览", active == Screen.DASHBOARD) {
                if (!directOnlyMode || screen != Screen.DASHBOARD) showDashboard()
            }.weight(),
        )
        nav.addView(
            navButton("监控画面", active == Screen.MONITOR) {
                showMonitor()
            }.weight(),
        )
        nav.addView(
            navButton("登录设备", active == Screen.DEVICES) {
                showDevices()
            }.weight(),
        )
        header.addView(
            nav,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(if (compactWidth) 46 else 48),
            ),
        )
        root.addView(
            header,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipToPadding = false
            setPadding(dp(if (compactWidth) 14 else 10), dp(12), dp(14), dp(20))
            addView(body)
        }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        setPage(root)
        startSensorPolling()
    }

    private fun requestLogout() {
        confirm("退出当前账号？") {
            directOnlyMode = false
            preferences.lanOnlyMode = false
            preferences.phoneOnlyMode = false
            if (preferences.baseUrl.isBlank()) {
                api.clearSession()
                showLogin("已退出登录")
            } else {
                io(
                    { api.logout() },
                    success = { showLogin("已退出登录") },
                    error = {
                        api.clearSession()
                        showLogin("已退出登录")
                    },
                )
            }
        }
    }

    private fun setPage(view: View) {
        val screenWidthDp = resources.configuration.screenWidthDp
        val page = if (screenWidthDp > PhoneUiLayout.MAX_PAGE_WIDTH_DP) {
            FrameLayout(this).apply {
                background = farmBackground(palette)
                addView(
                    view,
                    FrameLayout.LayoutParams(
                        dp(phoneUiWidthDp),
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER_HORIZONTAL,
                    ),
                )
            }
        } else {
            view
        }
        page.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        val generation = ++pageGeneration
        window.decorView.postDelayed({
            if (generation != pageGeneration) return@postDelayed
            setContentView(page)
            page.requestLayout()
            window.decorView.postDelayed({
                if (generation != pageGeneration) return@postDelayed
                if (page.width == 0 || page.height == 0) {
                    setContentView(page)
                    page.requestLayout()
                }
            }, 120L)
        }, 32L)
    }

    private fun rerenderCurrent() {
        when (screen) {
            Screen.SETUP -> showSetup(setupReturnScreen)
            Screen.LOGIN -> showLogin()
            Screen.REGISTER -> showRegister()
            Screen.DASHBOARD -> showDashboard()
            Screen.MONITOR -> showMonitor()
            Screen.DEVICES -> showDevices()
        }
    }

    private fun loadCamerasAndStart() {
        if (!inferenceNodesLoaded) {
            loadInferenceNodes {
                inferenceNodesLoaded = true
                loadCamerasAndStart()
            }
            return
        }
        if (sourceMode == SourceMode.PHONE) {
            activeCamera = null
            if (cameras.isEmpty()) {
                val localCidrs = LocalNetwork.ipv4Cidrs()
                cameras = preferences.directCameras()
                    .map { CameraTransportPolicy.markDirect(it, localCidrs) }
            }
            currentInferenceMode = resolveStoredInference()
            if (currentInferenceMode != renderedInferenceMode) {
                renderedInferenceMode = currentInferenceMode
                rerenderCurrent()
                return
            }
            fillCameraSpinner()
            loadLocalAlarms()
            startCurrentPreview()
            return
        }
        val localCidrs = LocalNetwork.ipv4Cidrs()
        val localCameras = preferences.directCameras()
            .filter { CameraTransportPolicy.sameSubnet(it, localCidrs) }
            .map { CameraTransportPolicy.markDirect(it, localCidrs) }
        if (directOnlyMode || preferences.baseUrl.isBlank()) {
            applyLoadedCameraList(localCameras)
            if (localCameras.isEmpty()) {
                updateConnection(false, "未发现同网段 IP 摄像头，可添加设备或配置 Go 服务跨网段")
            }
            return
        }
        io(
            {
                preferences.directCameras()
                    .filterNot { CameraTransportPolicy.sameSubnet(it, localCidrs) }
                    .forEach { camera ->
                        try {
                            api.addCamera(CameraRelayInput.forGo(camera))
                        } catch (error: ApiException) {
                            if (error.statusCode != 409) throw error
                        }
                    }
                api.cameras()
            },
            success = { loaded ->
                val markedRemote = loaded.map { CameraTransportPolicy.markDirect(it, localCidrs) }
                markedRemote.filter {
                    it.direct && !it.isRos && !it.hasCredentials
                }.forEach { camera ->
                    preferences.saveDirectCamera(
                        camera.copy(
                            id = StableId.directCamera(camera.url),
                            direct = true,
                            insecureTls = true,
                        ),
                    )
                }
                val remembered = preferences.directCameras()
                    .filter { CameraTransportPolicy.sameSubnet(it, localCidrs) }
                    .map { CameraTransportPolicy.markDirect(it, localCidrs) }
                applyLoadedCameraList(CameraTransportPolicy.merge(remembered, markedRemote))
            },
            error = {
                if (sourceMode == SourceMode.PHONE) {
                    toast(it.message ?: "服务器设备加载失败，手机本机检测仍可使用")
                } else if (localCameras.isNotEmpty()) {
                    if (activeCamera?.direct != true ||
                        cameras.none { camera -> camera.id == activeCamera?.id }
                    ) {
                        applyLoadedCameraList(localCameras)
                    }
                    toast("Go 服务不可用，已切换到同网段 IP 直连")
                } else {
                    updateConnection(false, it.message ?: "设备加载失败")
                    toast(it.message ?: "设备加载失败")
                }
            },
        )
    }

    private fun scanLanDevices(scanButton: Button) {
        scanButton.isEnabled = false
        scanButton.text = "正在扫描 IP / ROS / 推理节点…"
        io(
            {
                LanCameraScanner.scan(LocalNetwork.ipv4Cidrs())
            },
            success = { result ->
                scanButton.isEnabled = true
                scanButton.text = "扫描同网段 IP / ROS"
                result.cameras.forEach(preferences::saveDirectCamera)
                if (result.inferenceNodes.isNotEmpty()) {
                    applyScannedInferenceNodes(result.inferenceNodes)
                }
                val localCidrs = LocalNetwork.ipv4Cidrs()
                val localCameras = preferences.directCameras()
                    .filter { CameraTransportPolicy.sameSubnet(it, localCidrs) }
                    .map { CameraTransportPolicy.markDirect(it, localCidrs) }
                cameras = localCameras
                directOnlyMode = true
                preferences.lanOnlyMode = true
                preferences.phoneOnlyMode = false
                sourceMode = SourceMode.SERVER
                val remembered = preferences.selectedCameraId
                    .let { id -> localCameras.firstOrNull { it.id == id } }
                val fallback = result.ipCameras.firstOrNull()
                    ?: result.rosCameras.firstOrNull()
                    ?: localCameras.firstOrNull()
                activeCamera = remembered ?: fallback
                preferences.selectedCameraId = activeCamera?.id.orEmpty()
                serverSourceKind = when {
                    activeCamera?.isRos == true -> ServerSourceKind.ROS
                    else -> ServerSourceKind.IP
                }
                currentInferenceMode = activeCamera?.let(::resolveStoredInference)
                    ?: InferenceMode.NONE
                renderedInferenceMode = currentInferenceMode
                rosSubscriptionReadyKey = ""
                rosSubscriptionSyncKey = ""
                rosTopics = emptyList()
                rosDiscoveryDetail = ""
                deviceState = DeviceLiveState()
                status = null
                logs = emptyList()
                previousAlarmKey = null
                renderedLogsSignature = ""
                renderedLocalAlarmSignature = ""
                fillCameraSpinner()
                updateVideoSourceControls()
                updateInferenceControls()
                updateDynamicViews()
                val message =
                    "扫描完成：${result.ipCameras.size} 个 IP 摄像头，" +
                        "${result.rosCameras.size} 个 ROS 视频桥，" +
                        "${result.inferenceNodes.size} 个推理节点"
                toast(message)
                if (activeCamera?.isRos == true) {
                    syncRosTopicSelection(activeCamera!!)
                } else if (activeCamera != null) {
                    startCurrentPreview()
                    startPolling()
                } else {
                    updateConnection(false, "未发现同网段 IP 或 ROS 视频桥")
                }
            },
            error = {
                scanButton.isEnabled = true
                scanButton.text = "扫描同网段 IP / ROS"
                toast(it.message ?: "局域网扫描失败")
            },
        )
    }

    private fun scanInferenceNodes(scanButton: Button) {
        scanButton.isEnabled = false
        scanButton.text = "正在扫描推理节点…"
        io(
            { LanInferenceScanner.scan(LocalNetwork.ipv4Cidrs()) },
            success = { nodes ->
                scanButton.isEnabled = true
                scanButton.text = "扫描同网段 NPU / GPU"
                applyScannedInferenceNodes(nodes)
                currentInferenceMode = resolveStoredInference()
                renderedInferenceMode = currentInferenceMode
                updateInferenceControls()
                updateDynamicViews()
                toast(
                    if (nodes.isEmpty()) {
                        "未发现运行中的 NPU / GPU 推理节点"
                    } else {
                        "发现 ${nodes.joinToString("、") { it.mode.name }} 推理节点"
                    },
                )
            },
            error = {
                scanButton.isEnabled = true
                scanButton.text = "扫描同网段 NPU / GPU"
                toast(it.message ?: "推理节点扫描失败")
            },
        )
    }

    private fun applyScannedInferenceNodes(found: List<InferenceNode>) {
        found.forEach(preferences::saveDirectInferenceNode)
        val foundModes = found.map { it.mode }.toSet()
        val direct = preferences.directInferenceNodes().map { node ->
            if (node.mode in foundModes) {
                found.first { it.mode == node.mode }
            } else {
                node.copy(
                    available = false,
                    detail = "本轮扫描未发现在线节点",
                )
            }
        }
        direct.forEach(preferences::saveDirectInferenceNode)
        val remote = inferenceNodes.values.filter { !it.builtin && !it.direct }
        inferenceNodes = InferenceNodeCatalog.merge(direct, remote)
        inferenceNodesLoaded = true
    }

    private fun applyLoadedCameraList(loaded: List<Camera>) {
        val previousCameraId = activeCamera?.id
        cameras = loaded
        val requested = preferences.selectedCameraId
        if (activeCamera == null) {
            loaded.firstOrNull { it.id == requested }?.let { preferred ->
                serverSourceKind =
                    if (preferred.isRos) ServerSourceKind.ROS else ServerSourceKind.IP
            }
        }
        val candidates = camerasForSourceKind()
        activeCamera = candidates.firstOrNull { it.id == requested }
            ?: candidates.firstOrNull()
        preferences.selectedCameraId = activeCamera?.id.orEmpty()
        if (activeCamera?.id != previousCameraId) {
            currentInferenceMode = activeCamera?.let(::resolveStoredInference)
                ?: InferenceMode.NONE
            deviceState = DeviceLiveState()
        }
        updateInferenceControls()
        updateStreamControlHeader()
        renderDashboardCameraRail()
        if (currentInferenceMode != renderedInferenceMode) {
            renderedInferenceMode = currentInferenceMode
            rerenderCurrent()
            return
        }
        fillCameraSpinner()
        status = null
        logs = emptyList()
        previousAlarmKey = null
        renderedLogsSignature = ""
        renderedLocalAlarmSignature = ""
        rosTopics = emptyList()
        rosDiscoveryDetail = ""
        if (sourceMode == SourceMode.PHONE) {
            updateDeviceDynamicViews()
        }
        if (sourceMode == SourceMode.SERVER && activeCamera == null) {
            updateDynamicViews()
            toast(
                if (serverSourceKind == ServerSourceKind.ROS) {
                    "尚未添加 ROS 视频来源"
                } else {
                    "尚未添加同网段或 Go 服务中的 IP 摄像头"
                },
            )
        } else if (sourceMode == SourceMode.SERVER) {
            val camera = activeCamera
            if (camera?.isRos == true) {
                rosSubscriptionReadyKey = ""
                syncRosTopicSelection(camera)
            } else if (camera != null) {
                startCurrentPreview()
                startPolling()
            }
        }
    }

    private fun loadInferenceNodes(onReady: () -> Unit) {
        io(
            {
                val direct = LanInferenceScanner.probe(preferences.directInferenceNodes())
                direct.forEach(preferences::saveDirectInferenceNode)
                val remote = if (directOnlyMode || preferences.baseUrl.isBlank()) {
                    emptyList()
                } else {
                    runCatching { api.inferenceNodes() }.getOrDefault(emptyList())
                }
                InferenceNodeCatalog.merge(direct, remote)
            },
            success = { loaded ->
                inferenceNodes = loaded
                val preferred = when {
                    sourceMode == SourceMode.PHONE -> preferences.phoneInferenceMode
                    activeCamera != null -> activeCamera?.let {
                        preferences.inferenceOverride(it.id) ?: currentInferenceMode
                    }
                    else -> currentInferenceMode
                }
                currentInferenceMode = InferenceNodeCatalog.resolve(preferred, inferenceNodes)
                updateInferenceControls()
                updateDynamicViews()
                onReady()
            },
            error = {
                inferenceNodes = InferenceNodeCatalog.merge(
                    preferences.directInferenceNodes().map {
                        it.copy(available = false, detail = "节点探测失败")
                    },
                    emptyList(),
                )
                currentInferenceMode = InferenceNodeCatalog.resolve(
                    currentInferenceMode,
                    inferenceNodes,
                )
                updateInferenceControls()
                onReady()
            },
        )
    }

    private fun resolveStoredInference(
        camera: Camera? = activeCamera,
    ): InferenceMode {
        val preferred = if (sourceMode == SourceMode.PHONE) {
            preferences.phoneInferenceMode
        } else {
            camera?.let { preferences.inferenceOverride(it.id) }
        }
        return InferenceNodeCatalog.resolve(preferred, inferenceNodes)
    }

    private fun startCurrentPreview() {
        val view = currentStream ?: return
        if (sourceMode == SourceMode.PHONE) {
            stopPolling()
            if (checkSelfPermission(Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                deviceState = DeviceLiveState(
                    requiredFrames = preferences.onDeviceDebounceFrames,
                    status = if (currentInferenceMode == InferenceMode.CPU) {
                        "正在准备手机 CPU YOLO…"
                    } else {
                        "正在准备手机摄像头…"
                    },
                )
                view.startDeviceCamera(
                    confidenceThreshold = preferences.onDeviceConfidence,
                    requiredFrames = preferences.onDeviceDebounceFrames,
                    cooldownMillis = preferences.onDeviceCooldownSeconds * 1_000L,
                    inferenceMode = currentInferenceMode,
                    lens = preferences.phoneCameraLens,
                    remoteDetector = remoteDetectorFor(currentInferenceMode),
                    onUpdate = ::onDeviceDetectionUpdate,
                    onStatus = ::onDeviceStatus,
                )
            } else {
                deviceState = deviceState.copy(
                    online = false,
                    status = "需要摄像头权限才能显示手机本机画面",
                )
                updateDynamicViews()
                if (!cameraPermissionRequested) {
                    cameraPermissionRequested = true
                    requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_REQUEST)
                }
            }
            return
        }
        val camera = activeCamera
        if (camera?.isRos == true &&
            rosSubscriptionReadyKey != RosSubscriptionPolicy.key(camera)
        ) {
            view.stop()
            updateConnection(false, "正在同步当前 ROS 视频来源")
            return
        }
        view.startStream(
            url = camera?.let { cameraStreamUrl(it) }.orEmpty(),
            inferenceMode = currentInferenceMode,
            sourceName = activeCamera?.name?.ifBlank { remoteSourceLabel() } ?: remoteSourceLabel(),
            directCamera = camera?.takeIf { it.direct },
            confidenceThreshold = preferences.onDeviceConfidence,
            requiredFrames = preferences.onDeviceDebounceFrames,
            cooldownMillis = preferences.onDeviceCooldownSeconds * 1_000L,
            remoteDetector = remoteDetectorFor(currentInferenceMode),
            onUpdate = ::onDeviceDetectionUpdate,
            onStatus = ::onDeviceStatus,
        )
    }

    private fun cameraStreamUrl(camera: Camera): String =
        if (camera.direct) {
            CameraDirectUrls.streamUrl(camera)
        } else {
            api.cameraRawStreamUrl(camera.id)
        }

    private fun remoteDetectorFor(
        mode: InferenceMode,
    ): ((ByteArray, Float) -> DetectionInference)? {
        if (!mode.isRemote) return null
        val node = inferenceNodes[mode]
            ?: throw IllegalStateException("${mode.name} 推理节点尚未配置")
        return if (node.direct) {
            { jpeg, confidence -> DirectInferenceClient.detectFrame(node, jpeg, confidence) }
        } else {
            { jpeg, confidence -> api.detectFrame(mode, jpeg, confidence) }
        }
    }

    private fun activateDeviceSource() {
        currentStream?.stop()
        stopPolling()
        sourceMode = SourceMode.PHONE
        directOnlyMode = true
        preferences.phoneOnlyMode = true
        preferences.lanOnlyMode = false
        activeCamera = null
        currentInferenceMode = resolveStoredInference()
        renderedInferenceMode = currentInferenceMode
        deviceState = DeviceLiveState(status = "正在启动手机摄像头…")
        status = null
        logs = emptyList()
        renderedLogsSignature = ""
        renderedLocalAlarmSignature = ""
        loadLocalAlarms()
        fillCameraSpinner()
        updateVideoSourceControls()
        updateInferenceControls()
        updateDynamicViews()
        startCurrentPreview()
    }

    private fun activateServerSource() {
        activateRemoteSource(ServerSourceKind.IP)
    }

    private fun activateRosSource() {
        activateRemoteSource(ServerSourceKind.ROS)
    }

    private fun activateRemoteSource(kind: ServerSourceKind) {
        if (preferences.baseUrl.isBlank() && kind == ServerSourceKind.ROS) {
            if (camerasForSourceKind(ServerSourceKind.ROS).isEmpty()) {
                showAddCameraDialog(initialMethod = "ros")
                return
            }
        }
        if (kind == ServerSourceKind.IP && preferences.baseUrl.isBlank()) {
            directOnlyMode = true
            preferences.lanOnlyMode = true
            preferences.phoneOnlyMode = false
        }
        serverSourceKind = kind
        sourceMode = SourceMode.SERVER
        currentStream?.stop()
        stopPolling()
        val candidates = camerasForSourceKind(kind)
        activeCamera = candidates.firstOrNull { it.id == preferences.selectedCameraId }
            ?: candidates.firstOrNull()
            ?: activeCamera?.takeIf { it.isRos == (kind == ServerSourceKind.ROS) }
        preferences.selectedCameraId = activeCamera?.id.orEmpty()
        if (activeCamera?.direct == true) {
            directOnlyMode = true
            preferences.phoneOnlyMode = false
            preferences.lanOnlyMode = true
        }
        deviceState = DeviceLiveState()
        currentInferenceMode = activeCamera?.let(::resolveStoredInference)
            ?: InferenceMode.NONE
        renderedInferenceMode = currentInferenceMode
        rosSubscriptionReadyKey = ""
        rosTopics = emptyList()
        rosDiscoveryDetail = ""
        fillCameraSpinner()
        updateVideoSourceControls()
        updateInferenceControls()
        updateDynamicViews()
        if (activeCamera == null) {
            showAddCameraDialog(initialMethod = if (kind == ServerSourceKind.ROS) "ros" else "mjpeg")
        } else if (activeCamera?.isRos == true) {
            syncRosTopicSelection(activeCamera!!)
        } else {
            startCurrentPreview()
            startPolling()
        }
    }

    private fun camerasForSourceKind(kind: ServerSourceKind = serverSourceKind): List<Camera> =
        cameras.filter { if (kind == ServerSourceKind.ROS) it.isRos else !it.isRos }

    private fun updateIntegratedDeviceSettings() {
        currentStream?.updateDeviceSettings(
            confidenceThreshold = preferences.onDeviceConfidence,
            requiredFrames = preferences.onDeviceDebounceFrames,
            cooldownMillis = preferences.onDeviceCooldownSeconds * 1_000L,
        )
    }

    private fun setInferenceMode(mode: InferenceMode) {
        if (!isInferenceModeAvailable(mode)) {
            toast(
                when (mode) {
                    InferenceMode.NPU, InferenceMode.GPU -> "当前视频流没有检测到 ${mode.name} 推理能力"
                    else -> "当前推理模式不可用"
                },
            )
            return
        }
        currentInferenceMode = mode
        if (sourceMode == SourceMode.PHONE) {
            preferences.setInferenceOverride("", mode)
        } else {
            activeCamera?.let { preferences.setInferenceOverride(it.id, mode) }
        }
        val updatedInPlace = currentStream?.updateInferenceMode(
            inferenceMode = mode,
            confidenceThreshold = preferences.onDeviceConfidence,
            requiredFrames = preferences.onDeviceDebounceFrames,
            cooldownMillis = preferences.onDeviceCooldownSeconds * 1_000L,
            remoteDetector = remoteDetectorFor(mode),
            onUpdate = ::onDeviceDetectionUpdate,
            onStatus = ::onDeviceStatus,
        ) == true
        renderedInferenceMode = mode
        deviceState = deviceState.copy(
            status = if (mode.isEnabled) {
                "视频保持在线 · 正在启动 ${mode.name} YOLO…"
            } else {
                "视频保持在线 · 推理已关闭"
            },
        )
        updateInferenceControls()
        updateDynamicViews()
        if (updatedInPlace) {
            if (sourceMode == SourceMode.SERVER) startPolling()
            return
        }
        // Fallback for a preview that has no active frame consumer yet.
        currentStream?.stop()
        stopPolling()
        startCurrentPreview()
        startPolling()
    }

    private fun isInferenceModeAvailable(mode: InferenceMode): Boolean = when (mode) {
        InferenceMode.NONE, InferenceMode.CPU -> true
        InferenceMode.NPU, InferenceMode.GPU -> inferenceNodes[mode]?.available == true
    }

    private fun streamControlsCard(): LinearLayout {
        val container = vertical()
        val header = screenSection(14).apply {
            isClickable = true
            isFocusable = true
        }
        val titleRow = horizontal()
        titleRow.addView(text("视频与推理设置", 17f, palette.text, true).weight())
        val summary = text(streamControlSummaryText(), 11f, palette.primary, true)
        streamControlSummary = summary
        titleRow.addView(summary)
        header.addView(titleRow.matchWidth())

        val actionRow = horizontal()
        actionRow.addView(
            text("推理引擎 · 视频来源 · 画面设置", 12f, palette.muted).weight(),
        )
        val toggle = text("", 12f, palette.primary, true)
        streamControlToggle = toggle
        actionRow.addView(toggle)
        header.addView(actionRow.matchWidth().margins(top = 6))

        val content = vertical()
        content.addView(inferenceCard().matchWidth().margins(top = 10))
        content.addView(hairline(topMarginDp = 12, bottomMarginDp = 10))
        content.addView(videoSourceCard().matchWidth())
        streamControlBody = content

        container.addView(header.matchWidth())
        container.addView(hairline(topMarginDp = 8))
        container.addView(content.matchWidth())
        header.setOnClickListener {
            streamControlsExpanded = !streamControlsExpanded
            applyStreamControlExpansion()
        }
        applyStreamControlExpansion()
        return container
    }

    private fun streamControlSummaryText(): String {
        val source = when {
            sourceMode == SourceMode.PHONE -> "手机"
            serverSourceKind == ServerSourceKind.ROS -> "ROS"
            else -> "IP"
        }
        return "$source · ${inferenceModeLabel(currentInferenceMode)}"
    }

    private fun applyStreamControlExpansion() {
        streamControlBody?.visibility =
            if (streamControlsExpanded) View.VISIBLE else View.GONE
        streamControlToggle?.text =
            if (streamControlsExpanded) "收起 ▲" else "展开 ▼"
        streamControlToggle?.contentDescription =
            if (streamControlsExpanded) "收起视频与推理设置" else "展开视频与推理设置"
        updateStreamControlHeader()
    }

    private fun updateStreamControlHeader() {
        streamControlSummary?.text = streamControlSummaryText()
    }

    private fun inferenceModeLabel(mode: InferenceMode): String = when (mode) {
        InferenceMode.NONE -> "不推理"
        InferenceMode.CPU -> "CPU"
        InferenceMode.NPU -> "NPU"
        InferenceMode.GPU -> "GPU"
    }

    private fun inferenceCard(): LinearLayout {
        val card = screenSection(16)
        card.addView(text("推理引擎", 18f, palette.text, true))
        card.addView(
            text(
                "CPU 在手机内执行；NPU/GPU 是可扫描的独立推理节点。视频只提供原始 JPEG，每路来源可单独选择在线节点。",
                12f,
                palette.muted,
            ).margins(top = 4, bottom = 10),
        )
        val row = horizontal()
        val buttons = InferenceMode.entries.associateWith { mode ->
            sourceButton(inferenceModeLabel(mode), currentInferenceMode == mode) {
                setInferenceMode(mode)
            }.margins(left = if (mode == InferenceMode.NONE) 0 else 5)
        }
        buttons.values.forEachIndexed { index, button ->
            if (index == 0) {
                row.addView(button.weight())
            } else {
                row.addView(button.weight())
            }
        }
        card.addView(row.matchWidth())
        val scan = compactButton("扫描同网段 NPU / GPU")
            .matchWidth()
            .margins(top = 8)
        scan.setOnClickListener { scanInferenceNodes(scan) }
        card.addView(scan)
        val configure = compactButton("配置 NPU / GPU 推理节点")
            .matchWidth()
            .margins(top = 6)
        configure.setOnClickListener { showInferenceNodeDialog() }
        card.addView(configure)
        val summary = text("", 12f, palette.muted).margins(top = 9)
        card.addView(summary.matchWidth())
        inferenceControl = InferenceControl(buttons, summary)
        updateInferenceControls()
        return card
    }

    private fun updateInferenceControls() {
        val control = inferenceControl ?: return
        control.buttons.forEach { (mode, button) ->
            val available = isInferenceModeAvailable(mode)
            val selected = currentInferenceMode == mode
            button.isEnabled = available
            button.alpha = if (available) 1f else 0.38f
            button.setTextColor(
                when {
                    !available -> palette.muted
                    compactWidth && selected -> palette.primaryDark
                    selected -> palette.buttonInk
                    else -> palette.text
                },
            )
            button.background = if (compactWidth) {
                phoneWebActionSurface(palette)
            } else {
                selectableSurface(palette, selected, 12)
            }
        }
        val availability = InferenceNodeCatalog.availabilitySummary(inferenceNodes)
        val selectedSummary = when (currentInferenceMode) {
            InferenceMode.NONE -> "只播放视频，不显示本机检测框，也不产生新的检测告警。"
            InferenceMode.CPU -> "使用手机 CPU 运行 YOLO；横竖屏切换后，检测框会随新画面重新对齐。"
            InferenceMode.NPU -> "当前来源的 JPEG 帧会发送到 NPU 推理节点。"
            InferenceMode.GPU -> "当前来源的 JPEG 帧会发送到 GPU 推理节点。"
        }
        control.summary.text = "$availability\n$selectedSummary"
        updateStreamControlHeader()
    }

    private fun onDeviceStatus(message: String, isError: Boolean) {
        deviceState = deviceState.copy(
            online = !isError,
            status = message,
        )
        updateDynamicViews()
    }

    private fun onDeviceDetectionUpdate(update: DeviceDetectionUpdate) {
        val inference = update.inference
        val sourceLabel = when {
            sourceMode == SourceMode.PHONE ->
                "手机 · ${currentInferenceMode.name} YOLO"
            activeCamera != null ->
                "${activeCamera?.name} · ${currentInferenceMode.name} YOLO"
            else -> "${remoteSourceLabel()} · ${currentInferenceMode.name} YOLO"
        }
        deviceState = deviceState.copy(
            persons = inference.persons,
            poultry = inference.poultry,
            consecutiveFrames = update.consecutiveFrames,
            requiredFrames = update.requiredFrames,
            fps = update.fps,
            latencyMs = inference.inferenceMs + inference.postprocessMs,
            framesAnalyzed = update.framesAnalyzed,
            startedAtElapsed = update.startedAtElapsed,
            online = true,
            status = "${sourceLabel}在线",
        )
        update.snapshot?.let { file ->
            val alarm = localAlarm(file)
            localAlarms = listOf(alarm) + localAlarms.filter { it.file != file }
            renderedLocalAlarmSignature = ""
            playAlarmSound()
            if (preferences.notifications) sendLocalAlarmNotification(alarm)
        }
        updateDynamicViews()
    }

    private fun fillCameraSpinner() {
        val spinner = cameraSpinner ?: return
        val candidates = camerasForSourceKind()
        val labels = if (candidates.isEmpty()) {
            listOf(
                if (serverSourceKind == ServerSourceKind.ROS) {
                    if (english) "No ROS video sources" else "暂无已添加的 ROS 视频来源"
                } else {
                    if (english) "No IP cameras" else "暂无已添加的 IP 摄像头"
                },
            )
        } else {
            candidates.map {
                when {
                    it.isRos -> "${it.name} · ${it.rosTopic.ifBlank { "/image_raw" }}"
                    it.direct -> "${it.name} · 同网段直连"
                    else -> it.name
                }
            }
        }
        spinner.prompt =
            if (serverSourceKind == ServerSourceKind.ROS) "选择 ROS 视频来源" else "选择 IP 摄像头"
        spinner.adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            labels,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(palette.text)
                    textSize = 13f
                    minHeight = dp(42)
                    gravity = Gravity.CENTER_VERTICAL
                }

            override fun getDropDownView(
                position: Int,
                convertView: View?,
                parent: ViewGroup,
            ): View = (super.getDropDownView(position, convertView, parent) as TextView).apply {
                setTextColor(palette.text)
                setBackgroundColor(palette.card)
                minHeight = dp(44)
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        spinner.setPadding(dp(10), 0, dp(10), 0)
        spinner.background = if (compactWidth) {
            phoneWebActionSurface(palette)
        } else {
            glassSurface(palette, 10, soft = true)
        }
        val selected = candidates.indexOfFirst { it.id == activeCamera?.id }
        spinner.setSelection(selected.coerceAtLeast(0), false)
        spinner.isEnabled = candidates.isNotEmpty() && sourceMode == SourceMode.SERVER
        spinner.alpha = if (spinner.isEnabled) 1f else 0.56f
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                val next = candidates.getOrNull(position) ?: return
                if (!VideoSourceSelectionPolicy.shouldHandleCameraSpinner(
                        serverSourceActive = sourceMode == SourceMode.SERVER,
                        selectedCameraAlreadyActive = next.id == activeCamera?.id,
                    )
                ) {
                    return
                }
                selectCamera(next)
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        updateVideoSourceControls()
        if (activeCamera?.isRos == true) loadRosTopics(activeCamera!!)
        fillMonitorCameraSpinner()
    }

    private fun fillMonitorCameraSpinner() {
        val spinner = monitorCameraSpinner ?: return
        val candidates = cameras
        monitorCameraEntries = candidates
        val labels = buildList {
            add("手机摄像头 · ${preferences.phoneCameraLens.label}")
            candidates.forEach { camera ->
                add(
                    when {
                        camera.isRos -> "${camera.name} · ROS ${camera.rosTopic.ifBlank { "/image_raw" }}"
                        camera.direct -> "${camera.name} · 同网段直连"
                        else -> camera.name
                    },
                )
            }
        }
        spinner.adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            labels,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(palette.text)
                    textSize = 13f
                    minHeight = dp(42)
                    gravity = Gravity.CENTER_VERTICAL
                }

            override fun getDropDownView(
                position: Int,
                convertView: View?,
                parent: ViewGroup,
            ): View = (super.getDropDownView(position, convertView, parent) as TextView).apply {
                setTextColor(palette.text)
                setBackgroundColor(palette.card)
                minHeight = dp(44)
            }
        }
        val selected = if (sourceMode == SourceMode.PHONE) {
            0
        } else {
            candidates.indexOfFirst { it.id == activeCamera?.id }.takeIf { it >= 0 }?.plus(1) ?: 0
        }
        spinner.setSelection(selected, false)
        spinner.setPadding(dp(10), 0, dp(10), 0)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                if (position == 0) {
                    if (sourceMode != SourceMode.PHONE) activateDeviceSource()
                } else {
                    val camera = monitorCameraEntries.getOrNull(position - 1) ?: return
                    if (sourceMode != SourceMode.SERVER || activeCamera?.id != camera.id) {
                        selectCamera(camera)
                    }
                }
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
    }

    private fun selectCamera(next: Camera) {
        if (sourceMode == SourceMode.SERVER && activeCamera?.id == next.id) return
        currentStream?.stop()
        stopPolling()
        sourceMode = SourceMode.SERVER
        serverSourceKind = if (next.isRos) ServerSourceKind.ROS else ServerSourceKind.IP
        activeCamera = next
        preferences.selectedCameraId = next.id
        preferences.phoneOnlyMode = false
        currentInferenceMode = resolveStoredInference(next)
        renderedInferenceMode = currentInferenceMode
        rosSubscriptionReadyKey = ""
        rosTopics = emptyList()
        rosDiscoveryDetail = ""
        deviceState = DeviceLiveState()
        status = null
        logs = emptyList()
        previousAlarmKey = null
        renderedLogsSignature = ""
        renderedLocalAlarmSignature = ""
        fillCameraSpinner()
        updateVideoSourceControls()
        updateInferenceControls()
        updateDynamicViews()
        renderDashboardCameraRail()
        if (next.isRos) {
            syncRosTopicSelection(next)
        } else {
            startCurrentPreview()
            startPolling()
        }
    }

    private fun renderDashboardCameraRail() {
        val strip = dashboardCameraStrip ?: return
        val signature = buildString {
            append(sourceMode)
            append('|')
            append(activeCamera?.id)
            append('|')
            append(serverSourceKind)
            cameras.forEach {
                append('|')
                append(it.id)
                append(':')
                append(it.name)
                append(':')
                append(it.isRos)
            }
        }
        if (signature == renderedCameraRailSignature) return
        renderedCameraRailSignature = signature
        strip.removeAllViews()

        fun addCard(
            title: String,
            detail: String,
            active: Boolean,
            action: () -> Unit,
        ) {
            strip.addView(
                vertical(13).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(210), dp(96))
                    background = if (compactWidth) {
                        phoneWebRailSurface(palette, active)
                    } else if (active) {
                        rounded(
                            if (preferences.darkTheme) {
                                Color.argb(42, 129, 145, 87)
                            } else {
                                Color.argb(52, 218, 231, 195)
                            },
                            0,
                        )
                    } else {
                        null
                    }
                    addView(text(title, 13f, palette.text, true).apply { maxLines = 1 })
                    addView(
                        text(detail, 10f, palette.muted).margins(top = 7).apply {
                            maxLines = 2
                        }.weight(),
                    )
                    addView(
                        text(if (active) "当前画面" else "切换查看  →", 10f, palette.primary, true),
                    )
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { action() }
                },
            )
        }

        addCard(
            "手机摄像头",
            "${preferences.phoneCameraLens.label}镜头 · Camera2",
            sourceMode == SourceMode.PHONE,
        ) {
            activateDeviceSource()
            showMonitor()
        }
        cameras.forEach { camera ->
            val detail = when {
                camera.isRos -> "ROS · ${camera.rosTopic.ifBlank { "/image_raw" }}"
                camera.direct -> "IP · 同网段直连"
                else -> "IP · Go 跨网段中转"
            }
            addCard(
                camera.name.ifBlank { if (camera.isRos) "ROS 视频" else "IP 摄像头" },
                detail,
                sourceMode == SourceMode.SERVER && activeCamera?.id == camera.id,
            ) {
                selectCamera(camera)
                showMonitor()
            }
        }
        if (cameras.isEmpty()) {
            addCard("＋ 添加视频来源", "IP 摄像头、ROS 视频或手机摄像头", false) {
                showAddCameraDialog()
            }
        }
        dashboardCameraCount?.text =
            "共 ${cameras.size + 1} 个来源 · ${if (sourceMode == SourceMode.PHONE) "手机在线" else "视频在线"}"
    }

    private fun loadRosTopics(camera: Camera, force: Boolean = false) {
        if (!camera.isRos || (!camera.direct && preferences.baseUrl.isBlank())) return
        if (loadingRosTopics && !force) return
        loadingRosTopics = true
        rosTopicNote?.text = "正在发现 ROS 图像节点…"
        io(
            {
                if (camera.direct) {
                    DirectCameraClient.rosTopics(camera)
                } else {
                    api.cameraRosTopics(camera.id)
                }
            },
            success = { discovery ->
                loadingRosTopics = false
                if (camera.id != activeCamera?.id || !camera.isRos) return@io
                rosTopics = discovery.topics
                rosDiscoveryDetail = discovery.detail
                updateRosTopicChoices()
            },
            error = {
                loadingRosTopics = false
                if (camera.id != activeCamera?.id) return@io
                rosDiscoveryDetail = it.message ?: "ROS 节点发现失败"
                rosTopicNote?.text = rosDiscoveryDetail
                updateRosTopicChoices()
            },
        )
    }

    private fun updateRosTopicChoices() {
        val spinner = rosTopicSpinner ?: return
        val camera = activeCamera?.takeIf { it.isRos } ?: return
        val currentTopic = camera.rosTopic.ifBlank { "/image_raw" }
        val choices = rosTopics.ifEmpty {
            listOf(
                RosTopic(
                    name = currentTopic,
                    type = "sensor_msgs/msg/Image",
                    available = true,
                ),
            )
        }
        updatingRosTopicSelection = true
        spinner.adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            choices.map { topic ->
                val suffix = when {
                    topic.ambiguous -> " · 多发布者，禁止选择"
                    !topic.available -> " · 无发布者"
                    else -> ""
                }
                "${topic.name}$suffix"
            },
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(palette.text)
                    textSize = 12f
                    minHeight = dp(42)
                    gravity = Gravity.CENTER_VERTICAL
                }

            override fun getDropDownView(
                position: Int,
                convertView: View?,
                parent: ViewGroup,
            ): View = (super.getDropDownView(position, convertView, parent) as TextView).apply {
                setTextColor(palette.text)
                setBackgroundColor(palette.card)
                minHeight = dp(44)
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        val selected = choices.indexOfFirst { it.name == currentTopic }
        spinner.setSelection(selected.coerceAtLeast(0), false)
        spinner.isEnabled = choices.isNotEmpty()
        spinner.alpha = if (spinner.isEnabled) 1f else 0.56f
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                if (updatingRosTopicSelection) return
                val next = choices.getOrNull(position) ?: return
                if (next.name == activeCamera?.rosTopic) return
                if (!next.available || next.ambiguous) {
                    toast(
                        if (next.ambiguous) {
                            "该 ROS 话题有多个图像发布者，会交错显示不同摄像头；请改用独立话题"
                        } else {
                            "该 ROS 话题当前没有图像发布者"
                        },
                    )
                    updateRosTopicChoices()
                    return
                }
                switchRosTopic(next.name)
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        updatingRosTopicSelection = false
        val publisherCount = rosTopics.count { it.available }
        rosTopicNote?.text = buildString {
            append(rosDiscoveryDetail.ifBlank { "已读取 ROS 话题" })
            if (rosTopics.isNotEmpty()) {
                append(" · ")
                append("$publisherCount/${rosTopics.size} 个话题有发布者")
            }
            append(" · 当前 ")
            append(currentTopic)
        }
    }

    private fun switchRosTopic(topic: String) {
        val camera = activeCamera?.takeIf { it.isRos } ?: return
        currentStream?.stop()
        stopPolling()
        rosSubscriptionReadyKey = ""
        rosTopicSpinner?.isEnabled = false
        rosTopicNote?.text = "正在切换到 $topic…"
        io(
            {
                val updated = if (camera.direct) {
                    DirectCameraClient.switchRosTopic(camera, topic)
                } else {
                    api.updateCameraRosTopic(camera.id, topic)
                }
                awaitRosTopicSubscription(camera, topic)
                updated
            },
            success = { updated ->
                if (camera.id != activeCamera?.id) return@io
                updateActiveRosTopic(updated.rosTopic.ifBlank { topic })
                val active = activeCamera ?: return@io
                rosSubscriptionReadyKey = RosSubscriptionPolicy.key(active)
                cameras = cameras.map { if (it.id == updated.id) updated else it }
                status = null
                logs = emptyList()
                previousAlarmKey = null
                renderedLogsSignature = ""
                deviceState = DeviceLiveState(status = "正在切换 ROS 话题…")
                startCurrentPreview()
                startPolling()
                rosTopicSpinner?.isEnabled = true
                rosTopicNote?.text = "已切换至 $topic，等待 ROS 图像帧"
                toast("ROS 话题已切换")
            },
            error = {
                rosTopicSpinner?.isEnabled = true
                rosTopicNote?.text = it.message ?: "ROS 话题切换失败"
                updateRosTopicChoices()
            },
        )
    }

    private fun syncRosTopicSelection(camera: Camera, force: Boolean = false) {
        if (!camera.isRos || (!camera.direct && preferences.baseUrl.isBlank())) return
        val topic = camera.rosTopic.ifBlank { "/image_raw" }
        val key = RosSubscriptionPolicy.key(camera)
        if (!force && rosSubscriptionReadyKey == key) {
            startCurrentPreview()
            startPolling()
            return
        }
        if (rosSubscriptionSyncKey == key) return
        rosSubscriptionSyncKey = key
        rosSubscriptionReadyKey = ""
        currentStream?.stop()
        updateConnection(false, "正在切换 ROS 订阅至 $topic")
        io(
            {
                val updated = if (camera.direct) {
                    DirectCameraClient.switchRosTopic(camera, topic)
                } else {
                    api.updateCameraRosTopic(camera.id, topic)
                }
                awaitRosTopicSubscription(camera, topic)
                updated
            },
            success = { updated ->
                if (rosSubscriptionSyncKey == key) rosSubscriptionSyncKey = ""
                if (camera.id != activeCamera?.id) return@io
                updateActiveRosTopic(updated.rosTopic.ifBlank { topic })
                val active = activeCamera ?: return@io
                rosSubscriptionReadyKey = RosSubscriptionPolicy.key(active)
                deviceState = DeviceLiveState(status = "ROS 订阅已就绪 · $topic")
                rosTopicNote?.text = "已同步 ROS 订阅 · $topic"
                startCurrentPreview()
                startPolling()
                loadRosTopics(updated, force = true)
            },
            error = {
                if (rosSubscriptionSyncKey == key) rosSubscriptionSyncKey = ""
                if (camera.id != activeCamera?.id) return@io
                rosSubscriptionReadyKey = ""
                currentStream?.stop()
                stopPolling()
                rosDiscoveryDetail = it.message ?: "ROS 图像话题同步失败"
                rosTopicNote?.text = rosDiscoveryDetail
                deviceState = DeviceLiveState(
                    online = false,
                    status = rosDiscoveryDetail,
                )
                updateDynamicViews()
            },
        )
    }

    /**
     * rosYolo acknowledges a topic switch before its ROS callback thread has
     * actually replaced the subscription. Waiting for the reported current
     * topic prevents the previous camera from staying visible on screen.
     */
    private fun awaitRosTopicSubscription(camera: Camera, topic: String) {
        var detail = "ROS 订阅尚未切换"
        repeat(30) {
            val discovery = if (camera.direct) {
                DirectCameraClient.rosTopics(camera)
            } else {
                api.cameraRosTopics(camera.id)
            }
            detail = discovery.detail.ifBlank { detail }
            if (discovery.source == "ros" && discovery.currentTopic == topic) return
            Thread.sleep(200L)
        }
        throw IllegalStateException("等待 ROS 订阅 $topic 超时：$detail")
    }

    private fun updateActiveRosTopic(topic: String) {
        val camera = activeCamera ?: return
        if (camera.rosTopic == topic) return
        val updated = camera.copy(rosTopic = topic)
        activeCamera = updated
        cameras = cameras.map { if (it.id == updated.id) updated else it }
        if (updated.direct) preferences.saveDirectCamera(updated)
        cameraSourceNote?.text = sourceSummary()
    }

    private fun startPolling() {
        if (sourceMode != SourceMode.SERVER) return
        if (currentInferenceMode.isEnabled) return
        val camera = activeCamera ?: return
        if (camera.isRos &&
            rosSubscriptionReadyKey != RosSubscriptionPolicy.key(camera)
        ) {
            return
        }
        stopPolling()
        polling = true
        if (camera.direct) {
            val directTick = object : Runnable {
                override fun run() {
                    if (!polling || activeCamera?.id != camera.id) return
                    refreshDirectStatus(camera)
                    mainHandler.postDelayed(this, 5_000)
                }
            }
            mainHandler.post(directTick)
            refreshDirectStatus(camera)
            return
        }
        val tick = object : Runnable {
            override fun run() {
                if (!polling) return
                refreshStatus()
                mainHandler.postDelayed(this, 1_000)
            }
        }
        mainHandler.post(tick)
        refreshStatus()
    }

    private fun refreshDirectStatus(camera: Camera) {
        if (refreshing) return
        refreshing = true
        io(
            { DirectCameraClient.probe(camera) },
            success = { detail ->
                refreshing = false
                if (activeCamera?.id != camera.id) return@io
                deviceState = deviceState.copy(online = true, status = detail)
                updateConnection(true, "${camera.name} · $detail")
                updateDynamicViews()
            },
            error = {
                refreshing = false
                if (activeCamera?.id != camera.id) return@io
                deviceState = deviceState.copy(
                    online = false,
                    status = "同网段直连离线：${it.message ?: "摄像头不可达"}",
                )
                updateConnection(false, deviceState.status)
                updateDynamicViews()
            },
        )
    }

    private fun stopPolling() {
        polling = false
        mainHandler.removeCallbacksAndMessages(null)
    }

    private var refreshing = false
    private fun refreshStatus() {
        if (sourceMode != SourceMode.SERVER) return
        val camera = activeCamera ?: return
        if (camera.isRos &&
            rosSubscriptionReadyKey != RosSubscriptionPolicy.key(camera)
        ) {
            return
        }
        if (refreshing) return
        refreshing = true
        io(
            {
                val nextStatus = api.status(camera.id)
                val nextLogs = if (currentInferenceMode.isRemote && nextStatus.detectionEnabled) {
                    api.logs(camera.id)
                } else {
                    emptyList()
                }
                nextStatus to nextLogs
            },
            success = { (nextStatus, nextLogs) ->
                refreshing = false
                if (camera.id != activeCamera?.id) return@io
                if (!RosSubscriptionPolicy.statusMatches(camera, nextStatus)) {
                    handleRosStatusMismatch(camera, nextStatus)
                    return@io
                }
                status = nextStatus
                logs = if (currentInferenceMode.isRemote) nextLogs else emptyList()
                if (currentInferenceMode.isRemote) processNewAlarms(logs)
                updateDynamicViews()
                updateInferenceControls()
            },
            error = {
                refreshing = false
                if (camera.id != activeCamera?.id) return@io
                updateConnection(false, it.message ?: "检测服务连接失败")
            },
        )
    }

    private fun handleRosStatusMismatch(camera: Camera, nextStatus: DetectionStatus) {
        rosSubscriptionReadyKey = ""
        currentStream?.stop()
        stopPolling()
        val actual = when {
            nextStatus.rosTopic.isNotBlank() -> nextStatus.rosTopic
            nextStatus.videoSource.isNotBlank() -> nextStatus.videoSource
            else -> "另一个视频源"
        }
        deviceState = DeviceLiveState(
            online = false,
            status = "检测服务已被 $actual 占用，正在恢复 ROS 订阅",
        )
        updateDynamicViews()
        toast("检测到其他视频源切换，正在恢复 ${camera.name}")
        syncRosTopicSelection(camera, force = true)
    }

    private fun updateDynamicViews() {
        renderDashboardCameraRail()
        if (sourceMode == SourceMode.PHONE ||
            activeCamera?.direct == true ||
            currentInferenceMode.isEnabled
        ) {
            updateDeviceDynamicViews()
            return
        }
        val current = status
        val camera = activeCamera
        if (screen == Screen.DASHBOARD) {
            val fields = dashboardFields ?: return
            if (current == null || camera == null) {
                updateConnection(false, "尚未接入摄像头")
                return
            }
            updateConnection(current.cameraOnline, current.statusText)
            val inferenceOn = currentInferenceMode.isRemote
            fields.persons.text = if (inferenceOn) current.persons.toString() else "0"
            fields.today.text = if (inferenceOn) current.alertsToday.toString() else "0"
            fields.total.text = if (inferenceOn) current.totalAlerts.toString() else "0"
            fields.fps.text = if (inferenceOn) {
                String.format(Locale.US, "%.1f", current.fps)
            } else {
                "0.0"
            }
            val active = inferenceOn && current.alertActive
            fields.alertState.text = if (!inferenceOn) {
                "仅视频"
            } else if (active) {
                "闯入告警"
            } else {
                "巡检正常"
            }
            fields.alertState.setTextColor(if (active) palette.danger else palette.primary)
            fields.alertTitle.text = when {
                !inferenceOn -> "YOLO 推理已关闭"
                active -> "检测到人员闯入"
                else -> "暂未发现闯入"
            }
            fields.alertTime.text = if (!inferenceOn) {
                "视频仍保持播放，不会新增检测截图或告警。"
            } else {
                current.lastEvent?.time?.ifBlank { current.lastTime }
                    ?: current.lastTime.ifBlank { "系统正在持续检测农棚区域" }
            }
            styleAlertCard(fields, active)
            renderLogs(fields.logsBox, if (inferenceOn) logs else emptyList(), 8)
        } else if (screen == Screen.MONITOR) {
            val fields = monitorFields ?: return
            if (current == null || camera == null) {
                updateConnection(false, "尚未接入摄像头")
                return
            }
            updateConnection(current.cameraOnline, current.statusText)
            val inferenceOn = currentInferenceMode.isRemote
            fields.streamMeta.text = if (!current.cameraOnline) {
                current.statusText.ifBlank { "视频流离线" }
            } else if (!inferenceOn) {
                "视频在线 · 推理已关闭"
            } else if (current.detectionEnabled) {
                if (current.lastTime.isBlank()) {
                    "正在等待检测帧"
                } else {
                    "最近检测 ${current.lastTime} · ${Formatters.people(current.persons, english)}"
                }
            } else {
                "检测服务未返回推理数据"
            }
            fields.persons.text = if (inferenceOn) {
                Formatters.people(current.persons, english)
            } else {
                "0 人"
            }
            fields.alertState.text =
                if (!inferenceOn) "仅视频" else if (current.alertActive) "闯入告警" else "巡检正常"
            fields.alertState.setTextColor(
                if (inferenceOn && current.alertActive) palette.danger else palette.primary,
            )
            fields.lastCheck.text = current.lastTime.ifBlank { "--" }
            fields.debounce.text = if (inferenceOn) {
                "${current.consecutiveFrames} / ${current.debounceFrames} 帧"
            } else {
                "推理关闭"
            }
            fields.fps.text = if (inferenceOn) {
                String.format(Locale.US, "%.1f FPS", current.fps)
            } else {
                "0.0 FPS"
            }
            fields.latency.text = if (inferenceOn && current.inferenceMs > 0) {
                String.format(Locale.US, "%.0f ms", current.inferenceMs)
            } else "-- ms"
            fields.frames.text = if (inferenceOn) current.framesAnalyzed.toString() else "0"
            fields.uptime.text = if (inferenceOn) {
                Formatters.duration(current.uptimeSeconds, english)
            } else {
                "--"
            }
            renderLogs(fields.logsBox, if (inferenceOn) logs else emptyList(), 12)
        }
        updateInferenceControls()
    }

    private fun updateDeviceDynamicViews() {
        renderDashboardCameraRail()
        val state = deviceState
        val inferenceOn = currentInferenceMode.isEnabled
        val active = inferenceOn && state.consecutiveFrames >= state.requiredFrames
        val uptime = if (state.startedAtElapsed > 0L) {
            (SystemClock.elapsedRealtime() - state.startedAtElapsed).coerceAtLeast(0L) / 1_000L
        } else {
            0L
        }
        if (screen == Screen.DASHBOARD) {
            val fields = dashboardFields ?: return
            updateConnection(state.online, state.status)
            fields.persons.text = state.persons.toString()
            fields.today.text = localAlarmsToday().toString()
            fields.total.text = localAlarms.size.toString()
            fields.fps.text = String.format(Locale.US, "%.1f", state.fps)
            fields.alertState.text = if (!inferenceOn) "仅视频" else if (active) "闯入告警" else "巡检正常"
            fields.alertState.setTextColor(if (active) palette.danger else palette.primary)
            fields.alertTitle.text = when {
                !inferenceOn -> "YOLO 推理已关闭"
                active -> "${if (sourceMode == SourceMode.PHONE) "本机" else remoteSourceLabel()}检测到人员闯入"
                else -> "暂未发现闯入"
            }
            fields.alertTime.text = if (!inferenceOn) {
                "视频保持在线，需要时可切换为 CPU 推理。"
            } else {
                localAlarms.firstOrNull()?.time
                    ?: "手机 CPU YOLO 正在当前画面中持续检测"
            }
            styleAlertCard(fields, active)
            renderLocalAlarms(fields.logsBox, 8)
        } else if (screen == Screen.MONITOR) {
            val fields = monitorFields ?: return
            updateConnection(state.online, state.status)
            fields.streamMeta.text = when {
                !state.online -> state.status
                !inferenceOn -> "视频在线 · 推理已关闭"
                state.online ->
                    "${localSourceLabel()} · ${Formatters.people(state.persons, english)} · " +
                        "${state.poultry} 只家禽"
                else -> state.status
            }
            fields.persons.text = if (inferenceOn) {
                Formatters.people(state.persons, english)
            } else {
                "0 人"
            }
            fields.alertState.text = if (!inferenceOn) "仅视频" else if (active) "闯入告警" else "巡检正常"
            fields.alertState.setTextColor(if (active) palette.danger else palette.primary)
            fields.lastCheck.text = localAlarms.firstOrNull()?.time ?: "--"
            fields.debounce.text = if (inferenceOn) {
                "${state.consecutiveFrames} / ${state.requiredFrames} 帧"
            } else {
                "推理关闭"
            }
            fields.fps.text = if (inferenceOn) {
                String.format(Locale.US, "%.1f FPS", state.fps)
            } else {
                "0.0 FPS"
            }
            fields.latency.text =
                if (inferenceOn && state.latencyMs > 0) "${state.latencyMs} ms" else "-- ms"
            fields.frames.text = if (inferenceOn) state.framesAnalyzed.toString() else "0"
            fields.uptime.text = if (inferenceOn) Formatters.duration(uptime, english) else "--"
            renderLocalAlarms(fields.logsBox, 12)
        }
        updateInferenceControls()
    }

    private fun localSourceLabel(): String = when {
        sourceMode == SourceMode.PHONE -> "手机摄像头"
        activeCamera != null -> activeCamera?.name?.ifBlank { remoteSourceLabel() } ?: remoteSourceLabel()
        else -> remoteSourceLabel()
    }

    private fun remoteSourceLabel(): String =
        if (serverSourceKind == ServerSourceKind.ROS) "ROS 视频" else "IP 视频流"

    private fun localAlarmsToday(): Int {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return localAlarms.count { it.timeMillis >= start }
    }

    private fun styleAlertCard(fields: DashboardFields, active: Boolean) {
        fields.alertCard.background = if (active) {
            alertSurface(palette, alarming = true, radiusDp = 22)
        } else {
            null
        }
        fields.alertTitle.setTextColor(if (active) Color.WHITE else palette.text)
        fields.alertTime.setTextColor(
            if (active) Color.argb(205, 255, 255, 255) else palette.muted,
        )
        fields.alertState.setTextColor(if (active) Color.WHITE else palette.primary)
    }

    private fun updateConnection(online: Boolean, detail: String? = null) {
        val value = when {
            online -> "在线 · ${detail.orEmpty().ifBlank { "检测服务正常" }}"
            else -> "离线 · ${detail.orEmpty().ifBlank { "正在尝试重连" }}"
        }
        if (screen == Screen.DASHBOARD) {
            dashboardFields?.connection?.apply {
                text = value
                setTextColor(if (online) palette.primary else palette.danger)
            }
        } else if (screen == Screen.MONITOR) {
            monitorFields?.connection?.apply {
                text = value
                setTextColor(if (online) palette.primary else palette.danger)
            }
        }
    }

    private fun showAllAlarmsDialog() {
        val dialog = themedDialog()
        val content = vertical(18).apply {
            background = glassDialogSurface(palette, 24)
            addView(text("—  完整巡检记录 · FARMHOME", 10f, palette.primary, true))
            addView(text("全部告警日志", 23f, palette.text, true).margins(top = 9))
            addView(
                text(
                    if (logs.isNotEmpty()) {
                        "当前监控设备 · ${logs.size} 条记录"
                    } else {
                        "当前 Android 设备 · ${localAlarms.size} 条记录"
                    },
                    12f,
                    palette.muted,
                ).margins(top = 6, bottom = 12),
            )
            addView(hairline())
        }
        if (logs.isNotEmpty()) {
            logs.forEach { item ->
                val row = horizontal().apply {
                    setPadding(0, dp(12), 0, dp(12))
                    isClickable = item.snap.isNotBlank()
                    addView(
                        vertical().apply {
                            addView(text("人员闯入", 15f, palette.text, true))
                            addView(
                                text(
                                    "${item.time.ifBlank { "未知时间" }} · ${Formatters.people(item.count, english)}",
                                    12f,
                                    palette.muted,
                                ).margins(top = 4),
                            )
                        }.weight(),
                    )
                    addView(text(if (item.snap.isBlank()) "无截图" else "查看截图 ↗", 12f, palette.primary))
                    if (item.snap.isNotBlank()) setOnClickListener { showSnapshot(item) }
                }
                content.addView(row.matchWidth())
                content.addView(hairline())
            }
        } else if (localAlarms.isNotEmpty()) {
            localAlarms.forEach { item ->
                val row = horizontal().apply {
                    setPadding(0, dp(12), 0, dp(12))
                    isClickable = true
                    addView(
                        vertical().apply {
                            addView(text("手机本机闯入", 15f, palette.text, true))
                            addView(
                                text(
                                    "${item.time} · ${Formatters.people(item.personCount, english)} · " +
                                        "${item.poultryCount} 只家禽",
                                    12f,
                                    palette.muted,
                                ).margins(top = 4),
                            )
                        }.weight(),
                    )
                    addView(text("查看截图 ↗", 12f, palette.primary))
                    setOnClickListener { showLocalSnapshot(item) }
                }
                content.addView(row.matchWidth())
                content.addView(hairline())
            }
        } else {
            content.addView(
                text("暂无告警记录\n检测到人员闯入后会在这里保留可追溯截图。", 13f, palette.muted)
                    .margins(top = 14),
            )
        }
        val close = button("关闭", palette).matchWidth().margins(top = 16)
        close.setOnClickListener { dialog.dismiss() }
        content.addView(close)
        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.window?.setLayout(
            phoneDialogWidthPx(),
            (resources.displayMetrics.heightPixels * 0.84f).toInt(),
        )
        showThemedDialog(dialog)
    }

    private fun renderLogs(container: LinearLayout, list: List<AlertLog>, limit: Int) {
        val visible = list.take(limit)
        val signature = visible.joinToString("|") { "${it.key}:${it.snap}" }
        if (signature == renderedLogsSignature) return
        renderedLogsSignature = signature
        container.removeAllViews()
        if (visible.isEmpty()) {
            container.addView(
                text("暂无告警记录\n检测到人员闯入时会在这里保留截图。", 13f, palette.muted)
                    .matchWidth().margins(top = 12, bottom = 8),
            )
            return
        }
        visible.forEach { item ->
            val row = horizontal(0).apply {
                if (screen != Screen.DASHBOARD) {
                    background = glassSurface(palette, 12, soft = true)
                }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                isClickable = item.snap.isNotBlank()
            }
            val copy = vertical()
            copy.addView(text("人员闯入", 14f, palette.text, true))
            copy.addView(
                text(item.time.ifBlank { "未知时间" }, 12f, palette.muted).margins(top = 3),
            )
            row.addView(copy.weight())
            row.addView(
                text(
                    "${Formatters.people(item.count, english)}\n${if (item.snap.isBlank()) "无截图" else "查看截图 ↗"}",
                    12f,
                    palette.primary,
                    gravity = Gravity.END,
                ),
            )
            if (item.snap.isNotBlank()) row.setOnClickListener { showSnapshot(item) }
            container.addView(row.matchWidth().margins(top = 8))
        }
    }

    private fun renderLocalAlarms(container: LinearLayout, limit: Int) {
        val visible = localAlarms.take(limit)
        val signature = visible.joinToString("|") { it.file.name }
        if (signature == renderedLocalAlarmSignature) return
        renderedLocalAlarmSignature = signature
        container.removeAllViews()
        if (visible.isEmpty()) {
            container.addView(
                text(
                    "暂无本机告警记录\n连续多帧检出人员后，会在这里保留带检测框的截图。",
                    13f,
                    palette.muted,
                ).matchWidth().margins(top = 12, bottom = 8),
            )
            return
        }
        visible.forEach { item ->
            val row = horizontal(0).apply {
                if (screen != Screen.DASHBOARD) {
                    background = glassSurface(palette, 12, soft = true)
                }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                isClickable = true
            }
            row.addView(
                vertical().apply {
                    addView(text("手机本机闯入", 14f, palette.text, true))
                    addView(
                        text(
                            "${item.time} · ${Formatters.people(item.personCount, english)} · " +
                                "${item.poultryCount} 只家禽",
                            12f,
                            palette.muted,
                        ).margins(top = 3),
                    )
                }.weight(),
            )
            row.addView(text("查看截图 ↗", 12f, palette.primary, gravity = Gravity.END))
            row.setOnClickListener { showLocalSnapshot(item) }
            container.addView(row.matchWidth().margins(top = 8))
        }
    }

    private fun loadLocalAlarms() {
        val directory = File(filesDir, "on_device_alerts")
        localAlarms = directory.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension.equals("jpg", ignoreCase = true) }
            ?.map(::localAlarm)
            ?.sortedByDescending { it.timeMillis }
            ?.toList()
            .orEmpty()
        renderedLocalAlarmSignature = ""
    }

    private fun localAlarm(file: File): LocalAlarm {
        val match = STORED_ALARM_PATTERN.matchEntire(file.nameWithoutExtension)
        val timestamp = match?.groupValues?.getOrNull(1)?.toLongOrNull() ?: file.lastModified()
        val persons = match?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
        val poultry = match?.groupValues?.getOrNull(3)?.toIntOrNull() ?: 0
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
            .format(Date(timestamp))
        return LocalAlarm(file, timestamp, persons, poultry, time)
    }

    private fun processNewAlarms(nextLogs: List<AlertLog>) {
        val (nextKey, fresh) = AlarmTracker.freshAlerts(nextLogs, previousAlarmKey)
        previousAlarmKey = nextKey
        if (fresh.isEmpty()) return
        playAlarmSound()
        if (preferences.notifications) sendAlarmNotification(fresh.first())
    }

    private fun showInferenceNodeDialog() {
        val dialog = themedDialog()
        dialog.setTitle("配置推理节点")
        val content = vertical(18).apply { background = glassDialogSurface(palette, 24) }
        content.addView(text("—  推理链路 · FARMHOME", 10f, palette.primary, true))
        content.addView(text("配置推理节点", 23f, palette.text, true).margins(top = 9, bottom = 8))
        val note = text(
            "CPU 固定在 App 内。纯局域网模式会把 NPU/GPU 地址保存在本机并直接探测；留空会删除本机节点。节点必须实现 /api/inference 与 /api/detect。",
            12f,
            palette.muted,
        )
        val npuUrl = input("NPU 节点，例如 http://192.168.0.2:8090", palette).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(inferenceNodes[InferenceMode.NPU]?.url.orEmpty())
        }
        val gpuUrl = input("GPU 节点，例如 http://192.168.0.3:8090", palette).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(inferenceNodes[InferenceMode.GPU]?.url.orEmpty())
        }
        val error = text("", 12f, palette.danger)
        val cancel = button("取消", palette, false)
        val save = button("保存并探测", palette)
        val actions = horizontal()
        actions.addView(cancel.weight())
        actions.addView(save.weight().margins(left = 8))
        content.addView(note.matchWidth())
        content.addView(text("NPU", 12f, palette.muted, true).margins(top = 14))
        content.addView(npuUrl.matchWidth().margins(top = 5))
        content.addView(text("GPU", 12f, palette.muted, true).margins(top = 12))
        content.addView(gpuUrl.matchWidth().margins(top = 5))
        content.addView(error.matchWidth().margins(top = 10))
        content.addView(actions.matchWidth().margins(top = 14))
        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        cancel.setOnClickListener { dialog.dismiss() }
        save.setOnClickListener {
            save.isEnabled = false
            save.text = "正在保存..."
            val npu = npuUrl.text.toString().trim()
            val gpu = gpuUrl.text.toString().trim()
            val saveLocally = directOnlyMode || preferences.baseUrl.isBlank()
            io(
                {
                    val inputs = listOf(
                        InferenceMode.NPU to npu,
                        InferenceMode.GPU to gpu,
                    )
                    inputs.forEach { (mode, url) ->
                        if (url.isBlank()) {
                            preferences.removeDirectInferenceNode(mode)
                            if (!saveLocally) {
                                val existing = inferenceNodes[mode]
                                if (existing != null && !existing.direct) {
                                    api.deleteInferenceNode(mode)
                                }
                            }
                        } else {
                            preferences.saveDirectInferenceNode(
                                DirectInferenceClient.probeUrl(mode, url),
                            )
                            if (!saveLocally) {
                                api.saveInferenceNode(mode, url)
                            }
                        }
                    }
                    val direct = LanInferenceScanner.probe(preferences.directInferenceNodes())
                    direct.forEach(preferences::saveDirectInferenceNode)
                    val remote = if (directOnlyMode || preferences.baseUrl.isBlank()) {
                        emptyList()
                    } else {
                        api.inferenceNodes()
                    }
                    InferenceNodeCatalog.merge(direct, remote)
                },
                success = { loaded ->
                    inferenceNodes = loaded
                    inferenceNodesLoaded = true
                    currentInferenceMode = InferenceNodeCatalog.resolve(
                        currentInferenceMode,
                        inferenceNodes,
                    )
                    currentStream?.stop()
                    deviceState = DeviceLiveState()
                    dialog.dismiss()
                    rerenderCurrent()
                    toast("推理节点配置已保存")
                },
                error = {
                    save.isEnabled = true
                    save.text = "保存并探测"
                    error.text = it.message ?: "推理节点配置失败"
                },
            )
        }
        showThemedDialog(dialog)
    }

    private fun checkForAppUpdate() {
        if (updateCheckStarted) return
        updateCheckStarted = true
        worker.execute {
            val hugoBaseUrl = preferences.hugoApiBaseUrl
            val update = runCatching {
                AppUpdateClient(HugoApiEndpoints.version(hugoBaseUrl)).fetch()
            }.getOrNull()
            val news = runCatching {
                AppNewsClient(HugoApiEndpoints.news(hugoBaseUrl)).fetch()
            }.getOrNull()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (update != null) latestUpdate = update
                if (news != null) {
                    latestNews = news
                    dashboardFields?.let { fields ->
                        fields.heroTitle.text = news.title
                        fields.heroSubtitle.text = news.news
                    }
                    monitorFields?.let { fields ->
                        fields.heroTitle.text = news.subtitle
                        fields.heroSubtitle.text = news.subnews
                    }
                }
                val unseenNews = news?.takeIf {
                    AppNewsPolicy.isUnseen(it, preferences.appNewsSeenKey)
                }
                val hasUpdate = update != null && AppUpdatePolicy.isNewer(
                    remote = update,
                    installedVersionCode = BuildConfig.VERSION_CODE,
                    installedVersionName = BuildConfig.VERSION_NAME,
                )
                if (hasUpdate) {
                    if (updateDialog?.isShowing != true) {
                        showAppUpdateDialog(update) {
                            if (unseenNews != null && !isFinishing && !isDestroyed) {
                                showAppNewsDialog(unseenNews)
                            }
                        }
                    }
                } else if (unseenNews != null && newsDialog?.isShowing != true) {
                    showAppNewsDialog(unseenNews)
                }
            }
        }
    }

    private fun showVersionInfoDialog() {
        if (versionInfoDialog?.isShowing == true) return
        val dialog = themedDialog()
        versionInfoDialog = dialog
        val content = vertical(18).apply { background = glassDialogSurface(palette, 24) }
        content.addView(
            horizontal().apply {
                addView(text("版本与农棚动态", 21f, palette.text, true).weight())
                addView(
                    Button(this@MainActivity).apply {
                        text = "×"
                        textSize = 24f
                        isAllCaps = false
                        minWidth = 0
                        minimumWidth = 0
                        minHeight = 0
                        minimumHeight = 0
                        setPadding(0, 0, 0, 0)
                        gravity = Gravity.CENTER
                        setTextColor(palette.text)
                        background = ColorDrawable(Color.TRANSPARENT)
                        contentDescription = "关闭版本与农棚动态"
                        setOnClickListener { dialog.dismiss() }
                    },
                    LinearLayout.LayoutParams(dp(44), dp(44)),
                )
            }.matchWidth(),
        )
        content.addView(
            text(
                "当前安装 ${BuildConfig.VERSION_NAME} · ${preferences.hugoApiBaseUrl}",
                12f,
                palette.muted,
            ).margins(top = 7),
        )

        val remoteVersion = text("最新版本：读取中…", 15f, palette.primaryDark, true)
        content.addView(remoteVersion.matchWidth().margins(top = 16))
        val status = text("正在连接 Hugo API", 11f, palette.muted)
        content.addView(status.matchWidth().margins(top = 4))

        val notesCard = webSection(12).apply {
            addView(text("更新内容", 14f, palette.text, true))
        }
        val releaseNotes = text(
            latestUpdate?.changelog?.ifBlank { "暂无更新说明" } ?: "正在读取更新内容…",
            13f,
            palette.text,
        )
        notesCard.addView(releaseNotes.matchWidth().margins(top = 8))
        content.addView(notesCard.matchWidth().margins(top = 14))

        val newsCard = webSection(12).apply {
            addView(text("农棚动态", 14f, palette.text, true))
        }
        val newsTitle = text(
            latestNews?.title ?: "正在读取农棚动态…",
            16f,
            palette.text,
            true,
        )
        val newsBody = text(latestNews?.news.orEmpty(), 13f, palette.muted)
        newsCard.addView(newsTitle.matchWidth().margins(top = 8))
        newsCard.addView(newsBody.matchWidth().margins(top = 6))
        content.addView(newsCard.matchWidth().margins(top = 10))

        val apiActions = horizontal().margins(top = 16)
        val refresh = button("刷新接口", palette, false)
        val api = button("配置 API", palette, false)
        apiActions.addView(refresh.weight())
        apiActions.addView(api.weight().margins(left = 8))
        content.addView(apiActions.matchWidth())
        val close = button("关闭", palette)
        content.addView(close.matchWidth().margins(top = 8))

        fun refreshHugoContent() {
            refresh.isEnabled = false
            refresh.text = "正在刷新…"
            status.text = "正在连接 Hugo API"
            status.setTextColor(palette.muted)
            val hugoBaseUrl = preferences.hugoApiBaseUrl
            worker.execute {
                val update = runCatching {
                    AppUpdateClient(HugoApiEndpoints.version(hugoBaseUrl)).fetch()
                }.getOrNull()
                val news = runCatching {
                    AppNewsClient(HugoApiEndpoints.news(hugoBaseUrl)).fetch()
                }.getOrNull()
                mainHandler.post {
                    if (isFinishing || isDestroyed || !dialog.isShowing) return@post
                    if (update != null) latestUpdate = update
                    if (news != null) {
                        latestNews = news
                        dashboardFields?.let { fields ->
                            fields.heroTitle.text = news.title
                            fields.heroSubtitle.text = news.news
                        }
                        monitorFields?.let { fields ->
                            fields.heroTitle.text = news.subtitle
                            fields.heroSubtitle.text = news.subnews
                        }
                    }
                    val currentUpdate = update ?: latestUpdate
                    val currentNews = news ?: latestNews
                    remoteVersion.text = if (currentUpdate == null) {
                        "最新版本：暂不可用"
                    } else {
                        "当前 ${BuildConfig.VERSION_NAME} · 最新 ${currentUpdate.versionName}"
                    }
                    releaseNotes.text = currentUpdate?.changelog?.ifBlank { "暂无更新说明" }
                        ?: "接口暂不可用，请检查 Hugo API 地址或网络。"
                    newsTitle.text = currentNews?.title ?: "农棚动态暂不可用"
                    newsBody.text = currentNews?.news.orEmpty()
                    status.text = if (update != null || news != null) {
                        "接口已连接 · 可随时刷新"
                    } else {
                        "连接失败，请打开“Hugo 版本与动态 API”检查地址"
                    }
                    status.setTextColor(if (update != null || news != null) palette.primary else palette.danger)
                    refresh.isEnabled = true
                    refresh.text = "刷新接口"
                }
            }
        }

        refresh.setOnClickListener { refreshHugoContent() }
        api.setOnClickListener {
            dialog.dismiss()
            showHugoApiSettings()
        }
        close.setOnClickListener { dialog.dismiss() }
        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.setOnDismissListener {
            if (versionInfoDialog === dialog) versionInfoDialog = null
        }
        dialog.window?.apply {
            setBackgroundDrawable(glassSurface(palette, 20, soft = true))
            setLayout(phoneDialogWidthPx(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        showThemedDialog(dialog)
        refreshHugoContent()
    }

    private fun showHugoApiSettings() {
        val dialog = themedDialog()
        val content = vertical(18).apply { background = glassDialogSurface(palette, 24) }
        content.addView(text("Hugo API 设置", 21f, palette.text, true))
        content.addView(
            text(
                "版本与农棚动态共用同一个 Hugo 地址。先使用本地 Hugo，部署后直接填写域名即可。",
                13f,
                palette.muted,
            ).margins(top = 7),
        )
        val address = input("http://127.0.0.1:1313", palette).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(preferences.hugoApiBaseUrl)
            setSelection(text.length)
        }
        content.addView(address.matchWidth().margins(top = 16))
        val endpointHint = text("", 12f, palette.muted)
        fun updateEndpointHint() {
            val normalized = HugoApiEndpoints.normalizeBaseUrl(address.text.toString())
            endpointHint.text = if (normalized == null) {
                "请输入有效的 http:// 或 https:// 地址"
            } else {
                "版本：${HugoApiEndpoints.version(normalized)}\n" +
                    "动态：${HugoApiEndpoints.news(normalized)}"
            }
        }
        updateEndpointHint()
        address.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(
                text: CharSequence?,
                start: Int,
                count: Int,
                after: Int,
            ) = Unit

            override fun onTextChanged(
                text: CharSequence?,
                start: Int,
                before: Int,
                count: Int,
            ) = updateEndpointHint()

            override fun afterTextChanged(text: android.text.Editable?) = Unit
        })
        content.addView(endpointHint.matchWidth().margins(top = 8))

        val local = button("使用本地默认", palette, false)
        val save = button("保存并检查", palette)
        val actions = horizontal().margins(top = 18)
        actions.addView(local.weight())
        actions.addView(save.weight().margins(left = 8))
        content.addView(actions.matchWidth())

        local.setOnClickListener {
            address.setText(HugoApiEndpoints.defaultBaseUrl)
            updateEndpointHint()
        }
        save.setOnClickListener {
            val normalized = HugoApiEndpoints.normalizeBaseUrl(address.text.toString())
            if (normalized == null) {
                toast("请输入有效的 http:// 或 https:// Hugo 地址")
                return@setOnClickListener
            }
            preferences.hugoApiBaseUrl = normalized
            updateCheckStarted = false
            dialog.dismiss()
            toast("Hugo API 地址已更新")
            checkForAppUpdate()
        }
        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.window?.apply {
            setBackgroundDrawable(glassSurface(palette, 20, soft = true))
            setLayout(
                phoneDialogWidthPx(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        showThemedDialog(dialog)
    }

    private fun showAppUpdateDialog(update: AppUpdateInfo, afterDismiss: (() -> Unit)? = null) {
        val dialog = themedDialog()
        updateDialog = dialog
        val content = vertical(18).apply { background = glassDialogSurface(palette, 24) }
        val heading = horizontal()
        heading.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.farm_guardian_mark)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "农家禽监控巴哥守望员标志"
            },
            LinearLayout.LayoutParams(dp(54), dp(54)).apply {
                setMargins(0, 0, dp(12), 0)
            },
        )
        val headingText = vertical()
        headingText.addView(
            text(
                if (english) "A new FarmHome version is available" else "农家禽监控有新版本",
                20f,
                palette.text,
                true,
            ),
        )
        headingText.addView(
            text(
                if (english) "Version ${update.versionName}" else "版本 ${update.versionName}",
                13f,
                palette.primaryDark,
                true,
            ).margins(top = 4),
        )
        heading.addView(headingText.weight())
        content.addView(heading.matchWidth())

        content.addView(
            text(
                if (english) {
                    "Current ${BuildConfig.VERSION_NAME} · Latest ${update.versionName}"
                } else {
                    "当前 ${BuildConfig.VERSION_NAME} · 新版本 ${update.versionName}"
                },
                12f,
                palette.muted,
            ).margins(top = 14),
        )
        if (update.publishedAt.isNotBlank()) {
            content.addView(
                text(
                    if (english) "Published ${Formatters.isoTime(update.publishedAt)}"
                    else "发布时间 ${Formatters.isoTime(update.publishedAt)}",
                    12f,
                    palette.muted,
                ).margins(top = 4),
            )
        }

        val notesCard = card(palette, 14, alternate = true)
        notesCard.addView(
            text(if (english) "What's new" else "更新内容", 14f, palette.text, true),
        )
        notesCard.addView(
            text(
                update.changelog.ifBlank {
                    if (english) "This version includes improvements and fixes."
                    else "此版本包含功能改进与问题修复。"
                },
                13f,
                palette.text,
            ).margins(top = 8),
        )
        content.addView(notesCard.matchWidth().margins(top = 14))

        val actions = horizontal()
        val later = button(if (english) "Later" else "稍后", palette, false)
        later.setOnClickListener { dialog.dismiss() }
        actions.addView(later.weight())
        if (update.downloadUrl != null) {
            val download = button(
                if (english) "Open download" else "前往下载",
                palette,
            )
            download.setOnClickListener {
                runCatching {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl)).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                        },
                    )
                }.onFailure {
                    toast(if (english) "No browser is available" else "没有可用的浏览器")
                }
                dialog.dismiss()
            }
            actions.addView(download.weight().margins(left = 8))
        } else {
            val close = button(if (english) "Got it" else "知道了", palette)
            close.setOnClickListener { dialog.dismiss() }
            actions.addView(close.weight().margins(left = 8))
        }
        content.addView(actions.matchWidth().margins(top = 16))

        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.setOnDismissListener {
            if (updateDialog === dialog) updateDialog = null
            afterDismiss?.invoke()
        }
        dialog.window?.apply {
            setBackgroundDrawable(glassSurface(palette, 20, soft = true))
            setLayout(
                phoneDialogWidthPx(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        showThemedDialog(dialog)
    }

    private fun showAppNewsDialog(news: AppNewsInfo) {
        val dialog = themedDialog()
        newsDialog = dialog
        val content = vertical(18).apply { background = glassDialogSurface(palette, 24) }
        val heading = horizontal()
        heading.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.farm_guardian_mark)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "农家禽监控巴哥守望员标志"
            },
            LinearLayout.LayoutParams(dp(54), dp(54)).apply {
                setMargins(0, 0, dp(12), 0)
            },
        )
        val headingText = vertical()
        headingText.addView(
            text(if (english) "Farm news" else "农棚动态", 20f, palette.text, true),
        )
        if (news.publishedAt.isNotBlank()) {
            headingText.addView(
                text(Formatters.isoTime(news.publishedAt), 12f, palette.muted)
                    .margins(top = 4),
            )
        }
        heading.addView(headingText.weight())
        content.addView(heading.matchWidth())

        val newsCard = card(palette, 14, alternate = true)
        newsCard.addView(text(news.title, 17f, palette.text, true))
        if (news.news.isNotBlank()) {
            newsCard.addView(text(news.news, 13f, palette.muted).margins(top = 9))
        }
        if (news.subtitle.isNotBlank()) {
            newsCard.addView(
                text(
                    if (english) "Monitor title: " + news.subtitle else "监控画面标题：" + news.subtitle,
                    12f,
                    palette.primaryDark,
                ).margins(top = 8),
            )
        }
        if (news.subnews.isNotBlank()) {
            newsCard.addView(
                text(
                    if (english) "Monitor news: " + news.subnews else "监控画面消息：" + news.subnews,
                    12f,
                    palette.muted,
                ).margins(top = 6),
            )
        }
        content.addView(newsCard.matchWidth().margins(top = 16))

        val close = button(if (english) "Got it" else "知道了", palette)
        close.setOnClickListener { dialog.dismiss() }
        content.addView(close.matchWidth().margins(top = 16))

        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.setOnDismissListener {
            if (newsDialog === dialog) newsDialog = null
            preferences.appNewsSeenKey = AppNewsPolicy.seenKey(news)
        }
        dialog.window?.apply {
            setBackgroundDrawable(glassSurface(palette, 20, soft = true))
            setLayout(
                phoneDialogWidthPx(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        showThemedDialog(dialog)
    }

    private fun showAddCameraDialog(initialMethod: String = "mjpeg") {
        val dialog = themedDialog()
        dialog.setTitle(if (english) "Add a video source" else "添加视频来源")
        val content = vertical(18).apply { background = glassDialogSurface(palette, 24) }
        content.addView(text("—  设备接入 · FARMHOME", 10f, palette.primary, true))
        content.addView(text("添加视频来源", 23f, palette.text, true).margins(top = 9, bottom = 8))
        val name = input("设备名称（可选）", palette)
        val address = input("IP、域名或服务地址", palette).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val port = input("端口（可选，默认 8080）", palette, numeric = true)
        val username = input("摄像头用户名（可选）", palette)
        val password = input("摄像头密码（可选）", palette, password = true)
        val insecure = CheckBox(this).apply {
            text = "允许自签名证书"
            setTextColor(palette.text)
        }
        val message = text("", 12f, palette.danger)
        val qr = button("扫描设备二维码", palette, false)
        val cancel = button("取消", palette, false)
        val submit = button("添加设备", palette)
        var selectedMethod = initialMethod
        lateinit var updateRosControls: () -> Unit
        val methodCards = linkedMapOf<String, LinearLayout>()
        val chooser = horizontal()
        listOf(
            Triple("mjpeg", "视频流", "MJPEG / IP"),
            Triple("detector", "YOLO 检测", "已有标注流"),
            Triple("ros", "ROS 视频", "PC ROS 话题"),
        ).forEach { (key, title, subtitle) ->
            val methodCard = deviceMethodCard(title, subtitle, key)
            methodCards[key] = methodCard
            chooser.addView(methodCard.weight())
            if (key != "mjpeg") {
                (methodCard.layoutParams as LinearLayout.LayoutParams).setMargins(dp(6), 0, 0, 0)
            }
            methodCard.setOnClickListener {
                selectedMethod = key
                refreshMethodCards(methodCards, selectedMethod)
                updateRosControls()
            }
        }

        content.addView(
            text(
                "同网段 IP 摄像头和 PC ROS 视频桥会由 App 直接扫描、连接和控制，不依赖 Go；跨网段设备才通过 Go 服务。",
                12f,
                palette.muted,
            ),
        )
        content.addView(chooser.matchWidth().margins(top = 12, bottom = 4))
        content.addView(text("设备名称", 12f, palette.muted))
        content.addView(name.matchWidth())
        content.addView(text("地址", 12f, palette.muted).margins(top = 10))
        content.addView(address.matchWidth())
        content.addView(port.matchWidth().margins(top = 10))
        content.addView(username.matchWidth().margins(top = 10))
        content.addView(password.matchWidth().margins(top = 10))
        content.addView(insecure.matchWidth().margins(top = 6))
        val rosControls = vertical().margins(top = 10)
        rosControls.addView(text("ROS 图像话题", 12f, palette.muted, true))
        val topicSpinner = Spinner(this).apply {
            prompt = "选择传感器图像话题"
            minimumHeight = dp(42)
            background = if (compactWidth) {
                phoneWebActionSurface(palette)
            } else {
                glassSurface(palette, 10, soft = true)
            }
        }
        rosControls.addView(topicSpinner.matchWidth().margins(top = 5))
        val discover = compactButton("发现 ROS 节点").matchWidth().margins(top = 7)
        rosControls.addView(discover)
        val rosNote = text("填写 PC ROS 视频桥地址，再发现 ROS 图像话题。", 11f, palette.muted)
            .margins(top = 6)
        rosControls.addView(rosNote.matchWidth())
        content.addView(rosControls.matchWidth())
        content.addView(message.matchWidth().margins(top = 8))
        content.addView(qr.matchWidth().margins(top = 8))
        val actions = horizontal()
        actions.addView(cancel.weight())
        actions.addView(submit.weight().margins(left = 8))
        content.addView(actions.matchWidth().margins(top = 14))
        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        refreshMethodCards(methodCards, selectedMethod)
        var discoveredTopics: List<RosTopic> = emptyList()
        var selectedTopic = ""

        fun showDiscoveredTopics(discovery: RosDiscovery) {
            discoveredTopics = discovery.topics
            val preferred = RosTopicSelection.best(discovery)
                ?: discovery.currentTopic.takeIf { it.isNotBlank() }
                ?: discoveredTopics.firstOrNull()?.name
                ?: ""
            selectedTopic = preferred.takeIf { name ->
                discoveredTopics.any { it.name == name && it.available && !it.ambiguous }
            }.orEmpty()
            topicSpinner.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_spinner_item,
                discoveredTopics.map {
                    val state = when {
                        it.ambiguous -> "多发布者，禁止选择"
                        it.available -> "${it.publishers.size} 个发布者"
                        else -> "暂无发布者"
                    }
                    "${it.name} · $state"
                },
            ).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            val selected = discoveredTopics.indexOfFirst { it.name == preferred }
            topicSpinner.setSelection(selected.coerceAtLeast(0), false)
            topicSpinner.onItemSelectedListener =
                object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: android.widget.AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long,
                    ) {
                        val topic = discoveredTopics.getOrNull(position) ?: return
                        selectedTopic = topic.name.takeIf { topic.available && !topic.ambiguous }.orEmpty()
                    }

                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                }
            topicSpinner.isEnabled = discoveredTopics.isNotEmpty()
            rosNote.text = buildString {
                append(discovery.detail.ifBlank { "已读取 ROS 话题" })
                if (discovery.source.isNotBlank() && discovery.source != "ros") {
                    append(" · 服务当前来源为 ")
                    append(discovery.source)
                }
            }
            rosNote.setTextColor(
                if (discoveredTopics.isEmpty()) palette.danger else palette.muted,
            )
        }

        updateRosControls = {
            rosControls.visibility = if (selectedMethod == "ros") View.VISIBLE else View.GONE
            if (selectedMethod == "ros" && address.text.isBlank()) {
                if (preferences.baseUrl.isNotBlank()) address.setText(preferences.baseUrl)
                port.setText("8095")
            }
            if (selectedMethod != "ros") {
                rosNote.setTextColor(palette.muted)
            }
        }
        updateRosControls()

        fun discoverRosTopics() {
            if (address.text.toString().isBlank()) {
                rosNote.text = "请先填写 ROS 检测服务地址"
                rosNote.setTextColor(palette.danger)
                return
            }
            discover.isEnabled = false
            discover.text = "正在发现..."
            rosNote.text = "正在读取 PC ROS 视频桥话题…"
            rosNote.setTextColor(palette.muted)
            io(
                {
                    val input = CameraInput(
                            name = name.text.toString(),
                            address = address.text.toString(),
                            port = port.text.toString(),
                            mode = "ros",
                            username = username.text.toString(),
                            password = password.text.toString(),
                            insecureTls = insecure.isChecked,
                            rosTopic = selectedTopic.ifBlank { "/image_raw" },
                        )
                    val normalized = CameraAddress.normalize(input.address, input.port)
                    if (LanAddress.isSameSubnet(
                            normalized.url,
                            LocalNetwork.ipv4Cidrs(),
                        )
                    ) {
                        DirectCameraClient.rosTopics(
                            Camera(
                                id = StableId.directCamera("ros|${normalized.url}"),
                                name = input.name.trim().ifBlank {
                                    "ROS 视频 · ${normalized.host}"
                                },
                                url = normalized.url,
                                mode = "ros",
                                rosTopic = selectedTopic,
                                direct = true,
                            ),
                        )
                    } else {
                        api.discoverRosTopics(input)
                    }
                },
                success = {
                    discover.isEnabled = true
                    discover.text = "发现 ROS 节点"
                    showDiscoveredTopics(it)
                    if (it.topics.isEmpty()) {
                        rosNote.text = it.detail.ifBlank { "未发现 sensor_msgs/Image 话题" }
                        rosNote.setTextColor(palette.danger)
                    }
                },
                error = {
                    discover.isEnabled = true
                    discover.text = "发现 ROS 节点"
                    rosNote.text = it.message ?: "ROS 节点发现失败"
                    rosNote.setTextColor(palette.danger)
                },
            )
        }

        pendingQrFill = { raw ->
            try {
                val scanned = CameraQR.parse(raw)
                name.setText(scanned.name)
                address.setText(scanned.address)
                port.setText(scanned.port)
                selectedMethod = if (scanned.mode == "mjpeg") "mjpeg" else "detector"
                refreshMethodCards(methodCards, selectedMethod)
                updateRosControls()
                username.setText(scanned.username)
                password.setText(scanned.password)
                insecure.isChecked = scanned.insecureTls
                message.text = "已读取二维码设备信息"
                message.setTextColor(palette.primary)
            } catch (error: Exception) {
                message.text = error.message ?: "二维码格式不正确"
                message.setTextColor(palette.danger)
            }
        }
        qr.setOnClickListener { launchExternalQrScanner() }
        discover.setOnClickListener { discoverRosTopics() }
        cancel.setOnClickListener {
            pendingQrFill = null
            dialog.dismiss()
        }
        submit.setOnClickListener {
            if (address.text.toString().isBlank()) {
                message.text = "请输入摄像头地址"
                message.setTextColor(palette.danger)
                return@setOnClickListener
            }
            submit.isEnabled = false
            submit.text = "正在接入..."
            io(
                {
                    var input = CameraInput(
                        name = name.text.toString(),
                        address = address.text.toString(),
                        port = port.text.toString(),
                        mode = selectedMethod,
                        username = username.text.toString(),
                        password = password.text.toString(),
                        insecureTls = insecure.isChecked,
                        rosTopic = if (selectedMethod == "ros") selectedTopic else "",
                    )
                    if (selectedMethod == "mjpeg") {
                        val normalized = CameraAddress.normalize(
                            input.address,
                            input.port,
                        )
                        if (LanAddress.isSameSubnet(
                                normalized.url,
                                LocalNetwork.ipv4Cidrs(),
                            )
                        ) {
                            val camera = Camera(
                                id = StableId.directCamera(normalized.url),
                                name = input.name.trim().ifBlank {
                                    CameraAddress.defaultName(normalized.host)
                                },
                                url = normalized.url,
                                mode = "mjpeg",
                                hasCredentials = input.username.isNotBlank() ||
                                    input.password.isNotBlank(),
                                direct = true,
                                insecureTls = true,
                                username = input.username,
                                password = input.password,
                            )
                            preferences.saveDirectCamera(camera)
                            return@io camera
                        }
                    }
                    if (selectedMethod == "ros") {
                        val normalized = CameraAddress.normalize(
                            input.address,
                            input.port,
                        )
                        if (LanAddress.isSameSubnet(
                                normalized.url,
                                LocalNetwork.ipv4Cidrs(),
                            )
                        ) {
                            val camera = Camera(
                                id = StableId.directCamera("ros|${normalized.url}"),
                                name = input.name.trim().ifBlank {
                                    "ROS 视频 · ${normalized.host}"
                                },
                                url = normalized.url,
                                mode = "ros",
                                rosTopic = input.rosTopic.ifBlank { selectedTopic },
                                direct = true,
                            )
                            if (camera.rosTopic.isBlank()) {
                                val discovery = DirectCameraClient.rosTopics(camera)
                                val automatic = RosTopicSelection.best(discovery)
                                    ?: throw IllegalStateException(
                                        discovery.detail.ifBlank {
                                            "没有可自动分配的独立 ROS 图像话题"
                                        },
                                    )
                                preferences.saveDirectCamera(
                                    camera.copy(rosTopic = automatic),
                                )
                                return@io camera.copy(rosTopic = automatic)
                            }
                            preferences.saveDirectCamera(camera)
                            return@io camera
                        }
                    }
                    if (preferences.baseUrl.isBlank()) {
                        throw IllegalStateException(
                            "摄像头不在当前设备同网段；跨网段访问需要先配置 Go 服务",
                        )
                    }
                    if (selectedMethod == "ros" && selectedTopic.isBlank()) {
                        val discovery = api.discoverRosTopics(input.copy(rosTopic = ""))
                        val automatic = RosTopicSelection.best(discovery)
                            ?: throw IllegalStateException(
                                discovery.detail.ifBlank {
                                    "没有可自动分配的独立 ROS 图像节点"
                                },
                            )
                        input = input.copy(rosTopic = automatic)
                    }
                    api.addCamera(input)
                },
                success = { camera ->
                    pendingQrFill = null
                    dialog.dismiss()
                    preferences.selectedCameraId = camera.id
                    toast("已接入 ${camera.name}")
                    sourceMode = SourceMode.SERVER
                    serverSourceKind =
                        if (camera.isRos) ServerSourceKind.ROS else ServerSourceKind.IP
                    if (camera.direct) {
                        directOnlyMode = true
                        preferences.phoneOnlyMode = false
                        preferences.lanOnlyMode = true
                    }
                    currentInferenceMode = resolveStoredInference(camera)
                    rosSubscriptionReadyKey = ""
                    rerenderCurrent()
                },
                error = {
                    submit.isEnabled = true
                    submit.text = "添加设备"
                    message.text = it.message ?: "设备接入失败"
                    message.setTextColor(palette.danger)
                },
            )
        }
        dialog.setOnDismissListener { if (pendingQrFill != null) pendingQrFill = null }
        showThemedDialog(dialog)
    }

    private fun launchExternalQrScanner() {
        IntentIntegrator(this)
            .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
            .setPrompt("扫描农棚设备二维码")
            .setBeepEnabled(false)
            .setOrientationLocked(false)
            .initiateScan()
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val result: IntentResult = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (result.contents != null) pendingQrFill?.invoke(result.contents)
    }

    private fun confirmDeleteCamera() {
        val camera = activeCamera ?: return
        confirm("移除设备“${camera.name}”？该操作会取消它的全部监控入口。") {
            if (camera.direct) {
                preferences.removeDirectCamera(camera.id)
                preferences.selectedCameraId = ""
                cameras = cameras.filterNot { it.id == camera.id }
                activeCamera = null
                toast("已移除 ${camera.name}")
                rerenderCurrent()
            } else if (preferences.baseUrl.isBlank()) {
                toast("尚未连接 Go 服务器，无法移除该服务器设备")
            } else {
                io(
                    { api.deleteCamera(camera.id) },
                    success = {
                        preferences.selectedCameraId = ""
                        toast("已移除 ${camera.name}")
                        rerenderCurrent()
                    },
                    error = { toast(it.message ?: "设备移除失败") },
                )
            }
        }
    }

    private fun showSnapshot(item: AlertLog) {
        val image = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            minimumHeight = dp(220)
        }
        val progress = ProgressBar(this).apply {
            visibility = View.VISIBLE
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER)
        }
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(image, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(360),
            ))
            addView(progress)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("${item.time} · ${Formatters.people(item.count, english)}")
            .setView(container)
            .setNegativeButton("关闭", null)
            .create()
        showThemedDialog(dialog)
        io(
            { api.fetchBitmap(item.snap) },
            success = {
                progress.visibility = View.GONE
                if (it == null) {
                    toast("截图不存在")
                } else {
                    image.setImageBitmap(it)
                }
            },
            error = {
                progress.visibility = View.GONE
                toast(it.message ?: "截图加载失败")
            },
        )
    }

    private fun showLocalSnapshot(item: LocalAlarm) {
        if (!item.file.exists()) {
            toast("本机截图不存在")
            loadLocalAlarms()
            updateDynamicViews()
            return
        }
        val image = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            minimumHeight = dp(220)
        }
        val bitmap = android.graphics.BitmapFactory.decodeFile(item.file.absolutePath)
        if (bitmap == null) {
            toast("本机截图读取失败")
            return
        }
        image.setImageBitmap(bitmap)
        val dialog = AlertDialog.Builder(this)
            .setTitle(
                "${item.time} · ${Formatters.people(item.personCount, english)} · " +
                    "${item.poultryCount} 只家禽",
            )
            .setView(ScrollView(this).apply { addView(image) })
            .setNegativeButton("关闭", null)
            .create()
        dialog.setOnDismissListener { bitmap.recycle() }
        showThemedDialog(dialog)
    }

    private fun showFullscreenStream() {
        val camera = activeCamera
        if (sourceMode == SourceMode.SERVER && camera == null) return
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val stream = LivePreviewView(this)
        root.addView(stream, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ))
        val close = compactButton("关闭全屏")
        close.setTextColor(Color.WHITE)
        close.background = rounded(
            Color.argb(200, 0, 0, 0),
            10,
            Color.argb(170, 255, 255, 255),
        )
        root.addView(close, FrameLayout.LayoutParams(
            dp(110),
            dp(42),
            Gravity.TOP or Gravity.END,
        ).apply { setMargins(0, dp(28), dp(12), 0) })
        close.setOnClickListener { dialog.dismiss() }
        dialog.setContentView(root)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        dialog.window?.apply {
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
            )
            statusBarColor = Color.BLACK
            navigationBarColor = Color.BLACK
            addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_FULLSCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            )
            if (Build.VERSION.SDK_INT >= 30) setDecorFitsSystemWindows(false)
        }
        dialog.setOnShowListener {
            if (Build.VERSION.SDK_INT >= 30) {
                dialog.window?.insetsController?.hide(
                    android.view.WindowInsets.Type.systemBars(),
                )
            } else {
                @Suppress("DEPRECATION")
                dialog.window?.decorView?.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            }
            if (sourceMode == SourceMode.PHONE) {
                currentStream?.pauseDeviceCamera {
                    if (!dialog.isShowing) return@pauseDeviceCamera
                    stream.startDeviceCamera(
                        confidenceThreshold = preferences.onDeviceConfidence,
                        requiredFrames = preferences.onDeviceDebounceFrames,
                        cooldownMillis = preferences.onDeviceCooldownSeconds * 1_000L,
                        inferenceMode = currentInferenceMode,
                        lens = preferences.phoneCameraLens,
                        remoteDetector = remoteDetectorFor(currentInferenceMode),
                        onUpdate = ::onDeviceDetectionUpdate,
                        onStatus = ::onDeviceStatus,
                    )
                }
            } else {
                if (camera?.isRos == true &&
                    rosSubscriptionReadyKey != RosSubscriptionPolicy.key(camera)
                ) {
                    toast("ROS 视频来源仍在同步，请稍后再进入全屏")
                    dialog.dismiss()
                    return@setOnShowListener
                }
                // Only one preview connection should consume the selected source.
                currentStream?.stop()
                stream.startStream(
                    url = cameraStreamUrl(camera!!),
                    inferenceMode = currentInferenceMode,
                    sourceName = camera.name.ifBlank { remoteSourceLabel() },
                    directCamera = camera.takeIf { it.direct },
                    confidenceThreshold = preferences.onDeviceConfidence,
                    requiredFrames = preferences.onDeviceDebounceFrames,
                    cooldownMillis = preferences.onDeviceCooldownSeconds * 1_000L,
                    remoteDetector = remoteDetectorFor(currentInferenceMode),
                    onUpdate = ::onDeviceDetectionUpdate,
                    onStatus = ::onDeviceStatus,
                )
            }
        }
        dialog.setOnDismissListener {
            stream.stop()
            applyThemeColors()
            if (sourceMode == SourceMode.PHONE) {
                currentStream?.resumeDeviceCamera()
            } else {
                startCurrentPreview()
            }
        }
        showThemedDialog(dialog)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST)
        } else {
            preferences.notifications = true
        }
    }

    private fun showAppearanceSettings() {
        val dialog = themedDialog()
        val content = vertical(18).apply { background = glassDialogSurface(palette, 24) }
        content.addView(text("界面外观", 21f, palette.text, true))
        content.addView(
            text(
                "柔和奶油色界面保持不变；可调整巴哥守望员 Logo、背景和登录图片的透明度。",
                13f,
                palette.muted,
            ).margins(top = 7),
        )
        val preview = illustration(
            R.drawable.farm_guardian_mark,
            ImageView.ScaleType.FIT_CENTER,
        )
        content.addView(
            preview,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(150),
            ).apply { topMargin = dp(14) },
        )
        val label = text("", 13f, palette.muted, true)
        val opacityBar = SeekBar(this).apply {
            max = 80
            progress = ((preferences.illustrationOpacity * 100f).toInt() - 20).coerceIn(0, 80)
            setOnSeekBarChangeListener(simpleSeekListener { value ->
                val opacity = (value + 20) / 100f
                preferences.illustrationOpacity = opacity
                preview.alpha = opacity
                illustrationViews.keys.forEach { it.alpha = opacity }
                label.text = getString(
                    R.string.illustration_opacity_percent,
                    (opacity * 100).toInt(),
                )
            })
        }
        label.text = getString(
            R.string.illustration_opacity_percent,
            (preferences.illustrationOpacity * 100).toInt(),
        )
        content.addView(label.matchWidth().margins(top = 8))
        content.addView(opacityBar.matchWidth().margins(top = 4))
        content.addView(
            text(
                "20% 适合弱化装饰，100% 保留完整图片。设置会自动保存。",
                12f,
                palette.muted,
            ).margins(top = 6),
        )
        val close = button("完成", palette).matchWidth().margins(top = 18)
        close.setOnClickListener { dialog.dismiss() }
        content.addView(close)
        dialog.setContentView(ScrollView(this).apply { addView(content) })
        dialog.window?.apply {
            setBackgroundDrawable(glassSurface(palette, 20, soft = true))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        showThemedDialog(dialog)
    }

    private fun gardenBackdrop(): FrameLayout = FrameLayout(this).apply {
        background = glassSurface(palette, 20, soft = true)
        clipToOutline = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val backdrop = ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.pug_garden_backdrop)
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.78f
        }
        addView(
            backdrop,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(
            ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.pug_leaf_animated)
                alpha = 0.82f
            },
            FrameLayout.LayoutParams(dp(34), dp(34), Gravity.TOP or Gravity.END).apply {
                setMargins(0, dp(8), dp(28), 0)
            },
        )
        addView(
            ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.pug_leaf_animated)
                scaleX = -0.72f
                scaleY = 0.72f
                alpha = 0.62f
            },
            FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.START).apply {
                setMargins(dp(54), 0, 0, dp(7))
            },
        )
    }

    private fun illustration(
        resource: Int,
        scaleType: ImageView.ScaleType,
    ): ImageView = ImageView(this).apply {
        setImageResource(resource)
        this.scaleType = scaleType
        alpha = preferences.illustrationOpacity
        illustrationViews[this] = Unit
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_REQUEST) {
            cameraPermissionRequested = false
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                startCurrentPreview()
            } else {
                deviceState = deviceState.copy(
                    online = false,
                    status = "未获得摄像头权限",
                )
                updateDynamicViews()
                toast("需要摄像头权限才能显示手机摄像头画面")
            }
        }
        if (requestCode == NOTIFICATION_REQUEST) {
            preferences.notifications =
                grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            if (!preferences.notifications) toast("未获得通知权限")
            if (sourceMode != SourceMode.PHONE) rerenderCurrent()
        }
    }

    private fun sendAlarmNotification(item: AlertLog) {
        if (!preferences.notifications) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "闯入告警",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "农家禽监控人员闯入告警"
                    enableVibration(true)
                },
            )
        }
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val time = item.time.ifBlank { "刚刚" }
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_stat_farm)
            .setContentTitle("检测到人员闯入")
            .setContentText("触发时间：$time")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .build()
        try {
            manager.notify(System.currentTimeMillis().toInt(), notification)
        } catch (_: SecurityException) {
            preferences.notifications = false
        }
    }

    private fun sendLocalAlarmNotification(item: LocalAlarm) {
        if (!preferences.notifications) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    LOCAL_CHANNEL_ID,
                    "手机本机闯入告警",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "手机 CPU YOLO 检测到人员闯入"
                    enableVibration(true)
                },
            )
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_DEVICE_CAMERA
        }
        val pending = PendingIntent.getActivity(
            this,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, LOCAL_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_stat_farm)
            .setContentTitle("手机本机检测到人员闯入")
            .setContentText(
                "${item.time} · ${Formatters.people(item.personCount, english)} · " +
                    "${item.poultryCount} 只家禽",
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .build()
        try {
            manager.notify(System.currentTimeMillis().toInt(), notification)
        } catch (_: SecurityException) {
            preferences.notifications = false
        }
    }

    private fun playAlarmSound() {
        if (!preferences.soundAlerts) return
        val tone = try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
        } catch (_: Exception) {
            return
        }
        repeat(3) { index ->
            mainHandler.postDelayed({
                try {
                    tone.startTone(
                        if (index == 2) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP,
                        160,
                    )
                } catch (_: Exception) {
                    // Audio output may be unavailable.
                }
            }, index * 230L)
        }
        mainHandler.postDelayed({ tone.release() }, 1_100)
    }

    private fun themedDialog(): Dialog = Dialog(this).apply {
        window?.setBackgroundDrawable(glassDialogSurface(palette, 24))
        window?.setDimAmount(0.30f)
    }

    /**
     * Android needs a real decor view before enabling system backdrop blur.
     * Applying it while constructing a Dialog crashes on Android 15.
     */
    private fun showThemedDialog(dialog: Dialog, blurRadiusDp: Number = 16) {
        dialog.show()
        if (Build.VERSION.SDK_INT < 31) return
        dialog.window?.decorView?.post {
            if (!dialog.isShowing) return@post
            runCatching {
                dialog.window?.setBackgroundBlurRadius(dp(blurRadiusDp))
            }
        }
    }

    private fun applyThemeColors() {
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        var flags = window.decorView.systemUiVisibility
        flags = if (preferences.darkTheme) {
            flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        } else {
            flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
        if (Build.VERSION.SDK_INT >= 26) {
            flags = if (preferences.darkTheme) {
                flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            } else {
                flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }
        window.decorView.systemUiVisibility = flags
    }

    private fun sectionCard(title: String, content: LinearLayout): LinearLayout =
        card(palette, 16).apply {
            if (title.isNotBlank()) addView(text(title, 18f, palette.text, true))
            addView(content.matchWidth().margins(top = if (title.isBlank()) 0 else 10))
        }

    private fun videoSourceCard(): LinearLayout {
        val control = screenSection(14)
        val head = horizontal()
        head.addView(text("视频来源", 17f, palette.text, true).weight())
        val badge = text(
            "${preferences.videoAspectRatio.label} · ${preferences.orientationMode.label}",
            11f,
            palette.primary,
            true,
        )
        videoSourceBadge = badge
        head.addView(badge)
        control.addView(head.matchWidth())

        val sources = horizontal()
        val phone = sourceButton("手机摄像头", sourceMode == SourceMode.PHONE) {
            activateDeviceSource()
        }
        val ip = sourceButton(
            "IP 摄像头",
            sourceMode == SourceMode.SERVER && serverSourceKind == ServerSourceKind.IP,
        ) {
            activateServerSource()
        }
        val ros = sourceButton(
            "ROS 视频",
            sourceMode == SourceMode.SERVER && serverSourceKind == ServerSourceKind.ROS,
        ) {
            activateRosSource()
        }
        sources.addView(phone.weight())
        sources.addView(ip.weight().margins(left = 8))
        sources.addView(ros.weight().margins(left = 8))
        videoSourceButtons["phone"] = phone
        videoSourceButtons["ip"] = ip
        videoSourceButtons["ros"] = ros
        control.addView(sources.matchWidth().margins(top = 8))

        val phoneLens = vertical().margins(top = 8)
        phoneLens.addView(text("本机镜头", 12f, palette.muted, true))
        val lensRow = horizontal(6)
        val lensMap = linkedMapOf<PhoneCameraLens, Button>()
        PhoneCameraLens.entries.forEach { lens ->
            val choice = displayChoiceButton(lens.label) {
                if (preferences.phoneCameraLens == lens) return@displayChoiceButton
                currentStream?.stop()
                preferences.phoneCameraLens = lens
                sourceMode = SourceMode.PHONE
                updateVideoSourceControls()
                updateDynamicViews()
                startCurrentPreview()
            }
            lensMap[lens] = choice
            lensRow.addView(choice.weight())
        }
        phoneLens.addView(lensRow.matchWidth().margins(top = 5))
        phoneLensContainer = phoneLens
        phoneLensButtons = lensMap
        control.addView(phoneLens.matchWidth())

        val picker = vertical()
        val spinner = Spinner(this).apply {
            prompt =
                if (serverSourceKind == ServerSourceKind.ROS) {
                    "选择 ROS 视频来源"
                } else {
                    "选择 IP 摄像头"
                }
            minimumHeight = dp(42)
            background = if (compactWidth) {
                phoneWebActionSurface(palette)
            } else {
                glassSurface(palette, 10, soft = true)
            }
        }
        cameraSpinner = spinner
        picker.addView(spinner.matchWidth().margins(top = 8))
        val actions = horizontal()
        val add = compactButton(
            if (serverSourceKind == ServerSourceKind.ROS) "＋ ROS 视频" else "＋ IP 设备",
        )
        val refresh = compactButton("刷新")
        val remove = compactButton("移除")
        actions.addView(add.weight())
        actions.addView(refresh.weight().margins(left = 6))
        actions.addView(remove.weight().margins(left = 6))
        picker.addView(actions.matchWidth().margins(top = 7))
        val scanLan = compactButton("扫描同网段 IP / ROS").matchWidth().margins(top = 7)
        picker.addView(scanLan)

        val rosPicker = vertical().margins(top = 8)
        rosPicker.addView(text("ROS 图像话题", 12f, palette.muted, true))
        val topicSpinner = Spinner(this).apply {
            prompt = "选择 ROS 图像话题"
            minimumHeight = dp(42)
            background = if (compactWidth) {
                phoneWebActionSurface(palette)
            } else {
                glassSurface(palette, 10, soft = true)
            }
        }
        rosTopicSpinner = topicSpinner
        rosPicker.addView(topicSpinner.matchWidth().margins(top = 5))
        val topicNote = text("正在读取 ROS 话题…", 11f, palette.muted)
            .margins(top = 5)
        rosTopicNote = topicNote
        rosPicker.addView(topicNote.matchWidth())
        val rediscover = compactButton("重新发现节点").matchWidth().margins(top = 6)
        rosPicker.addView(rediscover)
        rosPicker.visibility = if (
            sourceMode == SourceMode.SERVER &&
            serverSourceKind == ServerSourceKind.ROS
        ) {
            View.VISIBLE
        } else {
            View.GONE
        }
        picker.addView(rosPicker.matchWidth())
        sourcePickerContainer = picker
        rosPickerContainer = rosPicker
        picker.visibility = if (sourceMode == SourceMode.SERVER) View.VISIBLE else View.GONE
        control.addView(picker.matchWidth())

        val display = vertical().margins(top = 10)
        display.addView(
            text("画面设置", 12f, palette.muted, true),
        )
        val orientationRow = horizontal(6)
        val orientationMap = linkedMapOf<AppOrientationMode, Button>()
        AppOrientationMode.entries.forEach { mode ->
            val choice = displayChoiceButton(mode.label) {
                applyOrientationMode(mode)
            }
            orientationMap[mode] = choice
            orientationRow.addView(choice.weight())
        }
        display.addView(orientationRow.matchWidth().margins(top = 5))
        val ratioRow = horizontal(6)
        val ratioMap = linkedMapOf<VideoAspectRatio, Button>()
        VideoAspectRatio.entries.forEach { ratio ->
            val choice = displayChoiceButton(ratio.label) {
                setVideoAspectRatio(ratio)
            }
            ratioMap[ratio] = choice
            ratioRow.addView(choice.weight())
        }
        display.addView(ratioRow.matchWidth().margins(top = 5))
        control.addView(display.matchWidth())
        orientationButtons = orientationMap
        ratioButtons = ratioMap
        refreshDisplayControlStyles()

        add.setOnClickListener {
            showAddCameraDialog(
                initialMethod =
                    if (serverSourceKind == ServerSourceKind.ROS) "ros" else "mjpeg",
            )
        }
        refresh.setOnClickListener {
            loadCamerasAndStart()
        }
        rediscover.setOnClickListener {
            activeCamera?.takeIf { it.isRos }?.let { loadRosTopics(it, force = true) }
        }
        remove.setOnClickListener { confirmDeleteCamera() }
        scanLan.setOnClickListener { scanLanDevices(scanLan) }
        removeCameraButton = remove
        val summary = text(sourceSummary(), 11f, palette.muted).margins(top = 7)
        cameraSourceNote = summary
        control.addView(summary)
        fillCameraSpinner()
        if (activeCamera?.isRos == true) updateRosTopicChoices()
        return control
    }

    private fun updateVideoSourceControls() {
        videoSourceButtons["phone"]?.let { styleVideoSourceButton(it, sourceMode == SourceMode.PHONE) }
        videoSourceButtons["ip"]?.let {
            styleVideoSourceButton(
                it,
                sourceMode == SourceMode.SERVER && serverSourceKind == ServerSourceKind.IP,
            )
        }
        videoSourceButtons["ros"]?.let {
            styleVideoSourceButton(
                it,
                sourceMode == SourceMode.SERVER && serverSourceKind == ServerSourceKind.ROS,
            )
        }
        phoneLensButtons.forEach { (lens, button) ->
            styleDisplayChoice(button, preferences.phoneCameraLens == lens)
        }
        phoneLensContainer?.visibility =
            if (sourceMode == SourceMode.PHONE) View.VISIBLE else View.GONE
        sourcePickerContainer?.visibility =
            if (sourceMode == SourceMode.SERVER) View.VISIBLE else View.GONE
        rosPickerContainer?.visibility =
            if (sourceMode == SourceMode.SERVER &&
                serverSourceKind == ServerSourceKind.ROS
            ) {
                View.VISIBLE
            } else {
                View.GONE
            }
        val removable = sourceMode == SourceMode.SERVER && activeCamera != null
        removeCameraButton?.apply {
            isEnabled = removable
            alpha = if (removable) 1f else 0.45f
        }
        cameraSourceNote?.text = sourceSummary()
        previewSourceNote?.text = previewSourceDescription()
        updateStreamControlHeader()
    }

    private fun previewSourceDescription(): String =
        if (sourceMode == SourceMode.PHONE) {
            "手机摄像头 · 点击画面进入监控"
        } else {
            "视频与推理独立控制 · 点击画面进入监控"
        }

    private fun styleVideoSourceButton(button: Button, active: Boolean) {
        button.setTextColor(
            if (compactWidth && active) palette.primaryDark else if (active) palette.buttonInk else palette.text,
        )
        button.background = if (compactWidth) {
            phoneWebActionSurface(palette)
        } else {
            selectableSurface(palette, active, 12)
        }
    }

    private fun displayChoiceButton(
        label: String,
        action: () -> Unit,
    ): Button = Button(this).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(5), dp(5), dp(5), dp(5))
        layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
            setMargins(dp(2), 0, dp(2), 0)
        }
        setOnClickListener { action() }
    }

    private fun applyOrientationMode(
        mode: AppOrientationMode,
        persist: Boolean = true,
    ) {
        if (persist) preferences.orientationMode = mode
        requestedOrientation = when (mode) {
            AppOrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            AppOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            AppOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        refreshDisplayControlStyles()
        resizeCurrentPreview()
    }

    private fun setVideoAspectRatio(ratio: VideoAspectRatio) {
        preferences.videoAspectRatio = ratio
        refreshDisplayControlStyles()
        resizeCurrentPreview()
    }

    private fun resizeCurrentPreview() {
        currentStream?.let { stream ->
            stream.layoutParams = previewLayoutParams()
            stream.requestLayout()
        }
    }

    private fun refreshDisplayControlStyles() {
        videoSourceBadge?.text =
            "${preferences.videoAspectRatio.label} · ${preferences.orientationMode.label}"
        cameraSourceNote?.text = sourceSummary()
        orientationButtons.forEach { (mode, button) ->
            styleDisplayChoice(button, mode == preferences.orientationMode)
        }
        ratioButtons.forEach { (ratio, button) ->
            styleDisplayChoice(button, ratio == preferences.videoAspectRatio)
        }
        updateStreamControlHeader()
    }

    private fun styleDisplayChoice(button: Button, active: Boolean) {
        button.setTextColor(
            if (compactWidth && active) palette.primaryDark else if (active) palette.buttonInk else palette.text,
        )
        button.background = if (compactWidth) {
            phoneWebActionSurface(palette)
        } else {
            selectableSurface(palette, active, 10)
        }
    }

    private fun sourceSummary(): String = when {
        sourceMode == SourceMode.PHONE ->
            "${preferences.videoAspectRatio.label} 画幅 · " +
                "${preferences.orientationMode.label}方向 · ${preferences.phoneCameraLens.label}摄像头；" +
                "手机 Camera2 与 IP/MJPEG " +
                "共用缩放和检测坐标。"
        serverSourceKind == ServerSourceKind.ROS && activeCamera == null ->
            "尚未添加 ROS 视频来源。点击“扫描同网段 IP / ROS”，或填写 PC ROS 视频桥地址。"
        activeCamera?.isRos == true ->
            "${activeCamera?.name} · ${activeCamera?.rosTopic ?: "/image_raw"} · " +
                "PC ROS 原始帧可送入任意已配置的 CPU、NPU 或 GPU 推理节点。"
        activeCamera?.direct == true ->
            "${activeCamera?.name} · ${preferences.videoAspectRatio.label} 画幅 · " +
                "${preferences.orientationMode.label}方向；同网段直连摄像头，不经过 Go。"
        activeCamera == null ->
            "尚未添加本机直连设备。点击“扫描同网段 IP / ROS”可自动发现摄像头与 PC ROS 视频桥。"
        else ->
            "${activeCamera?.name} · ${preferences.videoAspectRatio.label} 画幅 · " +
                "${preferences.orientationMode.label}方向；IP 原始帧与推理节点解耦。"
    }

    private fun previewLayoutParams(): LinearLayout.LayoutParams {
        val pageWidthPx = minOf(
            resources.displayMetrics.widthPixels,
            dp(phoneUiWidthDp),
        )
        val contentWidth = (pageWidthPx - dp(28)).coerceAtLeast(dp(240))
        val availableHeight = (resources.displayMetrics.heightPixels - dp(260))
            .coerceAtLeast(dp(220))
        val size = PreviewSizing.fit(
            maxWidth = contentWidth,
            maxHeight = availableHeight,
            ratio = preferences.videoAspectRatio,
        )
        return LinearLayout.LayoutParams(size.width, size.height).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
    }

    private fun deviceMethodCard(
        title: String,
        subtitle: String,
        key: String,
    ): LinearLayout {
        val card = card(palette, 9).apply {
            minimumHeight = dp(148)
            isClickable = true
        }
        val preview = FrameLayout(this).apply {
            background = rounded(Color.rgb(36, 53, 40), 11)
            addView(
                text(
                    when (key) {
                        "mjpeg" -> "▶"
                        else -> "AI"
                    },
                    24f,
                    if (key == "detector") palette.accent else Color.WHITE,
                    true,
                    Gravity.CENTER,
                ),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        card.addView(
            preview,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72)),
        )
        card.addView(text(title, 13f, palette.text, true).margins(top = 8))
        card.addView(text(subtitle, 10f, palette.muted).margins(top = 3))
        return card
    }

    private fun refreshMethodCards(
        cards: Map<String, LinearLayout>,
        selected: String,
    ) {
        cards.forEach { (key, card) ->
            val active = key == selected
            card.background = if (active) {
                selectableSurface(palette, true, 18)
            } else {
                glassSurface(palette, 18)
            }
            card.getChildAt(0)?.alpha = if (active) 1f else 0.72f
        }
    }

    private fun screenSection(paddingDp: Number = 16): LinearLayout =
        if (screen == Screen.DASHBOARD) vertical(paddingDp) else card(palette, paddingDp)

    private fun labeledField(label: String, field: EditText): LinearLayout =
        vertical().apply {
            addView(text(label, 12f, palette.text, true))
            addView(field.matchWidth().margins(top = 8))
        }

    private fun phoneDialogWidthPx(): Int = minOf(
        (resources.displayMetrics.widthPixels * 0.92f).toInt(),
        dp(PhoneUiLayout.MAX_PAGE_WIDTH_DP),
    ).coerceAtLeast(dp(240))

    private fun mobileMenuButton(): Button = Button(this).apply {
        text = "设置"
        textSize = 12f
        isAllCaps = false
        setTypeface(android.graphics.Typeface.create("sans", android.graphics.Typeface.BOLD))
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(0, 0, 0, 0)
        gravity = Gravity.CENTER
        setTextColor(palette.primaryDark)
        background = ColorDrawable(Color.TRANSPARENT)
        contentDescription = "打开设置"
        layoutParams = LinearLayout.LayoutParams(dp(54), dp(40))
        setOnClickListener { showMobileMenu() }
    }

    private fun showMobileMenu() {
        val dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        val canUseBackdropBlur = Build.VERSION.SDK_INT >= 31
        val menu = vertical(22).apply {
            gravity = Gravity.END
            setBackgroundColor(
                if (palette === Ui.dark) {
                    Color.argb(if (canUseBackdropBlur) 128 else 234, 24, 24, 27)
                } else {
                    Color.argb(if (canUseBackdropBlur) 128 else 246, 244, 244, 245)
                },
            )
            addView(
                horizontal().apply {
                    addView(
                        text(
                            if (english) "Settings" else "设置",
                            14f,
                            palette.primary,
                            true,
                        ).weight(),
                    )
                    addView(
                        Button(this@MainActivity).apply {
                            text = "×"
                            textSize = 24f
                            isAllCaps = false
                            minWidth = 0
                            minimumWidth = 0
                            minHeight = 0
                            minimumHeight = 0
                            setPadding(0, 0, 0, 0)
                            gravity = Gravity.CENTER
                            setTextColor(palette.text)
                            background = ColorDrawable(Color.TRANSPARENT)
                            contentDescription = "关闭设置"
                            setOnClickListener { dialog.dismiss() }
                        },
                        LinearLayout.LayoutParams(dp(44), dp(44)),
                    )
                }.matchWidth(),
            )
            addView(spacer(this@MainActivity, 22))

            fun action(label: String, onClick: () -> Unit) {
                addView(
                    Button(this@MainActivity).apply {
                        text = label
                        textSize = 16f
                        isAllCaps = false
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        setTextColor(palette.text)
                        background = ColorDrawable(Color.TRANSPARENT)
                        setPadding(0, 0, 0, 0)
                        minimumHeight = dp(54)
                        setOnClickListener {
                            dialog.dismiss()
                            onClick()
                        }
                    }.matchWidth(),
                )
            }

            action(if (english) "语言：中文" else "语言：EN") {
                preferences.language = if (english) "zh-CN" else "en"
                window.decorView.post { recreate() }
            }
            action(if (preferences.darkTheme) "主题：浅色" else "主题：夜间") {
                preferences.darkTheme = !preferences.darkTheme
                applyThemeColors()
                window.decorView.post { recreate() }
            }
            AppOrientationMode.entries.forEach { mode ->
                val marker = if (preferences.orientationMode == mode) "● " else "○ "
                action("${marker}屏幕方向：${mode.label}") {
                    applyOrientationMode(mode)
                }
            }
            action("服务器与 Go API") { showSetup(returnTo = screen) }
            action("Hugo 版本与动态 API") { showHugoApiSettings() }
            action(
                if (preferences.sensorsVisible) "温湿度数据：已显示" else "温湿度数据：已隐藏",
            ) {
                setSensorsVisible(!preferences.sensorsVisible)
            }
            if (!showingLogin) {
                action("界面外观") { showAppearanceSettings() }
            }
            action("版本 ${BuildConfig.VERSION_NAME} · 农棚动态") {
                showVersionInfoDialog()
            }
            if (screen != Screen.LOGIN && screen != Screen.REGISTER && !showingLogin) {
                action(if (english) "退出登录" else "退出当前账号") { requestLogout() }
            }
            addView(spacer(this@MainActivity, 24))
            addView(
                text(
                    "FARMHOME · v${BuildConfig.VERSION_NAME} · PRIVATE ACCESS",
                    9f,
                    palette.muted,
                    true,
                    Gravity.END,
                ).matchWidth(),
            )
        }
        dialog.setContentView(menu)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setDimAmount(if (canUseBackdropBlur) 0f else 0.16f)
        showThemedDialog(dialog, blurRadiusDp = 8)
    }

    private fun webSection(paddingDp: Number = 16): LinearLayout =
        vertical(paddingDp).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }

    private fun halfWidth(first: View, second: View): LinearLayout =
        horizontal().apply {
            addView(first.weight())
            addView(second.weight().margins(left = 8))
        }

    private fun hairline(topMarginDp: Number = 0, bottomMarginDp: Number = 0): View =
        View(this).apply {
            setBackgroundColor(palette.line)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1),
            ).apply {
                topMargin = dp(topMarginDp)
                bottomMargin = dp(bottomMarginDp)
            }
        }

    private fun verticalHairline(heightDp: Number): View =
        View(this).apply {
            setBackgroundColor(palette.line)
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(heightDp))
        }

    private fun statBox(label: String, value: TextView, unit: String): LinearLayout =
        vertical(15).apply {
            setBackgroundColor(Color.TRANSPARENT)
            minimumHeight = dp(104)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(text(label, 10f, palette.muted, true))
            val row = horizontal().margins(top = 10)
            row.addView(value)
            row.addView(text("  $unit", 10f, palette.muted).margins(left = 3, top = 9))
            addView(row.matchWidth())
        }

    private fun statGrid(vararg items: Triple<String, TextView, String>): LinearLayout =
        vertical().apply {
            addView(hairline())
            if (compactWidth) {
                items.forEachIndexed { index, (label, value, unit) ->
                    addView(statBox(label, value, unit).matchWidth())
                    if (index < items.lastIndex) addView(hairline())
                }
            } else {
                items.toList().chunked(2).forEachIndexed { rowIndex, rowItems ->
                    val row = horizontal()
                    row.addView(statBox(rowItems[0].first, rowItems[0].second, rowItems[0].third))
                    if (rowItems.size > 1) {
                        row.addView(verticalHairline(104))
                        row.addView(statBox(rowItems[1].first, rowItems[1].second, rowItems[1].third))
                    }
                    addView(row.matchWidth())
                    if (rowIndex < items.toList().chunked(2).lastIndex) addView(hairline())
                }
            }
        }

    private fun metric(label: String, value: TextView): LinearLayout =
        vertical().apply {
            addView(hairline(topMarginDp = 11))
            addView(
                horizontal().apply {
                    addView(text(label, 13f, palette.muted).weight())
                    addView(value)
                }.matchWidth().margins(top = 11, bottom = 11),
            )
        }.matchWidth()

    private fun numericInput(hint: String, palette: Palette): EditText =
        input(hint, palette, numeric = true)

    private fun topButton(label: String): Button = Button(this).apply {
        text = label
        textSize = 10f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(7), dp(5), dp(7), dp(5))
        setTextColor(palette.text)
        setTypeface(android.graphics.Typeface.create("sans", android.graphics.Typeface.BOLD))
        background = glassControlSurface(palette, 10)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dp(35),
        ).apply { setMargins(dp(5), 0, 0, 0) }
    }

    private fun navButton(label: String, active: Boolean, action: () -> Unit): LinearLayout =
        vertical().apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, dp(45), 1f).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
            addView(
                text(label, 12f, if (active) palette.primaryDark else palette.muted, true)
                    .wrapContentWidth(),
            )
            addView(
                View(this@MainActivity).apply {
                    setBackgroundColor(palette.primaryDark)
                    visibility = if (active) View.VISIBLE else View.INVISIBLE
                },
                LinearLayout.LayoutParams(dp(28), dp(2)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = dp(5)
                },
            )
            contentDescription = label
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun compactButton(label: String): Button = Button(this).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        minHeight = 0
        minimumHeight = 0
        setTextColor(palette.text)
        background = if (compactWidth) {
            phoneWebActionSurface(palette)
        } else {
            rounded(palette.secondary, 11, palette.line)
        }
        if (compactWidth) gravity = Gravity.START or Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
            setMargins(dp(2), 0, dp(2), 0)
        }
    }

    private fun sourceButton(
        label: String,
        active: Boolean,
        action: (() -> Unit)? = null,
    ): Button = Button(this).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        minHeight = 0
        minimumHeight = dp(40)
        setTextColor(
            if (compactWidth && active) palette.primaryDark else if (active) palette.buttonInk else palette.text,
        )
        background = if (compactWidth) {
            phoneWebActionSurface(palette)
        } else {
            selectableSurface(palette, active, 12)
        }
        if (action != null) setOnClickListener { action() }
    }

    private fun simpleSeekListener(onChanged: (Int) -> Unit) =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) onChanged(progress)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        }

    private fun animateMascot(image: ImageView, amplitudeDp: Number = 5) {
        val animator = ObjectAnimator.ofFloat(
            image,
            View.TRANSLATION_Y,
            0f,
            -dp(amplitudeDp).toFloat(),
            0f,
        ).apply {
            duration = 2_400L
            repeatCount = 1
            interpolator = AccelerateDecelerateInterpolator()
        }
        image.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                animator.start()
            }

            override fun onViewDetachedFromWindow(view: View) {
                animator.cancel()
            }
        })
        if (image.isAttachedToWindow) animator.start()
    }

    private fun confirm(message: String, action: () -> Unit) {
        showStyledMessageDialog(
            title = "请确认",
            message = message,
            positiveLabel = "确定",
            negativeLabel = "取消",
            onPositive = action,
        )
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun loginError(error: Throwable): String {
        if (error !is ApiException) return error.message ?: "登录失败"
        return when (error.statusCode) {
            401 -> if (english) "Incorrect username or password." else "用户名或密码错误"
            429 -> if (english) "Too many attempts. Try again later." else "登录尝试过于频繁，请稍后再试"
            else -> error.message ?: "登录失败"
        }
    }

    private fun <T> sensorIo(
        block: () -> T,
        success: (T) -> Unit,
        error: (Throwable) -> Unit,
    ) {
        worker.execute {
            try {
                val result = block()
                sensorHandler.post { success(result) }
            } catch (failure: Throwable) {
                sensorHandler.post { error(failure) }
            }
        }
    }

    private fun <T> io(
        block: () -> T,
        success: (T) -> Unit,
        error: (Throwable) -> Unit = { toast(it.message ?: "请求失败") },
    ) {
        worker.execute {
            try {
                val result = block()
                mainHandler.post { success(result) }
            } catch (failure: Throwable) {
                mainHandler.post { error(failure) }
            }
        }
    }

    companion object {
        const val ACTION_OPEN_DEVICE_CAMERA = "com.farmhome.app.OPEN_DEVICE_CAMERA"
        private const val NOTIFICATION_REQUEST = 1002
        private const val CAMERA_REQUEST = 1003
        private const val CHANNEL_ID = "farm_intrusion_alerts"
        private const val LOCAL_CHANNEL_ID = "farm_on_device_alerts"
        private const val SENSOR_REFRESH_MILLIS = 3_000L
        private val STORED_ALARM_PATTERN =
            Regex("""on-device-(\d+)-(\d+)p-(\d+)b""")
    }
}
