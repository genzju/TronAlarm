package io.github.genzju.tronalarm.util

import com.google.gson.JsonParser
import io.github.genzju.tronalarm.BuildConfig
import io.github.genzju.tronalarm.data.storage.SecurePrefsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * GitHub Releases 公开发行版本信息
 */
data class GithubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseTitle: String,
    val bodyNotes: String,
    val htmlUrl: String,
    val publishedAtIso: String = "",
    val apkDownloadUrl: String = "",
    val apkFileName: String = "",
    val apkSizeBytes: Long = 0L,
    val apkSha256: String = ""
) {
    val preferredOpenUrl: String
        get() = apkDownloadUrl.ifBlank { htmlUrl }
}

sealed interface UpdateCheckOutcome {
    data class UpdateAvailable(val release: GithubReleaseInfo) : UpdateCheckOutcome
    data class UpToDate(val latestTag: String, val releaseUrl: String) : UpdateCheckOutcome
    data class Failed(val message: String, val fallbackUrl: String = GithubUpdateChecker.RELEASES_PAGE_URL) : UpdateCheckOutcome
}

/**
 * 基于 GitHub Public Releases API 的零权限自动更新检测器：
 * - 仅请求公开只读接口 https://api.github.com/repos/genzju/TronAlarm/releases/latest，不携带任何账号 Cookie 或设备标识；
 * - 严格校验下载与详情页链接仅限受信任的 GitHub HTTPS 域名，杜绝被劫持跳转至第三方恶意下载地址；
 * - 支持每日至多一次非打扰静默检测（尊重用户「暂不提醒此版本」）与「更多功能 -> 检查更新」主动即时检测；
 * - 通过系统浏览器/下载器打开官方 Release APK 链接，零新增 REQUEST_INSTALL_PACKAGES 敏感权限。
 */
