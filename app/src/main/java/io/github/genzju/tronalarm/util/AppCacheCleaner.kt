package io.github.genzju.tronalarm.util

import android.content.Context
import android.webkit.WebView
import io.github.genzju.tronalarm.ZjuRollcallApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 应用缓存统计与安全清理工具（纯 Java File 统计 + 进程级 Chromium / 高德活跃态保护）：
 * - 严禁在本类中引用高德 SDK（如 MapsInitializer），避免用户未同意隐私前提前触发高德静态初始化；
 * - 通用 cacheDir 统计与清理显式排除 amap_cache / WebView / org.chromium.android_webview / exported_logs 四个专用目录，杜绝重复计量与误删；
 * - 高德缓存仅统计并清理 amap_cache/{data_v6, data, VMAP2}（保留 res920 免重解压，弹窗活跃期间跳过删除）及旧版 externalFilesDir/amap；
 * - WebView 缓存严格对齐 HTTP Cache / Code Cache（不碰 GPUCache、Service Worker、Cookies、LocalStorage 及 codeCacheDir）：
 *   未初始化 Chromium 时安全直删冷目录；已初始化 Chromium 时改为在主线程调用 WebView.clearCache(true) 并短轮询等待落盘。
 */
object AppCacheCleaner {

    const val AMAP_CACHE_DIR_NAME = "amap_cache"

    private val EXCLUDED_TOP_LEVEL_CACHE_DIRS = setOf(
        AMAP_CACHE_DIR_NAME,
        "WebView",
        "org.chromium.android_webview",
        DiagnosticLogExporter.EXPORT_DIR_NAME
    )

    private val AMAP_CLEANABLE_SUBDIRS = listOf(
        "data_v6",
        "data",
        "VMAP2"
    )

    private const val WEBVIEW_CLEAR_POLL_INTERVAL_MS = 50L
    private const val WEBVIEW_CLEAR_POLL_MAX_MS = 400L

    @Volatile
    private var amapDialogActive: Boolean = false

    @Volatile
    private var chromiumInitialized: Boolean = false

    fun setAmapDialogActive(active: Boolean) {
        amapDialogActive = active
    }

    fun isAmapDialogActive(): Boolean = amapDialogActive

    fun markChromiumInitialized() {
        chromiumInitialized = true
    }

    fun isChromiumInitialized(): Boolean = chromiumInitialized

    internal fun resetRuntimeFlagsForTest() {
        amapDialogActive = false
        chromiumInitialized = false
    }

    data class CacheStats(
        val totalBytes: Long,
        val exportedLogBytes: Long,
        val exportedLogCount: Int,
        val cacheDirBytes: Long = 0L,
        val externalCacheBytes: Long = 0L,
        val amapCacheBytes: Long = 0L,
        val webViewCacheBytes: Long = 0L
    )

    data class CleanCacheResult(
        val freedBytes: Long,
        val deletedLogFiles: Int
    )

    internal fun webViewHttpAndCodeCacheDirs(cacheDir: File?, dataDir: File?): List<File> {
        val dirs = mutableListOf<File>()
        if (cacheDir != null) {
            // 现代 Android WebView HTTP/Code Cache 路径
            dirs.add(File(cacheDir, "WebView/Default/HTTP Cache"))
            dirs.add(File(cacheDir, "WebView/Default/Code Cache"))
            dirs.add(File(cacheDir, "org.chromium.android_webview/Default/HTTP Cache"))
            dirs.add(File(cacheDir, "org.chromium.android_webview/Default/Code Cache"))
        }
        if (dataDir != null) {
            // 旧版 Android WebView Cache 路径
            dirs.add(File(dataDir, "app_webview/Default/Cache"))
            dirs.add(File(dataDir, "app_webview/Default/Code Cache"))
            dirs.add(File(dataDir, "app_webview/Cache"))
        }
        return dirs
    }

    internal fun amapCleanableDirs(cacheDir: File?, externalFilesDir: File?): List<File> {
        val dirs = mutableListOf<File>()
        if (cacheDir != null) {
            val amapRoot = File(cacheDir, AMAP_CACHE_DIR_NAME)
            for (sub in AMAP_CLEANABLE_SUBDIRS) {
                dirs.add(File(amapRoot, sub))
            }
        }
        if (externalFilesDir != null) {
            // 旧版未重定向 sdcardDir 遗留的 externalFilesDir/amap 整体目录（含旧版 res920/data_v6 与 render 缓存）
            dirs.add(File(externalFilesDir, "amap"))
        }
        return dirs
    }

