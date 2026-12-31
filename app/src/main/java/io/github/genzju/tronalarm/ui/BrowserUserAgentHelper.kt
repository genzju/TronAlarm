package io.github.genzju.tronalarm.ui

import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.genzju.tronalarm.ui.components.AppIconButton
import org.json.JSONObject

/**
 * 内置浏览器 User-Agent 与电脑端界面统一助手：
 * - 电脑端模式采用纯 Windows Chrome 桌面标识，彻底去除 Android / Mobile / wv 字段；
 * - 同步启用宽视口概览缩放，并在页面加载前后注入 1280px 桌面视口与 navigator.platform / userAgentData 适配脚本，
 *   确保智云课堂、统一身份认证及响应式 SPA 页面真正渲染桌面端排版。
 */
object BrowserUserAgentHelper {
    const val DESKTOP_VIEWPORT_WIDTH = 1280

    const val MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun resolveUserAgent(desktopMode: Boolean): String =
        if (desktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT

    fun containsMobileOrAndroidIdentifier(userAgent: String): Boolean {
        val lower = userAgent.lowercase()
        return lower.contains("android") ||
            lower.contains("mobile") ||
            lower.contains("; wv") ||
            lower.contains("(wv)")
    }

    fun applyMode(
        webView: WebView,
        desktopMode: Boolean,
        mobileWideViewPort: Boolean
    ) {
        webView.settings.apply {
            userAgentString = resolveUserAgent(desktopMode)
            useWideViewPort = if (desktopMode) true else mobileWideViewPort
            loadWithOverviewMode = if (desktopMode) true else mobileWideViewPort
            layoutAlgorithm = if (desktopMode) {
                WebSettings.LayoutAlgorithm.NORMAL
            } else {
                WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
            }
        }
    }

    fun reloadWithMode(
        webView: WebView,
        desktopMode: Boolean,
        mobileWideViewPort: Boolean,
        fallbackUrl: String
    ) {
        applyMode(
            webView = webView,
            desktopMode = desktopMode,
            mobileWideViewPort = mobileWideViewPort
        )
        val target = webView.url
            ?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: fallbackUrl.takeIf { it.isNotBlank() && it != "about:blank" }
        if (!target.isNullOrBlank()) {
            webView.loadUrl(target)
        } else {
            webView.reload()
        }
    }

    val DESKTOP_MODE_PATCH_JS: String = """
        (function() {
            window.__tronDesktopMode = true;
            try {
                Object.defineProperty(Navigator.prototype, 'platform', {
                    get: function() { return 'Win32'; },
                    configurable: true
                });
            } catch (e) {}
            try {
                Object.defineProperty(navigator, 'platform', {
                    get: function() { return 'Win32'; },
                    configurable: true
                });
            } catch (e) {}
            try {
                var desktopBrands = [
                    { brand: 'Google Chrome', version: '131' },
                    { brand: 'Chromium', version: '131' },
                    { brand: 'Not_A Brand', version: '24' }
                ];
                var desktopUaData = {
                    brands: desktopBrands,
                    mobile: false,
                    platform: 'Windows',
                    getHighEntropyValues: function() {
                        return Promise.resolve({
                            brands: desktopBrands,
                            fullVersionList: [
                                { brand: 'Google Chrome', version: '131.0.0.0' },
                                { brand: 'Chromium', version: '131.0.0.0' },
                                { brand: 'Not_A Brand', version: '24.0.0.0' }
                            ],
                            mobile: false,
                            model: '',
                            platform: 'Windows',
                            platformVersion: '15.0.0',
                            architecture: 'x86',
                            bitness: '64',
                            uaFullVersion: '131.0.0.0'
                        });
                    },
                    toJSON: function() {
                        return { brands: desktopBrands, mobile: false, platform: 'Windows' };
                    }
                };
                Object.defineProperty(navigator, 'userAgentData', {
                    get: function() { return desktopUaData; },
                    configurable: true
                });
            } catch (e) {}
            function enforceDesktopViewport() {
                if (!window.__tronDesktopMode) return;
                var head = document.head || document.documentElement;
                if (!head) return;
                var desired = 'width=$DESKTOP_VIEWPORT_WIDTH, user-scalable=yes';
                var meta = document.querySelector('meta[name="viewport"]');
                if (!meta) {
                    meta = document.createElement('meta');
                    meta.name = 'viewport';
                    meta.content = desired;
                    head.appendChild(meta);
                } else if (meta.getAttribute('content') !== desired) {
                    meta.setAttribute('content', desired);
                }
            }
            enforceDesktopViewport();
            if (!window.__tronDesktopViewportObserved && typeof MutationObserver !== 'undefined') {
                var root = document.head || document.documentElement;
                if (root) {
                    window.__tronDesktopViewportObserved = true;
                    new MutationObserver(enforceDesktopViewport).observe(root, {
                        childList: true,
                        subtree: true,
                        attributes: true,
                        attributeFilter: ['content']
                    });
                }
            }
        })();
    """.trimIndent()

    /**
     * 屏蔽网页陀螺仪/方向/加速度传感器监听，避免第三方页面触发国产系统「获取设备动作与方向」权限弹窗
     */
    val BLOCK_WEB_SENSORS_JS: String = """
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

    /**
     * 内置浏览器重定向至浙大统一身份认证页且本地已有凭据时，自动单次填写并提交（遇验证码时主动退让交由用户手动输入）
     */
    fun buildAutoCasLoginJs(studentId: String, password: String): String {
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
}

@Composable
internal fun DesktopModeToggleIconButton(
    desktopMode: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppIconButton(
        onClick = onToggle,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(
                    if (desktopMode) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.DesktopWindows,
                contentDescription = if (desktopMode) "切回手机端界面" else "切换电脑端界面",
                tint = if (desktopMode) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
