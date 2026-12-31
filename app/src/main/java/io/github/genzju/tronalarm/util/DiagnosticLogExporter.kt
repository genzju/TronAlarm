package io.github.genzju.tronalarm.util

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.FileProvider
import io.github.genzju.tronalarm.BuildConfig
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.model.AutoSignWaitMode
import io.github.genzju.tronalarm.data.model.ZjuBellSchedule
import io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 内存环形运行事件日志缓冲区（零磁盘常驻写入，仅在用户主动导出日志时写入 cache/exported_logs）
 */
object DiagnosticLogBuffer {
    private const val MAX_ENTRIES = 500
    private val lock = Any()
    private val entries = ArrayDeque<String>()
    private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    fun log(tag: String, message: String) {
        val ts = LocalDateTime.now().format(timeFmt)
        val line = "[$ts][$tag] $message"
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(line)
        }
    }

    fun snapshot(): List<String> = synchronized(lock) { entries.toList() }

    fun clear() = synchronized(lock) { entries.clear() }
}

/**
 * 签到记录与诊断日志导出工具（自动脱敏学号与姓名、匿名化具体课程，绝不导出密码或 Cookie）
 */
object DiagnosticLogExporter {
    const val EXPORT_DIR_NAME = "exported_logs"
    internal const val MAX_RETAINED_EXPORT_LOGS = 3
    private const val EXPORT_LOG_PREFIX = "tronalarm_log_"
    private const val EXPORT_LOG_SUFFIX = ".txt"

    internal fun formatProcessUptime(uptimeMs: Long): String {
        val totalSec = (uptimeMs / 1000L).coerceAtLeast(0L)
        val days = totalSec / 86400L
        val hours = (totalSec % 86400L) / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            days > 0L -> "${days}d ${hours}h ${mins}m"
            hours > 0L -> "${hours}h ${mins}m"
            mins > 0L -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    /**
     * 滚动清理导出日志目录：仅筛选 tronalarm_log_*.txt 文件，按 lastModified 降序、文件名降序保留最新 keepCount 份。
     */
    internal fun pruneOldExportedLogs(dir: File, keepCount: Int = MAX_RETAINED_EXPORT_LOGS): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        val safeKeep = keepCount.coerceAtLeast(1)
        val logFiles = dir.listFiles()
            ?.filter { f ->
                f.isFile &&
                    f.name.startsWith(EXPORT_LOG_PREFIX) &&
                    f.name.endsWith(EXPORT_LOG_SUFFIX)
            }
            ?.sortedWith(
                compareByDescending<File> { it.lastModified() }
                    .thenByDescending { it.name }
            )
            ?: return 0
        if (logFiles.size <= safeKeep) return 0
        var deleted = 0
        for (oldFile in logFiles.drop(safeKeep)) {
            if (runCatching { oldFile.delete() }.getOrDefault(false)) {
                deleted++
            }
        }
        return deleted
    }

