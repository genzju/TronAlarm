package io.github.genzju.tronalarm.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.qr.QrImageDecoder
import io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler
import io.github.genzju.tronalarm.service.RollcallMonitorService
import io.github.genzju.tronalarm.ui.components.AppSnackbarHost
import io.github.genzju.tronalarm.ui.components.CameraQrScannerDialog
import io.github.genzju.tronalarm.ui.components.showInstantMessage
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.ZjuAlarmTheme
import io.github.genzju.tronalarm.ui.theme.resolveDarkTheme
import io.github.genzju.tronalarm.ui.theme.unifiedBarGrayColor
import io.github.genzju.tronalarm.util.GithubReleaseInfo
import io.github.genzju.tronalarm.util.HyperOsPermissionHelper
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var pendingShortcutIntent = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        captureActionIntentIfAny(intent)
        val app = application as ZjuRollcallApp
        HyperOsPermissionHelper.applyExcludeFromRecents(this, app.prefsStore.configFlow.value.hideFromRecents)

        if (app.prefsStore.monitorEnabledByUser &&
            !app.orchestrator.runtimeStateFlow.value.isServiceRunning &&
            app.prefsStore.hasCredentialsOrCookies()
        ) {
            runCatching { RollcallMonitorService.start(this) }
        }

        setContent {
            val config by app.prefsStore.configFlow.collectAsState()
            val darkTheme = resolveDarkTheme(config.themeMode)
            val shortcutIntent by pendingShortcutIntent
            SideEffect {
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            ZjuAlarmTheme(
                themeMode = config.themeMode,
                animationMode = config.animationMode,
                darkTheme = darkTheme
            ) {
                MainAppScaffold(
                    app = app,
                    shortcutIntent = shortcutIntent,
                    onShortcutIntentConsumed = { pendingShortcutIntent.value = null }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as ZjuRollcallApp
        if (app.prefsStore.monitorEnabledByUser &&
            !app.orchestrator.runtimeStateFlow.value.isServiceRunning &&
            app.prefsStore.hasCredentialsOrCookies()
        ) {
            RollcallMonitorService.start(this)
        }
        DailyOnlineCheckScheduler.scheduleNextDailyAlarm(applicationContext)
        DailyOnlineCheckScheduler.triggerIfDueAsync(
            app = app,
            context = applicationContext,
            requireAfterScheduledTime = false,
            source = "APP_OPEN"
        )
        app.applicationScope.launch {
            app.updateChecker.checkQuietlyIfDue(
                hasNetwork = HyperOsPermissionHelper.hasActiveNetworkConnection(applicationContext)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as ZjuRollcallApp
        HyperOsPermissionHelper.applyExcludeFromRecents(this, app.prefsStore.configFlow.value.hideFromRecents)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureActionIntentIfAny(intent)
        val app = application as ZjuRollcallApp
        HyperOsPermissionHelper.applyExcludeFromRecents(this, app.prefsStore.configFlow.value.hideFromRecents)
    }

    private fun captureActionIntentIfAny(incoming: Intent?) {
        if (incoming == null) return
        val act = incoming.action
        val hasShortcutAction = act == ACTION_SHORTCUT_POLL_NOW ||
            act == ACTION_SHORTCUT_CAMERA_QR ||
            act == ACTION_SHORTCUT_QR_RELAY
        val hasOpenTab = incoming.hasExtra(EXTRA_OPEN_TAB)
        if (hasShortcutAction || hasOpenTab) {
            pendingShortcutIntent.value = incoming
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val ACTION_SHORTCUT_POLL_NOW = "io.github.genzju.tronalarm.ACTION_SHORTCUT_POLL_NOW"
        const val ACTION_SHORTCUT_CAMERA_QR = "io.github.genzju.tronalarm.ACTION_SHORTCUT_CAMERA_QR"
        const val ACTION_SHORTCUT_QR_RELAY = "io.github.genzju.tronalarm.ACTION_SHORTCUT_QR_RELAY"
    }
}

@Composable
private fun MainAppScaffold(
    app: ZjuRollcallApp,
    shortcutIntent: Intent?,
    onShortcutIntentConsumed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val barGray = unifiedBarGrayColor()
    // 监听软键盘收起第一帧零延迟消光标；仅当输入框刚切换获焦时自动启用安全键盘换盘保护
    val mainImeFocusGuard = remember { ImeFocusGuard() }

    fun showInstantSnackbar(message: String) {
        scope.launch {
            snackbarHostState.showInstantMessage(message)
        }
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selfCheckInitialPopDone by rememberSaveable { mutableStateOf(false) }
    var showCameraScanner by remember { mutableStateOf(false) }
    var numberInputTarget by remember { mutableStateOf<RollcallTask?>(null) }
    var webLoginBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var updateDialogRelease by remember { mutableStateOf<GithubReleaseInfo?>(null) }

    val config by app.prefsStore.configFlow.collectAsState()
    val availableUpdate by app.updateChecker.availableUpdateFlow.collectAsState()
    val presetOverrides by app.prefsStore.presetOverridesFlow.collectAsState()
    val runtime by app.orchestrator.runtimeStateFlow.collectAsState()
    val activeTasks by app.orchestrator.activeTasksFlow.collectAsState()
    val activeExams by app.orchestrator.activeExamsFlow.collectAsState()
    val waitingStates by app.orchestrator.waitingStatesFlow.collectAsState()
    val courseBindings by app.prefsStore.courseBindingsFlow.collectAsState()
    val courseSchedules by app.prefsStore.courseSchedulesFlow.collectAsState()
    val excludedPollingCourses by app.prefsStore.excludedPollingCoursesFlow.collectAsState()
    val customPollingWindows by app.prefsStore.customPollingWindowsFlow.collectAsState()
    val academicCalendar by app.prefsStore.academicCalendarFlow.collectAsState()
    val savedAccounts by app.prefsStore.savedAccountsFlow.collectAsState()
    val activeAccountId by app.prefsStore.activeAccountIdFlow.collectAsState()
    val history by app.prefsStore.historyFlow.collectAsState()
    val guardStats by app.prefsStore.guardStatsFlow.collectAsState()

    LaunchedEffect(shortcutIntent) {
        val incoming = shortcutIntent ?: return@LaunchedEffect
        onShortcutIntentConsumed()
        when (incoming.action) {
            MainActivity.ACTION_SHORTCUT_POLL_NOW -> {
                selectedTab = 0
                val res = app.orchestrator.pollOnce(isManual = true)
                val msg = res.fold(
                    onSuccess = { list ->
                        val ongoing = list.count { it.isOngoing }
                        if (ongoing > 0) "立即巡检完成 · 发现 $ongoing 场进行中点名" else "立即巡检完成 · 暂无进行中点名"
                    },
                    onFailure = { "巡检失败：${it.message ?: "请检查网络或登录状态"}" }
                )
                showInstantSnackbar(msg)
            }
            MainActivity.ACTION_SHORTCUT_CAMERA_QR -> {
                selectedTab = 0
                showCameraScanner = true
            }
            MainActivity.ACTION_SHORTCUT_QR_RELAY -> {
                runCatching {
                    context.startActivity(Intent(context, QrRelayActivity::class.java))
                }.onFailure { err ->
                    showInstantSnackbar("无法打开实时中继页面：${err.message}")
                }
            }
            else -> {
                if (incoming.hasExtra(MainActivity.EXTRA_OPEN_TAB)) {
                    selectedTab = incoming.getIntExtra(MainActivity.EXTRA_OPEN_TAB, 0).coerceIn(0, 2)
                }
            }
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        RollcallMonitorService.start(context)
    }

    val webLoginLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            webLoginBanner = true to "网页登录会话导入成功"
            scope.launch {
                app.orchestrator.resetForAccountSwitch()
                app.orchestrator.pollOnce()
            }
        }
    }

    val qrImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val decoded = QrImageDecoder.decodeFromUri(context, uri)
                if (decoded.isFailure) {
                    showInstantSnackbar(
                        decoded.exceptionOrNull()?.message ?: "未能识别图片中的二维码"
                    )
                } else {
                    val (res, course) = app.orchestrator.signWithQrPayload(decoded.getOrThrow())
                    showInstantSnackbar("[$course] ${res.message}")
                }
            }
        }
    }

    if (showCameraScanner) {
        CameraQrScannerDialog(
            onQrDetected = { rawQr ->
                showCameraScanner = false
                scope.launch {
                    val (res, course) = app.orchestrator.signWithQrPayload(rawQr)
                    showInstantSnackbar("[$course] ${res.message}")
                }
            },
            onDismiss = { showCameraScanner = false }
        )
    }

    numberInputTarget?.let { target ->
        NumberManualInputDialog(
            task = target,
            onOpenZhiyun = {
                runCatching {
                    context.startActivity(
                        ZhiyunBrowserActivity.createIntent(
                            context = context,
                            courseTitle = target.courseTitle,
                            teacherName = target.teacherName
                        )
                    )
                }.onFailure { err ->
                    showInstantSnackbar("打开智云课堂失败：${err.message}")
                }
            },
            onConfirm = { code ->
                numberInputTarget = null
                scope.launch {
                    val res = app.orchestrator.manualSignNumber(
                        rollcallId = target.rollcallId,
                        courseTitle = target.courseTitle,
                        code = code,
                        courseId = target.courseId
                    )
                    showInstantSnackbar(res.message)
                    app.orchestrator.pollOnce()
                }
            },
            onDismiss = { numberInputTarget = null }
        )
    }

    // 全面屏适配：移除最顶部深蓝色横幅，顶部状态栏与底部手势导航栏沉浸式融入界面
    CompositionLocalProvider(LocalImeFocusGuard provides mainImeFocusGuard) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        bottomBar = {
            AppBottomNavigationBar(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
                containerColor = barGray
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            ClearFocusOnImeDismissed(guard = mainImeFocusGuard)
            val animMode = LocalAppAnimationMode.current
            val isLoggedIn = remember(savedAccounts, activeAccountId) {
                activeAccountId.isNotBlank() && savedAccounts.any { acc ->
                    acc.accountId == activeAccountId &&
                        (acc.hasSavedCookies || (acc.studentId.isNotBlank() && acc.hasSavedPassword))
                }
            }

            @Composable
            fun RenderTabContent(tab: Int) {
                when (tab) {
                    0 -> DashboardTab(
                        app = app,
                        config = config,
                        activeAccountId = activeAccountId,
                        isLoggedIn = isLoggedIn,
                        runtime = runtime,
                        tasks = activeTasks,
                        exams = activeExams,
                        waitingStates = waitingStates,
                        courseSchedules = courseSchedules,
                        excludedPollingCourses = excludedPollingCourses,
                        customPollingWindows = customPollingWindows,
                        academicCalendar = academicCalendar,
                        guardStats = guardStats,
                        shouldPlayInitialSelfCheckPop = !selfCheckInitialPopDone,
                        onInitialSelfCheckPopConsumed = { selfCheckInitialPopDone = true },
                        onToggleService = { enable ->
                            if (enable) {
                                if (!isLoggedIn && !app.prefsStore.hasCredentialsOrCookies()) {
                                    showInstantSnackbar("请先前往「浙大与定位」页登录学在浙大账号")
                                    selectedTab = 1
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    RollcallMonitorService.start(context)
                                }
                            } else {
                                RollcallMonitorService.stop(context)
                            }
                        },
                        onPickQrImage = { qrImagePickerLauncher.launch("image/*") },
                        onOpenQrCamera = { showCameraScanner = true },
                        onRequestNumberDialog = { task -> numberInputTarget = task },
                        onManualRadarSign = { task ->
                            scope.launch {
                                val res = app.orchestrator.manualSignRadarOrNormal(task)
                                showInstantSnackbar(res.message)
                                app.orchestrator.pollOnce()
                            }
                        },
                        onShowMessage = { msg -> showInstantSnackbar(msg) },
                        availableUpdate = availableUpdate,
                        onOpenUpdateDialog = { rel -> updateDialogRelease = rel },
                        onDismissUpdateBanner = { tag -> app.updateChecker.ignoreReleaseVersion(tag) }
                    )

                    1 -> ZjuAndLocationTab(
                        app = app,
                        config = config,
                        presetOverrides = presetOverrides,
                        courseBindings = courseBindings,
                        excludedPollingCourses = excludedPollingCourses,
                        savedAccounts = savedAccounts,
                        activeAccountId = activeAccountId,
                        externalAuthBanner = webLoginBanner,
                        onClearExternalBanner = { webLoginBanner = null },
                        onOpenWebLogin = { clearCookiesFirst ->
                            val intent = Intent(context, WebLoginActivity::class.java).apply {
                                putExtra(WebLoginActivity.EXTRA_CLEAR_COOKIES_FIRST, clearCookiesFirst)
                            }
                            webLoginLauncher.launch(intent)
                        },
                        onShowMessage = { msg -> showInstantSnackbar(msg) }
                    )

                    2 -> AlarmSettingsTab(
                        app = app,
                        config = config,
                        entries = history,
                        guardStats = guardStats,
                        availableUpdate = availableUpdate,
                        onOpenUpdateDialog = { rel -> updateDialogRelease = rel },
                        onShowMessage = { msg -> showInstantSnackbar(msg) }
                    )
                }
            }

            // 始终保留单一 AnimatedContent 节点：切换「页面动效」模式时绝不重建页面树，避免「更多功能」异常收起
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    AppMotion.tabPageTransform(
                        mode = animMode,
                        forward = targetState > initialState
                    )
                },
                label = "mainTabTransition"
            ) { tab ->
                RenderTabContent(tab)
            }

            updateDialogRelease?.let { rel ->
                UpdateAvailableDialog(
                    release = rel,
                    onDownloadApk = {
                        updateDialogRelease = null
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rel.preferredOpenUrl)))
                        }.onFailure { err ->
                            showInstantSnackbar("无法打开下载链接：${err.message}")
                        }
                    },
                    onOpenReleasePage = {
                        updateDialogRelease = null
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rel.htmlUrl)))
                        }.onFailure { err ->
                            showInstantSnackbar("无法打开 Release 页面：${err.message}")
                        }
                    },
                    onOpenExternalLink = { url ->
                        if (url.startsWith("https://", ignoreCase = true)) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure { err ->
                                showInstantSnackbar("无法打开链接：${err.message}")
                            }
                        }
                    },
                    onIgnoreVersion = {
                        app.updateChecker.ignoreReleaseVersion(rel.tagName)
                        updateDialogRelease = null
                        showInstantSnackbar("已忽略 ${rel.tagName} 提醒，后续有更新版本时将再次提示")
                    },
                    onDismiss = { updateDialogRelease = null }
                )
            }
        }
    }
    }
}
