package io.github.genzju.tronalarm.ui

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.model.AccountDotStatus
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.model.AppConfig
import io.github.genzju.tronalarm.data.model.CampusLocationPreset
import io.github.genzju.tronalarm.data.model.CourseBrief
import io.github.genzju.tronalarm.data.model.CourseLocationBinding
import io.github.genzju.tronalarm.data.model.PollingScheduleMode
import io.github.genzju.tronalarm.data.model.PresetCoordinateOverride
import io.github.genzju.tronalarm.data.model.SavedAccountSummary
import io.github.genzju.tronalarm.data.model.SavedCustomLocation
import io.github.genzju.tronalarm.data.model.ZjuCampusPresets
import io.github.genzju.tronalarm.data.storage.SecurePrefsStore
import io.github.genzju.tronalarm.ui.components.AppButton
import io.github.genzju.tronalarm.ui.components.AppIconButton
import io.github.genzju.tronalarm.ui.components.AppOutlinedButton
import io.github.genzju.tronalarm.ui.components.AppTextButton
import io.github.genzju.tronalarm.ui.components.AppTonalButton
import io.github.genzju.tronalarm.ui.components.LocationCaptureHelper
import io.github.genzju.tronalarm.ui.components.MapCoordinatePickerDialog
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
import io.github.genzju.tronalarm.ui.theme.rememberPressBounceScaleState
import io.github.genzju.tronalarm.util.DiagnosticLogExporter
import io.github.genzju.tronalarm.util.GeoCoordinateMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.roundToInt

