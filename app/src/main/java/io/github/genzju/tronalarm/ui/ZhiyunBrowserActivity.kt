package io.github.genzju.tronalarm.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper
import io.github.genzju.tronalarm.ui.components.AppIconButton
import io.github.genzju.tronalarm.ui.components.AppSnackbarHost
import io.github.genzju.tronalarm.ui.components.showInstantMessage
import io.github.genzju.tronalarm.ui.theme.ZjuAlarmTheme
import io.github.genzju.tronalarm.ui.theme.resolveDarkTheme
import io.github.genzju.tronalarm.ui.theme.unifiedBarGrayColor
import kotlinx.coroutines.launch

/**
 * 内置智云课堂浏览器：
 * 1. 若刚因数字/扫码报警在后台静音预热了当前课程直播间，打开时直接无感接管该 WebView（零重载、免 5 秒片头、保留已加载实时转文字）；
 * 2. 否则即时同步当前活跃账号会话 Cookie 与 _token，直接进入当前课程直播间而非选课首页；
 * 3. 支持网页播放器全屏横屏回调（onShowCustomView / onHideCustomView）及顶栏一键横竖屏切换，便于清晰查看投影画面。
 */
class ZhiyunBrowserActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as ZjuRollcallApp
        val courseTitle = intent.getStringExtra(EXTRA_COURSE_TITLE).orEmpty()
        val teacherName = intent.getStringExtra(EXTRA_TEACHER_NAME).orEmpty()

        setContent {
            val config by app.prefsStore.configFlow.collectAsState()
            val darkTheme = resolveDarkTheme(config.themeMode)
            var customFullscreenView by remember { mutableStateOf<View?>(null) }
            var customFullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
            var manualLandscape by remember { mutableStateOf(false) }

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

            LaunchedEffect(customFullscreenView != null, manualLandscape) {
                requestedOrientation = if (customFullscreenView != null || manualLandscape) {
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
                val pageBgArgb = MaterialTheme.colorScheme.background.toArgb()
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }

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
                                            text = currentUrl.removePrefix("https://").take(46),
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
                                    AppIconButton(onClick = { manualLandscape = !manualLandscape }) {
                                        Icon(
                                            Icons.Default.ScreenRotation,
                                            contentDescription = if (manualLandscape) "切回竖屏" else "横屏观看",
                                            tint = if (manualLandscape) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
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
    }
}
