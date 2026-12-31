package io.github.genzju.tronalarm.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.model.CampusLocationPreset
import io.github.genzju.tronalarm.data.model.ExamTask
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.model.RollcallType
import io.github.genzju.tronalarm.data.model.ZjuCampusPresets
import io.github.genzju.tronalarm.data.qr.QrImageDecoder
import io.github.genzju.tronalarm.ui.components.AppButton
import io.github.genzju.tronalarm.ui.components.AppOutlinedButton
import io.github.genzju.tronalarm.ui.components.AppTonalButton
import io.github.genzju.tronalarm.ui.components.CameraQrScannerDialog
import io.github.genzju.tronalarm.ui.theme.AlarmCrimson
import io.github.genzju.tronalarm.ui.theme.AnimatedInlineState
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.AppSpacing
import io.github.genzju.tronalarm.ui.theme.ExpandableSection
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.SuccessGreen
import io.github.genzju.tronalarm.ui.theme.ZjuAlarmTheme
import io.github.genzju.tronalarm.ui.theme.ZjuBlue
import io.github.genzju.tronalarm.ui.theme.appSubCardColor
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor
import io.github.genzju.tronalarm.ui.theme.pressBounceClickable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 锁屏全面屏紧急签到闹钟面板
 */
class AlarmActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        enableShowOverLockScreen()

        val app = application as ZjuRollcallApp
        if (intent?.getBooleanExtra(EXTRA_MUTE_ON_OPEN, false) == true) {
            app.alarmController.muteRingingKeepTask()
        }

        setContent {
            val config by app.prefsStore.configFlow.collectAsState()
            ZjuAlarmTheme(
                themeMode = config.themeMode,
                animationMode = config.animationMode
            ) {
                val alarmState by app.alarmController.activeAlarmFlow.collectAsState()
                val pendingAlarms by app.alarmController.pendingAlarmsFlow.collectAsState()
                val presetOverrides by app.prefsStore.presetOverridesFlow.collectAsState()
                LaunchedEffect(alarmState) {
                    if (alarmState == null) {
                        finish()
                    }
                }
                val active = alarmState ?: return@ZjuAlarmTheme
                val selectedCampus = ZjuCampusPresets.normalizeCampus(
                    config.selectedCampus,
                    fallbackPresetId = config.defaultPresetId,
                    customCampusName = config.customCampusName
                )
                val sortedPresets = ZjuCampusPresets.allWithOverrides(presetOverrides)
                    .sortedBy { if (it.campus == selectedCampus) 0 else 1 }
                AlarmEmergencyScreen(
                    app = app,
                    task = active.task,
                    reason = active.reason,
                    isRinging = active.isRinging,
                    pendingAlarms = pendingAlarms,
                    activeQueueKey = active.queueKey,
                    effectivePresets = sortedPresets,
                    onSelectAlarm = { id, type -> app.alarmController.selectPendingAlarm(id, type) },
                    onMuteOnly = { app.alarmController.muteRingingKeepTask() },
                    onDismissCurrent = {
                        if (pendingAlarms.size > 1) {
                            app.alarmController.dismissAlarmForTask(
                                rollcallId = active.task.rollcallId,
                                type = active.task.type,
                                muteRemaining = true
                            )
                        } else {
                            app.alarmController.dismissAlarm()
                            finish()
                        }
                    },
                    onDismissAllAndClose = {
                        app.alarmController.dismissAlarm()
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_MUTE_ON_OPEN, false)) {
            (application as ZjuRollcallApp).alarmController.muteRingingKeepTask()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            (application as ZjuRollcallApp).alarmController.muteRingingKeepTask()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            val controller = (application as ZjuRollcallApp).alarmController
            if (controller.pendingAlarmsFlow.value.size > 1) {
                controller.muteRingingKeepTask()
            } else {
                controller.dismissAlarm()
            }
        }
        super.onDestroy()
    }

    private fun enableShowOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        const val EXTRA_MUTE_ON_OPEN = "mute_on_open"
    }
}

