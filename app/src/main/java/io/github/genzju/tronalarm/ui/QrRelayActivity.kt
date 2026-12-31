package io.github.genzju.tronalarm.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.protocol.CoreProtocols
import io.github.genzju.tronalarm.data.qr.QrImageDecoder
import io.github.genzju.tronalarm.ui.components.AppButton
import io.github.genzju.tronalarm.ui.components.AppIconButton
import io.github.genzju.tronalarm.ui.components.AppOutlinedButton
import io.github.genzju.tronalarm.ui.components.AppSnackbarHost
import io.github.genzju.tronalarm.ui.components.AppTonalButton
import io.github.genzju.tronalarm.ui.components.showInstantMessage
import io.github.genzju.tronalarm.ui.theme.AnimatedExpandChevron
import io.github.genzju.tronalarm.ui.theme.AnimatedInlineState
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.ExpandableSection
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.ZjuAlarmTheme
import io.github.genzju.tronalarm.ui.theme.appStatusColors
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor
import io.github.genzju.tronalarm.ui.theme.modalEntranceEffect
import io.github.genzju.tronalarm.ui.theme.pressBounceClickable
import io.github.genzju.tronalarm.ui.theme.resolveDarkTheme
import io.github.genzju.tronalarm.ui.theme.unifiedBarGrayColor
import io.github.genzju.tronalarm.util.AppCacheCleaner
import io.github.genzju.tronalarm.util.HyperOsPermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private enum class RelayScanUiState {
    SCANNING,
    PAUSED,
    SUBMITTING,
    SIGNED_OK,
    LAST_FAILED,
    EXTERNAL_QR
}

private data class RelaySslChallenge(
    val host: String,
    val failingUrl: String,
    val reasonLabel: String,
    val createdAtUptimeMs: Long
)

private class ZjuRelayJsBridge(
    private val onShareStartedCallback: () -> Unit
) {
    @JavascriptInterface
    fun onShareStarted() {
        onShareStartedCallback()
    }
}

/**
 * 可复用的 WebView 截帧与像素数组缓冲区（消除 2.5 FPS 轮询每帧 ~3.2MB Bitmap + IntArray 内存分配与 GC 功耗）
 */
private class ReusableRelayFrameBuffer {
    private var bitmap: Bitmap? = null
    private var pixels: IntArray = IntArray(0)
    private val locationTmp = IntArray(2)
    var lastStaticNoQrSignature: Long = 0L

    fun obtainBitmap(width: Int, height: Int): Bitmap {
        val cur = bitmap
        if (cur != null && !cur.isRecycled && cur.width == width && cur.height == height) {
            return cur
        }
        cur?.let { if (!it.isRecycled) it.recycle() }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap = it }
    }

    fun extractPixels(src: Bitmap): IntArray {
        val w = src.width
        val h = src.height
        val needed = w * h
        if (pixels.size < needed) {
            pixels = IntArray(needed)
        }
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        return pixels
    }

    fun locationArray(): IntArray = locationTmp

    fun release() {
        bitmap?.let { if (!it.isRecycled) it.recycle() }
        bitmap = null
        pixels = IntArray(0)
        lastStaticNoQrSignature = 0L
    }
}

/**
 * 方案 A：应用内「实时中继」WebView + 页面上方可拖动/折叠自动识码小窗
 * - 零新增 Manifest 权限、无需录屏授权弹窗：通过 PixelCopy (API 26+) + View.draw 双通道以 2.5 FPS 截取 WebView 帧
 * - 支持读取剪切板中的观看链接快速打开观看房间（获焦自动感知 + 顶部一键粘贴进房）
 * - 优雅处理中继站 HTTPS 证书过期/异常（杜绝默认静默 cancel 导致无提示白屏）
 * - 帧缓冲零拷贝复用 + 静止帧指纹短路，显著降低连续识码 CPU 与内存功耗；退出页面自动归零 WebView 磁盘缓存
 */
class QrRelayActivity : ComponentActivity() {

