package io.github.genzju.tronalarm.service

import io.github.genzju.tronalarm.alarm.PhoneAlarmController
import io.github.genzju.tronalarm.data.model.AppConfig
import io.github.genzju.tronalarm.data.model.AutoSignWaitEvaluation
import io.github.genzju.tronalarm.data.model.CampusLocationPreset
import io.github.genzju.tronalarm.data.model.CourseLocationBinding
import io.github.genzju.tronalarm.data.model.ExamTask
import io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.model.RollcallType
import io.github.genzju.tronalarm.data.model.SavedCustomLocation
import io.github.genzju.tronalarm.data.model.ScheduleWindowStateKind
import io.github.genzju.tronalarm.data.model.SignHistoryEntry
import io.github.genzju.tronalarm.data.model.SignResult
import io.github.genzju.tronalarm.data.model.ZjuCampusPresets
import io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient
import io.github.genzju.tronalarm.data.protocol.CoreProtocols
import io.github.genzju.tronalarm.data.storage.SecurePrefsStore
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * 学在浙大签到自动化与手机闹钟提醒核心状态机：
 * 支持「课程绑定/自定义坐标/预设优先 -> 雷达超距按所选校区其他定位点依次扫描（连败 8 次止损报警）-> 自动记忆」引擎。
 */
