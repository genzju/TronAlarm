package io.github.genzju.tronalarm.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import io.github.genzju.tronalarm.R
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.alarm.PhoneAlarmController
import io.github.genzju.tronalarm.data.model.AppConfig
import io.github.genzju.tronalarm.data.model.AutoSignWaitMode
import io.github.genzju.tronalarm.data.model.PollingScheduleMode
import io.github.genzju.tronalarm.data.model.ScheduleWindowStateKind
import io.github.genzju.tronalarm.data.model.ZjuBellSchedule
import io.github.genzju.tronalarm.ui.MainActivity
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * 学在浙大签到常驻后台轮询前台服务：
 * - 适配 Android 8.0 ~ Android 17 (foregroundServiceType="specialUse"，不触发 Android 15+ dataSync 6 小时配额与开机启动限制)
 * - 支持「全时段轮询」与「上课期间及前后各5分钟自动轮询」双模式并列切换
 * - 低功耗重构：待机期降频至最长 5 分钟轮询周期，配合 AlarmManager.setAndAllowWhileIdle 预唤醒与常驻通知幂等去重免除冗余 Binder IPC。
 */
class RollcallMonitorService : Service() {

    data class StandbySleepPlan(
        val coroutineSleepMs: Long,
        val releaseWakeLock: Boolean,
        val scheduleWakeAlarmDelayMs: Long?
    )

    private data class MonitorLoopStateKey(
        val mode: PollingScheduleMode,
        val intervalSec: Int,
        val schedulesHash: Int,
        val excludedCourses: Set<String>,
        val customWindowsHash: Int,
        val calendarHash: Int,
        val activeAccountId: String,
        val monitorExamReminder: Boolean,
        val needsRelogin: Boolean,
        val waitEnabled: Boolean,
        val waitMode: AutoSignWaitMode,
        val waitPercent: Int,
        val waitCount: Int
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pollingJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val wakeLockMutex = Any()
    private val wakeSignalCounter = AtomicLong(0L)
    private val wakeSignalFlow = MutableStateFlow(0L)
    private val networkCallbackRegistered = AtomicBoolean(false)
    private val consecutiveNetworkFailures = AtomicInteger(0)
    private var defaultNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var networkRecoveryDebounceJob: Job? = null

    @Volatile
    private var inActivePollingWindow = false

    @Volatile
    private var sawNetworkLostSinceLastPoll = false

    @Volatile
    private var lastObservedNetworkHandle: Long? = null

    @Volatile
    private var lastNetworkRecoveryWakeMs = 0L

    @Volatile
    private var stoppedByUser = false

    @Volatile
    private var lastNotifiedContent: Pair<String, String>? = null
    private var cachedOpenPi: PendingIntent? = null
    private var cachedStopPi: PendingIntent? = null
    private var cachedWakeCheckPi: PendingIntent? = null

    private val app: ZjuRollcallApp
        get() = application as ZjuRollcallApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        acquireServiceWakeLock()
        registerNetworkRecoveryCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stoppedByUser = true
            app.prefsStore.monitorEnabledByUser = false
            stopMonitorAndSelf()
            return START_NOT_STICKY
        }
        // 防止系统粘性重启 (intent == null) 意外拉起用户已手动关闭的守护服务
        if (intent == null && !app.prefsStore.monitorEnabledByUser) {
            stopSelf()
            return START_NOT_STICKY
        }

        val isWakeCheck = intent?.action == ACTION_WAKE_CHECK
        stoppedByUser = false
        app.prefsStore.monitorEnabledByUser = true
        acquireServiceWakeLock()