@Composable
internal fun ZjuAndLocationTab(
    app: ZjuRollcallApp,
    config: AppConfig,
    presetOverrides: Map<String, PresetCoordinateOverride>,
    courseBindings: List<CourseLocationBinding>,
    excludedPollingCourses: Set<String>,
    savedAccounts: List<SavedAccountSummary>,
    activeAccountId: String,
    externalAuthBanner: Pair<Boolean, String>?,
    onClearExternalBanner: () -> Unit,
    onOpenWebLogin: (clearCookiesFirst: Boolean) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val status = appStatusColors()

    val activeAccount = savedAccounts.firstOrNull { it.accountId == activeAccountId }
    val isLoggedIn = activeAccount != null &&
        (activeAccount.hasSavedCookies || (activeAccount.studentId.isNotBlank() && activeAccount.hasSavedPassword))
    var loginFormExpanded by remember { mutableStateOf(!isLoggedIn) }
    var studentIdInput by remember { mutableStateOf(if (isLoggedIn) "" else config.studentId) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var authBusy by remember { mutableStateOf(false) }
    var switchAccountBusy by remember { mutableStateOf(false) }
    var deletingAccountTarget by remember { mutableStateOf<SavedAccountSummary?>(null) }
    var authInlineStatus by remember { mutableStateOf<Pair<Boolean?, String>?>(null) }
    var authStatusResetJob by remember { mutableStateOf<Job?>(null) }
    var tempStatusBanner by remember { mutableStateOf<Pair<Boolean?, String>?>(null) }
    var tempStatusJob by remember { mutableStateOf<Job?>(null) }
    var blinkingGreenAccountIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var blinkAnimJob by remember { mutableStateOf<Job?>(null) }
    var defaultLocationExpanded by remember { mutableStateOf(false) }
    var customCampusDialogVisible by remember { mutableStateOf(false) }
    var pendingRadarExportJson by remember { mutableStateOf<String?>(null) }

    val radarExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingRadarExportJson
        pendingRadarExportJson = null
        if (uri != null && json != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    DiagnosticLogExporter.writeToUri(context, uri, json)
                }
                res.fold(
                    onSuccess = { onShowMessage("雷达定位设置已导出") },
                    onFailure = { onShowMessage("导出失败：${it.message}") }
                )
            }
        }
    }

    val radarImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val readRes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: throw IllegalStateException("无法读取所选文件")
                    }
                }
                readRes.fold(
                    onSuccess = { raw ->
                        val importRes = app.prefsStore.importRadarLocationSettingsJson(raw)
                        importRes.fold(
                            onSuccess = { summary ->
                                onShowMessage(
                                    "已导入定位设置（${summary.customLocationCount} 个自定义坐标、${summary.courseBindingCount} 门课程绑定）"
                                )
                            },
                            onFailure = { err -> onShowMessage(err.message ?: "导入失败") }
                        )
                    },
                    onFailure = { err -> onShowMessage("读取文件失败：${err.message}") }
                )
            }
        }
    }

    fun showTransientNoActiveAccountStatus(initialMsg: String) {
        authStatusResetJob?.cancel()
        authInlineStatus = false to initialMsg
        authStatusResetJob = scope.launch {
            delay(3000L)
            if (app.prefsStore.activeAccountIdFlow.value.isBlank() &&
                authInlineStatus?.second == initialMsg
            ) {
                authInlineStatus = false to "当前未选择活跃账号"
            }
        }
    }

    LaunchedEffect(Unit) {
        app.tronClient.onlineCheckEventsFlow.collect { report ->
            val otherAliveIds = report.results
                .filter { !it.isActiveAccount && it.alive }
                .map { it.accountId }
                .toSet()
            if (otherAliveIds.isNotEmpty()) {
                blinkAnimJob?.cancel()
                blinkAnimJob = launch {
                    // 灰 -> 绿 -> 灰 -> 绿 -> 灰 -> 绿 -> 灰 快速闪烁三下（每段 100ms）
                    repeat(3) { idx ->
                        blinkingGreenAccountIds = otherAliveIds
                        delay(100L)
                        blinkingGreenAccountIds = emptySet()
                        if (idx < 2) {
                            delay(100L)
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(isLoggedIn) {
        if (!isLoggedIn) {
            loginFormExpanded = true
        }
    }

    fun triggerOnlineStatusCheck() {
        focusManager.clearFocus()
        val reqAccountId = app.prefsStore.activeAccountIdFlow.value
        val hasAnySavedAccount = app.prefsStore.savedAccountsFlow.value.isNotEmpty()
        tempStatusJob?.cancel()
        tempStatusBanner = null to "检测中..."
        tempStatusJob = scope.launch {
            try {
                if (!hasAnySavedAccount) {
                    delay(100L)
                    tempStatusBanner = false to "当前尚未登录账号，请先登录"
                    delay(5000L)
                    tempStatusBanner = null
                    return@launch
                }
                val startMs = System.currentTimeMillis()
                val report = withTimeoutOrNull(18_000L) {
                    app.tronClient.checkAllSavedAccountsOnlineStatus()
                }
                val elapsed = System.currentTimeMillis() - startMs
                if (elapsed < 100L) {
                    delay(100L - elapsed)
                }
                if (app.prefsStore.activeAccountIdFlow.value != reqAccountId) {
                    tempStatusBanner = null
                    return@launch
                }
                if (report == null) {
                    tempStatusBanner = false to "检测超时，请检查网络后重试"
                } else if (reqAccountId.isBlank()) {
                    val aliveCount = report.results.count { it.alive }
                    tempStatusBanner = false to "当前未选择活跃账号（其他账号：$aliveCount/${report.results.size} 有效）"
                } else if (report.activeAlive) {
                    tempStatusBanner = true to "学在浙大 Session 在线有效"
                } else if (report.activeNetworkError) {
                    tempStatusBanner = false to "网络连接异常，请稍后重试"
                } else {
                    tempStatusBanner = false to "当前会话未生效或已过期，请点击登录"
                }
                val displayDurationMs = if (report != null && reqAccountId.isNotBlank() && report.activeAlive) {
                    3000L
                } else {
                    5000L
                }
                delay(displayDurationMs)
                tempStatusBanner = null
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                tempStatusBanner = false to "检测异常，请重试"
                delay(5000L)
                tempStatusBanner = null
            }
        }
    }

    var loadedCourses by remember { mutableStateOf<List<CourseBrief>>(emptyList()) }
    var courseSyncBusy by remember { mutableStateOf(false) }
    var courseSyncButtonFeedback by remember { mutableStateOf<String?>(null) }
    var courseSyncFeedbackJob by remember { mutableStateOf<Job?>(null) }
    var bindingCourseTarget by remember { mutableStateOf<CourseBrief?>(null) }
    val studentIdTickVisible = remember(studentIdInput) {
        DiagnosticLogExporter.isRecognizedZjuStudentId(studentIdInput)
    }
    var freshlyLoggedInAccountId by remember { mutableStateOf<String?>(null) }
    var freshLoginPulseJob by remember { mutableStateOf<Job?>(null) }
    fun triggerFreshLoginPulse(accountId: String) {
        if (accountId.isBlank()) return
        freshLoginPulseJob?.cancel()
        freshlyLoggedInAccountId = accountId
        freshLoginPulseJob = scope.launch {
            delay(600L)
            freshlyLoggedInAccountId = null
        }
    }

    fun performAccountSwitch(
        targetAccountId: String,
        loadingText: String
    ) {
        if (switchAccountBusy || authBusy) return
        focusManager.clearFocus()
        switchAccountBusy = true
        authStatusResetJob?.cancel()
        tempStatusJob?.cancel()
        tempStatusBanner = null to loadingText
        tempStatusJob = scope.launch {
            val prevActiveId = app.prefsStore.activeAccountIdFlow.value
            val res = try {
                app.tronClient.switchToSavedAccount(targetAccountId)
            } finally {
                switchAccountBusy = false
            }
            val activeChanged = app.prefsStore.activeAccountIdFlow.value != prevActiveId
            if (res.isSuccess || activeChanged) {
                loadedCourses = emptyList()
                app.orchestrator.resetForAccountSwitch()
            }
            res.fold(
                onSuccess = { msg ->
                    studentIdInput = ""
                    passwordInput = ""
                    passwordVisible = false
                    loginFormExpanded = false
                    authInlineStatus = null
                    tempStatusBanner = true to msg
                    app.orchestrator.pollOnce()
                    delay(3500L)
                    tempStatusBanner = null
                },
                onFailure = { err ->
                    val errText = err.message ?: "切换账号失败"
                    loginFormExpanded = true
                    tempStatusBanner = null
                    authInlineStatus = false to errText
                }
            )
        }
    }

    LaunchedEffect(externalAuthBanner) {
        if (externalAuthBanner?.first == true) {
            authStatusResetJob?.cancel()
            studentIdInput = ""
            passwordInput = ""
            passwordVisible = false
            loginFormExpanded = false
            authInlineStatus = null
            loadedCourses = emptyList()
            triggerFreshLoginPulse(app.prefsStore.activeAccountIdFlow.value)
            onClearExternalBanner()
        }
    }

    deletingAccountTarget?.let { target ->
        AppModalDialog(
            title = "移除已保存账号",
            onDismiss = { deletingAccountTarget = null },
            actions = {
                AppButton(
                    onClick = {
                        deletingAccountTarget = null
                        val wasActive = target.accountId == activeAccountId
                        app.alarmController.cancelAuthExpiredNotification(target.accountId)
                        app.prefsStore.removeSavedAccount(target.accountId)
                        if (wasActive) {
                            tempStatusJob?.cancel()
                            tempStatusBanner = null
                            app.tronClient.cancelBackgroundSync()
                            app.tronClient.clearCookies()
                            app.zhiyunPreloadManager.clearWebViewCookies()
                            app.orchestrator.resetForAccountSwitch()
                            loadedCourses = emptyList()
                            loginFormExpanded = true
                            showTransientNoActiveAccountStatus("已移除当前账号，当前未选择活跃账号")
                        } else {
                            onShowMessage("已移除账号 ${target.primaryLabel}")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AlarmCrimson,
                        contentColor = Color.White
                    )
                ) {
                    Text("确认移除")
                }
            }
        ) {
            Text(
                text = "确定从本机移除账号「${target.primaryLabel}」吗？该账号加密保存的密码与会话将被删除。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    var editingPresetTarget by remember { mutableStateOf<CampusLocationPreset?>(null) }
    var customLocationDialogState by remember { mutableStateOf<Pair<Boolean, SavedCustomLocation?>?>(null) }

    val effectivePresets = remember(presetOverrides) {
        ZjuCampusPresets.allWithOverrides(presetOverrides)
    }

    editingPresetTarget?.let { target ->
        val factoryDefault = ZjuCampusPresets.findDefaultById(target.id)
        val hasCustomOverride = presetOverrides.containsKey(target.id)
        PresetCoordinateEditDialog(
            preset = target,
            factoryDefault = factoryDefault,
            isCustomized = hasCustomOverride,
            onSave = { newLat, newLng ->
                editingPresetTarget = null
                app.prefsStore.upsertPresetOverride(target.id, newLat, newLng)
                onShowMessage("已更新「${target.fullName}」预设经纬度为 ($newLat, $newLng)")
            },
            onResetFactory = {
                editingPresetTarget = null
                app.prefsStore.resetPresetOverride(target.id)
                onShowMessage("已恢复「${target.fullName}」出厂默认经纬度 (${factoryDefault.latitude}, ${factoryDefault.longitude})")
            },
            onDismiss = { editingPresetTarget = null }
        )
    }

    if (customCampusDialogVisible) {
        CustomCampusEditorDialog(
            existingName = config.customCampusName,
            onSave = { newCampusName ->
                customCampusDialogVisible = false
                val oldCustomName = config.customCampusName
                app.prefsStore.updateConfig { cfg ->
                    val migratedLocs = if (oldCustomName.isNotBlank() && oldCustomName != newCampusName) {
                        cfg.savedCustomLocations.map { loc ->
                            if (loc.campus == oldCustomName) loc.copy(campus = newCampusName) else loc
                        }
                    } else {
                        cfg.savedCustomLocations
                    }
                    cfg.copy(
                        customCampusName = newCampusName,
                        selectedCampus = newCampusName,
                        savedCustomLocations = migratedLocs
                    )
                }
                onShowMessage(
                    if (oldCustomName.isNotBlank()) "已重命名自定义校区为「$newCampusName」" else "已新增自定义校区「$newCampusName」"
                )
            },
            onDismiss = { customCampusDialogVisible = false }
        )
    }

    customLocationDialogState?.let { (_, editingLoc) ->
        val selectedCampusNow = ZjuCampusPresets.normalizeCampus(
            config.selectedCampus,
            fallbackPresetId = config.defaultPresetId,
            customCampusName = config.customCampusName
        )
        val targetCampus = editingLoc?.campus ?: selectedCampusNow
        val fallbackPreset = app.prefsStore.resolvePreset(config.defaultPresetId)
        CustomCoordinateEditorDialog(
            existing = editingLoc,
            campusName = targetCampus,
            fallbackLat = fallbackPreset.latitude,
            fallbackLng = fallbackPreset.longitude,
            campusPresets = effectivePresets,
            amapPrivacyAgreed = config.amapPrivacyAgreed,
            onAgreeAmapPrivacy = {
                app.prefsStore.updateConfig { it.copy(amapPrivacyAgreed = true) }
            },
            onSave = { name, lat, lng ->
                customLocationDialogState = null
                val savedId = editingLoc?.id ?: "custom_${UUID.randomUUID().toString().take(8)}"
                val updatedEntry = SavedCustomLocation(
                    id = savedId,
                    name = name,
                    latitude = lat,
                    longitude = lng,
                    campus = targetCampus
                )
                app.prefsStore.updateConfig { cfg ->
                    val nextList = if (editingLoc != null) {
                        cfg.savedCustomLocations.map { if (it.id == savedId) updatedEntry else it }
                    } else {
                        cfg.savedCustomLocations + updatedEntry
                    }
                    cfg.copy(
                        selectedCampus = targetCampus,
                        savedCustomLocations = nextList,
                        selectedCustomLocationId = savedId,
                        customLatitude = lat,
                        customLongitude = lng,
                        useCustomDefaultLocation = true,
                        customLocationConfigured = true
                    )
                }
                onShowMessage(
                    if (editingLoc != null) "已更新自定义坐标「$name」" else "已保存并启用「$name」"
                )
            },
            onShowMessage = onShowMessage,
            onDismiss = { customLocationDialogState = null }
        )
    }

    bindingCourseTarget?.let { targetCourse ->
        CoursePresetBindDialog(
            course = targetCourse,
            presets = effectivePresets,
            selectedCampus = ZjuCampusPresets.normalizeCampus(
                config.selectedCampus,
                fallbackPresetId = config.defaultPresetId,
                customCampusName = config.customCampusName
            ),
            customLocations = config.savedCustomLocations,
            onSelectPreset = { preset ->
                bindingCourseTarget = null
                app.prefsStore.upsertCourseBinding(
                    CourseLocationBinding(
                        courseId = targetCourse.courseId,
                        courseName = targetCourse.name,
                        latitude = preset.latitude,
                        longitude = preset.longitude,
                        label = preset.fullName
                    )
                )
                onShowMessage("已将《${targetCourse.name}》绑定至 ${preset.fullName}")
            },
            onSelectCustomLocation = { loc ->
                bindingCourseTarget = null
                app.prefsStore.upsertCourseBinding(
                    CourseLocationBinding(
                        courseId = targetCourse.courseId,
                        courseName = targetCourse.name,
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        label = "${loc.campus} · ${loc.name}"
                    )
                )
                onShowMessage("已将《${targetCourse.name}》绑定至「${loc.name}」")
            },
            onDismiss = { bindingCourseTarget = null }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(AppSpacing.PageContentPadding),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.CardGap)
    ) {
        // 1. 浙大统一身份认证卡片
        AppCard {
                fun triggerDirectCasLogin() {
                    if (authBusy) return
                    focusManager.clearFocus()
                    onClearExternalBanner()
                    authStatusResetJob?.cancel()
                    if (studentIdInput.isBlank() || passwordInput.isEmpty()) {
                        authInlineStatus = false to "请先输入学号与统一身份认证密码"
                        return
                    }
                    authBusy = true
                    authInlineStatus = null to "正在通过浙大统一身份认证直连学在浙大..."
                    val sidToLogin = studentIdInput
                    val pwdToLogin = passwordInput
                    scope.launch {
                        val res = try {
                            app.tronClient.loginWithZjuCas(sidToLogin, pwdToLogin)
                        } finally {
                            authBusy = false
                        }
                        res.fold(
                            onSuccess = {
                                studentIdInput = ""
                                passwordInput = ""
                                passwordVisible = false
                                loginFormExpanded = false
                                authInlineStatus = null
                                loadedCourses = emptyList()
                                triggerFreshLoginPulse(app.prefsStore.activeAccountIdFlow.value)
                                app.orchestrator.resetForAccountSwitch()
                                app.orchestrator.pollOnce()
                            },
                            onFailure = { err ->
                                val errText = err.message ?: "直连登录失败"
                                authInlineStatus = false to errText
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "浙大通行证登录",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (isLoggedIn || !loginFormExpanded) {
                        AppTextButton(
                            onClick = {
                                if (!loginFormExpanded) {
                                    studentIdInput = ""
                                    passwordInput = ""
                                    passwordVisible = false
                                    loginFormExpanded = true
                                } else {
                                    loginFormExpanded = false
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = if (loginFormExpanded) "收起" else "添加账号",
                                fontSize = 12.sp
                            )
                            AnimatedExpandChevron(
                                expanded = loginFormExpanded,
                                contentDescription = if (loginFormExpanded) "收起登录栏" else "添加账号",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                ExpandableSection(expanded = savedAccounts.isEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "基于 Keystore 与 AES-256-GCM 加密存于本地",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                ExpandableSection(expanded = loginFormExpanded) {
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = studentIdInput,
                        onValueChange = {
                            studentIdInput = it.trim()
                            onClearExternalBanner()
                        },
                        label = { Text("学号") },
                        placeholder = { Text("如：300010****") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            autoCorrect = false,
                            imeAction = ImeAction.Next
                        ),
                        trailingIcon = {
                            AnimatedCheckTickIcon(
                                visible = studentIdTickVisible,
                                tint = status.success.fg,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .trackImeFocusGain()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            onClearExternalBanner()
                        },
                        label = { Text("统一身份认证密码") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrect = false,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (studentIdInput.isNotBlank() && !authBusy) {
                                    triggerDirectCasLogin()
                                } else {
                                    focusManager.clearFocus()
                                }
                            }
                        ),
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            AppIconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = if (passwordVisible) "隐藏密码" else "显示密码"
                                )
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .trackImeFocusGain()
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppButton(
                            enabled = !authBusy,
                            onClick = { triggerDirectCasLogin() },
                            modifier = Modifier.weight(1f)
                        ) {
                            if (authBusy) {
                                Text("登录中...", maxLines = 1)
                            } else {
                                Text("通行证直连登录", maxLines = 1)
                            }
                        }
                        AppTonalButton(
                            enabled = !authBusy && !switchAccountBusy,
                            onClick = {
                                focusManager.clearFocus()
                                onOpenWebLogin(isLoggedIn || savedAccounts.isNotEmpty())
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("网页登录", maxLines = 1)
                        }
                    }
                }

                val plainAccount = activeAccount?.primaryLabel
                    ?: config.studentId.trim().ifBlank { "网页会话" }
                val activeNeedsRelogin = activeAccount?.needsRelogin == true
                val displayBanner: Pair<Boolean?, String>? = tempStatusBanner
                    ?: externalAuthBanner
                    ?: authInlineStatus
                    ?: when {
                        activeNeedsRelogin -> {
                            val reason = activeAccount?.reloginReason?.takeIf { it.isNotBlank() }
                                ?: "请重新输入新密码或使用网页登录"
                            false to "当前账号需重登（$plainAccount）：$reason"
                        }
                        isLoggedIn -> true to "当前登录账号：$plainAccount"
                        else -> null
                    }
                var lastNonNullBanner by remember { mutableStateOf(displayBanner) }
                if (displayBanner != null) {
                    lastNonNullBanner = displayBanner
                }
                val bannerAnimMode = LocalAppAnimationMode.current
                val bannerColorSpec = AppMotion.colorSpec(bannerAnimMode)
                ExpandableSection(expanded = displayBanner != null) {
                    val activeBanner = displayBanner ?: lastNonNullBanner
                    if (activeBanner != null) {
                        val isReloginWarn = activeNeedsRelogin &&
                            tempStatusBanner == null &&
                            externalAuthBanner == null &&
                            authInlineStatus == null
                        val (targetFg, targetBg, targetBorder) = when {
                            isReloginWarn -> Triple(status.warning.fg, status.warning.bg, status.warning.border)
                            activeBanner.first == true -> Triple(status.success.fg, status.success.bg, status.success.border)
                            activeBanner.first == false -> Triple(status.danger.fg, status.danger.bg, status.danger.border)
                            else -> Triple(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            )
                        }
                        val bannerFg by animateColorAsState(targetFg, bannerColorSpec, label = "authBannerFg")
                        val bannerBg by animateColorAsState(targetBg, bannerColorSpec, label = "authBannerBg")
                        val bannerBorder by animateColorAsState(targetBorder, bannerColorSpec, label = "authBannerBorder")
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(color = bannerBg, shape = AppShapes.SubCard)
                                .border(1.dp, bannerBorder, AppShapes.SubCard)
                                .padding(12.dp)
                        ) {
                            AnimatedContent(
                                targetState = activeBanner,
                                transitionSpec = { AppMotion.inlineStateTransform(bannerAnimMode) },
                                label = "authBannerContent"
                            ) { shown ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    when (shown.first) {
                                        null -> CircularProgressIndicator(
                                            color = bannerFg,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        true -> Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = bannerFg,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        false -> Icon(
                                            imageVector = Icons.Default.WarningAmber,
                                            contentDescription = null,
                                            tint = bannerFg,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                    Text(
                                        text = shown.second,
                                        color = bannerFg,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                val orderedAccounts = remember(savedAccounts) {
                    SecurePrefsStore.sortAccountSummariesLexicographically(savedAccounts)
                }
                var displayedAccountsSnapshot by remember { mutableStateOf(orderedAccounts) }
                if (orderedAccounts.isNotEmpty()) {
                    displayedAccountsSnapshot = orderedAccounts
                }
                val knownAccountIds = remember {
                    mutableStateMapOf<String, Boolean>().apply {
                        orderedAccounts.forEach { put(it.accountId, true) }
                    }
                }
                LaunchedEffect(orderedAccounts) {
                    val currentIds = orderedAccounts.map { it.accountId }.toSet()
                    val removed = knownAccountIds.keys.filterNot { it in currentIds }
                    removed.forEach { knownAccountIds.remove(it) }
                }

                ExpandableSection(expanded = orderedAccounts.isNotEmpty()) {
                    val renderAccounts = if (orderedAccounts.isNotEmpty()) orderedAccounts else displayedAccountsSnapshot
                    Spacer(modifier = Modifier.height(AppSpacing.CollapsibleContentTop))
                    Text(
                        text = "已保存账号 · 快捷选号 (${renderAccounts.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(AppSpacing.ItemGap))
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)) {
                        renderAccounts.forEach { acc ->
                            key(acc.accountId) {
                            val rowAnimMode = LocalAppAnimationMode.current
                            val wasAlreadyKnown = remember { knownAccountIds[acc.accountId] == true }
                            val rowAppearState = remember {
                                MutableTransitionState(
                                    initialState = wasAlreadyKnown || rowAnimMode == AppAnimationMode.NONE
                                )
                            }
                            LaunchedEffect(Unit) {
                                knownAccountIds[acc.accountId] = true
                                rowAppearState.targetState = true
                            }
                            val pulseScale = remember { Animatable(1f) }
                            val isFreshLogin = freshlyLoggedInAccountId == acc.accountId
                            LaunchedEffect(isFreshLogin) {
                                if (isFreshLogin && rowAnimMode != AppAnimationMode.NONE) {
                                    pulseScale.snapTo(0.97f)
                                    pulseScale.animateTo(
                                        targetValue = 1f,
                                        animationSpec = AppMotion.pressBounceSpec(rowAnimMode)
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visibleState = rowAppearState,
                                enter = AppMotion.sectionEnter(rowAnimMode),
                                exit = ExitTransition.None
                            ) {
                            val isActive = isLoggedIn && acc.accountId == activeAccountId
                            val dotStatus = acc.resolveDotStatus(isActive)
                            val isBlinkingGreen = acc.accountId in blinkingGreenAccountIds &&
                                dotStatus == AccountDotStatus.INACTIVE_OK
                            val rowColorSpec = AppMotion.colorSpec(rowAnimMode)
                            val dotColor by animateColorAsState(
                                targetValue = when {
                                    dotStatus == AccountDotStatus.CRITICAL -> status.danger.dot
                                    dotStatus == AccountDotStatus.WARNING -> status.warning.dot
                                    dotStatus == AccountDotStatus.ACTIVE_OK || isBlinkingGreen -> status.success.dot
                                    else -> status.neutral.dot
                                },
                                animationSpec = AppMotion.colorSpec(
                                    if (isBlinkingGreen) AppAnimationMode.NONE else rowAnimMode
                                ),
                                label = "savedAccDot"
                            )
                            val rowBg by animateColorAsState(
                                targetValue = if (isActive) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    appSubCardColor()
                                },
                                animationSpec = rowColorSpec,
                                label = "savedAccBg"
                            )
                            val rowBorderColor by animateColorAsState(
                                targetValue = when {
                                    acc.needsRelogin -> status.danger.border
                                    acc.hasAuthWarning -> status.warning.border
                                    isActive -> MaterialTheme.colorScheme.primary
                                    else -> appSubtleBorderColor()
                                },
                                animationSpec = rowColorSpec,
                                label = "savedAccBorder"
                            )
                            val canSwitchThisAccount = !switchAccountBusy && !authBusy && (!isActive || acc.needsRelogin)
                            Surface(
                                shape = AppShapes.SubCard,
                                color = rowBg,
                                border = BorderStroke(
                                    width = if (isActive || acc.needsRelogin || acc.hasAuthWarning) 1.4.dp else 1.dp,
                                    color = rowBorderColor
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        scaleX = pulseScale.value
                                        scaleY = pulseScale.value
                                    }
                                    .pressBounceClickable(
                                        enabled = canSwitchThisAccount,
                                        scaleDown = AppMotion.PRESS_SCALE_CARD,
                                        onClick = {
                                            if (switchAccountBusy || authBusy) return@pressBounceClickable
                                            if (acc.needsRelogin) {
                                                authStatusResetJob?.cancel()
                                                studentIdInput = acc.studentId
                                                passwordInput = ""
                                                passwordVisible = false
                                                loginFormExpanded = true
                                                val reasonHint = acc.reloginReason.ifBlank { "密码已变更或会话失效" }
                                                authInlineStatus = false to "${acc.primaryLabel} 需重新登录（$reasonHint），请输入新密码或点击「网页登录」"
                                                return@pressBounceClickable
                                            }
                                            if (isActive) return@pressBounceClickable
                                            performAccountSwitch(
                                                targetAccountId = acc.accountId,
                                                loadingText = "正在切换账号 ${acc.primaryLabel}..."
                                            )
                                        }
                                    )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = acc.primaryLabel,
                                        fontSize = 12.sp,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .background(
                                                color = when {
                                                    acc.needsRelogin -> status.danger.bg
                                                    acc.hasAuthWarning -> status.warning.bg
                                                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                                },
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = when {
                                                acc.needsRelogin -> "需重登"
                                                acc.hasAuthWarning -> "异常"
                                                acc.hasSavedPassword -> "直连登录"
                                                else -> "网页登录"
                                            },
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = when {
                                                acc.needsRelogin -> status.danger.fg
                                                acc.hasAuthWarning -> status.warning.fg
                                                else -> MaterialTheme.colorScheme.primary
                                            }
                                        )
                                    }
                                    AppIconButton(
                                        enabled = !switchAccountBusy && !authBusy,
                                        onClick = { deletingAccountTarget = acc },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "移除账号",
                                            tint = status.danger.fg.copy(alpha = 0.85f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                            }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.CompactGap))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AppTextButton(onClick = { triggerOnlineStatusCheck() }) {
                        Text("检测在线状态")
                    }
                    val hasActiveSession = isLoggedIn || activeAccountId.isNotBlank()
                    AppTextButton(
                        enabled = hasActiveSession && !authBusy && !switchAccountBusy,
                        onClick = {
                            if (!hasActiveSession) return@AppTextButton
                            tempStatusJob?.cancel()
                            tempStatusBanner = null
                            app.tronClient.cancelBackgroundSync()
                            app.tronClient.clearCookies()
                            app.zhiyunPreloadManager.clearWebViewCookies()
                            app.prefsStore.clearCurrentActiveSession()
                            app.orchestrator.resetForAccountSwitch()
                            loadedCourses = emptyList()
                            studentIdInput = ""
                            passwordInput = ""
                            passwordVisible = false
                            loginFormExpanded = true
                            onClearExternalBanner()
                            showTransientNoActiveAccountStatus("已退出当前账号会话")
                        }
                    ) {
                        Text(
                            text = "清除登录凭证",
                            color = if (hasActiveSession) {
                                status.danger.fg
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            }
                        )
                    }
                }
        }

        // 2. 雷达定位设置（平滑校区切换 + 自定义校区 + 校区绑定的自定义坐标 + 课程教学楼绑定 + 导入导出）
        run {
            val activePreset = app.prefsStore.resolvePreset(config.defaultPresetId)
            val isActivePresetCustomized = presetOverrides.containsKey(activePreset.id)
            val selectedCampus = ZjuCampusPresets.normalizeCampus(
                config.selectedCampus,
                fallbackPresetId = config.defaultPresetId,
                customCampusName = config.customCampusName
            )
            val isCustomCampusSelected = config.customCampusName.isNotBlank() && selectedCampus == config.customCampusName
            val campusCustomLocations = remember(config.savedCustomLocations, selectedCampus) {
                config.savedCustomLocations.filter { it.campus == selectedCampus }
            }
            val activeCustomLoc = config.resolveSelectedCustomLocation()
            val legacyCustomValid = config.useCustomDefaultLocation &&
                activeCustomLoc == null &&
                config.customLocationConfigured &&
                GeoCoordinateMath.isValidCoordinate(config.customLatitude, config.customLongitude)
            val customUnsetWarning = config.useCustomDefaultLocation && activeCustomLoc == null && !legacyCustomValid
            val collapsedLocationSummary = when {
                activeCustomLoc != null ->
                    "${activeCustomLoc.campus} · ${activeCustomLoc.name} (${activeCustomLoc.latitude}, ${activeCustomLoc.longitude})"
                legacyCustomValid ->
                    "自定义坐标 (${config.customLatitude}, ${config.customLongitude})"
                customUnsetWarning ->
                    "未设定自定义坐标"
                else ->
                    "${activePreset.fullName}${if (isActivePresetCustomized) "（自定义）" else "（预设）"}"
            }
            val locAnimMode = LocalAppAnimationMode.current

            CollapsibleAppCard(
                title = "雷达定位设置",
                expanded = defaultLocationExpanded,
                onToggle = { defaultLocationExpanded = !defaultLocationExpanded },
                collapsedSummary = {
                    if (customUnsetWarning) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = status.danger.fg,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "当前默认：$collapsedLocationSummary",
                                style = MaterialTheme.typography.labelSmall,
                                color = status.danger.fg,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = "当前默认：$collapsedLocationSummary",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            ) {
                    Spacer(modifier = Modifier.height(10.dp))

                    // 第一步：平滑滑动胶囊校区选择器（紫金港校区 / 玉泉校区 / + 或自定义校区）
                    SmoothSegmentedCampusBar(
                        selectedCampus = selectedCampus,
                        customCampusName = config.customCampusName,
                        onSelectCampus = { campus ->
                            if (selectedCampus != campus) {
                                app.prefsStore.updateConfig { cfg ->
                                    val firstInCampus = ZjuCampusPresets.presetsForCampus(campus).firstOrNull()
                                    val firstCustomInCampus = cfg.savedCustomLocations.firstOrNull { it.campus == campus }
                                    when {
                                        firstInCampus != null -> {
                                            val curPreset = ZjuCampusPresets.findDefaultById(cfg.defaultPresetId)
                                            val nextPresetId = if (!cfg.useCustomDefaultLocation && curPreset.campus != campus) {
                                                firstInCampus.id
                                            } else {
                                                cfg.defaultPresetId
                                            }
                                            cfg.copy(selectedCampus = campus, defaultPresetId = nextPresetId)
                                        }
                                        firstCustomInCampus != null -> {
                                            cfg.copy(
                                                selectedCampus = campus,
                                                useCustomDefaultLocation = true,
                                                selectedCustomLocationId = firstCustomInCampus.id,
                                                customLatitude = firstCustomInCampus.latitude,
                                                customLongitude = firstCustomInCampus.longitude,
                                                customLocationConfigured = true
                                            )
                                        }
                                        else -> cfg.copy(selectedCampus = campus)
                                    }
                                }
                            }
                        },
                        onClickAddCustomCampus = { customCampusDialogVisible = true }
                    )

                    // 第二步：所选校区预设教学楼（紫金港：东教/西教/北教 + 蒙民伟楼/计算中心；玉泉：教七/教四/教一；自定义校区：重命名/删除管理栏）
                    AnimatedContent(
                        targetState = selectedCampus,
                        transitionSpec = { AppMotion.blockContentTransform(locAnimMode) },
                        label = "campusBuildingGrid"
                    ) { campusNow ->
                        val buildings = effectivePresets.filter { it.campus == campusNow }
                        Column {
                            if (buildings.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "点击选择默认教学楼；长按3秒可修改预设坐标",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    buildings.chunked(3).forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowItems.forEach { preset ->
                                                PresetHold5sButton(
                                                    label = preset.buildingName,
                                                    selected = !config.useCustomDefaultLocation && activePreset.id == preset.id,
                                                    isCustomized = presetOverrides.containsKey(preset.id),
                                                    onClick = {
                                                        app.prefsStore.updateConfig {
                                                            it.copy(
                                                                selectedCampus = preset.campus,
                                                                defaultPresetId = preset.id,
                                                                useCustomDefaultLocation = false,
                                                                selectedCustomLocationId = ""
                                                            )
                                                        }
                                                    },
                                                    onLongPress5Seconds = { editingPresetTarget = preset },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (isCustomCampusSelected) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(AppShapes.SubCard)
                                        .background(appSubCardColor())
                                        .border(1.dp, appSubtleBorderColor(), AppShapes.SubCard)
                                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "自定义校区 · $campusNow",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    AppIconButton(
                                        onClick = { customCampusDialogVisible = true },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = "重命名校区",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    AppIconButton(
                                        onClick = {
                                            val removedCampus = config.customCampusName
                                            app.prefsStore.updateConfig { cfg ->
                                                val remainingLocs = cfg.savedCustomLocations.filterNot { it.campus == removedCampus }
                                                val activeRemoved = cfg.selectedCustomLocationId.isNotBlank() &&
                                                    remainingLocs.none { it.id == cfg.selectedCustomLocationId }
                                                cfg.copy(
                                                    customCampusName = "",
                                                    selectedCampus = ZjuCampusPresets.CAMPUS_ZIJINGANG,
                                                    savedCustomLocations = remainingLocs,
                                                    selectedCustomLocationId = if (activeRemoved) "" else cfg.selectedCustomLocationId,
                                                    useCustomDefaultLocation = if (activeRemoved) false else cfg.useCustomDefaultLocation,
                                                    customLocationConfigured = if (activeRemoved) false else cfg.customLocationConfigured
                                                )
                                            }
                                            onShowMessage("已移除自定义校区「$removedCampus」")
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "删除自定义校区",
                                            tint = status.danger.fg.copy(alpha = 0.85f),
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 当前默认预设坐标简览
                    ExpandableSection(expanded = !config.useCustomDefaultLocation && !isCustomCampusSelected) {
                        Spacer(modifier = Modifier.height(AppSpacing.ItemGap))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Chip)
                                .background(appSubCardColor())
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${activePreset.fullName}（${activePreset.latitude}, ${activePreset.longitude}）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    AppSectionDivider()

                    // 自定义坐标管理区（与当前选中校区绑定）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${selectedCampus}自定义坐标 (${campusCustomLocations.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        AppTonalButton(
                            onClick = { customLocationDialogState = true to null },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("新增坐标", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(modifier = Modifier.height(AppSpacing.ItemGap))
                    if (campusCustomLocations.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.SubCard)
                                .background(appSubCardColor())
                                .border(1.dp, appSubtleBorderColor(), AppShapes.SubCard)
                                .padding(AppSpacing.SubCardPadding),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "当前校区暂无自定义坐标，点击右上角「新增坐标」添加",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)) {
                            campusCustomLocations.forEach { loc ->
                                key(loc.id) {
                                    val isLocSelected = config.useCustomDefaultLocation &&
                                        config.selectedCustomLocationId == loc.id
                                    val colorSpec = AppMotion.colorSpec(locAnimMode)
                                    val cardBg by animateColorAsState(
                                        targetValue = if (isLocSelected) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            appSubCardColor()
                                        },
                                        animationSpec = colorSpec,
                                        label = "customLocBg"
                                    )
                                    val cardBorder by animateColorAsState(
                                        targetValue = if (isLocSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            appSubtleBorderColor()
                                        },
                                        animationSpec = colorSpec,
                                        label = "customLocBorder"
                                    )
                                    Surface(
                                        shape = AppShapes.SubCard,
                                        color = cardBg,
                                        border = BorderStroke(if (isLocSelected) 1.4.dp else 1.dp, cardBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pressBounceClickable(
                                                scaleDown = AppMotion.PRESS_SCALE_CARD,
                                                onClick = {
                                                    app.prefsStore.updateConfig {
                                                        it.copy(
                                                            selectedCampus = loc.campus,
                                                            useCustomDefaultLocation = true,
                                                            selectedCustomLocationId = loc.id,
                                                            customLatitude = loc.latitude,
                                                            customLongitude = loc.longitude,
                                                            customLocationConfigured = true
                                                        )
                                                    }
                                                }
                                            )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (isLocSelected) Icons.Default.CheckCircle else Icons.Default.LocationOn,
                                                contentDescription = null,
                                                tint = if (isLocSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = loc.name,
                                                    fontSize = 13.sp,
                                                    fontWeight = if (isLocSelected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "${loc.latitude}, ${loc.longitude}",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            AppIconButton(
                                                onClick = { customLocationDialogState = true to loc },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "编辑坐标",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                            AppIconButton(
                                                onClick = {
                                                    app.prefsStore.updateConfig { cfg ->
                                                        val remaining = cfg.savedCustomLocations.filterNot { it.id == loc.id }
                                                        val deletingActive = cfg.selectedCustomLocationId == loc.id
                                                        cfg.copy(
                                                            savedCustomLocations = remaining,
                                                            selectedCustomLocationId = if (deletingActive) "" else cfg.selectedCustomLocationId,
                                                            useCustomDefaultLocation = if (deletingActive) false else cfg.useCustomDefaultLocation,
                                                            customLocationConfigured = if (deletingActive) false else cfg.customLocationConfigured
                                                        )
                                                    }
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = "删除坐标",
                                                    tint = status.danger.fg.copy(alpha = 0.85f),
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AppSectionDivider()

                    // 本学期课程教学楼绑定（整合至雷达定位设置内，已去除小字）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "本学期课程教学楼绑定",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        AppOutlinedButton(
                            enabled = !courseSyncBusy && courseSyncButtonFeedback == null,
                            onClick = {
                                if (courseSyncBusy || courseSyncButtonFeedback != null) return@AppOutlinedButton
                                courseSyncBusy = true
                                val reqAccountId = activeAccountId
                                courseSyncFeedbackJob?.cancel()
                                courseSyncFeedbackJob = scope.launch {
                                    val res = try {
                                        app.tronClient.fetchMyCourses()
                                    } finally {
                                        courseSyncBusy = false
                                    }
                                    if (app.prefsStore.activeAccountIdFlow.value != reqAccountId) return@launch
                                    courseSyncButtonFeedback = res.fold(
                                        onSuccess = {
                                            loadedCourses = it
                                            "已同步 ${it.size} 门"
                                        },
                                        onFailure = { "同步失败" }
                                    )
                                    delay(3000L)
                                    courseSyncButtonFeedback = null
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.width(126.dp)
                        ) {
                            val syncCourseBtnText = when {
                                courseSyncBusy -> "同步中..."
                                courseSyncButtonFeedback != null -> courseSyncButtonFeedback!!
                                else -> "同步本学期课程"
                            }
                            AnimatedInlineButtonState(stateKey = syncCourseBtnText) { labelText ->
                                Text(
                                    text = labelText,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    val bindingAnimMode = LocalAppAnimationMode.current
                    var cachedBindingsSnapshot by remember(activeAccountId) { mutableStateOf(courseBindings) }
                    if (courseBindings.isNotEmpty()) {
                        cachedBindingsSnapshot = courseBindings
                    }
                    val knownBindingIds = remember(activeAccountId) {
                        mutableStateMapOf<Long, Boolean>().apply {
                            courseBindings.forEach { put(it.courseId, true) }
                        }
                    }
                    val removingBindingIds = remember(activeAccountId) {
                        mutableStateMapOf<Long, Boolean>()
                    }
                    LaunchedEffect(courseBindings) {
                        val currentIds = courseBindings.map { it.courseId }.toSet()
                        knownBindingIds.keys.filterNot { it in currentIds }.forEach { knownBindingIds.remove(it) }
                        removingBindingIds.keys.filterNot { it in currentIds }.forEach { removingBindingIds.remove(it) }
                    }

                    ExpandableSection(expanded = courseBindings.isNotEmpty()) {
                        val renderBindings = if (courseBindings.isNotEmpty()) courseBindings else cachedBindingsSnapshot
                        Spacer(modifier = Modifier.height(8.dp))
                        renderBindings.forEach { b ->
                            key(b.courseId) {
                                val wasAlreadyBound = remember { knownBindingIds[b.courseId] == true }
                                val itemVisibleState = remember {
                                    MutableTransitionState(
                                        initialState = wasAlreadyBound || bindingAnimMode == AppAnimationMode.NONE
                                    )
                                }
                                val isRemoving = removingBindingIds[b.courseId] == true
                                LaunchedEffect(isRemoving) {
                                    knownBindingIds[b.courseId] = true
                                    itemVisibleState.targetState = !isRemoving
                                }
                                AnimatedVisibility(
                                    visibleState = itemVisibleState,
                                    enter = AppMotion.sectionEnter(bindingAnimMode),
                                    exit = AppMotion.sectionExit(bindingAnimMode)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(b.courseName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                            val subColor = if (b.autoLearned) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (b.autoLearned) Icons.Default.AutoAwesome else Icons.Default.LocationOn,
                                                    contentDescription = null,
                                                    tint = subColor,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = (if (b.autoLearned) "雷达自动记忆 · " else "") +
                                                        "${b.label} (${b.latitude}, ${b.longitude})",
                                                    fontSize = 11.sp,
                                                    color = subColor
                                                )
                                            }
                                        }
                                        AppIconButton(
                                            enabled = !isRemoving,
                                            onClick = {
                                                if (bindingAnimMode == AppAnimationMode.NONE || courseBindings.size <= 1) {
                                                    app.prefsStore.removeCourseBinding(b.courseId)
                                                } else {
                                                    removingBindingIds[b.courseId] = true
                                                    scope.launch {
                                                        delay(AppMotion.DURATION_SECTION_OUT.toLong())
                                                        app.prefsStore.removeCourseBinding(b.courseId)
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "解绑", tint = status.danger.fg)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    var displayedLoadedCourses by remember { mutableStateOf(loadedCourses) }
                    LaunchedEffect(loadedCourses) {
                        if (loadedCourses.isNotEmpty()) {
                            displayedLoadedCourses = loadedCourses
                        }
                    }
                    ExpandableSection(expanded = loadedCourses.isNotEmpty()) {
                        val markExcludedCourses =
                            config.pollingScheduleMode == PollingScheduleMode.CLASS_TIME_WINDOW &&
                                excludedPollingCourses.isNotEmpty()
                        val excludedNormSet = remember(excludedPollingCourses) {
                            excludedPollingCourses.map {
                                DiagnosticLogExporter.CourseAnonymizer.normalizeCourseNameForMatch(it)
                            }.toSet()
                        }
                        Spacer(modifier = Modifier.height(AppSpacing.ItemGap))
                        Text(
                            text = "点击下方本学期课程为其指定专属上课教学楼：",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.ItemGap))
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)) {
                            displayedLoadedCourses.forEach { course ->
                                key(course.courseId) {
                                    val isExcludedFromPolling = markExcludedCourses && (
                                        course.name in excludedPollingCourses ||
                                            DiagnosticLogExporter.CourseAnonymizer.normalizeCourseNameForMatch(course.name) in excludedNormSet
                                        )
                                    val firstLine = course.name +
                                        (if (course.instructors.isNotBlank()) "（${course.instructors}）" else "")
                                    val secondLine = buildList {
                                        if (course.semesterLabel.isNotBlank()) add(course.semesterLabel)
                                        if (course.dateRange.isNotBlank()) add(course.dateRange)
                                        if (course.department.isNotBlank()) add(course.department)
                                    }.joinToString(" · ").ifBlank {
                                        course.courseCode.ifBlank { "课程ID #${course.courseId}" }
                                    }
                                    Surface(
                                        shape = AppShapes.SubCard,
                                        color = if (isExcludedFromPolling) {
                                            appSubCardColor().copy(alpha = 0.65f)
                                        } else {
                                            appSubCardColor()
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            if (isExcludedFromPolling) {
                                                appSubtleBorderColor().copy(alpha = 0.65f)
                                            } else {
                                                appSubtleBorderColor()
                                            }
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pressBounceClickable(
                                                scaleDown = AppMotion.PRESS_SCALE_CARD,
                                                onClick = { bindingCourseTarget = course }
                                            )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Default.LocationOn,
                                                contentDescription = null,
                                                tint = if (isExcludedFromPolling) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = firstLine,
                                                    fontSize = 13.sp,
                                                    lineHeight = 16.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = if (isExcludedFromPolling) {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                )
                                                Text(
                                                    text = secondLine,
                                                    fontSize = 11.sp,
                                                    lineHeight = 14.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = if (isExcludedFromPolling) {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.50f)
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AppSectionDivider()

                    // 雷达定位设置导入/导出
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)
                    ) {
                        AppOutlinedButton(
                            onClick = {
                                val json = app.prefsStore.exportRadarLocationSettingsJson()
                                pendingRadarExportJson = json
                                val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMdd_HHmmss"))
                                radarExportLauncher.launch("tronalarm_radar_$ts.json")
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("导出定位设置", fontSize = 12.sp, maxLines = 1)
                        }
                        AppOutlinedButton(
                            onClick = {
                                radarImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("导入定位设置", fontSize = 12.sp, maxLines = 1)
                        }
                    }
            }
        }
    }
}

/**
 * 并列展示的自动轮询时段模式选择卡片（全时段轮询 vs 上课期间及前后5分钟自动轮询）
 */
@Composable
internal fun PollingModeOptionCard(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            appSubCardColor()
        },
        animationSpec = colorSpec,
        label = "pollingModeBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            appSubtleBorderColor()
        },
        animationSpec = colorSpec,
        label = "pollingModeBorder"
    )
    val titleColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        animationSpec = colorSpec,
        label = "pollingModeTitle"
    )

    Surface(
        shape = AppShapes.SubCard,
        color = containerColor,
        border = BorderStroke(if (selected) 1.6.dp else 1.dp, borderColor),
        modifier = modifier.pressBounceClickable(
            scaleDown = AppMotion.PRESS_SCALE_BUTTON,
            onClick = onClick
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = titleColor
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 点名响应功能选择按钮（浏览态锁定展示当前状态；点击「修改」进入编辑态后点击切换，再点「确认」生效）
 */
@Composable
internal fun RollcallFeatureToggleChip(
    label: String,
    checked: Boolean,
    editing: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val targetBg = when {
        editing && checked -> MaterialTheme.colorScheme.primary
        editing && !checked -> MaterialTheme.colorScheme.surface
        checked -> MaterialTheme.colorScheme.secondaryContainer
        else -> appSubCardColor()
    }
    val targetBorder = when {
        editing && checked -> MaterialTheme.colorScheme.primary
        editing && !checked -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
        checked -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        else -> appSubtleBorderColor()
    }
    val targetFg = when {
        editing && checked -> MaterialTheme.colorScheme.onPrimary
        editing && !checked -> MaterialTheme.colorScheme.onSurface
        checked -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    }
    val bg by animateColorAsState(targetBg, colorSpec, label = "rcFeatureBg")
    val border by animateColorAsState(targetBorder, colorSpec, label = "rcFeatureBorder")
    val fg by animateColorAsState(targetFg, colorSpec, label = "rcFeatureFg")

    Surface(
        shape = AppShapes.PillButton,
        color = bg,
        border = BorderStroke(1.2.dp, border),
        modifier = modifier.then(
            if (editing) {
                Modifier.pressBounceClickable(
                    scaleDown = AppMotion.PRESS_SCALE_BUTTON,
                    onClick = onToggle
                )
            } else {
                Modifier
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = checked,
                enter = AppMotion.chipIconEnter(animMode),
                exit = AppMotion.chipIconExit(animMode)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
            }
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 校区平滑液态滑动选择器（与底部导航栏一致的差速双弹簧胶囊滑块）：
 * - 默认显示「紫金港校区」「玉泉校区」以及右侧「+」新增自定义校区按钮；
 * - 新增自定义校区后平滑切换为三等分校区滑块。
 */
@Composable
private fun SmoothSegmentedCampusBar(
    selectedCampus: String,
    customCampusName: String,
    onSelectCampus: (String) -> Unit,
    onClickAddCustomCampus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animMode = LocalAppAnimationMode.current
    val density = LocalDensity.current
    val hasCustom = customCampusName.isNotBlank()
    val campuses = remember(customCampusName) {
        ZjuCampusPresets.allCampuses(customCampusName)
    }
    val selectedIdx = campuses.indexOf(selectedCampus).coerceIn(0, campuses.lastIndex)
    val slotCount = if (hasCustom) campuses.size else campuses.size + 1

    var trackWidthPx by remember { mutableIntStateOf(0) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(trackWidthPx) {
        if (trackWidthPx > 0 && !initialized) {
            initialized = true
        }
    }
    var lastSelectedIdx by remember { mutableIntStateOf(selectedIdx) }
    var movingRight by remember { mutableStateOf(true) }
    if (selectedIdx != lastSelectedIdx) {
        movingRight = selectedIdx > lastSelectedIdx
        lastSelectedIdx = selectedIdx
    }

    val addButtonWidthPx = with(density) { 40.dp.toPx() }
    val slotBounds = remember(trackWidthPx, hasCustom, campuses.size, addButtonWidthPx) {
        if (trackWidthPx <= 0) {
            List(slotCount) { 0f to 0f }
        } else if (hasCustom) {
            val w = trackWidthPx.toFloat() / campuses.size.toFloat()
            List(campuses.size) { i ->
                val left = w * i
                val right = if (i == campuses.lastIndex) trackWidthPx.toFloat() else w * (i + 1)
                left to right
            }
        } else {
            val campusAreaW = (trackWidthPx.toFloat() - addButtonWidthPx).coerceAtLeast(1f)
            val w = campusAreaW / campuses.size.toFloat()
            List(campuses.size) { i -> (w * i) to (w * (i + 1)) } +
                listOf(campusAreaW to trackWidthPx.toFloat())
        }
    }
    val (targetLeft, targetRight) = slotBounds.getOrElse(selectedIdx) { 0f to 0f }
    val effectiveMode = if (initialized) animMode else AppAnimationMode.NONE
    val pillLeftState = animateFloatAsState(
        targetValue = targetLeft,
        animationSpec = if (movingRight) {
            AppMotion.navPillTrailSpec(effectiveMode)
        } else {
            AppMotion.navPillLeadSpec(effectiveMode)
        },
        label = "campusPillLeft"
    )
    val pillRightState = animateFloatAsState(
        targetValue = targetRight,
        animationSpec = if (movingRight) {
            AppMotion.navPillLeadSpec(effectiveMode)
        } else {
            AppMotion.navPillTrailSpec(effectiveMode)
        },
        label = "campusPillRight"
    )

    val pillColor = MaterialTheme.colorScheme.primary
    val onPillColor = MaterialTheme.colorScheme.onPrimary
    val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val dividerColor = appSubtleBorderColor()
    val colorSpec = AppMotion.colorSpec(animMode)

    Surface(
        shape = AppShapes.PillButton,
        color = appSubCardColor(),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
    ) {
        Layout(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
                .onSizeChanged { trackWidthPx = it.width }
                .drawBehind {
                    if (trackWidthPx <= 0) return@drawBehind
                    val rawLeft = pillLeftState.value
                    val rawRight = pillRightState.value
                    val targetW = (targetRight - targetLeft).coerceAtLeast(1f)
                    val rawW = (rawRight - rawLeft).coerceAtLeast(size.height)
                    val stretchFrac = ((rawW - targetW) / targetW).coerceIn(0f, 0.45f)
                    val drawH = size.height * (1f - 0.08f * stretchFrac)
                    val cy = size.height * 0.5f
                    val radius = drawH * 0.5f
                    drawRoundRect(
                        color = pillColor,
                        topLeft = Offset(rawLeft, cy - drawH * 0.5f),
                        size = Size(rawW, drawH),
                        cornerRadius = CornerRadius(radius, radius)
                    )
                    if (!hasCustom && slotBounds.size >= 3) {
                        val sepX = slotBounds.last().first
                        drawLine(
                            color = dividerColor,
                            start = Offset(sepX, size.height * 0.22f),
                            end = Offset(sepX, size.height * 0.78f),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                }
                .selectableGroup(),
            content = {
                campuses.forEachIndexed { idx, campus ->
                    val isSelected = idx == selectedIdx
                    val fg by animateColorAsState(
                        targetValue = if (isSelected) onPillColor else unselectedColor,
                        animationSpec = colorSpec,
                        label = "campusSegFg_$idx"
                    )
                    val displayLabel = when (campus) {
                        ZjuCampusPresets.CAMPUS_ZIJINGANG -> "紫金港校区"
                        ZjuCampusPresets.CAMPUS_YUQUAN -> "玉泉校区"
                        else -> campus
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(AppShapes.PillButton)
                            .pressBounceClickable(
                                scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                onClick = { onSelectCampus(campus) }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = displayLabel,
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
                if (!hasCustom) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(AppShapes.PillButton)
                            .pressBounceClickable(
                                scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                onClick = onClickAddCustomCampus
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "新增自定义校区",
                            tint = unselectedColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        ) { measurables, constraints ->
            val totalW = constraints.maxWidth
            val totalH = constraints.maxHeight
            val count = measurables.size
            val lefts = IntArray(count)
            val widths = IntArray(count)
            if (hasCustom) {
                val colW = totalW.toFloat() / count.toFloat()
                for (i in 0 until count) {
                    val l = (colW * i).roundToInt()
                    val r = if (i == count - 1) totalW else (colW * (i + 1)).roundToInt()
                    lefts[i] = l
                    widths[i] = (r - l).coerceAtLeast(1)
                }
            } else {
                val addW = addButtonWidthPx.roundToInt().coerceAtMost((totalW / 4).coerceAtLeast(1))
                val campusTotalW = (totalW - addW).coerceAtLeast(1)
                val campusCount = (count - 1).coerceAtLeast(1)
                val colW = campusTotalW.toFloat() / campusCount.toFloat()
                for (i in 0 until campusCount) {
                    val l = (colW * i).roundToInt()
                    val r = if (i == campusCount - 1) campusTotalW else (colW * (i + 1)).roundToInt()
                    lefts[i] = l
                    widths[i] = (r - l).coerceAtLeast(1)
                }
                lefts[count - 1] = campusTotalW
                widths[count - 1] = (totalW - campusTotalW).coerceAtLeast(1)
            }
            val placeables = List(count) { i ->
                measurables[i].measure(Constraints.fixed(width = widths[i], height = totalH))
            }
            layout(totalW, totalH) {
                for (i in 0 until count) {
                    placeables[i].placeRelative(x = lefts[i], y = 0)
                }
            }
        }
    }
}

/**
 * 新增 / 重命名自定义校区弹窗（最多支持 1 个自定义校区）
 */
@Composable
private fun CustomCampusEditorDialog(
    existingName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val status = appStatusColors()
    var nameInput by remember(existingName) { mutableStateOf(existingName) }
    var errorHint by remember { mutableStateOf<String?>(null) }

    AppModalDialog(
        title = if (existingName.isNotBlank()) "重命名自定义校区" else "新增自定义校区",
        onDismiss = onDismiss,
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    errorHint?.let { err ->
                        Text(
                            text = err,
                            color = status.danger.fg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                AppButton(
                    onClick = {
                        val clean = nameInput.trim()
                        when {
                            clean.isEmpty() -> errorHint = "请输入校区名称"
                            clean == ZjuCampusPresets.CAMPUS_ZIJINGANG ||
                                clean == "${ZjuCampusPresets.CAMPUS_ZIJINGANG}校区" ||
                                clean == ZjuCampusPresets.CAMPUS_YUQUAN ||
                                clean == "${ZjuCampusPresets.CAMPUS_YUQUAN}校区" ->
                                errorHint = "该校区已内置，请输入其他名称"
                            else -> onSave(clean.take(12))
                        }
                    }
                ) {
                    Text("保存")
                }
            }
        }
    ) {
        OutlinedTextField(
            value = nameInput,
            onValueChange = {
                nameInput = it.take(12)
                errorHint = null
            },
            label = { Text("校区名称") },
            placeholder = { Text("如：之江 / 华家池 / 海宁") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .trackImeFocusGain()
        )
    }
}

/**
 * 新增 / 编辑自定义雷达坐标弹窗（与校区绑定，支持自定义命名、GPS 采点与高德地图选点）
 */
@Composable
private fun CustomCoordinateEditorDialog(
    existing: SavedCustomLocation?,
    campusName: String,
    fallbackLat: Double,
    fallbackLng: Double,
    campusPresets: List<CampusLocationPreset>,
    amapPrivacyAgreed: Boolean,
    onAgreeAmapPrivacy: () -> Unit,
    onSave: (name: String, lat: Double, lng: Double) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status = appStatusColors()

    var nameText by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var latText by remember(existing) { mutableStateOf(existing?.latitude?.toString().orEmpty()) }
    var lngText by remember(existing) { mutableStateOf(existing?.longitude?.toString().orEmpty()) }
    var errorHint by remember { mutableStateOf<String?>(null) }
    var gpsStatusHint by remember { mutableStateOf<String?>(null) }
    var captureBusy by remember { mutableStateOf(false) }
    var showMapPicker by remember { mutableStateOf(false) }

    val locPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        val granted = res[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            res[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            if (captureBusy) return@rememberLauncherForActivityResult
            captureBusy = true
            gpsStatusHint = null
            errorHint = null
            scope.launch {
                val loc = try {
                    LocationCaptureHelper.captureCurrentLocation(context)
                } finally {
                    captureBusy = false
                }
                loc.fold(
                    onSuccess = { (lat, lng) ->
                        latText = lat.toString()
                        lngText = lng.toString()
                        gpsStatusHint = "坐标采集成功"
                    },
                    onFailure = { err ->
                        errorHint = err.message ?: "定位采集失败"
                    }
                )
            }
        } else {
            onShowMessage("未授予定位权限，您也可使用「采用地图选点坐标」或手动输入经纬度")
        }
    }

    if (showMapPicker) {
        val initLat = latText.trim().toDoubleOrNull()
            ?.takeIf { GeoCoordinateMath.isValidCoordinate(it, lngText.trim().toDoubleOrNull() ?: 999.0) }
            ?: fallbackLat
        val initLng = lngText.trim().toDoubleOrNull()
            ?.takeIf { GeoCoordinateMath.isValidCoordinate(latText.trim().toDoubleOrNull() ?: 999.0, it) }
            ?: fallbackLng
        MapCoordinatePickerDialog(
            initialLat = initLat,
            initialLng = initLng,
            campusPresets = campusPresets,
            privacyAgreed = amapPrivacyAgreed,
            onAgreePrivacy = onAgreeAmapPrivacy,
            onConfirm = { pickedLat, pickedLng ->
                showMapPicker = false
                latText = pickedLat.toString()
                lngText = pickedLng.toString()
                errorHint = null
                gpsStatusHint = "坐标采用成功"
            },
            onDismiss = { showMapPicker = false }
        )
    }

    AppModalDialog(
        title = if (existing != null) "编辑${campusName}自定义坐标" else "新增${campusName}自定义坐标",
        onDismiss = onDismiss,
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    val feedback: Pair<Boolean, String>? = when {
                        errorHint != null -> false to errorHint!!
                        gpsStatusHint != null -> true to gpsStatusHint!!
                        else -> null
                    }
                    val dialogAnimMode = LocalAppAnimationMode.current
                    AnimatedContent(
                        targetState = feedback,
                        transitionSpec = { AppMotion.inlineStateTransform(dialogAnimMode) },
                        label = "customCoordStatusFeedback"
                    ) { fb ->
                        if (fb != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (fb.first) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = if (fb.first) status.success.fg else status.danger.fg,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = fb.second,
                                    color = if (fb.first) status.success.fg else status.danger.fg,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                AppButton(
                    onClick = {
                        val cleanName = nameText.trim()
                        val parsedLat = latText.trim().toDoubleOrNull()
                        val parsedLng = lngText.trim().toDoubleOrNull()
                        when {
                            cleanName.isEmpty() ->
                                errorHint = "请输入坐标名称（如：海纳苑 2 幢）"
                            parsedLat == null || parsedLat !in -90.0..90.0 ->
                                errorHint = "请输入有效的纬度（-90 ~ 90）"
                            parsedLng == null || parsedLng !in -180.0..180.0 ->
                                errorHint = "请输入有效的经度（-180 ~ 180）"
                            else -> onSave(cleanName.take(24), parsedLat, parsedLng)
                        }
                    }
                ) {
                    Text("保存坐标")
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)
        ) {
            OutlinedTextField(
                value = nameText,
                onValueChange = {
                    nameText = it.take(24)
                    errorHint = null
                },
                label = { Text("坐标名称") },
                placeholder = { Text("如：海纳苑 2 幢") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .trackImeFocusGain()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = latText,
                    onValueChange = {
                        latText = it.trim()
                        errorHint = null
                        gpsStatusHint = null
                    },
                    label = { Text("纬度 Latitude") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .trackImeFocusGain()
                )
                OutlinedTextField(
                    value = lngText,
                    onValueChange = {
                        lngText = it.trim()
                        errorHint = null
                        gpsStatusHint = null
                    },
                    label = { Text("经度 Longitude") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .trackImeFocusGain()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppTonalButton(
                    enabled = !captureBusy,
                    onClick = {
                        locPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (captureBusy) "采集中..." else "采集当前手机坐标",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                AppTonalButton(
                    onClick = { showMapPicker = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "采用地图选点坐标",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private sealed interface Hold5sOutcome {
    data class ReleasedEarly(val upChange: PointerInputChange) : Hold5sOutcome
    data object Cancelled : Hold5sOutcome
    data object HeldFull5Seconds : Hold5sOutcome
}

@Composable
private fun PresetHold5sButton(
    label: String,
    selected: Boolean,
    isCustomized: Boolean,
    onClick: () -> Unit,
    onLongPress5Seconds: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongPress5s by rememberUpdatedState(onLongPress5Seconds)

    var holdProgress by remember { mutableFloatStateOf(0f) }
    var isPressed by remember { mutableStateOf(false) }

    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val pressScaleState = rememberPressBounceScaleState(
        pressed = isPressed,
        scaleDown = AppMotion.PRESS_SCALE_BUTTON
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else appSubCardColor(),
        animationSpec = colorSpec,
        label = "presetBtnBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        animationSpec = colorSpec,
        label = "presetBtnFg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primary
            isCustomized -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else -> appSubtleBorderColor()
        },
        animationSpec = colorSpec,
        label = "presetBtnBorder"
    )

    Box(
        modifier = modifier
            .height(40.dp)
            .graphicsLayer {
                val s = pressScaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(AppShapes.PillButton)
            .background(bgColor)
            .border(1.dp, borderColor, AppShapes.PillButton)
            .pointerInput(label) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    var tickerJob: Job? = null
                    try {
                        tickerJob = scope.launch {
                            val startMs = System.currentTimeMillis()
                            while (true) {
                                delay(50L)
                                val elapsed = System.currentTimeMillis() - startMs
                                // 按下超过 300ms 后渐进显示 3s 长按读条反馈
                                holdProgress = if (elapsed < 300L) {
                                    0f
                                } else {
                                    ((elapsed - 300L).toFloat() / 2700f).coerceIn(0f, 1f)
                                }
                            }
                        }

                        val outcome: Hold5sOutcome = withTimeoutOrNull(3000L) {
                            val up = waitForUpOrCancellation()
                            if (up != null) Hold5sOutcome.ReleasedEarly(up) else Hold5sOutcome.Cancelled
                        } ?: Hold5sOutcome.HeldFull5Seconds

                        tickerJob.cancel()
                        holdProgress = 0f
                        isPressed = false

                        when (outcome) {
                            is Hold5sOutcome.ReleasedEarly -> {
                                outcome.upChange.consume()
                                currentOnClick()
                            }
                            Hold5sOutcome.HeldFull5Seconds -> {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentOnLongPress5s()
                                waitForUpOrCancellation()?.consume()
                            }
                            Hold5sOutcome.Cancelled -> Unit
                        }
                    } finally {
                        tickerJob?.cancel()
                        holdProgress = 0f
                        isPressed = false
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center
        )

        if (holdProgress > 0f) {
            LinearProgressIndicator(
                progress = { holdProgress },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp),
                color = if (selected) Color.White else MaterialTheme.colorScheme.primary,
                trackColor = Color.Transparent
            )
        }
    }
}

/**
 * 长按预设教学楼按钮 5 秒弹出的经纬度查看与调整弹窗
 */
@Composable
private fun PresetCoordinateEditDialog(
    preset: CampusLocationPreset,
    factoryDefault: CampusLocationPreset,
    isCustomized: Boolean,
    onSave: (Double, Double) -> Unit,
    onResetFactory: () -> Unit,
    onDismiss: () -> Unit
) {
    val status = appStatusColors()
    var latText by remember(preset) { mutableStateOf(preset.latitude.toString()) }
    var lngText by remember(preset) { mutableStateOf(preset.longitude.toString()) }
    var errorHint by remember { mutableStateOf<String?>(null) }

    AppModalDialog(
        title = "${preset.fullName} · 预设经纬度",
        onDismiss = onDismiss,
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)
            ) {
                AppOutlinedButton(
                    enabled = isCustomized,
                    onClick = onResetFactory,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("恢复默认", maxLines = 1)
                }
                AppButton(
                    onClick = {
                        val parsedLat = latText.toDoubleOrNull()
                        val parsedLng = lngText.toDoubleOrNull()
                        when {
                            parsedLat == null || parsedLat !in -90.0..90.0 ->
                                errorHint = "请输入有效的纬度（-90 ~ 90）"
                            parsedLng == null || parsedLng !in -180.0..180.0 ->
                                errorHint = "请输入有效的经度（-180 ~ 180）"
                            else -> onSave(parsedLat, parsedLng)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("保存设置", maxLines = 1)
                }
            }
        }
    ) {
        Text(
            text = "出厂默认：(${factoryDefault.latitude}, ${factoryDefault.longitude})" +
                if (isCustomized) "\n当前状态：已自定义微调" else "\n当前状态：使用出厂默认",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = latText,
                onValueChange = {
                    latText = it.trim()
                    errorHint = null
                },
                label = { Text("纬度 Latitude") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .trackImeFocusGain()
            )

            OutlinedTextField(
                value = lngText,
                onValueChange = {
                    lngText = it.trim()
                    errorHint = null
                },
                label = { Text("经度 Longitude") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .trackImeFocusGain()
            )
        }

        errorHint?.let { err ->
            Text(
                text = err,
                color = status.danger.fg,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun CoursePresetBindDialog(
    course: CourseBrief,
    presets: List<CampusLocationPreset>,
    selectedCampus: String,
    customLocations: List<SavedCustomLocation>,
    onSelectPreset: (CampusLocationPreset) -> Unit,
    onSelectCustomLocation: (SavedCustomLocation) -> Unit,
    onDismiss: () -> Unit
) {
    val orderedCampuses = remember(selectedCampus) {
        listOf(selectedCampus) + ZjuCampusPresets.CAMPUSES.filterNot { it == selectedCampus }
    }
    AppModalDialog(
        title = "为《${course.name}》选择上课教学楼",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (customLocations.isNotEmpty()) {
                val orderedCustomLocs = remember(customLocations, selectedCampus) {
                    customLocations.sortedBy { if (it.campus == selectedCampus) 0 else 1 }
                }
                Text(
                    text = "自定义坐标",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                orderedCustomLocs.forEach { loc ->
                    AppTonalButton(
                        onClick = { onSelectCustomLocation(loc) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${loc.campus} · ${loc.name} (${loc.latitude}, ${loc.longitude})",
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
            orderedCampuses.forEach { campus ->
                val list = presets.filter { it.campus == campus }
                if (list.isNotEmpty()) {
                    Text(
                        text = "${campus}校区",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    list.forEach { preset ->
                        AppTonalButton(
                            onClick = { onSelectPreset(preset) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${preset.buildingName} (${preset.latitude}, ${preset.longitude})",
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