    fun inspectCacheStats(context: Context): CacheStats {
        val appCtx = context.applicationContext
        val dataDir = appCtx.applicationInfo.dataDir?.let { File(it) }
        return inspectCacheStatsForDirs(
            cacheDir = appCtx.cacheDir,
            externalCacheDir = appCtx.externalCacheDir,
            externalFilesDir = appCtx.getExternalFilesDir(null),
            dataDir = dataDir
        )
    }

    internal fun inspectCacheStatsForDirs(
        cacheDir: File?,
        externalCacheDir: File?,
        externalFilesDir: File?,
        dataDir: File?
    ): CacheStats {
        val exportDir = cacheDir?.let { File(it, DiagnosticLogExporter.EXPORT_DIR_NAME) }
        val (logBytes, logCount) = folderSizeAndFileCount(exportDir)
        val otherCacheDirBytes = measureOtherCacheDirBytes(cacheDir)
        val externalCacheBytes = folderSizeAndFileCount(externalCacheDir).first
        var amapCacheBytes = 0L
        for (dir in amapCleanableDirs(cacheDir, externalFilesDir)) {
            amapCacheBytes += folderSizeAndFileCount(dir).first
        }
        val webViewCacheBytes = measureWebViewCacheBytes(cacheDir, dataDir)
        val totalBytes = otherCacheDirBytes + logBytes + externalCacheBytes + amapCacheBytes + webViewCacheBytes
        return CacheStats(
            totalBytes = totalBytes,
            exportedLogBytes = logBytes,
            exportedLogCount = logCount,
            cacheDirBytes = otherCacheDirBytes,
            externalCacheBytes = externalCacheBytes,
            amapCacheBytes = amapCacheBytes,
            webViewCacheBytes = webViewCacheBytes
        )
    }

    internal fun cleanColdCachesForDirs(
        cacheDir: File?,
        externalCacheDir: File?,
        externalFilesDir: File?,
        dataDir: File?,
        skipAmapCleanup: Boolean,
        skipDirectWebViewFileDelete: Boolean
    ): CleanCacheResult {
        val before = inspectCacheStatsForDirs(cacheDir, externalCacheDir, externalFilesDir, dataDir)

        // 1. 清理导出日志目录
        cacheDir?.let { deleteChildren(File(it, DiagnosticLogExporter.EXPORT_DIR_NAME)) }

        // 2. 清理通用 cacheDir（显式排除 4 个专用顶层子目录）
        if (cacheDir != null && cacheDir.exists()) {
            cacheDir.listFiles()?.forEach { child ->
                if (child.name !in EXCLUDED_TOP_LEVEL_CACHE_DIRS) {
                    runCatching { child.deleteRecursively() }
                }
            }
        }

        // 3. 清理外部缓存目录
        deleteChildren(externalCacheDir)

        // 4. 清理高德可回收缓存（保留 res920；地图弹窗存活期间跳过删除）
        if (!skipAmapCleanup) {
            for (dir in amapCleanableDirs(cacheDir, externalFilesDir)) {
                runCatching {
                    if (dir.exists()) dir.deleteRecursively()
                }
            }
        }

        // 5. 仅在本进程尚未初始化 Chromium 时直接删除 WebView HTTP/Code Cache 冷目录
        if (!skipDirectWebViewFileDelete) {
            for (dir in webViewHttpAndCodeCacheDirs(cacheDir, dataDir)) {
                runCatching {
                    if (dir.exists()) dir.deleteRecursively()
                }
            }
        }

        DiagnosticLogBuffer.clear()
        val after = inspectCacheStatsForDirs(cacheDir, externalCacheDir, externalFilesDir, dataDir)
        val freed = (before.totalBytes - after.totalBytes).coerceAtLeast(0L)
        return CleanCacheResult(
            freedBytes = freed,
            deletedLogFiles = before.exportedLogCount
        )
    }

