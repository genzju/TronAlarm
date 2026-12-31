package io.github.genzju.tronalarm.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsControllerCompat
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient
import io.github.genzju.tronalarm.ui.components.AppIconButton
import io.github.genzju.tronalarm.ui.components.AppSnackbarHost
import io.github.genzju.tronalarm.ui.components.showInstantMessage
import io.github.genzju.tronalarm.ui.theme.ZjuAlarmTheme
import io.github.genzju.tronalarm.ui.theme.resolveDarkTheme
import io.github.genzju.tronalarm.ui.theme.unifiedBarGrayColor
import io.github.genzju.tronalarm.util.AppCacheCleaner
import kotlinx.coroutines.launch

/**
 * 通用内置网页浏览器（承载学在浙大课程考试/随堂测试页、高德隐私权政策等）：
 * - 当 EXTRA_SYNC_ZJU_SESSION = true 时，首跳前自动同步当前活跃账号的学在浙大 Cookie（并支持 CAS 重定向单次自动登录与前台防息屏），免去外部浏览器重登；
 * - 当 EXTRA_SYNC_ZJU_SESSION = false 时，严禁同步浙大会话且关闭第三方 Cookie，安全隔离外部说明页；
 * - 零新增权限，支持电脑端/手机端切换、网页传感器屏蔽与顶栏外部浏览器兜底。
 */
class InAppWebViewerActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as ZjuRollcallApp
        val initialUrl = intent.getStringExtra(EXTRA_URL)?.trim().orEmpty()
        val initialTitle = intent.getStringExtra(EXTRA_TITLE)?.trim().orEmpty().ifBlank { "内置浏览器" }
        val syncZjuSession = intent.getBooleanExtra(EXTRA_SYNC_ZJU_SESSION, false)
        val lowerUrl = initialUrl.lowercase()
        if (!lowerUrl.startsWith("https://") && !lowerUrl.startsWith("http://")) {
            finish()
            return
        }
        if (syncZjuSession) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        setContent {
            val config by app.prefsStore.configFlow.collectAsState()
            val darkTheme = resolveDarkTheme(config.themeMode)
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
                val barGray = unifiedBarGrayColor()
                val pageBgArgb = MaterialTheme.colorScheme.background.toArgb()
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }

                var sessionReady by remember { mutableStateOf(!syncZjuSession) }
                var zjuSession by remember { mutableStateOf<ZjuTronAlarmClient.ZhiyunWebViewSession?>(null) }
                var webViewRef by remember { mutableStateOf<WebView?>(null) }
                var currentUrl by remember { mutableStateOf(initialUrl) }
                var pageTitle by remember { mutableStateOf(initialTitle) }
                var loadProgress by remember { mutableIntStateOf(15) }
                var canGoBack by remember { mutableStateOf(false) }
                var desktopMode by remember { mutableStateOf(false) }

                LaunchedEffect(syncZjuSession, initialUrl) {
                    if (syncZjuSession) {
                        val prepared = runCatching {
                            app.tronClient.prepareCoursesWebViewSession(initialUrl)
                        }.getOrNull()
                        if (prepared != null) {
                            runCatching {
                                app.zhiyunPreloadManager.syncCookiesForSession(prepared)
                            }
                            zjuSession = prepared
                        }
                        sessionReady = true
                    }
                }

                BackHandler(enabled = canGoBack) {
                    webViewRef?.goBack()
                }

                DisposableEffect(Unit) {
                    onDispose {
                        webViewRef?.apply {
                            stopLoading()
                            runCatching { clearCache(false) }
                            (parent as? ViewGroup)?.removeView(this)
                            destroy()
                        }
                        webViewRef = null
                    }
                }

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
                                        text = pageTitle,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = (if (desktopMode) "电脑端 · " else "") +
                                            currentUrl.removePrefix("https://").removePrefix("http://").take(46),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            actions = {
                                if (canGoBack) {
                                    AppIconButton(onClick = { webViewRef?.goBack() }) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "后退",
                                            tint = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                DesktopModeToggleIconButton(
                                    desktopMode = desktopMode,
                                    onToggle = {
                                        val next = !desktopMode
                                        desktopMode = next
                                        webViewRef?.let { wv ->
                                            BrowserUserAgentHelper.reloadWithMode(
                                                webView = wv,
                                                desktopMode = next,
                                                mobileWideViewPort = true,
                                                fallbackUrl = currentUrl.ifBlank { initialUrl }
                                            )
                                        }
                                        scope.launch {
                                            snackbarHostState.showInstantMessage(
                                                if (next) "已切换至电脑端界面" else "已切回手机端界面"
                                            )
                                        }
                                    }
                                )
                                AppIconButton(onClick = { webViewRef?.reload() }) {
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
                        if (!sessionReady) {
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
                                        text = "正在同步当前账号学在浙大会话...",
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
                            AndroidView(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                factory = { ctx ->
                                    AppCacheCleaner.markChromiumInitialized()
                                    var autoLoginSubmitted = false
                                    WebView(ctx).apply {
                                        setBackgroundColor(pageBgArgb)
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        isFocusable = true
                                        isFocusableInTouchMode = true

                                        AppCacheCleaner.markChromiumInitialized()
                                        val cm = CookieManager.getInstance()
                                        cm.setAcceptCookie(true)
                                        cm.setAcceptThirdPartyCookies(this, syncZjuSession)

                                        settings.apply {
                                            javaScriptEnabled = true
                                            domStorageEnabled = true
                                            cacheMode = WebSettings.LOAD_DEFAULT
                                            setGeolocationEnabled(false)
                                            mediaPlaybackRequiresUserGesture = !syncZjuSession
                                            setSupportZoom(true)
                                            builtInZoomControls = true
                                            displayZoomControls = false
                                            mixedContentMode = if (syncZjuSession) {
                                                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                            } else {
                                                WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                            }
                                        }
                                        BrowserUserAgentHelper.applyMode(
                                            webView = this,
                                            desktopMode = desktopMode,
                                            mobileWideViewPort = true
                                        )

                                        webChromeClient = object : WebChromeClient() {
                                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                                loadProgress = newProgress
                                            }

                                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                                val clean = title?.trim().orEmpty()
                                                if (clean.isNotEmpty() && !clean.startsWith("http")) {
                                                    pageTitle = clean
                                                }
                                            }

                                            override fun onPermissionRequest(request: PermissionRequest?) {
                                                request?.deny()
                                            }

                                            override fun onGeolocationPermissionsShowPrompt(
                                                origin: String?,
                                                callback: GeolocationPermissions.Callback?
                                            ) {
                                                callback?.invoke(origin, false, false)
                                            }
                                        }

                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): Boolean {
                                                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                                return scheme != "http" && scheme != "https"
                                            }

                                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                                super.onPageStarted(view, url, favicon)
                                                val u = url.orEmpty()
                                                if (u.isNotBlank() && u != "about:blank") {
                                                    currentUrl = u
                                                }
                                                canGoBack = view?.canGoBack() == true
                                                view?.evaluateJavascript(BrowserUserAgentHelper.BLOCK_WEB_SENSORS_JS, null)
                                                if (desktopMode) {
                                                    view?.evaluateJavascript(BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS, null)
                                                }
                                            }

                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                super.onPageFinished(view, url)
                                                val u = url.orEmpty()
                                                if (u.isNotBlank() && u != "about:blank") {
                                                    currentUrl = u
                                                }
                                                canGoBack = view?.canGoBack() == true
                                                view?.evaluateJavascript(BrowserUserAgentHelper.BLOCK_WEB_SENSORS_JS, null)
                                                if (desktopMode) {
                                                    view?.evaluateJavascript(BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS, null)
                                                }
                                                val activeSess = zjuSession
                                                if (syncZjuSession &&
                                                    !autoLoginSubmitted &&
                                                    u.contains("zjuam.zju.edu.cn/cas/login") &&
                                                    activeSess != null &&
                                                    activeSess.studentId.isNotBlank() &&
                                                    activeSess.password.isNotEmpty()
                                                ) {
                                                    autoLoginSubmitted = true
                                                    view?.evaluateJavascript(
                                                        BrowserUserAgentHelper.buildAutoCasLoginJs(
                                                            activeSess.studentId,
                                                            activeSess.password
                                                        ),
                                                        null
                                                    )
                                                }
                                            }
                                        }

                                        webViewRef = this
                                        loadUrl(initialUrl)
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
        const val EXTRA_URL = "in_app_web_url"
        const val EXTRA_TITLE = "in_app_web_title"
        const val EXTRA_SYNC_ZJU_SESSION = "in_app_web_sync_zju_session"

        fun createIntent(
            context: Context,
            url: String,
            title: String = "",
            syncZjuSession: Boolean = false
        ): Intent = Intent(context, InAppWebViewerActivity::class.java).apply {
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_SYNC_ZJU_SESSION, syncZjuSession)
        }

        /**
         * 优先使用内置浏览器打开网页，若异常则自动回退外部浏览器
         */
        fun openPreferred(
            context: Context,
            url: String,
            title: String = "",
            syncZjuSession: Boolean = false
        ): Result<Unit> = runCatching {
            val intent = createIntent(
                context = context,
                url = url,
                title = title,
                syncZjuSession = syncZjuSession
            ).apply {
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }.recoverCatching {
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(fallback)
        }
    }
}
