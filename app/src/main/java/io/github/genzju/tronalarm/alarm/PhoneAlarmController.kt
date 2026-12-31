package io.github.genzju.tronalarm.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import io.github.genzju.tronalarm.R
import io.github.genzju.tronalarm.data.model.AppConfig
import io.github.genzju.tronalarm.data.model.ExamTask
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.model.RollcallType
import io.github.genzju.tronalarm.ui.AlarmActivity
import io.github.genzju.tronalarm.ui.MainActivity
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * 安卓内置「手机闹钟」强提醒引擎：
 * 支持独立开关「锁屏全屏弹窗」「调用振动功能」「调用闹钟功能（可选 80% 强制高音量）」与 0~30s 线性延后一键演练测试。
 */
class PhoneAlarmController(private val appContext: Context) {

    data class ActiveAlarmState(
        val task: RollcallTask,
        val reason: String,
        val triggeredAtMillis: Long = System.currentTimeMillis(),
        val isRinging: Boolean = true
    ) {
        val queueKey: String
            get() = "${task.type.name}:${task.rollcallId}"
    }

    /**
     * 纯函数多闹钟队列归约器（支持并发多场签到切换、单场签到完成自动移除、全部静音/超时停响）
     */
    object AlarmQueueReducer {
        fun upsert(
            current: List<ActiveAlarmState>,
            incoming: ActiveAlarmState
        ): Pair<List<ActiveAlarmState>, ActiveAlarmState> {
            val filtered = current.filterNot { it.queueKey == incoming.queueKey }
            val updated = filtered + incoming
            return updated to incoming
        }

        fun removeByTask(
            current: List<ActiveAlarmState>,
            currentSelectedKey: String?,
            rollcallId: Long,
            type: RollcallType? = null
        ): Pair<List<ActiveAlarmState>, ActiveAlarmState?> {
            val updated = current.filterNot { item ->
                item.task.rollcallId == rollcallId && (type == null || item.task.type == type)
            }
            if (updated.isEmpty()) return emptyList<ActiveAlarmState>() to null
            val keptSelected = currentSelectedKey?.let { key ->
                updated.firstOrNull { it.queueKey == key }
            }
            return updated to (keptSelected ?: updated.last())
        }

        fun select(
            current: List<ActiveAlarmState>,
            rollcallId: Long,
            type: RollcallType? = null
        ): ActiveAlarmState? = current.firstOrNull { item ->
            item.task.rollcallId == rollcallId && (type == null || item.task.type == type)
        }

        fun markAllMuted(
            current: List<ActiveAlarmState>,
            selectedKey: String?
        ): Pair<List<ActiveAlarmState>, ActiveAlarmState?> {
            val muted = current.map { it.copy(isRinging = false) }
            val sel = selectedKey?.let { key -> muted.firstOrNull { it.queueKey == key } }
                ?: muted.lastOrNull()
            return muted to sel
        }
    }

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var mediaPlayer: MediaPlayer? = null
    private var fallbackToneGenerator: ToneGenerator? = null
    private var fallbackToneJob: Job? = null
    private var autoSilenceJob: Job? = null
    private var alarmAudioFocusRequest: AudioFocusRequest? = null
    private var previousAlarmVolume: Int? = null
    private var alarmWakeLock: PowerManager.WakeLock? = null
    private var drillWakeLock: PowerManager.WakeLock? = null
    private val drillScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var drillJob: Job? = null

    private val _pendingAlarmsFlow = MutableStateFlow<List<ActiveAlarmState>>(emptyList())
    val pendingAlarmsFlow: StateFlow<List<ActiveAlarmState>> = _pendingAlarmsFlow.asStateFlow()

    private val _activeAlarmFlow = MutableStateFlow<ActiveAlarmState?>(null)
    val activeAlarmFlow: StateFlow<ActiveAlarmState?> = _activeAlarmFlow.asStateFlow()

    private val _testAlarmCountdownFlow = MutableStateFlow<Int?>(null)
    val testAlarmCountdownFlow: StateFlow<Int?> = _testAlarmCountdownFlow.asStateFlow()

