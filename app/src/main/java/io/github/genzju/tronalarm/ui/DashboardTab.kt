package io.github.genzju.tronalarm.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import io.github.genzju.tronalarm.BuildConfig
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.model.AppConfig
import io.github.genzju.tronalarm.data.model.AutoSignWaitEvaluation
import io.github.genzju.tronalarm.data.model.AutoSignWaitMode
import io.github.genzju.tronalarm.data.model.CourseScheduleSlot
import io.github.genzju.tronalarm.data.model.CustomPollingWindow
import io.github.genzju.tronalarm.data.model.ExamTask
import io.github.genzju.tronalarm.data.model.GuardStatistics
import io.github.genzju.tronalarm.data.model.PollingScheduleMode
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.model.RollcallType
import io.github.genzju.tronalarm.data.model.ScheduleWindowStateKind
import io.github.genzju.tronalarm.data.model.ZjuAcademicCalendarConfig
import io.github.genzju.tronalarm.data.model.ZjuBellSchedule
import io.github.genzju.tronalarm.ui.components.AppButton
import io.github.genzju.tronalarm.ui.components.AppIconButton
import io.github.genzju.tronalarm.ui.components.AppOutlinedButton
import io.github.genzju.tronalarm.ui.components.AppTextButton
import io.github.genzju.tronalarm.ui.components.AppTonalButton
import io.github.genzju.tronalarm.ui.components.AppTonalIconButton
import io.github.genzju.tronalarm.ui.theme.AlarmCrimson
import io.github.genzju.tronalarm.ui.theme.AnimatedExpandChevron
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.AppSpacing
import io.github.genzju.tronalarm.ui.theme.ExpandableSection
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.appStatusColors
import io.github.genzju.tronalarm.ui.theme.appSubCardColor
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor
import io.github.genzju.tronalarm.ui.theme.pressBounceClickable
import io.github.genzju.tronalarm.util.DiagnosticLogExporter
import io.github.genzju.tronalarm.util.GithubReleaseInfo
import io.github.genzju.tronalarm.util.HyperOsPermissionHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.math.abs

