package io.github.genzju.tronalarm.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.model.RollcallType
import io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper
import io.github.genzju.tronalarm.ui.components.AppButton
import io.github.genzju.tronalarm.ui.components.AppIconButton
import io.github.genzju.tronalarm.ui.components.AppOutlinedButton
import io.github.genzju.tronalarm.ui.components.AppSnackbarHost
import io.github.genzju.tronalarm.ui.components.AppTonalButton
import io.github.genzju.tronalarm.ui.components.showInstantMessage
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.AppSpacing
import io.github.genzju.tronalarm.ui.theme.ExpandableSection
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.ZjuAlarmTheme
import io.github.genzju.tronalarm.ui.theme.appStatusColors
import io.github.genzju.tronalarm.ui.theme.appSubCardColor
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor
import io.github.genzju.tronalarm.ui.theme.pressBounceClickable
import io.github.genzju.tronalarm.ui.theme.resolveDarkTheme
import io.github.genzju.tronalarm.ui.theme.unifiedBarGrayColor
import kotlinx.coroutines.launch

/**
 * 内置智云课堂浏览器：
 * 1. 若刚因数字/扫码报警在后台静音预热了当前课程直播间，打开时直接无感接管该 WebView（零重载、免 5 秒片头、保留已加载实时转文字）；
 * 2. 否则即时同步当前活跃账号会话 Cookie 与 _token，直接进入当前课程直播间而非选课首页；
 * 3. 支持网页播放器全屏横屏回调、顶栏一键切换电脑端/手机端界面（纯桌面 UA，无 Android 标识）、前台防息屏，
 *    以及存在进行中数字点名时的内嵌 4 位数字签到码快捷输入浮层（免切页秒签）。
 */
class ZhiyunBrowserActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 仅在内置智云课堂前台可见期间保持屏幕常亮，退出页面后自动恢复系统息屏策略（零新增权限）
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as ZjuRollcallApp
        val courseTitle = intent.getStringExtra(EXTRA_COURSE_TITLE).orEmpty()
        val teacherName = intent.getStringExtra(EXTRA_TEACHER_NAME).orEmpty()

        setContent {
            val config by app.prefsStore.configFlow.collectAsState()
            val activeTasks by app.orchestrator.activeTasksFlow.collectAsState()
            val darkTheme = resolveDarkTheme(config.themeMode)
            var customFullscreenView by remember { mutableStateOf<View?>(null) }
            var customFullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

            SideEffect {
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                val inVideoFullscreen = customFullscreenView != null
                controller.isAppearanceLightStatusBars = !darkTheme && !inVideoFullscreen
                controller.isAppearanceLightNavigationBars = !darkTheme && !inVideoFullscreen
                if (inVideoFullscreen) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            LaunchedEffect(customFullscreenView != null) {
                requestedOrientation = if (customFullscreenView != null) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }

            ZjuAlarmTheme(
                themeMode = config.themeMode,
                animationMode = config.animationMode,
                darkTheme = darkTheme
            ) {
                val barGray = unifiedBarGrayColor()
                val status = appStatusColors()
                val pageBgArgb = MaterialTheme.colorScheme.background.toArgb()
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }

                val activeNumberTasks = remember(activeTasks) {
                    activeTasks.filter { it.type == RollcallType.NUMBER && it.needsAction }
                }
                val preferredNumberTask = remember(activeTasks, courseTitle) {
                    pickActiveNumberRollcall(activeTasks, courseTitle)
                }
                var cachedNumberTask by remember { mutableStateOf(preferredNumberTask) }
                if (preferredNumberTask != null) {
                    cachedNumberTask = preferredNumberTask
                }
                var showQuickNumberDialog by remember { mutableStateOf(false) }
                LaunchedEffect(activeNumberTasks.isEmpty()) {
                    if (activeNumberTasks.isEmpty()) {
                        showQuickNumberDialog = false
                    }
                }

                var entry by remember { mutableStateOf<ZhiyunPreloadManager.ManagedWebViewEntry?>(null) }
                var preparing by remember { mutableStateOf(true) }
                var currentUrl by remember { mutableStateOf(ZhiyunClassroomHelper.ZHIYUN_HOME_URL) }
                var loadProgress by remember { mutableIntStateOf(15) }
                var canGoBack by remember { mutableStateOf(false) }

                fun exitVideoFullscreen() {
                    val cb = customFullscreenCallback
                    customFullscreenCallback = null
                    customFullscreenView = null
                    runCatching { cb?.onCustomViewHidden() }
                }

                LaunchedEffect(courseTitle, teacherName) {
                    preparing = true
                    val ownerId = app.prefsStore.activeAccountIdFlow.value
                    val claimed = app.zhiyunPreloadManager.claimOrAwaitPreloaded(
                        ownerAccountId = ownerId,
                        courseTitle = courseTitle
                    )
                    val readyEntry = if (claimed != null) {
                        claimed.attachToActivity(this@ZhiyunBrowserActivity)
                        claimed.webView.setBackgroundColor(pageBgArgb)
                        if (claimed.isDesktopMode != app.prefsStore.configFlow.value.browserDesktopMode) {
                            claimed.switchDesktopMode(app.prefsStore.configFlow.value.browserDesktopMode)
                        }
                        claimed
                    } else {
                        val prepared = app.tronClient.prepareZhiyunWebViewSession(
                            courseTitle = courseTitle,
                            teacherName = teacherName
                        )
                        app.zhiyunPreloadManager.createManagedWebView(
                            hostContext = this@ZhiyunBrowserActivity,
                            session = prepared,
                            courseTitle = courseTitle,
                            teacherName = teacherName,
                            isOffscreenPreload = false,
                            pageBgArgb = pageBgArgb
                        )
                    }

                    readyEntry.onProgressChanged = { p -> loadProgress = p }
                    readyEntry.onUrlChanged = { u -> currentUrl = u }
                    readyEntry.onCanGoBackChanged = { back -> canGoBack = back }
                    readyEntry.onEnterCustomFullscreen = { view, cb ->
                        if (customFullscreenView != null) {
                            runCatching { cb.onCustomViewHidden() }
                        } else {
                            customFullscreenCallback = cb
                            customFullscreenView = view
                        }
                    }
                    readyEntry.onExitCustomFullscreen = {
                        customFullscreenCallback = null
                        customFullscreenView = null
                    }
                    currentUrl = readyEntry.currentUrl
                    loadProgress = readyEntry.loadProgress
                    canGoBack = readyEntry.canGoBack
                    entry = readyEntry
                    preparing = false
                }

                BackHandler(enabled = customFullscreenView != null || canGoBack) {
                    if (customFullscreenView != null) {
                        exitVideoFullscreen()
                    } else {
                        entry?.webView?.goBack()
                    }
                }

                DisposableEffect(Unit) {
                    onDispose {
                        exitVideoFullscreen()
                        entry?.destroySafely(applicationContext)
                        entry = null
                    }
                }

                if (showQuickNumberDialog && activeNumberTasks.isNotEmpty()) {
                    ZhiyunQuickNumberSignDialog(
                        tasks = activeNumberTasks,
                        initialTask = preferredNumberTask ?: activeNumberTasks.first(),
                        onSubmitCode = { targetTask, code ->
                            app.orchestrator.manualSignNumber(
                                rollcallId = targetTask.rollcallId,
                                courseTitle = targetTask.courseTitle,
                                code = code,
                                courseId = targetTask.courseId
                            )
                        },
                        onSignedSuccess = { targetTask, msg ->
                            showQuickNumberDialog = false
                            scope.launch {
                                snackbarHostState.showInstantMessage("《${targetTask.courseTitle}》$msg")
                            }
                        },
                        onDismiss = { showQuickNumberDialog = false }
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        snackbarHost = { AppSnackbarHost(snackbarHostState) },
                        topBar = {
                            TopAppBar(
                                navigationIcon = {
                                    AppIconButton(onClick = { finish() }) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "关闭",
                                            tint = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                },
                                title = {
                                    Column {
                                        Text(
                                            text = if (courseTitle.isNotBlank()) "智云课堂 · $courseTitle" else "智云课堂",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = (if (config.browserDesktopMode) "电脑端 · " else "") +
                                                currentUrl.removePrefix("https://").take(46),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                actions = {
                                    if (canGoBack) {
                                        AppIconButton(onClick = { entry?.webView?.goBack() }) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = "后退",
                                                tint = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                    DesktopModeToggleIconButton(
                                        desktopMode = config.browserDesktopMode,
                                        onToggle = {
                                            val next = !config.browserDesktopMode
                                            app.prefsStore.updateConfig { it.copy(browserDesktopMode = next) }
                                            entry?.switchDesktopMode(next)
                                            scope.launch {
                                                snackbarHostState.showInstantMessage(
                                                    if (next) "已切换至电脑端界面" else "已切回手机端界面"
                                                )
                                            }
                                        }
                                    )
                                    AppIconButton(onClick = { entry?.webView?.reload() }) {
                                        Icon(
                                            Icons.Default.Refresh,
                                            contentDescription = "刷新",
                                            tint = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    AppIconButton(
                                        onClick = {
                                            runCatching {
                                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                                            }.onFailure { err ->
                                                scope.launch {
                                                    snackbarHostState.showInstantMessage("打开外部浏览器失败：${err.message}")
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            Icons.Default.OpenInBrowser,
                                            contentDescription = "外部浏览器打开",
                                            tint = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = barGray,
                                    titleContentColor = MaterialTheme.colorScheme.onSurface
                                )
                            )
                        }
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            ExpandableSection(expanded = preferredNumberTask != null && customFullscreenView == null) {
                                val shownTask = preferredNumberTask ?: cachedNumberTask
                                if (shownTask != null) {
                                    Surface(
                                        color = status.danger.bg,
                                        border = BorderStroke(1.dp, status.danger.border),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.NotificationsActive,
                                                contentDescription = null,
                                                tint = status.danger.fg,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = if (activeNumberTasks.size > 1) {
                                                    "数字点名中 · ${shownTask.courseTitle} 等 ${activeNumberTasks.size} 场"
                                                } else {
                                                    "数字点名中 · ${shownTask.courseTitle}"
                                                },
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = status.danger.fg,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            AppButton(
                                                onClick = { showQuickNumberDialog = true },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                modifier = Modifier.height(30.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Dialpad,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("输码签到", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                            if (preparing || entry == null) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(34.dp))
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            text = "正在同步当前账号会话并直达课程直播间...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                if (loadProgress in 1..99) {
                                    LinearProgressIndicator(
                                        progress = { loadProgress / 100f },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                val readyEntry = entry!!
                                AndroidView(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    factory = { ctx ->
                                        FrameLayout(ctx).apply {
                                            layoutParams = ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                            (readyEntry.webView.parent as? ViewGroup)?.removeView(readyEntry.webView)
                                            addView(
                                                readyEntry.webView,
                                                FrameLayout.LayoutParams(
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                    ViewGroup.LayoutParams.MATCH_PARENT
                                                )
                                            )
                                        }
                                    },
                                    update = { container ->
                                        if (readyEntry.webView.parent !== container && !readyEntry.isDestroyed) {
                                            (readyEntry.webView.parent as? ViewGroup)?.removeView(readyEntry.webView)
                                            container.removeAllViews()
                                            container.addView(
                                                readyEntry.webView,
                                                FrameLayout.LayoutParams(
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                    ViewGroup.LayoutParams.MATCH_PARENT
                                                )
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // 网页播放器全屏视频浮层（隐藏系统栏并自动横屏）
                    val fsView = customFullscreenView
                    if (fsView != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    FrameLayout(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        (fsView.parent as? ViewGroup)?.removeView(fsView)
                                        addView(
                                            fsView,
                                            FrameLayout.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_COURSE_TITLE = "zhiyun_course_title"
        const val EXTRA_TEACHER_NAME = "zhiyun_teacher_name"

        fun createIntent(
            context: Context,
            courseTitle: String,
            teacherName: String = ""
        ): Intent = Intent(context, ZhiyunBrowserActivity::class.java).apply {
            putExtra(EXTRA_COURSE_TITLE, courseTitle)
            putExtra(EXTRA_TEACHER_NAME, teacherName)
        }

        /**
         * 从当前进行中的点名列表中挑出最匹配的未签数字口令点名（优先同名/包含匹配当前直播课程，否则取首条未签数字点名）
         */
        fun pickActiveNumberRollcall(
            tasks: List<RollcallTask>,
            courseTitle: String
        ): RollcallTask? {
            val candidates = tasks.filter { it.type == RollcallType.NUMBER && it.needsAction }
            if (candidates.isEmpty()) return null
            val targetNorm = ZhiyunClassroomHelper.normalizeCourseTitle(courseTitle)
            if (targetNorm.isNotEmpty()) {
                candidates.firstOrNull {
                    ZhiyunClassroomHelper.normalizeCourseTitle(it.courseTitle) == targetNorm
                }?.let { return it }
                candidates.firstOrNull {
                    val candNorm = ZhiyunClassroomHelper.normalizeCourseTitle(it.courseTitle)
                    candNorm.isNotEmpty() && (candNorm.contains(targetNorm) || targetNorm.contains(candNorm))
                }?.let { return it }
            }
            return candidates.first()
        }
    }
}

@Composable
private fun ZhiyunQuickNumberSignDialog(
    tasks: List<RollcallTask>,
    initialTask: RollcallTask,
    onSubmitCode: suspend (RollcallTask, String) -> io.github.genzju.tronalarm.data.model.SignResult,
    onSignedSuccess: (RollcallTask, String) -> Unit,
    onDismiss: () -> Unit
) {
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val status = appStatusColors()
    val scope = rememberCoroutineScope()

    var selectedRollcallId by remember(tasks.map { it.rollcallId }) {
        mutableStateOf(
            tasks.firstOrNull { it.rollcallId == initialTask.rollcallId }?.rollcallId
                ?: tasks.first().rollcallId
        )
    }
    val selectedTask = tasks.firstOrNull { it.rollcallId == selectedRollcallId } ?: tasks.first()
    var slots by remember(selectedTask.rollcallId) { mutableStateOf(List(4) { "" }) }
    var activeSlot by remember(selectedTask.rollcallId) { mutableIntStateOf(0) }
    var submitting by remember(selectedTask.rollcallId) { mutableStateOf(false) }
    var errorMessage by remember(selectedTask.rollcallId) { mutableStateOf<String?>(null) }
    val allFilled = slots.all { it.length == 1 }

    fun tapDigit(d: String) {
        if (submitting) return
        errorMessage = null
        val idx = activeSlot.coerceIn(0, 3)
        val next = slots.toMutableList()
        next[idx] = d
        slots = next
        val nextEmpty = (idx + 1..3).firstOrNull { next[it].isEmpty() }
            ?: (0 until idx).firstOrNull { next[it].isEmpty() }
        activeSlot = nextEmpty ?: (idx + 1).coerceAtMost(3)
    }

    fun tapBackspace() {
        if (submitting) return
        errorMessage = null
        val idx = activeSlot.coerceIn(0, 3)
        val next = slots.toMutableList()
        if (next[idx].isNotEmpty()) {
            next[idx] = ""
            slots = next
        } else if (idx > 0) {
            next[idx - 1] = ""
            slots = next
            activeSlot = idx - 1
        }
    }

    AppModalDialog(
        title = "快捷数字签到 · ${selectedTask.courseTitle}",
        onDismiss = { if (!submitting) onDismiss() },
        actions = {
            AppButton(
                enabled = allFilled && !submitting,
                onClick = {
                    if (!allFilled || submitting) return@AppButton
                    val code = slots.joinToString("")
                    submitting = true
                    errorMessage = null
                    scope.launch {
                        val res = try {
                            onSubmitCode(selectedTask, code)
                        } finally {
                            submitting = false
                        }
                        if (res.success) {
                            onSignedSuccess(selectedTask, res.message)
                        } else {
                            errorMessage = res.message.ifBlank { "签到失败，请核对 4 位数字码后重试" }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("正在提交签到...", fontWeight = FontWeight.Bold)
                } else {
                    Text("立即提交 4 位数字码", fontWeight = FontWeight.Bold)
                }
            }
        }
    ) {
        if (tasks.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)
            ) {
                tasks.forEach { item ->
                    val picked = item.rollcallId == selectedTask.rollcallId
                    Surface(
                        shape = AppShapes.Chip,
                        color = if (picked) MaterialTheme.colorScheme.primary else appSubCardColor(),
                        border = BorderStroke(
                            1.dp,
                            if (picked) MaterialTheme.colorScheme.primary else appSubtleBorderColor()
                        ),
                        modifier = Modifier
                            .clip(AppShapes.Chip)
                            .pressBounceClickable(
                                enabled = !submitting,
                                scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                onClick = { selectedRollcallId = item.rollcallId }
                            )
                    ) {
                        Text(
                            text = item.courseTitle,
                            fontSize = 11.5.sp,
                            fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                            color = if (picked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        Text(
            text = "无需离开直播间，直接输入 4 位数字口令即可秒签",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)
        ) {
            for (i in 0..3) {
                val isSelected = activeSlot == i
                val digit = slots[i]
                val boxBg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else appSubCardColor(),
                    animationSpec = colorSpec,
                    label = "zyOtpBg_$i"
                )
                val boxBorder by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else if (digit.isNotEmpty()) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    } else {
                        appSubtleBorderColor()
                    },
                    animationSpec = colorSpec,
                    label = "zyOtpBorder_$i"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .pressBounceClickable(
                            enabled = !submitting,
                            scaleDown = AppMotion.PRESS_SCALE_BUTTON,
                            onClick = { activeSlot = i }
                        )
                        .clip(AppShapes.SubCard)
                        .background(boxBg)
                        .border(if (isSelected) 1.8.dp else 1.dp, boxBorder, AppShapes.SubCard),
                    contentAlignment = Alignment.Center
                ) {
                    if (digit.isNotEmpty()) {
                        Text(
                            text = digit,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (isSelected) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .height(20.dp)
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(1.dp))
                        )
                    } else {
                        Text(
                            text = "•",
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    }
                }
            }
        }

        ExpandableSection(expanded = !errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage.orEmpty(),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = status.danger.fg,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(status.danger.bg, AppShapes.Chip)
                    .border(1.dp, status.danger.border, AppShapes.Chip)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        val padRows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9")
        )
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)) {
            padRows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)
                ) {
                    row.forEach { d ->
                        AppTonalButton(
                            enabled = !submitting,
                            onClick = { tapDigit(d) },
                            contentPadding = PaddingValues(0.dp),
                            shape = AppShapes.SubCard,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        ) {
                            Text(d, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)
            ) {
                AppOutlinedButton(
                    enabled = !submitting,
                    onClick = {
                        slots = List(4) { "" }
                        activeSlot = 0
                        errorMessage = null
                    },
                    contentPadding = PaddingValues(0.dp),
                    shape = AppShapes.SubCard,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Text("清空", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                AppTonalButton(
                    enabled = !submitting,
                    onClick = { tapDigit("0") },
                    contentPadding = PaddingValues(0.dp),
                    shape = AppShapes.SubCard,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Text("0", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                AppOutlinedButton(
                    enabled = !submitting,
                    onClick = { tapBackspace() },
                    contentPadding = PaddingValues(0.dp),
                    shape = AppShapes.SubCard,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "退格", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