    private val resultNotificationSeq = AtomicInteger(3000)

    init {
        ensureNotificationChannels()
    }

    fun ensureNotificationChannels() {
        val monitorChannel = NotificationChannel(
            CHANNEL_MONITOR_ID,
            "学在浙大后台监控守护",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持学在浙大签到轮询在后台稳定运行"
            setShowBadge(false)
        }

        val alarmChannel = NotificationChannel(
            CHANNEL_ALARM_ID,
            "学在浙大紧急签到闹钟",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "检测到数字签到、二维码签到或定位异常时触发全屏紧急闹钟"
            enableVibration(true)
            vibrationPattern = SOS_VIBRATION_PATTERN
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
            setSound(null, null) // 音频由独立 MediaPlayer(USAGE_ALARM) 精确控制循环与一键静音
        }

        val resultChannel = NotificationChannel(
            CHANNEL_RESULT_ID,
            "自动签到结果通知",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "雷达与普通点名自动签到完成后的状态回执"
        }

        val authAlertChannel = NotificationChannel(
            CHANNEL_AUTH_ALERT_ID,
            "账号凭证失效提醒",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "账号密码变更或会话失效时的常驻静默提醒，重新登录后自动消失"
            enableVibration(false)
            setSound(null, null)
            setShowBadge(true)
        }

        notificationManager.createNotificationChannels(
            listOf(monitorChannel, alarmChannel, resultChannel, authAlertChannel)
        )
    }

    /**
     * 触发紧急手机闹钟提醒（严格遵循锁屏全屏弹窗 / 振动 / 闹钟响铃三项独立开关）
     */
    @Synchronized
    fun triggerEmergencyAlarm(
        task: RollcallTask,
        reason: String,
        config: AppConfig
    ) {
        val shouldPopup = config.enableFullscreenAlarm
        val shouldVibrate = config.enableAlarmVibration
        val shouldRing = config.enableAlarmSound
        val anyAlert = shouldPopup || shouldVibrate || shouldRing

        if (!anyAlert) {
            postStandardResultNotification(
                title = "待手动签到：${task.courseTitle}",
                body = "${task.type.displayName} · $reason"
            )
            return
        }

        stopAudioAndVibrationInternal()
        cancelAutoSilenceTimer()
        acquireTemporaryWakeLock()
        val incoming = ActiveAlarmState(
            task = task,
            reason = reason,
            isRinging = shouldRing || shouldVibrate
        )
        val (nextList, nextActive) = AlarmQueueReducer.upsert(_pendingAlarmsFlow.value, incoming)
        _pendingAlarmsFlow.value = nextList
        _activeAlarmFlow.value = nextActive

        if (shouldRing) {
            startLoopingAlarmSound(
                forceHighVolume = config.forceMaxAlarmVolume,
                customRingtoneUri = config.customAlarmRingtoneUri
            )
        }
        if (shouldVibrate) {
            startSosVibration()
        }
        if (shouldRing || shouldVibrate) {
            scheduleAutoSilenceTimer()
        }
        val extraCount = (nextList.size - 1).coerceAtLeast(0)
        val effectiveReason = if (extraCount > 0) {
            "$reason（当前共有 ${nextList.size} 场待处理提醒，可进入弹窗切换）"
        } else {
            reason
        }
        if (shouldPopup) {
            postFullScreenAlarmNotification(task, effectiveReason, withFullScreenIntent = true)
            tryLaunchAlarmActivityDirectly()
        } else {
            postFullScreenAlarmNotification(task, effectiveReason, withFullScreenIntent = false)
        }
    }

    @Synchronized
    fun selectPendingAlarm(rollcallId: Long, type: RollcallType? = null) {
        val target = AlarmQueueReducer.select(_pendingAlarmsFlow.value, rollcallId, type) ?: return
        _activeAlarmFlow.value = target
    }