    suspend fun clearAllCaches(context: Context): CleanCacheResult {
        val appCtx = context.applicationContext
        val dataDir = appCtx.applicationInfo.dataDir?.let { File(it) }
        val cacheDir = appCtx.cacheDir
        val externalCacheDir = appCtx.externalCacheDir
        val externalFilesDir = appCtx.getExternalFilesDir(null)

        // Step 1: 先在主线程同步释放任何未认领的离屏智云预热 WebView，消除清理竞态
        withContext(Dispatchers.Main) {
            (appCtx as? ZjuRollcallApp)?.zhiyunPreloadManager?.clearUnclaimedPreload("cache_clean")
        }

        val before = withContext(Dispatchers.IO) {
            inspectCacheStatsForDirs(cacheDir, externalCacheDir, externalFilesDir, dataDir)
        }
        val chromiumActive = isChromiumInitialized()

        // Step 2: 在 IO 线程安全清理通用缓存、导出日志、高德缓存及（若 Chromium 未启动）冷 WebView 缓存
        withContext(Dispatchers.IO) {
            cleanColdCachesForDirs(
                cacheDir = cacheDir,
                externalCacheDir = externalCacheDir,
                externalFilesDir = externalFilesDir,
                dataDir = dataDir,
                skipAmapCleanup = isAmapDialogActive(),
                skipDirectWebViewFileDelete = chromiumActive
            )
        }

        // Step 3: 若本进程已初始化 Chromium 且存在 WebView 磁盘缓存，严禁直接删文件，改在主线程调用 WebView.clearCache(true) 并短轮询等待落盘
        if (chromiumActive && before.webViewCacheBytes > 0L) {
            withContext(Dispatchers.Main) {
                runCatching {
                    markChromiumInitialized()
                    WebView(appCtx).apply {
                        clearCache(true)
                        destroy()
                    }
                }
            }
            withContext(Dispatchers.IO) {
                var elapsedMs = 0L
                val initialWvBytes = before.webViewCacheBytes
                while (elapsedMs < WEBVIEW_CLEAR_POLL_MAX_MS) {
                    delay(WEBVIEW_CLEAR_POLL_INTERVAL_MS)
                    elapsedMs += WEBVIEW_CLEAR_POLL_INTERVAL_MS
                    val currentWvBytes = measureWebViewCacheBytes(cacheDir, dataDir)
                    val droppedSignificantly = currentWvBytes == 0L ||
                        currentWvBytes <= (initialWvBytes / 2L) ||
                        (initialWvBytes - currentWvBytes) >= 64L * 1024L
                    if (droppedSignificantly) {
                        break
                    }
                }
            }
        }

        val after = withContext(Dispatchers.IO) {
            inspectCacheStatsForDirs(cacheDir, externalCacheDir, externalFilesDir, dataDir)
        }
        val freed = (before.totalBytes - after.totalBytes).coerceAtLeast(0L)
        return CleanCacheResult(
            freedBytes = freed,
            deletedLogFiles = before.exportedLogCount
        )
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
            else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    private fun measureOtherCacheDirBytes(cacheDir: File?): Long {
        if (cacheDir == null || !cacheDir.exists()) return 0L
        var bytes = 0L
        val children = cacheDir.listFiles() ?: return 0L
        for (child in children) {
            if (child.name in EXCLUDED_TOP_LEVEL_CACHE_DIRS) continue
            bytes += folderSizeAndFileCount(child).first
        }
        return bytes
    }

    private fun measureWebViewCacheBytes(cacheDir: File?, dataDir: File?): Long {
        var bytes = 0L
        for (dir in webViewHttpAndCodeCacheDirs(cacheDir, dataDir)) {
            bytes += folderSizeAndFileCount(dir).first
        }
        return bytes
    }

    private fun folderSizeAndFileCount(target: File?): Pair<Long, Int> {
        if (target == null || !target.exists()) return 0L to 0
        if (target.isFile) return target.length() to 1
        var bytes = 0L
        var count = 0
        val children = target.listFiles() ?: return 0L to 0
        for (child in children) {
            val (cb, cc) = folderSizeAndFileCount(child)
            bytes += cb
            count += cc
        }
        return bytes to count
    }

    private fun deleteChildren(dir: File?) {
        if (dir == null || !dir.exists()) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            runCatching { child.deleteRecursively() }
        }
    }
}