@Composable
private fun AlarmEmergencyScreen(
    app: ZjuRollcallApp,
    task: RollcallTask,
    reason: String,
    isRinging: Boolean,
    pendingAlarms: List<io.github.genzju.tronalarm.alarm.PhoneAlarmController.ActiveAlarmState>,
    activeQueueKey: String,
    effectivePresets: List<CampusLocationPreset>,
    onSelectAlarm: (Long, RollcallType) -> Unit,
    onMuteOnly: () -> Unit,
    onDismissCurrent: () -> Unit,
    onDismissAllAndClose: () -> Unit
) {
    BackHandler {
        onDismissCurrent()
    }

    val context = LocalContext.current
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val scope = rememberCoroutineScope()
    var digitSlots by remember(activeQueueKey) { mutableStateOf(List(4) { "" }) }
    var activeSlot by remember(activeQueueKey) { mutableIntStateOf(0) }
    var busy by remember(activeQueueKey) { mutableStateOf(false) }
    var feedback by remember(activeQueueKey) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var cachedFeedback by remember(activeQueueKey) { mutableStateOf<Pair<Boolean, String>?>(null) }
    if (feedback != null) {
        cachedFeedback = feedback
    }
    var showCameraScanner by remember { mutableStateOf(false) }

    val headerCardColor by animateColorAsState(
        targetValue = if (isRinging) AlarmCrimson else ZjuBlue,
        animationSpec = colorSpec,
        label = "alarmHeaderBg"
    )
    // 响铃时左右摇摆；点击「先静音」后平滑阻尼弹簧回正至 0°
    val bellRotation = remember { Animatable(0f) }
    LaunchedEffect(isRinging, animMode) {
        if (animMode == AppAnimationMode.NONE) {
            bellRotation.snapTo(0f)
        } else if (isRinging) {
            val swingSpec = AppMotion.floatSpec(animMode, durationMs = 140)
            while (isActive) {
                bellRotation.animateTo(targetValue = 10f, animationSpec = swingSpec)
                bellRotation.animateTo(targetValue = -10f, animationSpec = swingSpec)
            }
        } else {
            bellRotation.animateTo(
                targetValue = 0f,
                animationSpec = AppMotion.settleSpringSpec(animMode)
            )
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            onMuteOnly()
            busy = true
            scope.launch {
                try {
                    val decoded = QrImageDecoder.decodeFromUri(context, uri)
                    if (decoded.isFailure) {
                        feedback = false to (decoded.exceptionOrNull()?.message ?: "未能识别图片二维码")
                    } else {
                        val (res, _) = app.orchestrator.signWithQrPayload(
                            rawQrContent = decoded.getOrThrow(),
                            preferredRollcallId = task.rollcallId.takeIf { it > 0 }
                        )
                        feedback = res.success to res.message
                    }
                } finally {
                    busy = false
                }
            }
        }
    }

    if (showCameraScanner) {
        CameraQrScannerDialog(
            onQrDetected = { qrRaw ->
                showCameraScanner = false
                onMuteOnly()
                busy = true
                scope.launch {
                    try {
                        val (res, _) = app.orchestrator.signWithQrPayload(
                            rawQrContent = qrRaw,
                            preferredRollcallId = task.rollcallId.takeIf { it > 0 }
                        )
                        feedback = res.success to res.message
                    } finally {
                        busy = false
                    }
                }
            },
            onDismiss = { showCameraScanner = false }
        )
    }

    fun launchAfterKeyguardDismiss(intent: Intent, errorPrefix: String) {
        val launchNow = {
            runCatching {
                context.startActivity(intent)
            }.onFailure { err ->
                feedback = false to "$errorPrefix：${err.message}"
            }
            Unit
        }
        val activity = context as? ComponentActivity
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (activity != null && km != null && km.isKeyguardLocked) {
            runCatching {
                km.requestDismissKeyguard(
                    activity,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() {
                            launchNow()
                        }
                    }
                )
            }.onFailure {
                launchNow()
            }
        } else {
            launchNow()
        }
    }

    fun openZhiyunInApp() {
        onMuteOnly()
        val cleanCourse = task.courseTitle.removePrefix("【演练】").trim()
        val intent = ZhiyunBrowserActivity.createIntent(
            context = context,
            courseTitle = if (task.rollcallId < 0L) "" else cleanCourse,
            teacherName = if (task.rollcallId < 0L) "" else task.teacherName
        )
        launchAfterKeyguardDismiss(intent, "打开智云课堂失败")
    }

    fun onTapDigit(d: String) {
        onMuteOnly()
        val idx = activeSlot.coerceIn(0, 3)
        val updated = digitSlots.toMutableList()
        updated[idx] = d
        digitSlots = updated
        val nextEmpty = (idx + 1..3).firstOrNull { updated[it].isEmpty() }
            ?: (0 until idx).firstOrNull { updated[it].isEmpty() }
        activeSlot = nextEmpty ?: (idx + 1).coerceAtMost(3)
    }

    fun onTapBackspace() {
        val idx = activeSlot.coerceIn(0, 3)
        val updated = digitSlots.toMutableList()
        if (updated[idx].isNotEmpty()) {
            updated[idx] = ""
            digitSlots = updated
        } else if (idx > 0) {
            updated[idx - 1] = ""
            digitSlots = updated
            activeSlot = idx - 1
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF101319)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(AppSpacing.PageContentPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ExpandableSection(expanded = pendingAlarms.size > 1) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "当前共有 ${pendingAlarms.size} 场待处理提醒 · 点击切换",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = AppShapes.Chip,
                            color = Color(0xFF2B2228),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .clip(AppShapes.Chip)
                                .pressBounceClickable(
                                    scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                    onClick = onDismissAllAndClose
                                )
                        ) {
                            Text(
                                text = "全部关闭",
                                color = Color(0xFFFFD6D6),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pendingAlarms.forEachIndexed { idx, item ->
                            val selected = item.queueKey == activeQueueKey
                            val chipBg by animateColorAsState(
                                targetValue = if (selected) Color.White else Color(0xFF1E2433),
                                animationSpec = colorSpec,
                                label = "alarmSwitcherChipBg"
                            )
                            val chipFg by animateColorAsState(
                                targetValue = if (selected) ZjuBlue else Color.White.copy(alpha = 0.88f),
                                animationSpec = colorSpec,
                                label = "alarmSwitcherChipFg"
                            )
                            Surface(
                                shape = AppShapes.Chip,
                                color = chipBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Color.White else Color.White.copy(alpha = 0.22f)
                                ),
                                modifier = Modifier
                                    .clip(AppShapes.Chip)
                                    .pressBounceClickable(
                                        scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                        onClick = { onSelectAlarm(item.task.rollcallId, item.task.type) }
                                    )
                            ) {
                                Text(
                                    text = "${idx + 1}/${pendingAlarms.size} · ${item.task.courseTitle} (${item.task.type.displayName})",
                                    color = chipFg,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = headerCardColor),
                shape = AppShapes.Card,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Alarm,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .size(30.dp)
                                .graphicsLayer {
                                    rotationZ = bellRotation.value
                                    transformOrigin = TransformOrigin(0.5f, 0.15f)
                                }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        val headerTitle = if (isRinging) {
                            "TronAlarm 签到闹钟响铃"
                        } else {
                            "已静音 · 请立即完成签到"
                        }
                        AnimatedInlineState(
                            targetState = headerTitle,
                            smoothSize = true
                        ) { shownTitle ->
                            Text(
                                text = shownTitle,
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = task.courseTitle,
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "类型：${task.type.displayName}" +
                            if (task.teacherName.isNotBlank()) " · 教师：${task.teacherName}" else "",
                        color = Color(0xFFFFE5E5),
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = reason,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    AnimatedInlineState(targetState = isRinging) { ringingNow ->
                        if (ringingNow) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AppButton(
                                    onClick = onMuteOnly,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = AlarmCrimson
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.VolumeOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("先静音", fontWeight = FontWeight.Bold)
                                }
                                AppButton(
                                    onClick = onDismissCurrent,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF1B1F2A),
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (pendingAlarms.size > 1) "关闭本场" else "关闭闹钟",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        } else {
                            AppButton(
                                onClick = onDismissCurrent,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = ZjuBlue
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (pendingAlarms.size > 1) "关闭本场并查看下一场" else "关闭闹钟并返回",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(AppSpacing.CardGap))

            ExpandableSection(expanded = feedback != null) {
                val (ok, msg) = feedback ?: cachedFeedback ?: (false to "")
                val fbBg by animateColorAsState(
                    targetValue = if (ok) SuccessGreen else AlarmCrimson.copy(alpha = 0.88f),
                    animationSpec = colorSpec,
                    label = "alarmFeedbackBg"
                )
                Column {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = fbBg),
                        shape = AppShapes.SubCard,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(AppSpacing.SubCardPadding)
                        )
                    }
                    Spacer(modifier = Modifier.height(AppSpacing.CardGap))
                }
            }

            ExpandableSection(expanded = busy) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            when {
                task.rollcallId < 0L -> {
                    NumberQuickPadCard(
                        slots = digitSlots,
                        activeSlot = activeSlot,
                        onSelectSlot = { activeSlot = it },
                        onDigitTap = ::onTapDigit,
                        onBackspace = ::onTapBackspace,
                        onOpenZhiyun = ::openZhiyunInApp,
                        onSubmit = {
                            if (digitSlots.any { it.isEmpty() }) return@NumberQuickPadCard
                            val code = digitSlots.joinToString("")
                            onMuteOnly()
                            feedback = true to "演练提交成功（4 位码：$code），真实课堂将直连学在浙大秒签"
                        }
                    )
                }

                task.type == RollcallType.NUMBER -> {
                    NumberQuickPadCard(
                        slots = digitSlots,
                        activeSlot = activeSlot,
                        onSelectSlot = { activeSlot = it },
                        onDigitTap = ::onTapDigit,
                        onBackspace = ::onTapBackspace,
                        onOpenZhiyun = ::openZhiyunInApp,
                        onSubmit = {
                            if (digitSlots.any { it.isEmpty() } || busy) return@NumberQuickPadCard
                            val code = digitSlots.joinToString("")
                            onMuteOnly()
                            busy = true
                            scope.launch {
                                try {
                                    val res = app.orchestrator.manualSignNumber(
                                        rollcallId = task.rollcallId,
                                        courseTitle = task.courseTitle,
                                        code = code,
                                        courseId = task.courseId
                                    )
                                    feedback = res.success to res.message
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    )
                }

                task.type == RollcallType.QR -> {
                    QrEmergencyActionsCard(
                        onPickImage = { imagePickerLauncher.launch("image/*") },
                        onOpenCamera = {
                            onMuteOnly()
                            showCameraScanner = true
                        }
                    )
                }

                task.type == RollcallType.EXAM -> {
                    ExamEmergencyCard(
                        task = task,
                        onOpenExamPage = {
                            onMuteOnly()
                            val baseUrl = app.prefsStore.configFlow.value.baseUrl
                            val url = ExamTask.buildExamWebUrl(baseUrl, task.courseId, task.examId)
                            val intent = InAppWebViewerActivity.createIntent(
                                context = context,
                                url = url,
                                title = "课程考试 · ${task.courseTitle}",
                                syncZjuSession = true
                            )
                            launchAfterKeyguardDismiss(intent, "打开考试页面失败")
                        }
                    )
                }

                else -> {
                    RadarEmergencyRetryCard(
                        presets = effectivePresets,
                        onAutoCampusScanRetry = {
                            onMuteOnly()
                            busy = true
                            scope.launch {
                                try {
                                    val res = app.orchestrator.manualSignRadarOrNormal(task = task)
                                    feedback = res.success to res.message
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        onSelectPresetAndRetry = { lat, lng, label ->
                            onMuteOnly()
                            busy = true
                            scope.launch {
                                try {
                                    val res = app.orchestrator.manualSignRadarOrNormal(
                                        task = task,
                                        overrideLat = lat,
                                        overrideLng = lng
                                    )
                                    feedback = res.success to "[$label] ${res.message}"
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun NumberQuickPadCard(
    slots: List<String>,
    activeSlot: Int,
    onSelectSlot: (Int) -> Unit,
    onDigitTap: (String) -> Unit,
    onBackspace: () -> Unit,
    onOpenZhiyun: () -> Unit,
    onSubmit: () -> Unit
) {
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val allFilled = slots.size == 4 && slots.all { it.length == 1 }

    Card(
        shape = AppShapes.Card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "输入课堂 4 位数字签到码",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                AppOutlinedButton(
                    onClick = onOpenZhiyun,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("智云课堂", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))

            // 4 个独立数字输入框：支持点击任意框直接定位并修改/删除对应位
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (i in 0..3) {
                    val isSelected = activeSlot == i
                    val digit = slots.getOrNull(i).orEmpty()
                    val boxBg by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            appSubCardColor()
                        },
                        animationSpec = colorSpec,
                        label = "otpSlotBg_$i"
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
                        label = "otpSlotBorder_$i"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp)
                            .pressBounceClickable(
                                scaleDown = AppMotion.PRESS_SCALE_BUTTON,
                                onClick = { onSelectSlot(i) }
                            )
                            .clip(AppShapes.SubCard)
                            .background(boxBg)
                            .border(if (isSelected) 2.dp else 1.dp, boxBorder, AppShapes.SubCard),
                        contentAlignment = Alignment.Center
                    ) {
                        if (digit.isNotEmpty()) {
                            Text(
                                text = digit,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(24.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(1.dp))
                            )
                        } else {
                            Text(
                                text = "•",
                                fontSize = 20.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9")
            )
            for (row in rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    for (d in row) {
                        AppTonalButton(
                            onClick = { onDigitTap(d) },
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(d, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppOutlinedButton(
                    onClick = onBackspace,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "退格")
                }
                AppTonalButton(
                    onClick = { onDigitTap("0") },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("0", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                AppButton(
                    onClick = onSubmit,
                    enabled = allFilled,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("秒签", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun QrEmergencyActionsCard(
    onPickImage: () -> Unit,
    onOpenCamera: () -> Unit
) {
    Card(
        shape = AppShapes.Card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "动态二维码极速代签（15秒刷新窗口）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            AppButton(
                onClick = onPickImage,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(Icons.Default.Image, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("从相册选择刚保存的二维码图片秒签", fontWeight = FontWeight.Bold)
            }
            AppTonalButton(
                onClick = onOpenCamera,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("打开相机对准屏幕实时扫码")
            }
        }
    }
}

@Composable
private fun ExamEmergencyCard(
    task: RollcallTask,
    onOpenExamPage: () -> Unit
) {
    Card(
        shape = AppShapes.Card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "课程考试 / 随堂测试提醒",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "考试：${task.title}" + if (task.rollcallTime.isNotBlank()) "\n时间：${task.rollcallTime}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AppButton(
                onClick = onOpenExamPage,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("前往学在浙大参加考试 / 测试", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RadarEmergencyRetryCard(
    presets: List<CampusLocationPreset>,
    onAutoCampusScanRetry: () -> Unit,
    onSelectPresetAndRetry: (Double, Double, String) -> Unit
) {
    Card(
        shape = AppShapes.Card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "雷达定位补签（支持校区预设扫描）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            AppButton(
                onClick = onAutoCampusScanRetry,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("一键扫描所选校区定位点并签到", fontWeight = FontWeight.Bold)
            }
            presets.forEach { preset ->
                AppTonalButton(
                    onClick = {
                        onSelectPresetAndRetry(preset.latitude, preset.longitude, preset.fullName)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(preset.fullName)
                }
            }
        }
    }
}
