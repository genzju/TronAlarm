package io.github.genzju.tronalarm.ui

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.genzju.tronalarm.BuildConfig
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.model.AppConfig
import io.github.genzju.tronalarm.data.model.AppThemeMode
import io.github.genzju.tronalarm.data.model.GuardStatistics
import io.github.genzju.tronalarm.data.model.NetworkConnectivityReport
import io.github.genzju.tronalarm.data.model.NetworkProbeStatus
import io.github.genzju.tronalarm.data.model.SignHistoryEntry
import io.github.genzju.tronalarm.ui.components.AppButton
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
import io.github.genzju.tronalarm.ui.theme.modalEntranceEffect
import io.github.genzju.tronalarm.ui.theme.pressBounceClickable
import io.github.genzju.tronalarm.util.AppCacheCleaner
import io.github.genzju.tronalarm.util.DiagnosticLogExporter
import io.github.genzju.tronalarm.util.GithubReleaseInfo
import io.github.genzju.tronalarm.util.HyperOsPermissionHelper
import io.github.genzju.tronalarm.util.UpdateCheckOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class GuardHistoryFilter(val label: String) {
    ALL("全部"),
    AUTO("自动"),
    MANUAL("手动"),
    ABNORMAL("异常")
}

private enum class GuardStatPeriod(val label: String) {
    DAY("今日"),
    MONTH("本月"),
    YEAR("今年"),
    TOTAL("总计")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AlarmSettingsTab(
    app: ZjuRollcallApp,
    config: AppConfig,
    entries: List<SignHistoryEntry>,
    guardStats: GuardStatistics,
    availableUpdate: GithubReleaseInfo? = null,
    onOpenUpdateDialog: (GithubReleaseInfo) -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val status = appStatusColors()
    val fmt = remember {
        DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    }

    var alarmSettingsExpanded by remember { mutableStateOf(false) }
    var selfCheck by remember { mutableStateOf(HyperOsPermissionHelper.inspect(context)) }
    // 必需权限未全通过时初始展开；停留在当前页授权不立即折叠，切换页面重进后若必需权限已全通过则默认折叠（不记忆状态）
    var permissionCheckExpanded by remember { mutableStateOf(!selfCheck.coreAllGood) }
    var moreFeaturesExpanded by remember { mutableStateOf(false) }
    var showAboutPrivacyDialog by remember { mutableStateOf(false) }
    var netTestBusy by remember { mutableStateOf(false) }
    var netTestReport by remember { mutableStateOf<NetworkConnectivityReport?>(null) }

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

    var cacheStats by remember { mutableStateOf<AppCacheCleaner.CacheStats?>(null) }
    var cacheBusy by remember { mutableStateOf(false) }
    var updateCheckBusy by remember { mutableStateOf(false) }
    var updateUpToDateCooldown by remember { mutableStateOf(false) }
    var updateCooldownJob by remember { mutableStateOf<Job?>(null) }
    var exportBusy by remember { mutableStateOf(false) }
    var exportSuccessCooldown by remember { mutableStateOf(false) }
    var exportCooldownJob by remember { mutableStateOf<Job?>(null) }
    var exportedLogDialog by remember { mutableStateOf<Pair<File, String>?>(null) }
    var pendingSaveContent by remember { mutableStateOf<String?>(null) }
    var drillExpanded by remember { mutableStateOf(false) }
    var drillDelaySeconds by remember { mutableIntStateOf(AppConfig.DEFAULT_DRILL_DELAY_SECONDS) }
    val drillCountdown by app.alarmController.testAlarmCountdownFlow.collectAsState()
    var historyFilter by remember { mutableStateOf(GuardHistoryFilter.ALL) }
    var showGuardStatsDialog by remember { mutableStateOf(false) }

    val filteredEntries = remember(entries, historyFilter) {
        when (historyFilter) {
            GuardHistoryFilter.ALL -> entries
            GuardHistoryFilter.AUTO -> entries.filter { it.autoTriggered }
            GuardHistoryFilter.MANUAL -> entries.filter { !it.autoTriggered }
            GuardHistoryFilter.ABNORMAL -> entries.filter { !it.success }
        }
    }

    suspend fun refreshCacheStats() {
        cacheStats = withContext(Dispatchers.IO) {
            AppCacheCleaner.inspectCacheStats(context)
        }
    }

    LaunchedEffect(Unit) {
        refreshCacheStats()
    }

    val saveLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingSaveContent
        pendingSaveContent = null
        if (uri != null && content != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    DiagnosticLogExporter.writeToUri(context, uri, content)
                }
                res.fold(
                    onSuccess = { onShowMessage("日志已保存至所选文件") },
                    onFailure = { onShowMessage("保存日志失败：${it.message}") }
                )
            }
        }
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val data = result.data ?: return@rememberLauncherForActivityResult
        val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        val defaultAlarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        if (pickedUri == null || (defaultAlarmUri != null && pickedUri == defaultAlarmUri)) {
            app.prefsStore.updateConfig {
                it.copy(customAlarmRingtoneUri = "", customAlarmRingtoneTitle = "")
            }
            onShowMessage("已设为系统默认闹钟铃声")
        } else {
            val title = runCatching {
                RingtoneManager.getRingtone(context, pickedUri)?.getTitle(context)?.trim().orEmpty()
            }.getOrDefault("").ifBlank { "自定义闹钟铃声" }
            app.prefsStore.updateConfig {
                it.copy(
                    customAlarmRingtoneUri = pickedUri.toString(),
                    customAlarmRingtoneTitle = title
                )
            }
            onShowMessage("已选择闹钟铃声：$title")
        }
    }

    if (showAboutPrivacyDialog) {
        AboutAndPrivacyDialog(
            amapPrivacyAgreed = config.amapPrivacyAgreed,
            onResetAmapPrivacy = {
                app.prefsStore.updateConfig { it.copy(amapPrivacyAgreed = false) }
                onShowMessage("已重置高德地图隐私授权，下次打开地图选点时将重新征求同意")
            },
            onOpenUrl = { url ->
                InAppWebViewerActivity.openPreferred(
                    context = context,
                    url = url,
                    title = "高德隐私权政策"
                ).onFailure { err ->
                    onShowMessage("无法打开链接：${err.message}")
                }
            },
            onDismiss = { showAboutPrivacyDialog = false }
        )
    }

    if (showGuardStatsDialog) {
        GuardStatisticsDialog(
            stats = guardStats,
            hasHistoryEntries = entries.isNotEmpty(),
            onResetStats = {
                app.prefsStore.resetGuardStatisticsAndHistory()
                onShowMessage("已清零守护统计并清空守护记录")
            },
            onDismiss = { showGuardStatsDialog = false }
        )
    }

    exportedLogDialog?.let { (file, content) ->
        AppModalDialog(
            title = "诊断日志已生成",
            onDismiss = { exportedLogDialog = null },
            actions = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppButton(
                        onClick = {
                            pendingSaveContent = content
                            exportedLogDialog = null
                            saveLogLauncher.launch(file.name)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("保存", maxLines = 1)
                    }
                    AppButton(
                        onClick = {
                            exportedLogDialog = null
                            runCatching {
                                val uri = DiagnosticLogExporter.getShareUri(context, file)
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "TronAlarm 日志 - ${file.name}")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "分享日志"))
                            }.onFailure {
                                onShowMessage("唤起分享失败：${it.message}")
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("分享", maxLines = 1)
                    }
                }
            }
        ) {
            Text(
                text = "文件名：${file.name}\n大小：${AppCacheCleaner.formatBytes(file.length())}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "内容包含脱敏后的配置状态、权限自检结果、完整签到记录及运行事件日志（不含密码与 Cookie）。后续可在「更多功能 -> 清理缓存」中一键删除导出文件。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "分享前建议复查是否包含敏感信息",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    val histAnimMode = LocalAppAnimationMode.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = AppSpacing.PageContentPadding,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.CardGap)
    ) {
        // 1. 闹钟提醒设置（拆分为锁屏全屏弹窗 / 振动 / 闹钟响铃独立开关 + 可折叠线性滑动条一键演练测试）
        item(key = "alarm_settings_card") {
        CollapsibleAppCard(
            title = "闹钟提醒设置",
            expanded = alarmSettingsExpanded,
            onToggle = { alarmSettingsExpanded = !alarmSettingsExpanded },
            collapsedSummary = {
                Text(
                    text = config.collapsedAlarmSettingsSummary(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        ) {
                Spacer(modifier = Modifier.height(AppSpacing.TightGap))

                SettingSwitchRow(
                    title = "锁屏全屏弹窗",
                    subtitle = "锁屏时亮屏并弹出紧急签到面板",
                    checked = config.enableFullscreenAlarm,
                    onCheckedChange = { v ->
                        app.prefsStore.updateConfig { it.copy(enableFullscreenAlarm = v) }
                    }
                )
                SettingSwitchRow(
                    title = "调用振动功能",
                    subtitle = "触发提醒时启用 SOS 循环强震动",
                    checked = config.enableAlarmVibration,
                    onCheckedChange = { v ->
                        app.prefsStore.updateConfig { it.copy(enableAlarmVibration = v) }
                    }
                )
                SettingSwitchRow(
                    title = "调用闹钟功能",
                    subtitle = "使用闹钟声道循环响铃，无视静音模式",
                    checked = config.enableAlarmSound,
                    onCheckedChange = { v ->
                        app.prefsStore.updateConfig { it.copy(enableAlarmSound = v) }
                    }
                )
                ExpandableSection(expanded = config.enableAlarmSound) {
                    SettingSwitchRow(
                        title = "强制使用高音量闹钟声道",
                        subtitle = "响铃时自动拉升闹钟音量至 80%，关闭后恢复",
                        checked = config.forceMaxAlarmVolume,
                        onCheckedChange = { v ->
                            app.prefsStore.updateConfig { it.copy(forceMaxAlarmVolume = v) }
                        }
                    )
                    val hasCustomRingtone = config.customAlarmRingtoneUri.isNotBlank()
                    val ringtoneDisplayName = if (hasCustomRingtone) {
                        config.customAlarmRingtoneTitle.ifBlank { "自定义闹钟铃声" }
                    } else {
                        "系统默认闹钟铃声"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = AppSpacing.SwitchRowVertical),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "闹钟铃声",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = ringtoneDisplayName,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasCustomRingtone) {
                                AppTextButton(
                                    onClick = {
                                        app.prefsStore.updateConfig {
                                            it.copy(customAlarmRingtoneUri = "", customAlarmRingtoneTitle = "")
                                        }
                                        onShowMessage("已恢复系统默认闹钟铃声")
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("默认", fontSize = 12.sp)
                                }
                            }
                            AppOutlinedButton(
                                onClick = {
                                    val defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                                    val existingUri = config.customAlarmRingtoneUri
                                        .takeIf { it.isNotBlank() }
                                        ?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                        ?: defaultUri
                                    val pickerIntent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "选择签到闹钟铃声")
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, defaultUri)
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                                    }
                                    runCatching {
                                        ringtonePickerLauncher.launch(pickerIntent)
                                    }.onFailure { err ->
                                        onShowMessage("无法打开系统铃声选择器：${err.message}")
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("选择", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.TightGap))
                AppDivider()
                Spacer(modifier = Modifier.height(AppSpacing.SectionDividerGap))

                // 可折叠一键演练测试面板（线性 7 档 0s..30s 滑动条，默认 15s，锁屏同样准时唤醒）
                Surface(
                    shape = AppShapes.SubCard,
                    color = appSubCardColor(),
                    border = BorderStroke(1.dp, appSubtleBorderColor()),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AppSpacing.SubCardPadding)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressBounceClickable(
                                    scaleDown = AppMotion.PRESS_SCALE_CARD,
                                    onClick = { drillExpanded = !drillExpanded }
                                ),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Alarm,
                                    contentDescription = null,
                                    tint = AlarmCrimson,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "一键演练测试",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                drillCountdown?.let { rem ->
                                    Text(
                                        text = "· ${rem}s 后触发",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AlarmCrimson
                                    )
                                }
                            }
                            AnimatedExpandChevron(
                                expanded = drillExpanded,
                                contentDescription = if (drillExpanded) "收起一键演练测试" else "展开一键演练测试",
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        ExpandableSection(expanded = drillExpanded) {
                            val drillTickIndex = AppConfig.drillDelayToTickIndex(drillDelaySeconds)
                            val drillMaxIndex = AppConfig.DRILL_DELAY_TICKS.lastIndex

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (drillDelaySeconds == 0) {
                                        "延后时间：立即（0 秒）"
                                    } else {
                                        "延后时间：${drillDelaySeconds} 秒"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppTonalIconButton(
                                        enabled = drillCountdown == null && drillTickIndex > 0,
                                        onClick = {
                                            drillDelaySeconds = AppConfig.tickIndexToDrillDelay(drillTickIndex - 1)
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Remove, contentDescription = "减少延后时间", modifier = Modifier.size(15.dp))
                                    }
                                    AppTonalIconButton(
                                        enabled = drillCountdown == null && drillTickIndex < drillMaxIndex,
                                        onClick = {
                                            drillDelaySeconds = AppConfig.tickIndexToDrillDelay(drillTickIndex + 1)
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = "增加延后时间", modifier = Modifier.size(15.dp))
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            AnchorHighlightedStepSlider(
                                selectedIndex = drillTickIndex,
                                totalTicks = AppConfig.DRILL_DELAY_TICKS.size,
                                highlightAnchors = AppConfig.DRILL_DELAY_TICKS.mapIndexed { idx, sec ->
                                    idx to "${sec}s"
                                },
                                highlightIndices = emptySet(),
                                anchorTapSnapRadius = 0f,
                                onIndexChange = { nextIdx ->
                                    if (drillCountdown == null) {
                                        drillDelaySeconds = AppConfig.tickIndexToDrillDelay(nextIdx)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            Spacer(modifier = Modifier.height(10.dp))
                            if (drillCountdown != null) {
                                AppOutlinedButton(
                                    onClick = { app.alarmController.cancelScheduledTestAlarm() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "取消演练（${drillCountdown} 秒后触发，可先锁屏测试）",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = status.danger.fg
                                    )
                                }
                            } else {
                                AppButton(
                                    onClick = {
                                        app.alarmController.scheduleTestAlarm(drillDelaySeconds) {
                                            app.prefsStore.configFlow.value
                                        }
                                        if (drillDelaySeconds > 0) {
                                            onShowMessage("已设定时演练：${drillDelaySeconds} 秒后触发（可锁屏测试）")
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AlarmCrimson,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Alarm, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (drillDelaySeconds == 0) {
                                            "立即触发闹钟演练"
                                        } else {
                                            "${drillDelaySeconds} 秒后触发闹钟演练"
                                        },
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
        }
        }

        // 2. 权限检查（去除标题 Emoji；支持折叠，必需权限未全部通过时默认展开，全部通过后切换页面默认折叠，不记忆折叠状态）
        item(key = "permission_check_card") {
        val optionalGrantedCount = listOf(
            selfCheck.fineLocationAllowed,
            selfCheck.cameraAllowed,
            selfCheck.clipboardAllowed
        ).count { it }
        val hideRecentsSuffix = if (config.hideFromRecents) " · 已从最近任务隐藏" else ""
        val permissionCollapsedSummary = if (selfCheck.coreAllGood) {
            "必需权限已全部通过 · 可选权限 $optionalGrantedCount/3$hideRecentsSuffix"
        } else {
            "仍有必需权限待开启$hideRecentsSuffix · 点击展开处理"
        }

        CollapsibleAppCard(
            title = "权限检查",
            expanded = permissionCheckExpanded,
            onToggle = { permissionCheckExpanded = !permissionCheckExpanded },
            collapsedSummary = {
                Text(
                    text = permissionCollapsedSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        ) {
                Spacer(modifier = Modifier.height(AppSpacing.CollapsibleContentTop))
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.SubCardItemGap)) {
                    PermissionCheckRows(
                        state = selfCheck,
                        allowClickWhenGranted = true,
                        actions = permissionActions
                    )

                    AppDivider(modifier = Modifier.padding(top = 2.dp))

                    SettingSwitchRow(
                        title = "从最近任务列表隐藏",
                        subtitle = "",
                        checked = config.hideFromRecents,
                        verticalPadding = AppSpacing.SwitchRowSingleLineVertical,
                        onCheckedChange = { enabled ->
                            app.prefsStore.updateConfig { it.copy(hideFromRecents = enabled) }
                            HyperOsPermissionHelper.applyExcludeFromRecents(context, enabled)
                        }
                    )
                }
        }
        }

        // 3. 更多功能（并列「缓存管理」「网络测试」「深色模式」「页面动效」「检查更新」「关于与隐私」，默认折叠、不记忆折叠状态）
        item(key = "more_features_card") {
        val baseCacheSummary = cacheStats?.let { s ->
            "缓存 ${AppCacheCleaner.formatBytes(s.totalBytes)}"
        } ?: "缓存管理"
        val moreCollapsedSummary = if (availableUpdate != null) {
            "$baseCacheSummary · 有新版本 ${availableUpdate.tagName}"
        } else {
            baseCacheSummary
        }

        CollapsibleAppCard(
            title = "更多功能",
            expanded = moreFeaturesExpanded,
            onToggle = { moreFeaturesExpanded = !moreFeaturesExpanded },
            collapsedSummary = {
                Text(
                    text = moreCollapsedSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (availableUpdate != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (availableUpdate != null) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        ) {
                Spacer(modifier = Modifier.height(AppSpacing.CollapsibleContentTop))
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.SubCardItemGap)) {
                    // 3.1 缓存管理（左文右钮垂直居中对齐，消除右上空白与按钮偏下）
                    Surface(
                        shape = AppShapes.SubCard,
                        color = appSubCardColor(),
                        border = BorderStroke(1.dp, appSubtleBorderColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "缓存管理",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = cacheStats?.let { s ->
                                        "当前缓存：${AppCacheCleaner.formatBytes(s.totalBytes)}"
                                    } ?: "正在统计缓存大小...",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                cacheStats?.let { s ->
                                    Text(
                                        text = "（含 ${s.exportedLogCount} 份导出日志，${AppCacheCleaner.formatBytes(s.exportedLogBytes)}）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppOutlinedButton(
                                enabled = !cacheBusy,
                                onClick = {
                                    cacheBusy = true
                                    scope.launch {
                                        val res = try {
                                            AppCacheCleaner.clearAllCaches(context).also {
                                                refreshCacheStats()
                                            }
                                        } finally {
                                            cacheBusy = false
                                        }
                                        onShowMessage(
                                            "已释放 ${AppCacheCleaner.formatBytes(res.freedBytes)}" +
                                                if (res.deletedLogFiles > 0) "（含 ${res.deletedLogFiles} 份导出日志）" else ""
                                        )
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    Icons.Default.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (cacheBusy) "清理中..." else "清理缓存", fontSize = 12.sp)
                            }
                        }
                    }

                    // 3.2 网络测试（左文右钮垂直居中对齐，消除右上空白与按钮偏下）
                    Surface(
                        shape = AppShapes.SubCard,
                        color = appSubCardColor(),
                        border = BorderStroke(1.dp, appSubtleBorderColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "网络测试",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "检测各站点连通性与延迟",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AppOutlinedButton(
                                    enabled = !netTestBusy,
                                    onClick = {
                                        netTestBusy = true
                                        scope.launch {
                                            try {
                                                val transport = HyperOsPermissionHelper.describeActiveNetworkTransport(context)
                                                val report = app.tronClient.runNetworkConnectivityTest(transport)
                                                netTestReport = report
                                            } finally {
                                                netTestBusy = false
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    AnimatedInlineButtonState(stateKey = if (netTestBusy) "BUSY" else "IDLE") { keyState ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (keyState == "BUSY") {
                                                CircularProgressIndicator(
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            } else {
                                                Icon(
                                                    Icons.Default.NetworkCheck,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(if (keyState == "BUSY") "测试中..." else "开始测试", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }

                            var cachedNetReport by remember { mutableStateOf(netTestReport) }
                            if (netTestReport != null) {
                                cachedNetReport = netTestReport
                            }
                            val netAnimMode = LocalAppAnimationMode.current
                            ExpandableSection(expanded = netTestReport != null) {
                                val report = netTestReport ?: cachedNetReport
                                if (report != null) {
                                    val targetOverallColor = when {
                                        !report.coreAvailable -> status.danger.fg
                                        report.items.any { it.status != NetworkProbeStatus.OK } -> status.warning.fg
                                        else -> status.success.fg
                                    }
                                    val overallColor by animateColorAsState(
                                        targetValue = targetOverallColor,
                                        animationSpec = AppMotion.colorSpec(netAnimMode),
                                        label = "netReportOverallColor"
                                    )
                                    AnimatedContent(
                                        targetState = report,
                                        transitionSpec = { AppMotion.inlineStateTransform(netAnimMode) },
                                        label = "netReportRefresh"
                                    ) { shownReport ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(MaterialTheme.colorScheme.surface, AppShapes.SubCard)
                                                .border(1.dp, appSubtleBorderColor(), AppShapes.SubCard)
                                                .padding(AppSpacing.SubCardPadding),
                                            verticalArrangement = Arrangement.spacedBy(AppSpacing.SubCardItemGap)
                                        ) {
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = shownReport.overallSummary,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = overallColor
                                                )
                                                Text(
                                                    text = "当前网络：${shownReport.networkTransportLabel} · 检测于 ${shownReport.checkedAtText}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }

                                            AppDivider()

                                            shownReport.items.forEach { item ->
                                                val (tagText, tagColor) = when (item.status) {
                                                    NetworkProbeStatus.OK -> "正常" to status.success.fg
                                                    NetworkProbeStatus.WARN -> "提示" to status.warning.fg
                                                    NetworkProbeStatus.FAIL -> "异常" to status.danger.fg
                                                }
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = item.name,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Text(
                                                            text = "${item.latencyMs} ms · $tagText",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = tagColor
                                                        )
                                                    }
                                                    Text(
                                                        text = "${item.host} · ${item.detail}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3.3 深色模式（对称并列子块，全局生效）
                    Surface(
                        shape = AppShapes.SubCard,
                        color = appSubCardColor(),
                        border = BorderStroke(1.dp, appSubtleBorderColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "深色模式",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val themeOptions = listOf(
                                    AppThemeMode.LIGHT to Icons.Default.LightMode,
                                    AppThemeMode.DARK to Icons.Default.DarkMode,
                                    AppThemeMode.SYSTEM to Icons.Default.SettingsBrightness
                                )
                                themeOptions.forEach { (mode, iconVec) ->
                                    val selected = config.themeMode == mode
                                    AppSelectChip(
                                        label = mode.displayName,
                                        selected = selected,
                                        verticalPadding = 9.dp,
                                        onClick = {
                                            if (!selected) {
                                                app.prefsStore.updateConfig { it.copy(themeMode = mode) }
                                            }
                                        },
                                        leadingIcon = { tint ->
                                            Icon(
                                                imageVector = iconVec,
                                                contentDescription = null,
                                                tint = tint,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // 3.4 页面动效（全局生效，支持切换 4 种页面切换风格）
                    Surface(
                        shape = AppShapes.SubCard,
                        color = appSubCardColor(),
                        border = BorderStroke(1.dp, appSubtleBorderColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "页面动效",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AppAnimationMode.entries.forEach { animOption ->
                                    val selected = config.animationMode == animOption
                                    AppSelectChip(
                                        label = animOption.displayName,
                                        selected = selected,
                                        fontSize = 11.5.sp,
                                        horizontalPadding = 4.dp,
                                        verticalPadding = 9.dp,
                                        onClick = {
                                            if (!selected) {
                                                app.prefsStore.updateConfig { it.copy(animationMode = animOption) }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // 3.5 检查更新（自动静默每日一次 + 手动点击即时检查 GitHub Releases）
                    Surface(
                        shape = AppShapes.SubCard,
                        color = appSubCardColor(),
                        border = BorderStroke(1.dp, appSubtleBorderColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppSpacing.SubCardPadding),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "版本更新",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (availableUpdate != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                }
                                Text(
                                    text = availableUpdate?.let { rel ->
                                        "发现新版本 ${rel.tagName}（当前 v${BuildConfig.VERSION_NAME}）"
                                    } ?: "当前 v${BuildConfig.VERSION_NAME} · GitHub Releases",
                                    fontSize = 11.sp,
                                    color = if (availableUpdate != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AppOutlinedButton(
                                enabled = !updateCheckBusy && !updateUpToDateCooldown,
                                onClick = {
                                    if (availableUpdate != null) {
                                        onOpenUpdateDialog(availableUpdate)
                                        return@AppOutlinedButton
                                    }
                                    if (updateCheckBusy || updateUpToDateCooldown) return@AppOutlinedButton
                                    updateCheckBusy = true
                                    scope.launch {
                                        val outcome = try {
                                            app.updateChecker.checkForUpdate(isManual = true)
                                        } finally {
                                            updateCheckBusy = false
                                        }
                                        when (outcome) {
                                            is UpdateCheckOutcome.UpdateAvailable -> {
                                                onOpenUpdateDialog(outcome.release)
                                            }
                                            is UpdateCheckOutcome.UpToDate -> {
                                                updateUpToDateCooldown = true
                                                updateCooldownJob?.cancel()
                                                updateCooldownJob = scope.launch {
                                                    delay(3000L)
                                                    updateUpToDateCooldown = false
                                                }
                                            }
                                            is UpdateCheckOutcome.Failed -> {
                                                onShowMessage(outcome.message)
                                            }
                                        }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                val updBtnKey = when {
                                    updateCheckBusy -> "BUSY"
                                    availableUpdate != null -> "NEW"
                                    updateUpToDateCooldown -> "LATEST"
                                    else -> "IDLE"
                                }
                                AnimatedInlineButtonState(stateKey = updBtnKey) { st ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        when (st) {
                                            "BUSY" -> CircularProgressIndicator(
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            "NEW" -> Icon(
                                                imageVector = Icons.Default.Download,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            "LATEST" -> Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = status.success.fg,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            else -> Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = when (st) {
                                                "BUSY" -> "检查中..."
                                                "NEW" -> "去更新"
                                                "LATEST" -> "已是最新"
                                                else -> "检查更新"
                                            },
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3.6 关于与隐私（版本信息、非官方免责声明、隐私与高德 SDK 披露、开源许可）
                    Surface(
                        shape = AppShapes.SubCard,
                        color = appSubCardColor(),
                        border = BorderStroke(1.dp, appSubtleBorderColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppSpacing.SubCardPadding),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "关于与隐私",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "免责声明、隐私与许可",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AppOutlinedButton(
                                onClick = { showAboutPrivacyDialog = true },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("查看详情", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
        }
        }

        // 4. 守护记录 + 统计信息 + 导出日志 + 四档筛选（全部 / 自动 / 手动 / 异常）
        item(key = "history_header") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .animateItemPlacement(AppMotion.intOffsetSpec(histAnimMode)),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "守护记录",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val countLabel = if (historyFilter == GuardHistoryFilter.ALL) {
                    "(${entries.size})"
                } else {
                    "(${filteredEntries.size}/${entries.size})"
                }
                AnimatedInlineButtonState(stateKey = countLabel) { cntLabel ->
                    Text(
                        text = cntLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppTonalButton(
                    onClick = { showGuardStatsDialog = true },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.widthIn(min = 86.dp)
                ) {
                    Text("统计信息", fontSize = 12.sp, maxLines = 1)
                }

                AppTonalButton(
                    enabled = !exportBusy && !exportSuccessCooldown,
                    onClick = {
                        if (exportBusy || exportSuccessCooldown) return@AppTonalButton
                        exportBusy = true
                        scope.launch {
                            val res = try {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        DiagnosticLogExporter.exportToCacheFile(context, app)
                                    }
                                }.also {
                                    refreshCacheStats()
                                }
                            } finally {
                                exportBusy = false
                            }
                            res.fold(
                                onSuccess = { pair ->
                                    exportedLogDialog = pair
                                    exportSuccessCooldown = true
                                    exportCooldownJob?.cancel()
                                    exportCooldownJob = scope.launch {
                                        delay(3000L)
                                        exportSuccessCooldown = false
                                    }
                                },
                                onFailure = { err -> onShowMessage("导出日志失败：${err.message}") }
                            )
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.widthIn(min = 86.dp)
                ) {
                    val exportBtnKey = when {
                        exportBusy -> "BUSY"
                        exportSuccessCooldown -> "DONE"
                        else -> "IDLE"
                    }
                    AnimatedInlineButtonState(stateKey = exportBtnKey) { expState ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            when (expState) {
                                "BUSY" -> {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("生成中...", fontSize = 12.sp, maxLines = 1)
                                }
                                "DONE" -> {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("导出成功", fontSize = 12.sp, maxLines = 1)
                                }
                                else -> {
                                    Text("导出日志", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        if (entries.isNotEmpty()) {
            item(key = "history_filter_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItemPlacement(AppMotion.intOffsetSpec(histAnimMode)),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)
                ) {
                    GuardHistoryFilter.entries.forEach { option ->
                        AppSelectChip(
                            label = option.label,
                            selected = historyFilter == option,
                            fontSize = 12.sp,
                            verticalPadding = 6.dp,
                            onClick = { historyFilter = option },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (filteredEntries.isEmpty()) {
            item(key = "history_empty") {
                AppCard(
                    contentPadding = AppSpacing.EmptyCardPadding,
                    modifier = Modifier
                        .animateItemPlacement(AppMotion.intOffsetSpec(histAnimMode))
                        .modalEntranceEffect()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = if (entries.isEmpty()) {
                                "暂无守护记录"
                            } else {
                                "「${historyFilter.label}」分类下暂无记录"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(filteredEntries, key = { it.id }) { item ->
                AppCard(
                    contentPadding = AppSpacing.CompactCardPadding,
                    modifier = Modifier.animateItemPlacement(AppMotion.intOffsetSpec(histAnimMode))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (item.success) Icons.Default.CheckCircle else Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = if (item.success) status.success.fg else status.danger.fg,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = item.courseTitle,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            text = fmt.format(Instant.ofEpochMilli(item.timestampMillis)),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "[${item.type.displayName} · ${if (item.autoTriggered) "自动调度" else "手动提交"}] ${item.detail}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun GuardStatisticsDialog(
    stats: GuardStatistics,
    hasHistoryEntries: Boolean,
    onResetStats: () -> Unit,
    onDismiss: () -> Unit
) {
    val status = appStatusColors()
    val today = remember { LocalDate.now() }
    var selectedPeriod by remember { mutableStateOf(GuardStatPeriod.DAY) }
    var confirmReset by remember { mutableStateOf(false) }
    var resetCountdownSec by remember { mutableIntStateOf(0) }

    LaunchedEffect(confirmReset) {
        if (confirmReset) {
            for (sec in 3 downTo 1) {
                resetCountdownSec = sec
                delay(1_000L)
            }
            resetCountdownSec = 0
        } else {
            resetCountdownSec = 0
        }
    }

    val dayBucket = remember(stats, today) { stats.todayBucket(today) }
    val monthBucket = remember(stats, today) { stats.monthBucket(today) }
    val yearBucket = remember(stats, today) { stats.yearBucket(today) }
    val totalBucket = remember(stats) { stats.totalBucket() }
    val recent7 = remember(stats, today) { stats.recentDailySeries(days = 7, today = today) }
    val canResetAny = totalBucket.polls > 0L || totalBucket.totalSigns > 0L || hasHistoryEntries

    val activeBucket = when (selectedPeriod) {
        GuardStatPeriod.DAY -> dayBucket
        GuardStatPeriod.MONTH -> monthBucket
        GuardStatPeriod.YEAR -> yearBucket
        GuardStatPeriod.TOTAL -> totalBucket
    }

    fun formatRate(pct: Double, hasData: Boolean): String =
        if (!hasData) "--" else String.format(Locale.US, "%.1f%%", pct)

    AppModalDialog(
        title = "守护统计信息",
        onDismiss = onDismiss,
        actions = {
            if (confirmReset && canResetAny) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "清零统计将同步清空全部守护记录，且不可撤销",
                        fontSize = 11.5.sp,
                        color = status.danger.fg,
                        fontWeight = FontWeight.Medium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppOutlinedButton(
                            onClick = { confirmReset = false },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                        ) {
                            Text("取消", fontSize = 12.sp)
                        }
                        AppButton(
                            enabled = resetCountdownSec == 0,
                            onClick = {
                                confirmReset = false
                                onResetStats()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AlarmCrimson,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                        ) {
                            Text(
                                text = if (resetCountdownSec > 0) "确认清零 (${resetCountdownSec}s)" else "确认清零",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (stats.firstRecordedDateIso.isNotBlank()) {
                            "统计自 ${stats.firstRecordedDateIso}"
                        } else {
                            "尚无统计记录"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (canResetAny) {
                        AppOutlinedButton(
                            onClick = {
                                resetCountdownSec = 3
                                confirmReset = true
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("清零统计", fontSize = 12.sp, color = status.danger.fg)
                        }
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.CollapsibleContentTop)
        ) {
            // 周期切换栏：今日 / 本月 / 今年 / 总计
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)
            ) {
                GuardStatPeriod.entries.forEach { period ->
                    AppSelectChip(
                        label = period.label,
                        selected = selectedPeriod == period,
                        fontSize = 12.sp,
                        verticalPadding = 6.dp,
                        onClick = { selectedPeriod = period },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 选中周期的核心双卡（轮询次数 + 签到结果）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap)
            ) {
                StatHeroCard(
                    title = "${selectedPeriod.label}轮询",
                    primaryValue = "${activeBucket.polls}",
                    unitText = "次",
                    successCount = activeBucket.pollSuccess,
                    failureCount = activeBucket.pollFailure,
                    rateLabel = "成功率 ${formatRate(activeBucket.pollSuccessRatePct, activeBucket.polls > 0L)}",
                    successFraction = if (activeBucket.polls > 0L) {
                        (activeBucket.pollSuccess.toFloat() / activeBucket.polls.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    },
                    modifier = Modifier.weight(1f)
                )
                StatHeroCard(
                    title = "${selectedPeriod.label}签到",
                    primaryValue = "${activeBucket.totalSigns}",
                    unitText = "次",
                    successCount = activeBucket.signSuccess,
                    failureCount = activeBucket.signFailure,
                    rateLabel = "成功率 ${formatRate(activeBucket.signSuccessRatePct, activeBucket.totalSigns > 0L)}",
                    successFraction = if (activeBucket.totalSigns > 0L) {
                        (activeBucket.signSuccess.toFloat() / activeBucket.totalSigns.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // 近 7 日轮询趋势迷你柱状图（绿色成功 + 红色失败堆叠）
            Surface(
                shape = AppShapes.SubCard,
                color = appSubCardColor(),
                border = BorderStroke(1.dp, appSubtleBorderColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(AppSpacing.SubCardPadding),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)
                ) {
                    val maxPolls = (recent7.maxOfOrNull { it.second.polls } ?: 0L).coerceAtLeast(1L)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "近 7 日轮询趋势",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "峰值 ${recent7.maxOfOrNull { it.second.polls } ?: 0L} 次/日",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val okColor = status.success.dot
                    val failColor = status.danger.dot
                    val emptyBarColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                    ) {
                        val count = recent7.size.coerceAtLeast(1)
                        val slotW = size.width / count
                        val barW = (slotW * 0.48f).coerceIn(10f, 32f)
                        val corner = CornerRadius(6f, 6f)
                        val minBarH = 4.dp.toPx()

                        recent7.forEachIndexed { index, (_, bucket) ->
                            val x = slotW * index + (slotW - barW) * 0.5f
                            if (bucket.polls <= 0L) {
                                drawRoundRect(
                                    color = emptyBarColor,
                                    topLeft = Offset(x, size.height - minBarH),
                                    size = Size(barW, minBarH),
                                    cornerRadius = corner
                                )
                            } else {
                                val totalH = ((bucket.polls.toFloat() / maxPolls.toFloat()) * size.height)
                                    .coerceAtLeast(minBarH)
                                val topY = size.height - totalH
                                val failH = if (bucket.pollFailure > 0L) {
                                    (totalH * (bucket.pollFailure.toFloat() / bucket.polls.toFloat()))
                                        .coerceAtLeast(3.dp.toPx())
                                        .coerceAtMost(totalH)
                                } else {
                                    0f
                                }
                                val okH = (totalH - failH).coerceAtLeast(0f)
                                if (okH > 0f) {
                                    drawRoundRect(
                                        color = okColor,
                                        topLeft = Offset(x, topY + failH),
                                        size = Size(barW, okH),
                                        cornerRadius = corner
                                    )
                                }
                                if (failH > 0f) {
                                    drawRoundRect(
                                        color = failColor,
                                        topLeft = Offset(x, topY),
                                        size = Size(barW, failH),
                                        cornerRadius = corner
                                    )
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        recent7.forEachIndexed { idx, (d, _) ->
                            Text(
                                text = if (idx == recent7.lastIndex) "今日" else "${d.monthValue}/${d.dayOfMonth}",
                                fontSize = 10.sp,
                                color = if (idx == recent7.lastIndex) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = if (idx == recent7.lastIndex) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatHeroCard(
    title: String,
    primaryValue: String,
    unitText: String,
    successCount: Long,
    failureCount: Long,
    rateLabel: String,
    successFraction: Float,
    modifier: Modifier = Modifier
) {
    val status = appStatusColors()
    Surface(
        shape = AppShapes.SubCard,
        color = appSubCardColor(),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppSpacing.SubCardPadding),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = primaryValue,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = unitText,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
            Text(
                text = "成功 $successCount · 失败 $failureCount",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(
                        if (successCount + failureCount > 0L) status.danger.bg else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
            ) {
                if (successFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(successFraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(status.success.dot)
                    )
                }
            }
            Text(
                text = rateLabel,
                fontSize = 10.5.sp,
                color = if (failureCount > 0L) status.warning.fg else status.success.fg,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