    private var windowFocusCount by mutableIntStateOf(0)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            windowFocusCount++
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as ZjuRollcallApp
        val initConfig = app.prefsStore.configFlow.value
        val configuredUrl = initConfig.effectiveQrRelayUrl()
        val configuredHost = initConfig.effectiveQrRelayHost()
        val startUrl = intent.getStringExtra(EXTRA_START_URL)
            ?.trim()
            ?.takeIf { CoreProtocols.isTrustedRelayUrl(it, configuredHost) }
            ?: configuredUrl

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
                QrRelayScreen(
                    app = app,
                    hostWindow = window,
                    startUrl = startUrl,
                    windowFocusSeq = windowFocusCount,
                    onClose = { finish() }
                )
            }
        }
    }

    companion object {
        const val DEFAULT_RELAY_URL = CoreProtocols.DEFAULT_RELAY_URL
        const val EXTRA_START_URL = "start_url"
        internal const val CAPTURE_INTERVAL_MS = 400L // 2.5 FPS
        internal const val SAME_QR_COOLDOWN_MS = 4500L
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun QrRelayScreen(
    app: ZjuRollcallApp,
    hostWindow: Window,
    startUrl: String,
    windowFocusSeq: Int,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val animMode = LocalAppAnimationMode.current
    val status = appStatusColors()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val barGray = unifiedBarGrayColor()
    val pageBgArgb = MaterialTheme.colorScheme.background.toArgb()
    val snackbarHostState = remember { SnackbarHostState() }

    fun showInstantSnackbar(message: String) {
        scope.launch {
            snackbarHostState.showInstantMessage(message)
        }
    }

    val config by app.prefsStore.configFlow.collectAsState()
    val trustedRelayUrl = remember(config.customQrRelayUrl) { config.effectiveQrRelayUrl() }
    val trustedRelayHost = remember(config.customQrRelayUrl) { config.effectiveQrRelayHost() }
    var showRelaySettingsDialog by remember { mutableStateOf(false) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var loadProgress by remember { mutableIntStateOf(10) }
    var desktopMode by remember { mutableStateOf(false) }

    // 仅限当前实时中继会话内经用户确认放行的中继域名，绝不影响学在浙大核心接口 TLS 严格校验
    var approvedSslHosts by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sslChallenge by remember { mutableStateOf<RelaySslChallenge?>(null) }
    val pendingSslHandlers = remember { mutableStateListOf<Pair<String, SslErrorHandler>>() }
    var sslAutoReloadedUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var mainFrameError by remember { mutableStateOf<String?>(null) }

    // 剪切板观看链接快速进房状态
    var detectedClipboardWatchUrl by remember { mutableStateOf<String?>(null) }
    var handledClipboardUrls by remember { mutableStateOf<Set<String>>(emptySet()) }

    val frameBuffer = remember { ReusableRelayFrameBuffer() }
    var isResumed by remember { mutableStateOf(true) }
    var autoScanEnabled by remember { mutableStateOf(true) }
    var pausedByShareMode by remember { mutableStateOf(false) }
    var widgetExpanded by remember { mutableStateOf(true) }
    var scanState by remember { mutableStateOf(RelayScanUiState.SCANNING) }
    var externalQrPayload by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }

    var lastAttemptedQr by remember { mutableStateOf("") }
    var lastAttemptMillis by remember { mutableStateOf(0L) }
    var lastExternalQr by remember { mutableStateOf("") }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var widgetSize by remember { mutableStateOf(IntSize.Zero) }
    var watchBannerHeightPx by remember { mutableIntStateOf(0) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var offsetInitialized by remember { mutableStateOf(false) }
    var isDraggingWidget by remember { mutableStateOf(false) }
    val marginPx = with(density) { 10.dp.toPx() }
    val expandedWidgetWidthPx = with(density) { 244.dp.toPx() }
    val collapsedWidgetWidthPx = with(density) { 154.dp.toPx() }
    val widgetPosSpec = AppMotion.floatSpec(
        mode = if (isDraggingWidget || !offsetInitialized) AppAnimationMode.NONE else animMode,
        durationMs = AppMotion.DURATION_SECTION_IN
    )
    val animatedOffsetXState = animateFloatAsState(
        targetValue = offsetX,
        animationSpec = widgetPosSpec,
        label = "relayWidgetOffsetX"
    )
    val animatedOffsetYState = animateFloatAsState(
        targetValue = offsetY,
        animationSpec = widgetPosSpec,
        label = "relayWidgetOffsetY"
    )

    fun setWidgetExpanded(nextExpanded: Boolean) {
        if (widgetExpanded == nextExpanded) return
        if (containerSize.width > 0) {
            val oldW = if (widgetExpanded) expandedWidgetWidthPx else collapsedWidgetWidthPx
            val newW = if (nextExpanded) expandedWidgetWidthPx else collapsedWidgetWidthPx
            val nextMaxX = (containerSize.width - newW - marginPx).coerceAtLeast(marginPx)
            val centerX = offsetX + oldW * 0.5f
            offsetX = if (centerX >= containerSize.width * 0.5f) {
                (offsetX + (oldW - newW)).coerceIn(marginPx, nextMaxX)
            } else {
                offsetX.coerceIn(marginPx, nextMaxX)
            }
        }
        widgetExpanded = nextExpanded
    }

    fun pauseAutoScanForShareMode() {
        val wasScanning = autoScanEnabled
        if (wasScanning) {
            autoScanEnabled = false
            pausedByShareMode = true
            frameBuffer.lastStaticNoQrSignature = 0L
            scanState = RelayScanUiState.PAUSED
        }
        val wasExpanded = widgetExpanded
        setWidgetExpanded(false)
        if (wasScanning) {
            showInstantSnackbar("已开始分享，自动暂停识码并收起小窗")
        } else if (wasExpanded) {
            showInstantSnackbar("已开始分享，自动收起识码小窗")
        }
    }

    // 网页摄像头分享权限桥接（仅限当前配置的可信中继主域名且严格仅授权视频采集）
    var pendingWebCameraRequest by remember { mutableStateOf<PermissionRequest?>(null) }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingWebCameraRequest
        pendingWebCameraRequest = null
        if (pending != null) {
            if (granted) {
                pauseAutoScanForShareMode()
                runCatching {
                    pending.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                }
            } else {
                runCatching { pending.deny() }
                showInstantSnackbar("未授予相机权限，无法开启摄像头分享")
                val act = context as? Activity
                if (act != null && !ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.CAMERA)) {
                    HyperOsPermissionHelper.openXiaomiPermissionSettings(context)
                }
            }
        }
    }

    fun cancelAllPendingSslHandlers() {
        val snapshot = pendingSslHandlers.toList()
        pendingSslHandlers.clear()
        snapshot.forEach { (_, h) -> runCatching { h.cancel() } }
        sslChallenge = null
    }

    fun navigateToRelayUrl(targetUrl: String, overrideHost: String = trustedRelayHost) {
        val clean = targetUrl.trim()
        if (!CoreProtocols.isTrustedRelayUrl(clean, overrideHost)) {
            showInstantSnackbar("仅允许打开 $overrideHost 的中继观看链接，已拦截其他域名")
            return
        }
        cancelAllPendingSslHandlers()
        sslAutoReloadedUrls = emptySet()
        mainFrameError = null
        frameBuffer.lastStaticNoQrSignature = 0L
        if (pausedByShareMode && clean.contains("/watch/", ignoreCase = true)) {
            pausedByShareMode = false
            autoScanEnabled = true
            scanState = RelayScanUiState.SCANNING
        }
        currentUrl = clean
        handledClipboardUrls = handledClipboardUrls + clean
        if (detectedClipboardWatchUrl == clean) {
            detectedClipboardWatchUrl = null
        }
        webViewRef?.loadUrl(clean)
    }

    fun readPrimaryClipboardText(): String? {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@runCatching null
            if (!cm.hasPrimaryClip()) return@runCatching null
            val clip = cm.primaryClip ?: return@runCatching null
            if (clip.itemCount <= 0) return@runCatching null
            val item = clip.getItemAt(0)
            val raw = item.text?.toString()
                ?: item.uri?.toString()
                ?: item.coerceToText(context)?.toString()
            raw?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingWebCameraRequest?.let { runCatching { it.deny() } }
            pendingWebCameraRequest = null
            cancelAllPendingSslHandlers()
            frameBuffer.release()
            webViewRef?.apply {
                stopLoading()
                runCatching { removeJavascriptInterface(RELAY_JS_BRIDGE_NAME) }
                // 仅释放内存缓存，保留全应用共享磁盘缓存以加速中继页与智云课堂二次加载
                runCatching { clearCache(false) }
                (parent as? ViewGroup)?.removeView(this)
                destroy()
            }
            webViewRef = null
        }
    }

    // 由 Activity.onWindowFocusChanged(true) 驱动：在窗口真正完成焦点交接后读取剪切板（含二次重试兼容澎湃OS入场动画窗口期）
    LaunchedEffect(windowFocusSeq, trustedRelayHost) {
        if (windowFocusSeq <= 0) return@LaunchedEffect
        val retryDelays = longArrayOf(150L, 350L)
        for (waitMs in retryDelays) {
            delay(waitMs)
            val rawClip = readPrimaryClipboardText()
            if (rawClip != null) {
                val watchUrl = CoreProtocols.extractRelayWatchUrlFromClipboard(
                    rawClipboardText = rawClip,
                    currentUrl = currentUrl,
                    trustedHost = trustedRelayHost
                )
                if (watchUrl != null && watchUrl !in handledClipboardUrls) {
                    detectedClipboardWatchUrl = watchUrl
                }
                break
            }
        }
    }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            cancelAllPendingSslHandlers()
            mainFrameError = null
            wv.goBack()
        } else {
            onClose()
        }
    }

    val watchBannerVisible = !detectedClipboardWatchUrl.isNullOrBlank()
    val minWidgetY = if (watchBannerVisible) {
        (watchBannerHeightPx.toFloat() + marginPx).coerceAtLeast(marginPx)
    } else {
        marginPx
    }

    LaunchedEffect(containerSize, widgetSize, minWidgetY) {
        if (containerSize.width <= 0 || containerSize.height <= 0 || widgetSize.width <= 0 || widgetSize.height <= 0) {
            return@LaunchedEffect
        }
        val maxX = (containerSize.width - widgetSize.width - marginPx).coerceAtLeast(marginPx)
        val maxY = (containerSize.height - widgetSize.height - marginPx).coerceAtLeast(minWidgetY)
        if (!offsetInitialized) {
            offsetX = maxX
            offsetY = minWidgetY
            offsetInitialized = true
        } else {
            offsetX = offsetX.coerceIn(marginPx, maxX)
            offsetY = offsetY.coerceIn(minWidgetY, maxY)
        }
    }

    suspend fun handleDecodedQr(rawQr: String, forceSubmit: Boolean) {
        val pageHost = runCatching { Uri.parse(currentUrl).host?.lowercase() }.getOrNull()
        val kind = CoreProtocols.classifyRelayQrPayload(
            raw = rawQr,
            currentPageHost = pageHost,
            trustedHost = trustedRelayHost
        )
        when (kind) {
            CoreProtocols.RelayQrKind.SELF_RELAY_URL -> return

            CoreProtocols.RelayQrKind.EXTERNAL_QR -> {
                if (forceSubmit || rawQr != lastExternalQr) {
                    lastExternalQr = rawQr
                    externalQrPayload = rawQr
                    scanState = RelayScanUiState.EXTERNAL_QR
                    widgetExpanded = true
                    showInstantSnackbar("识别到外部二维码")
                }
            }

            CoreProtocols.RelayQrKind.TRONALARM_QR -> {
                val now = System.currentTimeMillis()
                if (!forceSubmit && rawQr == lastAttemptedQr && (now - lastAttemptMillis) < QrRelayActivity.SAME_QR_COOLDOWN_MS) {
                    return
                }
                lastAttemptedQr = rawQr
                lastAttemptMillis = now
                externalQrPayload = null
                submitting = true
                scanState = RelayScanUiState.SUBMITTING
                try {
                    val (res, course) = app.orchestrator.signWithQrPayload(rawQr)
                    if (res.success) {
                        autoScanEnabled = false
                        scanState = RelayScanUiState.SIGNED_OK
                        widgetExpanded = true
                        showInstantSnackbar("[$course] ${res.message}")
                        scope.launch { app.orchestrator.pollOnce() }
                    } else {
                        scanState = RelayScanUiState.LAST_FAILED
                        showInstantSnackbar("[$course] ${res.message}")
                    }
                } finally {
                    submitting = false
                }
            }
        }
    }

    fun pasteClipboardAndEnterRoom() {
        val rawText = readPrimaryClipboardText()
        if (rawText.isNullOrBlank()) {
            showInstantSnackbar("未读取到剪切板内容，请先复制观看链接或检查「读取剪切板」权限")
            return
        }
        val watchUrl = CoreProtocols.extractRelayWatchUrlFromClipboard(
            rawClipboardText = rawText,
            currentUrl = "",
            trustedHost = trustedRelayHost
        )
        if (watchUrl != null) {
            navigateToRelayUrl(watchUrl)
            showInstantSnackbar("已打开剪切板观看链接")
            return
        }
        val anyUrl = CoreProtocols.extractHttpUrlFromText(rawText)
        if (anyUrl != null) {
            if (CoreProtocols.isTrustedRelayUrl(anyUrl, trustedRelayHost)) {
                navigateToRelayUrl(anyUrl)
                showInstantSnackbar("已打开中继页面")
            } else {
                showInstantSnackbar("仅允许打开 $trustedRelayHost 的中继观看链接，已拦截其他域名")
            }
            return
        }
        showInstantSnackbar("剪切板中未识别到 $trustedRelayHost 观看链接")
    }

    suspend fun scanSingleWebViewFrame(forceSubmit: Boolean): Boolean {
        val wv = webViewRef ?: return false
        if (submitting || sslChallenge != null || mainFrameError != null || wv.width < 64 || wv.height < 64) {
            return false
        }
        val captured = captureWebViewFrameReusable(
            window = hostWindow,
            webView = wv,
            buffer = frameBuffer,
            maxDimension = 720
        ) ?: return false
        val w = captured.width
        val h = captured.height
        val pixels = frameBuffer.extractPixels(captured)
        val area = w * h
        val sig = QrImageDecoder.computeFrameSignature(pixels, area)
        if (!forceSubmit && sig != 0L && sig == frameBuffer.lastStaticNoQrSignature) {
            return false
        }

        val decoded = withContext(Dispatchers.Default) {
            QrImageDecoder.decodeFastPixels(pixels, w, h)
        }
        if (decoded.isNullOrBlank()) {
            frameBuffer.lastStaticNoQrSignature = sig
            return false
        }
        frameBuffer.lastStaticNoQrSignature = 0L
        handleDecodedQr(decoded, forceSubmit = forceSubmit)
        return true
    }

    // 2.5 FPS 自动截取 WebView 帧识码循环（存在证书拦截或加载错误浮层时自动挂起零功耗）
    val pageBlocked = sslChallenge != null || mainFrameError != null
    LaunchedEffect(autoScanEnabled, isResumed, webViewRef, pageBlocked) {
        if (!autoScanEnabled || !isResumed || webViewRef == null || pageBlocked) return@LaunchedEffect
        if (scanState == RelayScanUiState.PAUSED) {
            scanState = RelayScanUiState.SCANNING
        }
        while (isActive && autoScanEnabled && isResumed && sslChallenge == null && mainFrameError == null) {
            if (!submitting) {
                runCatching { scanSingleWebViewFrame(forceSubmit = false) }
            }
            delay(QrRelayActivity.CAPTURE_INTERVAL_MS)
        }
    }

    if (showRelaySettingsDialog) {
        CustomRelayConfigDialog(
            currentCustomUrl = config.customQrRelayUrl,
            onSave = { normalizedUrl ->
                showRelaySettingsDialog = false
                app.prefsStore.updateConfig { it.copy(customQrRelayUrl = normalizedUrl) }
                val target = normalizedUrl.ifBlank { QrRelayActivity.DEFAULT_RELAY_URL }
                val host = CoreProtocols.extractRelayHost(target)
                approvedSslHosts = emptySet()
                detectedClipboardWatchUrl = null
                handledClipboardUrls = emptySet()
                navigateToRelayUrl(target, overrideHost = host)
                showInstantSnackbar(
                    if (normalizedUrl.isBlank()) "已恢复默认中继地址" else "已切换中继服务：$host"
                )
            },
            onDismiss = { showRelaySettingsDialog = false }
        )
    }

    Scaffold(
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    AppIconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "实时中继",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = (if (desktopMode) "电脑端 · " else "") +
                                currentUrl.removePrefix("https://").removePrefix("http://").take(40),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                            cancelAllPendingSslHandlers()
                            mainFrameError = null
                            frameBuffer.lastStaticNoQrSignature = 0L
                            webViewRef?.let { wv ->
                                BrowserUserAgentHelper.reloadWithMode(
                                    webView = wv,
                                    desktopMode = next,
                                    mobileWideViewPort = true,
                                    fallbackUrl = currentUrl.ifBlank { trustedRelayUrl }
                                )
                            }
                            showInstantSnackbar(
                                if (next) "已切换至电脑端界面" else "已切回手机端界面"
                            )
                        },
                        modifier = Modifier.size(40.dp)
                    )
                    AppIconButton(
                        onClick = { pasteClipboardAndEnterRoom() },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = "读取剪切板观看链接",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    AppIconButton(
                        onClick = {
                            cancelAllPendingSslHandlers()
                            mainFrameError = null
                            frameBuffer.lastStaticNoQrSignature = 0L
                            webViewRef?.reload()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "刷新网页",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    AppIconButton(
                        onClick = { showRelaySettingsDialog = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "自定义中继地址",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    AppIconButton(
                        onClick = {
                            val target = currentUrl.ifBlank { trustedRelayUrl }
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                            }.onFailure { err ->
                                showInstantSnackbar("无法打开外部浏览器：${err.message}")
                            }
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInBrowser,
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
            if (loadProgress in 1..99 && sslChallenge == null && mainFrameError == null) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { containerSize = it }
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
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
                            cm.setAcceptThirdPartyCookies(this, false)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                // 复用磁盘静态资源加速房间渲染，磁盘缓存统一由「清理缓存」管理
                                cacheMode = WebSettings.LOAD_DEFAULT
                                setGeolocationEnabled(false)
                                mediaPlaybackRequiresUserGesture = false
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }
                            BrowserUserAgentHelper.applyMode(
                                webView = this,
                                desktopMode = desktopMode,
                                mobileWideViewPort = true
                            )

                            addJavascriptInterface(
                                ZjuRelayJsBridge {
                                    ContextCompat.getMainExecutor(context).execute {
                                        pauseAutoScanForShareMode()
                                    }
                                },
                                RELAY_JS_BRIDGE_NAME
                            )

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }

                                override fun onPermissionRequest(request: PermissionRequest?) {
                                    if (request == null) return
                                    val originHost = request.origin?.host
                                    val wantsVideo = request.resources?.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) == true
                                    val activeHost = app.prefsStore.configFlow.value.effectiveQrRelayHost()
                                    if (!CoreProtocols.isTrustedRelayHost(originHost, activeHost) || !wantsVideo) {
                                        runCatching { request.deny() }
                                        return
                                    }
                                    ContextCompat.getMainExecutor(context).execute {
                                        val hasCamera = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.CAMERA
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasCamera) {
                                            pauseAutoScanForShareMode()
                                            runCatching {
                                                request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                                            }
                                        } else {
                                            pendingWebCameraRequest?.let { old -> runCatching { old.deny() } }
                                            pendingWebCameraRequest = request
                                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                        }
                                    }
                                }

                                override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                                    ContextCompat.getMainExecutor(context).execute {
                                        if (request != null && pendingWebCameraRequest === request) {
                                            pendingWebCameraRequest = null
                                        }
                                    }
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
                                    if (scheme != "http" && scheme != "https") {
                                        return true
                                    }
                                    // 仅允许在当前配置的中继主域名内跳转，禁止页面重定向至其他域名或浙大登录域
                                    val activeHost = app.prefsStore.configFlow.value.effectiveQrRelayHost()
                                    if (request.isForMainFrame && !CoreProtocols.isTrustedRelayUrl(uri.toString(), activeHost)) {
                                        showInstantSnackbar("已拦截跳转至非中继域名：${uri.host.orEmpty()}")
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    val u = url.orEmpty()
                                    if (u.isNotBlank() && u != "about:blank") {
                                        currentUrl = u
                                    }
                                    mainFrameError = null
                                    if (desktopMode) {
                                        view?.evaluateJavascript(BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS, null)
                                    }
                                    view?.evaluateJavascript(RELAY_ENHANCE_JS, null)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val u = url.orEmpty()
                                    if (u.isNotBlank() && u != "about:blank") {
                                        currentUrl = u
                                    }
                                    if (desktopMode) {
                                        view?.evaluateJavascript(BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS, null)
                                    }
                                    view?.evaluateJavascript(RELAY_ENHANCE_JS, null)
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: SslErrorHandler?,
                                    error: SslError?
                                ) {
                                    if (handler == null) return
                                    val errUrl = error?.url?.takeIf { it.isNotBlank() }
                                        ?: view?.url?.takeIf { it.isNotBlank() }
                                        ?: currentUrl
                                    val host = runCatching { Uri.parse(errUrl).host?.lowercase().orEmpty() }
                                        .getOrDefault("")
                                        .ifBlank { "当前中继网站" }

                                    // 严禁对浙大官方认证/课程域名跳过证书校验
                                    if (host.endsWith("zju.edu.cn")) {
                                        handler.cancel()
                                        mainFrameError = "$host HTTPS 证书校验异常，出于账号安全已拒绝不安全连接"
                                        return
                                    }

                                    if (host in approvedSslHosts) {
                                        handler.proceed()
                                        return
                                    }

                                    pendingSslHandlers.add(host to handler)
                                    if (sslChallenge == null) {
                                        sslChallenge = RelaySslChallenge(
                                            host = host,
                                            failingUrl = errUrl.ifBlank { currentUrl },
                                            reasonLabel = describeSslPrimaryError(error?.primaryError ?: -1),
                                            createdAtUptimeMs = SystemClock.uptimeMillis()
                                        )
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    super.onReceivedError(view, request, error)
                                    if (request?.isForMainFrame != true) return
                                    if (sslChallenge != null) return
                                    val reqUrl = request.url?.toString().orEmpty()
                                    val reqHost = request.url?.host?.lowercase().orEmpty()
                                    // 若用户等待数秒后才点击继续访问，挂起的 TLS 套接字可能超时关闭；已授权后自动单次重载即可恢复
                                    if (reqHost in approvedSslHosts && reqUrl.isNotBlank() && reqUrl !in sslAutoReloadedUrls) {
                                        sslAutoReloadedUrls = sslAutoReloadedUrls + reqUrl
                                        view?.post { view.loadUrl(reqUrl) }
                                        return
                                    }
                                    val desc = error?.description?.toString()?.takeIf { it.isNotBlank() } ?: "无法连接到该网页"
                                    mainFrameError = desc
                                }
                            }

                            webViewRef = this
                            loadUrl(startUrl)
                        }
                    },
                    update = { wv ->
                        wv.setBackgroundColor(pageBgArgb)
                        // 证书拦截或加载错误浮层显示时隐藏空白 WebView，彻底杜绝深色模式下空白表面误绘白条
                        val desiredVisibility = if (pageBlocked) View.INVISIBLE else View.VISIBLE
                        if (wv.visibility != desiredVisibility) {
                            wv.visibility = desiredVisibility
                        }
                    }
                )

                // 证书过期/异常或主框架网络失败时的居中引导卡片（彻底消除无提示白屏，切换时柔和渐隐渐显）
                val activeSsl = sslChallenge
                val activeNetErr = mainFrameError
                var cachedSsl by remember { mutableStateOf(activeSsl) }
                var cachedNetErr by remember { mutableStateOf(activeNetErr) }
                if (activeSsl != null) {
                    cachedSsl = activeSsl
                    cachedNetErr = null
                } else if (activeNetErr != null) {
                    cachedNetErr = activeNetErr
                    cachedSsl = null
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = pageBlocked,
                    enter = AppMotion.overlayEnter(animMode),
                    exit = AppMotion.overlayExit(animMode),
                    modifier = Modifier.fillMaxSize()
                ) {
                    val shownSsl = activeSsl ?: cachedSsl
                    val shownNetErr = activeNetErr ?: cachedNetErr
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = AppShapes.Card,
                            color = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(
                                1.dp,
                                if (shownSsl != null) status.warning.border else status.danger.border
                            ),
                            tonalElevation = 0.dp,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 420.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (shownSsl != null) {
                                            Icons.Default.WarningAmber
                                        } else {
                                            Icons.Default.ErrorOutline
                                        },
                                        contentDescription = null,
                                        tint = if (shownSsl != null) status.warning.fg else status.danger.fg,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = if (shownSsl != null) {
                                            "中继站证书校验提示"
                                        } else {
                                            "中继页面加载失败"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (shownSsl != null) {
                                    Text(
                                        text = "检测到 ${shownSsl.host} 的 ${shownSsl.reasonLabel}（外部浏览器会提示「不是专用连接」），系统默认拦截了空白连接。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "本页面仅用于展示二维码中继画面，不会发送您的学在浙大账号或密码。若确认该中继地址可信，可继续加载或直接从剪切板打开其他观看链接。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    AppButton(
                                        onClick = {
                                            val hostToApprove = shownSsl.host
                                            val waitedMs = SystemClock.uptimeMillis() - shownSsl.createdAtUptimeMs
                                            val targetUrl = currentUrl.ifBlank { shownSsl.failingUrl }
                                            approvedSslHosts = approvedSslHosts + hostToApprove
                                            val matching = pendingSslHandlers.filter { it.first == hostToApprove }
                                            val others = pendingSslHandlers.filterNot { it.first == hostToApprove }
                                            pendingSslHandlers.clear()
                                            matching.forEach { (_, h) -> runCatching { h.proceed() } }
                                            others.forEach { (_, h) -> runCatching { h.cancel() } }
                                            sslChallenge = null
                                            mainFrameError = null
                                            if (waitedMs > 4000L && targetUrl.isNotBlank()) {
                                                webViewRef?.loadUrl(targetUrl)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("继续加载此中继页", fontWeight = FontWeight.SemiBold)
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AppTonalButton(
                                            onClick = { pasteClipboardAndEnterRoom() },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("粘贴观看链接", fontSize = 12.sp, maxLines = 1)
                                        }
                                        AppOutlinedButton(
                                            onClick = onClose,
                                            border = BorderStroke(1.dp, appSubtleBorderColor()),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("返回首页", fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                } else if (shownNetErr != null) {
                                    Text(
                                        text = "未能打开 ${currentUrl.take(64)}：$shownNetErr",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AppButton(
                                            onClick = {
                                                mainFrameError = null
                                                webViewRef?.reload()
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("重新加载", fontSize = 12.sp, maxLines = 1)
                                        }
                                        AppTonalButton(
                                            onClick = { pasteClipboardAndEnterRoom() },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("粘贴观看链接", fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 页面上方可拖动 / 可折叠的自动识码小窗（网页放行后柔和浮现；展开/收起同步平滑位移并保留暂停/继续按钮）
                val liveMaxX = if (containerSize.width > 0 && widgetSize.width > 0) {
                    (containerSize.width - widgetSize.width - marginPx).coerceAtLeast(marginPx)
                } else {
                    Float.MAX_VALUE
                }
                val liveMaxY = if (containerSize.height > 0 && widgetSize.height > 0) {
                    (containerSize.height - widgetSize.height - marginPx).coerceAtLeast(minWidgetY)
                } else {
                    Float.MAX_VALUE
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = !pageBlocked,
                    enter = AppMotion.overlayEnter(animMode),
                    exit = AppMotion.overlayExit(animMode),
                    modifier = Modifier
                        .offset {
                            val rawX = animatedOffsetXState.value
                            val rawY = animatedOffsetYState.value
                            val cx = if (liveMaxX < Float.MAX_VALUE) {
                                rawX.coerceIn(marginPx, liveMaxX)
                            } else {
                                rawX
                            }
                            val cy = if (liveMaxY < Float.MAX_VALUE) {
                                rawY.coerceIn(minWidgetY, liveMaxY)
                            } else {
                                rawY
                            }
                            IntOffset(cx.roundToInt(), cy.roundToInt())
                        }
                        .onSizeChanged { widgetSize = it }
                        .pointerInput(minWidgetY) {
                            detectDragGestures(
                                onDragStart = { isDraggingWidget = true },
                                onDragEnd = { isDraggingWidget = false },
                                onDragCancel = { isDraggingWidget = false }
                            ) { change, dragAmount ->
                                change.consume()
                                val maxX = (containerSize.width - widgetSize.width - marginPx).coerceAtLeast(marginPx)
                                val maxY = (containerSize.height - widgetSize.height - marginPx).coerceAtLeast(minWidgetY)
                                offsetX = (offsetX + dragAmount.x).coerceIn(marginPx, maxX)
                                offsetY = (offsetY + dragAmount.y).coerceIn(minWidgetY, maxY)
                            }
                        }
                ) {
                    FloatingAutoScanWidget(
                        expanded = widgetExpanded,
                        autoScanEnabled = autoScanEnabled,
                        scanState = scanState,
                        externalQrPayload = externalQrPayload,
                        submitting = submitting,
                        onToggleExpand = { setWidgetExpanded(!widgetExpanded) },
                        onTogglePause = {
                            pausedByShareMode = false
                            autoScanEnabled = !autoScanEnabled
                            frameBuffer.lastStaticNoQrSignature = 0L
                            if (autoScanEnabled) {
                                externalQrPayload = null
                                lastAttemptedQr = ""
                                lastExternalQr = ""
                                scanState = RelayScanUiState.SCANNING
                            } else {
                                scanState = RelayScanUiState.PAUSED
                            }
                        },
                        onManualScanNow = {
                            if (submitting) return@FloatingAutoScanWidget
                            scope.launch {
                                val found = scanSingleWebViewFrame(forceSubmit = true)
                                if (!found) {
                                    showInstantSnackbar("当前画面暂未检测到二维码")
                                }
                            }
                        },
                        onCopyExternal = { text ->
                            runCatching {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("QR Content", text))
                                showInstantSnackbar("已复制二维码内容")
                            }
                        },
                        onOpenExternal = { url ->
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure { err ->
                                showInstantSnackbar("无法打开链接：${err.message}")
                            }
                        }
                    )
                }

                // 剪切板观看房间链接快速进入条：置于 WebView 与证书浮层之上的独立悬浮层，绝不挤压重排 WebView 产生顶部白条
                var lastShownWatchUrl by remember { mutableStateOf("") }
                val currentWatchUrl = detectedClipboardWatchUrl
                if (!currentWatchUrl.isNullOrBlank()) {
                    lastShownWatchUrl = currentWatchUrl
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = !currentWatchUrl.isNullOrBlank(),
                    enter = AppMotion.topBannerEnter(animMode),
                    exit = AppMotion.topBannerExit(animMode),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                ) {
                    val targetWatchUrl = currentWatchUrl ?: lastShownWatchUrl
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { watchBannerHeightPx = it.height }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "检测到剪切板观看链接",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = targetWatchUrl.removePrefix("https://").removePrefix("http://"),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            AppButton(
                                onClick = { navigateToRelayUrl(targetWatchUrl) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("打开房间", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                            AppIconButton(
                                onClick = {
                                    handledClipboardUrls = handledClipboardUrls + targetWatchUrl
                                    detectedClipboardWatchUrl = null
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "忽略此链接",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun describeSslPrimaryError(primaryError: Int): String = when (primaryError) {
    SslError.SSL_EXPIRED -> "HTTPS 证书已过期"
    SslError.SSL_IDMISMATCH -> "HTTPS 证书域名不匹配"
    SslError.SSL_NOTYETVALID -> "HTTPS 证书生效时间异常"
    SslError.SSL_DATE_INVALID -> "HTTPS 证书日期无效"
    SslError.SSL_UNTRUSTED -> "HTTPS 证书颁发机构不受信任"
    else -> "HTTPS 证书校验异常"
}

private const val RELAY_JS_BRIDGE_NAME = "__zjuRelayBridge"

/**
 * 实时中继页面增强脚本（仅在当前配置的可信中继域名生效）：
 * 1. 屏蔽无关陀螺仪/重力传感器事件监听，杜绝触发系统「获取设备动作与方向」权限；
 * 2. 监听「开始分享」点击与 getUserMedia 视频采集调用，自动回调原生端暂停识码；
 * 3. 在竖屏环境下优先为摄像头流协商 3:4（4:3 传感器）而非窄条 9:16（失败时自动回退原约束），
 *    并统一为 <video> 启用满宽 object-fit: cover + 尺寸自适应修正，彻底消除两侧大黑边。
 */
private val RELAY_ENHANCE_JS = """
    (function() {
        if (!window.__zjuSensorBlocked) {
            window.__zjuSensorBlocked = true;
            var blocked = {'deviceorientation':1,'deviceorientationabsolute':1,'devicemotion':1,'compassneedscalibration':1};
            var origAdd = EventTarget.prototype.addEventListener;
            EventTarget.prototype.addEventListener = function(type, listener, options) {
                if (type && blocked[String(type).toLowerCase()]) return;
                return origAdd.call(this, type, listener, options);
            };
        }

        function notifyShareStarted() {
            try {
                if (window.$RELAY_JS_BRIDGE_NAME && typeof window.$RELAY_JS_BRIDGE_NAME.onShareStarted === 'function') {
                    window.$RELAY_JS_BRIDGE_NAME.onShareStarted();
                }
            } catch (e) {}
        }

        if (!window.__zjuRelayShareHooked) {
            window.__zjuRelayShareHooked = true;
            document.addEventListener('click', function(ev) {
                try {
                    var el = ev.target;
                    for (var i = 0; i < 4 && el; i++) {
                        var txt = (el.innerText || el.textContent || '').replace(/\s+/g, '');
                        if (txt.indexOf('开始分享') >= 0 || txt.indexOf('开启分享') >= 0 || txt.indexOf('启动分享') >= 0) {
                            notifyShareStarted();
                            break;
                        }
                        el = el.parentElement;
                    }
                } catch (e) {}
            }, true);

            try {
                var md = navigator.mediaDevices;
                if (md && typeof md.getUserMedia === 'function') {
                    var origGum = md.getUserMedia.bind(md);
                    md.getUserMedia = function(constraints) {
                        var wantsVideo = constraints && constraints.video;
                        if (wantsVideo) {
                            notifyShareStarted();
                            var isPortrait = window.innerHeight > window.innerWidth;
                            if (isPortrait) {
                                try {
                                    var vObj = (constraints.video === true)
                                        ? { facingMode: { ideal: 'environment' } }
                                        : Object.assign({}, constraints.video);
                                    var reqW = (typeof vObj.width === 'number') ? vObj.width : (vObj.width && vObj.width.ideal);
                                    var reqH = (typeof vObj.height === 'number') ? vObj.height : (vObj.height && vObj.height.ideal);
                                    if (reqW && reqH) {
                                        var ratio = Math.max(reqW, reqH) / Math.min(reqW, reqH);
                                        if (ratio > 1.55) {
                                            var longSide = Math.max(reqW, reqH);
                                            var shortSide = Math.round(longSide * 0.75);
                                            if (reqW >= reqH) {
                                                vObj.width = { ideal: longSide };
                                                vObj.height = { ideal: shortSide };
                                            } else {
                                                vObj.width = { ideal: shortSide };
                                                vObj.height = { ideal: longSide };
                                            }
                                        }
                                    }
                                    if (!vObj.aspectRatio) {
                                        vObj.aspectRatio = { ideal: 0.75 };
                                    }
                                    var enhanced = Object.assign({}, constraints, { video: vObj });
                                    return origGum(enhanced).catch(function() {
                                        return origGum(constraints);
                                    });
                                } catch (e) {}
                            }
                        }
                        return origGum(constraints);
                    };
                }
            } catch (e) {}
        }

        function ensureVideoStyle() {
            if (!document.getElementById('zju-relay-video-fix') && document.head) {
                var style = document.createElement('style');
                style.id = 'zju-relay-video-fix';
                style.textContent = 'video { object-fit: cover !important; width: 100% !important; max-width: none !important; }';
                document.head.appendChild(style);
            }
        }

        function fitVideoElement(v) {
            if (!v || v.tagName !== 'VIDEO') return;
            try {
                v.style.setProperty('object-fit', 'cover', 'important');
                v.style.setProperty('width', '100%', 'important');
                v.style.setProperty('max-width', 'none', 'important');
                var parent = v.parentElement;
                if (!parent) return;
                var pr = parent.getBoundingClientRect();
                var vr = v.getBoundingClientRect();
                if (pr.width > 120 && vr.width > 0 && vr.width < pr.width * 0.94) {
                    v.style.setProperty('aspect-ratio', 'auto', 'important');
                    var targetH = Math.round(pr.height > 120 ? pr.height : vr.height);
                    if (targetH > 120) {
                        v.style.setProperty('height', targetH + 'px', 'important');
                    }
                }
            } catch (e) {}
        }

        function bindVideos() {
            ensureVideoStyle();
            var list = document.querySelectorAll('video');
            for (var i = 0; i < list.length; i++) {
                var v = list[i];
                if (!v.__zjuFitBound) {
                    v.__zjuFitBound = true;
                    v.addEventListener('loadedmetadata', function() { fitVideoElement(this); });
                    v.addEventListener('playing', function() { fitVideoElement(this); });
                }
                fitVideoElement(v);
            }
        }

        if (!window.__zjuRelayVideoObserver) {
            window.__zjuRelayVideoObserver = true;
            window.addEventListener('resize', bindVideos);
            try {
                var mo = new MutationObserver(function() { bindVideos(); });
                if (document.documentElement) {
                    mo.observe(document.documentElement, { childList: true, subtree: true });
                }
            } catch (e) {}
        }
        bindVideos();
    })();
""".trimIndent()

@Composable
private fun FloatingAutoScanWidget(
    expanded: Boolean,
    autoScanEnabled: Boolean,
    scanState: RelayScanUiState,
    externalQrPayload: String?,
    submitting: Boolean,
    onToggleExpand: () -> Unit,
    onTogglePause: () -> Unit,
    onManualScanNow: () -> Unit,
    onCopyExternal: (String) -> Unit,
    onOpenExternal: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val status = appStatusColors()
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)

    val targetTone = when (scanState) {
        RelayScanUiState.SCANNING, RelayScanUiState.SIGNED_OK -> status.success
        RelayScanUiState.PAUSED, RelayScanUiState.EXTERNAL_QR -> status.warning
        RelayScanUiState.LAST_FAILED -> status.danger
        RelayScanUiState.SUBMITTING -> status.success
    }
    val borderColor by animateColorAsState(
        targetValue = if (scanState == RelayScanUiState.SUBMITTING) {
            MaterialTheme.colorScheme.primary
        } else {
            targetTone.border
        },
        animationSpec = colorSpec,
        label = "relayWidgetBorder"
    )
    val dotColor by animateColorAsState(
        targetValue = if (scanState == RelayScanUiState.SUBMITTING) {
            MaterialTheme.colorScheme.primary
        } else {
            targetTone.dot
        },
        animationSpec = colorSpec,
        label = "relayWidgetDot"
    )

    val pulseAlphaState: androidx.compose.runtime.State<Float>? =
        if (autoScanEnabled && scanState == RelayScanUiState.SCANNING && animMode != AppAnimationMode.NONE) {
            val infinite = rememberInfiniteTransition(label = "scanDotPulse")
            infinite.animateFloat(
                initialValue = 0.35f,
                targetValue = 1f,
                animationSpec = AppMotion.pulseSpec(),
                label = "scanDotAlpha"
            )
        } else {
            null
        }

    val compactStatusLabel = when (scanState) {
        RelayScanUiState.SCANNING -> "自动识码中"
        RelayScanUiState.PAUSED -> "已暂停识码"
        RelayScanUiState.SUBMITTING -> "签到提交中"
        RelayScanUiState.SIGNED_OK -> "签到成功"
        RelayScanUiState.LAST_FAILED -> "等待新码"
        RelayScanUiState.EXTERNAL_QR -> "已识外部码"
    }

    val widgetWidth by animateDpAsState(
        targetValue = if (expanded) 244.dp else 154.dp,
        animationSpec = AppMotion.dpSpec(animMode),
        label = "relayWidgetWidth"
    )
    val padHorizontal by animateDpAsState(
        targetValue = if (expanded) 12.dp else 9.dp,
        animationSpec = AppMotion.dpSpec(animMode),
        label = "relayWidgetPadH"
    )
    val padVertical by animateDpAsState(
        targetValue = if (expanded) 12.dp else 6.dp,
        animationSpec = AppMotion.dpSpec(animMode),
        label = "relayWidgetPadV"
    )

    Surface(
        shape = AppShapes.Card,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.2.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        modifier = modifier.width(widgetWidth)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = padHorizontal, vertical = padVertical)
        ) {
            // 持久化顶栏：展开/收起全程保留「暂停/继续」与折叠箭头按钮，随宽度动画丝滑水平位移
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .pressBounceClickable(
                            scaleDown = AppMotion.PRESS_SCALE_CARD,
                            onClick = onToggleExpand
                        )
                        .padding(end = 2.dp, top = 2.dp, bottom = 2.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    AnimatedInlineState(
                        targetState = expanded,
                        contentAlignment = Alignment.CenterStart
                    ) { isExpanded ->
                        if (isExpanded) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QrCodeScanner,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "自动识码小窗",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (submitting) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(12.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .graphicsLayer { alpha = pulseAlphaState?.value ?: 1f }
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                }
                                Text(
                                    text = compactStatusLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(
                        onClick = onTogglePause,
                        modifier = Modifier.size(26.dp)
                    ) {
                        AnimatedInlineState(targetState = autoScanEnabled) { running ->
                            Icon(
                                imageVector = if (running) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (running) "暂停识码" else "恢复识码",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    AppIconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.size(26.dp)
                    ) {
                        AnimatedExpandChevron(
                            expanded = expanded,
                            contentDescription = if (expanded) "折叠小窗" else "展开小窗",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            ExpandableSection(expanded = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (submitting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(12.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .graphicsLayer { alpha = pulseAlphaState?.value ?: 1f }
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                        Text(
                            text = when (scanState) {
                                RelayScanUiState.SCANNING -> "2.5 FPS 自动识码中"
                                RelayScanUiState.PAUSED -> "已暂停自动识码"
                                RelayScanUiState.SUBMITTING -> "正在提交学在浙大签到..."
                                RelayScanUiState.SIGNED_OK -> "自动签到已完成"
                                RelayScanUiState.LAST_FAILED -> "未成功，继续监控新码"
                                RelayScanUiState.EXTERNAL_QR -> "识别到外部二维码"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (scanState == RelayScanUiState.SUBMITTING) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                targetTone.fg
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val extPayload = externalQrPayload
                    if (scanState == RelayScanUiState.EXTERNAL_QR && !extPayload.isNullOrBlank()) {
                        val isHttpUrl = extPayload.startsWith("http://", ignoreCase = true) ||
                            extPayload.startsWith("https://", ignoreCase = true)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isHttpUrl) {
                                AppButton(
                                    onClick = { onOpenExternal(extPayload) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp)
                                ) {
                                    Text("打开链接", fontSize = 11.sp, maxLines = 1)
                                }
                            }
                            AppTonalButton(
                                onClick = { onCopyExternal(extPayload) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(32.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("复制", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    } else if (scanState == RelayScanUiState.SIGNED_OK) {
                        AppButton(
                            onClick = onTogglePause,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                        ) {
                            Text("继续扫描下一场", fontSize = 11.sp, maxLines = 1)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppTonalButton(
                                enabled = !submitting,
                                onClick = onManualScanNow,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(32.dp)
                            ) {
                                Text("立即识码", fontSize = 11.sp, maxLines = 1)
                            }
                            AppOutlinedButton(
                                onClick = onTogglePause,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                border = BorderStroke(1.dp, appSubtleBorderColor()),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(32.dp)
                            ) {
                                Text(if (autoScanEnabled) "暂停" else "恢复", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 零堆内存抖动的 WebView 可见区域帧截取：
 * 复用同一个可变 Bitmap，优先使用 PixelCopy (API 26+，支持 WebRTC <video>/<canvas>/<img> 硬件合成层)，
 * 若窗口尚未就绪则自动回退到 WebView.draw(Canvas)。
 */
private suspend fun captureWebViewFrameReusable(
    window: Window,
    webView: WebView,
    buffer: ReusableRelayFrameBuffer,
    maxDimension: Int
): Bitmap? = withContext(Dispatchers.Main) {
    val w = webView.width
    val h = webView.height
    if (w < 64 || h < 64) return@withContext null

    val scale = (maxDimension.toFloat() / maxOf(w, h).toFloat()).coerceAtMost(1f)
    val dstW = (w * scale).roundToInt().coerceAtLeast(64)
    val dstH = (h * scale).roundToInt().coerceAtLeast(64)

    val loc = buffer.locationArray()
    webView.getLocationInWindow(loc)
    val srcRect = Rect(loc[0], loc[1], loc[0] + w, loc[1] + h)
    val bmp = buffer.obtainBitmap(dstW, dstH)

    val pixelCopyOk = if (srcRect.width() > 0 && srcRect.height() > 0 && webView.isAttachedToWindow) {
        suspendCancellableCoroutine<Boolean> { cont ->
            try {
                PixelCopy.request(
                    window,
                    srcRect,
                    bmp,
                    { result ->
                        if (cont.isActive) {
                            cont.resume(result == PixelCopy.SUCCESS)
                        }
                    },
                    Handler(Looper.getMainLooper())
                )
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(false)
            }
        }
    } else {
        false
    }

    if (pixelCopyOk) {
        return@withContext bmp
    }

    val fallbackOk = runCatching {
        bmp.eraseColor(android.graphics.Color.WHITE)
        val canvas = Canvas(bmp)
        canvas.scale(dstW.toFloat() / w.toFloat(), dstH.toFloat() / h.toFloat())
        canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
        webView.draw(canvas)
        true
    }.getOrDefault(false)

    if (fallbackOk) bmp else null
}

@Composable
private fun CustomRelayConfigDialog(
    currentCustomUrl: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val status = appStatusColors()
    var inputText by remember(currentCustomUrl) { mutableStateOf(currentCustomUrl) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val raw = inputText.trim()
        if (raw.isEmpty()) {
            focusManager.clearFocus()
            onSave("")
            return
        }
        val normalized = CoreProtocols.normalizeCustomRelayUrl(raw)
        if (normalized == null) {
            errorText = "请输入合法的 HTTPS 中继地址（禁止 http 明文、本地回环或浙大官方域名）"
            return
        }
        focusManager.clearFocus()
        onSave(normalized)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = AppShapes.Modal,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, appSubtleBorderColor()),
                tonalElevation = 0.dp,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .systemBarsPadding()
                    .imePadding()
                    .modalEntranceEffect()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "自定义实时中继服务",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                        AppIconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "关闭",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Text(
                        text = "支持填写自建的 qrelay HTTPS 地址；留空则恢复默认服务（${QrRelayActivity.DEFAULT_RELAY_URL}）。WebView 导航、摄像头授权及剪切板识别将自动锁定在所配置域名内。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = {
                            inputText = it
                            errorText = null
                        },
                        label = { Text("中继服务 HTTPS 地址") },
                        placeholder = { Text(QrRelayActivity.DEFAULT_RELAY_URL) },
                        singleLine = true,
                        isError = errorText != null,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!errorText.isNullOrBlank()) {
                        Text(
                            text = errorText!!,
                            fontSize = 12.sp,
                            color = status.danger.fg
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppOutlinedButton(
                            enabled = currentCustomUrl.isNotBlank(),
                            onClick = {
                                focusManager.clearFocus()
                                onSave("")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("恢复默认", maxLines = 1)
                        }
                        AppButton(
                            onClick = { submit() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("保存并加载", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
