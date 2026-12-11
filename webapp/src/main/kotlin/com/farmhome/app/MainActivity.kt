package com.farmhome.app

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.AdapterView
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
import android.widget.Space
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.integration.android.IntentIntegrator
import com.google.zxing.integration.android.IntentResult
import java.util.Locale
import java.util.concurrent.Executors

/**
 * FarmHome 2 UI. The page tree follows the Go console's phone layouts and
 * components; the camera, inference, API and LAN-scanning implementations are
 * the existing FarmHome Android classes.
 */
class MainActivity : Activity() {
    private lateinit var preferences: Preferences
    private lateinit var api: ApiClient
    private val main = Handler(Looper.getMainLooper())
    private val sensors = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(4)

    private val palette: Palette get() = WebUi.palette(preferences.darkTheme)
    private val english: Boolean get() = preferences.language == "en"
    private var screen = Screen.ENTRY
    private var cameras: List<Camera> = emptyList()
    private var activeCamera: Camera? = null
    private var devices: List<DeviceSession> = emptyList()
    private var status: DetectionStatus? = null
    private var logs: List<AlertLog> = emptyList()
    private var sensorSnapshot: SensorSnapshot? = null
    private var sensorError = ""
    private var sensorLoading = false
    private var latestNews: AppNewsInfo? = null
    private var latestUpdate: AppUpdateInfo? = null
    private var directOnly = false
    private var phoneSource = false
    private var serverSource = false
    private var inferenceMode = InferenceMode.NONE
    private var inferenceNodes: Map<InferenceMode, InferenceNode> = mapOf(InferenceMode.CPU to InferenceNodeCatalog.cpu())
    private var currentStream: LivePreviewView? = null
    private var phonePreviewGeneration = 0
    private var monitorFrame: FrameLayout? = null
    private val localAlarmFiles = mutableListOf<java.io.File>()
    private var streamStatusView: TextView? = null
    private var monitorSourceButtons: Map<VideoSourceKind, TextView> = emptyMap()
    private var phoneLensButtons: Map<PhoneCameraLens, TextView> = emptyMap()
    private var orientationButtons: Map<AppOrientationMode, TextView> = emptyMap()
    private var ratioButtons: Map<VideoAspectRatio, TextView> = emptyMap()
    private var displaySummary: TextView? = null
    private var phoneLensGroup: LinearLayout? = null
    private var rosTopicAction: TextView? = null
    private var deleteSourceAction: TextView? = null
    private var polling = false
    private var pageGeneration = 0
    private var currentPageRoot: View? = null
    private var currentPageScreen: Screen? = null
    private val pageScrollPositions = mutableMapOf<Screen, Int>()
    private var dismissSettingsOverlay: (() -> Unit)? = null
    private var pendingAlarmExport: (() -> Unit)? = null
    private var deviceState = DeviceState()
    private var renderedLogsKey = ""
    private var monitorSourceSpinner: Spinner? = null
    private var monitorSourceList: List<Camera> = emptyList()
    private var restoringSourcePicker = false
    private var sourceScanButton: TextView? = null
    private var sourceScanProgress: ProgressBar? = null
    private var sourceScanStatus: TextView? = null
    private var inferenceScanButton: TextView? = null
    private var inferenceScanStatus: TextView? = null
    private var monitorReadout: TextView? = null
    private var monitorStatus: TextView? = null
    private var monitorConnection: TextView? = null
    private var monitorPersons: TextView? = null
    private var monitorDebounce: TextView? = null
    private var monitorLastCheck: TextView? = null
    private var monitorFps: TextView? = null
    private var monitorLatency: TextView? = null
    private var monitorFrames: TextView? = null
    private var monitorUptime: TextView? = null
    private var dashboardPersonCount: TextView? = null
    private var dashboardTodayAlerts: TextView? = null
    private var dashboardTotalAlerts: TextView? = null
    private var dashboardFps: TextView? = null
    private var dashboardAlertState: TextView? = null
    private var dashboardAlertTitle: TextView? = null
    private var dashboardAlertTime: TextView? = null
    private var dashboardLogsBox: LinearLayout? = null
    private var dashboardSensorBox: LinearLayout? = null
    private var heroTitle: TextView? = null
    private var heroSubtitle: TextView? = null
    private var monitorInferenceButtons: MutableMap<InferenceMode, TextView> = mutableMapOf()
    private var sensorPanel: SensorResourceView? = null
    private var streamStatusText = "等待摄像头信号"
    private var pendingQrFill: ((String) -> Unit)? = null
    private var apiContentChecking = false
    private var apiContentDialog: Dialog? = null

    private enum class Screen { ENTRY, LOGIN, REGISTER, HOME, MONITOR, DEVICES }

    private data class MonitorData(
        val cameras: List<Camera>,
        val directNodes: List<InferenceNode>,
        val remoteNodes: List<InferenceNode>,
    )

    private data class AlarmExportTarget(
        val localFile: java.io.File? = null,
        val remotePath: String = "",
        val fileName: String,
    )

    private data class DeviceState(
        val persons: Int = 0,
        val poultry: Int = 0,
        val consecutiveFrames: Int = 0,
        val requiredFrames: Int = 3,
        val fps: Double = 0.0,
        val latencyMs: Long = 0L,
        val framesAnalyzed: Long = 0L,
        val startedAtElapsed: Long = 0L,
        val online: Boolean = false,
    )

    private val sensorTick = object : Runnable {
        override fun run() {
            if (!sensorPolling()) return
            if (screen == Screen.HOME) loadSensors()
            sensors.postDelayed(this, SENSOR_INTERVAL_MS)
        }
    }

    private val statusTick = object : Runnable {
        override fun run() {
            if (!polling || screen != Screen.MONITOR) return
            refreshServerStatus()
            main.postDelayed(this, STATUS_INTERVAL_MS)
        }
    }

