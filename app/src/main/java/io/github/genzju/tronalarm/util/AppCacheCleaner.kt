package io.github.genzju.tronalarm.util

import android.content.Context
import java.io.File

/**
 * 应用缓存统计与安全清理工具：
 * 仅清理导出日志（cache/exported_logs）、通用缓存与 WebView 磁盘缓存，
 * 绝不触碰 SharedPreferences、AndroidKeyStore 与 WebView Cookies（登录态、设置、课表、绑定与签到记录均完整保留）。
 */
object AppCacheCleaner {

    data class CacheStats(
        val totalBytes: Long,
        val exportedLogBytes: Long,
        val exportedLogCount: Int,
        val cacheDirBytes: Long = 0L,
        val externalCacheBytes: Long = 0L,
        val webViewCacheBytes: Long = 0L
    )

    data class CleanCacheResult(
        val freedBytes: Long,
        val deletedLogFiles: Int
    )

    private fun webViewCacheDirs(context: Context): List<File> {
        val dataDir = context.applicationInfo.dataDir?.let { File(it) } ?: return emptyList()
        return listOf(
            File(dataDir, "app_webview/Default/Cache"),
            File(dataDir, "app_webview/Default/Code Cache"),
            File(dataDir, "app_webview/Cache")
        )
    }

    fun inspectCacheStats(context: Context): CacheStats {
        val exportDir = DiagnosticLogExporter.getExportDir(context)
        val (logBytes, logCount) = folderSizeAndFileCount(exportDir)
        val cacheDirBytes = folderSizeAndFileCount(context.cacheDir).first
        val externalCacheBytes = context.externalCacheDir?.let { folderSizeAndFileCount(it).first } ?: 0L
        var webViewCacheBytes = 0L
        for (dir in webViewCacheDirs(context)) {
            webViewCacheBytes += folderSizeAndFileCount(dir).first
        }
        val totalBytes = cacheDirBytes + externalCacheBytes + webViewCacheBytes
        return CacheStats(
            totalBytes = totalBytes,
            exportedLogBytes = logBytes,
            exportedLogCount = logCount,
            cacheDirBytes = cacheDirBytes,
            externalCacheBytes = externalCacheBytes,
            webViewCacheBytes = webViewCacheBytes
        )
    }

    fun clearAllCaches(context: Context): CleanCacheResult {
        val before = inspectCacheStats(context)
        val exportDir = DiagnosticLogExporter.getExportDir(context)
        deleteChildren(exportDir)
        deleteChildren(context.cacheDir)
        context.externalCacheDir?.let { deleteChildren(it) }
        for (dir in webViewCacheDirs(context)) {
            deleteChildren(dir)
        }
        DiagnosticLogBuffer.clear()
        val after = inspectCacheStats(context)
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
