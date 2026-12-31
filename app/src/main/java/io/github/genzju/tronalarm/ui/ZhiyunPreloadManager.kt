package io.github.genzju.tronalarm.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper
import io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient
import io.github.genzju.tronalarm.data.storage.SecurePrefsStore
import io.github.genzju.tronalarm.util.AppCacheCleaner
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * 智云课堂内置浏览器会话同步与「报警瞬间静音离屏 WebView 预热」管理器：
 * 1. 仅在后台检测到真实数字/扫码点名并触发闹钟的瞬间，启动离屏静音 WebView 提前加载当前课程直播间，
 *    让 5 秒版权片头在拿起手机解锁期间自然播完，并提前接入课堂实时转文字信息流；
 * 2. 使用 MutableContextWrapper 创建 WebView，点开 ZhiyunBrowserActivity 时零重载直接接管并解除静音；
 * 3. 若 60 秒内未被打开、签到成功、切换账号或页面关闭，立即停止加载并销毁释放，平时零流量零电耗；
 * 4. 内置「防回退选课主页」守卫：若 SSO/CAS 登录重定向回智云首页或选课列表，自动携带当前会话跳回直播间。
 */
class ZhiyunPreloadManager(
    private val appContext: Context,
    private val appScope: CoroutineScope,
    private val prefsStore: SecurePrefsStore,
    private val tronClient: ZjuTronAlarmClient
) {

    class ManagedWebViewEntry(
        val ownerAccountId: String,
        val normalizedCourseKey: String,
        val courseTitle: String,
        val teacherName: String,
        val mutableContext: MutableContextWrapper,
        val webView: WebView,
        val initialSession: ZjuTronAlarmClient.ZhiyunWebViewSession,
        val fromPreload: Boolean,
        initialDesktopMode: Boolean = false,
        val createdAtMillis: Long = System.currentTimeMillis()
    ) {
        @Volatile
        var currentUrl: String = initialSession.jump.url

        @Volatile
        var loadProgress: Int = 15

        @Volatile
        var canGoBack: Boolean = false

        @Volatile
        var isOffscreenPreload: Boolean = fromPreload

        @Volatile
        var isDesktopMode: Boolean = initialDesktopMode
            private set

        @Volatile
        var isDestroyed: Boolean = false

        var onProgressChanged: ((Int) -> Unit)? = null
        var onUrlChanged: ((String) -> Unit)? = null
        var onCanGoBackChanged: ((Boolean) -> Unit)? = null
        var onEnterCustomFullscreen: ((View, WebChromeClient.CustomViewCallback) -> Unit)? = null
        var onExitCustomFullscreen: (() -> Unit)? = null

        fun switchDesktopMode(enabled: Boolean) {
            if (isDestroyed) return
            isDesktopMode = enabled
            BrowserUserAgentHelper.reloadWithMode(
                webView = webView,
                desktopMode = enabled,
                mobileWideViewPort = true,
                fallbackUrl = currentUrl
            )
        }

        fun attachToActivity(activityContext: Context) {
            isOffscreenPreload = false
            mutableContext.baseContext = activityContext
            runCatching {
                webView.onResume()
                webView.evaluateJavascript(UNMUTE_MEDIA_JS, null)
            }
        }

        fun destroySafely(appContext: Context) {
            if (isDestroyed) return
            isDestroyed = true
            onProgressChanged = null
            onUrlChanged = null
            onCanGoBackChanged = null
            onEnterCustomFullscreen = null
            onExitCustomFullscreen = null
            runCatching {
                (webView.parent as? ViewGroup)?.removeView(webView)
                mutableContext.baseContext = appContext
                webView.stopLoading()
                webView.onPause()
                webView.loadUrl("about:blank")
                webView.clearHistory()
                webView.clearCache(false)
                webView.destroy()
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastSyncedAccountId: String? = null
    private var activePreloadJob: Job? = null
    private var activePreloadOwnerId: String = ""
    private var activePreloadCourseKey: String = ""
    private var unclaimedEntry: ManagedWebViewEntry? = null
    private var expireRunnable: Runnable? = null

    /**
     * 后台检测到数字/扫码点名并拉响闹钟时调用：立刻异步解析直播间并拉起静音离屏 WebView 预热（超保留时长未打开自动销毁）
     */
    fun preloadForAlarm(
        courseTitle: String,
        teacherName: String,
        retentionMillis: Long = PRELOAD_TTL_MS,
        wifiOnly: Boolean = false
    ) {
        val ownerId = prefsStore.activeAccountIdFlow.value
        if (ownerId.isBlank() || courseTitle.isBlank()) return
        if (wifiOnly && !isWifiTransportActive(appContext)) {
            DiagnosticLogBuffer.log("ZHIYUN_PRELOAD", "已开启仅 Wi-Fi 预热，当前为非 Wi-Fi 网络，跳过预热 《$courseTitle》")
            return
        }
        val normalizedKey = ZhiyunClassroomHelper.normalizeCourseTitle(courseTitle)
        val safeRetentionMs = retentionMillis.coerceIn(MIN_PRELOAD_TTL_MS, MAX_PRELOAD_TTL_MS)
        val retentionSec = safeRetentionMs / 1000L

        mainHandler.post {
            val existing = unclaimedEntry
            if (existing != null &&
                !existing.isDestroyed &&
                existing.ownerAccountId == ownerId &&
                existing.normalizedCourseKey == normalizedKey &&
                System.currentTimeMillis() - existing.createdAtMillis < safeRetentionMs
            ) {
                scheduleExpireTimer(existing, safeRetentionMs)
                return@post
            }

            cancelExpireTimer()
            unclaimedEntry?.destroySafely(appContext)
            unclaimedEntry = null
            activePreloadJob?.cancel()
            activePreloadOwnerId = ownerId
            activePreloadCourseKey = normalizedKey

            activePreloadJob = appScope.launch(Dispatchers.IO) {
                val session = runCatching {
                    tronClient.prepareZhiyunWebViewSession(
                        courseTitle = courseTitle,
                        teacherName = teacherName
                    )
                }.getOrNull() ?: return@launch

                if (prefsStore.activeAccountIdFlow.value != ownerId) return@launch

                withContext(Dispatchers.Main) {
                    if (prefsStore.activeAccountIdFlow.value != ownerId) return@withContext
                    if (activePreloadOwnerId != ownerId || activePreloadCourseKey != normalizedKey) return@withContext

                    cancelExpireTimer()
                    unclaimedEntry?.destroySafely(appContext)
                    unclaimedEntry = null

                    val entry = runCatching {
                        createManagedWebView(
                            hostContext = appContext,
                            session = session,
                            courseTitle = courseTitle,
                            teacherName = teacherName,
                            isOffscreenPreload = true,
                            pageBgArgb = null
                        )
                    }.getOrNull() ?: return@withContext

                    unclaimedEntry = entry
                    scheduleExpireTimer(entry, safeRetentionMs)
                    DiagnosticLogBuffer.log(
                        "ZHIYUN_PRELOAD",
                        "已启动静音预热 《$courseTitle》 -> ${if (session.jump.isLiveRoom) "直播间" else "入口页"}（${retentionSec}s未打开自动释放）"
                    )
                }
            }
        }
    }

    /**
     * 尝试认领与当前账号、当前课程匹配的预热 WebView（若预热仍在解析会话，则短暂等待合并同一请求）
     */
    suspend fun claimOrAwaitPreloaded(
        ownerAccountId: String,
        courseTitle: String
    ): ManagedWebViewEntry? {
        if (ownerAccountId.isBlank()) return null
        val targetKey = ZhiyunClassroomHelper.normalizeCourseTitle(courseTitle)

        // 先检查是否已有就绪的预热实例
        val immediate = withContext(Dispatchers.Main) {
            tryClaimLocked(ownerAccountId, targetKey)
        }
        if (immediate != null) return immediate

        // 若同一课程预热正处于网络解析阶段，短暂等待其完成避免重复握手
        val inFlightJob = withContext(Dispatchers.Main) {
            if (activePreloadJob?.isActive == true &&
                activePreloadOwnerId == ownerAccountId &&
                (targetKey.isEmpty() || activePreloadCourseKey == targetKey)
            ) {
                activePreloadJob
            } else {
                null
            }
        }
        if (inFlightJob != null) {
            withTimeoutOrNull(3_500L) { inFlightJob.join() }
            return withContext(Dispatchers.Main) {
                tryClaimLocked(ownerAccountId, targetKey)
            }
        }
        return null
    }

    private fun tryClaimLocked(ownerAccountId: String, targetKey: String): ManagedWebViewEntry? {
        val entry = unclaimedEntry ?: return null
        if (entry.isDestroyed) {
            unclaimedEntry = null
            cancelExpireTimer()
            return null
        }
        val accountMatches = entry.ownerAccountId == ownerAccountId
        val courseMatches = targetKey.isEmpty() || entry.normalizedCourseKey == targetKey
        if (!accountMatches || !courseMatches) {
            return null
        }
        unclaimedEntry = null
        cancelExpireTimer()
        DiagnosticLogBuffer.log(
            "ZHIYUN_PRELOAD",
            "命中预热实例并无感接管 《${entry.courseTitle}》（已预热 ${(System.currentTimeMillis() - entry.createdAtMillis) / 1000L}s）"
        )
        return entry
    }

    /**
     * 清理未认领的离屏预热实例（签到完成 / 账号切换 / 退出登录 / 缓存清理时立即释放）。
     * 若当前已在主线程则同步立即销毁，消除缓存清理与离屏 WebView 销毁的竞态。
     */
    fun clearUnclaimedPreload(reason: String = "manual") {
        val action = Runnable {
            activePreloadJob?.cancel()
            activePreloadJob = null
            activePreloadOwnerId = ""
            activePreloadCourseKey = ""
            cancelExpireTimer()
            val entry = unclaimedEntry
            unclaimedEntry = null
            if (entry != null && !entry.isDestroyed) {
                entry.destroySafely(appContext)
                DiagnosticLogBuffer.log("ZHIYUN_PRELOAD", "已释放未认领预热 WebView（原因：$reason）")
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    private fun scheduleExpireTimer(entry: ManagedWebViewEntry, retentionMillis: Long) {
        cancelExpireTimer()
        val retentionSec = retentionMillis / 1000L
        val r = Runnable {
            if (unclaimedEntry === entry) {
                unclaimedEntry = null
                activePreloadOwnerId = ""
                activePreloadCourseKey = ""
                entry.destroySafely(appContext)
                DiagnosticLogBuffer.log("ZHIYUN_PRELOAD", "智云课堂预热超时(${retentionSec}s)自动销毁释放资源")
            }
        }
        expireRunnable = r
        mainHandler.postDelayed(r, retentionMillis)
    }

    private fun cancelExpireTimer() {
        expireRunnable?.let { mainHandler.removeCallbacks(it) }
        expireRunnable = null
    }

    /**
     * 退出登录或移除当前活跃账号时清空系统 WebView 持久化 Cookie，防止旧账号智云/通行证会话残留
     */
    fun clearWebViewCookies() {
        clearUnclaimedPreload("account_cleared")
        mainHandler.post {
            lastSyncedAccountId = null
            runCatching {
                AppCacheCleaner.markChromiumInitialized()
                val cm = CookieManager.getInstance()
                cm.removeAllCookies { runCatching { cm.flush() } }
            }
        }
    }

    /**
     * 将当前账号的最新 Cookie 写入系统 WebView CookieManager，并并行等待 Chromium 异步回调落盘完毕，
     * 消除首次打开 WebView 或跨账号清理旧 Cookie 时与首跳 loadUrl 的竞态与串行等待延迟。
     */
    suspend fun syncCookiesForSession(session: ZjuTronAlarmClient.ZhiyunWebViewSession) {
        AppCacheCleaner.markChromiumInitialized()
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        val accountChanged = lastSyncedAccountId != session.ownerAccountId
        val shouldClearExisting = accountChanged &&
            (lastSyncedAccountId != null || session.bearerToken.isNotBlank())
        if (shouldClearExisting) {
            withTimeoutOrNull(1_500L) {
                suspendCancellableCoroutine<Unit> { cont ->
                    runCatching {
                        cm.removeAllCookies {
                            if (cont.isActive) cont.resume(Unit)
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
        lastSyncedAccountId = session.ownerAccountId
        val pairs = session.cookiesForWebView
        if (pairs.isNotEmpty()) {
            withTimeoutOrNull(2_000L) {
                suspendCancellableCoroutine<Unit> { cont ->
                    val remaining = AtomicInteger(pairs.size)
                    val markDone = {
                        if (remaining.decrementAndGet() <= 0 && cont.isActive) {
                            cont.resume(Unit)
                        }
                    }
                    for ((url, cookieHeader) in pairs) {
                        runCatching {
                            cm.setCookie(url, cookieHeader) { markDone() }
                        }.onFailure {
                            markDone()
                        }
                    }
                }
            }
        }
        runCatching { cm.flush() }
    }

    /**
     * 创建并加载一个统一配置的智云课堂 WebView（供离屏预热与页面直开共同复用）
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun createManagedWebView(
        hostContext: Context,
        session: ZjuTronAlarmClient.ZhiyunWebViewSession,
        courseTitle: String,
        teacherName: String,
        isOffscreenPreload: Boolean,
        pageBgArgb: Int?
    ): ManagedWebViewEntry {
        val mutableCtx = MutableContextWrapper(hostContext)
        AppCacheCleaner.markChromiumInitialized()
        val webView = WebView(mutableCtx)
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)

        // 必须在 WebView 引擎初始化完成后等待 Cookie 同步落盘，再触发首跳 loadUrl
        syncCookiesForSession(session)
        val initialDesktopMode = prefsStore.configFlow.value.browserDesktopMode

        val entry = ManagedWebViewEntry(
            ownerAccountId = session.ownerAccountId,
            normalizedCourseKey = ZhiyunClassroomHelper.normalizeCourseTitle(courseTitle),
            courseTitle = courseTitle,
            teacherName = teacherName,
            mutableContext = mutableCtx,
            webView = webView,
            initialSession = session,
            fromPreload = isOffscreenPreload,
            initialDesktopMode = initialDesktopMode
        )

        var targetLivingRoomUrl: String? = session.jump.url.takeIf {
            session.jump.isLiveRoom && it.contains("/livingroom", ignoreCase = true)
        }
        var autoLoginSubmitted = false
        var homeToLiveRedirectCount = 0
        var postWebLoginResolveStarted = false

        fun maybeEnforceLiveRoom(view: WebView?, loadedUrl: String) {
            if (view == null || entry.isDestroyed) return
            if (!ZhiyunClassroomHelper.isZhiyunHomeOrCourseListUrl(loadedUrl)) return

            // 场景 1：已明确解析出直播间地址，但 SSO 跳转/前端路由回落到了选课主页 -> 直接跳回直播间
            val liveUrl = targetLivingRoomUrl
            if (!liveUrl.isNullOrBlank() && homeToLiveRedirectCount < 2) {
                homeToLiveRedirectCount++
                entry.currentUrl = liveUrl
                entry.onUrlChanged?.invoke(liveUrl)
                view.post {
                    if (!entry.isDestroyed) {
                        view.loadUrl(liveUrl)
                    }
                }
                return
            }

            // 场景 2：网页登录账号无本地密码导致前置解析未拿到 _token，但在 WebView 完成 SSO 后 Cookie 已写入 -> 立即用新 _token 解析直播间并直达
            if (liveUrl.isNullOrBlank() && !postWebLoginResolveStarted && courseTitle.isNotBlank()) {
                val rawCk = runCatching {
                    AppCacheCleaner.markChromiumInitialized()
                    CookieManager.getInstance().getCookie("https://classroom.zju.edu.cn/")
                }.getOrNull()
                val freshToken = tronClient.extractZhiyunBearerTokenFromCookieHeader(rawCk)
                if (!freshToken.isNullOrBlank()) {
                    postWebLoginResolveStarted = true
                    appScope.launch(Dispatchers.IO) {
                        val resolved = runCatching {
                            tronClient.resolveZhiyunClassroomWebUrl(
                                courseTitle = courseTitle,
                                teacherName = teacherName,
                                bearerTokenOverride = freshToken
                            )
                        }.getOrNull()
                        if (resolved != null && resolved.isLiveRoom && resolved.url.contains("/livingroom", true)) {
                            withContext(Dispatchers.Main) {
                                if (!entry.isDestroyed) {
                                    targetLivingRoomUrl = resolved.url
                                    homeToLiveRedirectCount++
                                    entry.currentUrl = resolved.url
                                    entry.onUrlChanged?.invoke(resolved.url)
                                    view.loadUrl(resolved.url)
                                }
                            }
                        }
                    }
                }
            }
        }

        webView.apply {
            if (pageBgArgb != null) {
                setBackgroundColor(pageBgArgb)
            }
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isFocusable = true
            isFocusableInTouchMode = true

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                setGeolocationEnabled(false)
                mediaPlaybackRequiresUserGesture = false
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            BrowserUserAgentHelper.applyMode(
                webView = this,
                desktopMode = initialDesktopMode,
                mobileWideViewPort = true
            )

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    entry.loadProgress = newProgress
                    entry.onProgressChanged?.invoke(newProgress)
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

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    val v = view ?: return
                    val cb = callback ?: return
                    val handler = entry.onEnterCustomFullscreen
                    if (handler != null && !entry.isOffscreenPreload) {
                        handler(v, cb)
                    } else {
                        runCatching { cb.onCustomViewHidden() }
                    }
                }

                override fun onHideCustomView() {
                    entry.onExitCustomFullscreen?.invoke()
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
                    view?.evaluateJavascript(BLOCK_WEB_SENSORS_JS, null)
                    if (entry.isDesktopMode) {
                        view?.evaluateJavascript(BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS, null)
                    }
                    if (entry.isOffscreenPreload) {
                        view?.evaluateJavascript(PRELOAD_MUTE_JS, null)
                    }
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    val u = url.orEmpty()
                    if (u.isNotBlank()) {
                        entry.currentUrl = u
                        entry.canGoBack = view?.canGoBack() == true
                        entry.onUrlChanged?.invoke(u)
                        entry.onCanGoBackChanged?.invoke(entry.canGoBack)
                        maybeEnforceLiveRoom(view, u)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val u = url.orEmpty()
                    entry.currentUrl = u
                    entry.canGoBack = view?.canGoBack() == true
                    entry.onUrlChanged?.invoke(u)
                    entry.onCanGoBackChanged?.invoke(entry.canGoBack)
                    view?.evaluateJavascript(BLOCK_WEB_SENSORS_JS, null)
                    if (entry.isDesktopMode) {
                        view?.evaluateJavascript(BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS, null)
                    }
                    if (entry.isOffscreenPreload) {
                        view?.evaluateJavascript(PRELOAD_MUTE_JS, null)
                    }

                    // 若重定向至浙大统一身份认证页且本地已有当前账号凭证，自动单次提交完成登录
                    if (!autoLoginSubmitted &&
                        u.contains("zjuam.zju.edu.cn/cas/login") &&
                        session.studentId.isNotBlank() &&
                        session.password.isNotEmpty()
                    ) {
                        autoLoginSubmitted = true
                        val js = buildAutoCasLoginJs(session.studentId, session.password)
                        view?.evaluateJavascript(js, null)
                        return
                    }

                    maybeEnforceLiveRoom(view, u)
                }
            }

            if (isOffscreenPreload) {
                // 为离屏 WebView 赋予真实视口尺寸并激活渲染管线，确保 5 秒版权片头与实时转文字连接在后台正常启动
                val preloadW = if (initialDesktopMode) BrowserUserAgentHelper.DESKTOP_VIEWPORT_WIDTH else 1080
                val preloadH = if (initialDesktopMode) 800 else 1920
                val wSpec = View.MeasureSpec.makeMeasureSpec(preloadW, View.MeasureSpec.EXACTLY)
                val hSpec = View.MeasureSpec.makeMeasureSpec(preloadH, View.MeasureSpec.EXACTLY)
                measure(wSpec, hSpec)
                layout(0, 0, preloadW, preloadH)
                onResume()
            }

            val initialLoadUrl = resolveInitialWebViewUrl(session)
            entry.currentUrl = initialLoadUrl
            loadUrl(initialLoadUrl)
        }

        return entry
    }

    companion object {
        const val PRELOAD_TTL_MS = 300_000L
        const val MIN_PRELOAD_TTL_MS = 30_000L
        const val MAX_PRELOAD_TTL_MS = 570_000L

        fun isWifiTransportActive(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val net = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            }.getOrDefault(false)
        }

        /**
         * 决定首跳加载地址：
         * - 若当前会话已获取智云 _token 且已解析出目标直播间/课程页，直接打开目标地址（免额外 SSO 跳转）；
         * - 若尚缺智云 _token，则通过 tgmedia auth/login 并携带 forward=目标地址，令 SSO 完成后直接落入直播间而非选课主页。
         */
        fun resolveInitialWebViewUrl(session: ZjuTronAlarmClient.ZhiyunWebViewSession): String {
            val targetUrl = session.jump.url.ifBlank { ZhiyunClassroomHelper.ZHIYUN_HOME_URL }
            return if (session.bearerToken.isNotBlank()) {
                targetUrl
            } else {
                ZhiyunClassroomHelper.buildSsoForwardUrl(targetUrl)
            }
        }

        private fun buildAutoCasLoginJs(studentId: String, password: String): String {
            val sidLit = JSONObject.quote(studentId)
            val pwdLit = JSONObject.quote(password)
            return """
                (function() {
                    if (window.__tronZhiyunAutoLoginRan) return;
                    window.__tronZhiyunAutoLoginRan = true;
                    var attempts = 0;
                    function trySubmit() {
                        attempts++;
                        var cap = document.getElementById('authcode');
                        if (cap && cap.offsetParent !== null) return;
                        var u = document.getElementById('username') || document.querySelector('input[name="username"]');
                        var p = document.getElementById('password') || document.querySelector('input[name="password"]');
                        var btn = document.getElementById('dl') || document.querySelector('button[type="submit"], input[type="submit"]');
                        var scriptsReady = (document.readyState === 'complete') &&
                            (typeof window.RSAUtils !== 'undefined' || attempts >= 6);
                        if (u && p && btn && scriptsReady) {
                            u.value = $sidLit;
                            p.value = $pwdLit;
                            u.dispatchEvent(new Event('input', { bubbles: true }));
                            u.dispatchEvent(new Event('change', { bubbles: true }));
                            p.dispatchEvent(new Event('input', { bubbles: true }));
                            p.dispatchEvent(new Event('change', { bubbles: true }));
                            setTimeout(function() { btn.click(); }, 250);
                            return;
                        }
                        if (attempts < 15) {
                            setTimeout(trySubmit, 200);
                        }
                    }
                    trySubmit();
                })();
            """.trimIndent()
        }

        private val PRELOAD_MUTE_JS = """
            (function() {
                window.__tronZhiyunPreloadMuted = true;
                function muteAll() {
                    if (!window.__tronZhiyunPreloadMuted) return;
                    var els = document.querySelectorAll('video, audio');
                    for (var i = 0; i < els.length; i++) {
                        try { els[i].muted = true; els[i].volume = 0; } catch (e) {}
                    }
                }
                muteAll();
                if (!window.__tronZhiyunMuteHooked) {
                    window.__tronZhiyunMuteHooked = true;
                    var origPlay = HTMLMediaElement.prototype.play;
                    HTMLMediaElement.prototype.play = function() {
                        if (window.__tronZhiyunPreloadMuted) {
                            try { this.muted = true; this.volume = 0; } catch (e) {}
                        }
                        return origPlay.apply(this, arguments);
                    };
                    if (document.documentElement && typeof MutationObserver !== 'undefined') {
                        new MutationObserver(muteAll).observe(document.documentElement, { childList: true, subtree: true });
                    }
                }
            })();
        """.trimIndent()

        private val UNMUTE_MEDIA_JS = """
            (function() {
                window.__tronZhiyunPreloadMuted = false;
                var els = document.querySelectorAll('video, audio');
                for (var i = 0; i < els.length; i++) {
                    try { els[i].muted = false; els[i].volume = 1.0; } catch (e) {}
                }
            })();
        """.trimIndent()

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
                var sensorClasses = ['Gyroscope', 'Accelerometer', 'LinearAccelerationSensor', 'GravitySensor', 'AbsoluteOrientationSensor', 'RelativeOrientationSensor'];
                for (var i = 0; i < sensorClasses.length; i++) {
                    try { window[sensorClasses[i]] = undefined; } catch (e) {}
                }
            })();
        """.trimIndent()
    }
}