    private val fileTimeFmt = DateTimeFormatter.ofPattern("yyMMdd_HHmmss")
    private val exportDisplayTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val entryTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())
    private val zjuStudentIdInTextRegex = Regex("""(?<![=#\d_-])(3\d{2}(?:010|030)\d{4}|[12]\d{7}|[1-9]\d{9})(?!\d)""")
    private val studentIdWithNameRegex = Regex("""(?<![=#\d_-])(3\d{2}(?:010|030)\d{4}|[12]\d{7}|[1-9]\d{9})（[^）\r\n]{1,12}）""")
    private val yyyymmddDateRegex = Regex("""^20\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])$""")

    fun getExportDir(context: Context): File = File(context.cacheDir, EXPORT_DIR_NAME)

    /**
     * 浙大学号格式识别（用于登录输入提示打勾，不阻断非常规账号登录）：
     * - 本科生：3 开头、10 位纯数字、第 4~6 位为 010（国内）或 030（国际）
     * - 研究生：2（硕士）或 1（博士）开头、8 位纯数字
     */
    fun isRecognizedZjuStudentId(raw: String): Boolean {
        val s = raw.trim()
        if (s.isEmpty() || !s.all { it.isDigit() }) return false
        return when (s[0]) {
            '3' -> s.length == 10 && (s.substring(3, 6) == "010" || s.substring(3, 6) == "030")
            '2', '1' -> s.length == 8
            else -> false
        }
    }

    /**
     * 导出日志自适应学号脱敏与身份提取标注：
     * - 3 开头 10 位且第 4~6 位为 010/030 -> 300010****（本科生 | 00级 | 国内/国际）
     * - 2/1 开头 8 位 -> 200*****（硕士研究生 | 00级）/ 100*****（博士研究生 | 00级）
     * - 其余未知格式 -> 保留第 1 位 + 其余全部 * + （未知类型）
     */
    fun maskStudentId(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return "(未配置)"
        val allDigits = s.all { it.isDigit() }
        if (allDigits && s.length == 10 && s[0] == '3') {
            val mid = s.substring(3, 6)
            if (mid == "010" || mid == "030") {
                val grade = s.substring(1, 3)
                val origin = if (mid == "010") "国内" else "国际"
                return "${s.substring(0, 6)}****（本科生 | ${grade}级 | $origin）"
            }
        }
        if (allDigits && s.length == 8 && (s[0] == '2' || s[0] == '1')) {
            val grade = s.substring(1, 3)
            val degree = if (s[0] == '2') "硕士研究生" else "博士研究生"
            return "${s.substring(0, 3)}*****（$degree | ${grade}级）"
        }
        val masked = "${s[0]}${"*".repeat((s.length - 1).coerceAtLeast(0))}"
        return "$masked（未知类型）"
    }

    /**
     * 对自由文本自动脱敏浙大学号（本科 10 位 / 硕博 8 位）与括号内真实姓名
     */
    fun sanitizeFreeTextForLog(raw: String): String {
        if (raw.isBlank()) return raw
        val step1 = studentIdWithNameRegex.replace(raw) { m ->
            val id = m.groupValues[1]
            if (yyyymmddDateRegex.matches(id)) m.value else maskStudentId(id)
        }
        return zjuStudentIdInTextRegex.replace(step1) { m ->
            val id = m.groupValues[1]
            if (yyyymmddDateRegex.matches(id)) m.value else maskStudentId(id)
        }
    }

    /**
     * 课程名称匿名化映射器：
     * - 隐藏真实中文课程名，正常采用服务端真实 courseId（如 #100100）；
     * - 支持规范化名称二次匹配（兼容教务网课名与学在浙大课名间的罗马数字/全半角标点差异）；
     * - 若某门课确实无已知 courseId，则回退为 #Unknown1、#Unknown2...。
     */
    class CourseAnonymizer {
        private val nameToTag = linkedMapOf<String, String>()
        private val normalizedNameToTag = linkedMapOf<String, String>()
        private val idToTag = linkedMapOf<Long, String>()
        private var nextUnknownSeq = 1

        fun register(courseId: Long = 0L, courseName: String = ""): String {
            val cleanName = extractBaseCourseName(courseName)
            val normName = normalizeCourseNameForMatch(cleanName)
            if (courseId > 0L) {
                val tag = "#$courseId"
                idToTag[courseId] = tag
                if (cleanName.isNotEmpty()) {
                    nameToTag[cleanName] = tag
                }
                if (normName.isNotEmpty()) {
                    normalizedNameToTag[normName] = tag
                }
                return tag
            }
            if (cleanName.isNotEmpty()) {
                nameToTag[cleanName]?.let { return it }
                if (normName.isNotEmpty()) {
                    normalizedNameToTag[normName]?.let { matched ->
                        nameToTag[cleanName] = matched
                        return matched
                    }
                }
                val fallbackTag = "#Unknown${nextUnknownSeq++}"
                nameToTag[cleanName] = fallbackTag
                if (normName.isNotEmpty()) {
                    normalizedNameToTag[normName] = fallbackTag
                }
                return fallbackTag
            }
            return "#0"
        }

        fun tagFor(courseId: Long = 0L, courseName: String = ""): String = register(courseId, courseName)

        /**
         * 匿名化带考试标题的复合课程名：
         * - "示例课程B · 随堂测试" -> "#100200 · [考试/测试]"
         */
        fun anonymizeCompositeTitle(rawTitle: String, courseId: Long = 0L): String {
            val trimmed = rawTitle.trim()
            if (trimmed.isEmpty()) return "#0"
            val examSepIdx = trimmed.indexOf(" · ")
            if (examSepIdx > 0) {
                val base = trimmed.substring(0, examSepIdx).trim()
                return "${register(courseId, base)} · [考试/测试]"
            }
            return register(courseId, trimmed)
        }

        fun sanitizeText(raw: String): String {
            if (raw.isBlank()) return raw
            var out = sanitizeFreeTextForLog(raw)
            // 若同行仅出现唯一一组 courseId 与《课程名》，自动建立关联以便替换成真实 #courseId
            val cidMatches = courseIdAttrRegex.findAll(out).toList()
            val titleMatches = courseTitleGuillemetRegex.findAll(out).toList()
            if (cidMatches.size == 1 && titleMatches.size == 1) {
                val cid = cidMatches[0].groupValues[2].toLongOrNull() ?: 0L
                val baseName = extractBaseCourseName(titleMatches[0].groupValues[1])
                if (cid > 0L && baseName.isNotEmpty()) {
                    register(cid, baseName)
                }
            }
            out = courseTitleGuillemetRegex.replace(out) { m ->
                val inner = m.groupValues[1].trim()
                anonymizeCompositeTitle(inner)
            }
            return out
        }

        companion object {
            private val courseTitleGuillemetRegex = Regex("""《([^》\r\n]+)》""")
            private val courseIdAttrRegex = Regex("""(\b(?:courseId|cid)=)(\d+)""")

            fun extractBaseCourseName(raw: String): String {
                var s = raw.trim()
                if (s.isEmpty()) return ""
                val examSepIdx = s.indexOf(" · ")
                if (examSepIdx > 0) s = s.substring(0, examSepIdx).trim()
                return s
            }

            fun normalizeCourseNameForMatch(raw: String): String {
                val base = extractBaseCourseName(raw)
                if (base.isEmpty()) return ""
                val sb = StringBuilder(base.length)
                for (ch in base) {
                    when (ch) {
                        'Ⅰ' -> sb.append('i')
                        'Ⅱ' -> sb.append("ii")
                        'Ⅲ' -> sb.append("iii")
                        'Ⅳ' -> sb.append("iv")
                        'Ⅴ' -> sb.append('v')
                        'Ⅵ' -> sb.append("vi")
                        '（', '(', '）', ')', '【', '[', '】', ']', '《', '》', ' ', '\t', '·', '-', '_', '：', ':', '、', '，', ',' -> Unit
                        in '\uFF01'..'\uFF5E' -> sb.append((ch.code - 0xFEE0).toChar().lowercaseChar())
                        else -> sb.append(ch.lowercaseChar())
                    }
                }
                return sb.toString()
            }
        }
    }

    fun buildLogReport(context: Context, app: ZjuRollcallApp): String {
        val sb = StringBuilder()
        val now = LocalDateTime.now()
        val config = app.prefsStore.configFlow.value
        val runtime = app.orchestrator.runtimeStateFlow.value
        val activeAccountId = app.prefsStore.activeAccountIdFlow.value
        val savedAccounts = app.prefsStore.savedAccountsFlow.value
        val presetOverrides = app.prefsStore.presetOverridesFlow.value
        val schedules = app.prefsStore.courseSchedulesFlow.value
        val scheduleMeta = app.prefsStore.scheduleSyncMetaFlow.value
        val excluded = app.prefsStore.excludedPollingCoursesFlow.value
        val customWindows = app.prefsStore.customPollingWindowsFlow.value
        val academicCalendar = app.prefsStore.academicCalendarFlow.value
        val todayAdj = academicCalendar?.resolveDate(LocalDate.now())
        val activeSlots = ZjuBellSchedule.filterSelectedSlots(schedules, excluded)
        val totalCourseNames = schedules.map { it.courseName }.distinct()
        val selectedCourseCount = totalCourseNames.count { it !in excluded }
        val bindings = app.prefsStore.courseBindingsFlow.value
        val activeTasks = app.orchestrator.activeTasksFlow.value
        val activeExams = app.orchestrator.activeExamsFlow.value
        val waitingStates = app.orchestrator.waitingStatesFlow.value
        val activeAlarm = app.alarmController.activeAlarmFlow.value
        val history = app.prefsStore.historyFlow.value
        val selfCheck = HyperOsPermissionHelper.inspect(context)
        val networkTransport = HyperOsPermissionHelper.describeActiveNetworkTransport(context)
        val cacheStats = runCatching { AppCacheCleaner.inspectCacheStats(context) }.getOrNull()
        val lastNetReport = app.tronClient.lastNetworkConnectivityReport
        val events = DiagnosticLogBuffer.snapshot()

        // 预注册已知课程的 (courseId, courseName)，优先采用服务端真实 #courseId 隐藏真实课程名
        val anonymizer = CourseAnonymizer()
        app.prefsStore.getKnownCourseNames().forEach { (cid, name) -> anonymizer.register(cid, name) }
        bindings.forEach { anonymizer.register(it.courseId, it.courseName) }
        activeTasks.forEach { anonymizer.register(it.courseId, it.courseTitle) }
        activeExams.forEach { anonymizer.register(it.courseId, it.courseTitle) }
        history.forEach { if (it.courseId > 0L) anonymizer.register(it.courseId, it.courseTitle) }
        totalCourseNames.forEach { anonymizer.register(courseName = it) }
        excluded.forEach { anonymizer.register(courseName = it) }

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerModeText = when (am?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "静音"
            AudioManager.RINGER_MODE_VIBRATE -> "震动"
            AudioManager.RINGER_MODE_NORMAL -> "响铃"
            else -> "未知"
        }
        val alarmVolText = runCatching {
            if (am != null) {
                "${am.getStreamVolume(AudioManager.STREAM_ALARM)}/${am.getStreamMaxVolume(AudioManager.STREAM_ALARM)}"
            } else {
                "未知"
            }
        }.getOrDefault("未知")

        val processUptimeMs = (SystemClock.elapsedRealtime() - app.processStartElapsedRealtimeMs).coerceAtLeast(0L)
        val processUptimeText = formatProcessUptime(processUptimeMs)
        val activeSummaryForOverview = savedAccounts.firstOrNull { it.accountId == activeAccountId }
        val accountHealthTag = when {
            activeAccountId.isBlank() -> "未登录"
            activeSummaryForOverview?.needsRelogin == true -> "需重登"
            activeSummaryForOverview?.hasAuthWarning == true -> "告警"
            else -> "正常"
        }
        val netHealthTag = lastNetReport?.let { if (it.coreAvailable) "核心可达" else "核心异常" } ?: "未测"

        sb.appendLine("====================")
        sb.appendLine("TronAlarm_ZJU - 诊断日志")
        sb.appendLine("====================")
        sb.appendLine(
            "健康速览: v${BuildConfig.VERSION_NAME} | 进程存活=$processUptimeText | 守护=${if (runtime.isServiceRunning) "运行中" else "已暂停"} | " +
                "核心权限=${if (selfCheck.coreAllGood) "通过" else "待补"} | 账号=$accountHealthTag(${savedAccounts.size}) | " +
                "网络=$netHealthTag | 缓存=${cacheStats?.let { AppCacheCleaner.formatBytes(it.totalBytes) } ?: "未知"}"
        )
        sb.appendLine("导出时间: ${now.format(exportDisplayTimeFmt)} (${ZoneId.systemDefault().id})")
        sb.appendLine("应用版本: ${BuildConfig.VERSION_NAME} (code=${BuildConfig.VERSION_CODE}) | 进程启动=${entryTimeFmt.format(Instant.ofEpochMilli(app.processStartEpochMillis))} (存活=$processUptimeText)")
        sb.appendLine("设备型号: ${Build.BRAND} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT}, HyperOS=${selfCheck.isXiaomiDevice})")
        sb.appendLine("网络环境: $networkTransport | 省电模式=${pm?.isPowerSaveMode == true} | 铃声模式=$ringerModeText | 闹钟声道音量=$alarmVolText")
        sb.appendLine("无限制省电: ${if (selfCheck.ignoringBatteryOpt) "已允许" else "未允许"} | 发送通知: ${if (selfCheck.notificationsAllowed) "已允许" else "未允许"} | 全屏闹钟意图: ${if (selfCheck.fullScreenIntentAllowed) "已允许" else "未允许"}")
        sb.appendLine("自启动: ${selfCheck.autoStartAllowed?.let { if (it) "已允许" else "未允许" } ?: "未知/不适用"} | 锁屏显示: ${selfCheck.showOnLockScreenAllowed?.let { if (it) "已允许" else "未允许" } ?: "未知/不适用"} | 后台弹出界面: ${selfCheck.backgroundPopupAllowed?.let { if (it) "已允许" else "未允许" } ?: "未知/不适用"}")
        sb.appendLine("精确位置(可选): ${if (selfCheck.fineLocationAllowed) "已允许" else "未允许"} | 相机权限(可选): ${if (selfCheck.cameraAllowed) "已允许" else "未允许"} | 读取剪切板(可选): ${if (selfCheck.clipboardAllowed) "已允许" else "未允许/询问"}")
        sb.appendLine("必需权限全部通过=${selfCheck.coreAllGood} | 从最近任务隐藏=${config.hideFromRecents}")
        cacheStats?.let { cs ->
            sb.appendLine(
                "缓存统计: 总计=${AppCacheCleaner.formatBytes(cs.totalBytes)} " +
                    "(otherCache=${AppCacheCleaner.formatBytes(cs.cacheDirBytes)}, " +
                    "exportedLog=${AppCacheCleaner.formatBytes(cs.exportedLogBytes)}/${cs.exportedLogCount}份, " +
                    "externalCache=${AppCacheCleaner.formatBytes(cs.externalCacheBytes)}, " +
                    "amapCache=${AppCacheCleaner.formatBytes(cs.amapCacheBytes)}, " +
                    "webViewCache=${AppCacheCleaner.formatBytes(cs.webViewCacheBytes)}, " +
                    "chromiumActive=${AppCacheCleaner.isChromiumInitialized()})"
            )
        }
        val lastDailyDate = app.prefsStore.getLastDailyOnlineCheckDate().ifBlank { "(尚未执行)" }
        val nextDailyTime = entryTimeFmt.format(Instant.ofEpochMilli(DailyOnlineCheckScheduler.computeNextDailyCheckTriggerMillis()))
        sb.appendLine("每日06:25在线检测: 上次自动检测日期=$lastDailyDate | 下次计划触发=$nextDailyTime")
        sb.appendLine()

        sb.appendLine("--- 当前配置 ---")
        sb.appendLine("活跃账号: ${maskStudentId(config.studentId.ifBlank { activeAccountId })} | 服务运行状态: ${if (runtime.isServiceRunning) "运行中" else "已暂停"} | 用户开启守护标记: ${app.prefsStore.monitorEnabledByUser}")
        sb.appendLine("轮询模式: ${config.pollingScheduleMode.shortTitle} (${config.pollingScheduleMode.name}) | 轮询间隔: ${config.pollIntervalSeconds}s")
        sb.appendLine("累计轮询: ${runtime.totalPolls} 次 | 最近巡检: ${runtime.lastPollTime} | 自动签成功: ${runtime.autoSuccessCount} 次")
        if (!runtime.scheduleWindowStatus.isNullOrBlank()) {
            sb.appendLine("时段状态: ${anonymizer.sanitizeText(runtime.scheduleWindowStatus.replace('\n', ' '))}")
        }
        if (!runtime.lastError.isNullOrBlank()) {
            sb.appendLine("最近错误: ${anonymizer.sanitizeText(runtime.lastError)}")
        }
        val waitDesc = if (config.waitBeforeAutoSignEnabled) {
            if (config.autoSignWaitMode == AutoSignWaitMode.PERCENTAGE) {
                "开启(${config.autoSignWaitPercent}%)"
            } else {
                "开启(${config.autoSignWaitCount}人)"
            }
        } else {
            "关闭"
        }
        val preloadDesc = if (config.zhiyunAlarmPreloadEnabled) {
            val wifiPart = if (config.zhiyunPreloadWifiOnly) ", 仅Wi-Fi" else ""
            "开启(${io.github.genzju.tronalarm.data.model.AppConfig.formatZhiyunPreloadMinutes(config.zhiyunPreloadRetentionMinutes)}min$wifiPart)"
        } else {
            "关闭"
        }
        sb.appendLine("普通自动签: ${config.autoSignNormal} | 雷达自动签: ${config.autoSignRadar} | 雷达超距扫描: ${config.tryFallbackPresetsOnRadarFail} | 数字闹钟: ${config.alarmOnNumberRollcall} | 扫码闹钟: ${config.alarmOnQrRollcall} | 测试提醒: ${config.monitorExamReminder} | 等待门槛: $waitDesc | 智云预热: $preloadDesc")
        val activeCustom = config.resolveSelectedCustomLocation()
        val activeCustomIdx = if (activeCustom != null) {
            config.savedCustomLocations.indexOfFirst { it.id == activeCustom.id }.takeIf { it >= 0 }?.plus(1)
        } else {
            null
        }
        val customCampusPart = if (config.customCampusName.isNotBlank()) ", 自定义校区=#CustomCampus" else ""
        val activeCustomDesc = activeCustom?.let {
            val tag = activeCustomIdx?.let { i -> "#CustomLoc$i" } ?: "#CustomLoc"
            "${it.campus}·$tag(${it.latitude},${it.longitude})"
        } ?: "无"
        sb.appendLine("所选校区: ${config.selectedCampus}$customCampusPart | 默认预设ID: ${config.defaultPresetId} | 使用自定义坐标: ${config.useCustomDefaultLocation} (已保存=${config.savedCustomLocations.size}个, 当前=$activeCustomDesc)")
        if (presetOverrides.isNotEmpty()) {
            val ovDesc = presetOverrides.values.joinToString("; ") { "${it.presetId}=(${it.latitude},${it.longitude})" }
            sb.appendLine("预设经纬度微调覆盖(${presetOverrides.size}): $ovDesc")
        }
        sb.appendLine("课表同步: ${totalCourseNames.size} 门课程 / ${schedules.size} 个时段 | 已勾选轮询: $selectedCourseCount 门 / ${activeSlots.size} 个时段")
        if (scheduleMeta.isNotBlank()) {
            sb.appendLine("课表元信息: ${scheduleMeta.replace('\n', ' ')}")
        }
        if (academicCalendar != null) {
            val calFetchedAt = if (academicCalendar.fetchedAtMillis > 0L) {
                entryTimeFmt.format(Instant.ofEpochMilli(academicCalendar.fetchedAtMillis))
            } else {
                "未知"
            }
            val todayCalDesc = todayAdj?.guardNoticeText ?: "正常行课"
            sb.appendLine(
                "校历调休: ${academicCalendar.semesterId} (${academicCalendar.sourceLabel}, " +
                    "假期=${academicCalendar.holidays.size}天, 调休=${academicCalendar.exchanges.size}组, 更新=$calFetchedAt) | 今日=$todayCalDesc"
            )
        } else {
            sb.appendLine("校历调休: (尚未同步，按自然星期轮询)")
        }
        val enabledCustomCount = customWindows.count { it.enabled }
        sb.appendLine(
            "自定义课表外时段: ${customWindows.size} 条（启用=$enabledCustomCount, 周期=${customWindows.count { !it.isOneTime }}, 一次性=${customWindows.count { it.isOneTime }}）"
        )
        customWindows.forEachIndexed { idx, cw ->
            val stateTag = when {
                !cw.enabled -> "关闭"
                cw.isExpiredAt(now, academicCalendar) -> "已过期"
                else -> "生效"
            }
            sb.appendLine("  #Custom${idx + 1} [$stateTag] ${cw.scheduleSummaryText()}")
        }
        if (schedules.isNotEmpty()) {
            val byDow = (1..7).mapNotNull { dow ->
                val cnt = activeSlots.count { it.dayOfWeek == dow }
                if (cnt > 0) "周${listOf("一", "二", "三", "四", "五", "六", "日")[dow - 1]}=$cnt" else null
            }
            if (byDow.isNotEmpty()) {
                sb.appendLine("生效上课时段分布: ${byDow.joinToString(", ")}")
            }
        }
        if (excluded.isNotEmpty()) {
            sb.appendLine("已取消轮询课程: ${excluded.joinToString("、") { anonymizer.tagFor(courseName = it) }}")
        }
        sb.appendLine("闹钟设置: 锁屏弹窗=${config.enableFullscreenAlarm}, 振动=${config.enableAlarmVibration}, 闹钟响铃=${config.enableAlarmSound}, 80%高音量=${config.forceMaxAlarmVolume}, 外观模式=${config.themeMode.displayName}, 页面动效=${config.animationMode.displayName}")
        sb.appendLine()

        sb.appendLine("--- 已保存账号状态 ---")
        if (savedAccounts.isEmpty()) {
            sb.appendLine("已保存账号: (无)")
        } else {
            savedAccounts.forEachIndexed { idx, acc ->
                val isActive = acc.accountId == activeAccountId
                val roleStr = if (isActive) "活跃" else "待命"
                val authMode = if (acc.hasSavedPassword) "直连登录" else if (acc.hasSavedCookies) "网页登录" else "无凭证"
                val statusStr = when {
                    acc.needsRelogin -> "红·需重登(失败=${acc.consecutiveAuthFailures},明确=${acc.consecutiveDefinitiveAuthFailures},原因=${acc.reloginReason.ifBlank { "未知" }})"
                    acc.hasAuthWarning -> "黄·异常(失败=${acc.consecutiveAuthFailures},明确=${acc.consecutiveDefinitiveAuthFailures})"
                    else -> "正常"
                }
                val lastUsed = entryTimeFmt.format(Instant.ofEpochMilli(acc.lastUsedMillis))
                sb.appendLine("  #${idx + 1} ${maskStudentId(acc.studentId.ifBlank { acc.accountId })} [$roleStr] | $authMode | 状态=$statusStr | 最近使用=$lastUsed")
            }
        }
        sb.appendLine()

        if (lastNetReport != null) {
            sb.appendLine("--- 最近网络连通性测试 (${lastNetReport.checkedAtText}, ${lastNetReport.networkTransportLabel}) ---")
            sb.appendLine("综合结论: ${lastNetReport.overallSummary} (coreAvailable=${lastNetReport.coreAvailable})")
            lastNetReport.items.forEach { item ->
                sb.appendLine("  [${item.status}] ${item.name} (${item.host}) ${item.latencyMs}ms -> ${item.detail}")
            }
            sb.appendLine()
        }

        sb.appendLine("--- 当前实时任务与闹钟快照 ---")
        sb.appendLine("进行中点名: ${activeTasks.count { it.isOngoing }} / 总返回 ${activeTasks.size} | 进行中考试: ${activeExams.size} | 等待门槛中: ${waitingStates.size} | 激活闹钟: ${activeAlarm?.let { "是(响铃=${it.isRinging},rollcallId=${it.task.rollcallId})" } ?: "无"}")
        activeTasks.forEach { t ->
            val waitNote = waitingStates[t.rollcallId]?.let { w -> " | 等待:${w.signedCount}/${w.totalCount}(需${w.requiredSignedCount})" }.orEmpty()
            val courseTag = anonymizer.tagFor(t.courseId, t.courseTitle)
            sb.appendLine("  [点名] id=${t.rollcallId} 课程=$courseTag type=${t.type.name}(src=${t.source},raw=${t.rawType}) status=${t.status}/${t.statusName} ongoing=${t.isOngoing} signed=${t.isSigned}$waitNote")
        }
        activeExams.forEach { ex ->
            val courseTag = anonymizer.tagFor(ex.courseId, ex.courseTitle)
            sb.appendLine("  [考试] id=${ex.examId} 课程=$courseTag submitted=${ex.isSubmitted} window=${ex.windowText}")
        }
        sb.appendLine()

        sb.appendLine("--- 课程教学楼坐标绑定 (${bindings.size}) ---")
        if (bindings.isEmpty()) {
            sb.appendLine("(无)")
        } else {
            bindings.forEach { b ->
                val tag = if (b.autoLearned) "[雷达自动记忆]" else "[手动绑定]"
                val courseTag = anonymizer.tagFor(b.courseId, b.courseName)
                sb.appendLine("$tag 课程=$courseTag -> ${b.label} (${b.latitude}, ${b.longitude})")
            }
        }
        sb.appendLine()

        sb.appendLine("--- 签到与闹钟历史记录 (${history.size}) ---")
        if (history.isEmpty()) {
            sb.appendLine("(暂无记录)")
        } else {
            history.forEach { h ->
                val ts = entryTimeFmt.format(Instant.ofEpochMilli(h.timestampMillis))
                val resTag = if (h.success) "SUCCESS" else "FAIL/ALARM"
                val srcTag = if (h.autoTriggered) "AUTO" else "MANUAL"
                val anonTitle = anonymizer.anonymizeCompositeTitle(h.courseTitle, h.courseId)
                sb.appendLine("[$ts][$resTag][$srcTag][${h.type.displayName}] rollcallId=${h.rollcallId} 课程=$anonTitle | ${anonymizer.sanitizeText(h.detail)}")
            }
        }
        sb.appendLine()

        sb.appendLine("--- 最近运行事件日志 (${events.size}) ---")
        if (events.isEmpty()) {
            sb.appendLine("(暂无运行事件)")
        } else {
            events.forEach { line -> sb.appendLine(anonymizer.sanitizeText(line)) }
        }
        return sb.toString()
    }

    fun exportToCacheFile(context: Context, app: ZjuRollcallApp): Pair<File, String> {
        val dir = getExportDir(context)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val fileName = "$EXPORT_LOG_PREFIX${LocalDateTime.now().format(fileTimeFmt)}$EXPORT_LOG_SUFFIX"
        val file = File(dir, fileName)
        val report = buildLogReport(context, app)
        file.writeText(report, StandardCharsets.UTF_8)
        pruneOldExportedLogs(dir, keepCount = MAX_RETAINED_EXPORT_LOGS)
        return file to report
    }

    fun getShareUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun writeToUri(context: Context, uri: Uri, content: String): Result<Unit> {
        return runCatching {
            val out = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("无法打开目标文件写入流")
            out.use { stream ->
                stream.write(content.toByteArray(StandardCharsets.UTF_8))
                stream.flush()
            }
        }
    }
}