        val initialStatus = lastNotifiedContent?.first ?: "正在守护学在浙大课堂签到..."
        val initialSub = lastNotifiedContent?.second ?: "轮询即将启动"
        val initialNotification = buildMonitorNotification(
            statusLine = initialStatus,
            subLine = initialSub
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    PhoneAlarmController.NOTIFICATION_MONITOR_ID,
                    initialNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(PhoneAlarmController.NOTIFICATION_MONITOR_ID, initialNotification)
            }
            lastNotifiedContent = initialStatus to initialSub
        } catch (e: Exception) {
            DiagnosticLogBuffer.log("SERVICE", "启动前台服务受系统限制：${e.message ?: e.javaClass.simpleName}")
            app.orchestrator.setServiceRunningState(false)
            stopSelf()
            return START_NOT_STICKY
        }

        if (isWakeCheck && pollingJob?.isActive == true) {
            wakeSignalFlow.value = wakeSignalCounter.incrementAndGet()
            return START_STICKY
        }

        app.orchestrator.setServiceRunningState(true)
        app.alarmController.cancelMonitorInterruptedNotification()
        DiagnosticLogBuffer.log("SERVICE", "前台签到守护服务已启动")
        startPollingLoopIfNeeded()
        return START_STICKY
    }

    private fun startPollingLoopIfNeeded() {
        if (pollingJob?.isActive == true) return
        pollingJob = serviceScope.launch {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            var lastAutoSyncedAccountId: String? = null
            var lastAutoSyncFailAccountId: String? = null
            var lastAutoSyncFailAtMs = 0L
            var lastWarmedZhiyunSlotKey: String? = null

            while (isActive) {
                try {
                    DailyOnlineCheckScheduler.triggerIfDueAsync(
                        app = app,
                        context = applicationContext,
                        requireAfterScheduledTime = true,
                        source = "SERVICE_0625"
                    )
                    val cfg = app.prefsStore.configFlow.value
                    val mode = cfg.pollingScheduleMode
                    val intervalSec = AppConfig.snapPollIntervalSeconds(cfg.pollIntervalSeconds).coerceIn(5, 120)
                    val activeAccountId = app.prefsStore.activeAccountIdFlow.value
                    var slots = app.prefsStore.courseSchedulesFlow.value
                    val excludedCourses = app.prefsStore.excludedPollingCoursesFlow.value
                    val customWindows = app.prefsStore.customPollingWindowsFlow.value
                    // 按需后台刷新当学期校历（24h 缓存命中直接零开销返回，不阻塞轮询）
                    val existingCalendar = app.prefsStore.academicCalendarFlow.value
                    val todayDate = LocalDateTime.now().toLocalDate()
                    val expectedSemesterId = io.github.genzju.tronalarm.data.model.ZjuAcademicTermInfo
                        .currentForDate(todayDate).semesterId
                    if (existingCalendar == null ||
                        existingCalendar.semesterId != expectedSemesterId ||
                        (System.currentTimeMillis() - existingCalendar.fetchedAtMillis) >= 24L * 60L * 60L * 1000L
                    ) {
                        serviceScope.launch(Dispatchers.IO) {
                            runCatching { app.tronClient.syncAcademicCalendarIfNeeded(force = false) }
                        }
                    }
                    val calendar = app.prefsStore.academicCalendarFlow.value
                    val todayCalendarAdj = calendar?.resolveDate(todayDate)

                    if (!app.prefsStore.hasCredentialsOrCookies()) {
                        inActivePollingWindow = false
                        consecutiveNetworkFailures.set(0)
                        val waitLoginMsg = "尚未登录学在浙大，等待登录后自动恢复巡检"
                        app.orchestrator.setScheduleWindowStatus(waitLoginMsg, ScheduleWindowStateKind.WARNING)
                        notifyMonitorIfChanged(
                            nm = nm,
                            statusLine = waitLoginMsg,
                            subLine = "请在「浙大与定位」页登录账号"
                        )
                        val plan = computeStandbySleepPlan(
                            millisUntilNextWindow = null,
                            ignoringBatteryOpt = isIgnoringBatteryOptSafe()
                        )
                        applyStandbyPowerState(plan)
                        waitForDelayOrSettingChange(
                            sleepMs = plan.coroutineSleepMs,
                            initialState = snapshotLoopState(
                                cfg = cfg,
                                intervalSec = intervalSec,
                                schedulesHash = slots.hashCode(),
                                excludedCourses = excludedCourses,
                                customWindowsHash = customWindows.hashCode(),
                                calendarHash = calendar.hashCode(),
                                activeAccountId = activeAccountId,
                                needsRelogin = false
                            ),
                            checkWaitGateChanges = false
                        )
                        continue
                    }

                    val activeSummary = app.prefsStore.savedAccountsFlow.value
                        .firstOrNull { it.accountId == activeAccountId }
                    if (activeSummary?.needsRelogin == true) {
                        inActivePollingWindow = false
                        consecutiveNetworkFailures.set(0)
                        val reloginMsg = "当前账号凭证已失效（需重登），已暂停自动重登以防触发验证码"
                        app.orchestrator.setScheduleWindowStatus(reloginMsg, ScheduleWindowStateKind.WARNING)
                        notifyMonitorIfChanged(
                            nm = nm,
                            statusLine = reloginMsg,
                            subLine = "请在「浙大与定位」页更新密码或重新登录"
                        )
                        val plan = computeStandbySleepPlan(
                            millisUntilNextWindow = null,
                            ignoringBatteryOpt = isIgnoringBatteryOptSafe()
                        )
                        applyStandbyPowerState(plan)
                        waitForDelayOrSettingChange(
                            sleepMs = plan.coroutineSleepMs,
                            initialState = snapshotLoopState(
                                cfg = cfg,
                                intervalSec = intervalSec,
                                schedulesHash = slots.hashCode(),
                                excludedCourses = excludedCourses,
                                customWindowsHash = customWindows.hashCode(),
                                calendarHash = calendar.hashCode(),
                                activeAccountId = activeAccountId,
                                needsRelogin = true
                            ),
                            checkWaitGateChanges = false
                        )
                        continue
                    }

                    if (mode == PollingScheduleMode.CLASS_TIME_WINDOW) {
                        val nowMs = System.currentTimeMillis()
                        val retryCooldownElapsed = lastAutoSyncFailAccountId != activeAccountId ||
                            (nowMs - lastAutoSyncFailAtMs) >= AUTO_SCHEDULE_RETRY_COOLDOWN_MS
                        if (slots.isEmpty() && lastAutoSyncedAccountId != activeAccountId && retryCooldownElapsed) {
                            acquireServiceWakeLock()
                            val syncRes = app.tronClient.syncCurrentSemesterSchedules(expectedAccountId = activeAccountId)
                            if (syncRes.isSuccess) {
                                lastAutoSyncedAccountId = activeAccountId
                                lastAutoSyncFailAccountId = null
                            } else {
                                lastAutoSyncFailAccountId = activeAccountId
                                lastAutoSyncFailAtMs = System.currentTimeMillis()
                            }
                            if (app.prefsStore.activeAccountIdFlow.value != activeAccountId) {
                                continue
                            }
                            slots = app.prefsStore.courseSchedulesFlow.value
                        }

                        val activeSlots = ZjuBellSchedule.filterSelectedSlots(slots, excludedCourses)
                        val enabledCustomWindows = customWindows.filter { it.enabled }
                        val latestCalendar = app.prefsStore.academicCalendarFlow.value
                        val eval = ZjuBellSchedule.evaluatePollingWindow(
                            slots = activeSlots,
                            now = LocalDateTime.now(),
                            bufferMinutes = ZjuBellSchedule.DEFAULT_BUFFER_MINUTES,
                            customWindows = enabledCustomWindows,
                            calendar = latestCalendar
                        )
                        val calTagPrefix = eval.todayAdjustment?.compactNotificationTag?.let { "$it · " }.orEmpty()

                        if (!eval.isActiveNow) {
                            inActivePollingWindow = false
                            consecutiveNetworkFailures.set(0)
                            val (standbyMsg, standbyKind) = when {
                                slots.isEmpty() && enabledCustomWindows.isEmpty() ->
                                    "尚未读取本学期课表，请前往「签到守护 -> 轮询设置」读取上课时间或添加自定义时段" to ScheduleWindowStateKind.WARNING
                                activeSlots.isEmpty() && enabledCustomWindows.isEmpty() ->
                                    "未勾选任何轮询课程，请前往「签到守护 -> 轮询设置」勾选课程并保存" to ScheduleWindowStateKind.STANDBY
                                else ->
                                    "非上课时段待机中 · 下次自动开启时段\n${eval.nextWindowStartLabel ?: "待定"}" to ScheduleWindowStateKind.STANDBY
                            }
                            if (app.orchestrator.runtimeStateFlow.value.scheduleWindowStatus != standbyMsg) {
                                DiagnosticLogBuffer.log("SCHEDULE", standbyMsg)
                            }
                            app.orchestrator.setScheduleWindowStatus(standbyMsg, standbyKind)
                            notifyMonitorIfChanged(
                                nm = nm,
                                statusLine = "$calTagPrefix$standbyMsg",
                                subLine = "上课期间(±5min)轮询模式 · 课堂时段每 ${intervalSec}s 巡检"
                            )
                            val plan = computeStandbySleepPlan(
                                millisUntilNextWindow = eval.millisUntilNextWindow,
                                ignoringBatteryOpt = isIgnoringBatteryOptSafe()
                            )
                            applyStandbyPowerState(plan)
                            waitForDelayOrSettingChange(
                                sleepMs = plan.coroutineSleepMs,
                                initialState = snapshotLoopState(
                                    cfg = cfg,
                                    intervalSec = intervalSec,
                                    schedulesHash = slots.hashCode(),
                                    excludedCourses = excludedCourses,
                                    customWindowsHash = customWindows.hashCode(),
                                    calendarHash = latestCalendar.hashCode(),
                                    activeAccountId = activeAccountId,
                                    needsRelogin = false
                                ),
                                checkWaitGateChanges = false
                            )
                            continue
                        } else {
                            cancelStandbyWakeAlarm()
                            acquireServiceWakeLock()
                            val activeCustom = eval.activeCustomWindow
                            val activeSlot = eval.activeSlot
                            val activeNote = when {
                                activeCustom != null ->
                                    "自定义时段轮询中：${activeCustom.displayTitle} (${activeCustom.timeRangeText})"
                                activeSlot != null ->
                                    "课堂时段轮询中：《${activeSlot.courseName}》(${activeSlot.pollWindowRangeText})"
                                else ->
                                    "课堂时段轮询中"
                            }
                            if (app.orchestrator.runtimeStateFlow.value.scheduleWindowStatus != activeNote) {
                                DiagnosticLogBuffer.log("SCHEDULE", activeNote)
                            }
                            app.orchestrator.setScheduleWindowStatus(activeNote, ScheduleWindowStateKind.ACTIVE_CLASS)
                            // 零流量课前会话/URL 热身（不创建 WebView，不拉视频流，仅预缓存智云 _token 与直播间链接；仅针对真实课表课程）
                            if (activeCustom == null && activeSlot != null) {
                                val slotKey = "$activeAccountId|${activeSlot.courseName}|${activeSlot.startMinuteOfDay}"
                                if (slotKey != lastWarmedZhiyunSlotKey) {
                                    lastWarmedZhiyunSlotKey = slotKey
                                    val cName = activeSlot.courseName
                                    val cTeacher = activeSlot.teacher
                                    serviceScope.launch(Dispatchers.IO) {
                                        runCatching {
                                            app.tronClient.resolveZhiyunClassroomWebUrl(cName, cTeacher)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        cancelStandbyWakeAlarm()
                        acquireServiceWakeLock()
                        app.orchestrator.setScheduleWindowStatus(null, ScheduleWindowStateKind.NONE)
                    }

                    inActivePollingWindow = true
                    val res = app.orchestrator.pollOnce()
                    if (res.isSuccess) {
                        consecutiveNetworkFailures.set(0)
                        sawNetworkLostSinceLastPoll = false
                    } else if (isLikelyNetworkError(res.exceptionOrNull())) {
                        consecutiveNetworkFailures.incrementAndGet()
                    } else {
                        consecutiveNetworkFailures.set(0)
                    }
                    val rt = app.orchestrator.runtimeStateFlow.value
                    val activeCount = res.getOrNull()?.count { it.isOngoing } ?: 0
                    val alertExamCount = app.orchestrator.activeExamsFlow.value.count { it.needsAlert }
                    val waitingMap = app.orchestrator.waitingStatesFlow.value
                    val firstWaiting = waitingMap.values.firstOrNull()
                    val netFailStreak = consecutiveNetworkFailures.get()
                    val effectiveIntervalSec = computeEffectivePollIntervalSec(
                        configuredIntervalSec = intervalSec,
                        hasActiveWaitingGate = waitingMap.isNotEmpty(),
                        consecutiveNetworkFailures = netFailStreak
                    )
                    val inNetworkBackoff = waitingMap.isEmpty() &&
                        netFailStreak >= NETWORK_BACKOFF_FAILURE_THRESHOLD &&
                        effectiveIntervalSec > intervalSec

                    val notifCalPrefix = todayCalendarAdj?.compactNotificationTag?.let { "$it · " }.orEmpty()
                    val statusLine = when {
                        rt.lastError != null -> "轮询异常：${rt.lastError.take(28)}"
                        firstWaiting != null -> firstWaiting.progressBanner
                        activeCount > 0 && alertExamCount > 0 ->
                            "$activeCount 场签到 & $alertExamCount 场考试待处理 · 已自动签 ${rt.autoSuccessCount} 次"
                        activeCount > 0 -> "检测到 $activeCount 场进行中签到 · 已自动签 ${rt.autoSuccessCount} 次"
                        alertExamCount > 0 -> "检测到 $alertExamCount 场进行中待作答考试/测试"
                        rt.scheduleWindowStatus != null -> "$notifCalPrefix${rt.scheduleWindowStatus} · 最近 ${rt.lastPollTime}"
                        else -> "${notifCalPrefix}守护正常 · 最近检查 ${rt.lastPollTime} · 已自动签 ${rt.autoSuccessCount} 次"
                    }

                    val modeTag = if (mode == PollingScheduleMode.CLASS_TIME_WINDOW) "上课时段(±5m)" else "全时段"
                    notifyMonitorIfChanged(
                        nm = nm,
                        statusLine = statusLine,
                        subLine = when {
                            waitingMap.isNotEmpty() ->
                                "等待达标中 · 每 ${minOf(intervalSec, 5)}s 追踪全班已签进度"
                            inNetworkBackoff ->
                                "网络异常温和退避 · 每 ${effectiveIntervalSec}s 重试（联网后立即补检）"
                            else ->
                                "$modeTag · 每 ${intervalSec}s 自动巡检 courses.zju.edu.cn"
                        }
                    )

                    val baseMs = effectiveIntervalSec * 1000L
                    val jitterRange = (baseMs / 10).coerceAtMost(3000L)
                    val jitterMs = if (jitterRange > 0) Random.nextLong(-jitterRange, jitterRange + 1) else 0L
                    val sleepMs = (baseMs + jitterMs).coerceAtLeast(3500L)
                    val currentNeedsRelogin = app.prefsStore.savedAccountsFlow.value
                        .firstOrNull { it.accountId == activeAccountId }?.needsRelogin == true
                    val latestCalHash = app.prefsStore.academicCalendarFlow.value.hashCode()
                    waitForDelayOrSettingChange(
                        sleepMs = sleepMs,
                        initialState = snapshotLoopState(
                            cfg = cfg,
                            intervalSec = intervalSec,
                            schedulesHash = slots.hashCode(),
                            excludedCourses = excludedCourses,
                            customWindowsHash = customWindows.hashCode(),
                            calendarHash = latestCalHash,
                            activeAccountId = activeAccountId,
                            needsRelogin = currentNeedsRelogin
                        ),
                        checkWaitGateChanges = true
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    acquireServiceWakeLock()
                    DiagnosticLogBuffer.log("SERVICE", "守护循环捕获未预期异常并自动恢复：${e.message ?: e.javaClass.simpleName}")
                    delay(5_000L)
                }
            }
        }
    }

    private fun snapshotLoopState(
        cfg: AppConfig,
        intervalSec: Int,
        schedulesHash: Int,
        excludedCourses: Set<String>,
        customWindowsHash: Int,
        calendarHash: Int,
        activeAccountId: String,
        needsRelogin: Boolean
    ): MonitorLoopStateKey = MonitorLoopStateKey(
        mode = cfg.pollingScheduleMode,
        intervalSec = intervalSec,
        schedulesHash = schedulesHash,
        excludedCourses = excludedCourses,
        customWindowsHash = customWindowsHash,
        calendarHash = calendarHash,
        activeAccountId = activeAccountId,
        monitorExamReminder = cfg.monitorExamReminder,
        needsRelogin = needsRelogin,
        waitEnabled = cfg.waitBeforeAutoSignEnabled,
        waitMode = cfg.autoSignWaitMode,
        waitPercent = cfg.autoSignWaitPercent,
        waitCount = cfg.autoSignWaitCount
    )

    /**
     * 在等待下一轮巡检或低功耗待机期间，同时监听配置、课表、勾选课程、自定义时段、校历、账号状态及预唤醒信号变更，发生任意变动立即毫秒级响应
     */
    private suspend fun waitForDelayOrSettingChange(
        sleepMs: Long,
        initialState: MonitorLoopStateKey,
        checkWaitGateChanges: Boolean
    ) {
        val initialWakeSeq = wakeSignalFlow.value
        val coreStateFlow = combine(
            app.prefsStore.configFlow,
            app.prefsStore.courseSchedulesFlow,
            app.prefsStore.excludedPollingCoursesFlow,
            app.prefsStore.activeAccountIdFlow,
            app.prefsStore.savedAccountsFlow
        ) { cfg, schedules, excluded, activeId, savedAccounts ->
            val reloginFlag = savedAccounts.firstOrNull { it.accountId == activeId }?.needsRelogin == true
            snapshotLoopState(
                cfg = cfg,
                intervalSec = AppConfig.snapPollIntervalSeconds(cfg.pollIntervalSeconds),
                schedulesHash = schedules.hashCode(),
                excludedCourses = excluded,
                customWindowsHash = app.prefsStore.customPollingWindowsFlow.value.hashCode(),
                calendarHash = app.prefsStore.academicCalendarFlow.value.hashCode(),
                activeAccountId = activeId,
                needsRelogin = reloginFlag
            )
        }
        val extraScheduleFlow = combine(
            app.prefsStore.customPollingWindowsFlow,
            app.prefsStore.academicCalendarFlow
        ) { customWindows, calendar ->
            customWindows.hashCode() to calendar.hashCode()
        }
        withTimeoutOrNull(sleepMs) {
            combine(coreStateFlow, extraScheduleFlow, wakeSignalFlow) { snapshot, (cwHash, calHash), wakeSeq ->
                Triple(snapshot.copy(customWindowsHash = cwHash, calendarHash = calHash), wakeSeq, Unit)
            }.first { (snapshot, wakeSeq, _) ->
                wakeSeq != initialWakeSeq ||
                    snapshot.mode != initialState.mode ||
                    snapshot.intervalSec != initialState.intervalSec ||
                    snapshot.schedulesHash != initialState.schedulesHash ||
                    snapshot.excludedCourses != initialState.excludedCourses ||
                    snapshot.customWindowsHash != initialState.customWindowsHash ||
                    snapshot.calendarHash != initialState.calendarHash ||
                    snapshot.activeAccountId != initialState.activeAccountId ||
                    snapshot.monitorExamReminder != initialState.monitorExamReminder ||
                    snapshot.needsRelogin != initialState.needsRelogin ||
                    (checkWaitGateChanges && (
                        snapshot.waitEnabled != initialState.waitEnabled ||
                            snapshot.waitMode != initialState.waitMode ||
                            snapshot.waitPercent != initialState.waitPercent ||
                            snapshot.waitCount != initialState.waitCount
                        ))
            }
        }
    }

    private fun applyStandbyPowerState(plan: StandbySleepPlan) {
        if (plan.scheduleWakeAlarmDelayMs != null) {
            scheduleStandbyWakeAlarm(plan.scheduleWakeAlarmDelayMs)
        } else {
            cancelStandbyWakeAlarm()
        }
        if (plan.releaseWakeLock) {
            releaseServiceWakeLock()
        } else {
            acquireServiceWakeLock()
        }
    }

    private fun isIgnoringBatteryOptSafe(): Boolean {
        return runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(packageName) == true
        }.getOrDefault(false)
    }

    private fun obtainWakeCheckPendingIntent(): PendingIntent {
        cachedWakeCheckPi?.let { return it }
        val wakeIntent = Intent(this, InternalScheduleReceiver::class.java).apply {
            action = InternalScheduleReceiver.ACTION_WAKE_CHECK_MONITOR
        }
        return PendingIntent.getBroadcast(
            this,
            304,
            wakeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ).also { cachedWakeCheckPi = it }
    }

    private fun scheduleStandbyWakeAlarm(delayMs: Long) {
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val triggerAt = SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(10_000L)
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAt,
                obtainWakeCheckPendingIntent()
            )
        }
    }

    private fun cancelStandbyWakeAlarm() {
        runCatching {
            val pi = cachedWakeCheckPi ?: return
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(pi)
        }
    }

    private fun buildMonitorNotification(statusLine: String, subLine: String): Notification {
        val openPi = cachedOpenPi ?: PendingIntent.getActivity(
            this,
            301,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ).also { cachedOpenPi = it }

        val stopPi = cachedStopPi ?: PendingIntent.getService(
            this,
            302,
            Intent(this, RollcallMonitorService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ).also { cachedStopPi = it }

        return NotificationCompat.Builder(this, PhoneAlarmController.CHANNEL_MONITOR_ID)
            .setSmallIcon(R.drawable.ic_notification_alarm)
            .setContentTitle("TronAlarm · 后台守护中")
            .setContentText(statusLine.replace('\n', ' '))
            .setSubText(subLine)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_notification_alarm, "停止守护", stopPi)
            .build()
    }

    private fun notifyMonitorIfChanged(nm: NotificationManager, statusLine: String, subLine: String) {
        val normStatus = statusLine.replace('\n', ' ')
        val key = normStatus to subLine
        if (lastNotifiedContent == key) return
        lastNotifiedContent = key
        runCatching {
            nm.notify(PhoneAlarmController.NOTIFICATION_MONITOR_ID, buildMonitorNotification(normStatus, subLine))
        }
    }

    private fun acquireServiceWakeLock() {
        synchronized(wakeLockMutex) {
            try {
                if (wakeLock?.isHeld == true) return
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                val wl = (wakeLock ?: pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "TronAlarm:MonitorServiceWakeLock"
                ).apply {
                    setReferenceCounted(false)
                }).also { wakeLock = it }
                if (!wl.isHeld) {
                    wl.acquire()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun releaseServiceWakeLock() {
        synchronized(wakeLockMutex) {
            try {
                wakeLock?.let { if (it.isHeld) it.release() }
            } catch (_: Exception) {
            }
        }
    }

    private fun scheduleReviveIfNeeded() {
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val reviveIntent = Intent(this, InternalScheduleReceiver::class.java).apply {
                action = InternalScheduleReceiver.ACTION_REVIVE_MONITOR
            }
            val revivePi = PendingIntent.getBroadcast(
                this,
                303,
                reviveIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 2500L,
                revivePi
            )
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!stoppedByUser && app.prefsStore.monitorEnabledByUser && app.prefsStore.hasCredentialsOrCookies()) {
            scheduleReviveIfNeeded()
        }
        super.onTaskRemoved(rootIntent)
    }

    /**
     * Android 15–17 前台服务超时兜底回调：
     * 若系统因任意策略回调 onTimeout，优雅停止服务避免抛出 RemoteServiceException，
     * 并发送一次性可点击恢复通知，由前台打开应用立即重新激活守护。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        DiagnosticLogBuffer.log("SERVICE", "收到系统前台服务超时回调 (fgsType=$fgsType)，优雅停服并提示用户点击恢复")
        stoppedByUser = true // 防止 onDestroy 重复触发后台重启循环
        cancelStandbyWakeAlarm()
        pollingJob?.cancel()
        pollingJob = null
        lastNotifiedContent = null
        app.orchestrator.setServiceRunningState(false)
        releaseServiceWakeLock()
        if (app.prefsStore.monitorEnabledByUser && app.prefsStore.hasCredentialsOrCookies()) {
            app.alarmController.postMonitorInterruptedNotification(
                title = "后台签到守护已被系统暂停",
                body = "系统触发了前台服务运行时长保护，点击打开 TronAlarm 即可一键恢复守护。"
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * 安全版网络恢复回调：
     * - 仅作「唤醒加速器 + 旧连接清理器」，绝不依赖 NET_CAPABILITY_VALIDATED 拦截轮询（兼容校园网 ZJUWLAN 与国产 ROM）；
     * - 忽略注册时首个基线回调与非上课时段待机，合并 1s 切网抖动并限频 >=5s 防 429。
     */
    private fun registerNetworkRecoveryCallback() {
        if (!networkCallbackRegistered.compareAndSet(false, true)) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            networkCallbackRegistered.set(false)
            return
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val handle = network.networkHandle
                val prevHandle = lastObservedNetworkHandle
                lastObservedNetworkHandle = handle
                // 忽略刚注册时的首次基线回调
                if (prevHandle == null && !sawNetworkLostSinceLastPoll) return
                val switchedOrRecovered = sawNetworkLostSinceLastPoll ||
                    prevHandle != handle ||
                    consecutiveNetworkFailures.get() > 0
                if (!inActivePollingWindow || !switchedOrRecovered) return
                sawNetworkLostSinceLastPoll = false
                consecutiveNetworkFailures.set(0)
                scheduleDebouncedNetworkRecoveryWake()
            }

            override fun onLost(network: Network) {
                if (lastObservedNetworkHandle == network.networkHandle) {
                    sawNetworkLostSinceLastPoll = true
                }
            }
        }
        defaultNetworkCallback = callback
        runCatching {
            cm.registerDefaultNetworkCallback(callback)
        }.onFailure {
            defaultNetworkCallback = null
            networkCallbackRegistered.set(false)
        }
    }

    private fun scheduleDebouncedNetworkRecoveryWake() {
        networkRecoveryDebounceJob?.cancel()
        networkRecoveryDebounceJob = serviceScope.launch {
            delay(NETWORK_RECOVERY_DEBOUNCE_MS)
            if (!inActivePollingWindow || stoppedByUser) return@launch
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastNetworkRecoveryWakeMs < NETWORK_RECOVERY_MIN_COOLDOWN_MS) return@launch
            lastNetworkRecoveryWakeMs = nowMs
            app.tronClient.evictIdleConnections()
            DiagnosticLogBuffer.log("NET", "检测到网络切换或恢复，已清理旧连接并触发即时补偿巡检")
            wakeSignalFlow.value = wakeSignalCounter.incrementAndGet()
        }
    }

    private fun unregisterNetworkRecoveryCallback() {
        networkRecoveryDebounceJob?.cancel()
        networkRecoveryDebounceJob = null
        inActivePollingWindow = false
        if (!networkCallbackRegistered.compareAndSet(true, false)) return
        val callback = defaultNetworkCallback
        defaultNetworkCallback = null
        if (callback != null) {
            runCatching {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(callback)
            }
        }
    }

    private fun stopMonitorAndSelf() {
        stoppedByUser = true
        DiagnosticLogBuffer.log("SERVICE", "前台签到守护服务已停止")
        unregisterNetworkRecoveryCallback()
        cancelStandbyWakeAlarm()
        pollingJob?.cancel()
        pollingJob = null
        lastNotifiedContent = null
        app.orchestrator.setServiceRunningState(false)
        releaseServiceWakeLock()
        wakeLock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        unregisterNetworkRecoveryCallback()
        cancelStandbyWakeAlarm()
        pollingJob?.cancel()
        lastNotifiedContent = null
        app.orchestrator.setServiceRunningState(false)
        if (!stoppedByUser && app.prefsStore.monitorEnabledByUser && app.prefsStore.hasCredentialsOrCookies()) {
            scheduleReviveIfNeeded()
        }
        releaseServiceWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "io.github.genzju.tronalarm.ACTION_START_MONITOR"
        const val ACTION_STOP = "io.github.genzju.tronalarm.ACTION_STOP_MONITOR"
        const val ACTION_WAKE_CHECK = "io.github.genzju.tronalarm.ACTION_WAKE_CHECK"
        private const val AUTO_SCHEDULE_RETRY_COOLDOWN_MS = 5 * 60 * 1000L

        internal const val PRE_WINDOW_WARMUP_MS = 15_000L
        internal const val DEEP_STANDBY_MIN_GAP_MS = 45_000L
        internal const val MAX_STANDBY_HOP_MS = 5 * 60 * 1000L
        internal const val NO_WINDOW_IDLE_SLEEP_MS = 5 * 60 * 1000L
        internal const val NETWORK_RECOVERY_DEBOUNCE_MS = 1_000L
        internal const val NETWORK_RECOVERY_MIN_COOLDOWN_MS = 5_000L
        internal const val NETWORK_BACKOFF_FAILURE_THRESHOLD = 2
        internal const val MIN_NETWORK_BACKOFF_SECONDS = 30
        internal const val MAX_NETWORK_BACKOFF_SECONDS = 45

        /**
         * 计算实际巡检间隔（安全版退避）：
         * - 存在等待同学达标任务时完全免疫退避，坚持 <=5s 高频追踪；
         * - 仅在连续纯网络异常 >=2 次时温和退避至 [30s, 45s] 区间（若用户配置间隔本身 >=45s 则保持原值，绝不反向提速）。
         */
        fun computeEffectivePollIntervalSec(
            configuredIntervalSec: Int,
            hasActiveWaitingGate: Boolean,
            consecutiveNetworkFailures: Int
        ): Int {
            val safeBase = configuredIntervalSec.coerceIn(5, 120)
            if (hasActiveWaitingGate) return minOf(safeBase, 5)
            if (consecutiveNetworkFailures < NETWORK_BACKOFF_FAILURE_THRESHOLD) return safeBase
            if (safeBase >= MAX_NETWORK_BACKOFF_SECONDS) return safeBase
            return (safeBase * 2).coerceIn(MIN_NETWORK_BACKOFF_SECONDS, MAX_NETWORK_BACKOFF_SECONDS)
        }

        fun isLikelyNetworkError(err: Throwable?): Boolean {
            if (err == null) return false
            if (err is IOException) return true
            val msg = err.message?.lowercase().orEmpty()
            return msg.contains("timeout") ||
                msg.contains("timed out") ||
                msg.contains("unable to resolve host") ||
                msg.contains("failed to connect") ||
                msg.contains("connection reset") ||
                msg.contains("network is unreachable") ||
                msg.contains("software caused connection abort") ||
                msg.contains("网络")
        }

        /**
         * 计算非上课时段/未登录待机期间的可靠低功耗休眠策略：
         * - 始终保持 PARTIAL_WAKE_LOCK（不因释放锁而冒系统 Millet 冻结或非精确闹钟漂移漏签的风险），保证万无一失准时唤醒；
         * - 将待机期无意义协程唤醒间隔从 20s 降至最长 5 分钟（唤醒频次降低 15 倍），配合常驻通知去重实现零冗余 Binder IPC；
         * - 距下次上课时段 <= 45s 时自动切入精确倒计时；更远时段额外注册 AlarmManager.setAndAllowWhileIdle 作为双重兜底备份。
         */
        fun computeStandbySleepPlan(
            millisUntilNextWindow: Long?,
            @Suppress("UNUSED_PARAMETER") ignoringBatteryOpt: Boolean
        ): StandbySleepPlan {
            if (millisUntilNextWindow == null) {
                return StandbySleepPlan(
                    coroutineSleepMs = NO_WINDOW_IDLE_SLEEP_MS,
                    releaseWakeLock = false,
                    scheduleWakeAlarmDelayMs = null
                )
            }
            if (millisUntilNextWindow <= DEEP_STANDBY_MIN_GAP_MS) {
                return StandbySleepPlan(
                    coroutineSleepMs = millisUntilNextWindow.coerceIn(1_000L, PRE_WINDOW_WARMUP_MS),
                    releaseWakeLock = false,
                    scheduleWakeAlarmDelayMs = null
                )
            }
            val standbyHopMs = (millisUntilNextWindow - PRE_WINDOW_WARMUP_MS)
                .coerceIn(PRE_WINDOW_WARMUP_MS, MAX_STANDBY_HOP_MS)
            return StandbySleepPlan(
                coroutineSleepMs = standbyHopMs,
                releaseWakeLock = false,
                scheduleWakeAlarmDelayMs = standbyHopMs
            )
        }

        fun start(context: Context): Boolean {
            return runCatching {
                val intent = Intent(context, RollcallMonitorService::class.java).apply {
                    action = ACTION_START
                }
                context.startForegroundService(intent)
                true
            }.onFailure { err ->
                DiagnosticLogBuffer.log(
                    "SERVICE",
                    "拉起前台守护服务失败：${err.message ?: err.javaClass.simpleName}"
                )
            }.getOrDefault(false)
        }

        fun triggerWakeCheck(context: Context): Boolean {
            return runCatching {
                val intent = Intent(context, RollcallMonitorService::class.java).apply {
                    action = ACTION_WAKE_CHECK
                }
                context.startForegroundService(intent)
                true
            }.onFailure { err ->
                DiagnosticLogBuffer.log(
                    "SERVICE",
                    "定时唤醒前台守护服务失败：${err.message ?: err.javaClass.simpleName}"
                )
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            (context.applicationContext as? ZjuRollcallApp)?.let { app ->
                app.prefsStore.monitorEnabledByUser = false
                app.orchestrator.setServiceRunningState(false)
            }
            runCatching {
                val intent = Intent(context, RollcallMonitorService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            }.onFailure {
                runCatching {
                    context.stopService(Intent(context, RollcallMonitorService::class.java))
                }
            }
        }
    }
}