    private val apiContentTick = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            checkApiContent()
            main.postDelayed(this, API_CONTENT_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = (application as FarmApplication).preferences
        api = (application as FarmApplication).apiClient
        applyOrientation(preferences.orientationMode)
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        if (Build.VERSION.SDK_INT >= 23) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
        api.setUnauthorizedHandler {
            main.post {
                if (serverSource) {
                    showServerLogin("登录已失效，请重新登录")
                } else {
                    toast("登录已失效，本机巡检继续运行")
                }
            }
        }
        inferenceNodes = InferenceNodeCatalog.merge(
            preferences.directInferenceNodes(),
            emptyList(),
        )
        inferenceMode = resolveInference(null)
        directOnly = preferences.lanOnlyMode || preferences.phoneOnlyMode
        useDefaultPhoneSource()
        serverSource = !directOnly && api.hasSession()
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_REQUEST)
        }
        when {
            preferences.phoneOnlyMode || preferences.lanOnlyMode -> showDashboard()
            api.hasSession() -> verifySavedSession()
            else -> showEntry()
        }
        checkApiContent()
        main.postDelayed(apiContentTick, API_CONTENT_INTERVAL_MS)
        if (BuildConfig.DEBUG && intent?.getBooleanExtra(DEBUG_OPEN_SETTINGS, false) == true) {
            main.postDelayed({ showSettingsMenu() }, 450L)
        } else if (BuildConfig.DEBUG && intent?.getBooleanExtra(DEBUG_OPEN_VERSION, false) == true) {
            main.postDelayed({ showNewsAndVersion() }, 650L)
        }
    }

    override fun onDestroy() {
        sensors.removeCallbacksAndMessages(null)
        main.removeCallbacksAndMessages(null)
        polling = false
        currentStream?.stop()
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onPause() {
        currentStream?.pauseDeviceCamera()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        currentStream?.resumeDeviceCamera()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        main.postDelayed({
            if (!isFinishing && !isDestroyed) refreshCurrent()
        }, 80L)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (result?.contents != null) {
            pendingQrFill?.invoke(result.contents)
        } else if (result != null && resultCode == RESULT_OK && result.contents == null) {
            toast("已取消扫码")
        }
        pendingQrFill = null
        super.onActivityResult(requestCode, resultCode, data)
    }

    @Deprecated("Android back navigation")
    override fun onBackPressed() {
        dismissSettingsOverlay?.let { dismiss ->
            dismiss()
            return
        }
        when (screen) {
            Screen.HOME, Screen.ENTRY -> super.onBackPressed()
            Screen.LOGIN, Screen.REGISTER -> showEntry()
            Screen.MONITOR, Screen.DEVICES -> showDashboard()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION_REQUEST &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            if (currentStream != null) startPreview()
        } else if (requestCode == STORAGE_PERMISSION_REQUEST) {
            val action = pendingAlarmExport
            pendingAlarmExport = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                action?.invoke()
            } else {
                toast("未获得存储权限，无法导出到相册")
            }
        }
    }

    private fun verifySavedSession() {
        io(
            { api.me() },
            success = {
                serverSource = true
                directOnly = false
                useDefaultPhoneSource()
                showDashboard()
            },
            error = {
                api.clearSession()
                serverSource = false
                showEntry()
            },
        )
    }

    private fun showEntry() {
        stopMonitor()
        screen = Screen.ENTRY
        val p = palette
        val root = vertical().apply { background = WebUi.backdrop(this@MainActivity, p) }
        root.addView(
            WebUi.topbar(this, p, null, ::showSettingsMenu),
        )
        val stage = FrameLayout(this)
        stage.addView(
            View(this).apply { background = rounded(Color.TRANSPARENT, 999, p.glassHighlight) },
            FrameLayout.LayoutParams(dp(310), dp(310), Gravity.CENTER).apply { topMargin = dp(-58) },
        )
        stage.addView(
            View(this).apply { background = rounded(Color.TRANSPARENT, 999, p.line) },
            FrameLayout.LayoutParams(dp(252), dp(252), Gravity.CENTER).apply { topMargin = dp(-58) },
        )
        stage.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.farm_guardian_mark)
                scaleType = ImageView.ScaleType.FIT_CENTER
                alpha = preferences.illustrationOpacity
                contentDescription = "巴哥守望员"
            },
            FrameLayout.LayoutParams(dp(236), dp(236), Gravity.CENTER).apply { topMargin = dp(-58) },
        )
        val enter = vertical(12).apply {
            gravity = Gravity.CENTER
            background = gradient(
                intArrayOf(Color.argb(96, 255, 255, 255), Color.argb(42, 224, 238, 205)),
                999,
                strokeColor = p.glassHighlight,
            )
            addView(text("ENTER", 20f, p.text, true, Gravity.CENTER).matchWidth())
            addView(text(if (english) "Enter the farm" else "进入洛洛屋", 10f, p.muted, true, Gravity.CENTER).matchWidth().margins(top = 4))
            isClickable = true
            isFocusable = true
            setOnClickListener { showLogin(false) }
        }
        val entryColumn = vertical().apply {
            addView(enter.matchWidth())
            addView(
                text(
                    if (english) "Live view · Device status · Safety alerts" else "实时画面 · 设备状态 · 安全告警",
                    9f,
                    p.muted,
                    true,
                    Gravity.CENTER,
                ).matchWidth().margins(top = 12),
            )
        }
        stage.addView(
            entryColumn,
            FrameLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(48) },
        )
        root.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(
            text("FARMHOME · PRIVATE ACCESS", 10f, p.primary, true, Gravity.CENTER)
                .matchWidth().margins(18, 8, 18, 18),
        )
        setPage(root, animate = true)
    }

    private fun showLogin(register: Boolean, message: String = "") {
        stopMonitor()
        screen = if (register) Screen.REGISTER else Screen.LOGIN
        val p = palette
        val body = WebUi.content(this, 20, 18)
        body.addView(
            text(
                if (register) (if (english) "Create an account" else "创建洛洛屋账号") else (if (english) "Account verification" else "账号验证"),
                12f,
                p.primary,
                true,
            ),
        )
        body.addView(text(if (register) "加入巡看小队" else "欢迎回来", 30f, p.text, true).margins(top = 12))
        body.addView(
            text(
                if (register) "注册后会自动登录，可立即开始配置监控。" else "账号验证后进入实时监控台",
                13f,
                p.muted,
            ).margins(top = 7),
        )
        val switch = horizontal(0).apply { isClickable = true; setOnClickListener { showLogin(false) } }
        val loginTab = tabText("登录", !register) { showLogin(false) }.weight()
        val registerTab = tabText("注册", register) { showLogin(true) }.weight()
        switch.addView(loginTab)
        switch.addView(registerTab)
        body.addView(switch.matchWidth().margins(top = 24, bottom = 12))

        val usernameField = WebUi.field(this, p, if (english) "Username" else "用户名", if (english) "Enter username" else "请输入用户名")
        val passwordField = WebUi.field(this, p, if (english) "Password" else "密码", if (english) "Enter password" else "请输入密码", password = true)
        val deviceField = if (register) null else WebUi.field(
            this,
            p,
            if (english) "Device name · optional" else "设备名称 · 选填",
            if (english) "For example: gate tablet" else "例如：门卫平板",
            value = preferences.deviceName,
        )
        val confirmField = if (register) WebUi.field(
            this,
            p,
            if (english) "Confirm password" else "确认密码",
            if (english) "Enter password again" else "再次输入密码",
            password = true,
        ) else null
        val error = text(message, 12f, p.danger).margins(top = 8)
        body.addView(usernameField.first.matchWidth().margins(top = 6))
        body.addView(passwordField.first.matchWidth().margins(top = 16))
        deviceField?.let { body.addView(it.first.matchWidth().margins(top = 16)) }
        confirmField?.let { body.addView(it.first.matchWidth().margins(top = 16)) }
        body.addView(
            text(
                if (register) "密码至少 8 个字符。" else "设备名称用于在登录设备列表中区分终端。",
                10f,
                p.muted,
            ).margins(top = 10),
        )
        body.addView(error.matchWidth())
        lateinit var submit: TextView
        submit = WebUi.button(
            this,
            p,
            if (register) (if (english) "Register and sign in" else "注册并登录") else (if (english) "Sign in" else "登录监控台"),
            onClick = {
                val username = usernameField.second.text.toString().trim()
                val secret = passwordField.second.text.toString()
                val confirm = confirmField?.second?.text?.toString().orEmpty()
                if (username.isBlank() || secret.isBlank()) {
                    error.text = "请输入用户名和密码"
                } else if (register && secret != confirm) {
                    error.text = "两次输入的密码不一致"
                } else if (api.baseUrl.isBlank()) {
                    error.text = "请先在设置中配置 Go 服务地址"
                } else {
                    submit.isEnabled = false
                    submit.text = "正在连接..."
                    val deviceName = deviceField?.second?.text?.toString().orEmpty()
                    io(
                        { if (register) api.register(username, secret, deviceName) else api.login(username, secret, deviceName) },
                        success = {
                            serverSource = true
                            directOnly = false
                            preferences.lanOnlyMode = false
                            preferences.phoneOnlyMode = false
                            useDefaultPhoneSource()
                            showDashboard()
                        },
                        error = {
                            submit.isEnabled = true
                            submit.text = if (register) "注册并登录" else "登录监控台"
                            error.text = readableError(it)
                        },
                    )
                }
            },
        )
        body.addView(submit.matchWidth().margins(top = 18))

        body.addView(text("无需账号也可直接巡检", 10f, p.muted, true).margins(top = 28))
        body.addView(WebUi.quietAction(this, p, "进入手机本机巡检") { enterPhoneMode() }.matchWidth().margins(top = 8))
        body.addView(WebUi.quietAction(this, p, "同网段 IP / ROS") { showDirectSourceDialog() }.matchWidth().margins(top = 8))
        body.addView(WebUi.quietAction(this, p, "服务器设置") { showServerDialog() }.matchWidth().margins(top = 8))
        body.addView(text("巴哥守望员 · 正在巡看小院", 10f, p.muted, gravity = Gravity.CENTER).matchWidth().margins(top = 22))

        val root = WebUi.page(this, p, null, body, null, ::showSettingsMenu) { page -> navigate(page) }
        setPage(root)
    }

    private fun tabText(label: String, active: Boolean, onClick: () -> Unit): TextView =
        text(label, 13f, if (active) palette.primaryDark else palette.muted, true, Gravity.CENTER).apply {
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = phoneWebActionSurface(palette)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun showServerLogin(message: String) {
        directOnly = false
        serverSource = false
        showLogin(false, message)
    }

    /**
     * Every app launch starts on the local camera. A saved IP/ROS source is
     * intentionally not restored here; it becomes active only after an
     * explicit source choice, including a choice made from scan results.
     */
    private fun useDefaultPhoneSource() {
        phoneSource = VideoSourcePolicy.startsWithPhoneSource()
        activeCamera = null
    }

    private fun enterPhoneMode() {
        directOnly = true
        serverSource = false
        useDefaultPhoneSource()
        preferences.phoneOnlyMode = true
        preferences.lanOnlyMode = false
        inferenceMode = resolveInference(preferences.phoneInferenceMode)
        showDashboard()
    }

    private fun navigate(page: WebPage) {
        when (page) {
            WebPage.HOME -> showDashboard()
            WebPage.MONITOR -> showMonitor()
            WebPage.DEVICES -> showDevices()
        }
    }

    private fun showDashboard() {
        stopMonitor()
        screen = Screen.HOME
        val p = palette
        val body = WebUi.content(this, 10, 18)
        val alertState = text("巡检正常", 11f, p.primary, true)
        val alertTitle = text("暂未发现闯入", 19f, p.text, true)
        val alertTime = text("系统正在持续检测洛洛屋区域", 12f, p.muted)
        dashboardAlertState = alertState
        dashboardAlertTitle = alertTitle
        dashboardAlertTime = alertTime

        val title = text(latestNews?.title?.ifBlank { null } ?: "我是小洛洛，与你相伴每一天 🐕。", 36f, p.text, true).apply {
            setLineSpacing(0f, 1.03f)
            letterSpacing = -0.025f
        }
        val subtitle = text(latestNews?.news?.ifBlank { null } ?: "打开画面、切换设备、查看告警。复杂的连接与识别，都安静地留在幕后。", 13f, p.muted).apply {
            setLineSpacing(0f, 1.5f)
        }
        heroTitle = title
        heroSubtitle = subtitle
        body.addView(title.matchWidth().margins(top = 4))
        body.addView(subtitle.matchWidth().margins(top = 12))
        val visual = FrameLayout(this)
        visual.addView(
            View(this).apply { background = rounded(Color.TRANSPARENT, 999, p.glassHighlight) },
            FrameLayout.LayoutParams(dp(304), dp(304), Gravity.CENTER),
        )
        visual.addView(
            View(this).apply { background = rounded(Color.TRANSPARENT, 999, p.line) },
            FrameLayout.LayoutParams(dp(254), dp(254), Gravity.CENTER),
        )
        visual.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.farm_guardian_mark)
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = glassSurface(p, 999)
                clipToOutline = true
            },
            FrameLayout.LayoutParams(dp(232), dp(232), Gravity.CENTER),
        )
        visual.addView(
            vertical().apply {
                addView(text("巴哥守望员", 10f, p.primary, true))
                addView(text("每一座洛洛屋，都有人帮你看守。", 14f, p.text, true).margins(top = 5))
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(dp(22), 0, dp(22), dp(18))
            },
        )
        body.addView(visual.matchWidth().margins(top = 20), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(318)))

        val sensorContainer = vertical()
        dashboardSensorBox = sensorContainer
        body.addView(sensorContainer.matchWidth().margins(top = 18))

        val stats = WebUi.card(this, p, 0)
        stats.addView(
            vertical().apply {
                addView(text("今日巡检数据", 16f, p.text, true))
                addView(text("统计随检测帧实时更新", 9f, p.muted).margins(top = 2))
            }.matchWidth(),
        )
        fun statCard(label: String, unit: String): Pair<LinearLayout, TextView> {
            val value = text("0", 20f, p.text, true).apply {
                typeface = Typeface.create("sans", Typeface.BOLD)
            }
            val card = vertical(8).apply {
                minimumHeight = dp(62)
                background = phoneWebActionSurface(p)
                addView(text(label, 9f, p.muted, true))
                addView(
                    horizontal().apply {
                        addView(value)
                        addView(text(unit, 9f, p.muted).margins(left = 3, bottom = 3))
                    }.margins(top = 4),
                )
            }
            return card to value
        }
        val personStat = statCard("当前人员", "人")
        val todayStat = statCard("今日闯入", "次")
        val totalStat = statCard("累计告警", "次")
        val fpsStat = statCard("分析帧率", "FPS")
        dashboardPersonCount = personStat.second
        dashboardTodayAlerts = todayStat.second
        dashboardTotalAlerts = totalStat.second
        dashboardFps = fpsStat.second
        val statsGrid = vertical()
        listOf(
            listOf(personStat.first, todayStat.first),
            listOf(totalStat.first, fpsStat.first),
        ).forEachIndexed { rowIndex, rowCards ->
            val row = horizontal()
            rowCards.forEachIndexed { columnIndex, card ->
                row.addView(
                    card,
                    LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                        setMargins(
                            dp(if (columnIndex == 0) 0 else 5),
                            0,
                            dp(if (columnIndex == 0) 5 else 0),
                            dp(if (rowIndex == 0) 4 else 0),
                        )
                    },
                )
            }
            statsGrid.addView(row.matchWidth())
        }
        stats.addView(statsGrid.matchWidth().margins(top = 7))
        body.addView(stats.matchWidth().margins(top = 12))
        renderStatsSummary()

        val alert = WebUi.card(this, p, 16)
        alert.addView(horizontal().apply { addView(text("最近一次事件", 10f, p.muted, true).weight()); addView(alertState) }.matchWidth())
        alert.addView(alertTitle.margins(top = 17))
        alert.addView(alertTime.margins(top = 7))
        body.addView(alert.matchWidth().margins(top = 12))

        val logsCard = WebUi.card(this, p, 16)
        logsCard.addView(
            WebUi.sectionTitle(
                this,
                p,
                "告警日志",
                "点击记录可查看触发时的现场截图",
                WebUi.ghostButton(this, p, "查看全部") { showAllLogs() },
            ).matchWidth(),
        )
        val logsBox = vertical().margins(top = 8)
        dashboardLogsBox = logsBox
        logsCard.addView(logsBox)
        body.addView(logsCard.matchWidth().margins(top = 12))

        val alerts = WebUi.card(this, p, 16)
        alerts.addView(WebUi.sectionTitle(this, p, "告警提醒", "提醒设置保存在当前 Android 设备").matchWidth())
        alerts.addView(WebUi.toggle(this, p, "声音报警", preferences.soundAlerts) { preferences.soundAlerts = it }.margins(top = 10))
        alerts.addView(WebUi.toggle(this, p, "系统通知", preferences.notifications) { preferences.notifications = it }.margins(top = 4))
        body.addView(alerts.matchWidth().margins(top = 12))

        val root = WebUi.page(
            this,
            p,
            WebPage.HOME,
            body,
            currentHeaderLabel(),
            ::showSettingsMenu,
        ) { page -> navigate(page) }
        setPage(root)
        renderLogs()
        renderSensors()
        loadHomeData()
        startSensorPolling()
    }

    private fun showMonitor() {
        stopMonitor()
        screen = Screen.MONITOR
        val p = palette
        val body = WebUi.content(this, 8, 16)
        val pageTitle = text(latestNews?.subtitle?.ifBlank { null } ?: "看清每一个异常瞬间。", 28f, p.text, true)
        val pageSubtitle = text(latestNews?.subnews?.ifBlank { null } ?: "不是我想要的。", 12f, p.muted)
        body.addView(text("1 号洛洛屋 · 实时监控", 11f, p.primary, true))
        body.addView(pageTitle.matchWidth().margins(top = 10))
        body.addView(pageSubtitle.matchWidth().margins(top = 6))
        body.addView(
            horizontal().apply {
                setPadding(0, dp(8), 0, dp(8))
                addView(WebUi.dot(this@MainActivity, p.primary), LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(7) })
                streamStatusView = text(streamStatusText, 11f, p.muted, true)
                monitorConnection = streamStatusView!!.weight()
                addView(monitorConnection)
            }.matchWidth().margins(top = 6),
        )

        val viewer = WebUi.card(this, p, 0).apply { setBackgroundColor(Color.TRANSPARENT) }
        viewer.addView(
            horizontal().apply {
                setPadding(dp(14), dp(14), dp(14), dp(8))
                addView(
                    vertical().apply {
                        addView(text("实时监控画面", 18f, p.text, true))
                        addView(text("拖动、缩放并查看实时检测", 10f, p.muted).margins(top = 4))
                    }.weight(),
                )
                addView(WebUi.toggle(this@MainActivity, p, "传感", preferences.sensorsVisible) { setSensorsVisible(it) })
            }.matchWidth(),
        )
        currentStream = LivePreviewView(this).apply {
            background = rounded(Color.rgb(15, 24, 18), 0)
            clipToOutline = true
            contentDescription = "点击放大监控画面"
            isClickable = true
            setOnClickListener { showFullscreen() }
        }
        val frame = FrameLayout(this).apply {
            monitorFrame = this
            background = rounded(Color.rgb(15, 24, 18), 0)
            clipToOutline = true
            addView(currentStream, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            monitorReadout = text("temp: --\nhum:  --\nsim:  --:--:--", 9f, Color.rgb(193, 225, 157), true, Gravity.END).apply {
                typeface = Typeface.MONOSPACE
                setLineSpacing(0f, 1.16f)
                visibility = if (preferences.sensorsVisible) View.VISIBLE else View.GONE
            }
            addView(
                monitorReadout,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(46), dp(12), 0) },
            )
            val bottomScrim = View(this@MainActivity).apply {
                background = gradient(
                    intArrayOf(Color.TRANSPARENT, Color.argb(196, 5, 10, 7)),
                    0,
                    orientation = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                )
            }
            addView(bottomScrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(74), Gravity.BOTTOM))
            val settingsScrim = View(this@MainActivity).apply {
                background = gradient(
                    intArrayOf(Color.TRANSPARENT, Color.argb(222, 5, 10, 7)),
                    0,
                    orientation = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                )
                visibility = View.GONE
            }
            addView(settingsScrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(154), Gravity.BOTTOM))

            val confidenceLabel = text(
                String.format(Locale.US, "置信度 %.2f", preferences.onDeviceConfidence),
                8.5f,
                Color.WHITE,
            )
            val confidenceSlider = SeekBar(this@MainActivity).apply {
                max = 85
                progress = ((preferences.onDeviceConfidence * 100).toInt() - 10).coerceIn(0, 85)
                splitTrack = false
                progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(190, 220, 165))
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                setOnSeekBarChangeListener(simpleSeek { value ->
                    val next = (value + 10) / 100f
                    preferences.onDeviceConfidence = next
                    confidenceLabel.text = String.format(Locale.US, "置信度 %.2f", next)
                    currentStream?.updateDeviceSettings(
                        next,
                        preferences.onDeviceDebounceFrames,
                        preferences.onDeviceCooldownSeconds * 1000L,
                    )
                })
            }
            val debounceLabel = text(
                "连续 ${preferences.onDeviceDebounceFrames}帧",
                8.5f,
                Color.WHITE,
            )
            val debounceSlider = SeekBar(this@MainActivity).apply {
                max = 9
                progress = preferences.onDeviceDebounceFrames - 1
                splitTrack = false
                progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(190, 220, 165))
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                setOnSeekBarChangeListener(simpleSeek { value ->
                    val frames = value + 1
                    preferences.onDeviceDebounceFrames = frames
                    debounceLabel.text = "连续 ${frames}帧"
                    currentStream?.updateDeviceSettings(
                        preferences.onDeviceConfidence,
                        frames,
                        preferences.onDeviceCooldownSeconds * 1000L,
                    )
                })
            }
            fun parameterRow(label: TextView, slider: SeekBar): LinearLayout =
                horizontal().apply {
                    addView(label, LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT))
                    addView(slider, LinearLayout.LayoutParams(0, dp(28), 1f))
                }
            val settingsPanel = vertical().apply {
                visibility = View.GONE
                addView(parameterRow(confidenceLabel, confidenceSlider).matchWidth())
                addView(parameterRow(debounceLabel, debounceSlider).matchWidth())
            }
            addView(
                settingsPanel,
                FrameLayout.LayoutParams(dp(246), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                    setMargins(dp(16), 0, 0, dp(42))
                },
            )

            val settingsToggle = text("检测设置", 9f, Color.WHITE, false, Gravity.START).apply {
                alpha = 0.82f
                setPadding(dp(2), dp(8), dp(8), dp(8))
                background = ColorDrawable(Color.TRANSPARENT)
                isClickable = true
                isFocusable = true
                contentDescription = "展开检测设置"
                setOnClickListener {
                    val opening = settingsPanel.visibility != View.VISIBLE
                    settingsPanel.visibility = if (opening) View.VISIBLE else View.GONE
                    settingsScrim.visibility = if (opening) View.VISIBLE else View.GONE
                    alpha = if (opening) 1f else 0.82f
                }
            }
            addView(
                settingsToggle,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40), Gravity.BOTTOM or Gravity.START).apply {
                    setMargins(dp(14), 0, 0, dp(5))
                },
            )

            val fullscreenButton = FrameLayout(this@MainActivity).apply {
                background = ColorDrawable(Color.TRANSPARENT)
                contentDescription = "全屏查看"
                isClickable = true
                isFocusable = true
                setOnClickListener { showFullscreen() }
                addView(
                    FullscreenGlyph(this@MainActivity),
                    FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER),
                )
            }
            addView(
                fullscreenButton,
                FrameLayout.LayoutParams(dp(44), dp(44), Gravity.BOTTOM or Gravity.END).apply {
                    setMargins(0, 0, dp(8), dp(3))
                },
            )
        }
        viewer.addView(
            frame,
            monitorPreviewLayoutParams().apply { setMargins(dp(8), dp(6), dp(8), 0) },
        )
        viewer.addView(text(streamStatusText, 11f, p.muted).matchWidth().margins(12, 9, 12, 0))
        viewer.addView(
            horizontal(0).apply {
                addView(WebUi.ghostButton(this@MainActivity, p, "重置画面") { currentStream?.resetTransform() }.weight())
                addView(WebUi.ghostButton(this@MainActivity, p, "切换填充") { currentStream?.toggleFit() }.weight())
                addView(WebUi.ghostButton(this@MainActivity, p, "旋转 90°") { currentStream?.rotate() }.weight())
                addView(WebUi.ghostButton(this@MainActivity, p, "水平镜像") { currentStream?.mirror() }.weight())
                addView(WebUi.ghostButton(this@MainActivity, p, "全屏") { showFullscreen() }.weight())
            }.matchWidth().margins(bottom = 4),
        )
        body.addView(viewer.matchWidth().margins(top = 8))

        val sources = WebUi.card(this, p, 14)
        val scanButton = WebUi.ghostButton(this, p, "扫描") { scanSources() }
        sourceScanButton = scanButton
        val sourceActions = horizontal().apply {
            addView(scanButton)
            addView(WebUi.ghostButton(this@MainActivity, p, "添加") { showAddSourceDialog() }.margins(left = 2))
        }
        sources.addView(
            WebUi.sectionTitle(
                this,
                p,
                "视频源",
                "手机、IP 摄像头与 PC ROS 独立切换",
                sourceActions,
            ).matchWidth(),
        )
        val sourceKinds = horizontal(6)
        val sourceButtons = linkedMapOf<VideoSourceKind, TextView>()
        VideoSourceKind.entries.forEach { kind ->
            val button = videoChoice(
                label = when (kind) {
                    VideoSourceKind.PHONE -> "本地摄像头"
                    VideoSourceKind.IP -> "IP 摄像头"
                    VideoSourceKind.ROS -> "PC ROS"
                },
                active = false,
            ) { chooseVideoKind(kind) }
            sourceButtons[kind] = button
            sourceKinds.addView(button.weight())
        }
        monitorSourceButtons = sourceButtons
        sources.addView(sourceKinds.matchWidth().margins(top = 12))

        val lensGroup = vertical().margins(top = 10)
        lensGroup.addView(text("手机镜头", 11f, p.muted, true))
        val lensChoices = horizontal(6)
        val lenses = linkedMapOf<PhoneCameraLens, TextView>()
        PhoneCameraLens.entries.forEach { lens ->
            val choice = videoChoice(lens.label + "镜头", preferences.phoneCameraLens == lens) {
                selectPhoneLens(lens)
            }
            lenses[lens] = choice
            lensChoices.addView(choice.weight())
        }
        lensGroup.addView(lensChoices.matchWidth().margins(top = 5))
        phoneLensButtons = lenses
        phoneLensGroup = lensGroup
        sources.addView(lensGroup.matchWidth())

        monitorSourceList = visibleCameras()
        val sourcePicker = Spinner(this).apply {
            prompt = "选择视频源"
            contentDescription = "选择视频源"
            minimumHeight = dp(44)
            background = phoneWebActionSurface(p)
            setPopupBackgroundDrawable(WebUi.dropdownFrostSurface(this@MainActivity, p))
        }
        monitorSourceSpinner = sourcePicker
        sourcePicker.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val key = visibleSourceChoices().getOrNull(position)?.first ?: return
                if (!VideoSourcePolicy.shouldApplySourceSelection(
                        restoring = restoringSourcePicker,
                        selectedKey = key,
                        activeKey = activeSourceKey(),
                    )
                ) {
                    return
                }
                chooseSource(key)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        sources.addView(sourcePicker.matchWidth().margins(top = 12))
        val display = vertical().margins(top = 12)
        displaySummary = text(videoDisplaySummary(), 10f, p.primary, true)
        display.addView(displaySummary)
        display.addView(text("屏幕方向", 11f, p.muted, true).margins(top = 8))
        val orientationRow = horizontal(6)
        val orientations = linkedMapOf<AppOrientationMode, TextView>()
        AppOrientationMode.entries.forEach { mode ->
            val choice = videoChoice(mode.label, preferences.orientationMode == mode) {
                setVideoOrientation(mode)
            }
            orientations[mode] = choice
            orientationRow.addView(choice.weight())
        }
        display.addView(orientationRow.matchWidth().margins(top = 5))
        display.addView(text("画面比例", 11f, p.muted, true).margins(top = 8))
        val ratioRow = horizontal(6)
        val ratios = linkedMapOf<VideoAspectRatio, TextView>()
        VideoAspectRatio.entries.forEach { ratio ->
            val choice = videoChoice(ratio.label, preferences.videoAspectRatio == ratio) {
                setVideoRatio(ratio)
            }
            ratios[ratio] = choice
            ratioRow.addView(choice.weight())
        }
        display.addView(ratioRow.matchWidth().margins(top = 5))
        orientationButtons = orientations
        ratioButtons = ratios
        sources.addView(display.matchWidth())
        renderVideoSourceControls()
        val scanProgress = ProgressBar(this).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        sourceScanProgress = scanProgress
        sources.addView(
            scanProgress,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)).apply { topMargin = dp(7) },
        )
        val scanStatus = text("", 10f, p.muted).apply { visibility = View.GONE }
        sourceScanStatus = scanStatus
        sources.addView(scanStatus.matchWidth().margins(top = 6))
        refreshSourcePicker()
        val sourceActionRow = horizontal()
        val rosAction = WebUi.ghostButton(this@MainActivity, p, "ROS 话题") {
            activeCamera?.takeIf { it.isRos }?.let(::showRosTopics)
        }
        val deleteAction = WebUi.ghostButton(this@MainActivity, p, "删除当前视频源") {
            activeCamera?.let(::confirmDeleteCamera)
        }
        rosTopicAction = rosAction
        deleteSourceAction = deleteAction
        sourceActionRow.addView(rosAction.weight())
        sourceActionRow.addView(deleteAction.weight())
        sources.addView(sourceActionRow.matchWidth())
        renderVideoSourceControls()
        body.addView(sources.matchWidth().margins(top = 12))

        val inference = WebUi.card(this, p, 14)
        inference.addView(
            WebUi.sectionTitle(
                this,
                p,
                "推理节点",
                "CPU、NPU 与 GPU 独立配置，视频源不接管推理",
                WebUi.ghostButton(this, p, "配置节点") { showInferenceNodeDialog() },
            ).matchWidth(),
        )
        val inferenceButtons = horizontal(8)
        inferenceInferenceButtons(inferenceButtons)
        inference.addView(inferenceButtons.matchWidth().margins(top = 12))
        inference.addView(
            text(InferenceNodeCatalog.availabilitySummary(inferenceNodes), 10f, p.muted)
                .matchWidth().margins(top = 8),
        )
        val inferenceScan = WebUi.ghostButton(this, p, "扫描同网段 NPU / GPU") {
            scanInferenceNodes()
        }
        inferenceScanButton = inferenceScan
        inference.addView(inferenceScan.matchWidth().margins(top = 4))
        inferenceScanStatus = text("", 10f, p.muted).apply { visibility = View.GONE }
        inference.addView(inferenceScanStatus!!.matchWidth().margins(top = 4))
        body.addView(inference.matchWidth().margins(top = 12))

        val live = WebUi.card(this, p, 14)
        live.addView(WebUi.sectionTitle(this, p, "实时数据", "最近一帧检测结果").matchWidth())
        monitorPersons = text("0 人", 13f, p.text, true)
        monitorStatus = text("巡检正常", 13f, p.primary, true)
        monitorDebounce = text("0 / 3 帧", 13f, p.text, true)
        monitorLastCheck = text("--", 13f, p.text, true)
        monitorFps = text("0.0 FPS", 13f, p.text, true)
        monitorLatency = text("-- ms", 13f, p.text, true)
        monitorFrames = text("0", 13f, p.text, true)
        monitorUptime = text("--", 13f, p.text, true)
        live.addView(WebUi.valueRow(this, p, "当前人数", monitorPersons!!))
        live.addView(WebUi.valueRow(this, p, "告警状态", monitorStatus!!))
        live.addView(WebUi.valueRow(this, p, "连续检出", monitorDebounce!!))
        live.addView(WebUi.valueRow(this, p, "最近检测", monitorLastCheck!!))
        live.addView(WebUi.valueRow(this, p, "分析帧率", monitorFps!!))
        live.addView(WebUi.valueRow(this, p, "单帧耗时", monitorLatency!!))
        live.addView(WebUi.valueRow(this, p, "累计分析帧", monitorFrames!!))
        live.addView(WebUi.valueRow(this, p, "运行时长", monitorUptime!!, last = true))
        body.addView(live.matchWidth().margins(top = 12))

        val root = WebUi.page(
            this,
            p,
            WebPage.MONITOR,
            body,
            currentHeaderLabel(),
            ::showSettingsMenu,
        ) { page -> navigate(page) }
        setPage(root)
        renderInferenceButtons()
        startPreview()
        loadMonitorData()
    }

    private fun showDevices() {
        stopMonitor()
        screen = Screen.DEVICES
        val p = palette
        val body = WebUi.content(this, 10, 18)
        body.addView(text("账号与访问", 11f, p.primary, true))
        body.addView(text("登录设备", 31f, p.text, true).margins(top = 10))
        body.addView(
            text("同一账号可在多台手机、平板或电脑上同时查看监控。撤销会话后，该设备需要重新登录。", 13f, p.muted)
                .matchWidth().margins(top = 7),
        )
        val count = WebUi.pill(this, p, if (serverSource) "正在加载..." else "本机巡检")
        body.addView(count.wrapContentWidth().margins(top = 16))
        val listBox = vertical()
        body.addView(listBox.matchWidth().margins(top = 18))
        val security = WebUi.card(this, p, 16)
        security.addView(text("会话安全", 18f, p.text, true))
        security.addView(text("登录凭证保存在 HttpOnly Cookie 中，连续登录失败会触发短时限制。", 12f, p.muted).margins(top = 7))
        body.addView(security.matchWidth().margins(top = 14))
        if (serverSource) {
            body.addView(WebUi.button(this, p, "退出登录", false) { requestLogout() }.matchWidth().margins(top = 14))
        }
        val root = WebUi.page(
            this,
            p,
            WebPage.DEVICES,
            body,
            currentHeaderLabel("本机巡检"),
            ::showSettingsMenu,
        ) { page -> navigate(page) }
        setPage(root)
        if (serverSource) {
            io(
                { api.devices() },
                success = {
                    devices = it
                    count.removeAllViews()
                    count.addView(WebUi.dot(this@MainActivity, p.primary), LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(7) })
                    count.addView(text("${it.size} 台设备在线", 10f, p.primary, true))
                    renderDevices(listBox)
                },
                error = { toast(readableError(it)) },
            )
        } else {
            listBox.addView(
                WebUi.card(this, p, 16).apply {
                    addView(text("本机巡检模式", 18f, p.text, true))
                    addView(text("当前未连接 Go 服务。手机相机、局域网 IP/ROS 视频与手机 CPU 推理仍可使用。", 12f, p.muted).margins(top = 7))
                }.matchWidth(),
            )
        }
    }

    private fun renderDevices(container: LinearLayout) {
        container.removeAllViews()
        val p = palette
        if (devices.isEmpty()) {
            container.addView(text("暂无其他登录设备。", 12f, p.muted))
            return
        }
        devices.forEach { device ->
            val card = WebUi.card(this, p, 14)
            card.addView(
                horizontal().apply {
                    addView(
                        vertical().apply {
                            addView(text(device.name.ifBlank { device.ip }, 16f, p.text, true))
                            addView(text("${device.ip} · ${device.lastSeenAt}", 10f, p.muted).margins(top = 5))
                        }.weight(),
                    )
                    if (device.current) cardPill("当前设备")
                }.matchWidth(),
            )
            card.addView(text("登录于 ${device.createdAt}", 10f, p.muted).margins(top = 9))
            if (!device.current) {
                card.addView(
                    WebUi.ghostButton(this, p, "撤销此设备") {
                        io(
                            { api.revokeDevice(device.id) },
                            success = {
                                toast("设备会话已撤销")
                                showDevices()
                            },
                            error = { toast(readableError(it)) },
                        )
                    }.matchWidth().margins(top = 8),
                )
            }
            container.addView(card.matchWidth().margins(top = 10))
        }
    }

    private fun cardPill(label: String): TextView =
        text(label, 9f, palette.primary, true).apply {
            setPadding(0, dp(4), 0, dp(4))
            background = ColorDrawable(Color.TRANSPARENT)
        }

    private fun selectedSourceKind(): VideoSourceKind =
        if (phoneSource || activeCamera == null) {
            VideoSourceKind.PHONE
        } else {
            VideoSourceKind.forCamera(activeCamera)
        }

    private fun chooseVideoKind(kind: VideoSourceKind) {
        if (kind == VideoSourceKind.PHONE) {
            chooseSource(SOURCE_PHONE)
            return
        }
        val next = VideoSourcePolicy.firstCamera(
            visibleCameras(),
            kind,
            preferences.selectedCameraId,
        )
        if (next == null) {
            showAddSourceDialog(
                initialMode = if (kind == VideoSourceKind.ROS) "ros" else "mjpeg",
            )
            return
        }
        chooseSource(SOURCE_CAMERA_PREFIX + next.id)
    }

    private fun videoChoice(
        label: String,
        active: Boolean,
        onClick: () -> Unit,
    ): TextView = text(
        label,
        11f,
        if (active) palette.primaryDark else palette.text,
        true,
        Gravity.CENTER,
    ).apply {
        minHeight = dp(40)
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = phoneWebActionSurface(palette)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun selectPhoneLens(lens: PhoneCameraLens) {
        if (phoneSource && preferences.phoneCameraLens == lens) return
        currentStream?.stop()
        preferences.phoneCameraLens = lens
        chooseSource(SOURCE_PHONE)
        renderVideoSourceControls()
    }

    private fun setVideoOrientation(mode: AppOrientationMode) {
        preferences.orientationMode = mode
        applyOrientation(mode)
        renderVideoSourceControls()
        resizeMonitorPreview()
    }

    private fun setVideoRatio(ratio: VideoAspectRatio) {
        preferences.videoAspectRatio = ratio
        renderVideoSourceControls()
        resizeMonitorPreview()
    }

    private fun renderVideoSourceControls() {
        val selected = selectedSourceKind()
        monitorSourceButtons.forEach { (kind, button) ->
            val active = kind == selected
            button.setTextColor(if (active) palette.primaryDark else palette.text)
            button.background = phoneWebActionSurface(palette)
        }
        phoneLensGroup?.visibility =
            if (selected == VideoSourceKind.PHONE) View.VISIBLE else View.GONE
        val cameraSelected = !phoneSource && activeCamera != null
        rosTopicAction?.visibility =
            if (cameraSelected && activeCamera?.isRos == true) View.VISIBLE else View.GONE
        deleteSourceAction?.visibility =
            if (cameraSelected) View.VISIBLE else View.GONE
        phoneLensButtons.forEach { (lens, button) ->
            val active = preferences.phoneCameraLens == lens
            button.setTextColor(if (active) palette.primaryDark else palette.text)
            button.background = phoneWebActionSurface(palette)
        }
        orientationButtons.forEach { (mode, button) ->
            val active = preferences.orientationMode == mode
            button.setTextColor(if (active) palette.primaryDark else palette.text)
            button.background = phoneWebActionSurface(palette)
        }
        ratioButtons.forEach { (ratio, button) ->
            val active = preferences.videoAspectRatio == ratio
            button.setTextColor(if (active) palette.primaryDark else palette.text)
            button.background = phoneWebActionSurface(palette)
        }
        displaySummary?.text = videoDisplaySummary()
    }

    private fun videoDisplaySummary(): String =
        "${preferences.videoAspectRatio.label} · ${preferences.orientationMode.label} · ${preferences.phoneCameraLens.label}镜头"

    private fun resizeMonitorPreview() {
        monitorFrame?.let { frame ->
            frame.layoutParams = monitorPreviewLayoutParams()
            frame.requestLayout()
            (frame.parent as? View)?.requestLayout()
        }
    }

    private fun chooseSource(key: String) {
        currentStream?.stop()
        phonePreviewGeneration++
        polling = false
        if (key == SOURCE_PHONE) {
            phoneSource = true
            activeCamera = null
            inferenceMode = resolveInference(preferences.phoneInferenceMode)
            preferences.phoneOnlyMode = directOnly && !serverSource
            preferences.lanOnlyMode = false
        } else if (key.startsWith(SOURCE_CAMERA_PREFIX)) {
            val id = key.removePrefix(SOURCE_CAMERA_PREFIX)
            activeCamera = visibleCameras().firstOrNull { it.id == id }
            phoneSource = false
            preferences.selectedCameraId = id
            preferences.phoneOnlyMode = false
            preferences.lanOnlyMode = directOnly && !serverSource
            inferenceMode = resolveInference(activeCamera?.id?.let(preferences::inferenceOverride))
        }
        refreshSourcePicker()
        renderInferenceButtons()
        renderVideoSourceControls()
        startPreview()
    }

    private fun visibleCameras(): List<Camera> {
        val direct = preferences.directCameras()
        val merged = CameraTransportPolicy.merge(direct, if (serverSource) cameras else emptyList())
        val cidrs = LocalNetwork.ipv4Cidrs()
        return merged.map { CameraTransportPolicy.markDirect(it, cidrs) }
    }

    private fun visibleSourceChoices(): List<Pair<String, String>> {
        val result = mutableListOf(SOURCE_PHONE to "本地摄像头")
        result += visibleCameras().map {
            val kind = if (it.isRos) "ROS" else "IP"
            SOURCE_CAMERA_PREFIX + it.id to "${it.name} · $kind"
        }
        return result
    }

    private fun activeSourceKey(): String =
        if (phoneSource || activeCamera == null) SOURCE_PHONE else SOURCE_CAMERA_PREFIX + activeCamera!!.id

    private fun sourceChoice(label: String, active: Boolean, onClick: () -> Unit): TextView =
        text(label, 11f, if (active) palette.primaryDark else palette.muted, true, Gravity.START).apply {
            setPadding(dp(2), dp(8), dp(2), dp(8))
            minHeight = dp(54)
            background = phoneWebActionSurface(palette)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun inferenceInferenceButtons(container: LinearLayout) {
        monitorInferenceButtons.clear()
        InferenceMode.entries.forEach { mode ->
            val available = InferenceNodeCatalog.supports(mode, inferenceNodes)
            val label = when (mode) {
                InferenceMode.NONE -> "不推理"
                InferenceMode.CPU -> "CPU"
                InferenceMode.NPU -> "NPU"
                InferenceMode.GPU -> "GPU"
            }
            val button = text(label, 11f, palette.text, true, Gravity.CENTER).apply {
                minHeight = dp(42)
                background = phoneWebActionSurface(palette)
                isEnabled = available
                alpha = if (available) 1f else 0.42f
                isClickable = true
                setOnClickListener { selectInference(mode) }
            }
            monitorInferenceButtons[mode] = button
            container.addView(button.weight(), LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6) })
        }
    }

    private fun renderInferenceButtons() {
        monitorInferenceButtons.forEach { (mode, button) ->
            val selected = mode == inferenceMode
            val available = InferenceNodeCatalog.supports(mode, inferenceNodes)
            button.background = phoneWebActionSurface(palette)
            button.setTextColor(if (selected) palette.primaryDark else palette.text)
            button.isEnabled = available
            button.alpha = if (available) 1f else 0.42f
        }
    }

    private fun selectInference(mode: InferenceMode) {
        if (!InferenceNodeCatalog.supports(mode, inferenceNodes)) {
            toast(mode.name + " 推理节点未配置或离线")
            return
        }
        applyInferenceMode(mode)
    }

    private fun applyInferenceMode(
        mode: InferenceMode,
        refreshPreview: Boolean = true,
    ) {
        val availableMode = InferenceNodeCatalog.resolve(
            mode,
            inferenceNodes,
            InferenceMode.NONE,
        )
        inferenceMode = availableMode
        val cameraKey = if (phoneSource) "" else activeCamera?.id.orEmpty()
        preferences.setInferenceOverride(cameraKey, availableMode)
        if (refreshPreview) {
            val updated = currentStream?.updateInferenceMode(
                availableMode,
                preferences.onDeviceConfidence,
                preferences.onDeviceDebounceFrames,
                preferences.onDeviceCooldownSeconds * 1000L,
                remoteDetectorFor(availableMode),
                ::onDetection,
                ::onStreamStatus,
            ) == true
            if (!updated) startPreview()
        }
        renderInferenceButtons()
        inferenceScanStatus?.text = InferenceNodeCatalog.availabilitySummary(inferenceNodes)
    }

    private fun startPhonePreviewOn(stream: LivePreviewView) {
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            setStreamStatus("需要摄像头权限才能显示手机本机画面", true)
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_REQUEST)
            polling = false
            return
        }
        phonePreviewGeneration++
        startPhoneDeviceCamera(stream)
    }

    private fun startPhoneDeviceCamera(stream: LivePreviewView) {
        stream.startDeviceCamera(
            confidenceThreshold = preferences.onDeviceConfidence,
            requiredFrames = preferences.onDeviceDebounceFrames,
            cooldownMillis = preferences.onDeviceCooldownSeconds * 1000L,
            inferenceMode = inferenceMode,
            lens = preferences.phoneCameraLens,
            remoteDetector = remoteDetectorFor(inferenceMode),
            onUpdate = ::onDetection,
            onStatus = ::onStreamStatus,
        )
        polling = false
    }

    private fun startPreview() {
        val stream = currentStream ?: return
        status = null
        setStreamStatus("正在连接视频源")
        if (VideoSourcePolicy.shouldStartPhoneCamera(phoneSource)) {
            startPhonePreviewOn(stream)
            return
        }
        val camera = activeCamera ?: visibleCameras().firstOrNull()
        if (camera == null) {
            setStreamStatus("还没有视频源")
            polling = false
            return
        }
        activeCamera = camera
        val sameSubnet = CameraTransportPolicy.sameSubnet(camera, LocalNetwork.ipv4Cidrs())
        val direct = camera.direct || sameSubnet
        if (!direct && !serverSource) {
            setStreamStatus("跨网段视频需要先连接 Go 服务", true)
            return
        }
        val url = if (direct) CameraDirectUrls.streamUrl(camera) else api.cameraRawStreamUrl(camera.id)
        stream.startStream(
            url = url,
            inferenceMode = inferenceMode,
            sourceName = camera.name,
            directCamera = camera.takeIf { direct },
            confidenceThreshold = preferences.onDeviceConfidence,
            requiredFrames = preferences.onDeviceDebounceFrames,
            cooldownMillis = preferences.onDeviceCooldownSeconds * 1000L,
            remoteDetector = remoteDetectorFor(inferenceMode),
            onUpdate = ::onDetection,
            onStatus = ::onStreamStatus,
        )
        polling = serverSource
        main.removeCallbacks(statusTick)
        if (polling) main.post(statusTick)
    }

    private fun remoteDetectorFor(mode: InferenceMode): ((ByteArray, Float) -> DetectionInference)? {
        if (!mode.isRemote) return null
        val node = inferenceNodes[mode] ?: return null
        return { jpeg, confidence ->
            if (node.direct && node.url.isNotBlank()) {
                DirectInferenceClient.detectFrame(node, jpeg, confidence)
            } else {
                api.detectFrame(mode, jpeg, confidence)
            }
        }
    }

    private fun onDetection(update: DeviceDetectionUpdate) {
        val inference = update.inference
        val persons = inference.detections.count {
            it.classId == YoloDetection.PERSON_CLASS_ID || it.label.equals("person", true)
        }
        val poultry = inference.detections.count {
            it.classId == 14 || it.label.equals("bird", true)
        }
        deviceState = deviceState.copy(
            persons = persons,
            poultry = poultry,
            consecutiveFrames = update.consecutiveFrames,
            requiredFrames = update.requiredFrames,
            fps = update.fps,
            latencyMs = inference.inferenceMs + inference.postprocessMs,
            framesAnalyzed = update.framesAnalyzed,
            startedAtElapsed = update.startedAtElapsed,
            online = true,
        )
        main.post {
            applyLiveState(deviceState)
            updateMonitorSensorReadout()
            update.snapshot?.let { file ->
                localAlarmFiles.removeAll { it.absolutePath == file.absolutePath }
                localAlarmFiles.add(0, file)
                while (localAlarmFiles.size > 8) localAlarmFiles.removeAt(localAlarmFiles.lastIndex)
                if (screen == Screen.HOME) renderLogs()
            }
        }
    }

    private fun onStreamStatus(message: String, isError: Boolean) {
        main.post { setStreamStatus(message, isError) }
    }

    private fun setStreamStatus(message: String, isError: Boolean = false) {
        streamStatusText = message
        val color = if (isError) palette.danger else palette.primary
        monitorConnection?.text = message
        monitorConnection?.setTextColor(color)
        streamStatusView?.text = message
        streamStatusView?.setTextColor(color)
    }

    private fun localAlarmSnapshots(limit: Int? = null): List<java.io.File> {
        val files = java.io.File(filesDir, "on_device_alerts")
            .listFiles()
            ?.filter { it.isFile && it.extension.equals("jpg", true) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        return if (limit == null) files else files.take(limit)
    }

    private fun localAlarmTime(file: java.io.File): String =
        java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
            .format(java.util.Date(file.lastModified()))

    private fun showLocalAlarmSnapshot(file: java.io.File) {
        showScreenshotDialog(
            title = "本机推理告警",
            subtitle = localAlarmTime(file) + " · " + file.name,
        ) { BitmapFactory.decodeFile(file.absolutePath) }
    }

    private fun renderStatsSummary() {
        val current = status
        val localCount = localAlarmSnapshots().size
        dashboardPersonCount?.text = deviceState.persons.toString()
        dashboardTodayAlerts?.text = if (phoneSource || !serverSource) {
            localCount.toString()
        } else {
            (current?.alertsToday ?: 0).toString()
        }
        dashboardTotalAlerts?.text = if (phoneSource || !serverSource) {
            localCount.toString()
        } else {
            (current?.totalAlerts ?: 0).toString()
        }
        dashboardFps?.text = String.format(Locale.US, "%.1f", deviceState.fps)
    }

    private fun applyLiveState(state: DeviceState) {
        renderStatsSummary()
        monitorPersons?.text = "${state.persons} 人"
        monitorDebounce?.text = "${state.consecutiveFrames} / ${state.requiredFrames} 帧"
        monitorFps?.text = String.format(Locale.US, "%.1f FPS", state.fps)
        monitorLatency?.text = if (state.latencyMs > 0) "${state.latencyMs} ms" else "-- ms"
        monitorFrames?.text = state.framesAnalyzed.toString()
        monitorLastCheck?.text = if (state.online) currentTime() else "--"
        val elapsed = if (state.startedAtElapsed > 0) {
            android.os.SystemClock.elapsedRealtime() - state.startedAtElapsed
        } else 0L
        monitorUptime?.text = if (elapsed > 0) Formatters.duration(elapsed / 1000L, english) else "--"
    }

    private fun refreshServerStatus() {
        if (phoneSource) return
        val camera = activeCamera ?: return
        if (camera.direct) {
            io(
                { DirectCameraClient.probe(camera) },
                success = { detail ->
                    if (screen != Screen.MONITOR || activeCamera?.id != camera.id) return@io
                    deviceState = deviceState.copy(online = true)
                    setStreamStatus(camera.name + " · " + detail)
                    applyLiveState(deviceState)
                },
                error = {
                    if (screen != Screen.MONITOR || activeCamera?.id != camera.id) return@io
                    deviceState = deviceState.copy(online = false)
                    setStreamStatus("同网段直连离线：" + readableError(it), true)
                    applyLiveState(deviceState)
                },
            )
            return
        }
        if (!serverSource) return
        io(
            { api.status(camera.id) to api.logs(camera.id) },
            success = { (nextStatus, nextLogs) ->
                if (screen != Screen.MONITOR || activeCamera?.id != camera.id) return@io
                applyServerStatus(nextStatus)
                logs = nextLogs
            },
            error = { },
        )
    }

    private fun applyServerStatus(next: DetectionStatus) {
        status = next
        deviceState = DeviceState(
            persons = next.persons,
            consecutiveFrames = next.consecutiveFrames,
            requiredFrames = next.debounceFrames,
            fps = next.fps,
            latencyMs = next.inferenceMs.toLong(),
            framesAnalyzed = next.framesAnalyzed,
            online = next.cameraOnline,
        )
        applyLiveState(deviceState)
        monitorStatus?.text = when {
            next.alertActive -> "检测到人员"
            next.cameraOnline -> "巡检正常"
            else -> next.statusText.ifBlank { "视频离线" }
        }
        monitorStatus?.setTextColor(if (next.alertActive) palette.danger else palette.primary)
    }

    private fun loadMonitorData() {
        val preferredId = activeCamera?.id ?: preferences.selectedCameraId
        io(
            {
                val localCidrs = LocalNetwork.ipv4Cidrs()
                val directNodes = LanInferenceScanner.probe(preferences.directInferenceNodes())
                directNodes.forEach(preferences::saveDirectInferenceNode)
                val remoteNodes = if (serverSource) {
                    if (!directOnly) {
                        preferences.directCameras()
                            .filterNot { CameraTransportPolicy.sameSubnet(it, localCidrs) }
                            .forEach { camera ->
                                try {
                                    api.addCamera(CameraRelayInput.forGo(camera))
                                } catch (error: ApiException) {
                                    if (error.statusCode != 409) throw error
                                }
                            }
                    }
                    runCatching { api.inferenceNodes() }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val remoteCameras = if (serverSource) {
                    if (directOnly) {
                        preferences.directCameras()
                            .map { CameraTransportPolicy.markDirect(it, localCidrs) }
                    } else {
                        runCatching { api.cameras() }.getOrDefault(emptyList())
                    }
                } else {
                    emptyList()
                }
                MonitorData(remoteCameras, directNodes, remoteNodes)
            },
            success = { data ->
                if (screen != Screen.MONITOR) return@io
                cameras = data.cameras
                inferenceNodes = InferenceNodeCatalog.merge(data.directNodes, data.remoteNodes)
                if (!phoneSource) {
                    val available = visibleCameras()
                    activeCamera = available.firstOrNull { it.id == preferredId }
                        ?: available.firstOrNull()
                    if (activeCamera != null) {
                        preferences.selectedCameraId = activeCamera!!.id
                    }
                }
                inferenceMode = resolveInference(
                    if (phoneSource) {
                        preferences.phoneInferenceMode
                    } else {
                        activeCamera?.id?.let(preferences::inferenceOverride)
                    },
                )
                refreshSourcePicker()
                renderInferenceButtons()
                renderVideoSourceControls()
                inferenceScanStatus?.apply {
                    visibility = View.VISIBLE
                    text = InferenceNodeCatalog.availabilitySummary(inferenceNodes)
                    setTextColor(palette.muted)
                }
                startPreview()
            },
            error = { onStreamStatus(readableError(it), true) },
        )
    }

    private fun refreshSourcePicker() {
        val spinner = monitorSourceSpinner ?: return
        monitorSourceList = visibleCameras()
        val choices = visibleSourceChoices()
        restoringSourcePicker = true
        spinner.adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            choices.map { it.second },
        ) {
            init {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }

            override fun getView(
                position: Int,
                convertView: View?,
                parent: ViewGroup,
            ): View = (super.getView(position, convertView, parent) as TextView).apply {
                setTextColor(palette.text)
                textSize = 13f
                minHeight = dp(44)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(10), 0)
            }

            override fun getDropDownView(
                position: Int,
                convertView: View?,
                parent: ViewGroup,
            ): View = (super.getDropDownView(position, convertView, parent) as TextView).apply {
                setTextColor(palette.text)
                textSize = 13f
                minHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(18), 0)
                background = ColorDrawable(Color.TRANSPARENT)
            }
        }
        val index = choices.indexOfFirst { it.first == activeSourceKey() }
        spinner.setSelection(index.coerceAtLeast(0), false)
        sourceScanStatus?.visibility = if (sourceScanStatus?.text.isNullOrBlank()) View.GONE else View.VISIBLE
        restoringSourcePicker = false
    }

    private fun loadHomeData() {
        if (!serverSource) {
            cameras = emptyList()
            activeCamera = null
            renderLogs()
            return
        }
        io(
            {
                val nextCameras = runCatching { api.cameras() }.getOrDefault(emptyList())
                val nextNodes = runCatching { api.inferenceNodes() }.getOrDefault(emptyList())
                val nextSensors = runCatching { api.sensors() }.getOrNull()
                val nextDevices = runCatching { api.devices() }.getOrDefault(emptyList())
                HomeData(nextCameras, nextNodes, nextSensors, nextDevices)
            },
            success = { data ->
                cameras = data.cameras
                devices = data.devices
                inferenceNodes = InferenceNodeCatalog.merge(preferences.directInferenceNodes(), data.nodes)
                data.sensors?.let {
                    sensorSnapshot = it
                    sensorError = ""
                }
                if (phoneSource) {
                    activeCamera = null
                } else {
                    activeCamera = visibleCameras().firstOrNull { it.id == preferences.selectedCameraId }
                        ?: visibleCameras().firstOrNull()
                }
                renderSensors()
                updateMonitorSensorReadout()
                val camera = activeCamera
                if (camera != null) {
                    io(
                        { api.status(camera.id) to api.logs(camera.id) },
                        success = { (nextStatus, nextLogs) ->
                            applyServerStatus(nextStatus)
                            logs = nextLogs
                            renderLogs()
                        },
                        error = {
                            renderLogs()
                        },
                    )
                } else {
                    renderLogs()
                }
            },
            error = {
                renderLogs()
            },
        )
    }

    private fun renderLogs() {
        val box = dashboardLogsBox ?: return
        val local = localAlarmSnapshots(limit = 8)
        val key = logs.joinToString("|") { it.key } + "|local:" +
            local.joinToString("|") { it.absolutePath + ":" + it.lastModified() }
        if (key == renderedLogsKey && box.childCount > 0) return
        renderedLogsKey = key
        box.removeAllViews()
        val p = palette
        renderStatsSummary()
        val latestLocal = local.firstOrNull()
        if (latestLocal != null) {
            dashboardAlertState?.text = "检测到人员"
            dashboardAlertTitle?.text = "最近一次推理告警"
            dashboardAlertTime?.text = localAlarmTime(latestLocal)
        } else {
            dashboardAlertState?.text = if (status?.alertActive == true) "检测到人员" else "巡检正常"
            status?.lastEvent?.let { event ->
                dashboardAlertTitle?.text = "检测到 " + event.count + " 人"
                dashboardAlertTime?.text = event.time
            }
        }
        if (local.isEmpty() && logs.isEmpty()) {
            box.addView(
                text(
                    if (serverSource) "当前没有告警记录，洛洛屋保持安静。" else "本机巡检告警保存在设备私有目录。",
                    12f,
                    p.muted,
                ).margins(top = 10),
            )
            return
        }
        local.forEach { file ->
            box.addView(
                vertical().apply {
                    setPadding(0, dp(11), 0, dp(11))
                    addView(
                        horizontal().apply {
                            addView(text(localAlarmTime(file), 11f, p.muted, true).weight())
                            addView(text("本机推理", 11f, p.primary, true))
                        }.matchWidth(),
                    )
                    addView(text("推理截图 · 点击查看图片 →", 10f, p.muted).margins(top = 4))
                    background = phoneWebActionSurface(p)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { showLocalAlarmSnapshot(file) }
                }.matchWidth(),
            )
        }
        logs.take(8).forEach { item ->
            box.addView(
                vertical().apply {
                    setPadding(0, dp(11), 0, dp(11))
                    addView(
                        horizontal().apply {
                            addView(text(item.time, 11f, p.muted, true).weight())
                            addView(text(item.count.toString() + " 人", 11f, p.primary, true))
                        }.matchWidth(),
                    )
                    addView(text("点击查看现场截图 →", 10f, p.muted).margins(top = 4))
                    background = phoneWebActionSurface(p)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { showSnapshot(item) }
                }.matchWidth(),
            )
        }
    }

    private fun loadSensors() {
        if (!serverSource || sensorLoading) return
        sensorLoading = true
        io(
            { api.sensors() },
            success = {
                sensorSnapshot = it
                sensorError = ""
                sensorLoading = false
                renderSensors()
                updateMonitorSensorReadout()
            },
            error = {
                sensorLoading = false
                sensorError = readableError(it)
                renderSensors()
            },
        )
    }

    private fun renderSensors() {
        val corner = dashboardSensorBox
        if (corner != null) {
            val panel = sensorPanel ?: SensorResourceView(this, palette).also {
                it.onVisibilityChanged = ::setSensorsVisible
                sensorPanel = it
                corner.addView(it.matchWidth())
            }
            panel.visibility = if (preferences.sensorsVisible) View.VISIBLE else View.GONE
            panel.render(sensorSnapshot, sensorError, sensorLoading, preferences.sensorsVisible, !serverSource)
        }
        updateMonitorSensorReadout()
    }

    private fun setSensorsVisible(visible: Boolean) {
        preferences.sensorsVisible = visible
        sensorPanel?.setVisible(visible)
        monitorReadout?.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible && serverSource) loadSensors()
    }

    private fun updateMonitorSensorReadout() {
        val readout = monitorReadout ?: return
        if (!preferences.sensorsVisible || sensorSnapshot == null) {
            readout.visibility = View.GONE
            return
        }
        val snapshot = sensorSnapshot!!
        val temperature = snapshot.stats["temperature"]?.latest
        val humidity = snapshot.stats["humidity"]?.latest
        readout.visibility = View.VISIBLE
        readout.text = "temp: ${WebUi.number(temperature, 2)}°C\n" +
            "hum:  ${WebUi.number(humidity, 1)}%\n" +
            "sim:  ${snapshot.to.takeLast(8).ifBlank { "--:--:--" }}"
        val temp = temperature ?: return
        readout.setTextColor(
            when {
                temp > 25 -> Color.rgb(253, 170, 153)
                temp < 10 -> Color.WHITE
                else -> Color.rgb(193, 225, 157)
            },
        )
    }

    private fun startSensorPolling() {
        sensors.removeCallbacks(sensorTick)
        if (serverSource) sensors.post(sensorTick)
    }

    private fun sensorPolling(): Boolean =
        serverSource && !isFinishing && !isDestroyed

    private fun showSettingsMenu() {
        val p = palette
        val host = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (dismissSettingsOverlay != null) return
        val canBlur = Build.VERSION.SDK_INT >= 31
        val overlay = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            setBackgroundColor(if (preferences.darkTheme) Color.argb(34, 10, 16, 12) else Color.argb(26, 255, 255, 255))
        }
        val pageRoot = currentPageRoot
        fun dismissMenu() {
            if (overlay.parent != null) host.removeView(overlay)
            if (canBlur) pageRoot?.setRenderEffect(null)
            dismissSettingsOverlay = null
        }
        dismissSettingsOverlay = ::dismissMenu
        val menu = vertical(18).apply {
            gravity = Gravity.END
            setBackgroundColor(
                if (preferences.darkTheme) {
                    Color.argb(if (canBlur) 128 else 238, 24, 24, 27)
                } else {
                    Color.argb(if (canBlur) 128 else 244, 244, 244, 245)
                },
            )
        }
        menu.addView(
            horizontal().apply {
                addView(Space(this@MainActivity).weight())
                addView(
                    text("×", 27f, p.text, false, Gravity.CENTER).apply {
                        background = ColorDrawable(Color.TRANSPARENT)
                        contentDescription = "关闭设置"
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { dismissMenu() }
                    },
                    LinearLayout.LayoutParams(dp(40), dp(40)),
                )
            }.matchWidth(),
        )
        menu.addView(WebUi.spacer(this, 18))

        fun action(label: String, onClick: () -> Unit) {
            menu.addView(
                text(label, 16f, p.text, false, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                    minHeight = dp(54)
                    background = ColorDrawable(Color.TRANSPARENT)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        dismissMenu()
                        main.post(onClick)
                    }
                }.matchWidth(),
            )
        }

        action(if (english) "语言：中文" else "语言：EN") {
            preferences.language = if (english) "zh-CN" else "en"
            refreshCurrent()
        }
        action(if (preferences.darkTheme) "主题：浅色" else "主题：夜间") {
            preferences.darkTheme = !preferences.darkTheme
            applySystemBars()
            refreshCurrent()
        }
        action("屏幕方向：${preferences.orientationMode.label}") {
            preferences.orientationMode = PhoneUiLayout.nextOrientation(preferences.orientationMode)
            applyOrientation(preferences.orientationMode)
            toast("屏幕方向：" + preferences.orientationMode.label)
            refreshCurrent()
        }
        action("添加服务器") { showServerDialog() }
        action(if (preferences.sensorsVisible) "温湿度数据：显示" else "温湿度数据：隐藏") {
            setSensorsVisible(!preferences.sensorsVisible)
            refreshCurrent()
        }
        action("版本 ${BuildConfig.VERSION_NAME} · 洛洛屋动态") { showNewsAndVersion() }
        if (screen != Screen.LOGIN && screen != Screen.REGISTER) {
            action(if (english) "Sign out" else "退出登录") { requestLogout() }
        }
        menu.addView(
            text(
                "FARMHOME · v${BuildConfig.VERSION_NAME} · PRIVATE ACCESS",
                9f,
                p.muted,
                true,
                Gravity.END,
            ).matchWidth().margins(top = 22),
        )

        val insetFrame = FrameLayout(this)
        applySafeInsets(insetFrame)
        insetFrame.addView(
            menu,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        overlay.addView(
            insetFrame,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        host.addView(
            overlay,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        if (canBlur) {
            pageRoot?.setRenderEffect(
                android.graphics.RenderEffect.createBlurEffect(
                    dp(8).toFloat(),
                    dp(8).toFloat(),
                    android.graphics.Shader.TileMode.CLAMP,
                ),
            )
        }
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(160L).start()
    }

    private fun fullScreenModal(
        title: String,
        subtitle: String = "",
        onDismiss: (() -> Unit)? = null,
    ): Pair<Dialog, LinearLayout> {
        val p = palette
        val dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        val root = vertical().apply { background = WebUi.backdrop(this@MainActivity, p) }
        root.addView(
            horizontal().apply {
                setPadding(dp(18), dp(16), dp(12), dp(8))
                addView(
                    vertical().apply {
                        addView(text(title, 24f, p.text, true))
                        if (subtitle.isNotBlank()) addView(text(subtitle, 10f, p.muted).margins(top = 5))
                    }.weight(),
                )
                addView(
                    text("×", 27f, p.text, false, Gravity.CENTER).apply {
                        background = ColorDrawable(Color.TRANSPARENT)
                        isClickable = true
                        contentDescription = "关闭"
                        setOnClickListener { dialog.dismiss() }
                    },
                    LinearLayout.LayoutParams(dp(46), dp(46)),
                )
            }.matchWidth(),
        )
        val body = WebUi.content(this, 18, 10)
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            isScrollbarFadingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        applySafeInsets(root)
        dialog.setContentView(root)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0f)
        }
        dialog.setOnDismissListener { onDismiss?.invoke() }
        dialog.show()
        return dialog to body
    }

    private fun showServerDialog() {
        val p = palette
        val (dialog, body) = fullScreenModal("添加服务器", "Go 服务负责账号、跨网段视频与推理中转")
        val endpoint = WebUi.field(
            this,
            p,
            "Go 服务地址",
            "http://192.168.1.101:8091",
            value = preferences.baseUrl.ifBlank { BuildConfig.FARMHOME_API_BASE_URL },
        )
        endpoint.second.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        body.addView(endpoint.first.matchWidth())
        body.addView(
            text("支持 http:// 与 https://。不要填写摄像头自身的地址。", 10f, p.muted).margins(top = 9),
        )
        body.addView(
            WebUi.button(this, p, "保存并重新连接") {
                runCatching { api.updateBaseUrl(endpoint.second.text.toString()) }
                    .onSuccess {
                        directOnly = false
                        serverSource = false
                        phoneSource = false
                        preferences.lanOnlyMode = false
                        preferences.phoneOnlyMode = false
                        dialog.dismiss()
                        if (api.hasSession()) verifySavedSession() else showLogin(false)
                    }
                    .onFailure { toast(readableError(it)) }
            }.matchWidth().margins(top = 20),
        )
        body.addView(
            WebUi.quietAction(this, p, "进入手机本机巡检") {
                dialog.dismiss()
                enterPhoneMode()
            }.matchWidth().margins(top = 12),
        )
    }

    private fun showAddSourceDialog(
        directEntry: Boolean = false,
        initialMode: String = "mjpeg",
    ) {
        val p = palette
        val (dialog, body) = fullScreenModal("添加视频源", "接入手机、IP/MJPEG 或 PC ROS 视频")
        var mode = initialMode
        val modeRow = horizontal(8)
        val mjpegButton = sourceChoice("IP / MJPEG", mode != "ros") { }
        val rosButton = sourceChoice("PC ROS", mode == "ros") { }
        val detectorButton = sourceChoice("YOLO 检测", mode == "detector") { }
        modeRow.addView(mjpegButton.weight())
        modeRow.addView(rosButton.weight())
        modeRow.addView(detectorButton.weight())
        body.addView(modeRow.matchWidth())
        val name = WebUi.field(this, p, "名称", "例如：1 号洛洛屋")
        val address = WebUi.field(this, p, "地址", "https://192.168.1.100:4444")
        address.second.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        val port = WebUi.field(this, p, "端口 · 选填", "4444 / 8095", numeric = true)
        val topic = WebUi.field(this, p, "ROS 图像话题", "/farm_camera/image_raw", value = "/image_raw")
        val username = WebUi.field(this, p, "用户名 · 选填", "")
        val password = WebUi.field(this, p, "密码 · 选填", "", password = true)
        body.addView(name.first.matchWidth().margins(top = 18))
        body.addView(address.first.matchWidth().margins(top = 14))
        body.addView(port.first.matchWidth().margins(top = 14))
        body.addView(topic.first.matchWidth().margins(top = 14))
        body.addView(username.first.matchWidth().margins(top = 14))
        body.addView(password.first.matchWidth().margins(top = 14))
        fun renderModeChoice() {
            listOf(
                mjpegButton to (mode == "mjpeg"),
                detectorButton to (mode == "detector"),
                rosButton to (mode == "ros"),
            ).forEach { (button, active) ->
                button.background = phoneWebActionSurface(p)
                button.setTextColor(if (active) p.primaryDark else p.text)
            }
            topic.first.visibility = if (mode == "ros") View.VISIBLE else View.GONE
        }
        mjpegButton.setOnClickListener {
            mode = "mjpeg"
            renderModeChoice()
        }
        detectorButton.setOnClickListener {
            mode = "detector"
            renderModeChoice()
        }
        rosButton.setOnClickListener {
            mode = "ros"
            renderModeChoice()
        }
        renderModeChoice()
        val insecure = CheckBox(this@MainActivity).apply {
            text = "允许局域网自签名 HTTPS"
            setTextColor(p.text)
        }
        body.addView(insecure.margins(top = 10))
        body.addView(
            WebUi.button(this, p, "扫描设备二维码", false) {
                pendingQrFill = { raw ->
                    runCatching { CameraQR.parse(raw) }
                        .onSuccess { scanned ->
                            name.second.setText(scanned.name)
                            address.second.setText(scanned.address)
                            port.second.setText(scanned.port)
                            username.second.setText(scanned.username)
                            password.second.setText(scanned.password)
                            insecure.isChecked = scanned.insecureTls
                            mode = scanned.mode
                            renderModeChoice()
                        }
                        .onFailure { toast(readableError(it)) }
                }
                IntentIntegrator(this@MainActivity)
                    .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                    .setPrompt("扫描摄像头或检测服务二维码")
                    .setBeepEnabled(false)
                    .initiateScan()
            }.matchWidth().margins(top = 8),
        )
        val saveDirect = CheckBox(this@MainActivity).apply {
            text = "同时保存到本机，用于离线巡检"
            setTextColor(p.text)
            isChecked = true
        }
        body.addView(saveDirect.margins(top = 2))
        lateinit var submit: TextView
        submit = WebUi.button(this, p, "接入视频源") {
            submit.isEnabled = false
            submit.text = "正在接入..."
            val topicValue = topic.second.text.toString().trim()
            io(
                {
                    addVideoSource(
                        name = name.second.text.toString(),
                        address = address.second.text.toString(),
                        port = port.second.text.toString(),
                        mode = mode,
                        rosTopic = topicValue,
                        username = username.second.text.toString(),
                        password = password.second.text.toString(),
                        insecureTls = insecure.isChecked,
                        saveDirect = saveDirect.isChecked,
                    )
                },
                success = { added ->
                    pendingQrFill = null
                    activeCamera = added
                    phoneSource = false
                    preferences.selectedCameraId = added.id
                    preferences.phoneOnlyMode = false
                    if (!serverSource) {
                        directOnly = true
                        preferences.lanOnlyMode = true
                    }
                    dialog.dismiss()
                    toast("已接入 " + added.name)
                    if (directEntry && !serverSource) showDashboard() else showMonitor()
                },
                error = {
                    submit.isEnabled = true
                    submit.text = "接入视频源"
                    toast(readableError(it))
                },
            )
        }
        body.addView(submit.matchWidth().margins(top = 18))
        body.addView(
            text("IP 摄像头通常使用 4444；PC ROS 视频桥通常使用 8095。", 10f, p.muted).margins(top = 9),
        )
    }

    private fun addVideoSource(
        name: String,
        address: String,
        port: String,
        mode: String,
        rosTopic: String,
        username: String,
        password: String,
        insecureTls: Boolean,
        saveDirect: Boolean,
    ): Camera {
        val normalized = CameraAddress.normalize(address, port)
        val resolvedMode = CameraAddress.resolveMode(mode, normalized)
        val displayName = name.trim().ifBlank {
            CameraAddress.defaultName(normalized.host)
        }
        val sameSubnet = LanAddress.isSameSubnet(normalized.url, LocalNetwork.ipv4Cidrs())
        val local = Camera(
            id = StableId.directCamera(normalized.url + resolvedMode),
            name = displayName,
            url = normalized.url,
            mode = resolvedMode,
            rosTopic = rosTopic,
            hasCredentials = username.isNotBlank() || password.isNotBlank(),
            direct = true,
            insecureTls = insecureTls || LanAddress.isPrivateIPv4(normalized.url),
            username = username,
            password = password,
        )
        var resolvedTopic = rosTopic.trim()
        if (resolvedMode == "ros" && (resolvedTopic.isBlank() || resolvedTopic == "/image_raw")) {
            val input = CameraInput(
                name = displayName,
                address = normalized.url,
                port = "",
                mode = resolvedMode,
                username = username,
                password = password,
                insecureTls = insecureTls,
                rosTopic = "",
            )
            val discovery = if (sameSubnet) {
                DirectCameraClient.rosTopics(local)
            } else {
                if (!serverSource) {
                    throw IllegalStateException("跨网段 ROS 视频需要先连接 Go 服务")
                }
                api.discoverRosTopics(input)
            }
            resolvedTopic = RosTopicSelection.best(discovery)
                ?: throw IllegalStateException(
                    discovery.detail.ifBlank { "没有可自动分配的独立 ROS 图像话题" },
                )
        }
        val stored = local.copy(rosTopic = resolvedTopic)
        if (!serverSource && !sameSubnet) {
            throw IllegalStateException("跨网段视频需要先连接 Go 服务")
        }
        if (saveDirect || !serverSource) {
            preferences.saveDirectCamera(stored)
        }
        if (serverSource) {
            return api.addCamera(
                CameraInput(
                    name = displayName,
                    address = normalized.url,
                    port = "",
                    mode = resolvedMode,
                    username = username,
                    password = password,
                    insecureTls = insecureTls,
                    rosTopic = resolvedTopic,
                ),
            )
        }
        if (!sameSubnet) {
            throw IllegalStateException("跨网段视频需要先连接 Go 服务")
        }
        return stored
    }

    private fun showDirectSourceDialog() {
        showAddSourceDialog(directEntry = true)
    }

    private fun scanSources() {
        val generation = pageGeneration
        sourceScanButton?.apply {
            isEnabled = false
            text = "扫描中..."
        }
        sourceScanProgress?.visibility = View.VISIBLE
        sourceScanStatus?.apply {
            visibility = View.VISIBLE
            setTextColor(palette.muted)
            text = "正在扫描当前局域网中的视频设备..."
        }
        io(
            { LanCameraScanner.scan(LocalNetwork.ipv4Cidrs()) },
            success = { found ->
                if (generation != pageGeneration || screen != Screen.MONITOR) return@io
                found.cameras.forEach(preferences::saveDirectCamera)
                found.inferenceNodes.forEach(preferences::saveDirectInferenceNode)
                val remoteNodes = inferenceNodes.values.filter { !it.builtin && !it.direct }
                inferenceNodes = InferenceNodeCatalog.merge(preferences.directInferenceNodes(), remoteNodes)
                renderInferenceButtons()
                inferenceScanStatus?.text = InferenceNodeCatalog.availabilitySummary(inferenceNodes)
                refreshSourcePicker()
                finishSourceScan()
                sourceScanStatus?.apply {
                    visibility = View.VISIBLE
                    setTextColor(palette.muted)
                    val currentSource = if (phoneSource) "本地摄像头" else activeCamera?.name ?: "当前视频源"
                    text = "发现 " + found.cameras.size + " 个视频源、" +
                        found.inferenceNodes.size + " 个推理节点；当前仍使用" + currentSource +
                        "，请从下拉菜单选择要切换的设备。"
                }
                monitorSourceSpinner?.postDelayed(
                    {
                        if (generation == pageGeneration && screen == Screen.MONITOR) {
                            monitorSourceSpinner?.performClick()
                        }
                    },
                    120,
                )
            },
            error = {
                if (generation != pageGeneration || screen != Screen.MONITOR) return@io
                finishSourceScan()
                sourceScanStatus?.apply {
                    visibility = View.VISIBLE
                    setTextColor(palette.danger)
                    text = readableError(it)
                }
            },
        )
    }

    private fun finishSourceScan() {
        sourceScanButton?.apply {
            isEnabled = true
            text = "扫描"
        }
        sourceScanProgress?.visibility = View.GONE
    }

    private fun scanInferenceNodes() {
        val button = inferenceScanButton ?: return
        button.isEnabled = false
        button.text = "正在扫描 NPU / GPU..."
        inferenceScanStatus?.apply {
            visibility = View.VISIBLE
            setTextColor(palette.muted)
            text = "正在探测当前局域网中的推理节点..."
        }
        io(
            { LanInferenceScanner.scan(LocalNetwork.ipv4Cidrs()) },
            success = { found ->
                found.forEach(preferences::saveDirectInferenceNode)
                val foundModes = found.map { it.mode }.toSet()
                preferences.directInferenceNodes().map { node ->
                    if (node.mode in foundModes) {
                        found.first { it.mode == node.mode }
                    } else {
                        node.copy(available = false, detail = "本轮扫描未发现在线节点")
                    }
                }.forEach(preferences::saveDirectInferenceNode)
                if (screen == Screen.MONITOR) {
                    val remote = if (serverSource && !directOnly) {
                        runCatching { api.inferenceNodes() }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    inferenceNodes = InferenceNodeCatalog.merge(
                        preferences.directInferenceNodes(),
                        remote,
                    )
                    val preferred = if (phoneSource) {
                        preferences.phoneInferenceMode
                    } else {
                        activeCamera?.id?.let(preferences::inferenceOverride)
                    }
                    applyInferenceMode(
                        InferenceNodeCatalog.resolve(preferred, inferenceNodes, InferenceMode.NONE),
                    )
                    inferenceScanStatus?.apply {
                        visibility = View.VISIBLE
                        setTextColor(if (found.isEmpty()) palette.muted else palette.primary)
                        text = if (found.isEmpty()) {
                            "未发现运行中的 NPU / GPU 推理节点"
                        } else {
                            "已接入 " + found.joinToString("、") { it.mode.name } + " 推理节点"
                        }
                    }
                }
                button.isEnabled = true
                button.text = "扫描同网段 NPU / GPU"
            },
            error = {
                button.isEnabled = true
                button.text = "扫描同网段 NPU / GPU"
                inferenceScanStatus?.apply {
                    visibility = View.VISIBLE
                    setTextColor(palette.danger)
                    text = readableError(it)
                }
            },
        )
    }

    private fun showInferenceNodeDialog() {
        val p = palette
        val (dialog, body) = fullScreenModal(
            "推理节点",
            "NPU 与 GPU 可同时配置；视频源保持在线，切换推理不会重连摄像头",
        )
        val npu = WebUi.field(
            this,
            p,
            "NPU 节点地址",
            "http://192.168.1.102:8090",
            value = inferenceNodes[InferenceMode.NPU]?.url.orEmpty(),
        )
        val gpu = WebUi.field(
            this,
            p,
            "GPU 节点地址",
            "http://192.168.1.103:8090",
            value = inferenceNodes[InferenceMode.GPU]?.url.orEmpty(),
        )
        npu.second.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        gpu.second.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        val username = WebUi.field(this, p, "Go 节点用户名 · 选填", "")
        val password = WebUi.field(this, p, "Go 节点密码 · 选填", "", password = true)
        val insecure = CheckBox(this@MainActivity).apply {
            text = "允许局域网自签名 HTTPS"
            setTextColor(p.text)
        }
        val error = text("", 11f, p.danger)
        body.addView(npu.first.matchWidth().margins(top = 16))
        body.addView(gpu.first.matchWidth().margins(top = 12))
        body.addView(username.first.matchWidth().margins(top = 12))
        body.addView(password.first.matchWidth().margins(top = 12))
        body.addView(insecure.margins(top = 10))
        body.addView(error.matchWidth().margins(top = 8))
        body.addView(
            text(
                "留空会删除对应本机节点；连接 Go 时也会移除对应远端配置。保存后会立即探测节点。",
                10f,
                p.muted,
            ).matchWidth().margins(top = 8),
        )
        lateinit var save: TextView
        save = WebUi.button(this, p, "保存并探测") {
            save.isEnabled = false
            save.text = "正在探测..."
            error.text = ""
            val npuUrl = npu.second.text.toString().trim()
            val gpuUrl = gpu.second.text.toString().trim()
            io(
                {
                    listOf(InferenceMode.NPU to npuUrl, InferenceMode.GPU to gpuUrl)
                        .forEach { (mode, rawUrl) ->
                            if (rawUrl.isBlank()) {
                                preferences.removeDirectInferenceNode(mode)
                                if (serverSource) {
                                    val existing = inferenceNodes[mode]
                                    if (existing != null && !existing.direct) {
                                        runCatching { api.deleteInferenceNode(mode) }
                                    }
                                }
                            } else {
                                preferences.saveDirectInferenceNode(
                                    DirectInferenceClient.probeUrl(mode, rawUrl),
                                )
                                if (serverSource) {
                                    api.saveInferenceNode(
                                        mode,
                                        rawUrl,
                                        username.second.text.toString(),
                                        password.second.text.toString(),
                                        insecure.isChecked,
                                    )
                                }
                            }
                        }
                    val direct = LanInferenceScanner.probe(preferences.directInferenceNodes())
                    direct.forEach(preferences::saveDirectInferenceNode)
                    val remote = if (serverSource && !directOnly) {
                        runCatching { api.inferenceNodes() }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    InferenceNodeCatalog.merge(direct, remote)
                },
                success = { loaded ->
                    inferenceNodes = loaded
                    val preferred = if (phoneSource) {
                        preferences.phoneInferenceMode
                    } else {
                        activeCamera?.id?.let(preferences::inferenceOverride)
                    }
                    applyInferenceMode(
                        InferenceNodeCatalog.resolve(preferred, inferenceNodes, InferenceMode.NONE),
                    )
                    renderInferenceButtons()
                    dialog.dismiss()
                    toast("推理节点配置已更新")
                },
                error = {
                    save.isEnabled = true
                    save.text = "保存并探测"
                    error.text = readableError(it)
                },
            )
        }
        body.addView(save.matchWidth().margins(top = 18))
    }

    private fun showRosTopics(camera: Camera) {
        val p = palette
        val (dialog, body) = fullScreenModal("ROS 图像话题", camera.name)
        body.addView(text("正在读取可用话题...", 12f, p.muted))
        io(
            { discoverRosTopics(camera) },
            success = { discovery ->
                body.removeAllViews()
                body.addView(
                    text(
                        "当前话题：" + discovery.currentTopic.ifBlank { "自动选择" },
                        11f,
                        p.muted,
                    ),
                )
                if (discovery.topics.isEmpty()) {
                    body.addView(
                        text(
                            discovery.detail.ifBlank { "没有发现可用图像话题。" },
                            12f,
                            p.muted,
                        ).margins(top = 16),
                    )
                }
                discovery.topics.forEach { topic ->
                    val usable = topic.available && !topic.ambiguous
                    body.addView(
                        WebUi.button(
                            this,
                            p,
                            topic.name + when {
                                topic.ambiguous -> " · 多发布者"
                                !topic.available -> " · 无发布者"
                                topic.name == discovery.currentTopic -> " · 当前"
                                else -> ""
                            },
                            false,
                        ) {
                            if (!usable) {
                                toast(
                                    if (topic.ambiguous) "该话题存在多个发布者，画面会交错" else "该话题当前没有发布者",
                                )
                            } else {
                                io(
                                    { switchRosTopicAndWait(camera, topic.name) },
                                    success = { updated ->
                                        activeCamera = updated
                                        cameras = cameras.map { if (it.id == updated.id) updated else it }
                                        if (updated.direct) preferences.saveDirectCamera(updated)
                                        preferences.selectedCameraId = updated.id
                                        dialog.dismiss()
                                        showMonitor()
                                        toast("ROS 话题已切换")
                                    },
                                    error = { toast(readableError(it)) },
                                )
                            }
                        }.matchWidth().margins(top = 10),
                    )
                }
            },
            error = { body.addView(text(readableError(it), 12f, p.danger).margins(top = 16)) },
        )
    }

    private fun discoverRosTopics(camera: Camera): RosDiscovery =
        if (camera.direct) {
            DirectCameraClient.rosTopics(camera)
        } else {
            api.cameraRosTopics(camera.id)
        }

    private fun switchRosTopicAndWait(camera: Camera, topic: String): Camera {
        val updated = if (camera.direct) {
            DirectCameraClient.switchRosTopic(camera, topic)
        } else {
            api.updateCameraRosTopic(camera.id, topic)
        }
        var detail = "ROS 订阅尚未切换"
        repeat(30) {
            val discovery = discoverRosTopics(updated)
            detail = discovery.detail.ifBlank { detail }
            if (discovery.source == "ros" && discovery.currentTopic == topic) return updated
            Thread.sleep(200L)
        }
        throw IllegalStateException("等待 ROS 订阅 " + topic + " 超时：" + detail)
    }

    private fun confirmDeleteCamera(camera: Camera) {
        val p = palette
        val dialog = Dialog(this)
        val root = WebUi.dialogCard(this, p, 20).apply {
            addView(text("删除 ${camera.name}？", 20f, p.text, true))
            addView(text("该视频源会从当前设备与 Go 服务中移除，已保存的告警日志不受影响。", 12f, p.muted).margins(top = 8))
            addView(
                horizontal().apply {
                    addView(WebUi.button(this@MainActivity, p, "取消", false) { dialog.dismiss() }.weight())
                    addView(WebUi.button(this@MainActivity, p, "删除") {
                        dialog.dismiss()
                        io(
                            {
                                preferences.removeDirectCamera(camera.id)
                                if (serverSource && !camera.direct) runCatching { api.deleteCamera(camera.id) }
                            },
                            success = {
                                activeCamera = null
                                phoneSource = true
                                showMonitor()
                            },
                            error = { toast(readableError(it)) },
                        )
                    }.weight().margins(left = 8))
                }.matchWidth().margins(top = 18),
            )
        }
        dialog.setContentView(root)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.88).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun showAllLogs() {
        val p = palette
        val local = localAlarmSnapshots()
        val remoteLogs = logs.filter { it.snap.isNotBlank() }
        val cameraId = activeCamera?.id.orEmpty()
        val localTargets = local.map { file ->
            AlarmExportTarget(localFile = file, fileName = file.name)
        }
        val remoteTargets = remoteLogs.mapIndexed { index, item ->
            AlarmExportTarget(
                remotePath = SnapshotPaths.rewrite(item.snap, cameraId),
                fileName = remoteAlarmFileName(item, index),
            )
        }
        val allTargets = localTargets + remoteTargets
        val selectedLocal = mutableSetOf<String>()
        val selectedRemote = mutableSetOf<String>()
        val (_, body) = fullScreenModal(
            "告警日志",
            if (serverSource) activeCamera?.name.orEmpty() else "本机巡检",
        )

        lateinit var exportAllButton: TextView
        lateinit var exportSelectedButton: TextView
        val exportStatus = text("", 10f, p.muted)

        fun selectedTargets(): List<AlarmExportTarget> =
            localTargets.filter { it.localFile?.absolutePath in selectedLocal } +
                remoteTargets.filterIndexed { index, _ -> remoteLogs[index].key in selectedRemote }

        fun refreshSelection() {
            val count = selectedLocal.size + selectedRemote.size
            exportSelectedButton.text = "导出已选（" + count + "）"
            exportSelectedButton.isEnabled = count > 0
            exportSelectedButton.alpha = if (count > 0) 1f else 0.42f
        }

        fun startExport(targets: List<AlarmExportTarget>) {
            if (targets.isEmpty()) {
                toast("没有可导出的告警截图")
                return
            }
            exportAllButton.isEnabled = false
            exportSelectedButton.isEnabled = false
            exportStatus.visibility = View.VISIBLE
            exportStatus.setTextColor(p.muted)
            exportStatus.text = "正在导出 " + targets.size + " 张截图到相册..."
            ensureGalleryExportPermission {
                io(
                    {
                        var exported = 0
                        var failed = 0
                        targets.forEach { target ->
                            runCatching { exportAlarmTarget(target) }
                                .onSuccess { exported++ }
                                .onFailure { failed++ }
                        }
                        exported to failed
                    },
                    success = { (exported, failed) ->
                        exportAllButton.isEnabled = true
                        selectedLocal.clear()
                        selectedRemote.clear()
                        refreshSelection()
                        exportStatus.setTextColor(if (failed > 0) p.danger else p.primary)
                        exportStatus.text = "已导出 " + exported + " 张到相册 Pictures/FarmHome/告警截图" +
                            if (failed > 0) "，失败 " + failed + " 张" else ""
                        toast(if (failed > 0) "部分截图导出失败" else "告警截图已导出到相册")
                    },
                    error = {
                        exportAllButton.isEnabled = true
                        refreshSelection()
                        exportStatus.setTextColor(p.danger)
                        exportStatus.text = readableError(it)
                    },
                )
            }
        }

        val actions = horizontal(6)
        exportAllButton = WebUi.button(this, p, "导出全部到相册") {
            startExport(allTargets)
        }
        exportSelectedButton = WebUi.button(this, p, "导出已选（0）", false) {
            startExport(selectedTargets())
        }
        actions.addView(exportAllButton.weight())
        actions.addView(exportSelectedButton.weight().margins(left = 4))
        body.addView(actions.matchWidth())
        exportAllButton.isEnabled = allTargets.isNotEmpty()
        exportAllButton.alpha = if (allTargets.isNotEmpty()) 1f else 0.42f
        body.addView(exportStatus.matchWidth().margins(top = 8))
        body.addView(
            text("本机截图保存在应用私有目录；导出后写入手机相册，可一次导出全部或勾选多张。", 10f, p.muted)
                .matchWidth().margins(top = 8),
        )

        if (local.isEmpty() && remoteLogs.isEmpty()) {
            body.addView(text("暂无告警截图。", 13f, p.muted).margins(top = 18))
        }
        local.forEach { file ->
            val row = vertical().apply {
                setPadding(0, dp(13), 0, dp(13))
                addView(
                    horizontal().apply {
                        addView(text(localAlarmTime(file), 12f, p.text, true).weight())
                        addView(text("本机推理", 12f, p.primary, true))
                    }.matchWidth(),
                )
                addView(
                    horizontal().apply {
                        addView(text("查看推理截图 →", 11f, p.primary).weight())
                        addView(
                            CheckBox(this@MainActivity).apply {
                                text = "选择"
                                textSize = 11f
                                setTextColor(p.text)
                                contentDescription = "选择 " + file.name
                                setOnCheckedChangeListener { _, checked ->
                                    if (checked) selectedLocal.add(file.absolutePath) else selectedLocal.remove(file.absolutePath)
                                    refreshSelection()
                                }
                            },
                        )
                    }.matchWidth().margins(top = 4),
                )
                background = phoneWebActionSurface(p)
                isClickable = true
                isFocusable = true
                setOnClickListener { showLocalAlarmSnapshot(file) }
            }
            body.addView(row.matchWidth())
        }
        remoteLogs.forEachIndexed { index, item ->
            val row = vertical().apply {
                setPadding(0, dp(13), 0, dp(13))
                addView(
                    horizontal().apply {
                        addView(text(item.time, 12f, p.text, true).weight())
                        addView(text(item.count.toString() + " 人", 12f, p.primary, true))
                    }.matchWidth(),
                )
                addView(
                    horizontal().apply {
                        addView(text("查看现场截图 →", 11f, p.primary).weight())
                        addView(
                            CheckBox(this@MainActivity).apply {
                                text = "选择"
                                textSize = 11f
                                setTextColor(p.text)
                                contentDescription = "选择 " + item.time
                                setOnCheckedChangeListener { _, checked ->
                                    if (checked) selectedRemote.add(item.key) else selectedRemote.remove(item.key)
                                    refreshSelection()
                                }
                            },
                        )
                    }.matchWidth().margins(top = 4),
                )
                background = phoneWebActionSurface(p)
                isClickable = true
                isFocusable = true
                setOnClickListener { showSnapshot(item) }
            }
            body.addView(row.matchWidth())
        }
        refreshSelection()
    }

    private fun remoteAlarmFileName(item: AlertLog, index: Int): String {
        val time = item.time.filter(Char::isDigit).take(14).ifBlank { "alert" }
        val id = item.id.ifBlank { item.key }
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(28)
            .ifBlank { index.toString() }
        return "alert-" + time + "-" + id + "-" + index + ".jpg"
    }

    private fun ensureGalleryExportPermission(onReady: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 29 ||
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        ) {
            onReady()
        } else {
            pendingAlarmExport = onReady
            requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                STORAGE_PERMISSION_REQUEST,
            )
        }
    }

    private fun exportAlarmTarget(target: AlarmExportTarget) {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, target.fileName)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(
                    android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                    "Pictures/FarmHome/告警截图",
                )
                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values,
            ) ?: throw IllegalStateException("无法创建相册图片")
            try {
                contentResolver.openOutputStream(uri)?.use { output ->
                    writeAlarmSnapshot(target, output)
                } ?: throw IllegalStateException("无法写入相册图片")
                contentResolver.update(
                    uri,
                    android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                    },
                    null,
                    null,
                )
            } catch (error: Throwable) {
                contentResolver.delete(uri, null, null)
                throw error
            }
            return
        }

        ("DEPRECATION")
        val pictures = android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_PICTURES,
        )
        val directory = java.io.File(pictures, "FarmHome/告警截图").apply {
            if (!exists() && !mkdirs()) throw IllegalStateException("无法创建相册目录")
        }
        val destination = uniqueAlarmExportFile(directory, target.fileName)
        destination.outputStream().use { output -> writeAlarmSnapshot(target, output) }
        android.media.MediaScannerConnection.scanFile(
            this,
            arrayOf(destination.absolutePath),
            arrayOf("image/jpeg"),
            null,
        )
    }

    private fun writeAlarmSnapshot(
        target: AlarmExportTarget,
        output: java.io.OutputStream,
    ) {
        val local = target.localFile
        if (local != null) {
            if (!local.isFile) throw IllegalStateException("本机截图不存在")
            local.inputStream().use { input -> input.copyTo(output) }
            return
        }
        val bitmap = api.fetchBitmap(target.remotePath)
            ?: throw IllegalStateException("远端截图不存在")
        try {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)) {
                throw IllegalStateException("JPEG 编码失败")
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun uniqueAlarmExportFile(directory: java.io.File, fileName: String): java.io.File {
        val base = fileName.substringBeforeLast('.', fileName)
        val extension = fileName.substringAfterLast('.', "jpg")
        var candidate = java.io.File(directory, fileName)
        var suffix = 1
        while (candidate.exists()) {
            candidate = java.io.File(directory, base + "-" + suffix + "." + extension)
            suffix++
        }
        return candidate
    }

    private fun showSnapshot(item: AlertLog) {
        val cameraId = activeCamera?.id.orEmpty()
        val path = SnapshotPaths.rewrite(item.snap, cameraId)
        showScreenshotDialog(
            title = "现场截图",
            subtitle = item.time,
        ) { api.fetchBitmap(path) }
    }

    private fun showScreenshotDialog(
        title: String,
        subtitle: String,
        load: () -> Bitmap?,
    ) {
        val p = palette
        val dialog = Dialog(this)
        val outerWidth = ScreenshotLayout.dialogWidth(resources.displayMetrics.widthPixels)
        val contentWidth = (outerWidth - dp(32)).coerceAtLeast(dp(220))
        val imageHeight = ScreenshotLayout.imageHeight(contentWidth)
        val root = WebUi.dialogCard(this, p, 16)
        root.addView(
            horizontal().apply {
                addView(
                    vertical().apply {
                        addView(text(title, 20f, p.text, true))
                        addView(text(subtitle, 10f, p.muted).margins(top = 4))
                    }.weight(),
                )
                addView(
                    text("×", 24f, p.text, false, Gravity.CENTER).apply {
                        contentDescription = "关闭截图"
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { dialog.dismiss() }
                    },
                    LinearLayout.LayoutParams(dp(40), dp(40)),
                )
            }.matchWidth(),
        )
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = rounded(Color.rgb(17, 25, 20), 12)
            contentDescription = title
        }
        root.addView(
            image,
            LinearLayout.LayoutParams(contentWidth, imageHeight).apply {
                topMargin = dp(12)
            },
        )
        val status = text("正在加载图片...", 11f, p.muted)
        root.addView(status.matchWidth().margins(top = 8))
        dialog.setContentView(root)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setDimAmount(0.35f)
        dialog.show()
        dialog.window?.setLayout(outerWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        io(
            load,
            success = { bitmap ->
                if (bitmap == null) {
                    status.text = "图片无法加载。"
                } else {
                    image.setImageBitmap(bitmap)
                    status.visibility = View.GONE
                }
            },
            error = {
                status.setTextColor(p.danger)
                status.text = readableError(it)
            },
        )
    }

    private fun showFullscreen() {
        val p = palette
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val full = LivePreviewView(this)
        root.addView(full, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val close = text("×", 26f, Color.WHITE, false, Gravity.CENTER).apply {
            background = rounded(Color.argb(140, 0, 0, 0), 999)
            contentDescription = "关闭全屏"
            setOnClickListener {
                full.stop()
                dialog.dismiss()
            }
        }
        root.addView(close, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(18), dp(16), 0) })
        dialog.setOnShowListener {
            currentStream?.stop()
            if (VideoSourcePolicy.shouldStartPhoneCamera(phoneSource)) {
                startPhonePreviewOn(full)
            } else {
                val camera = activeCamera
                if (camera != null) {
                    val direct = camera.direct || CameraTransportPolicy.sameSubnet(camera, LocalNetwork.ipv4Cidrs())
                    val url = if (direct) CameraDirectUrls.streamUrl(camera) else api.cameraRawStreamUrl(camera.id)
                    full.startStream(
                        url,
                        inferenceMode,
                        camera.name,
                        camera.takeIf { direct },
                        preferences.onDeviceConfidence,
                        preferences.onDeviceDebounceFrames,
                        preferences.onDeviceCooldownSeconds * 1000L,
                        remoteDetectorFor(inferenceMode),
                        ::onDetection,
                        ::onStreamStatus,
                    )
                }
            }
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        dialog.setOnDismissListener {
            full.stop()
            main.postDelayed(
                {
                    if (screen == Screen.MONITOR && currentStream != null) startPreview()
                },
                180L,
            )
        }
        dialog.setContentView(root)
        dialog.show()
    }

    private fun showNewsAndVersion() {
        val p = palette
        val (_, body) = fullScreenModal("版本与洛洛屋动态", "v${BuildConfig.VERSION_NAME}")
        val hero = ImageView(this).apply {
            setImageResource(R.drawable.farm_guardian_mark)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        body.addView(hero, LinearLayout.LayoutParams(dp(104), dp(104)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val versionTitle = text("正在读取版本...", 18f, p.text, true)
        val versionBody = text("", 12f, p.muted)
        body.addView(versionTitle.matchWidth().margins(top = 15))
        body.addView(versionBody.matchWidth().margins(top = 8))
        val newsTitle = text("正在读取洛洛屋动态...", 18f, p.text, true)
        val newsBody = text("", 12f, p.muted)
        body.addView(WebUi.spacer(this, 18))
        body.addView(newsTitle.matchWidth())
        body.addView(newsBody.matchWidth().margins(top = 8))
        io(
            {
                val version = runCatching {
                    AppUpdateClient(HugoApiEndpoints.version(HugoApiEndpoints.defaultBaseUrl)).fetch()
                }.getOrNull()
                val news = runCatching {
                    AppNewsClient(HugoApiEndpoints.news(HugoApiEndpoints.defaultBaseUrl)).fetch()
                }.getOrNull()
                version to news
            },
            success = { (version, news) ->
                latestUpdate = version ?: latestUpdate
                latestNews = news ?: latestNews
                versionTitle.text = version?.let { "${it.versionName} · ${it.publishedAt}" } ?: "暂无版本信息"
                versionBody.text = version?.changelog?.ifBlank { "当前没有更新说明。" } ?: "Hugo/版本接口暂时不可用。"
                newsTitle.text = news?.title ?: "暂无洛洛屋动态"
                newsBody.text = news?.news.orEmpty()
                markApiContentSeen(version, news)
                updateHomeHeading()
            },
            error = {
                versionTitle.text = "读取失败"
                versionBody.text = readableError(it)
            },
        )
    }

    private fun updateHomeHeading() {
        heroTitle?.text = latestNews?.title?.ifBlank { null } ?: "我是小洛洛，与你相伴每一天 🐕。"
        heroSubtitle?.text = latestNews?.news?.ifBlank { null }
            ?: "打开画面、切换设备、查看告警。复杂的连接与识别，都安静地留在幕后。"
    }

    private fun checkApiContent() {
        if (apiContentChecking) return
        apiContentChecking = true
        io(
            {
                val update = runCatching {
                    AppUpdateClient(HugoApiEndpoints.version(HugoApiEndpoints.defaultBaseUrl)).fetch()
                }.getOrNull()
                val news = runCatching {
                    AppNewsClient(HugoApiEndpoints.news(HugoApiEndpoints.defaultBaseUrl)).fetch()
                }.getOrNull()
                update to news
            },
            success = { (update, news) ->
                apiContentChecking = false
                latestUpdate = update ?: latestUpdate
                latestNews = news ?: latestNews
                updateHomeHeading()
                if (ApiContentPolicy.isUnseen(
                        update,
                        news,
                        preferences.appVersionSeenKey,
                        preferences.appNewsSeenKey,
                    )
                ) {
                    showApiContentDialog(update, news)
                }
            },
            error = { apiContentChecking = false },
        )
    }

    private fun showApiContentDialog(update: AppUpdateInfo?, news: AppNewsInfo?) {
        if (apiContentDialog?.isShowing == true) return
        val p = palette
        val subtitle = when {
            update != null && news != null -> "版本接口与洛洛屋动态已有新内容"
            update != null -> "版本接口内容已更新"
            else -> "洛洛屋动态接口内容已更新"
        }
        val (dialog, body) = fullScreenModal(
            "API 内容已更新",
            subtitle,
            onDismiss = {
                apiContentDialog = null
                markApiContentSeen(update, news)
            },
        )
        apiContentDialog = dialog
        if (update != null) {
            val updateTitle = "版本接口 · v${update.versionName}" +
                if (update.publishedAt.isBlank()) "" else " · ${update.publishedAt}"
            body.addView(text(updateTitle, 17f, p.text, true).matchWidth())
            body.addView(
                text(update.changelog.ifBlank { "版本接口没有附加更新说明。" }, 13f, p.text)
                    .matchWidth().margins(top = 8),
            )
        }
        if (news != null) {
            body.addView(
                text("洛洛屋动态 · ${news.title}", 17f, p.text, true)
                    .matchWidth().margins(top = if (update == null) 0 else 20),
            )
            if (news.subtitle.isNotBlank()) {
                body.addView(text(news.subtitle, 12f, p.primaryDark, true).matchWidth().margins(top = 6))
            }
            body.addView(text(news.news.ifBlank { "动态接口没有附加正文。" }, 13f, p.text).matchWidth().margins(top = 8))
            if (news.subnews.isNotBlank()) {
                body.addView(text(news.subnews, 12f, p.muted).matchWidth().margins(top = 8))
            }
            if (news.publishedAt.isNotBlank()) {
                body.addView(text(news.publishedAt, 10f, p.muted).matchWidth().margins(top = 8))
            }
        }
        val downloadUrl = update?.downloadUrl.orEmpty()
        if (downloadUrl.isNotBlank()) {
            body.addView(
                WebUi.button(this, p, "打开下载地址") {
                    runCatching {
                        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(downloadUrl)))
                    }.onFailure { toast("无法打开下载地址") }
                }.matchWidth().margins(top = 20),
            )
        }
        body.addView(
            WebUi.button(this, p, "知道了", false) { dialog.dismiss() }
                .matchWidth().margins(top = 10),
        )
    }

    private fun markApiContentSeen(update: AppUpdateInfo?, news: AppNewsInfo?) {
        if (update != null) preferences.appVersionSeenKey = ApiContentPolicy.versionKey(update)
        if (news != null) preferences.appNewsSeenKey = AppNewsPolicy.seenKey(news)
    }

    private fun requestLogout() {
        if (!api.hasSession()) {
            api.clearSession()
            finishLogout()
            return
        }
        io(
            { api.logout() },
            success = { finishLogout() },
            error = {
                api.clearSession()
                finishLogout()
            },
        )
    }

    private fun finishLogout() {
        serverSource = false
        directOnly = false
        phoneSource = false
        preferences.lanOnlyMode = false
        preferences.phoneOnlyMode = false
        showEntry()
    }

    private fun refreshCurrent() {
        when (screen) {
            Screen.ENTRY -> showEntry()
            Screen.LOGIN -> showLogin(false)
            Screen.REGISTER -> showLogin(true)
            Screen.HOME -> showDashboard()
            Screen.MONITOR -> showMonitor()
            Screen.DEVICES -> showDevices()
        }
    }


    private fun applySafeInsets(view: View) {
        view.setOnApplyWindowInsetsListener { target, insets ->
            target.setPadding(
                0,
                insets.systemWindowInsetTop,
                0,
                insets.systemWindowInsetBottom,
            )
            insets
        }
        view.requestApplyInsets()
    }

    private fun stopMonitor() {
        polling = false
        phonePreviewGeneration++
        main.removeCallbacks(statusTick)
        sensors.removeCallbacks(sensorTick)
        currentStream?.stop()
        currentStream = null
        monitorFrame = null
        streamStatusView = null
        monitorSourceButtons = emptyMap()
        phoneLensButtons = emptyMap()
        orientationButtons = emptyMap()
        ratioButtons = emptyMap()
        phoneLensGroup = null
        rosTopicAction = null
        deleteSourceAction = null
        displaySummary = null
        monitorReadout = null
        monitorStatus = null
        monitorConnection = null
        monitorPersons = null
        monitorDebounce = null
        monitorLastCheck = null
        monitorFps = null
        monitorLatency = null
        monitorFrames = null
        monitorUptime = null
        monitorSourceSpinner = null
        monitorSourceList = emptyList()
        sourceScanButton = null
        sourceScanProgress = null
        sourceScanStatus = null
        inferenceScanButton = null
        inferenceScanStatus = null
        monitorInferenceButtons.clear()
        sensorPanel = null
    }

    private fun resolveInference(preferred: InferenceMode?): InferenceMode =
        InferenceNodeCatalog.resolve(preferred, inferenceNodes, InferenceMode.NONE)

    private fun monitorPreviewLayoutParams(): LinearLayout.LayoutParams {
        val maxWidth = (resources.displayMetrics.widthPixels - dp(44)).coerceAtLeast(dp(220))
        val maxHeight = minOf(
            (resources.displayMetrics.heightPixels * 0.56f).toInt(),
            dp(420),
        ).coerceAtLeast(dp(220))
        val size = PreviewSizing.fit(
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            ratio = preferences.videoAspectRatio,
        )
        return LinearLayout.LayoutParams(size.width, size.height).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
    }

    private fun applyOrientation(mode: AppOrientationMode) {
        requestedOrientation = when (mode) {
            AppOrientationMode.AUTO -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            AppOrientationMode.PORTRAIT -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            AppOrientationMode.LANDSCAPE -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }

    private fun applySystemBars() {
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        if (Build.VERSION.SDK_INT >= 23) {
            window.decorView.systemUiVisibility = if (preferences.darkTheme) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
    }

    private fun setPage(view: View, animate: Boolean = false) {
        val generation = ++pageGeneration
        val page = view
        currentPageRoot?.findViewWithTag<ScrollView>(WebUi.PAGE_SCROLL_TAG)?.let { oldScroll ->
            currentPageScreen?.let { pageScrollPositions[it] = oldScroll.scrollY }
        }
        view.layoutParams = ViewGroup.LayoutParams(
            WebLayoutPolicy.fullWidthPx(resources.displayMetrics.widthPixels),
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        applySafeInsets(page)
        page.alpha = if (animate) 0f else 1f
        setContentView(page)
        currentPageRoot = page
        currentPageScreen = screen
        val restoreY = pageScrollPositions[screen] ?: 0
        if (animate) page.animate().alpha(1f).setDuration(240).start()
        page.post {
            if (generation == pageGeneration) {
                page.findViewWithTag<ScrollView>(WebUi.PAGE_SCROLL_TAG)?.scrollTo(0, restoreY)
            }
        }
        main.postDelayed({
            if (generation == pageGeneration) page.requestLayout()
        }, 40L)
    }

    private fun currentHeaderLabel(fallback: String? = null): String? =
        WebLayoutPolicy.userLabel(preferences.username, signedIn = true) ?: fallback

    private fun simpleSeek(onChanged: (Int) -> Unit) =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) onChanged(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        }

    private fun currentTime(): String =
        java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date())

    private fun readableError(error: Throwable): String =
        when (error) {
            is ApiException -> error.message ?: "HTTP ${error.statusCode}"
            else -> error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun <T> io(
        work: () -> T,
        success: (T) -> Unit,
        error: (Throwable) -> Unit,
    ) {
        worker.execute {
            runCatching(work)
                .onSuccess { result -> main.post { if (!isFinishing && !isDestroyed) success(result) } }
                .onFailure { failure -> main.post { if (!isFinishing && !isDestroyed) error(failure) } }
        }
    }

    private data class HomeData(
        val cameras: List<Camera>,
        val nodes: List<InferenceNode>,
        val sensors: SensorSnapshot?,
        val devices: List<DeviceSession>,
    )

    companion object {
        private const val SOURCE_PHONE = "phone"
        private const val SOURCE_CAMERA_PREFIX = "camera:"
        private const val CAMERA_PERMISSION_REQUEST = 2101
        private const val STORAGE_PERMISSION_REQUEST = 2102
        private const val DEBUG_OPEN_SETTINGS = "debug_open_settings"
        private const val DEBUG_OPEN_VERSION = "debug_open_version"
        private const val SENSOR_INTERVAL_MS = 3_000L
        private const val STATUS_INTERVAL_MS = 4_000L
        private const val API_CONTENT_INTERVAL_MS = 60_000L
    }
}

private class FullscreenGlyph(context: Context) : View(context) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = context.dp(1.8f).toFloat()
        strokeCap = android.graphics.Paint.Cap.ROUND
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val inset = context.dp(4).toFloat()
        val arm = context.dp(5).toFloat()
        val right = width - inset
        val bottom = height - inset
        canvas.drawLine(inset, inset, inset + arm, inset, paint)
        canvas.drawLine(inset, inset, inset, inset + arm, paint)
        canvas.drawLine(right, inset, right - arm, inset, paint)
        canvas.drawLine(right, inset, right, inset + arm, paint)
        canvas.drawLine(inset, bottom, inset + arm, bottom, paint)
        canvas.drawLine(inset, bottom, inset, bottom - arm, paint)
        canvas.drawLine(right, bottom, right - arm, bottom, paint)
        canvas.drawLine(right, bottom, right, bottom - arm, paint)
    }
}