    /**
     * 仅关闭指定场次提醒（若仍有其他并发提醒待处理，自动切换至下一场而不直接关闭弹窗）。
     * 当 muteRemaining = true（用户主动在屏幕点击「关闭本场」）时，顺带静音剩余并发队列，仅保留页面继续处理，不再持续响铃。
     */
    @Synchronized
    fun dismissAlarmForTask(
        rollcallId: Long,
        type: RollcallType? = null,
        reasonLog: String? = null,
        muteRemaining: Boolean = false
    ) {
        val prevList = _pendingAlarmsFlow.value
        val (removedList, removedSelected) = AlarmQueueReducer.removeByTask(
            current = prevList,
            currentSelectedKey = _activeAlarmFlow.value?.queueKey,
            rollcallId = rollcallId,
            type = type
        )
        if (removedList.size == prevList.size) return
        if (!reasonLog.isNullOrBlank()) {
            DiagnosticLogBuffer.log("ALARM", reasonLog)
        }
        val (nextList, nextSelected) = if (muteRemaining && removedList.isNotEmpty()) {
            AlarmQueueReducer.markAllMuted(removedList, removedSelected?.queueKey)
        } else {
            removedList to removedSelected
        }
        _pendingAlarmsFlow.value = nextList
        _activeAlarmFlow.value = nextSelected
        if (nextList.isEmpty()) {
            stopAudioAndVibrationInternal()
            cancelAutoSilenceTimer()
            runCatching { notificationManager.cancel(NOTIFICATION_ALARM_ID) }
            releaseWakeLock()
        } else if (muteRemaining || nextList.none { it.isRinging }) {
            stopAudioAndVibrationInternal()
            cancelAutoSilenceTimer()
            runCatching { notificationManager.cancel(NOTIFICATION_ALARM_ID) }
        }
    }

    /**
     * 轮询检测到某场正在响铃/待处理的签到或考试已经结束/已签时，立即自动停止该场响铃并移出队列。
     * 返回当前队列中是否仍存在待处理的数字/扫码点名。
     */
    @Synchronized
    fun reconcileEndedTasks(
        activeTasks: List<RollcallTask>,
        activeExams: List<ExamTask>? = null
    ): Boolean {
        val current = _pendingAlarmsFlow.value
        if (current.isEmpty()) return false
        val activeTaskById = activeTasks.associateBy { it.rollcallId }
        val activeExamById = activeExams?.associateBy { it.examId }
        val endedItems = current.filter { item ->
            val id = item.task.rollcallId
            if (id <= 0L) return@filter false // 演练任务不随远端轮询自动关闭
            if (item.task.type == RollcallType.EXAM) {
                if (activeExamById == null) false
                else {
                    val latestExam = activeExamById[id]
                    latestExam == null || !latestExam.needsAlert
                }
            } else {
                val latestTask = activeTaskById[id]
                latestTask == null || !latestTask.isOngoing || latestTask.isSigned
            }
        }
        for (ended in endedItems) {
            dismissAlarmForTask(
                rollcallId = ended.task.rollcallId,
                type = ended.task.type,
                reasonLog = "检测到《${ended.task.courseTitle}》(${ended.task.type.displayName})已结束或已签，自动停止响铃"
            )
        }
        return _pendingAlarmsFlow.value.any {
            it.task.rollcallId > 0L && (it.task.type == RollcallType.NUMBER || it.task.type == RollcallType.QR)
        }
    }

    private fun scheduleAutoSilenceTimer() {
        cancelAutoSilenceTimer()
        autoSilenceJob = drillScope.launch {
            delay(MAX_RINGING_DURATION_MS)
            onAutoSilenceTimeout()
        }
    }

    private fun cancelAutoSilenceTimer() {
        autoSilenceJob?.cancel()
        autoSilenceJob = null
    }