class GithubUpdateChecker(
    private val store: SecurePrefsStore,
    private val baseClient: OkHttpClient? = null
) {
    private val checkMutex = Mutex()
    private val httpClient: OkHttpClient by lazy {
        (baseClient?.newBuilder() ?: OkHttpClient.Builder())
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val _availableUpdateFlow = MutableStateFlow<GithubReleaseInfo?>(null)
    val availableUpdateFlow: StateFlow<GithubReleaseInfo?> = _availableUpdateFlow.asStateFlow()

    /**
     * 每日至多一次后台静默检查（仅在联网且距上次检查超过 24 小时时触发，不打扰用户）
     */
    suspend fun checkQuietlyIfDue(
        hasNetwork: Boolean,
        currentVersion: String = BuildConfig.VERSION_NAME
    ) {
        if (!hasNetwork) return
        val now = System.currentTimeMillis()
        if (now - store.lastUpdateCheckMillis < AUTO_CHECK_INTERVAL_MS) return
        checkForUpdate(currentVersion = currentVersion, isManual = false)
    }

    /**
     * 执行 GitHub Releases 最新版本检查（手动检查会始终反馈最新结果并清除旧的忽略标记限制）
     */
    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME,
        isManual: Boolean = true
    ): UpdateCheckOutcome = checkMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url(LATEST_RELEASE_API_URL)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "TronAlarm/$currentVersion")
                    .get()
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    when {
                        resp.code == 404 -> {
                            store.lastUpdateCheckMillis = System.currentTimeMillis()
                            _availableUpdateFlow.value = null
                            UpdateCheckOutcome.UpToDate("v$currentVersion", RELEASES_PAGE_URL)
                        }
                        resp.code == 403 || resp.code == 429 -> {
                            UpdateCheckOutcome.Failed("GitHub API 请求受限（稍后重试或直接前往 Release 页面查看）")
                        }
                        !resp.isSuccessful -> {
                            UpdateCheckOutcome.Failed("检查更新失败 (HTTP ${resp.code})")
                        }
                        else -> {
                            val body = resp.body?.string().orEmpty()
                            val release = parseLatestReleaseJson(body)
                                ?: return@withContext UpdateCheckOutcome.Failed("无法解析 GitHub Release 版本信息")
                            store.lastUpdateCheckMillis = System.currentTimeMillis()
                            if (isNewerVersion(release.versionName, currentVersion)) {
                                if (isManual || !store.ignoredUpdateTag.equals(release.tagName, ignoreCase = true)) {
                                    _availableUpdateFlow.value = release
                                }
                                DiagnosticLogBuffer.log(
                                    "UPDATE",
                                    "检测到新版本 ${release.tagName}（当前 v$currentVersion）"
                                )
                                UpdateCheckOutcome.UpdateAvailable(release)
                            } else {
                                _availableUpdateFlow.value = null
                                UpdateCheckOutcome.UpToDate(release.tagName, release.htmlUrl)
                            }
                        }
                    }
                }
            } catch (_: IOException) {
                UpdateCheckOutcome.Failed("连接 GitHub 失败，请检查当前网络后重试")
            } catch (e: Exception) {
                UpdateCheckOutcome.Failed("检查更新异常：${e.message?.take(48) ?: e.javaClass.simpleName}")
            }
        }
    }

    fun ignoreReleaseVersion(tagName: String) {
        val clean = tagName.trim()
        if (clean.isNotEmpty()) {
            store.ignoredUpdateTag = clean
        }
        if (_availableUpdateFlow.value?.tagName.equals(clean, ignoreCase = true)) {
            _availableUpdateFlow.value = null
        }
    }

    companion object {
        const val GITHUB_OWNER = "genzju"
        const val GITHUB_REPO = "TronAlarm"
        const val LATEST_RELEASE_API_URL =
            "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
        const val RELEASES_PAGE_URL =
            "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
        internal const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

        private val TRUSTED_GITHUB_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com"
        )

        fun isTrustedGithubUrl(rawUrl: String?): Boolean {
            val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return false
            if (parsed.scheme != "https") return false
            if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
            if (parsed.port != 443) return false
            val host = parsed.host.lowercase()
            if (host !in TRUSTED_GITHUB_HOSTS) return false
            if (host == "github.com") {
                val segs = parsed.pathSegments
                if (segs.size < 3) return false
                if (!segs[0].equals(GITHUB_OWNER, ignoreCase = true)) return false
                if (!segs[1].equals(GITHUB_REPO, ignoreCase = true)) return false
                if (!segs[2].equals("releases", ignoreCase = true)) return false
            }
            return true
        }

        /**
         * 语义化版本号比较（支持 v1.1.0 / 1.2.0 / 1.1.0-debug / 1.2.0-rc.1 等格式）：
         * 返回 >0 表示 remote 新于 current，0 表示相等，<0 表示更旧。
         */
        fun compareSemVer(remoteRaw: String, currentRaw: String): Int {
            val (rNums, rPre) = parseVersionParts(remoteRaw)
            val (cNums, cPre) = parseVersionParts(currentRaw)
            val maxLen = maxOf(rNums.size, cNums.size)
            for (i in 0 until maxLen) {
                val rv = rNums.getOrElse(i) { 0 }
                val cv = cNums.getOrElse(i) { 0 }
                if (rv != cv) return rv.compareTo(cv)
            }
            // 主版本号相同时，正式版（无预发布后缀）新于带 -debug/-beta/-rc 后缀的版本
            return when {
                rPre.isEmpty() && cPre.isNotEmpty() -> 1
                rPre.isNotEmpty() && cPre.isEmpty() -> -1
                else -> rPre.compareTo(cPre, ignoreCase = true)
            }
        }

        fun isNewerVersion(remoteRaw: String, currentRaw: String): Boolean =
            compareSemVer(remoteRaw, currentRaw) > 0

        private fun parseVersionParts(raw: String): Pair<List<Int>, String> {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            val dashIdx = cleaned.indexOf('-')
            val core = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
            val pre = if (dashIdx >= 0) cleaned.substring(dashIdx + 1).trim() else ""
            val nums = core.split('.')
                .mapNotNull { seg -> seg.takeWhile { it.isDigit() }.toIntOrNull() }
                .ifEmpty { listOf(0) }
            return nums to pre
        }

        /**
         * 解析 GitHub /releases/latest 返回 JSON，严格过滤草稿、预发布与非受信任 HTTPS 链接
         */
        fun parseLatestReleaseJson(rawJson: String): GithubReleaseInfo? {
            if (rawJson.isBlank()) return null
            val root = runCatching {
                JsonParser.parseString(rawJson).takeIf { it.isJsonObject }?.asJsonObject
            }.getOrNull() ?: return null

            val isDraft = root.get("draft")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            val isPrerelease = root.get("prerelease")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            if (isDraft || isPrerelease) return null

            val tag = root.get("tag_name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (tag.isEmpty()) return null
            val version = tag.removePrefix("v").removePrefix("V")
            val title = root.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                .ifBlank { "TronAlarm $tag" }
            val body = root.get("body")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val htmlUrl = root.get("html_url")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?.takeIf { isTrustedGithubUrl(it) }
                ?: RELEASES_PAGE_URL
            val publishedAt = root.get("published_at")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

            var bestApkUrl = ""
            var bestApkName = ""
            var bestApkSize = 0L
            var bestApkSha = ""

            val assets = root.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray
            if (assets != null) {
                for (el in assets) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    val name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    val dlUrl = obj.get("browser_download_url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    if (!isTrustedGithubUrl(dlUrl)) continue
                    val size = obj.get("size")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
                    val digest = obj.get("digest")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                        .removePrefix("sha256:")
                    val isPreferred = name.equals("app-release.apk", ignoreCase = true) ||
                        name.contains("release", ignoreCase = true)
                    if (bestApkUrl.isEmpty() || isPreferred) {
                        bestApkUrl = dlUrl
                        bestApkName = name
                        bestApkSize = size
                        bestApkSha = digest
                        if (name.equals("app-release.apk", ignoreCase = true)) break
                    }
                }
            }

            return GithubReleaseInfo(
                tagName = tag,
                versionName = version,
                releaseTitle = title,
                bodyNotes = body,
                htmlUrl = htmlUrl,
                publishedAtIso = publishedAt,
                apkDownloadUrl = bestApkUrl,
                apkFileName = bestApkName,
                apkSizeBytes = bestApkSize,
                apkSha256 = bestApkSha
            )
        }
    }
}