@Composable
internal fun DashboardTab(
    app: ZjuRollcallApp,
    config: AppConfig,
    activeAccountId: String,
    isLoggedIn: Boolean,
    runtime: io.github.genzju.tronalarm.service.RollcallOrchestrator.MonitorRuntimeState,
    tasks: List<RollcallTask>,
    exams: List<ExamTask>,
    waitingStates: Map<Long, AutoSignWaitEvaluation>,
    courseSchedules: List<CourseScheduleSlot>,
    excludedPollingCourses: Set<String>,
    customPollingWindows: List<CustomPollingWindow>,
    academicCalendar: ZjuAcademicCalendarConfig?,
    guardStats: GuardStatistics,
    shouldPlayInitialSelfCheckPop: Boolean,
    onInitialSelfCheckPopConsumed: () -> Unit,
    onToggleService: (Boolean) -> Unit,
    onPickQrImage: () -> Unit,
    onOpenQrCamera: () -> Unit,
    onRequestNumberDialog: (RollcallTask) -> Unit,
    onManualRadarSign: (RollcallTask) -> Unit,
    onShowMessage: (String) -> Unit,
    availableUpdate: GithubReleaseInfo? = null,
    onOpenUpdateDialog: (GithubReleaseInfo) -> Unit = {},
    onDismissUpdateBanner: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val status = appStatusColors()

    var selfCheck by remember { mutableStateOf(HyperOsPermissionHelper.inspect(context)) }
    var pollingSettingsExpanded by remember { mutableStateOf(false) }
    var signSettingsExpanded by remember { mutableStateOf(false) }
    var editingCustomWindow by remember { mutableStateOf<CustomPollingWindow?>(null) }
    var showCustomWindowDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                selfCheck = HyperOsPermissionHelper.inspect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionActions = rememberPermissionChipActions { selfCheck = it }

    var scheduleSyncBusy by remember { mutableStateOf(false) }
    var scheduleSyncFeedback by remember { mutableStateOf<String?>(null) }
    var scheduleSyncFeedbackJob by remember { mutableStateOf<Job?>(null) }
    var showScheduleList by remember(activeAccountId) { mutableStateOf(false) }
    var manualPollBusy by remember { mutableStateOf(false) }
    var manualPollFeedback by remember { mutableStateOf<String?>(null) }
    var manualPollFeedbackJob by remember { mutableStateOf<Job?>(null) }
    var clockTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            clockTick++
            while (true) {
                delay(30_000L)
                clockTick++
            }
        }
    }

    fun launchZhiyunForCourse(courseTitle: String, teacherName: String) {
        runCatching {
            context.startActivity(
                ZhiyunBrowserActivity.createIntent(
                    context = context,
                    courseTitle = courseTitle,
                    teacherName = teacherName
                )
            )
        }.onFailure { err ->
            onShowMessage("无法打开智云课堂内置浏览器：${err.message}")
        }
    }

    val groupedSchedules = remember(courseSchedules) {
        val map = linkedMapOf<String, MutableList<CourseScheduleSlot>>()
        courseSchedules.forEach { slot ->
            map.getOrPut(slot.courseName) { mutableListOf() }.add(slot)
        }
        map
    }
    val savedSelectedCourses = remember(groupedSchedules, excludedPollingCourses) {
        groupedSchedules.keys.filterNot { it in excludedPollingCourses }.toSet()
    }
    var draftSelectedCourses by remember(savedSelectedCourses) {
        mutableStateOf(savedSelectedCourses)
    }
    val hasUnsavedCourseSelection = draftSelectedCourses != savedSelectedCourses

    fun triggerScheduleSync() {
        if (scheduleSyncBusy || scheduleSyncFeedback != null) return
        scheduleSyncBusy = true
        scheduleSyncFeedbackJob?.cancel()
        scheduleSyncFeedbackJob = scope.launch {
            val res = try {
                app.tronClient.syncCurrentSemesterSchedules()
            } finally {
                scheduleSyncBusy = false
            }
            scheduleSyncFeedback = res.fold(
                onSuccess = { slots ->
                    showScheduleList = true
                    "已读取 ${slots.size} 个时段"
                },
                onFailure = { "读取失败" }
            )
            delay(3000L)
            scheduleSyncFeedback = null
        }
    }

    val todayDate = remember(clockTick) { LocalDate.now() }
    val todayCalendarAdj = remember(academicCalendar, todayDate) {
        academicCalendar?.resolveDate(todayDate)
    }
    val todayCalendarNotice = todayCalendarAdj?.guardNoticeText

    if (showCustomWindowDialog) {
        CustomPollingWindowDialog(
            initial = editingCustomWindow,
            today = todayDate,
            onConfirm = { saved ->
                val ok = app.prefsStore.upsertCustomPollingWindow(saved)
                showCustomWindowDialog = false
                editingCustomWindow = null
                if (ok) {
                    onShowMessage("已保存自定义轮询时段：${saved.displayTitle}")
                } else {
                    onShowMessage("自定义轮询时段已达上限或参数无效")
                }
            },
            onDismiss = {
                showCustomWindowDialog = false
                editingCustomWindow = null
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(AppSpacing.PageContentPadding),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.CardGap)
    ) {
        // 静默检测到 GitHub 新版本时的轻量可关闭提示卡（不弹窗打断）
        var cachedUpdateBanner by remember { mutableStateOf(availableUpdate) }
        if (availableUpdate != null) {
            cachedUpdateBanner = availableUpdate
        }
        ExpandableSection(expanded = availableUpdate != null) {
            val shownUpd = availableUpdate ?: cachedUpdateBanner
            if (shownUpd != null) {
                Surface(
                    shape = AppShapes.Card,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "发现新版本 ${shownUpd.tagName}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "当前 v${BuildConfig.VERSION_NAME} · 点击查看更新内容",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        AppButton(
                            onClick = { onOpenUpdateDialog(shownUpd) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("查看", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        AppIconButton(
                            onClick = { onDismissUpdateBanner(shownUpd.tagName) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "暂不提醒此版本",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
        // 1. 后台守护总开关卡片（与其他所有一级卡片保持完全一致的 Surface 底色、圆角与边框）
        AppCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val animMode = LocalAppAnimationMode.current
                        val serviceDotColor by animateColorAsState(
                            targetValue = if (runtime.isServiceRunning) status.success.dot else status.neutral.dot,
                            animationSpec = AppMotion.colorSpec(animMode),
                            label = "serviceDotColor"
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(serviceDotColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            AnimatedContent(
                                targetState = runtime.isServiceRunning,
                                transitionSpec = { AppMotion.inlineStateTransform(animMode) },
                                label = "serviceRunningTitle"
                            ) { running ->
                                Text(
                                    text = if (running) "后台签到守护运行中" else "后台签到守护已暂停",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        var cachedCalNotice by remember { mutableStateOf(todayCalendarNotice.orEmpty()) }
                        if (!todayCalendarNotice.isNullOrBlank()) {
                            cachedCalNotice = todayCalendarNotice
                        }
                        ExpandableSection(expanded = !todayCalendarNotice.isNullOrBlank()) {
                            val calText = todayCalendarNotice ?: cachedCalNotice
                            val calTint = if (todayCalendarAdj?.isOffDay == true) {
                                status.warning.fg
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CalendarMonth,
                                    contentDescription = null,
                                    tint = calTint,
                                    modifier = Modifier
                                        .padding(top = 1.5.dp)
                                        .size(14.dp)
                                )
                                Text(
                                    text = calText,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = calTint,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        val activeSchedNote = runtime.scheduleWindowStatus
                            ?.takeIf { runtime.isServiceRunning && it.isNotBlank() }
                        var cachedSchedNote by remember { mutableStateOf(activeSchedNote.orEmpty()) }
                        var cachedSchedKind by remember { mutableStateOf(runtime.scheduleWindowKind) }
                        if (activeSchedNote != null) {
                            cachedSchedNote = activeSchedNote
                            cachedSchedKind = runtime.scheduleWindowKind
                        }
                        ExpandableSection(expanded = activeSchedNote != null) {
                            val schedNote = activeSchedNote ?: cachedSchedNote
                            val schedKind = if (activeSchedNote != null) runtime.scheduleWindowKind else cachedSchedKind
                            val targetTint = when (schedKind) {
                                ScheduleWindowStateKind.WARNING -> status.danger.fg
                                else -> MaterialTheme.colorScheme.primary
                            }
                            val statusTint by animateColorAsState(
                                targetValue = targetTint,
                                animationSpec = AppMotion.colorSpec(animMode),
                                label = "schedStatusTint"
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            AnimatedContent(
                                targetState = schedKind to schedNote,
                                transitionSpec = { AppMotion.inlineStateTransform(animMode) },
                                label = "schedWindowNoteContent"
                            ) { (kindNow, noteNow) ->
                                val statusIcon = when (kindNow) {
                                    ScheduleWindowStateKind.STANDBY -> Icons.Default.PauseCircleOutline
                                    ScheduleWindowStateKind.ACTIVE_CLASS -> Icons.AutoMirrored.Filled.MenuBook
                                    ScheduleWindowStateKind.WARNING -> Icons.Default.WarningAmber
                                    ScheduleWindowStateKind.NONE -> null
                                }
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (statusIcon != null) {
                                        Icon(
                                            imageVector = statusIcon,
                                            contentDescription = null,
                                            tint = statusTint,
                                            modifier = Modifier
                                                .padding(top = 1.5.dp)
                                                .size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = noteNow,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = statusTint,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = runtime.isServiceRunning,
                        onCheckedChange = onToggleService
                    )
                }

                AppSectionDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val todayPollCount = remember(guardStats, todayDate) {
                        guardStats.todayBucket(todayDate).polls
                    }
                    MetricItem("最近巡检", runtime.lastPollTime)
                    MetricItem("今日轮询", "$todayPollCount 次", animateChange = true)
                    MetricItem("自动代签", "${runtime.autoSuccessCount} 次", animateChange = true)
                }

                val hasRuntimeError = !runtime.lastError.isNullOrBlank()
                var cachedLastError by remember { mutableStateOf(runtime.lastError.orEmpty()) }
                if (hasRuntimeError) {
                    cachedLastError = runtime.lastError.orEmpty()
                }
                ExpandableSection(expanded = hasRuntimeError) {
                    val err = runtime.lastError?.takeIf { it.isNotBlank() } ?: cachedLastError
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = status.danger.fg,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(15.dp)
                        )
                        Text(
                            text = err,
                            color = status.danger.fg,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                AppButton(
                    enabled = !manualPollBusy && manualPollFeedback == null,
                    onClick = {
                        if (manualPollBusy || manualPollFeedback != null) return@AppButton
                        manualPollBusy = true
                        manualPollFeedbackJob?.cancel()
                        manualPollFeedbackJob = scope.launch {
                            val res = try {
                                app.orchestrator.pollOnce(isManual = true)
                            } finally {
                                manualPollBusy = false
                            }
                            val examCount = app.orchestrator.activeExamsFlow.value.size
                            manualPollFeedback = res.fold(
                                { list ->
                                    val rcCount = list.count { t -> t.isOngoing }
                                    when {
                                        config.monitorExamReminder && examCount > 0 ->
                                            "发现 $rcCount 场点名 · $examCount 场考试"
                                        rcCount > 0 ->
                                            "发现 $rcCount 场进行中点名"
                                        else ->
                                            "巡检完成 · 暂无进行中点名"
                                    }
                                },
                                { "巡检失败：${(it.message ?: "网络异常").take(16)}" }
                            )
                            delay(3000L)
                            manualPollFeedback = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val pollBtnState = when {
                        manualPollBusy -> "BUSY"
                        manualPollFeedback != null -> "FB:$manualPollFeedback"
                        else -> "IDLE"
                    }
                    AnimatedInlineButtonState(stateKey = pollBtnState) { keyState ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            when {
                                keyState == "BUSY" -> {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("巡检中...", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                                keyState.startsWith("FB:") -> {
                                    Text(
                                        text = keyState.removePrefix("FB:"),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                else -> {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("立即巡检", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
        }

        // 2. 应用权限与保活自检卡片（暖黄提醒底色 + 首次打开应用弹出动画，统一由 AppMotion 管理，点击「暂不处理」后永久隐藏）
        val selfCheckAnimMode = LocalAppAnimationMode.current
        val showSelfCheckCard = !config.dashboardPermissionSelfCheckDismissed && !selfCheck.allGood
        val shouldPopNow = showSelfCheckCard && shouldPlayInitialSelfCheckPop && selfCheckAnimMode != AppAnimationMode.NONE
        val selfCheckVisibleState = remember {
            MutableTransitionState(
                initialState = if (shouldPopNow) false else showSelfCheckCard
            )
        }
        LaunchedEffect(showSelfCheckCard, shouldPlayInitialSelfCheckPop, selfCheckAnimMode) {
            if (showSelfCheckCard && shouldPlayInitialSelfCheckPop) {
                if (selfCheckAnimMode != AppAnimationMode.NONE) {
                    delay(80L)
                }
                selfCheckVisibleState.targetState = true
                onInitialSelfCheckPopConsumed()
            } else {
                selfCheckVisibleState.targetState = showSelfCheckCard
                if (!showSelfCheckCard && shouldPlayInitialSelfCheckPop) {
                    onInitialSelfCheckPopConsumed()
                }
            }
        }
        AnimatedVisibility(
            visibleState = selfCheckVisibleState,
            enter = AppMotion.highlightCardEnter(selfCheckAnimMode),
            exit = AppMotion.highlightCardExit(selfCheckAnimMode)
        ) {
            HyperOsKeepAliveCard(
                state = selfCheck,
                actions = permissionActions,
                onDismissSelfCheck = {
                    app.prefsStore.updateConfig { it.copy(dashboardPermissionSelfCheckDismissed = true) }
                    onShowMessage("可在「闹钟设置」页继续处理")
                }
            )
        }

        // 3. 二维码签到专区
        AppCard {
                Text(
                    text = "二维码签到专区",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "可在微信「分享」-「用 TronAlarm 打开」秒扫码",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppTonalButton(
                        onClick = onPickQrImage,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("相册识码", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AppTonalButton(
                        onClick = onOpenQrCamera,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("相机扫码", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AppTonalButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(context, QrRelayActivity::class.java))
                            }.onFailure { err ->
                                onShowMessage("无法打开实时中继页面：${err.message}")
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("实时中继", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
        }

        // 4. 轮询设置（默认折叠、不记忆折叠状态；折叠后不显示小字）
        CollapsibleAppCard(
            title = "轮询设置",
            expanded = pollingSettingsExpanded,
            onToggle = { pollingSettingsExpanded = !pollingSettingsExpanded },
            collapsedSummary = null
        ) {
                    Spacer(modifier = Modifier.height(AppSpacing.CollapsibleContentTop))

                    Text(
                        text = "自动轮询工作时段",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(AppSpacing.ItemGap))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)
                    ) {
                        PollingModeOptionCard(
                            title = PollingScheduleMode.ALL_TIME.shortTitle,
                            subtitle = PollingScheduleMode.ALL_TIME.subtitle,
                            icon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            selected = config.pollingScheduleMode == PollingScheduleMode.ALL_TIME,
                            onClick = {
                                app.prefsStore.updateConfig {
                                    it.copy(pollingScheduleMode = PollingScheduleMode.ALL_TIME)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        PollingModeOptionCard(
                            title = PollingScheduleMode.CLASS_TIME_WINDOW.shortTitle,
                            subtitle = PollingScheduleMode.CLASS_TIME_WINDOW.subtitle,
                            icon = { Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            selected = config.pollingScheduleMode == PollingScheduleMode.CLASS_TIME_WINDOW,
                            onClick = {
                                app.prefsStore.updateConfig {
                                    it.copy(pollingScheduleMode = PollingScheduleMode.CLASS_TIME_WINDOW)
                                }
                                if (courseSchedules.isEmpty() && isLoggedIn) {
                                    triggerScheduleSync()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    // 仅选择「上课期间轮询」后才显示读取课程上课时间、时段勾选列表与自定义课表外轮询时段
                    ExpandableSection(expanded = config.pollingScheduleMode == PollingScheduleMode.CLASS_TIME_WINDOW) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppTonalButton(
                                enabled = !scheduleSyncBusy && scheduleSyncFeedback == null,
                                onClick = { triggerScheduleSync() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                modifier = Modifier.weight(if (courseSchedules.isNotEmpty()) 1.6f else 1f)
                            ) {
                                val schedBtnState = when {
                                    scheduleSyncBusy -> "BUSY"
                                    scheduleSyncFeedback != null -> "FB:$scheduleSyncFeedback"
                                    else -> "IDLE"
                                }
                                AnimatedInlineButtonState(stateKey = schedBtnState) { keyState ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        when {
                                            keyState == "BUSY" -> {
                                                CircularProgressIndicator(
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("正在读取课表...", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            keyState.startsWith("FB:") -> {
                                                Text(
                                                    text = keyState.removePrefix("FB:"),
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            else -> {
                                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("读取本学期课程上课时间", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }

                            if (courseSchedules.isNotEmpty()) {
                                AppOutlinedButton(
                                    onClick = { showScheduleList = !showScheduleList },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (showScheduleList) {
                                            "收起课程"
                                        } else {
                                            "选课(${savedSelectedCourses.size}/${groupedSchedules.size})"
                                        },
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    AnimatedExpandChevron(
                                        expanded = showScheduleList,
                                        contentDescription = if (showScheduleList) "收起课程" else "展开课程",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        ExpandableSection(expanded = showScheduleList && groupedSchedules.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            val effectiveTodayDow = remember(todayCalendarAdj, todayDate) {
                                if (todayCalendarAdj?.isOffDay == true) {
                                    -1
                                } else {
                                    (todayCalendarAdj?.effectiveSourceDate ?: todayDate).dayOfWeek.value
                                }
                            }
                            val selectedSlotCount = remember(groupedSchedules, draftSelectedCourses) {
                                groupedSchedules
                                    .filterKeys { it in draftSelectedCourses }
                                    .values
                                    .sumOf { it.size }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(appSubCardColor(), AppShapes.SubCard)
                                    .border(1.dp, appSubtleBorderColor(), AppShapes.SubCard)
                                    .padding(AppSpacing.SubCardPadding),
                                verticalArrangement = Arrangement.spacedBy(AppSpacing.SubCardItemGap)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "已选 ${draftSelectedCourses.size} / ${groupedSchedules.size} 门课程（$selectedSlotCount 个时段）",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "全选",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .pressBounceClickable(
                                                    scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                                    onClick = { draftSelectedCourses = groupedSchedules.keys.toSet() }
                                                )
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                        Text(
                                            text = "全不选",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .pressBounceClickable(
                                                    scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                                    onClick = { draftSelectedCourses = emptySet() }
                                                )
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                AppDivider()

                                ExpandableSection(expanded = hasUnsavedCourseSelection) {
                                    Text(
                                        text = "勾选更改需保存后生效",
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                        color = status.warning.fg,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp)
                                    )
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)) {
                                groupedSchedules.forEach { (courseName, slots) ->
                                    val isChecked = courseName in draftSelectedCourses
                                    val hasToday = effectiveTodayDow > 0 && slots.any { it.dayOfWeek == effectiveTodayDow }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pressBounceClickable(
                                                scaleDown = AppMotion.PRESS_SCALE_CARD,
                                                onClick = {
                                                    draftSelectedCourses = if (isChecked) {
                                                        draftSelectedCourses - courseName
                                                    } else {
                                                        draftSelectedCourses + courseName
                                                    }
                                                }
                                            )
                                            .padding(vertical = 3.dp, horizontal = 2.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = { checked ->
                                                draftSelectedCourses = if (checked) {
                                                    draftSelectedCourses + courseName
                                                } else {
                                                    draftSelectedCourses - courseName
                                                }
                                            },
                                            modifier = Modifier.size(28.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (hasToday) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(7.dp)
                                                            .clip(CircleShape)
                                                            .background(status.success.dot)
                                                    )
                                                }
                                                Text(
                                                    text = courseName,
                                                    fontSize = 12.sp,
                                                    lineHeight = 16.sp,
                                                    fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (isChecked) {
                                                        MaterialTheme.colorScheme.onSurface
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                                    }
                                                )
                                            }
                                            slots.forEach { slot ->
                                                val isToday = effectiveTodayDow > 0 && slot.dayOfWeek == effectiveTodayDow
                                                val semBadge = if (slot.semesterHalf.isNotBlank()) "[${slot.semesterHalf}] " else ""
                                                Text(
                                                    text = "$semBadge${slot.weekdayText} ${slot.periodRangeText} ${slot.classTimeRangeText}",
                                                    fontSize = 11.sp,
                                                    lineHeight = 15.sp,
                                                    color = if (isChecked && isToday) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                            alpha = if (isChecked) 1f else 0.55f
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                                }

                                AppButton(
                                    onClick = {
                                        val excluded = groupedSchedules.keys - draftSelectedCourses
                                        app.prefsStore.saveExcludedPollingCourses(excluded)
                                        onShowMessage(
                                            "已保存轮询课程：${draftSelectedCourses.size} / ${groupedSchedules.size} 门生效"
                                        )
                                    },
                                    enabled = hasUnsavedCourseSelection,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (hasUnsavedCourseSelection) {
                                            "保存勾选（有未保存更改）"
                                        } else {
                                            "保存勾选（已保存）"
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // 自定义课表外轮询时段（支持周期每周多选、一次性日期及是否参与校历调休）
                        Spacer(modifier = Modifier.height(AppSpacing.CollapsibleContentTop))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(appSubCardColor(), AppShapes.SubCard)
                                .border(1.dp, appSubtleBorderColor(), AppShapes.SubCard)
                                .padding(AppSpacing.SubCardPadding),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.SubCardItemGap)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (customPollingWindows.isEmpty()) {
                                        "自定义课表外轮询时段"
                                    } else {
                                        "自定义课表外轮询时段 (${customPollingWindows.count { it.enabled }}/${customPollingWindows.size})"
                                    },
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                AppTonalButton(
                                    onClick = {
                                        editingCustomWindow = null
                                        showCustomWindowDialog = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("添加", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            if (customPollingWindows.isEmpty()) {
                                Text(
                                    text = "可补充补课、实验课或一次性讲座等课表外轮询时间",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                val nowLdt = remember(clockTick) { LocalDateTime.now() }
                                customPollingWindows.forEachIndexed { idx, cw ->
                                    if (idx > 0) AppDivider()
                                    val expired = cw.isExpiredAt(nowLdt, academicCalendar)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pressBounceClickable(
                                                scaleDown = AppMotion.PRESS_SCALE_CARD,
                                                onClick = {
                                                    editingCustomWindow = cw
                                                    showCustomWindowDialog = true
                                                }
                                            )
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 6.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = cw.displayTitle,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = if (cw.enabled && !expired) {
                                                        MaterialTheme.colorScheme.onSurface
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                                    }
                                                )
                                                if (expired) {
                                                    Text(
                                                        text = "已过期",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier
                                                            .background(
                                                                MaterialTheme.colorScheme.surfaceVariant,
                                                                RoundedCornerShape(4.dp)
                                                            )
                                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = cw.scheduleSummaryText(),
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                    alpha = if (cw.enabled && !expired) 1f else 0.6f
                                                )
                                            )
                                        }
                                        Switch(
                                            checked = cw.enabled,
                                            onCheckedChange = { checked ->
                                                app.prefsStore.toggleCustomPollingWindow(cw.id, checked)
                                            }
                                        )
                                        AppIconButton(
                                            onClick = {
                                                app.prefsStore.removeCustomPollingWindow(cw.id)
                                                onShowMessage("已删除自定义时段：${cw.displayTitle}")
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "删除自定义时段",
                                                tint = status.danger.fg.copy(alpha = 0.85f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AppSectionDivider()

                    // 分档轮询间隔滑块：默认 20s，5~10(1s) / 10~20(2s) / 20~45(5s) / 45~120(15s)（拖动实时预览，松手落盘）
                    val persistedPollTickIndex = AppConfig.pollIntervalToTickIndex(config.pollIntervalSeconds)
                    val maxTickIndex = AppConfig.POLL_INTERVAL_TICKS.lastIndex
                    var draftPollTickIndex by remember(activeAccountId, persistedPollTickIndex) {
                        mutableIntStateOf(persistedPollTickIndex)
                    }
                    val shownPollSeconds = AppConfig.tickIndexToPollInterval(draftPollTickIndex)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "轮询间隔：$shownPollSeconds 秒",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppTonalIconButton(
                                enabled = draftPollTickIndex > 0,
                                onClick = {
                                    val nextIdx = (draftPollTickIndex - 1).coerceAtLeast(0)
                                    draftPollTickIndex = nextIdx
                                    val nextSec = AppConfig.tickIndexToPollInterval(nextIdx)
                                    app.prefsStore.updateConfig { it.copy(pollIntervalSeconds = nextSec) }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "减小间隔", modifier = Modifier.size(16.dp))
                            }
                            AppTonalIconButton(
                                enabled = draftPollTickIndex < maxTickIndex,
                                onClick = {
                                    val nextIdx = (draftPollTickIndex + 1).coerceAtMost(maxTickIndex)
                                    draftPollTickIndex = nextIdx
                                    val nextSec = AppConfig.tickIndexToPollInterval(nextIdx)
                                    app.prefsStore.updateConfig { it.copy(pollIntervalSeconds = nextSec) }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "增大间隔", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    AnchorHighlightedStepSlider(
                        selectedIndex = draftPollTickIndex,
                        totalTicks = AppConfig.POLL_INTERVAL_TICKS.size,
                        highlightAnchors = listOf(
                            0 to "5s",
                            5 to "10s",
                            10 to "20s",
                            15 to "45s",
                            20 to "120s"
                        ),
                        anchorTapSnapRadius = 2.2f,
                        onIndexChange = { nextIdx ->
                            draftPollTickIndex = nextIdx
                        },
                        onIndexCommit = { committedIdx ->
                            val snappedSec = AppConfig.tickIndexToPollInterval(committedIdx)
                            if (snappedSec != config.pollIntervalSeconds) {
                                app.prefsStore.updateConfig { it.copy(pollIntervalSeconds = snappedSec) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
        }

        // 5. 签到设置（默认折叠、不记忆折叠状态；折叠后不显示小字）
        CollapsibleAppCard(
            title = "签到设置",
            expanded = signSettingsExpanded,
            onToggle = { signSettingsExpanded = !signSettingsExpanded },
            collapsedSummary = null
        ) {
                    Spacer(modifier = Modifier.height(10.dp))

                    // 点名功能选择按钮模式（点击修改 -> 点击切换按钮状态 -> 点击确认）
                    var editingRollcallModes by remember(activeAccountId) { mutableStateOf(false) }
                    var draftNormal by remember(activeAccountId) { mutableStateOf(config.autoSignNormal) }
                    var draftRadar by remember(activeAccountId) { mutableStateOf(config.autoSignRadar) }
                    var draftNumber by remember(activeAccountId) { mutableStateOf(config.alarmOnNumberRollcall) }
                    var draftQr by remember(activeAccountId) { mutableStateOf(config.alarmOnQrRollcall) }
                    var draftExam by remember(activeAccountId) { mutableStateOf(config.monitorExamReminder) }
                    val featureAnimMode = LocalAppAnimationMode.current

                    LaunchedEffect(signSettingsExpanded) {
                        if (!signSettingsExpanded) {
                            editingRollcallModes = false
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "点名响应功能",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        AnimatedContent(
                            targetState = editingRollcallModes,
                            transitionSpec = { AppMotion.actionToggleTransform(featureAnimMode) },
                            contentAlignment = Alignment.CenterEnd,
                            label = "rollcallFeatureEditActions"
                        ) { isEditing ->
                            if (isEditing) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppTextButton(
                                        onClick = { editingRollcallModes = false },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text("取消", fontSize = 12.sp)
                                    }
                                    AppButton(
                                        onClick = {
                                            editingRollcallModes = false
                                            app.prefsStore.updateConfig {
                                                it.copy(
                                                    autoSignNormal = draftNormal,
                                                    autoSignRadar = draftRadar,
                                                    alarmOnNumberRollcall = draftNumber,
                                                    alarmOnQrRollcall = draftQr,
                                                    monitorExamReminder = draftExam
                                                )
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text("确认", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else {
                                AppTonalButton(
                                    onClick = {
                                        draftNormal = config.autoSignNormal
                                        draftRadar = config.autoSignRadar
                                        draftNumber = config.alarmOnNumberRollcall
                                        draftQr = config.alarmOnQrRollcall
                                        draftExam = config.monitorExamReminder
                                        editingRollcallModes = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("修改", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    val shownNormal = if (editingRollcallModes) draftNormal else config.autoSignNormal
                    val shownRadar = if (editingRollcallModes) draftRadar else config.autoSignRadar
                    val shownNumber = if (editingRollcallModes) draftNumber else config.alarmOnNumberRollcall
                    val shownQr = if (editingRollcallModes) draftQr else config.alarmOnQrRollcall
                    val shownExam = if (editingRollcallModes) draftExam else config.monitorExamReminder

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RollcallFeatureToggleChip(
                                label = "普通点名自动签到",
                                checked = shownNormal,
                                editing = editingRollcallModes,
                                onToggle = { draftNormal = !draftNormal },
                                modifier = Modifier.weight(1f)
                            )
                            RollcallFeatureToggleChip(
                                label = "雷达点名自动签到",
                                checked = shownRadar,
                                editing = editingRollcallModes,
                                onToggle = { draftRadar = !draftRadar },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RollcallFeatureToggleChip(
                                label = "数字点名闹钟提醒",
                                checked = shownNumber,
                                editing = editingRollcallModes,
                                onToggle = { draftNumber = !draftNumber },
                                modifier = Modifier.weight(1f)
                            )
                            RollcallFeatureToggleChip(
                                label = "扫码点名闹钟提醒",
                                checked = shownQr,
                                editing = editingRollcallModes,
                                onToggle = { draftQr = !draftQr },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        RollcallFeatureToggleChip(
                            label = "发现进行中的未提交测试时闹钟提醒",
                            checked = shownExam,
                            editing = editingRollcallModes,
                            onToggle = { draftExam = !draftExam },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(modifier = Modifier.height(AppSpacing.SectionDividerGap))
                    AppDivider()
                    Spacer(modifier = Modifier.height(AppSpacing.TightGap))

                    // 仅在「雷达点名自动签到」开启后展示；隐藏时保留原开关记忆状态
                    ExpandableSection(expanded = config.autoSignRadar) {
                        SettingSwitchRow(
                            title = "雷达超距自动扫描",
                            subtitle = "超出范围时，依次尝试所选校区其他定位点，全部失败或失败8次后闹钟提醒且不再尝试",
                            checked = config.tryFallbackPresetsOnRadarFail,
                            singleLineTitle = true,
                            onCheckedChange = { v ->
                                app.prefsStore.updateConfig { it.copy(tryFallbackPresetsOnRadarFail = v) }
                            }
                        )
                    }
                    SettingSwitchRow(
                        title = "等待其他同学签到",
                        subtitle = "读取班级已签进度，达设定值时自动签到",
                        checked = config.waitBeforeAutoSignEnabled,
                        onCheckedChange = { v ->
                            app.prefsStore.updateConfig { it.copy(waitBeforeAutoSignEnabled = v) }
                        }
                    )
                    ExpandableSection(expanded = config.waitBeforeAutoSignEnabled) {
                        val isPctMode = config.autoSignWaitMode == AutoSignWaitMode.PERCENTAGE
                        val currentVal = if (isPctMode) config.autoSignWaitPercent else config.autoSignWaitCount
                        val minVal = if (isPctMode) AppConfig.MIN_WAIT_PERCENT else AppConfig.MIN_WAIT_COUNT
                        val maxVal = if (isPctMode) AppConfig.MAX_WAIT_PERCENT else AppConfig.MAX_WAIT_COUNT
                        val stepVal = if (isPctMode) 5 else 1
                        val presets = if (isPctMode) listOf(5, 10, 15, 20) else listOf(1, 5, 10, 15)
                        var customWaitSelected by remember(config.autoSignWaitMode) {
                            mutableStateOf(currentVal !in presets)
                        }
                        var waitInputText by remember(config.autoSignWaitMode, currentVal) {
                            mutableStateOf(currentVal.toString())
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = AppSpacing.TightGap)
                                .background(appSubCardColor(), AppShapes.SubCard)
                                .border(1.dp, appSubtleBorderColor(), AppShapes.SubCard)
                                .padding(AppSpacing.SubCardPadding),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.SubCardItemGap)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AutoSignWaitMode.entries.forEach { modeOption ->
                                    val selected = config.autoSignWaitMode == modeOption
                                    AppSelectChip(
                                        label = "${modeOption.shortTitle} (${modeOption.unitSuffix})",
                                        selected = selected,
                                        onClick = {
                                            app.prefsStore.updateConfig { it.copy(autoSignWaitMode = modeOption) }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                presets.forEach { preset ->
                                    val picked = !customWaitSelected && currentVal == preset
                                    AppSelectChip(
                                        label = "$preset${config.autoSignWaitMode.unitSuffix}",
                                        selected = picked,
                                        fontSize = 11.sp,
                                        verticalPadding = 6.dp,
                                        onClick = {
                                            customWaitSelected = false
                                            app.prefsStore.updateConfig { cfg ->
                                                if (isPctMode) {
                                                    cfg.copy(autoSignWaitPercent = preset)
                                                } else {
                                                    cfg.copy(autoSignWaitCount = preset)
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                AppSelectChip(
                                    label = "自定义",
                                    selected = customWaitSelected,
                                    fontSize = 11.sp,
                                    verticalPadding = 6.dp,
                                    onClick = { customWaitSelected = true },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            ExpandableSection(expanded = customWaitSelected) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (isPctMode) "自定义比例" else "自定义人数",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    AppTonalIconButton(
                                        onClick = {
                                            val next = (currentVal - stepVal).coerceIn(minVal, maxVal)
                                            app.prefsStore.updateConfig { cfg ->
                                                if (isPctMode) cfg.copy(autoSignWaitPercent = next)
                                                else cfg.copy(autoSignWaitCount = next)
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Remove, contentDescription = "减少", modifier = Modifier.size(16.dp))
                                    }
                                    OutlinedTextField(
                                        value = waitInputText,
                                        onValueChange = { raw ->
                                            val digits = raw.filter { ch -> ch.isDigit() }.trimStart('0').take(2)
                                            if (digits.isEmpty()) {
                                                waitInputText = ""
                                            } else {
                                                val clamped = digits.toInt().coerceIn(minVal, maxVal)
                                                waitInputText = clamped.toString()
                                                app.prefsStore.updateConfig { cfg ->
                                                    if (isPctMode) cfg.copy(autoSignWaitPercent = clamped)
                                                    else cfg.copy(autoSignWaitCount = clamped)
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        suffix = { Text(config.autoSignWaitMode.unitSuffix, fontSize = 12.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .trackImeFocusGain()
                                    )
                                    AppTonalIconButton(
                                        onClick = {
                                            val next = (currentVal + stepVal).coerceIn(minVal, maxVal)
                                            app.prefsStore.updateConfig { cfg ->
                                                if (isPctMode) cfg.copy(autoSignWaitPercent = next)
                                                else cfg.copy(autoSignWaitCount = next)
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = "增加", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }

                            Text(
                                text = "仅普通/雷达点名生效，等待上限为班级人数一半",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val persistedPreloadTickIndex = AppConfig.zhiyunPreloadToTickIndex(
                        AppConfig.sanitizeZhiyunPreloadMinutes(config.zhiyunPreloadRetentionMinutes)
                    )
                    var draftPreloadTickIndex by remember(activeAccountId, persistedPreloadTickIndex) {
                        mutableIntStateOf(persistedPreloadTickIndex)
                    }
                    val shownPreloadMin = AppConfig.tickIndexToZhiyunPreload(draftPreloadTickIndex)
                    SettingSwitchRow(
                        title = "智云课堂预热功能",
                        subtitle = "数字/扫码点名响铃时静音预热直播间",
                        checked = config.zhiyunAlarmPreloadEnabled,
                        verticalPadding = 6.dp,
                        onCheckedChange = { enabled ->
                            app.prefsStore.updateConfig {
                                it.copy(zhiyunAlarmPreloadEnabled = enabled)
                            }
                            if (!enabled) {
                                app.zhiyunPreloadManager.clearUnclaimedPreload("disabled_in_settings")
                            }
                        }
                    )
                    ExpandableSection(expanded = config.zhiyunAlarmPreloadEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = AppSpacing.TightGap)
                                .background(appSubCardColor(), AppShapes.SubCard)
                                .border(1.dp, appSubtleBorderColor(), AppShapes.SubCard)
                                .padding(AppSpacing.SubCardPadding),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)
                        ) {
                            Text(
                                text = "预热保留时间：${AppConfig.formatZhiyunPreloadMinutes(shownPreloadMin)} 分钟（超时未打开自动释放）",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            AnchorHighlightedStepSlider(
                                selectedIndex = draftPreloadTickIndex,
                                totalTicks = AppConfig.ZHIYUN_PRELOAD_TICKS.size,
                                highlightAnchors = listOf(
                                    3 to "2.0min",
                                    9 to "5.0min",
                                    15 to "8.0min"
                                ),
                                anchorTapSnapRadius = 1.8f,
                                onIndexChange = { nextIdx ->
                                    draftPreloadTickIndex = nextIdx
                                },
                                onIndexCommit = { committedIdx ->
                                    val nextMin = AppConfig.tickIndexToZhiyunPreload(committedIdx)
                                    if (nextMin != config.zhiyunPreloadRetentionMinutes) {
                                        app.prefsStore.updateConfig {
                                            it.copy(zhiyunPreloadRetentionMinutes = nextMin)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            AppDivider()
                            SettingSwitchRow(
                                title = "仅 Wi-Fi 环境下自动预热",
                                subtitle = "",
                                checked = config.zhiyunPreloadWifiOnly,
                                verticalPadding = 2.dp,
                                onCheckedChange = { wifiOnly ->
                                    app.prefsStore.updateConfig {
                                        it.copy(zhiyunPreloadWifiOnly = wifiOnly)
                                    }
                                }
                            )
                        }
                    }
        }

        var displayedExamsSnapshot by remember { mutableStateOf(exams) }
        if (exams.isNotEmpty()) {
            displayedExamsSnapshot = exams
        }
        ExpandableSection(expanded = exams.isNotEmpty()) {
            val shownExams = if (exams.isNotEmpty()) exams else displayedExamsSnapshot
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.CardGap)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Assignment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "进行中课程考试 (${shownExams.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                shownExams.forEach { exam ->
                    key(exam.examId) {
                        ExamTaskCard(
                            exam = exam,
                            onOpenExamPage = {
                                InAppWebViewerActivity.openPreferred(
                                    context = context,
                                    url = exam.examWebUrl(config.baseUrl),
                                    title = "课程考试 · ${exam.courseTitle}",
                                    syncZjuSession = true
                                ).onFailure { err ->
                                    onShowMessage("无法打开考试页面：${err.message}")
                                }
                            }
                        )
                    }
                }
            }
        }

        // 6. 课堂实时列表（上课期间全程支持一键跳转智云课堂；与签到任务无缝整合，遵循校历调休）
        val ongoingClassSlots = remember(courseSchedules, academicCalendar, clockTick) {
            ZjuBellSchedule.findOngoingClassSlots(
                slots = courseSchedules,
                now = LocalDateTime.now(),
                bufferMinutes = ZjuBellSchedule.DEFAULT_BUFFER_MINUTES,
                calendar = academicCalendar
            )
        }
        // 前台首页可见进行中课程时，零流量预缓存智云课堂直播间 URL 与 _token（不启 WebView，点击秒开）
        val ongoingSlotWarmKey = remember(activeAccountId, ongoingClassSlots) {
            if (activeAccountId.isBlank() || ongoingClassSlots.isEmpty()) ""
            else "$activeAccountId|${ongoingClassSlots.joinToString(",") { "${it.courseName}@${it.startMinuteOfDay}" }}"
        }
        LaunchedEffect(ongoingSlotWarmKey) {
            if (ongoingSlotWarmKey.isNotEmpty()) {
                ongoingClassSlots.forEach { slot ->
                    runCatching {
                        app.tronClient.resolveZhiyunClassroomWebUrl(slot.courseName, slot.teacher)
                    }
                }
            }
        }
        val activeTaskNormNames = remember(tasks) {
            tasks.map { DiagnosticLogExporter.CourseAnonymizer.normalizeCourseNameForMatch(it.courseTitle) }.toSet()
        }
        val extraOngoingClassSlots = remember(ongoingClassSlots, activeTaskNormNames) {
            ongoingClassSlots.filterNot { slot ->
                DiagnosticLogExporter.CourseAnonymizer.normalizeCourseNameForMatch(slot.courseName) in activeTaskNormNames
            }
        }
        val realtimeTotalCount = tasks.size + extraOngoingClassSlots.size
        val listAnimMode = LocalAppAnimationMode.current

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "课堂实时列表",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            AnimatedInlineButtonState(stateKey = "($realtimeTotalCount)") { cntText ->
                Text(
                    text = cntText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        val isRealtimeEmpty = tasks.isEmpty() && extraOngoingClassSlots.isEmpty()
        AnimatedContent(
            targetState = isRealtimeEmpty,
            transitionSpec = { AppMotion.blockContentTransform(listAnimMode) },
            label = "realtimeListEmptyTransition"
        ) { emptyState ->
            if (emptyState) {
                AppCard(contentPadding = AppSpacing.EmptyCardPadding) {
                    AnimatedContent(
                        targetState = isLoggedIn,
                        transitionSpec = { AppMotion.inlineStateTransform(listAnimMode) },
                        label = "realtimeEmptyPrompt"
                    ) { loggedInNow ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = if (loggedInNow) Icons.Default.CheckCircle else Icons.AutoMirrored.Filled.Help,
                                contentDescription = null,
                                tint = if (loggedInNow) status.success.dot else status.warning.dot,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(modifier = Modifier.height(AppSpacing.ItemGap))
                            Text(
                                text = if (loggedInNow) {
                                    "当前暂无正在进行的课堂或签到"
                                } else {
                                    "尚未登录学在浙大\n点击底部中间按钮「浙大与定位」前去登录"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.CardGap)
                ) {
                    tasks.forEach { task ->
                        key(task.rollcallId) {
                            RollcallTaskCard(
                                task = task,
                                waitingEval = waitingStates[task.rollcallId],
                                onClickOpenZhiyun = {
                                    launchZhiyunForCourse(task.courseTitle, task.teacherName)
                                },
                                onClickNumberSign = { onRequestNumberDialog(task) },
                                onClickQrImageSign = onPickQrImage,
                                onClickRadarSign = { onManualRadarSign(task) },
                                onClickOpenExam = {
                                    val url = ExamTask.buildExamWebUrl(config.baseUrl, task.courseId, task.examId)
                                    InAppWebViewerActivity.openPreferred(
                                        context = context,
                                        url = url,
                                        title = "课程考试 · ${task.courseTitle}",
                                        syncZjuSession = true
                                    ).onFailure { err ->
                                        onShowMessage("无法打开考试页面：${err.message}")
                                    }
                                }
                            )
                        }
                    }
                    extraOngoingClassSlots.forEach { slot ->
                        val slotZhiyunKey = "slot_${slot.courseName}_${slot.startMinuteOfDay}"
                        key(slotZhiyunKey) {
                            OngoingClassZhiyunCard(
                                slot = slot,
                                onClickOpenZhiyun = {
                                    launchZhiyunForCourse(slot.courseName, slot.teacher)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OngoingClassZhiyunCard(
    slot: CourseScheduleSlot,
    onClickOpenZhiyun: () -> Unit
) {
    val status = appStatusColors()
    AppCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = slot.courseName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                AppTonalButton(
                    onClick = onClickOpenZhiyun,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInBrowser,
                        contentDescription = "打开智云课堂",
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("智云课堂", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .background(status.success.bg, AppShapes.Chip)
                    .border(1.dp, status.success.border, AppShapes.Chip)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.MenuBook,
                        contentDescription = null,
                        tint = status.success.fg,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "上课中 · 暂无签到",
                        color = status.success.fg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            val metaParts = buildList {
                add("${slot.weekdayText} ${slot.periodRangeText} ${slot.classTimeRangeText}")
                if (slot.teacher.isNotBlank()) add(slot.teacher)
                if (slot.location.isNotBlank()) add(slot.location)
            }
            Text(
                text = metaParts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
    }
}

internal data class PermissionChipActions(
    val onClickBattery: (alreadyGranted: Boolean) -> Unit,
    val onClickNotifications: (alreadyGranted: Boolean) -> Unit,
    val onClickLockScreen: () -> Unit,
    val onClickBackgroundPopup: () -> Unit,
    val onClickFullScreenAlarm: () -> Unit,
    val onClickAutoStart: () -> Unit,
    val onClickFineLocation: (alreadyGranted: Boolean) -> Unit,
    val onClickCamera: (alreadyGranted: Boolean) -> Unit,
    val onClickClipboard: () -> Unit
)

@Composable
internal fun rememberPermissionChipActions(
    onStateUpdated: (HyperOsPermissionHelper.KeepAliveSelfCheckState) -> Unit
): PermissionChipActions {
    val context = LocalContext.current
    val currentOnStateUpdated by rememberUpdatedState(onStateUpdated)

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val updated = HyperOsPermissionHelper.inspect(context)
        currentOnStateUpdated(updated)
        if (!updated.notificationsAllowed) {
            HyperOsPermissionHelper.openNotificationSettings(context)
        }
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val updated = HyperOsPermissionHelper.inspect(context)
        currentOnStateUpdated(updated)
        if (!updated.fineLocationAllowed) {
            val act = context as? Activity
            if (act == null || !ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.ACCESS_FINE_LOCATION)) {
                HyperOsPermissionHelper.openXiaomiPermissionSettings(context)
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val updated = HyperOsPermissionHelper.inspect(context)
        currentOnStateUpdated(updated)
        if (!updated.cameraAllowed) {
            val act = context as? Activity
            if (act == null || !ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.CAMERA)) {
                HyperOsPermissionHelper.openXiaomiPermissionSettings(context)
            }
        }
    }

    return remember(context, notifLauncher, locationLauncher, cameraLauncher) {
        PermissionChipActions(
            onClickBattery = { alreadyGranted ->
                HyperOsPermissionHelper.openBatteryOptimizationSettings(context, alreadyGranted = alreadyGranted)
            },
            onClickNotifications = { alreadyGranted ->
                if (!alreadyGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    HyperOsPermissionHelper.openNotificationSettings(context)
                }
            },
            onClickLockScreen = { HyperOsPermissionHelper.openXiaomiPermissionSettings(context) },
            onClickBackgroundPopup = { HyperOsPermissionHelper.openXiaomiPermissionSettings(context) },
            onClickFullScreenAlarm = { HyperOsPermissionHelper.openFullScreenIntentSettings(context) },
            onClickAutoStart = { HyperOsPermissionHelper.openAutoStartSettings(context) },
            onClickFineLocation = { alreadyGranted ->
                if (alreadyGranted) {
                    HyperOsPermissionHelper.openXiaomiPermissionSettings(context)
                } else {
                    locationLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            },
            onClickCamera = { alreadyGranted ->
                if (alreadyGranted) {
                    HyperOsPermissionHelper.openXiaomiPermissionSettings(context)
                } else {
                    cameraLauncher.launch(Manifest.permission.CAMERA)
                }
            },
            onClickClipboard = {
                HyperOsPermissionHelper.openXiaomiPermissionSettings(context)
            }
        )
    }
}

@Composable
internal fun PermissionCheckRows(
    state: HyperOsPermissionHelper.KeepAliveSelfCheckState,
    allowClickWhenGranted: Boolean,
    actions: PermissionChipActions,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    onLightContainer: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "必需",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = labelColor,
            modifier = Modifier
                .width(40.dp)
                .padding(top = 4.dp)
        )
        CorePermissionStatusChips(
            state = state,
            allowClickWhenGranted = allowClickWhenGranted,
            actions = actions,
            onLightContainer = onLightContainer,
            modifier = Modifier.weight(1f)
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "可选",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = labelColor,
            modifier = Modifier
                .width(40.dp)
                .padding(top = 4.dp)
        )
        OptionalPermissionStatusChips(
            state = state,
            allowClickWhenGranted = allowClickWhenGranted,
            actions = actions,
            onLightContainer = onLightContainer,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun HyperOsKeepAliveCard(
    state: HyperOsPermissionHelper.KeepAliveSelfCheckState,
    actions: PermissionChipActions,
    onDismissSelfCheck: () -> Unit
) {
    val warmBg = Color(0xFFFFF3CD)
    val warmBorder = Color(0xFFE0C36E).copy(alpha = 0.75f)
    val warmPrimaryText = Color(0xFF533F03)
    val warmSecondaryText = Color(0xFF856404)

    Card(
        shape = AppShapes.Card,
        colors = CardDefaults.cardColors(
            containerColor = warmBg,
            contentColor = warmPrimaryText
        ),
        border = BorderStroke(1.dp, warmBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = warmSecondaryText,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "应用权限与保活自检",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = warmPrimaryText
                    )
                }
                AppTextButton(
                    onClick = onDismissSelfCheck,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = "暂不处理",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = warmSecondaryText
                    )
                }
            }

            PermissionCheckRows(
                state = state,
                allowClickWhenGranted = false,
                actions = actions,
                labelColor = warmPrimaryText,
                onLightContainer = true
            )

            Text(
                text = "必需权限用于息屏持续轮询、自启动恢复、通知与锁屏弹出签到键盘；可选权限用于 GPS 采点、相机扫码与剪切板中继观看链接识别；另建议在系统最近任务中下拉开启后台任务锁定。",
                color = warmSecondaryText,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CorePermissionStatusChips(
    state: HyperOsPermissionHelper.KeepAliveSelfCheckState,
    allowClickWhenGranted: Boolean,
    actions: PermissionChipActions,
    onLightContainer: Boolean = false,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SelfCheckStatusChip(
            label = "无限制省电",
            allowed = state.ignoringBatteryOpt,
            allowClickWhenGranted = allowClickWhenGranted,
            onLightContainer = onLightContainer,
            onClick = { actions.onClickBattery(state.ignoringBatteryOpt) }
        )
        SelfCheckStatusChip(
            label = "发送通知",
            allowed = state.notificationsAllowed,
            allowClickWhenGranted = allowClickWhenGranted,
            onLightContainer = onLightContainer,
            onClick = { actions.onClickNotifications(state.notificationsAllowed) }
        )
        if (state.isXiaomiDevice) {
            state.showOnLockScreenAllowed?.let { allowed ->
                SelfCheckStatusChip(
                    label = "锁屏显示",
                    allowed = allowed,
                    allowClickWhenGranted = allowClickWhenGranted,
                    onLightContainer = onLightContainer,
                    onClick = actions.onClickLockScreen
                )
            }
            state.backgroundPopupAllowed?.let { allowed ->
                SelfCheckStatusChip(
                    label = "后台弹出界面",
                    allowed = allowed,
                    allowClickWhenGranted = allowClickWhenGranted,
                    onLightContainer = onLightContainer,
                    onClick = actions.onClickBackgroundPopup
                )
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            SelfCheckStatusChip(
                label = "全屏闹钟",
                allowed = state.fullScreenIntentAllowed,
                allowClickWhenGranted = allowClickWhenGranted,
                onLightContainer = onLightContainer,
                onClick = actions.onClickFullScreenAlarm
            )
        }
        state.autoStartAllowed?.let { allowed ->
            SelfCheckStatusChip(
                label = "自启动",
                allowed = allowed,
                allowClickWhenGranted = allowClickWhenGranted,
                onLightContainer = onLightContainer,
                onClick = actions.onClickAutoStart
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OptionalPermissionStatusChips(
    state: HyperOsPermissionHelper.KeepAliveSelfCheckState,
    allowClickWhenGranted: Boolean,
    actions: PermissionChipActions,
    onLightContainer: Boolean = false,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SelfCheckStatusChip(
            label = "精确位置",
            allowed = state.fineLocationAllowed,
            isOptional = true,
            allowClickWhenGranted = allowClickWhenGranted,
            onLightContainer = onLightContainer,
            onClick = { actions.onClickFineLocation(state.fineLocationAllowed) }
        )
        SelfCheckStatusChip(
            label = "相机权限",
            allowed = state.cameraAllowed,
            isOptional = true,
            allowClickWhenGranted = allowClickWhenGranted,
            onLightContainer = onLightContainer,
            onClick = { actions.onClickCamera(state.cameraAllowed) }
        )
        SelfCheckStatusChip(
            label = "读取剪切板",
            allowed = state.clipboardAllowed,
            isOptional = true,
            allowClickWhenGranted = allowClickWhenGranted,
            onLightContainer = onLightContainer,
            onClick = actions.onClickClipboard
        )
    }
}

@Composable
internal fun SelfCheckStatusChip(
    label: String,
    allowed: Boolean,
    isOptional: Boolean = false,
    showIcon: Boolean = true,
    allowClickWhenGranted: Boolean = false,
    onLightContainer: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val status = appStatusColors()
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val (targetFg, targetBg, targetBorder) = if (onLightContainer) {
        when {
            allowed -> Triple(
                Color(0xFF166534),
                Color(0xFF1B8A5A).copy(alpha = 0.16f),
                Color(0xFF1B8A5A).copy(alpha = 0.42f)
            )
            isOptional -> Triple(
                Color(0xFF8A5300),
                Color(0xFFE0A800).copy(alpha = 0.24f),
                Color(0xFFD98200).copy(alpha = 0.48f)
            )
            else -> Triple(
                AlarmCrimson,
                AlarmCrimson.copy(alpha = 0.13f),
                AlarmCrimson.copy(alpha = 0.45f)
            )
        }
    } else {
        val tone = when {
            allowed -> status.success
            isOptional -> status.warning
            else -> status.danger
        }
        Triple(tone.fg, tone.bg, tone.border)
    }
    val fg by animateColorAsState(targetValue = targetFg, animationSpec = colorSpec, label = "permChipFg")
    val bg by animateColorAsState(targetValue = targetBg, animationSpec = colorSpec, label = "permChipBg")
    val borderColor by animateColorAsState(targetValue = targetBorder, animationSpec = colorSpec, label = "permChipBorder")
    val canClick = onClick != null && (!allowed || allowClickWhenGranted)
    Box(
        modifier = Modifier
            .then(
                if (canClick) {
                    Modifier.pressBounceClickable(
                        scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                        onClick = onClick!!
                    )
                } else {
                    Modifier
                }
            )
            .clip(AppShapes.Chip)
            .background(bg, AppShapes.Chip)
            .border(1.dp, borderColor, AppShapes.Chip)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (showIcon) {
                Icon(
                    imageVector = if (allowed) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = label,
                color = fg,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun MetricItem(label: String, value: String, animateChange: Boolean = false) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (animateChange) {
            AnimatedInlineButtonState(stateKey = value) { shownVal ->
                Text(
                    text = shownVal,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        } else {
            Text(
                text = value,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ExamTaskCard(
    exam: ExamTask,
    onOpenExamPage: () -> Unit
) {
    val status = appStatusColors()
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val tone = if (exam.isSubmitted) status.success else status.danger
    val badgeBg by animateColorAsState(tone.bg, colorSpec, label = "examBadgeBg")
    val badgeBorder by animateColorAsState(tone.border, colorSpec, label = "examBadgeBorder")
    val badgeFg by animateColorAsState(tone.fg, colorSpec, label = "examBadgeFg")

    AppCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = exam.courseTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .background(badgeBg, AppShapes.Chip)
                        .border(1.dp, badgeBorder, AppShapes.Chip)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    AnimatedContent(
                        targetState = exam.isSubmitted,
                        transitionSpec = { AppMotion.inlineStateTransform(animMode) },
                        label = "examSubmittedBadge"
                    ) { submitted ->
                        val badgeIcon = if (submitted) Icons.Default.CheckCircle else Icons.Default.NotificationsActive
                        val badgeText = if (submitted) "已提交" else "待立即作答"
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = badgeIcon,
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = badgeText,
                                color = badgeFg,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = exam.title + if (exam.windowText.isNotBlank()) "\n时间：${exam.windowText}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            AppButton(onClick = onOpenExamPage) {
                Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("前往学在浙大考试")
            }
    }
}

@Composable
private fun RollcallTaskCard(
    task: RollcallTask,
    waitingEval: AutoSignWaitEvaluation? = null,
    onClickOpenZhiyun: () -> Unit = {},
    onClickNumberSign: () -> Unit,
    onClickQrImageSign: () -> Unit,
    onClickRadarSign: () -> Unit,
    onClickOpenExam: () -> Unit = {}
) {
    val status = appStatusColors()
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val isWaiting = waitingEval != null && !task.isSigned && task.isOngoing
    val tone = when {
        task.isSigned -> status.success
        isWaiting -> status.warning
        task.needsAction -> status.danger
        else -> status.neutral
    }
    val badgeBg by animateColorAsState(tone.bg, colorSpec, label = "rollcallBadgeBg")
    val badgeBorder by animateColorAsState(tone.border, colorSpec, label = "rollcallBadgeBorder")
    val badgeFg by animateColorAsState(tone.fg, colorSpec, label = "rollcallBadgeFg")
    val shownStatus = task.statusName.ifBlank { task.status }
    val (statusIcon, statusText) = when {
        task.isSigned -> Icons.Default.CheckCircle to "已签到 ($shownStatus)"
        isWaiting -> Icons.Default.HourglassTop to "等待同学签到 (${waitingEval.signedCount}/${waitingEval.requiredSignedCount})"
        task.needsAction -> Icons.Default.NotificationsActive to "待立即签到"
        else -> Icons.Default.StopCircle to "已结束 ($shownStatus)"
    }

    var cachedWaitingBanner by remember { mutableStateOf(waitingEval?.progressBanner.orEmpty()) }
    if (isWaiting) {
        cachedWaitingBanner = waitingEval.progressBanner
    }

    AppCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.courseTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                AppTonalButton(
                    onClick = onClickOpenZhiyun,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInBrowser,
                        contentDescription = "打开智云课堂",
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("智云课堂", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .background(badgeBg, AppShapes.Chip)
                    .border(1.dp, badgeBorder, AppShapes.Chip)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AnimatedContent(
                    targetState = statusIcon to statusText,
                    transitionSpec = { AppMotion.inlineStateTransform(animMode) },
                    label = "rollcallStatusBadgeContent"
                ) { (iconNow, textNow) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = iconNow,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = textNow,
                            color = badgeFg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            ExpandableSection(expanded = isWaiting) {
                val bannerNow = waitingEval?.progressBanner?.takeIf { it.isNotBlank() } ?: cachedWaitingBanner
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.HourglassTop,
                        contentDescription = null,
                        tint = status.warning.fg,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(14.dp)
                    )
                    Text(
                        text = bannerNow,
                        style = MaterialTheme.typography.bodySmall,
                        color = status.warning.fg,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "类型：${task.type.displayName}" +
                    (if (task.teacherName.isNotBlank()) " · ${task.teacherName}" else "") +
                    (if (task.rollcallTime.isNotBlank()) "\n时间：${task.rollcallTime}" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            ExpandableSection(expanded = !task.isSigned && task.isOngoing) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (task.type) {
                        RollcallType.NUMBER -> {
                            AppButton(onClick = onClickNumberSign) {
                                Text("输入4位数字码签到")
                            }
                        }
                        RollcallType.QR -> {
                            AppButton(onClick = onClickQrImageSign) {
                                Text("选二维码图片秒签")
                            }
                        }
                        RollcallType.EXAM -> {
                            AppButton(onClick = onClickOpenExam) {
                                Text("前往学在浙大考试")
                            }
                        }
                        else -> {
                            AppButton(onClick = onClickRadarSign) {
                                Text(if (isWaiting) "跳过等待 · 立即签到" else "立即定位签到")
                            }
                        }
                    }
                }
            }
    }
}

@Composable
internal fun NumberManualInputDialog(
    task: RollcallTask,
    onOpenZhiyun: () -> Unit,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    var slots by remember(task.rollcallId) { mutableStateOf(List(4) { "" }) }
    var activeSlot by remember(task.rollcallId) { mutableIntStateOf(0) }
    val allFilled = slots.all { it.length == 1 }

    fun tapDigit(d: String) {
        val idx = activeSlot.coerceIn(0, 3)
        val next = slots.toMutableList()
        next[idx] = d
        slots = next
        val nextEmpty = (idx + 1..3).firstOrNull { next[it].isEmpty() }
            ?: (0 until idx).firstOrNull { next[it].isEmpty() }
        activeSlot = nextEmpty ?: (idx + 1).coerceAtMost(3)
    }

    fun tapBackspace() {
        val idx = activeSlot.coerceIn(0, 3)
        val next = slots.toMutableList()
        if (next[idx].isNotEmpty()) {
            next[idx] = ""
            slots = next
        } else if (idx > 0) {
            next[idx - 1] = ""
            slots = next
            activeSlot = idx - 1
        }
    }

    AppModalDialog(
        title = "数字签到：${task.courseTitle}",
        onDismiss = onDismiss,
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppOutlinedButton(
                    onClick = onOpenZhiyun,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("智云课堂", fontSize = 12.sp)
                }
                AppButton(
                    onClick = { onConfirm(slots.joinToString("")) },
                    enabled = allFilled
                ) {
                    Text("立即签到")
                }
            }
        }
    ) {
        Text(
            text = "点击任意框位可选择并修改对应位数字",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (i in 0..3) {
                val isSelected = activeSlot == i
                val digit = slots[i]
                val boxBg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else appSubCardColor(),
                    animationSpec = colorSpec,
                    label = "dlgOtpBg_$i"
                )
                val boxBorder by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else if (digit.isNotEmpty()) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    } else {
                        appSubtleBorderColor()
                    },
                    animationSpec = colorSpec,
                    label = "dlgOtpBorder_$i"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .pressBounceClickable(
                            scaleDown = AppMotion.PRESS_SCALE_BUTTON,
                            onClick = { activeSlot = i }
                        )
                        .clip(AppShapes.SubCard)
                        .background(boxBg)
                        .border(if (isSelected) 1.8.dp else 1.dp, boxBorder, AppShapes.SubCard),
                    contentAlignment = Alignment.Center
                ) {
                    if (digit.isNotEmpty()) {
                        Text(
                            text = digit,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (isSelected) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .height(20.dp)
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(1.dp))
                        )
                    } else {
                        Text(
                            text = "•",
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        val padRows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9")
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            padRows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    row.forEach { d ->
                        AppTonalButton(
                            onClick = { tapDigit(d) },
                            contentPadding = PaddingValues(0.dp),
                            shape = AppShapes.SubCard,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        ) {
                            Text(d, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AppOutlinedButton(
                    onClick = {
                        slots = List(4) { "" }
                        activeSlot = 0
                    },
                    contentPadding = PaddingValues(0.dp),
                    shape = AppShapes.SubCard,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Text("清空", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                AppTonalButton(
                    onClick = { tapDigit("0") },
                    contentPadding = PaddingValues(0.dp),
                    shape = AppShapes.SubCard,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Text("0", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                AppOutlinedButton(
                    onClick = { tapBackspace() },
                    contentPadding = PaddingValues(0.dp),
                    shape = AppShapes.SubCard,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "退格", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppleWheelNumberPicker(
    value: Int,
    count: Int,
    step: Int = 1,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val animMode = LocalAppAnimationMode.current
    val haptic = LocalHapticFeedback.current
    val safeStep = step.coerceAtLeast(1)
    val clampedIndex = (value / safeStep).coerceIn(0, count - 1)
    val currentIndex by rememberUpdatedState(clampedIndex)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    val itemHeight = 36.dp
    val cycles = 400
    val virtualCount = count * cycles
    val initialIndex = remember(count) { (cycles / 2) * count + clampedIndex }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    val centeredVirtualIndex by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) {
                listState.firstVisibleItemIndex
            } else {
                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                visible.minByOrNull { abs((it.offset + it.size / 2) - center) }?.index
                    ?: listState.firstVisibleItemIndex
            }
        }
    }

    // 仅由真实手势拖动触发提交，彻底避免快捷预设连续切换取消程序动画时产生误回调竞态
    var pendingUserDragCommit by remember { mutableStateOf(false) }
    var settleSyncNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                pendingUserDragCommit = true
            }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { centeredVirtualIndex }
            .distinctUntilChanged()
            .collect {
                if (listState.isScrollInProgress && pendingUserDragCommit) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to centeredVirtualIndex }
            .distinctUntilChanged()
            .collect { (scrolling, virtualIdx) ->
                if (!scrolling && pendingUserDragCommit) {
                    pendingUserDragCommit = false
                    val settledIdx = ((virtualIdx % count) + count) % count
                    if (settledIdx != currentIndex) {
                        currentOnValueChange(settledIdx * safeStep)
                    }
                    settleSyncNonce += 1
                }
            }
    }

    LaunchedEffect(clampedIndex, settleSyncNonce) {
        if (pendingUserDragCommit) return@LaunchedEffect
        val curVirtual = centeredVirtualIndex
        val curMod = ((curVirtual % count) + count) % count
        if (curMod != clampedIndex) {
            val diff = ((clampedIndex - curMod + count + count / 2) % count) - count / 2
            val targetIdx = (curVirtual + diff).coerceIn(count, virtualCount - count - 1)
            if (animMode == AppAnimationMode.NONE) {
                listState.scrollToItem(targetIdx)
            } else {
                listState.animateScrollToItem(targetIdx)
            }
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = itemHeight),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.height(itemHeight * 3)
    ) {
        items(count = virtualCount, key = { it }) { virtualIndex ->
            val slotIdx = ((virtualIndex % count) + count) % count
            val displayVal = slotIdx * safeStep
            val distanceFromCenter by remember {
                derivedStateOf {
                    val info = listState.layoutInfo
                    val itemInfo = info.visibleItemsInfo.firstOrNull { it.index == virtualIndex }
                    if (itemInfo == null || itemInfo.size <= 0) {
                        1f
                    } else {
                        val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                        val itemCenter = itemInfo.offset + itemInfo.size / 2f
                        (abs(itemCenter - viewportCenter) / itemInfo.size.toFloat()).coerceIn(0f, 1.5f)
                    }
                }
            }
            val isCentered = distanceFromCenter < 0.35f
            val scale = (1f - 0.18f * distanceFromCenter.coerceAtMost(1f)).coerceIn(0.8f, 1f)
            val alpha = (1f - 0.66f * distanceFromCenter.coerceAtMost(1f)).coerceIn(0.28f, 1f)

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (virtualIndex != centeredVirtualIndex) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            pendingUserDragCommit = false
                            currentOnValueChange(displayVal)
                        }
                    }
            ) {
                Text(
                    text = "%02d".format(displayVal),
                    fontSize = 19.sp,
                    fontWeight = if (isCentered) FontWeight.Bold else FontWeight.Medium,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    color = if (isCentered) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    }
                )
            }
        }
    }
}

@Composable
private fun AppleTimeWheelCard(
    title: String,
    hour: Int,
    minute: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val highlightBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.11f)
    val highlightBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(AppShapes.SubCard)
            .background(appSubCardColor())
            .border(1.dp, appSubtleBorderColor(), AppShapes.SubCard)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(
            text = title,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(108.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(highlightBg)
                    .border(1.dp, highlightBorder, RoundedCornerShape(8.dp))
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppleWheelNumberPicker(
                    value = hour,
                    count = 24,
                    step = 1,
                    onValueChange = onHourChange,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = ":",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 1.dp)
                )
                AppleWheelNumberPicker(
                    value = minute,
                    count = 12,
                    step = CustomPollingWindow.WHEEL_MINUTE_STEP,
                    onValueChange = onMinuteChange,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CustomPollingWindowDialog(
    initial: CustomPollingWindow?,
    today: LocalDate,
    onConfirm: (CustomPollingWindow) -> Unit,
    onDismiss: () -> Unit
) {
    var labelInput by remember(initial?.id) { mutableStateOf(initial?.label.orEmpty()) }
    var isOneTime by remember(initial?.id) { mutableStateOf(initial?.isOneTime ?: false) }
    var selectedDays by remember(initial?.id) {
        mutableStateOf(
            if (initial != null && !initial.isOneTime && initial.daysOfWeek.isNotEmpty()) {
                initial.daysOfWeek.toSet()
            } else {
                setOf(today.dayOfWeek.value)
            }
        )
    }
    var oneTimeDateText by remember(initial?.id) {
        mutableStateOf(initial?.oneTimeDateIso?.ifBlank { today.toString() } ?: today.toString())
    }
    val initialRange = remember(initial?.id) {
        CustomPollingWindow.adjustTimeRangeOnStartChanged(
            newStartMinute = initial?.startMinuteOfDay ?: (18 * 60 + 50),
            currentEndMinute = initial?.endMinuteOfDay ?: (21 * 60 + 15)
        )
    }
    var startMinute by remember(initial?.id) { mutableIntStateOf(initialRange.first) }
    var endMinute by remember(initial?.id) { mutableIntStateOf(initialRange.second) }
    var followCalendar by remember(initial?.id) {
        mutableStateOf(initial?.takeIf { !it.isOneTime }?.followCalendarAdjustment ?: true)
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun updateStart(nextStartMin: Int) {
        val (s, e) = CustomPollingWindow.adjustTimeRangeOnStartChanged(
            newStartMinute = nextStartMin,
            currentEndMinute = endMinute
        )
        startMinute = s
        endMinute = e
    }

    fun updateEnd(nextEndMin: Int) {
        val (s, e) = CustomPollingWindow.adjustTimeRangeOnEndChanged(
            currentStartMinute = startMinute,
            newEndMinute = nextEndMin
        )
        startMinute = s
        endMinute = e
    }

    fun applyQuickRange(startMin: Int, endMin: Int) {
        val (s, e) = CustomPollingWindow.adjustTimeRangeOnStartChanged(startMin, endMin)
        startMinute = s
        endMinute = e
    }

    val durationMin = (endMinute - startMinute).coerceAtLeast(1)
    val durationLabel = if (durationMin >= 60) {
        val h = durationMin / 60
        val m = durationMin % 60
        if (m == 0) "${h}小时" else "${h}小时${m}分"
    } else {
        "${durationMin}分钟"
    }

    val status = appStatusColors()
    AppModalDialog(
        title = if (initial == null) "新增自定义轮询时段" else "编辑自定义轮询时段",
        onDismiss = onDismiss,
        actions = {
            AppButton(
                onClick = {
                    val parsedDate = if (isOneTime) {
                        runCatching { LocalDate.parse(oneTimeDateText.trim()) }.getOrNull()
                    } else {
                        null
                    }
                    if (isOneTime && parsedDate == null) {
                        errorMsg = "日期格式需为 YYYY-MM-DD（如 ${today}）"
                        return@AppButton
                    }
                    if (!isOneTime && selectedDays.isEmpty()) {
                        errorMsg = "请至少选择一周内的某一天"
                        return@AppButton
                    }
                    val result = CustomPollingWindow(
                        id = initial?.id ?: "cw_${UUID.randomUUID().toString().take(8)}",
                        label = labelInput.trim(),
                        daysOfWeek = if (isOneTime) emptyList() else selectedDays.sorted(),
                        startMinuteOfDay = startMinute,
                        endMinuteOfDay = endMinute,
                        followCalendarAdjustment = if (isOneTime) false else followCalendar,
                        isOneTime = isOneTime,
                        oneTimeDateIso = parsedDate?.toString().orEmpty(),
                        enabled = initial?.enabled ?: true
                    ).sanitized() ?: return@AppButton
                    onConfirm(result)
                }
            ) {
                Text("保存", fontWeight = FontWeight.Bold)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = labelInput,
                onValueChange = { labelInput = it.take(24) },
                label = { Text("名称备注（可选）") },
                placeholder = { Text("如：补课 / 实验课 / 晚间讲座") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .trackImeFocusGain()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppSelectChip(
                    label = "每周重复",
                    selected = !isOneTime,
                    onClick = {
                        isOneTime = false
                        errorMsg = null
                    },
                    modifier = Modifier.weight(1f)
                )
                AppSelectChip(
                    label = "一次性时段",
                    selected = isOneTime,
                    onClick = {
                        isOneTime = true
                        errorMsg = null
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            if (!isOneTime) {
                Text(
                    text = "选择每周轮询日（可多选）",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val shortNames = listOf("一", "二", "三", "四", "五", "六", "日")
                    (1..7).forEach { dow ->
                        val picked = dow in selectedDays
                        AppSelectChip(
                            label = shortNames[dow - 1],
                            selected = picked,
                            fontSize = 12.sp,
                            verticalPadding = 6.dp,
                            onClick = {
                                selectedDays = if (picked) selectedDays - dow else selectedDays + dow
                                errorMsg = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0L to "今天", 1L to "明天", 2L to "后天").forEach { (delta, lbl) ->
                        val dStr = today.plusDays(delta).toString()
                        AppSelectChip(
                            label = lbl,
                            selected = oneTimeDateText.trim() == dStr,
                            fontSize = 11.5.sp,
                            verticalPadding = 6.dp,
                            onClick = {
                                oneTimeDateText = dStr
                                errorMsg = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = oneTimeDateText,
                    onValueChange = {
                        oneTimeDateText = it.take(10)
                        errorMsg = null
                    },
                    label = { Text("指定日期 (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .trackImeFocusGain()
                )
            }

            val pollStartMin = (startMinute - ZjuBellSchedule.DEFAULT_BUFFER_MINUTES).coerceAtLeast(0)
            val pollEndMin = (endMinute + ZjuBellSchedule.DEFAULT_BUFFER_MINUTES)
                .coerceAtMost(CustomPollingWindow.MAX_END_MINUTE)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "起止时间",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${ZjuBellSchedule.formatMinuteOfDay(startMinute)} ~ ${ZjuBellSchedule.formatMinuteOfDay(endMinute)}（$durationLabel）",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "实际巡检 ${ZjuBellSchedule.formatMinuteOfDay(pollStartMin)} ~ ${ZjuBellSchedule.formatMinuteOfDay(pollEndMin)}（前后各 ±5 分钟）",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    "上午①" to (8 * 60 to 9 * 60 + 35),
                    "上午②" to (10 * 60 to 12 * 60 + 25),
                    "下午①" to (13 * 60 + 25 to 15 * 60 + 50),
                    "下午②" to (16 * 60 + 15 to 17 * 60 + 50),
                    "晚课" to (18 * 60 + 50 to 21 * 60 + 15)
                ).forEach { (title, range) ->
                    AppSelectChip(
                        label = title,
                        selected = startMinute == range.first && endMinute == range.second,
                        fontSize = 10.5.sp,
                        horizontalPadding = 2.dp,
                        verticalPadding = 5.dp,
                        onClick = { applyQuickRange(range.first, range.second) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppleTimeWheelCard(
                    title = "开始时间",
                    hour = startMinute / 60,
                    minute = startMinute % 60,
                    onHourChange = { h -> updateStart(h * 60 + (startMinute % 60)) },
                    onMinuteChange = { m -> updateStart((startMinute / 60) * 60 + m) },
                    modifier = Modifier.weight(1f)
                )
                AppleTimeWheelCard(
                    title = "结束时间",
                    hour = endMinute / 60,
                    minute = endMinute % 60,
                    onHourChange = { h -> updateEnd(h * 60 + (endMinute % 60)) },
                    onMinuteChange = { m -> updateEnd((endMinute / 60) * 60 + m) },
                    modifier = Modifier.weight(1f)
                )
            }

            ExpandableSection(expanded = !isOneTime) {
                SettingSwitchRow(
                    title = "参与校历调休",
                    subtitle = "遇校历放假自动跳过，遇调休对调跟随目标日",
                    checked = followCalendar,
                    verticalPadding = AppSpacing.SwitchRowSingleLineVertical,
                    onCheckedChange = { followCalendar = it }
                )
            }

            errorMsg?.let { err ->
                Text(
                    text = err,
                    fontSize = 11.5.sp,
                    color = status.danger.fg,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