    @Synchronized
    private fun onAutoSilenceTimeout() {
        val current = _pendingAlarmsFlow.value
        if (current.none { it.isRinging }) return
        stopAudioAndVibrationInternal()
        cancelAutoSilenceTimer()
        val (mutedList, mutedSelected) = AlarmQueueReducer.markAllMuted(current, _activeAlarmFlow.value?.queueKey)
        _pendingAlarmsFlow.value = mutedList
        _activeAlarmFlow.value = mutedSelected
        runCatching { notificationManager.cancel(NOTIFICATION_ALARM_ID) }
        releaseWakeLock()
        val courseSummary = mutedList.joinToString("、") { it.task.courseTitle }.ifBlank { "课堂提醒" }
        val logCourseSummary = mutedList.joinToString("、") { "《${it.task.courseTitle}》" }.ifBlank { "课堂提醒" }
        DiagnosticLogBuffer.log("ALARM", "连续响铃超过 5 分钟无人操作，已自动停止响铃并恢复音量（$logCourseSummary）")
        postStandardResultNotification(
            title = "闹钟已自动停止响铃（满 5 分钟）",
            body = "未处理提醒：$courseSummary，请打开 TronAlarm 查看详情"
        )
    }

    /**
     * 设置页一键演练测试（支持立即触发或自定义秒数后延时触发，锁屏状态下仍准时唤醒）
     */
    fun scheduleTestAlarm(delaySeconds: Int, configProvider: () -> AppConfig) {
        cancelScheduledTestAlarm()
        val safeSec = delaySeconds.coerceIn(0, 300)
        if (safeSec <= 0) {
            triggerTestAlarm(configProvider())
            return
        }
        acquireDrillWakeLock((safeSec + 15) * 1000L)
        _testAlarmCountdownFlow.value = safeSec
        drillJob = drillScope.launch {
            try {
                for (rem in safeSec downTo 1) {
                    _testAlarmCountdownFlow.value = rem
                    delay(1000L)
                }
                _testAlarmCountdownFlow.value = null
                triggerTestAlarm(configProvider())
            } finally {
                _testAlarmCountdownFlow.value = null
                releaseDrillWakeLock()
            }
        }
    }

    fun cancelScheduledTestAlarm() {
        drillJob?.cancel()
        drillJob = null
        _testAlarmCountdownFlow.value = null
        releaseDrillWakeLock()
    }

    fun triggerTestAlarm(config: AppConfig) {
        val mockTask = RollcallTask(
            rollcallId = -1L,
            courseId = 0L,
            courseTitle = "【演练】求是创新导论",
            title = "4 位数字口令签到演练",
            teacherName = "竺可桢",
            status = "absent",
            rollcallStatus = "in_progress",
            isRadar = false,
            isNumber = true,
            isExpired = false,
            source = "number",
            rollcallTime = "刚刚"
        )
        val activeSummary = config.collapsedAlarmSettingsSummary()
        triggerEmergencyAlarm(
            task = mockTask,
            reason = "演练提醒（当前配置：$activeSummary），可体验真实 4 位数字输入面板或点击关闭停止",
            config = config
        )
    }

    /**
     * 仅静音（保留弹窗供用户继续输入数字码或选图扫码）
     */
    @Synchronized
    fun muteRingingKeepTask() {
        stopAudioAndVibrationInternal()
        cancelAutoSilenceTimer()
        val (mutedList, mutedSelected) = AlarmQueueReducer.markAllMuted(
            _pendingAlarmsFlow.value,
            _activeAlarmFlow.value?.queueKey
        )
        _pendingAlarmsFlow.value = mutedList
        _activeAlarmFlow.value = mutedSelected
        runCatching { notificationManager.cancel(NOTIFICATION_ALARM_ID) }
    }

    /**
     * 完全关闭闹钟并清理紧急弹窗状态
     */
    @Synchronized
    fun dismissAlarm() {
        stopAudioAndVibrationInternal()
        cancelAutoSilenceTimer()
        _pendingAlarmsFlow.value = emptyList()
        _activeAlarmFlow.value = null
        runCatching { notificationManager.cancel(NOTIFICATION_ALARM_ID) }
        releaseWakeLock()
    }