class RollcallOrchestrator(
    private val store: SecurePrefsStore,
    private val client: ZjuTronAlarmClient,
    private val alarmController: PhoneAlarmController,
    private val onPreloadZhiyunForAlarm: ((courseTitle: String, teacherName: String, retentionMillis: Long, wifiOnly: Boolean) -> Unit)? = null,
    private val onCancelUnclaimedZhiyunPreload: ((reason: String) -> Unit)? = null
) {
    data class MonitorRuntimeState(
        val isServiceRunning: Boolean = false,
        val lastPollTime: String = "尚未轮询",
        val totalPolls: Long = 0L,
        val autoSuccessCount: Int = 0,
        val lastError: String? = null,
        val scheduleWindowStatus: String? = null,
        val scheduleWindowKind: ScheduleWindowStateKind = ScheduleWindowStateKind.NONE
    )

    private enum class HandledMarker {
        AUTO_SIGNED,
        ALARM_TRIGGERED,
        MANUALLY_SIGNED
    }

    data class RadarScanCandidate(
        val label: String,
        val latitude: Double,
        val longitude: Double
    )

    private data class RadarAttemptOutcome(
        val result: SignResult,
        val label: String,
        val hitLatitude: Double? = null,
        val hitLongitude: Double? = null,
        val consecutiveFailures: Int = 0,
        val reachedFailureCap: Boolean = false
    )

    private val pollMutex = Mutex()
    private val handledTasks = ConcurrentHashMap<Long, HandledMarker>()
    private val handledExams = ConcurrentHashMap<Long, HandledMarker>()
    private val waitUnavailableStrikes = ConcurrentHashMap<Long, Int>()
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    @Volatile
    private var lastLoggedPollErrorKey: String = ""

    @Volatile
    private var lastLoggedPollErrorAtMs: Long = 0L

    private fun pruneHandledCachesIfNeeded(activeTaskIds: Set<Long>, activeExamIds: Set<Long>) {
        if (handledTasks.size > MAX_HANDLED_CACHE_SIZE) {
            handledTasks.keys.retainAll(activeTaskIds)
        }
        if (waitUnavailableStrikes.size > MAX_HANDLED_CACHE_SIZE) {
            waitUnavailableStrikes.keys.retainAll(activeTaskIds)
        }
        if (handledExams.size > MAX_HANDLED_CACHE_SIZE) {
            handledExams.keys.retainAll(activeExamIds)
        }
    }

    private val _activeTasksFlow = MutableStateFlow<List<RollcallTask>>(emptyList())
    val activeTasksFlow: StateFlow<List<RollcallTask>> = _activeTasksFlow.asStateFlow()

    private val _activeExamsFlow = MutableStateFlow<List<ExamTask>>(emptyList())
    val activeExamsFlow: StateFlow<List<ExamTask>> = _activeExamsFlow.asStateFlow()

    private val _waitingStatesFlow = MutableStateFlow<Map<Long, AutoSignWaitEvaluation>>(emptyMap())
    val waitingStatesFlow: StateFlow<Map<Long, AutoSignWaitEvaluation>> = _waitingStatesFlow.asStateFlow()

    private fun clearWaitingState(rollcallId: Long) {
        waitUnavailableStrikes.remove(rollcallId)
        if (_waitingStatesFlow.value.containsKey(rollcallId)) {
            _waitingStatesFlow.value = _waitingStatesFlow.value - rollcallId
        }
    }

    private fun markTaskSignedOptimistically(rollcallId: Long, confirmedStatus: String) {
        val statusVal = confirmedStatus.ifBlank { "on_call_fine" }
        val current = _activeTasksFlow.value
        if (current.any { it.rollcallId == rollcallId && !it.isSigned }) {
            _activeTasksFlow.value = current.map { t ->
                if (t.rollcallId == rollcallId) {
                    t.copy(status = statusVal, statusName = statusVal)
                } else {
                    t
                }
            }
        }
    }

    private fun shouldAbortRadarFallback(res: SignResult): Boolean =
        res.httpCode == 429 || res.httpCode == 403 || res.httpCode == 404

    private fun shouldApplyWaitGate(task: RollcallTask, config: AppConfig): Boolean {
        if (!config.waitBeforeAutoSignEnabled) return false
        return (task.type == RollcallType.NORMAL && config.autoSignNormal) ||
            (task.type == RollcallType.RADAR && config.autoSignRadar)
    }

    private val _runtimeStateFlow = MutableStateFlow(MonitorRuntimeState())
    val runtimeStateFlow: StateFlow<MonitorRuntimeState> = _runtimeStateFlow.asStateFlow()

    fun setServiceRunningState(running: Boolean) {
        _runtimeStateFlow.value = _runtimeStateFlow.value.copy(
            isServiceRunning = running,
            scheduleWindowStatus = if (running) _runtimeStateFlow.value.scheduleWindowStatus else null
        )
    }

    fun setScheduleWindowStatus(
        note: String?,
        kind: ScheduleWindowStateKind = ScheduleWindowStateKind.NONE
    ) {
        val cur = _runtimeStateFlow.value
        if (cur.scheduleWindowStatus != note || cur.scheduleWindowKind != kind) {
            _runtimeStateFlow.value = cur.copy(
                scheduleWindowStatus = note,
                scheduleWindowKind = kind
            )
        }
    }

    fun resetForAccountSwitch() {
        handledTasks.clear()
        handledExams.clear()
        waitUnavailableStrikes.clear()
        _waitingStatesFlow.value = emptyMap()
        alarmController.dismissAlarm()
        onCancelUnclaimedZhiyunPreload?.invoke("account_switch")
        _activeTasksFlow.value = emptyList()
        _activeExamsFlow.value = emptyList()
        _runtimeStateFlow.value = _runtimeStateFlow.value.copy(lastError = null)
        DiagnosticLogBuffer.log("ACCOUNT", "已切换登录账号，清空上一账号签到与考试任务缓存")
    }

    suspend fun pollOnce(isManual: Boolean = false): Result<List<RollcallTask>> = pollMutex.withLock {
        val pollAccountId = store.activeAccountIdFlow.value
        if (pollAccountId.isBlank()) {
            return Result.failure(IllegalStateException("请先登录学在浙大账号"))
        }
        val nowStr = LocalDateTime.now().format(timeFormatter)
        val fetchRes = client.fetchActiveRollcalls()

        if (store.activeAccountIdFlow.value != pollAccountId) {
            DiagnosticLogBuffer.log("ACCOUNT", "巡检期间账号已切换，丢弃旧账号巡检结果")
            return Result.success(emptyList())
        }

        if (fetchRes.isFailure) {
            val errMsg = fetchRes.exceptionOrNull()?.message ?: "轮询失败"
            val nowMs = System.currentTimeMillis()
            if (errMsg != lastLoggedPollErrorKey || nowMs - lastLoggedPollErrorAtMs >= POLL_ERROR_LOG_THROTTLE_MS) {
                lastLoggedPollErrorKey = errMsg
                lastLoggedPollErrorAtMs = nowMs
                DiagnosticLogBuffer.log("POLL", "巡检失败: $errMsg")
            }
            store.recordPollStat(success = false)
            _runtimeStateFlow.value = _runtimeStateFlow.value.copy(
                lastPollTime = nowStr,
                totalPolls = _runtimeStateFlow.value.totalPolls + 1,
                lastError = errMsg
            )
            return fetchRes
        }
        lastLoggedPollErrorKey = ""
        lastLoggedPollErrorAtMs = 0L
        store.recordPollStat(success = true)

        val tasks = fetchRes.getOrDefault(emptyList())
        if (tasks.isNotEmpty()) {
            store.recordKnownCourseNames(tasks.map { it.courseId to it.courseTitle })
        }
        val ongoingCount = tasks.count { it.isOngoing }
        if (ongoingCount > 0) {
            DiagnosticLogBuffer.log("POLL", "发现 $ongoingCount 场进行中签到（总返回 ${tasks.size} 场）")
        }
        _activeTasksFlow.value = tasks
        _runtimeStateFlow.value = _runtimeStateFlow.value.copy(
            lastPollTime = nowStr,
            totalPolls = _runtimeStateFlow.value.totalPolls + 1,
            lastError = null
        )

        // 若正在响铃的签到在远端已经结束或已在其他端完成签到，立即自动停止该场响铃；无剩余数字/扫码提醒时同步释放未认领预热
        val hasRemainingManualRollcall = alarmController.reconcileEndedTasks(tasks, activeExams = null)
        if (!hasRemainingManualRollcall) {
            onCancelUnclaimedZhiyunPreload?.invoke("rollcall_ended")
        }

        val config = store.configFlow.value
        val activeActionIds = tasks.filter { it.needsAction }.map { it.rollcallId }.toSet()
        val staleWaitIds = _waitingStatesFlow.value.keys.filterNot { it in activeActionIds }
        if (staleWaitIds.isNotEmpty()) {
            _waitingStatesFlow.value = _waitingStatesFlow.value - staleWaitIds.toSet()
            staleWaitIds.forEach {
                waitUnavailableStrikes.remove(it)
            }
        }

        for (task in tasks) {
            if (store.activeAccountIdFlow.value != pollAccountId) break
            if (!task.needsAction) continue
            if (handledTasks.containsKey(task.rollcallId)) {
                clearWaitingState(task.rollcallId)
                continue
            }

            if (shouldApplyWaitGate(task, config)) {
                val progress = client.fetchRollcallAttendanceProgress(task.rollcallId)
                if (store.activeAccountIdFlow.value != pollAccountId) break
                if (progress != null) {
                    waitUnavailableStrikes.remove(task.rollcallId)
                    if (progress.selfAlreadySigned) {
                        clearWaitingState(task.rollcallId)
                        handledTasks[task.rollcallId] = HandledMarker.MANUALLY_SIGNED
                        markTaskSignedOptimistically(task.rollcallId, "on_call_fine")
                        alarmController.dismissAlarmForTask(task.rollcallId, task.type)
                        DiagnosticLogBuffer.log(
                            "WAIT_GATE",
                            "《${task.courseTitle}》(id=${task.rollcallId}) 班级名册显示本人已出勤，跳过重复自动签到"
                        )
                        continue
                    }
                    val eval = RollcallAttendanceProgress.evaluateWaitGate(
                        progress = progress,
                        mode = config.autoSignWaitMode,
                        waitPercent = config.autoSignWaitPercent,
                        waitCount = config.autoSignWaitCount
                    )
                    if (!eval.shouldProceed) {
                        val prev = _waitingStatesFlow.value[task.rollcallId]
                        _waitingStatesFlow.value = _waitingStatesFlow.value + (task.rollcallId to eval)
                        if (prev == null || prev.signedCount != eval.signedCount) {
                            DiagnosticLogBuffer.log(
                                "WAIT_GATE",
                                "《${task.courseTitle}》(id=${task.rollcallId}) ${eval.progressBanner}"
                            )
                        }
                        continue
                    } else {
                        clearWaitingState(task.rollcallId)
                        DiagnosticLogBuffer.log(
                            "WAIT_GATE",
                            "《${task.courseTitle}》全班已签 ${eval.signedCount}/${eval.totalCount} 人已达标（门槛 ${eval.requiredSignedCount} 人），立即自动签到"
                        )
                    }
                } else {
                    val strikes = (waitUnavailableStrikes[task.rollcallId] ?: 0) + 1
                    waitUnavailableStrikes[task.rollcallId] = strikes
                    if (strikes < MAX_WAIT_PROGRESS_UNAVAILABLE_STRIKES) {
                        val pending = AutoSignWaitEvaluation(
                            shouldProceed = false,
                            requiredSignedCount = if (config.autoSignWaitMode == io.github.genzju.tronalarm.data.model.AutoSignWaitMode.COUNT) {
                                config.autoSignWaitCount
                            } else {
                                1
                            },
                            signedCount = 0,
                            totalCount = 0,
                            mode = config.autoSignWaitMode,
                            configuredValue = if (config.autoSignWaitMode == io.github.genzju.tronalarm.data.model.AutoSignWaitMode.COUNT) {
                                config.autoSignWaitCount
                            } else {
                                config.autoSignWaitPercent
                            }
                        )
                        _waitingStatesFlow.value = _waitingStatesFlow.value + (task.rollcallId to pending)
                        DiagnosticLogBuffer.log(
                            "WAIT_GATE",
                            "《${task.courseTitle}》暂未读取到全班已签进度（第 $strikes 次），短间隔重试中"
                        )
                        continue
                    } else {
                        clearWaitingState(task.rollcallId)
                        DiagnosticLogBuffer.log(
                            "WAIT_GATE",
                            "《${task.courseTitle}》连续 $strikes 次无法获取全班已签人数，安全回退为立即自动签到"
                        )
                    }
                }
            } else {
                clearWaitingState(task.rollcallId)
            }

            dispatchNewUnsignedTask(task, config, pollAccountId)
        }

        if (store.activeAccountIdFlow.value == pollAccountId) {
            pollActiveExamsIfEnabled(config = config, ownerId = pollAccountId, isManual = isManual)
            pruneHandledCachesIfNeeded(
                activeTaskIds = tasks.map { it.rollcallId }.toSet(),
                activeExamIds = _activeExamsFlow.value.map { it.examId }.toSet()
            )
        }

        return Result.success(tasks)
    }

    private suspend fun pollActiveExamsIfEnabled(
        config: AppConfig,
        ownerId: String,
        isManual: Boolean
    ) {
        if (!config.monitorExamReminder) {
            if (_activeExamsFlow.value.isNotEmpty()) {
                _activeExamsFlow.value = emptyList()
            }
            return
        }
        val examRes = client.fetchActiveExams(forceFullSweep = isManual)
        if (store.activeAccountIdFlow.value != ownerId) return
        if (examRes.isFailure) return

        val exams = examRes.getOrDefault(emptyList())
        if (exams.isNotEmpty()) {
            store.recordKnownCourseNames(exams.map { it.courseId to it.courseTitle })
        }
        _activeExamsFlow.value = exams

        alarmController.reconcileEndedTasks(_activeTasksFlow.value, activeExams = exams)

        for (exam in exams) {
            if (store.activeAccountIdFlow.value != ownerId) break
            if (!exam.needsAlert) continue
            if (handledExams.putIfAbsent(exam.examId, HandledMarker.ALARM_TRIGGERED) != null) continue
            val alarmTask = exam.toAlarmRollcallTask()
            val windowPart = if (exam.windowText.isNotBlank()) "（${exam.windowText}）" else ""
            val reason = "检测到进行中课程考试/测试《${exam.title}》$windowPart，请立即前往学在浙大作答"
            DiagnosticLogBuffer.log(
                "EXAM",
                "触发闹钟提醒 《${exam.courseTitle} · ${exam.title}》(examId=${exam.examId}): $reason"
            )
            store.appendHistory(
                SignHistoryEntry(
                    rollcallId = exam.examId,
                    courseTitle = "${exam.courseTitle} · ${exam.title}",
                    type = RollcallType.EXAM,
                    success = false,
                    autoTriggered = true,
                    detail = "已触发闹钟提醒：$reason",
                    courseId = exam.courseId
                )
            )
            alarmController.triggerEmergencyAlarm(alarmTask, reason, config)
        }
    }

    private suspend fun dispatchNewUnsignedTask(
        task: RollcallTask,
        config: AppConfig,
        ownerId: String
    ) {
        if (store.activeAccountIdFlow.value != ownerId) return
        when (task.type) {
            RollcallType.NORMAL -> {
                if (config.autoSignNormal) {
                    val (lat, lng) = resolveCoordinatesForCourse(task.courseId, config)
                    val isSelfRegInit = task.isSelfRegistration
                    var res = if (isSelfRegInit) {
                        client.submitSelfRegistrationRollcall(task.rollcallId)
                    } else {
                        client.submitRadarOrNormalRollcall(task.rollcallId, lat, lng)
                    }
                    if (!res.success && !isSelfRegInit && store.activeAccountIdFlow.value == ownerId) {
                        val alt = client.submitSelfRegistrationRollcall(task.rollcallId)
                        if (alt.success) {
                            res = alt
                        }
                    }
                    if (store.activeAccountIdFlow.value != ownerId) return
                    if (res.success) {
                        onAutoSignSucceeded(task, res.message, res.confirmedStatus)
                    } else {
                        store.recordSignStat(success = false)
                        onManualInterventionNeeded(task, "普通签到自动提交失败：${res.message}", config)
                    }
                } else {
                    onManualInterventionNeeded(task, "已关闭普通点名自动签到，请手动确认", config)
                }
            }

            RollcallType.RADAR -> {
                if (config.autoSignRadar) {
                    val outcome = attemptRadarWithCampusScan(task, config, ownerId)
                    if (store.activeAccountIdFlow.value != ownerId) return
                    if (outcome.result.success) {
                        onAutoSignSucceeded(
                            task,
                            "${outcome.result.message}（定位源：${outcome.label}）",
                            outcome.result.confirmedStatus
                        )
                    } else {
                        val failReason = when {
                            outcome.reachedFailureCap ->
                                "雷达定位连续失败 ${outcome.consecutiveFailures} 次已停止尝试：${outcome.result.message}"
                            config.tryFallbackPresetsOnRadarFail && outcome.consecutiveFailures > 1 ->
                                "所选校区全部 ${outcome.consecutiveFailures} 个定位点均未通过，已停止尝试：${outcome.result.message}"
                            else ->
                                "雷达定位签到未通过：${outcome.result.message}"
                        }
                        store.recordSignStat(success = false)
                        onManualInterventionNeeded(task, failReason, config)
                    }
                } else {
                    onManualInterventionNeeded(task, "检测到雷达定位点名（未开启雷达点名自动签到）", config)
                }
            }

            RollcallType.NUMBER -> {
                if (store.activeAccountIdFlow.value != ownerId) return
                if (config.alarmOnNumberRollcall) {
                    onManualInterventionNeeded(
                        task = task,
                        reason = "教师开启了 4 位数字口令签到，请立即看投影或智云课堂输入 4 位数字码",
                        config = config
                    )
                } else {
                    onSilentRollcallDetected(task, "检测到 4 位数字口令签到（已关闭数字点名闹钟提醒）")
                }
            }

            RollcallType.QR -> {
                if (config.alarmOnQrRollcall) {
                    onManualInterventionNeeded(
                        task = task,
                        reason = "教师开启了动态二维码签到（约15秒刷新），请立即识图或扫码秒签",
                        config = config
                    )
                } else {
                    onSilentRollcallDetected(task, "检测到动态二维码签到（已关闭扫码点名闹钟提醒）")
                }
            }

            RollcallType.EXAM -> {
                onManualInterventionNeeded(
                    task = task,
                    reason = "检测到进行中课程考试/测试《${task.title}》，请立即前往学在浙大作答",
                    config = config
                )
            }
        }
    }

    /**
     * 雷达自动定位与校区依次扫描引擎：
     * 1. 优先尝试课程绑定/记忆坐标、当前选中的自定义坐标或当前默认教学楼；
     * 2. 超距且开启「雷达超距自动扫描」时，按当前所选校区的其他定位点（含预设与同校区自定义坐标）依次扫描；
     * 3. 连续失败达 8 次（或所选校区全部定位点扫描完毕）立即停止不再尝试，并触发闹钟提醒；命中时自动记忆课程坐标。
     */
    private suspend fun attemptRadarWithCampusScan(
        task: RollcallTask,
        config: AppConfig,
        ownerId: String
    ): RadarAttemptOutcome {
        val binding = store.findCourseBinding(task.courseId)
        val defaultPreset = store.resolvePreset(config.defaultPresetId)
        val selectedCustom = config.resolveSelectedCustomLocation()
        val primaryCoords: Pair<Double, Double>
        val primaryLabel: String
        if (binding != null) {
            primaryCoords = binding.latitude to binding.longitude
            primaryLabel = if (binding.autoLearned) {
                "雷达记忆坐标(${binding.label})"
            } else {
                "课程绑定(${binding.label})"
            }
        } else if (selectedCustom != null) {
            primaryCoords = selectedCustom.latitude to selectedCustom.longitude
            primaryLabel = "自定义坐标(${selectedCustom.name})"
        } else if (config.useCustomDefaultLocation && config.customLocationConfigured) {
            primaryCoords = config.customLatitude to config.customLongitude
            primaryLabel = "自定义坐标(${config.customLatitude}, ${config.customLongitude})"
        } else {
            primaryCoords = defaultPreset.latitude to defaultPreset.longitude
            primaryLabel = defaultPreset.fullName
        }

        DiagnosticLogBuffer.log(
            "RADAR",
            "《${task.courseTitle}》(id=${task.rollcallId}) 优先尝试 $primaryLabel (${primaryCoords.first}, ${primaryCoords.second})"
        )

        val firstAttempt = client.submitRadarOrNormalRollcall(
            rollcallId = task.rollcallId,
            latitude = primaryCoords.first,
            longitude = primaryCoords.second
        )
        if (store.activeAccountIdFlow.value != ownerId) {
            return RadarAttemptOutcome(result = firstAttempt, label = primaryLabel)
        }
        if (firstAttempt.success || !config.tryFallbackPresetsOnRadarFail || shouldAbortRadarFallback(firstAttempt)) {
            DiagnosticLogBuffer.log(
                "RADAR",
                "《${task.courseTitle}》首轮结果: success=${firstAttempt.success}, http=${firstAttempt.httpCode}, msg=${firstAttempt.message}"
            )
            return RadarAttemptOutcome(
                result = firstAttempt,
                label = primaryLabel,
                hitLatitude = if (firstAttempt.success) primaryCoords.first else null,
                hitLongitude = if (firstAttempt.success) primaryCoords.second else null,
                consecutiveFailures = if (firstAttempt.success) 0 else 1
            )
        }

        val targetCampus = ZjuCampusPresets.normalizeCampus(
            config.selectedCampus,
            fallbackPresetId = config.defaultPresetId,
            customCampusName = config.customCampusName
        )
        val candidates = buildCampusScanCandidates(
            selectedCampus = targetCampus,
            allPresets = store.resolveAllPresets(),
            customLocations = config.savedCustomLocations,
            primaryLat = primaryCoords.first,
            primaryLng = primaryCoords.second
        )

        var lastRes = firstAttempt
        var consecutiveFails = 1
        for (candidate in candidates) {
            if (consecutiveFails >= AppConfig.MAX_RADAR_SCAN_CONSECUTIVE_FAILURES) break

            delay(Random.nextLong(520L, 860L))
            if (store.activeAccountIdFlow.value != ownerId) {
                return RadarAttemptOutcome(result = lastRes, label = primaryLabel, consecutiveFailures = consecutiveFails)
            }
            val res = client.submitRadarOrNormalRollcall(
                rollcallId = task.rollcallId,
                latitude = candidate.latitude,
                longitude = candidate.longitude
            )
            if (store.activeAccountIdFlow.value != ownerId) {
                return RadarAttemptOutcome(result = res, label = primaryLabel, consecutiveFailures = consecutiveFails)
            }
            lastRes = res
            if (res.success) {
                val learned = if (task.courseId > 0 && (binding == null || binding.autoLearned)) {
                    rememberAutoLearnedCourseCoords(
                        task,
                        candidate.latitude,
                        candidate.longitude,
                        "自动记忆·${candidate.label}"
                    )
                    " · 已自动记忆该课坐标"
                } else {
                    ""
                }
                return RadarAttemptOutcome(
                    result = res,
                    label = "校区自动扫描命中(${candidate.label})$learned",
                    hitLatitude = candidate.latitude,
                    hitLongitude = candidate.longitude,
                    consecutiveFailures = 0
                )
            }
            consecutiveFails++
            DiagnosticLogBuffer.log(
                "RADAR",
                "《${task.courseTitle}》扫描 ${candidate.label} 未命中（连败 $consecutiveFails/${AppConfig.MAX_RADAR_SCAN_CONSECUTIVE_FAILURES}）"
            )
            if (shouldAbortRadarFallback(res)) break
        }

        val reachedCap = consecutiveFails >= AppConfig.MAX_RADAR_SCAN_CONSECUTIVE_FAILURES
        return RadarAttemptOutcome(
            result = lastRes,
            label = primaryLabel,
            consecutiveFailures = consecutiveFails,
            reachedFailureCap = reachedCap
        )
    }

    private fun rememberAutoLearnedCourseCoords(
        task: RollcallTask,
        latitude: Double,
        longitude: Double,
        label: String
    ) {
        if (task.courseId <= 0) return
        store.upsertCourseBinding(
            CourseLocationBinding(
                courseId = task.courseId,
                courseName = task.courseTitle,
                latitude = latitude,
                longitude = longitude,
                label = label,
                autoLearned = true
            )
        )
        DiagnosticLogBuffer.log(
            "RADAR",
            "已自动记忆《${task.courseTitle}》(courseId=${task.courseId}) 教室坐标: $label ($latitude, $longitude)"
        )
    }

    private fun onAutoSignSucceeded(
        task: RollcallTask,
        detail: String,
        confirmedStatus: String = "on_call_fine"
    ) {
        if (handledTasks.putIfAbsent(task.rollcallId, HandledMarker.AUTO_SIGNED) != null) return
        clearWaitingState(task.rollcallId)
        markTaskSignedOptimistically(task.rollcallId, confirmedStatus)
        _runtimeStateFlow.value = _runtimeStateFlow.value.copy(
            autoSuccessCount = _runtimeStateFlow.value.autoSuccessCount + 1
        )
        store.recordSignStat(success = true)
        DiagnosticLogBuffer.log("AUTO_SIGN", "成功 《${task.courseTitle}》(${task.type.displayName}): $detail")
        store.appendHistory(
            SignHistoryEntry(
                rollcallId = task.rollcallId,
                courseTitle = task.courseTitle,
                type = task.type,
                success = true,
                autoTriggered = true,
                detail = detail,
                courseId = task.courseId
            )
        )

        alarmController.dismissAlarmForTask(task.rollcallId, task.type)
        onCancelUnclaimedZhiyunPreload?.invoke("auto_signed")
        alarmController.postStandardResultNotification(
            title = "已自动签到：${task.courseTitle}",
            body = "${task.type.displayName} · $detail"
        )
    }

    private fun onSilentRollcallDetected(
        task: RollcallTask,
        detail: String
    ) {
        if (handledTasks.putIfAbsent(task.rollcallId, HandledMarker.ALARM_TRIGGERED) != null) return
        DiagnosticLogBuffer.log("POLL", "静默记录 《${task.courseTitle}》(${task.type.displayName}): $detail")
        store.appendHistory(
            SignHistoryEntry(
                rollcallId = task.rollcallId,
                courseTitle = task.courseTitle,
                type = task.type,
                success = false,
                autoTriggered = true,
                detail = detail,
                courseId = task.courseId
            )
        )
        alarmController.postStandardResultNotification(
            title = "检测到${task.type.displayName}：${task.courseTitle}",
            body = detail
        )
    }

    private fun onManualInterventionNeeded(
        task: RollcallTask,
        reason: String,
        config: AppConfig
    ) {
        if (handledTasks.putIfAbsent(task.rollcallId, HandledMarker.ALARM_TRIGGERED) != null) return
        DiagnosticLogBuffer.log("ALARM", "触发闹钟提醒 《${task.courseTitle}》(${task.type.displayName}): $reason")
        store.appendHistory(
            SignHistoryEntry(
                rollcallId = task.rollcallId,
                courseTitle = task.courseTitle,
                type = task.type,
                success = false,
                autoTriggered = true,
                detail = "已触发闹钟提醒：$reason",
                courseId = task.courseId
            )
        )
        alarmController.triggerEmergencyAlarm(task, reason, config)
        if (config.zhiyunAlarmPreloadEnabled &&
            (task.type == RollcallType.NUMBER || task.type == RollcallType.QR) &&
            task.courseTitle.isNotBlank()
        ) {
            val retentionMs = (AppConfig.sanitizeZhiyunPreloadMinutes(config.zhiyunPreloadRetentionMinutes) * 60_000.0).toLong()
            onPreloadZhiyunForAlarm?.invoke(
                task.courseTitle,
                task.teacherName,
                retentionMs,
                config.zhiyunPreloadWifiOnly
            )
        }
    }

    suspend fun manualSignNumber(
        rollcallId: Long,
        courseTitle: String,
        code: String,
        courseId: Long = 0L
    ): SignResult {
        val ownerId = store.activeAccountIdFlow.value
        val cleanCode = code.trim()
        val matchedTask = _activeTasksFlow.value.firstOrNull { it.rollcallId == rollcallId }
        val effectiveCourseId = if (courseId > 0L) courseId else (matchedTask?.courseId ?: 0L)
        val res = client.submitNumberRollcall(rollcallId, cleanCode)
        if (store.activeAccountIdFlow.value != ownerId) return res
        if (res.success) {
            handledTasks[rollcallId] = HandledMarker.MANUALLY_SIGNED
            clearWaitingState(rollcallId)
            markTaskSignedOptimistically(rollcallId, res.confirmedStatus)
            alarmController.dismissAlarmForTask(rollcallId, RollcallType.NUMBER)
            onCancelUnclaimedZhiyunPreload?.invoke("manual_number_signed")
        }
        store.recordSignStat(success = res.success)
        DiagnosticLogBuffer.log("MANUAL_NUM", "《$courseTitle》 code=$cleanCode success=${res.success}: ${res.message}")
        store.appendHistory(
            SignHistoryEntry(
                rollcallId = rollcallId,
                courseTitle = courseTitle,
                type = RollcallType.NUMBER,
                success = res.success,
                autoTriggered = false,
                detail = "手动输入数字码 [$cleanCode] -> ${res.message}",
                courseId = effectiveCourseId
            )
        )
        return res
    }

    suspend fun manualSignRadarOrNormal(
        task: RollcallTask,
        overrideLat: Double? = null,
        overrideLng: Double? = null
    ): SignResult {
        val ownerId = store.activeAccountIdFlow.value
        val config = store.configFlow.value
        val outcome = when {
            overrideLat != null && overrideLng != null -> {
                val r = client.submitRadarOrNormalRollcall(task.rollcallId, overrideLat, overrideLng)
                RadarAttemptOutcome(
                    result = r,
                    label = "指定坐标($overrideLat, $overrideLng)",
                    hitLatitude = if (r.success) overrideLat else null,
                    hitLongitude = if (r.success) overrideLng else null
                )
            }
            task.type == RollcallType.NORMAL -> {
                val (lat, lng) = resolveCoordinatesForCourse(task.courseId, config)
                val isSelfRegInit = task.isSelfRegistration
                var usedSelfReg = isSelfRegInit
                var r = if (isSelfRegInit) {
                    client.submitSelfRegistrationRollcall(task.rollcallId)
                } else {
                    client.submitRadarOrNormalRollcall(task.rollcallId, lat, lng)
                }
                if (!r.success && !isSelfRegInit && store.activeAccountIdFlow.value == ownerId) {
                    val alt = client.submitSelfRegistrationRollcall(task.rollcallId)
                    if (alt.success) {
                        r = alt
                        usedSelfReg = true
                    }
                }
                RadarAttemptOutcome(
                    result = r,
                    label = if (usedSelfReg) "普通自助签到" else "普通签到($lat, $lng)",
                    hitLatitude = if (r.success) lat else null,
                    hitLongitude = if (r.success) lng else null
                )
            }
            else -> {
                attemptRadarWithCampusScan(task, config, ownerId)
            }
        }
        val res = outcome.result
        if (store.activeAccountIdFlow.value != ownerId) return res
        val label = outcome.label
        if (res.success) {
            handledTasks[task.rollcallId] = HandledMarker.MANUALLY_SIGNED
            clearWaitingState(task.rollcallId)
            markTaskSignedOptimistically(task.rollcallId, res.confirmedStatus)
            alarmController.dismissAlarmForTask(task.rollcallId, task.type)
        }
        store.recordSignStat(success = res.success)
        DiagnosticLogBuffer.log("MANUAL_RADAR", "《${task.courseTitle}》 [$label] success=${res.success}: ${res.message}")
        store.appendHistory(
            SignHistoryEntry(
                rollcallId = task.rollcallId,
                courseTitle = task.courseTitle,
                type = task.type,
                success = res.success,
                autoTriggered = false,
                detail = "手动定位签到 [$label] -> ${res.message}",
                courseId = task.courseId
            )
        )
        return res
    }

    suspend fun signWithQrPayload(
        rawQrContent: String,
        preferredRollcallId: Long? = null
    ): Pair<SignResult, String> {
        val ownerId = store.activeAccountIdFlow.value
        val parsed = try {
            CoreProtocols.parseTronAlarmQr(rawQrContent)
        } catch (e: Exception) {
            return SignResult(false, "二维码内容解析失败：${e.message}") to "未知课程"
        }

        var targetId = preferredRollcallId?.takeIf { it > 0 } ?: parsed.rollcallId
        var targetCourseTitle = "学在浙大课堂"

        val latestTasks = client.fetchActiveRollcalls().getOrNull() ?: _activeTasksFlow.value
        if (store.activeAccountIdFlow.value != ownerId) {
            return SignResult(false, "账号已切换，请重新扫码签到") to targetCourseTitle
        }
        if (latestTasks.isNotEmpty()) {
            _activeTasksFlow.value = latestTasks
        }

        if (targetId == null) {
            val matchedTask = latestTasks.firstOrNull { it.needsAction && it.type == RollcallType.QR }
                ?: latestTasks.firstOrNull { it.needsAction }
                ?: latestTasks.firstOrNull { it.isOngoing }
            if (matchedTask != null) {
                targetId = matchedTask.rollcallId
                targetCourseTitle = matchedTask.courseTitle
            }
        } else {
            latestTasks.firstOrNull { it.rollcallId == targetId }?.let {
                targetCourseTitle = it.courseTitle
            }
        }

        if (targetId == null) {
            return SignResult(
                success = false,
                message = "当前未检测到学在浙大正在进行的签到任务（或您尚未登录）"
            ) to targetCourseTitle
        }

        val matchedTask = latestTasks.firstOrNull { it.rollcallId == targetId }
        val res = client.submitQrRollcall(targetId, parsed.dataToken)
        if (store.activeAccountIdFlow.value != ownerId) {
            return res to targetCourseTitle
        }
        if (res.success) {
            handledTasks[targetId] = HandledMarker.MANUALLY_SIGNED
            clearWaitingState(targetId)
            markTaskSignedOptimistically(targetId, res.confirmedStatus)
            alarmController.dismissAlarmForTask(targetId, RollcallType.QR)
            onCancelUnclaimedZhiyunPreload?.invoke("manual_qr_signed")
        }
        store.recordSignStat(success = res.success)
        DiagnosticLogBuffer.log("MANUAL_QR", "《$targetCourseTitle》(id=$targetId) success=${res.success}: ${res.message}")

        store.appendHistory(
            SignHistoryEntry(
                rollcallId = targetId,
                courseTitle = targetCourseTitle,
                type = RollcallType.QR,
                success = res.success,
                autoTriggered = false,
                detail = "二维码极速签到 -> ${res.message}",
                courseId = matchedTask?.courseId ?: 0L
            )
        )
        return res to targetCourseTitle
    }

    private fun resolveCoordinatesForCourse(courseId: Long, config: AppConfig): Pair<Double, Double> {
        val binding = store.findCourseBinding(courseId)
        if (binding != null) {
            return binding.latitude to binding.longitude
        }
        return config.resolveDefaultCoordinates(store.presetOverridesFlow.value)
    }

    companion object {
        private const val MAX_HANDLED_CACHE_SIZE = 500
        private const val MAX_WAIT_PROGRESS_UNAVAILABLE_STRIKES = 2
        private const val POLL_ERROR_LOG_THROTTLE_MS = 5 * 60 * 1000L
        private const val RADAR_DEDUP_METERS = 45.0

        /**
         * 构造所选校区的雷达扫描候选定位点（含预设教学楼与同校区自定义坐标），
         * 自动剔除距首轮坐标或前序点 < 45m 的近似重合点，并受连续失败 8 次上限约束（主坐标 1 次 + 最多 7 次扫描）。
         */
        fun buildCampusScanCandidates(
            selectedCampus: String,
            allPresets: List<CampusLocationPreset>,
            customLocations: List<SavedCustomLocation>,
            primaryLat: Double,
            primaryLng: Double
        ): List<RadarScanCandidate> {
            val rawPool = buildList {
                allPresets
                    .filter { it.campus == selectedCampus }
                    .forEach { add(RadarScanCandidate(it.fullName, it.latitude, it.longitude)) }
                customLocations
                    .filter { it.campus == selectedCampus }
                    .forEach { add(RadarScanCandidate("${it.campus}·${it.name}", it.latitude, it.longitude)) }
            }
            val acceptedCoords = mutableListOf(primaryLat to primaryLng)
            val result = mutableListOf<RadarScanCandidate>()
            val maxExtraAttempts = (AppConfig.MAX_RADAR_SCAN_CONSECUTIVE_FAILURES - 1).coerceAtLeast(0)
            for (cand in rawPool) {
                if (result.size >= maxExtraAttempts) break
                val tooClose = acceptedCoords.any { (lat, lng) ->
                    CoreProtocols.haversineDistanceMeters(cand.latitude, cand.longitude, lat, lng) < RADAR_DEDUP_METERS
                }
                if (!tooClose) {
                    acceptedCoords.add(cand.latitude to cand.longitude)
                    result.add(cand)
                }
            }
            return result
        }

        fun shouldDismissActiveAlarmOnPoll(refreshedTask: RollcallTask?): Boolean {
            return refreshedTask == null || refreshedTask.isSigned || !refreshedTask.isOngoing
        }
    }
}
