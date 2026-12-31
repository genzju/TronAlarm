package io.github.genzju.tronalarm.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsControllerCompat
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.ui.components.AppButton
import io.github.genzju.tronalarm.ui.components.AppIconButton
import io.github.genzju.tronalarm.ui.components.AppSnackbarHost
import io.github.genzju.tronalarm.ui.components.showInstantMessage
import io.github.genzju.tronalarm.ui.theme.AnimatedInlineState
import io.github.genzju.tronalarm.ui.theme.ZjuAlarmTheme
import io.github.genzju.tronalarm.ui.theme.resolveDarkTheme
import io.github.genzju.tronalarm.ui.theme.unifiedBarGrayColor
import io.github.genzju.tronalarm.util.AppCacheCleaner
import kotlinx.coroutines.launch

/**
 * 独立全面屏「浙大统一身份认证网页登录」页面
 */
class WebLoginActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as ZjuRollcallApp
        val cleanBase = app.prefsStore.configFlow.value.baseUrl
            .trim()
            .trimEnd('/')
            .ifEmpty { "https://courses.zju.edu.cn" }
        val startUrl = "$cleanBase/user/index"
        val clearCookiesFirst = intent.getBooleanExtra(EXTRA_CLEAR_COOKIES_FIRST, false)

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
                var webViewRef by remember { mutableStateOf<WebView?>(null) }
                var currentUrl by remember { mutableStateOf(startUrl) }
                var loadProgress by remember { mutableIntStateOf(10) }
                var verifying by remember { mutableStateOf(false) }
                var alreadyImported by remember { mutableStateOf(false) }
                var desktopMode by remember { mutableStateOf(false) }

                DisposableEffect(Unit) {
                    onDispose {
                        webViewRef?.apply {
                            stopLoading()
                            // 仅释放内存缓存，保留全应用共享磁盘缓存以加速智云课堂与网页登录二次打开（磁盘缓存由 AppCacheCleaner 统一清理）
                            runCatching { clearCache(false) }
                            (parent as? ViewGroup)?.removeView(this)
                            destroy()
                        }
                        webViewRef = null
                    }
                }

                fun tryImportAndFinish(manualClick: Boolean) {
                    if (verifying || alreadyImported) return
                    verifying = true
                    AppCacheCleaner.markChromiumInitialized()
                    val cm = CookieManager.getInstance()
                    cm.flush()
                    val coursesCk = cm.getCookie(cleanBase).orEmpty()
                    val identityCk = cm.getCookie("https://identity.zju.edu.cn")
                    val zjuamRootCk = cm.getCookie("https://zjuam.zju.edu.cn").orEmpty()
                    val zjuamCasCk = cm.getCookie("https://zjuam.zju.edu.cn/cas/login").orEmpty()
                    val zjuamCk = listOf(zjuamRootCk, zjuamCasCk)
                        .filter { it.isNotBlank() }
                        .joinToString("; ")
                        .ifBlank { null }

                    scope.launch {
                        val res = try {
                            app.tronClient.importWebViewCookies(
                                coursesCookieHeader = coursesCk,
                                identityCookieHeader = identityCk,
                                zjuamCookieHeader = zjuamCk
                            )
                        } finally {
                            verifying = false
                        }
                        if (res.isSuccess) {
                            if (alreadyImported) return@launch
                            alreadyImported = true
                            setResult(Activity.RESULT_OK)
                            finish()
                        } else if (manualClick) {
                            snackbarHostState.showInstantMessage(
                                res.exceptionOrNull()?.message ?: "请先在页面内完成登录"
                            )
                        }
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
                                        text = "浙大统一身份认证",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = (if (desktopMode) "电脑端 · " else "") +
                                            currentUrl.removePrefix("https://").take(42),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            actions = {
                                DesktopModeToggleIconButton(
                                    desktopMode = desktopMode,
                                    onToggle = {
                                        val next = !desktopMode
                                        desktopMode = next
                                        webViewRef?.let { wv ->
                                            BrowserUserAgentHelper.reloadWithMode(
                                                webView = wv,
                                                desktopMode = next,
                                                mobileWideViewPort = false,
                                                fallbackUrl = currentUrl.ifBlank { startUrl }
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
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = barGray,
                                titleContentColor = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    },
                    bottomBar = {
                        Surface(
                            color = barGray,
                            shadowElevation = 6.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppButton(
                                    enabled = !verifying,
                                    onClick = { tryImportAndFinish(manualClick = true) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    AnimatedInlineState(targetState = verifying) { isVerifying ->
                                        Text(
                                            text = if (isVerifying) "正在校验会话..." else "已完成登录，导入会话",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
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
                                    cm.setAcceptThirdPartyCookies(this, true)

                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        // 复用磁盘静态资源以加速认证跳转，磁盘缓存统一由「清理缓存」管理
                                        cacheMode = WebSettings.LOAD_DEFAULT
                                        setGeolocationEnabled(false)
                                        mediaPlaybackRequiresUserGesture = true
                                        setSupportZoom(true)
                                        builtInZoomControls = true
                                        displayZoomControls = false
                                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    }
                                    BrowserUserAgentHelper.applyMode(
                                        webView = this,
                                        desktopMode = desktopMode,
                                        mobileWideViewPort = false
                                    )

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            loadProgress = newProgress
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
                                            val uri = request?.url ?: return false
                                            val scheme = uri.scheme?.lowercase().orEmpty()
                                            // 拦截 dingtalk:// 等外部应用自定义协议，不调用 startActivity 唤醒其他应用，避免触发澎湃OS「链式启动管理」拦截弹窗
                                            if (scheme != "http" && scheme != "https") {
                                                return true
                                            }
                                            return false
                                        }

                                        override fun onPageStarted(
                                            view: WebView?,
                                            url: String?,
                                            favicon: Bitmap?
                                        ) {
                                            super.onPageStarted(view, url, favicon)
                                            // 页面脚本执行前屏蔽陀螺仪/重力动作传感器监听，防止第三方认证页面触发澎湃OS「获取设备动作与方向」
                                            view?.evaluateJavascript(BLOCK_WEB_SENSORS_JS, null)
                                            if (desktopMode) {
                                                view?.evaluateJavascript(BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS, null)
                                            }
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            super.onPageFinished(view, url)
                                            val u = url.orEmpty()
                                            currentUrl = u

                                            view?.evaluateJavascript(BLOCK_WEB_SENSORS_JS, null)
                                            if (desktopMode) {
                                                view?.evaluateJavascript(BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS, null)
                                            } else if (u.contains("zjuam.zju.edu.cn")) {
                                                view?.evaluateJavascript(ZJUAM_MOBILE_FIX_JS, null)
                                            }

                                            if (u.startsWith(cleanBase) &&
                                                !u.contains("zjuam.zju.edu.cn") &&
                                                !u.contains("identity.zju.edu.cn")
                                            ) {
                                                tryImportAndFinish(manualClick = false)
                                            }
                                        }
                                    }

                                    webViewRef = this
                                    if (clearCookiesFirst) {
                                        runCatching {
                                            AppCacheCleaner.markChromiumInitialized()
                                            WebStorage.getInstance().deleteAllData()
                                        }
                                        cm.removeAllCookies {
                                            cm.flush()
                                            post { loadUrl(startUrl) }
                                        }
                                    } else {
                                        loadUrl(startUrl)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_CLEAR_COOKIES_FIRST = "clear_cookies_first"

        private val BLOCK_WEB_SENSORS_JS = """
            (function() {
                if (window.__zjuSensorBlocked) return;
                window.__zjuSensorBlocked = true;
                var blockedEvents = {
                    'deviceorientation': true,
                    'deviceorientationabsolute': true,
                    'devicemotion': true,
                    'compassneedscalibration': true
                };
                var origAdd = EventTarget.prototype.addEventListener;
                EventTarget.prototype.addEventListener = function(type, listener, options) {
                    if (type && blockedEvents[String(type).toLowerCase()]) return;
                    return origAdd.call(this, type, listener, options);
                };
                try {
                    Object.defineProperty(window, 'ondeviceorientation', { set: function(){}, get: function(){ return null; } });
                    Object.defineProperty(window, 'ondeviceorientationabsolute', { set: function(){}, get: function(){ return null; } });
                    Object.defineProperty(window, 'ondevicemotion', { set: function(){}, get: function(){ return null; } });
                } catch (e) {}
                var sensorClasses = ['Gyroscope', 'Accelerometer', 'LinearAccelerationSensor', 'GravitySensor', 'AbsoluteOrientationSensor', 'RelativeOrientationSensor'];
                for (var i = 0; i < sensorClasses.length; i++) {
                    try { window[sensorClasses[i]] = undefined; } catch (e) {}
                }
            })();
        """.trimIndent()

        private val ZJUAM_MOBILE_FIX_JS = """
            (function() {
                if (document.getElementById('zju-mobile-fix-style')) return;
                var style = document.createElement('style');
                style.id = 'zju-mobile-fix-style';
                style.innerHTML =
                    'html, body { overflow-x: hidden !important; overflow-y: auto !important; height: auto !important; min-height: 100vh !important; }' +
                    '.login-page { position: relative !important; height: auto !important; min-height: 100vh !important; overflow-y: auto !important; padding-bottom: 36px !important; }' +
                    '.logo { position: relative !important; top: auto !important; right: auto !important; left: auto !important; margin: 16px auto 8px !important; text-align: center !important; width: 100% !important; }' +
                    '.logo img { max-width: 210px !important; height: auto !important; }' +
                    '.login-container, .ding-QR { position: relative !important; top: auto !important; right: auto !important; left: auto !important; margin: 8px auto 24px !important; width: 92% !important; max-width: 400px !important; float: none !important; }' +
                    '#login_container, #login_container iframe { margin: 0 auto !important; max-width: 100% !important; display: block !important; }';
                document.head.appendChild(style);
            })();
        """.trimIndent()
    }
}