    /**
     * 发送普通自动签到成功通知（不打扰课堂，仅状态栏留痕）
     */
    fun postStandardResultNotification(title: String, body: String) {
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            appContext,
            201,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_RESULT_ID)
            .setSmallIcon(R.drawable.ic_notification_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching {
            notificationManager.notify(resultNotificationSeq.getAndIncrement(), notification)
        }
    }

    /**
     * 发送账号凭证失效常驻静默通知（单账号与多账号通用，每账号仅发 1 条，重登或移除账号后自动取消）
     */
    fun postOngoingAuthExpiredNotification(
        accountId: String,
        accountLabel: String,
        reason: String
    ) {
        val cleanReason = reason.trim().ifBlank { "密码已变更或登录会话已过期" }
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            appContext,
            authAlertNotificationId(accountId),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_AUTH_ALERT_ID)
            .setSmallIcon(R.drawable.ic_notification_alarm)
            .setContentTitle("账号凭证已失效，需重新登录")
            .setContentText("$accountLabel：$cleanReason")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("账号：$accountLabel\n原因：$cleanReason\n已暂停后台自动重登以避免触发图形验证码，请点击打开应用更新密码或重新网页登录。")
            )
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
        runCatching {
            notificationManager.notify(authAlertNotificationId(accountId), notification)
        }
    }

    /**
     * 取消指定账号的凭证失效常驻通知
     */
    fun cancelAuthExpiredNotification(accountId: String) {
        if (accountId.isBlank()) return
        runCatching {
            notificationManager.cancel(authAlertNotificationId(accountId))
        }
    }

    /**
     * Android 15–17 前台守护服务超时或受后台启动限制时发送一次性可点击恢复通知（点开应用自动恢复守护）
     */
    fun postMonitorInterruptedNotification(title: String, body: String) {
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            appContext,
            202,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_RESULT_ID)
            .setSmallIcon(R.drawable.ic_notification_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching {
            notificationManager.notify(NOTIFICATION_MONITOR_ALERT_ID, notification)
        }
    }

    fun cancelMonitorInterruptedNotification() {
        runCatching {
            notificationManager.cancel(NOTIFICATION_MONITOR_ALERT_ID)
        }
    }

    private fun authAlertNotificationId(accountId: String): Int =
        NOTIFICATION_AUTH_BASE_ID + (accountId.hashCode() and 0x7FFF)

    private fun startLoopingAlarmSound(
        forceHighVolume: Boolean,
        customRingtoneUri: String = ""
    ) {
        val alarmAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // 1. 抢占瞬态独占闹钟音频焦点，确保正在播放的音乐/视频/网课立即暂停，闹钟铃声清晰穿透
        runCatching {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(alarmAttrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .build()
            audioManager.requestAudioFocus(req)
            alarmAudioFocusRequest = req
        }

        // 2. 独立隔离音量拉升异常（防止勿扰模式 DND 下 setStreamVolume 抛出 SecurityException 导致后续铃声被跳过！）
        if (forceHighVolume) {
            runCatching {
                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                val targetVol = (maxVol * 0.80).toInt().coerceAtLeast(1)
                if (curVol < targetVol) {
                    previousAlarmVolume = curVol
                    audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetVol, 0)
                }
            }.onFailure { err ->
                DiagnosticLogBuffer.log("ALARM", "强制拉升闹钟音量受系统限制（已继续播铃）：${err.message ?: err.javaClass.simpleName}")
            }
        }

        // 3. 多级铃声 URI 级联回退（优先播放用户自选系统闹钟铃声，若失效或静音则无缝回退至系统默认各级铃声）
        val cleanCustomUri = customRingtoneUri.trim()
        val candidateUriStrings = buildAlarmRingtoneUriStrings(
            customUriRaw = cleanCustomUri,
            defaultAlarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.toString(),
            systemDefaultAlarmUri = Settings.System.DEFAULT_ALARM_ALERT_URI?.toString(),
            defaultRingtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)?.toString(),
            defaultNotificationUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.toString()
        )
        var loggedCustomFallback = false

        for (uriStr in candidateUriStrings) {
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
            val mp = MediaPlayer()
            val started = runCatching {
                mp.setAudioAttributes(alarmAttrs)
                mp.setDataSource(appContext, uri)
                mp.isLooping = true
                mp.setOnErrorListener { failedPlayer, what, extra ->
                    DiagnosticLogBuffer.log("ALARM", "MediaPlayer 响铃中途异常 (what=$what, extra=$extra)，切换持续蜂鸣兜底")
                    runCatching { failedPlayer.release() }
                    synchronized(this@PhoneAlarmController) {
                        if (mediaPlayer === failedPlayer) {
                            mediaPlayer = null
                        }
                        if (_activeAlarmFlow.value?.isRinging == true && fallbackToneJob?.isActive != true) {
                            startContinuousFallbackToneLoop()
                        }
                    }
                    true
                }
                mp.prepare()
                mp.start()
                true
            }.getOrDefault(false)

            if (started) {
                mediaPlayer = mp
                return
            } else {
                runCatching { mp.release() }
                if (cleanCustomUri.isNotEmpty() && uriStr == cleanCustomUri && !loggedCustomFallback) {
                    loggedCustomFallback = true
                    DiagnosticLogBuffer.log("ALARM", "自定义闹钟铃声无法播放，已自动回退系统默认闹钟铃声")
                }
            }
        }

        // 4. 全部铃声 URI 均不可播时启用持续循环蜂鸣兜底（绝不在 15 秒后静默熄火）
        DiagnosticLogBuffer.log("ALARM", "系统铃声 URI 均不可用，启用持续循环蜂鸣器兜底响铃")
        startContinuousFallbackToneLoop()
    }

    private fun startContinuousFallbackToneLoop() {
        fallbackToneJob?.cancel()
        fallbackToneJob = drillScope.launch(Dispatchers.Default) {
            val tg = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 90) }.getOrNull() ?: return@launch
            synchronized(this@PhoneAlarmController) {
                fallbackToneGenerator?.let { old -> runCatching { old.release() } }
                fallbackToneGenerator = tg
            }
            try {
                while (isActive && _activeAlarmFlow.value?.isRinging == true) {
                    runCatching { tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1_300) }
                    delay(1_800L)
                }
            } finally {
                runCatching { tg.stopTone() }
                runCatching { tg.release() }
                synchronized(this@PhoneAlarmController) {
                    if (fallbackToneGenerator === tg) {
                        fallbackToneGenerator = null
                    }
                }
            }
        }
    }

    private fun startSosVibration() {
        try {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val effect = VibrationEffect.createWaveform(SOS_VIBRATION_PATTERN, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val vibAttrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
                vibrator.vibrate(effect, vibAttrs)
            } else {
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttrs)
            }
        } catch (_: Exception) {
        }
    }

    private fun stopAudioAndVibrationInternal() {
        fallbackToneJob?.cancel()
        fallbackToneJob = null

        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }

        try {
            fallbackToneGenerator?.stopTone()
            fallbackToneGenerator?.release()
        } catch (_: Exception) {
        } finally {
            fallbackToneGenerator = null
        }

        alarmAudioFocusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
            alarmAudioFocusRequest = null
        }

        previousAlarmVolume?.let { prev ->
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
            } catch (_: Exception) {
            }
            previousAlarmVolume = null
        }

        try {
            getVibrator()?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun postFullScreenAlarmNotification(
        task: RollcallTask,
        reason: String,
        withFullScreenIntent: Boolean = true
    ) {
        val fullScreenIntent = Intent(appContext, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val fullScreenPi = PendingIntent.getActivity(
            appContext,
            101,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteAndOpenIntent = Intent(appContext, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmActivity.EXTRA_MUTE_ON_OPEN, true)
        }
        val muteAndOpenPi = PendingIntent.getActivity(
            appContext,
            103,
            muteAndOpenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(appContext, AlarmActionReceiver::class.java).apply {
            action = AlarmActionReceiver.ACTION_DISMISS_ALARM
        }
        val dismissPi = PendingIntent.getBroadcast(
            appContext,
            102,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actionHint = when (task.type) {
            RollcallType.NUMBER -> "点击立即输入 4 位课堂数字签到码"
            RollcallType.QR -> "点击立即选图/扫码（或从微信直接分享二维码图片到本应用）"
            RollcallType.EXAM -> "点击立即前往学在浙大参加课程考试/测试"
            else -> reason
        }

        val notifTitle = "紧急签到闹钟：${task.courseTitle}"
        val builder = NotificationCompat.Builder(appContext, CHANNEL_ALARM_ID)
            .setSmallIcon(R.drawable.ic_notification_alarm)
            .setContentTitle(notifTitle)
            .setContentText("【${task.type.displayName}】$actionHint")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("课程：${task.courseTitle}\n类型：${task.type.displayName}\n原因：$reason\n操作：$actionHint")
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setDeleteIntent(dismissPi)
            .setContentIntent(fullScreenPi)
            .addAction(R.drawable.ic_notification_alarm, "静音并去签到", muteAndOpenPi)
            .addAction(R.drawable.ic_notification_alarm, "关闭闹钟", dismissPi)
        if (withFullScreenIntent) {
            builder.setFullScreenIntent(fullScreenPi, true)
        }
        val notification = builder.build()

        runCatching {
            notificationManager.notify(NOTIFICATION_ALARM_ID, notification)
        }
    }

    private fun tryLaunchAlarmActivityDirectly() {
        try {
            val intent = Intent(appContext, AlarmActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            appContext.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun acquireDrillWakeLock(timeoutMs: Long) {
        try {
            releaseDrillWakeLock()
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "TronAlarm:DrillCountdownWakeLock"
            )
            wl.acquire(timeoutMs)
            drillWakeLock = wl
        } catch (_: Exception) {
        }
    }

    private fun releaseDrillWakeLock() {
        try {
            drillWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        } finally {
            drillWakeLock = null
        }
    }

    private fun acquireTemporaryWakeLock() {
        try {
            releaseWakeLock()
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "TronAlarm:EmergencyAlarmWakeLock"
            )
            wl.acquire(MAX_RINGING_DURATION_MS + 30_000L)
            alarmWakeLock = wl
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            alarmWakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (_: Exception) {
        } finally {
            alarmWakeLock = null
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    companion object {
        const val CHANNEL_MONITOR_ID = "zju_rollcall_monitor_channel"
        const val CHANNEL_ALARM_ID = "zju_rollcall_emergency_alarm_channel"
        const val CHANNEL_RESULT_ID = "zju_rollcall_result_channel"
        const val CHANNEL_AUTH_ALERT_ID = "tronalarm_auth_alert_channel"

        const val NOTIFICATION_MONITOR_ID = 1001
        const val NOTIFICATION_ALARM_ID = 1002
        const val NOTIFICATION_MONITOR_ALERT_ID = 1003
        const val NOTIFICATION_AUTH_BASE_ID = 4000
        const val MAX_RINGING_DURATION_MS = 5 * 60 * 1000L

        private val SOS_VIBRATION_PATTERN = longArrayOf(0, 650, 220, 650, 220, 1100, 450)

        /**
         * 构建去重且保序的闹钟铃声 URI 候选链：自定义铃声首位优先，后续逐级回退至系统闹钟/来电/通知默认铃声
         */
        fun buildAlarmRingtoneUriStrings(
            customUriRaw: String?,
            defaultAlarmUri: String?,
            systemDefaultAlarmUri: String?,
            defaultRingtoneUri: String?,
            defaultNotificationUri: String?
        ): List<String> {
            val ordered = linkedSetOf<String>()
            listOf(
                customUriRaw,
                defaultAlarmUri,
                systemDefaultAlarmUri,
                defaultRingtoneUri,
                defaultNotificationUri
            ).forEach { raw ->
                val clean = raw?.trim().orEmpty()
                if (clean.isNotEmpty()) {
                    ordered.add(clean)
                }
            }
            return ordered.toList()
        }
    }
}
