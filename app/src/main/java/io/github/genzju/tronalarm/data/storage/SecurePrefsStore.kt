package io.github.genzju.tronalarm.data.storage

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.model.AppConfig
import io.github.genzju.tronalarm.data.model.AppThemeMode
import io.github.genzju.tronalarm.data.model.AutoSignWaitMode
import io.github.genzju.tronalarm.data.model.CampusLocationPreset
import io.github.genzju.tronalarm.data.model.CourseLocationBinding
import io.github.genzju.tronalarm.data.model.CourseScheduleSlot
import io.github.genzju.tronalarm.data.model.CustomPollingWindow
import io.github.genzju.tronalarm.data.model.GuardStatistics
import io.github.genzju.tronalarm.data.model.PollingScheduleMode
import io.github.genzju.tronalarm.data.model.PresetCoordinateOverride
import io.github.genzju.tronalarm.data.model.RadarLocationExportBundle
import io.github.genzju.tronalarm.data.model.SavedAccountSummary
import io.github.genzju.tronalarm.data.model.SavedCustomLocation
import io.github.genzju.tronalarm.data.model.SignHistoryEntry
import io.github.genzju.tronalarm.data.model.ZjuAcademicCalendarConfig
import io.github.genzju.tronalarm.data.model.ZjuCampusPresets
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 本地配置与凭证安全存储：
 * - 浙大通行证密码与会话 Cookie 使用 AndroidKeyStore 硬件级 AES-256-GCM 加密存储
 * - 提供响应式 StateFlow 供前台服务与 Compose UI 实时同步状态
 * - 支持校区预设经纬度微调覆盖存储、本学期课表上课时段缓存与旧版本配置平滑迁移
 */
class SecurePrefsStore(context: Context) {

    /**
     * 加密保存的多账号完整记录（整份列表经 AndroidKeyStore AES-256-GCM 加密存放）
     */
    data class StoredAccountRecord(
        val accountId: String,
        val studentId: String = "",
        val displayName: String = "",
        val password: String = "",
        val cookiesJson: String = "",
        val lastUsedMillis: Long = System.currentTimeMillis(),
        val deviceId: String = "",
        val consecutiveAuthFailures: Int = 0,
        val consecutiveDefinitiveAuthFailures: Int = 0,
        val needsRelogin: Boolean = false,
        val reloginReason: String = ""
    ) {
        fun toSummary(): SavedAccountSummary = SavedAccountSummary(
            accountId = accountId,
            studentId = studentId,
            displayName = displayName,
            hasSavedPassword = password.isNotEmpty(),
            hasSavedCookies = cookiesJson.isNotBlank(),
            lastUsedMillis = lastUsedMillis,
            needsRelogin = needsRelogin,
            reloginReason = reloginReason,
            consecutiveAuthFailures = consecutiveAuthFailures,
            consecutiveDefinitiveAuthFailures = consecutiveDefinitiveAuthFailures
        )
    }

    data class AuthFailureTransition(
        val consecutiveFailures: Int,
        val consecutiveDefinitiveFailures: Int,
        val needsRelogin: Boolean,
        val newlyTripped: Boolean,
        val reason: String
    )

    data class RadarLocationImportSummary(
        val customLocationCount: Int,
        val presetOverrideCount: Int,
        val courseBindingCount: Int,
        val customCampusName: String
    )

    /**
     * 按账号隔离保存的本学期课表、勾选过滤状态与自定义课表外轮询时段
     */
    data class StoredAccountScheduleBucket(
        val slots: List<CourseScheduleSlot> = emptyList(),
        val meta: String = "",
        val excludedCourses: List<String> = emptyList(),
        val customPollingWindows: List<CustomPollingWindow> = emptyList()
    )

    /**
     * 按账号隔离保存的「签到守护」与「浙大与定位」设置（闹钟设置页保持全局通用）
     */
    data class StoredAccountProfileSettings(
        val pollingScheduleMode: PollingScheduleMode = PollingScheduleMode.ALL_TIME,
        val pollIntervalSeconds: Int = AppConfig.DEFAULT_POLL_INTERVAL_SECONDS,
        val autoSignNormal: Boolean = true,
        val autoSignRadar: Boolean = true,
        val alarmOnNumberRollcall: Boolean = true,
        val alarmOnQrRollcall: Boolean = true,
        val tryFallbackPresetsOnRadarFail: Boolean = false,
        val monitorExamReminder: Boolean = false,
        val waitBeforeAutoSignEnabled: Boolean = false,
        val autoSignWaitMode: AutoSignWaitMode = AutoSignWaitMode.PERCENTAGE,
        val autoSignWaitPercent: Int = AppConfig.DEFAULT_WAIT_PERCENT,
        val autoSignWaitCount: Int = AppConfig.DEFAULT_WAIT_COUNT,
        val zhiyunAlarmPreloadEnabled: Boolean = true,
        val zhiyunPreloadRetentionMinutes: Double = AppConfig.DEFAULT_ZHIYUN_PRELOAD_MINUTES,
        val zhiyunPreloadWifiOnly: Boolean = false,
        val selectedCampus: String = ZjuCampusPresets.CAMPUS_ZIJINGANG,
        val customCampusName: String = "",
        val defaultPresetId: String = "zjg_east",
        val savedCustomLocations: List<SavedCustomLocation> = emptyList(),
        val selectedCustomLocationId: String = "",
        val customLatitude: Double = DEFAULT_CUSTOM_LATITUDE,
        val customLongitude: Double = DEFAULT_CUSTOM_LONGITUDE,
        val useCustomDefaultLocation: Boolean = false,
        val customLocationConfigured: Boolean = false,
        val presetOverrides: Map<String, PresetCoordinateOverride> = emptyMap(),
        val courseBindings: List<CourseLocationBinding> = emptyList()
    )

    private data class RawStoredAccountProfileSettings(
        val pollingScheduleMode: PollingScheduleMode? = null,
        val pollIntervalSeconds: Int? = null,
        val autoSignNormal: Boolean? = null,
        val autoSignRadar: Boolean? = null,
        val alarmOnNumberRollcall: Boolean? = null,
        val alarmOnQrRollcall: Boolean? = null,
        val tryFallbackPresetsOnRadarFail: Boolean? = null,
        val monitorExamReminder: Boolean? = null,
        val waitBeforeAutoSignEnabled: Boolean? = null,
        val autoSignWaitMode: AutoSignWaitMode? = null,
        val autoSignWaitPercent: Int? = null,
        val autoSignWaitCount: Int? = null,
        val zhiyunAlarmPreloadEnabled: Boolean? = null,
        val zhiyunPreloadRetentionMinutes: Double? = null,
        val zhiyunPreloadWifiOnly: Boolean? = null,
        val selectedCampus: String? = null,
        val customCampusName: String? = null,
        val defaultPresetId: String? = null,
        val savedCustomLocations: List<SavedCustomLocation?>? = null,
        val selectedCustomLocationId: String? = null,
        val customLatitude: Double? = null,
        val customLongitude: Double? = null,
        val useCustomDefaultLocation: Boolean? = null,
        val customLocationConfigured: Boolean? = null,
        val presetOverrides: Map<String?, PresetCoordinateOverride?>? = null,
        val courseBindings: List<CourseLocationBinding?>? = null
    )

    private data class RawStoredAccountRecord(
        val accountId: String? = null,
        val studentId: String? = null,
        val displayName: String? = null,
        val password: String? = null,
        val cookiesJson: String? = null,
        val lastUsedMillis: Long? = null,
        val deviceId: String? = null,
        val consecutiveAuthFailures: Int? = null,
        val consecutiveDefinitiveAuthFailures: Int? = null,
        val needsRelogin: Boolean? = null,
        val reloginReason: String? = null
    )

    private data class RawStoredAccountScheduleBucket(
        val slots: List<CourseScheduleSlot?>? = null,
        val meta: String? = null,
        val excludedCourses: List<String?>? = null,
        val customPollingWindows: List<CustomPollingWindow?>? = null
    )

    private data class RawRadarLocationExportBundle(
        val version: Int? = null,
        val selectedCampus: String? = null,
        val customCampusName: String? = null,
        val defaultPresetId: String? = null,
        val useCustomDefaultLocation: Boolean? = null,
        val selectedCustomLocationId: String? = null,
        val presetOverrides: Map<String?, PresetCoordinateOverride?>? = null,
        val savedCustomLocations: List<SavedCustomLocation?>? = null,
        val courseBindings: List<CourseLocationBinding?>? = null
    )

    private val vaultLock = Any()
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val prettyGson: Gson by lazy {
        com.google.gson.GsonBuilder().setPrettyPrinting().create()
    }
    private var cachedVaultRecords: List<StoredAccountRecord>? = null
    private var cachedScheduleBucketsMap: MutableMap<String, StoredAccountScheduleBucket>? = null
    private var cachedProfileSettingsMap: MutableMap<String, StoredAccountProfileSettings>? = null
    private var cachedKnownCourseNames: MutableMap<Long, String>? = null

    private val _configFlow = MutableStateFlow(loadConfigInternal())
    val configFlow: StateFlow<AppConfig> = _configFlow.asStateFlow()

    private val _presetOverridesFlow = MutableStateFlow(loadPresetOverridesInternal())
    val presetOverridesFlow: StateFlow<Map<String, PresetCoordinateOverride>> =
        _presetOverridesFlow.asStateFlow()

    private val _courseBindingsFlow = MutableStateFlow(loadCourseBindingsInternal())
    val courseBindingsFlow: StateFlow<List<CourseLocationBinding>> = _courseBindingsFlow.asStateFlow()

    private val _courseSchedulesFlow = MutableStateFlow(loadCourseSchedulesInternal())
    val courseSchedulesFlow: StateFlow<List<CourseScheduleSlot>> = _courseSchedulesFlow.asStateFlow()

    private val _scheduleSyncMetaFlow = MutableStateFlow(
        prefs.getString(KEY_SCHEDULE_SYNC_META, null).orEmpty()
    )
    val scheduleSyncMetaFlow: StateFlow<String> = _scheduleSyncMetaFlow.asStateFlow()

    private val _excludedPollingCoursesFlow = MutableStateFlow(loadExcludedPollingCoursesInternal())
    val excludedPollingCoursesFlow: StateFlow<Set<String>> = _excludedPollingCoursesFlow.asStateFlow()

    private val _customPollingWindowsFlow = MutableStateFlow(loadCustomPollingWindowsInternal())
    val customPollingWindowsFlow: StateFlow<List<CustomPollingWindow>> = _customPollingWindowsFlow.asStateFlow()

    private val _academicCalendarFlow = MutableStateFlow(loadAcademicCalendarInternal())
    val academicCalendarFlow: StateFlow<ZjuAcademicCalendarConfig?> = _academicCalendarFlow.asStateFlow()

    private val _historyFlow = MutableStateFlow(loadHistoryInternal())
    val historyFlow: StateFlow<List<SignHistoryEntry>> = _historyFlow.asStateFlow()

    private val _guardStatsFlow = MutableStateFlow(loadGuardStatisticsInternal())
    val guardStatsFlow: StateFlow<GuardStatistics> = _guardStatsFlow.asStateFlow()

    private val _activeAccountIdFlow = MutableStateFlow(prefs.getString(KEY_ACTIVE_ACCOUNT_ID, "").orEmpty())
    val activeAccountIdFlow: StateFlow<String> = _activeAccountIdFlow.asStateFlow()

    private val _savedAccountsFlow = MutableStateFlow<List<SavedAccountSummary>>(emptyList())
    val savedAccountsFlow: StateFlow<List<SavedAccountSummary>> = _savedAccountsFlow.asStateFlow()

    init {
        migrateLegacyAccountIfNeeded()
        val vaultUnreadable = isVaultCiphertextUnreadableLocked()
        val vaultRecords = if (vaultUnreadable) emptyList() else loadVaultRecordsLocked()
        _savedAccountsFlow.value = sortAccountRecordsLexicographically(vaultRecords)
            .map { it.toSummary() }

        var activeId = _activeAccountIdFlow.value
        if (!vaultUnreadable) {
            if (activeId.isNotBlank() && vaultRecords.none { it.accountId == activeId }) {
                activeId = ""
                _activeAccountIdFlow.value = ""
                prefs.edit().remove(KEY_ACTIVE_ACCOUNT_ID).apply()
            }
            if (activeId.isBlank()) {
                prefs.edit()
                    .remove(KEY_ENC_COOKIES)
                    .remove(KEY_ENC_PASSWORD)
                    .apply()
            }
        } else {
            DiagnosticLogBuffer.log("CRYPTO", "启动时多账号加密金库暂时不可读，已跳过自动清理以保护现存账号与配置")
        }

        // 确保当前账号已有课表与独立设置桶，平滑兼容旧版本升级
        if (activeId.isNotBlank()) {
            if (_courseSchedulesFlow.value.isNotEmpty() || _customPollingWindowsFlow.value.isNotEmpty()) {
                persistScheduleBucketForAccountLocked(
                    activeId,
                    StoredAccountScheduleBucket(
                        slots = _courseSchedulesFlow.value,
                        meta = _scheduleSyncMetaFlow.value,
                        excludedCourses = _excludedPollingCoursesFlow.value.toList(),
                        customPollingWindows = _customPollingWindowsFlow.value
                    )
                )
            }
            if (loadProfileSettingsForAccountLocked(activeId) == null) {
                persistCurrentProfileSettingsToAccountLocked(activeId)
            }
        }
    }

    val deviceId: String
        get() {
            val existing = prefs.getString(KEY_DEVICE_ID, null)
            if (!existing.isNullOrBlank()) return existing
            val generated = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
            return generated
        }

    var monitorEnabledByUser: Boolean
        get() = prefs.getBoolean(KEY_MONITOR_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_MONITOR_ENABLED, value).apply()

    var lastUpdateCheckMillis: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK_MILLIS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MILLIS, value).apply()

    var ignoredUpdateTag: String
        get() = prefs.getString(KEY_IGNORED_UPDATE_TAG, null).orEmpty()
        set(value) = prefs.edit().putString(KEY_IGNORED_UPDATE_TAG, value).apply()

    fun getLastDailyOnlineCheckDate(): String =
        prefs.getString(KEY_LAST_DAILY_ONLINE_CHECK_DATE, null).orEmpty()

    /**
     * 原子认领指定自然日（yyyy-MM-dd）的自动在线状态检测配额，保证每日至多自动检测一次。
     */
    fun tryClaimDailyOnlineCheckForDate(dateKey: String): Boolean {
        if (dateKey.isBlank()) return false
        synchronized(vaultLock) {
            val last = prefs.getString(KEY_LAST_DAILY_ONLINE_CHECK_DATE, null).orEmpty()
            if (last == dateKey) return false
            prefs.edit().putString(KEY_LAST_DAILY_ONLINE_CHECK_DATE, dateKey).apply()
            return true
        }
    }

    fun getLastDailyCalendarSyncDate(): String =
        prefs.getString(KEY_LAST_DAILY_CALENDAR_SYNC_DATE, null).orEmpty()

    fun tryClaimDailyCalendarSyncForDate(dateKey: String): Boolean {
        if (dateKey.isBlank()) return false
        synchronized(vaultLock) {
            val last = prefs.getString(KEY_LAST_DAILY_CALENDAR_SYNC_DATE, null).orEmpty()
            if (last == dateKey) return false
            prefs.edit().putString(KEY_LAST_DAILY_CALENDAR_SYNC_DATE, dateKey).apply()
            return true
        }
    }

    fun markDailyCalendarSyncForDate(dateKey: String) {
        if (dateKey.isBlank()) return
        synchronized(vaultLock) {
            prefs.edit().putString(KEY_LAST_DAILY_CALENDAR_SYNC_DATE, dateKey).apply()
        }
    }

    fun releaseDailyCalendarSyncClaimIfMatches(dateKey: String) {
        if (dateKey.isBlank()) return
        synchronized(vaultLock) {
            if (prefs.getString(KEY_LAST_DAILY_CALENDAR_SYNC_DATE, null) == dateKey) {
                prefs.edit().remove(KEY_LAST_DAILY_CALENDAR_SYNC_DATE).apply()
            }
        }
    }

    fun recordPollStat(success: Boolean, today: java.time.LocalDate = java.time.LocalDate.now()) {
        synchronized(vaultLock) {
            val updated = _guardStatsFlow.value.recordPoll(success = success, today = today)
            prefs.edit().putString(KEY_GUARD_STATISTICS, gson.toJson(updated)).apply()
            _guardStatsFlow.value = updated
        }
    }

    fun recordSignStat(success: Boolean, today: java.time.LocalDate = java.time.LocalDate.now()) {
        synchronized(vaultLock) {
            val updated = _guardStatsFlow.value.recordSign(success = success, today = today)
            prefs.edit().putString(KEY_GUARD_STATISTICS, gson.toJson(updated)).apply()
            _guardStatsFlow.value = updated
        }
    }

    fun resetGuardStatisticsAndHistory() {
        synchronized(vaultLock) {
            prefs.edit()
                .remove(KEY_GUARD_STATISTICS)
                .remove(KEY_HISTORY)
                .apply()
            _guardStatsFlow.value = GuardStatistics()
            _historyFlow.value = emptyList()
        }
    }

    fun updateConfig(transform: (AppConfig) -> AppConfig) {
        synchronized(vaultLock) {
            updateConfigLocked(transform)
        }
    }

    private fun updateConfigLocked(transform: (AppConfig) -> AppConfig) {
        val rawUpdated = transform(_configFlow.value)
        val activeId = _activeAccountIdFlow.value
        val normalizedPresetId = ZjuCampusPresets.normalizeId(rawUpdated.defaultPresetId)
        val cleanCustomCampus = sanitizeCustomCampusName(rawUpdated.customCampusName)
        val safeCampus = ZjuCampusPresets.normalizeCampus(
            rawUpdated.selectedCampus,
            fallbackPresetId = normalizedPresetId,
            customCampusName = cleanCustomCampus
        )
        val cleanCustomLocs = sanitizeCustomLocations(rawUpdated.savedCustomLocations, cleanCustomCampus)
        val safeSelectedCustomId = rawUpdated.selectedCustomLocationId
            .takeIf { id -> id.isNotBlank() && cleanCustomLocs.any { it.id == id } }
            .orEmpty()
        val selectedCustom = cleanCustomLocs.firstOrNull { it.id == safeSelectedCustomId }
        val updated = rawUpdated.copy(
            pollIntervalSeconds = AppConfig.snapPollIntervalSeconds(rawUpdated.pollIntervalSeconds),
            selectedCampus = safeCampus,
            customCampusName = cleanCustomCampus,
            defaultPresetId = normalizedPresetId,
            savedCustomLocations = cleanCustomLocs,
            selectedCustomLocationId = safeSelectedCustomId,
            customLatitude = selectedCustom?.latitude ?: sanitizeLatitude(rawUpdated.customLatitude),
            customLongitude = selectedCustom?.longitude ?: sanitizeLongitude(rawUpdated.customLongitude),
            customLocationConfigured = if (selectedCustom != null) true else rawUpdated.customLocationConfigured,
            useCustomDefaultLocation = rawUpdated.useCustomDefaultLocation && (selectedCustom != null || rawUpdated.customLocationConfigured),
            autoSignWaitPercent = rawUpdated.autoSignWaitPercent.coerceIn(AppConfig.MIN_WAIT_PERCENT, AppConfig.MAX_WAIT_PERCENT),
            autoSignWaitCount = rawUpdated.autoSignWaitCount.coerceIn(AppConfig.MIN_WAIT_COUNT, AppConfig.MAX_WAIT_COUNT),
            zhiyunPreloadRetentionMinutes = AppConfig.sanitizeZhiyunPreloadMinutes(rawUpdated.zhiyunPreloadRetentionMinutes)
        )
        prefs.edit().putString(KEY_APP_CONFIG, gson.toJson(updated)).apply()
        _configFlow.value = updated
        if (activeId.isNotBlank()) {
            persistCurrentProfileSettingsToAccountLocked(activeId)
        }
    }

    /**
     * 导出当前账号的雷达定位设置（校区、自定义校区、预设微调、自定义坐标、课程教学楼绑定）为可读 JSON
     */
    fun exportRadarLocationSettingsJson(): String = synchronized(vaultLock) {
        val cfg = _configFlow.value
        val bundle = RadarLocationExportBundle(
            version = 1,
            selectedCampus = cfg.selectedCampus,
            customCampusName = cfg.customCampusName,
            defaultPresetId = cfg.defaultPresetId,
            useCustomDefaultLocation = cfg.useCustomDefaultLocation,
            selectedCustomLocationId = cfg.selectedCustomLocationId,
            presetOverrides = _presetOverridesFlow.value,
            savedCustomLocations = cfg.savedCustomLocations,
            courseBindings = _courseBindingsFlow.value
        )
        prettyGson.toJson(bundle)
    }

    /**
     * 导入雷达定位设置 JSON 并完整校验坐标、校区与课程绑定后落库生效
     */
    fun importRadarLocationSettingsJson(rawJson: String): Result<RadarLocationImportSummary> {
        val parsed = parseRadarLocationExportBundle(gson, rawJson)
            ?: return Result.failure(IllegalArgumentException("文件格式无效，请选择 TronAlarm 导出的雷达定位 JSON 文件"))
        synchronized(vaultLock) {
            val editor = prefs.edit()
            if (parsed.presetOverrides.isEmpty()) {
                editor.remove(KEY_PRESET_OVERRIDES)
            } else {
                editor.putString(KEY_PRESET_OVERRIDES, gson.toJson(parsed.presetOverrides))
            }
            if (parsed.courseBindings.isEmpty()) {
                editor.remove(KEY_COURSE_BINDINGS)
            } else {
                editor.putString(KEY_COURSE_BINDINGS, gson.toJson(parsed.courseBindings))
            }
            editor.apply()
            _presetOverridesFlow.value = parsed.presetOverrides
            _courseBindingsFlow.value = parsed.courseBindings

            updateConfigLocked { cfg ->
                val selectedLoc = parsed.savedCustomLocations.firstOrNull { it.id == parsed.selectedCustomLocationId }
                cfg.copy(
                    selectedCampus = parsed.selectedCampus,
                    customCampusName = parsed.customCampusName,
                    defaultPresetId = parsed.defaultPresetId,
                    savedCustomLocations = parsed.savedCustomLocations,
                    selectedCustomLocationId = selectedLoc?.id.orEmpty(),
                    useCustomDefaultLocation = parsed.useCustomDefaultLocation && selectedLoc != null,
                    customLocationConfigured = selectedLoc != null,
                    customLatitude = selectedLoc?.latitude ?: cfg.customLatitude,
                    customLongitude = selectedLoc?.longitude ?: cfg.customLongitude
                )
            }
            if (parsed.courseBindings.isNotEmpty()) {
                recordKnownCourseNames(parsed.courseBindings.map { it.courseId to it.courseName })
            }
        }
        return Result.success(
            RadarLocationImportSummary(
                customLocationCount = parsed.savedCustomLocations.size,
                presetOverrideCount = parsed.presetOverrides.size,
                courseBindingCount = parsed.courseBindings.size,
                customCampusName = parsed.customCampusName
            )
        )
    }

    fun upsertPresetOverride(presetId: String, latitude: Double, longitude: Double) {
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
            return
        }
        val normalizedId = ZjuCampusPresets.normalizeId(presetId)
        synchronized(vaultLock) {
            val current = _presetOverridesFlow.value.toMutableMap()
            current[normalizedId] = PresetCoordinateOverride(
                presetId = normalizedId,
                latitude = latitude,
                longitude = longitude
            )
            prefs.edit().putString(KEY_PRESET_OVERRIDES, gson.toJson(current)).apply()
            _presetOverridesFlow.value = current
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistCurrentProfileSettingsToAccountLocked(activeId)
            }
        }
    }

    fun resetPresetOverride(presetId: String) {
        val normalizedId = ZjuCampusPresets.normalizeId(presetId)
        synchronized(vaultLock) {
            val current = _presetOverridesFlow.value.toMutableMap()
            current.remove(normalizedId)
            prefs.edit().putString(KEY_PRESET_OVERRIDES, gson.toJson(current)).apply()
            _presetOverridesFlow.value = current
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistCurrentProfileSettingsToAccountLocked(activeId)
            }
        }
    }

    fun resolvePreset(presetId: String): CampusLocationPreset =
        ZjuCampusPresets.findById(presetId, _presetOverridesFlow.value)

    fun resolveAllPresets(): List<CampusLocationPreset> =
        ZjuCampusPresets.allWithOverrides(_presetOverridesFlow.value)

    fun saveCourseSchedulesForAccount(
        accountId: String,
        slots: List<CourseScheduleSlot>,
        syncSummary: String
    ) {
        val sorted = slots.sortedWith(
            compareBy<CourseScheduleSlot>({ it.dayOfWeek }, { it.startMinuteOfDay }, { it.courseName })
        )
        synchronized(vaultLock) {
            val activeId = _activeAccountIdFlow.value
            val isForActive = accountId.isBlank() || accountId == activeId
            if (isForActive) {
                prefs.edit()
                    .putString(KEY_COURSE_SCHEDULES, gson.toJson(sorted))
                    .putString(KEY_SCHEDULE_SYNC_META, syncSummary)
                    .apply()
                _courseSchedulesFlow.value = sorted
                _scheduleSyncMetaFlow.value = syncSummary
            }
            val targetAccountId = accountId.ifBlank { activeId }
            if (targetAccountId.isNotBlank()) {
                val existingBucket = if (isForActive) null else loadScheduleBucketForAccountLocked(targetAccountId)
                val excludedForTarget = if (isForActive) {
                    _excludedPollingCoursesFlow.value.toList()
                } else {
                    existingBucket?.excludedCourses ?: emptyList()
                }
                val customWindowsForTarget = if (isForActive) {
                    _customPollingWindowsFlow.value
                } else {
                    existingBucket?.customPollingWindows ?: emptyList()
                }
                persistScheduleBucketForAccountLocked(
                    targetAccountId,
                    StoredAccountScheduleBucket(
                        slots = sorted,
                        meta = syncSummary,
                        excludedCourses = excludedForTarget,
                        customPollingWindows = customWindowsForTarget
                    )
                )
            }
        }
    }

    fun saveExcludedPollingCourses(excludedCourses: Set<String>) {
        val list = excludedCourses.toList()
        synchronized(vaultLock) {
            prefs.edit()
                .putString(KEY_EXCLUDED_POLLING_COURSES, gson.toJson(list))
                .apply()
            _excludedPollingCoursesFlow.value = excludedCourses.toSet()
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistScheduleBucketForAccountLocked(
                    activeId,
                    StoredAccountScheduleBucket(
                        slots = _courseSchedulesFlow.value,
                        meta = _scheduleSyncMetaFlow.value,
                        excludedCourses = list,
                        customPollingWindows = _customPollingWindowsFlow.value
                    )
                )
            }
        }
    }

    fun saveCustomPollingWindows(windows: List<CustomPollingWindow>) {
        val sanitized = windows.mapNotNull { it.sanitized() }
            .distinctBy { it.id }
            .take(MAX_CUSTOM_POLLING_WINDOWS)
        synchronized(vaultLock) {
            val editor = prefs.edit()
            if (sanitized.isEmpty()) {
                editor.remove(KEY_CUSTOM_POLLING_WINDOWS)
            } else {
                editor.putString(KEY_CUSTOM_POLLING_WINDOWS, gson.toJson(sanitized))
            }
            editor.apply()
            _customPollingWindowsFlow.value = sanitized
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistCurrentScheduleToAccountLocked(activeId)
            }
        }
    }

    fun upsertCustomPollingWindow(window: CustomPollingWindow): Boolean {
        val clean = window.sanitized() ?: return false
        synchronized(vaultLock) {
            val current = _customPollingWindowsFlow.value.toMutableList()
            val idx = current.indexOfFirst { it.id == clean.id }
            if (idx >= 0) {
                current[idx] = clean
            } else {
                if (current.size >= MAX_CUSTOM_POLLING_WINDOWS) return false
                current.add(clean)
            }
            val editor = prefs.edit()
            editor.putString(KEY_CUSTOM_POLLING_WINDOWS, gson.toJson(current)).apply()
            _customPollingWindowsFlow.value = current
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistCurrentScheduleToAccountLocked(activeId)
            }
            return true
        }
    }

    fun toggleCustomPollingWindow(id: String, enabled: Boolean) {
        synchronized(vaultLock) {
            val current = _customPollingWindowsFlow.value
            val updated = current.map { if (it.id == id) it.copy(enabled = enabled) else it }
            if (updated == current) return
            prefs.edit().putString(KEY_CUSTOM_POLLING_WINDOWS, gson.toJson(updated)).apply()
            _customPollingWindowsFlow.value = updated
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistCurrentScheduleToAccountLocked(activeId)
            }
        }
    }

    fun removeCustomPollingWindow(id: String) {
        synchronized(vaultLock) {
            val current = _customPollingWindowsFlow.value
            val updated = current.filterNot { it.id == id }
            if (updated.size == current.size) return
            val editor = prefs.edit()
            if (updated.isEmpty()) {
                editor.remove(KEY_CUSTOM_POLLING_WINDOWS)
            } else {
                editor.putString(KEY_CUSTOM_POLLING_WINDOWS, gson.toJson(updated))
            }
            editor.apply()
            _customPollingWindowsFlow.value = updated
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistCurrentScheduleToAccountLocked(activeId)
            }
        }
    }

    fun saveAcademicCalendar(calendar: ZjuAcademicCalendarConfig) {
        if (!calendar.isValid()) return
        synchronized(vaultLock) {
            prefs.edit()
                .putString(KEY_ACADEMIC_CALENDAR, gson.toJson(calendar))
                .apply()
            _academicCalendarFlow.value = calendar
        }
    }

    fun getOrCreateDeviceIdForAccount(accountId: String): String {
        if (accountId.isBlank()) return deviceId
        synchronized(vaultLock) {
            val list = loadVaultRecordsForMutationLocked()?.toMutableList() ?: return deviceId
            val idx = list.indexOfFirst { it.accountId == accountId }
            if (idx < 0) return deviceId
            val existing = list[idx]
            if (existing.deviceId.isNotBlank()) return existing.deviceId
            val generated = UUID.randomUUID().toString()
            list[idx] = existing.copy(deviceId = generated)
            saveVaultRecordsLocked(list)
            return generated
        }
    }

    fun getActiveAccountDeviceId(): String =
        getOrCreateDeviceIdForAccount(_activeAccountIdFlow.value)

    /**
     * 持久化已知的 (courseId -> 课程名) 映射表（供诊断日志稳定输出真实 #courseId，避免大量 #Unknown*）
     */
    fun recordKnownCourseNames(pairs: Collection<Pair<Long, String>>) {
        val valid = pairs.mapNotNull { (cid, rawName) ->
            val clean = rawName.trim()
            if (cid > 0L && clean.isNotEmpty()) cid to clean else null
        }
        if (valid.isEmpty()) return
        synchronized(vaultLock) {
            val current = getKnownCourseNamesLocked().toMutableMap()
            var changed = false
            for ((cid, name) in valid) {
                if (current[cid] != name) {
                    current[cid] = name
                    changed = true
                }
            }
            if (changed) {
                // 限制最大容量 400 条，防止跨多年使用无限膨胀
                val trimmed = if (current.size > 400) {
                    current.entries.toList().takeLast(400).associateTo(linkedMapOf()) { it.key to it.value }
                } else {
                    current
                }
                cachedKnownCourseNames = trimmed
                prefs.edit().putString(KEY_KNOWN_COURSE_NAMES, gson.toJson(trimmed)).apply()
            }
        }
    }

    fun getKnownCourseNames(): Map<Long, String> = synchronized(vaultLock) {
        getKnownCourseNamesLocked().toMap()
    }

    private fun getKnownCourseNamesLocked(): MutableMap<Long, String> {
        cachedKnownCourseNames?.let { return it }
        val raw = prefs.getString(KEY_KNOWN_COURSE_NAMES, null)
        if (raw.isNullOrBlank()) {
            val empty = linkedMapOf<Long, String>()
            cachedKnownCourseNames = empty
            return empty
        }
        val loaded = try {
            val type = object : TypeToken<Map<String?, String?>>() {}.type
            val parsed: Map<String?, String?>? = gson.fromJson(raw, type)
            val map = linkedMapOf<Long, String>()
            parsed?.forEach { (k, v) ->
                val cid = k?.toLongOrNull() ?: 0L
                val name = v?.trim().orEmpty()
                if (cid > 0L && name.isNotEmpty()) map[cid] = name
            }
            map
        } catch (_: Exception) {
            linkedMapOf()
        }
        cachedKnownCourseNames = loaded
        return loaded
    }

    private fun getLegacySavedPassword(): String {
        val enc = prefs.getString(KEY_ENC_PASSWORD, null) ?: return ""
        return decryptStringOrNull(enc).orEmpty()
    }

    fun hasCredentialsOrCookies(): Boolean {
        val activeId = _activeAccountIdFlow.value
        if (activeId.isBlank()) return false
        val summary = _savedAccountsFlow.value.firstOrNull { it.accountId == activeId }
        if (summary != null) {
            return summary.hasSavedCookies ||
                (summary.studentId.isNotBlank() && summary.hasSavedPassword)
        }
        val rec = getStoredAccount(activeId) ?: return false
        return rec.cookiesJson.isNotBlank() ||
            (rec.studentId.isNotBlank() && rec.password.isNotEmpty())
    }

    fun loadActiveAccountSerializedCookies(): String {
        val activeId = _activeAccountIdFlow.value
        if (activeId.isNotBlank()) {
            val vaultCookies = getStoredAccount(activeId)?.cookiesJson.orEmpty()
            if (vaultCookies.isNotBlank()) return vaultCookies
        }
        val enc = prefs.getString(KEY_ENC_COOKIES, null) ?: return ""
        return decryptStringOrNull(enc).orEmpty()
    }

    fun clearLegacySerializedCookies() {
        if (prefs.contains(KEY_ENC_COOKIES)) {
            prefs.edit().remove(KEY_ENC_COOKIES).apply()
        }
    }

    fun clearCurrentActiveSession() {
        synchronized(vaultLock) {
            val prevActive = _activeAccountIdFlow.value
            if (prevActive.isNotBlank()) {
                persistCurrentScheduleToAccountLocked(prevActive)
                persistCurrentProfileSettingsToAccountLocked(prevActive)
            }
            prefs.edit()
                .remove(KEY_ENC_PASSWORD)
                .remove(KEY_ENC_COOKIES)
                .remove(KEY_ACTIVE_ACCOUNT_ID)
                .apply()
            _activeAccountIdFlow.value = ""
            applyScheduleBucketToActiveState(null)
            applyProfileSettingsToActiveState(StoredAccountProfileSettings(), studentId = "")
        }
    }

    fun upsertSavedAccount(
        accountId: String,
        studentId: String,
        displayName: String = "",
        password: String? = null,
        cookiesJson: String? = null,
        setAsActive: Boolean = true
    ): SavedAccountSummary {
        val cleanKey = accountId.trim().ifBlank { studentId.trim() }.ifBlank { "web_${System.currentTimeMillis() % 100000}" }
        val cleanSid = studentId.trim()
        val cleanName = displayName.trim()
        val now = System.currentTimeMillis()
        synchronized(vaultLock) {
            val prevActiveId = _activeAccountIdFlow.value
            val switchedAccount = setAsActive && prevActiveId != cleanKey
            if (switchedAccount && prevActiveId.isNotBlank()) {
                persistCurrentScheduleToAccountLocked(prevActiveId)
                persistCurrentProfileSettingsToAccountLocked(prevActiveId)
            }
            val list = loadVaultRecordsLocked().toMutableList()
            val idx = list.indexOfFirst { it.accountId == cleanKey }
            val existing = if (idx >= 0) list[idx] else null
            val mergedDeviceId = existing?.deviceId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val hasFreshCredentials = (password != null && password.isNotEmpty()) ||
                (cookiesJson != null && cookiesJson.isNotBlank())
            val merged = StoredAccountRecord(
                accountId = cleanKey,
                studentId = cleanSid.ifBlank { existing?.studentId.orEmpty() },
                displayName = cleanName.ifBlank { existing?.displayName.orEmpty() },
                password = if (password != null && password.isNotEmpty()) password else existing?.password.orEmpty(),
                cookiesJson = if (cookiesJson != null && cookiesJson.isNotBlank()) cookiesJson else existing?.cookiesJson.orEmpty(),
                lastUsedMillis = now,
                deviceId = mergedDeviceId,
                consecutiveAuthFailures = if (hasFreshCredentials) 0 else (existing?.consecutiveAuthFailures ?: 0),
                consecutiveDefinitiveAuthFailures = if (hasFreshCredentials) 0 else (existing?.consecutiveDefinitiveAuthFailures ?: 0),
                needsRelogin = if (hasFreshCredentials) false else (existing?.needsRelogin ?: false),
                reloginReason = if (hasFreshCredentials) "" else existing?.reloginReason.orEmpty()
            )
            if (idx >= 0) {
                list[idx] = merged
            } else {
                list.add(0, merged)
            }
            saveVaultRecordsLocked(list)
            if (setAsActive) {
                prefs.edit()
                    .putString(KEY_ACTIVE_ACCOUNT_ID, merged.accountId)
                    .remove(KEY_ENC_PASSWORD)
                    .remove(KEY_ENC_COOKIES)
                    .apply()
                _activeAccountIdFlow.value = merged.accountId
                if (switchedAccount) {
                    val loadedBucket = loadScheduleBucketForAccountLocked(cleanKey)
                    val loadedProfile = loadProfileSettingsForAccountLocked(cleanKey) ?: StoredAccountProfileSettings()
                    applyScheduleBucketToActiveState(loadedBucket)
                    applyProfileSettingsToActiveState(loadedProfile, studentId = merged.studentId)
                } else {
                    updateConfigLocked { it.copy(studentId = merged.studentId) }
                }
            }
            return merged.toSummary()
        }
    }

    fun updateAccountDisplayNameIfBlank(accountId: String, displayName: String) {
        val cleanName = displayName.trim()
        if (accountId.isBlank() || cleanName.isBlank()) return
        synchronized(vaultLock) {
            val list = loadVaultRecordsForMutationLocked()?.toMutableList() ?: return
            val idx = list.indexOfFirst { it.accountId == accountId }
            if (idx < 0) return
            val existing = list[idx]
            if (existing.displayName.isBlank()) {
                list[idx] = existing.copy(displayName = cleanName)
                saveVaultRecordsLocked(list)
            }
        }
    }

    fun saveCookiesForAccount(
        accountId: String,
        cookiesJson: String,
        updateLastUsed: Boolean = false
    ) {
        if (accountId.isBlank() || cookiesJson.isBlank()) return
        synchronized(vaultLock) {
            val list = loadVaultRecordsForMutationLocked()?.toMutableList() ?: return
            val idx = list.indexOfFirst { it.accountId == accountId }
            if (idx >= 0) {
                val existing = list[idx]
                if (!updateLastUsed && existing.cookiesJson == cookiesJson) return
                list[idx] = existing.copy(
                    cookiesJson = cookiesJson,
                    lastUsedMillis = if (updateLastUsed) System.currentTimeMillis() else existing.lastUsedMillis
                )
                saveVaultRecordsLocked(list)
            }
        }
    }

    fun clearCookiesForAccount(
        accountId: String,
        clearDisplayName: Boolean = false
    ) {
        if (accountId.isBlank()) return
        if (accountId == _activeAccountIdFlow.value) {
            clearLegacySerializedCookies()
        }
        synchronized(vaultLock) {
            val list = loadVaultRecordsForMutationLocked()?.toMutableList() ?: return
            val idx = list.indexOfFirst { it.accountId == accountId }
            if (idx >= 0) {
                val existing = list[idx]
                if (existing.cookiesJson.isEmpty() && (!clearDisplayName || existing.displayName.isEmpty())) {
                    return
                }
                list[idx] = existing.copy(
                    cookiesJson = "",
                    displayName = if (clearDisplayName) "" else existing.displayName
                )
                saveVaultRecordsLocked(list)
            }
        }
    }

    fun recordAccountAuthFailure(
        accountId: String,
        reason: String,
        isDefinitiveAuthRejection: Boolean
    ): AuthFailureTransition? {
        if (accountId.isBlank()) return null
        synchronized(vaultLock) {
            val list = loadVaultRecordsForMutationLocked()?.toMutableList() ?: return null
            val idx = list.indexOfFirst { it.accountId == accountId }
            if (idx < 0) return null
            val existing = list[idx]
            val transition = computeAuthFailureTransition(
                currentFailures = existing.consecutiveAuthFailures,
                currentDefinitiveFailures = existing.consecutiveDefinitiveAuthFailures,
                wasNeedsRelogin = existing.needsRelogin,
                reason = reason,
                isDefinitiveAuthRejection = isDefinitiveAuthRejection
            )
            list[idx] = existing.copy(
                consecutiveAuthFailures = transition.consecutiveFailures,
                consecutiveDefinitiveAuthFailures = transition.consecutiveDefinitiveFailures,
                needsRelogin = transition.needsRelogin,
                reloginReason = if (transition.needsRelogin) {
                    transition.reason.ifBlank { existing.reloginReason }
                } else {
                    existing.reloginReason
                }
            )
            saveVaultRecordsLocked(list)
            return transition
        }
    }

    fun clearAccountNeedsRelogin(accountId: String): Boolean {
        if (accountId.isBlank()) return false
        synchronized(vaultLock) {
            val list = loadVaultRecordsForMutationLocked()?.toMutableList() ?: return false
            val idx = list.indexOfFirst { it.accountId == accountId }
            if (idx < 0) return false
            val existing = list[idx]
            if (!existing.needsRelogin &&
                existing.consecutiveAuthFailures == 0 &&
                existing.consecutiveDefinitiveAuthFailures == 0 &&
                existing.reloginReason.isBlank()
            ) {
                return false
            }
            list[idx] = existing.copy(
                consecutiveAuthFailures = 0,
                consecutiveDefinitiveAuthFailures = 0,
                needsRelogin = false,
                reloginReason = ""
            )
            saveVaultRecordsLocked(list)
            return true
        }
    }

    fun getStoredAccount(accountId: String): StoredAccountRecord? {
        if (accountId.isBlank()) return null
        synchronized(vaultLock) {
            return loadVaultRecordsLocked().firstOrNull { it.accountId == accountId }
        }
    }

    fun activateStoredAccount(accountId: String): StoredAccountRecord? {
        synchronized(vaultLock) {
            val prevActiveId = _activeAccountIdFlow.value
            val switchedAccount = prevActiveId != accountId
            if (switchedAccount && prevActiveId.isNotBlank()) {
                persistCurrentScheduleToAccountLocked(prevActiveId)
                persistCurrentProfileSettingsToAccountLocked(prevActiveId)
            }
            val list = loadVaultRecordsForMutationLocked()?.toMutableList() ?: return null
            val idx = list.indexOfFirst { it.accountId == accountId }
            if (idx < 0) return null
            val existing = list[idx]
            val target = existing.copy(
                lastUsedMillis = System.currentTimeMillis(),
                deviceId = existing.deviceId.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            )
            list[idx] = target
            saveVaultRecordsLocked(list)
            prefs.edit()
                .putString(KEY_ACTIVE_ACCOUNT_ID, target.accountId)
                .remove(KEY_ENC_PASSWORD)
                .remove(KEY_ENC_COOKIES)
                .apply()
            _activeAccountIdFlow.value = target.accountId
            if (switchedAccount) {
                val loadedBucket = loadScheduleBucketForAccountLocked(accountId)
                val loadedProfile = loadProfileSettingsForAccountLocked(accountId) ?: StoredAccountProfileSettings()
                applyScheduleBucketToActiveState(loadedBucket)
                applyProfileSettingsToActiveState(loadedProfile, studentId = target.studentId)
            } else {
                updateConfigLocked { it.copy(studentId = target.studentId) }
            }
            return target
        }
    }

    fun removeSavedAccount(accountId: String) {
        synchronized(vaultLock) {
            val currentList = loadVaultRecordsForMutationLocked() ?: return
            val updated = currentList.filterNot { it.accountId == accountId }
            saveVaultRecordsLocked(updated)
            removeScheduleBucketForAccountLocked(accountId)
            removeProfileSettingsForAccountLocked(accountId)

            if (_activeAccountIdFlow.value == accountId) {
                prefs.edit()
                    .remove(KEY_ENC_PASSWORD)
                    .remove(KEY_ENC_COOKIES)
                    .remove(KEY_ACTIVE_ACCOUNT_ID)
                    .apply()
                _activeAccountIdFlow.value = ""
                applyScheduleBucketToActiveState(null)
                applyProfileSettingsToActiveState(StoredAccountProfileSettings(), studentId = "")
            }
        }
    }

    private fun persistCurrentScheduleToAccountLocked(accountId: String) {
        if (accountId.isBlank()) return
        persistScheduleBucketForAccountLocked(
            accountId,
            StoredAccountScheduleBucket(
                slots = _courseSchedulesFlow.value,
                meta = _scheduleSyncMetaFlow.value,
                excludedCourses = _excludedPollingCoursesFlow.value.toList(),
                customPollingWindows = _customPollingWindowsFlow.value
            )
        )
    }

    private fun applyScheduleBucketToActiveState(bucket: StoredAccountScheduleBucket?) {
        val slots = bucket?.slots ?: emptyList()
        val meta = bucket?.meta.orEmpty()
        val excluded = bucket?.excludedCourses?.toSet() ?: emptySet()
        val customWindows = bucket?.customPollingWindows?.mapNotNull { it.sanitized() } ?: emptyList()
        val editor = prefs.edit()
        if (slots.isEmpty()) editor.remove(KEY_COURSE_SCHEDULES) else editor.putString(KEY_COURSE_SCHEDULES, gson.toJson(slots))
        if (meta.isBlank()) editor.remove(KEY_SCHEDULE_SYNC_META) else editor.putString(KEY_SCHEDULE_SYNC_META, meta)
        if (excluded.isEmpty()) editor.remove(KEY_EXCLUDED_POLLING_COURSES) else editor.putString(KEY_EXCLUDED_POLLING_COURSES, gson.toJson(excluded.toList()))
        if (customWindows.isEmpty()) editor.remove(KEY_CUSTOM_POLLING_WINDOWS) else editor.putString(KEY_CUSTOM_POLLING_WINDOWS, gson.toJson(customWindows))
        editor.apply()
        _courseSchedulesFlow.value = slots
        _scheduleSyncMetaFlow.value = meta
        _excludedPollingCoursesFlow.value = excluded
        _customPollingWindowsFlow.value = customWindows
    }

    private fun loadScheduleBucketsMapLocked(): MutableMap<String, StoredAccountScheduleBucket> {
        cachedScheduleBucketsMap?.let { return it }
        val raw = prefs.getString(KEY_ACCOUNT_SCHEDULES_MAP, null)
        val loaded = if (raw == null) mutableMapOf() else parseScheduleBucketsJson(gson, raw)
        cachedScheduleBucketsMap = loaded
        return loaded
    }

    private fun persistScheduleBucketForAccountLocked(accountId: String, bucket: StoredAccountScheduleBucket) {
        val map = loadScheduleBucketsMapLocked()
        if (map[accountId] == bucket) return
        map[accountId] = bucket
        prefs.edit().putString(KEY_ACCOUNT_SCHEDULES_MAP, gson.toJson(map)).apply()
    }

    private fun removeScheduleBucketForAccountLocked(accountId: String) {
        val map = loadScheduleBucketsMapLocked()
        if (map.remove(accountId) != null) {
            prefs.edit().putString(KEY_ACCOUNT_SCHEDULES_MAP, gson.toJson(map)).apply()
        }
    }

    private fun loadScheduleBucketForAccountLocked(accountId: String): StoredAccountScheduleBucket? {
        return loadScheduleBucketsMapLocked()[accountId]
    }

    private fun loadProfileSettingsMapLocked(): MutableMap<String, StoredAccountProfileSettings> {
        cachedProfileSettingsMap?.let { return it }
        val raw = prefs.getString(KEY_ACCOUNT_PROFILE_SETTINGS_MAP, null)
        val loaded = if (raw == null) mutableMapOf() else parseAccountProfileSettingsJson(gson, raw)
        cachedProfileSettingsMap = loaded
        return loaded
    }

    private fun loadProfileSettingsForAccountLocked(accountId: String): StoredAccountProfileSettings? {
        return loadProfileSettingsMapLocked()[accountId]
    }

    private fun persistProfileSettingsForAccountLocked(
        accountId: String,
        profile: StoredAccountProfileSettings
    ) {
        val map = loadProfileSettingsMapLocked()
        if (map[accountId] == profile) return
        map[accountId] = profile
        prefs.edit().putString(KEY_ACCOUNT_PROFILE_SETTINGS_MAP, gson.toJson(map)).apply()
    }

    private fun persistCurrentProfileSettingsToAccountLocked(accountId: String) {
        if (accountId.isBlank()) return
        val snapshot = extractProfileSettings(
            config = _configFlow.value,
            presetOverrides = _presetOverridesFlow.value,
            courseBindings = _courseBindingsFlow.value
        )
        persistProfileSettingsForAccountLocked(accountId, snapshot)
    }

    private fun removeProfileSettingsForAccountLocked(accountId: String) {
        val map = loadProfileSettingsMapLocked()
        if (map.remove(accountId) != null) {
            prefs.edit().putString(KEY_ACCOUNT_PROFILE_SETTINGS_MAP, gson.toJson(map)).apply()
        }
    }

    private fun applyProfileSettingsToActiveState(
        profile: StoredAccountProfileSettings,
        studentId: String
    ) {
        val mergedConfig = applyProfileSettingsToConfig(
            base = _configFlow.value,
            profile = profile,
            studentId = studentId
        )
        val filteredOverrides = profile.presetOverrides.filterKeys { id ->
            ZjuCampusPresets.ALL.any { it.id == id }
        }
        val editor = prefs.edit()
        editor.putString(KEY_APP_CONFIG, gson.toJson(mergedConfig))
        if (filteredOverrides.isEmpty()) {
            editor.remove(KEY_PRESET_OVERRIDES)
        } else {
            editor.putString(KEY_PRESET_OVERRIDES, gson.toJson(filteredOverrides))
        }
        if (profile.courseBindings.isEmpty()) {
            editor.remove(KEY_COURSE_BINDINGS)
        } else {
            editor.putString(KEY_COURSE_BINDINGS, gson.toJson(profile.courseBindings))
        }
        editor.apply()
        _configFlow.value = mergedConfig
        _presetOverridesFlow.value = filteredOverrides
        _courseBindingsFlow.value = profile.courseBindings
    }

    private fun migrateLegacyAccountIfNeeded() {
        if (prefs.getBoolean(KEY_LEGACY_MIGRATION_DONE, false)) return
        synchronized(vaultLock) {
            val existing = loadVaultRecordsLocked()
            if (existing.isNotEmpty()) {
                prefs.edit()
                    .putBoolean(KEY_LEGACY_MIGRATION_DONE, true)
                    .remove(KEY_ENC_PASSWORD)
                    .remove(KEY_ENC_COOKIES)
                    .apply()
                return
            }
            val legacySid = _configFlow.value.studentId.trim()
            val legacyPwd = getLegacySavedPassword()
            val legacyCookies = loadActiveAccountSerializedCookies()
            if (legacySid.isBlank() && legacyPwd.isEmpty() && legacyCookies.isBlank()) {
                prefs.edit().putBoolean(KEY_LEGACY_MIGRATION_DONE, true).apply()
                return
            }
            val migratedId = legacySid.ifBlank { "web_legacy" }
            val record = StoredAccountRecord(
                accountId = migratedId,
                studentId = legacySid,
                displayName = "",
                password = legacyPwd,
                cookiesJson = legacyCookies,
                lastUsedMillis = System.currentTimeMillis()
            )
            saveVaultRecordsLocked(listOf(record))
            prefs.edit()
                .putString(KEY_ACTIVE_ACCOUNT_ID, migratedId)
                .putBoolean(KEY_LEGACY_MIGRATION_DONE, true)
                .remove(KEY_ENC_PASSWORD)
                .remove(KEY_ENC_COOKIES)
                .apply()
            _activeAccountIdFlow.value = migratedId
        }
    }

    private fun isVaultCiphertextUnreadableLocked(): Boolean {
        if (cachedVaultRecords != null) return false
        val enc = prefs.getString(KEY_ENC_ACCOUNTS_VAULT, null) ?: return false
        if (enc.isBlank()) return false
        val raw = decryptStringOrNull(enc) ?: return true
        cachedVaultRecords = if (raw.isBlank()) emptyList() else parseVaultRecordsJson(gson, raw)
        return false
    }

    /**
     * 用于非交互式后台更新金库前的安全读取：
     * 若加密金库密文非空但 KeyStore 暂时无法解密，返回 null 以中止后台覆写，保护既有加密数据不丢失。
     */
    private fun loadVaultRecordsForMutationLocked(): List<StoredAccountRecord>? {
        cachedVaultRecords?.let { return it }
        val enc = prefs.getString(KEY_ENC_ACCOUNTS_VAULT, null)
        if (enc.isNullOrBlank()) {
            cachedVaultRecords = emptyList()
            return emptyList()
        }
        val raw = decryptStringOrNull(enc)
        if (raw == null) {
            DiagnosticLogBuffer.log("CRYPTO", "多账号加密金库暂时无法解密，已跳过后台写入以保护原数据")
            return null
        }
        val parsed = if (raw.isBlank()) emptyList() else parseVaultRecordsJson(gson, raw)
        cachedVaultRecords = parsed
        return parsed
    }

    private fun loadVaultRecordsLocked(): List<StoredAccountRecord> {
        cachedVaultRecords?.let { return it }
        val enc = prefs.getString(KEY_ENC_ACCOUNTS_VAULT, null)
        if (enc.isNullOrBlank()) {
            cachedVaultRecords = emptyList()
            return emptyList()
        }
        val raw = decryptStringOrNull(enc)
        if (raw == null) {
            DiagnosticLogBuffer.log("CRYPTO", "读取多账号加密金库失败（KeyStore 暂时不可用或密钥已失效）")
            return emptyList()
        }
        val parsed = if (raw.isBlank()) emptyList() else parseVaultRecordsJson(gson, raw)
        cachedVaultRecords = parsed
        return parsed
    }

    private fun saveVaultRecordsLocked(records: List<StoredAccountRecord>) {
        val sorted = sortAccountRecordsLexicographically(records)
        if (sorted.isEmpty()) {
            prefs.edit().remove(KEY_ENC_ACCOUNTS_VAULT).apply()
            cachedVaultRecords = emptyList()
            _savedAccountsFlow.value = emptyList()
        } else {
            val plain = gson.toJson(sorted)
            val encrypted = encryptStringOrNull(plain)
            if (!shouldWriteEncryptedValue(plain, encrypted)) {
                DiagnosticLogBuffer.log("CRYPTO", "多账号金库硬件加密暂时异常，已中止写入以保护原加密数据")
                return
            }
            prefs.edit().putString(KEY_ENC_ACCOUNTS_VAULT, encrypted).apply()
            cachedVaultRecords = sorted
            _savedAccountsFlow.value = sorted.map { it.toSummary() }
        }
    }

    fun upsertCourseBinding(binding: CourseLocationBinding) {
        synchronized(vaultLock) {
            val current = _courseBindingsFlow.value.toMutableList()
            val idx = current.indexOfFirst { it.courseId == binding.courseId }
            if (idx >= 0) {
                current[idx] = binding
            } else {
                current.add(0, binding)
            }
            prefs.edit().putString(KEY_COURSE_BINDINGS, gson.toJson(current)).apply()
            _courseBindingsFlow.value = current
            if (binding.courseId > 0L && binding.courseName.isNotBlank()) {
                recordKnownCourseNames(listOf(binding.courseId to binding.courseName))
            }
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistCurrentProfileSettingsToAccountLocked(activeId)
            }
        }
    }

    fun removeCourseBinding(courseId: Long) {
        synchronized(vaultLock) {
            val updated = _courseBindingsFlow.value.filterNot { it.courseId == courseId }
            prefs.edit().putString(KEY_COURSE_BINDINGS, gson.toJson(updated)).apply()
            _courseBindingsFlow.value = updated
            val activeId = _activeAccountIdFlow.value
            if (activeId.isNotBlank()) {
                persistCurrentProfileSettingsToAccountLocked(activeId)
            }
        }
    }

    fun findCourseBinding(courseId: Long): CourseLocationBinding? =
        _courseBindingsFlow.value.firstOrNull { it.courseId == courseId }

    fun appendHistory(entry: SignHistoryEntry) {
        synchronized(vaultLock) {
            val updated = (listOf(entry) + _historyFlow.value).take(MAX_HISTORY_SIZE)
            prefs.edit().putString(KEY_HISTORY, gson.toJson(updated)).apply()
            _historyFlow.value = updated
        }
    }

    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    private fun loadConfigInternal(): AppConfig {
        val schemaVer = prefs.getInt(KEY_CONFIG_SCHEMA_VERSION, 1)
        val raw = prefs.getString(KEY_APP_CONFIG, null)
        if (raw == null) {
            if (schemaVer < CURRENT_SCHEMA_VERSION) {
                prefs.edit().putInt(KEY_CONFIG_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION).apply()
            }
            return AppConfig()
        }
        return try {
            val parsed = gson.fromJson(raw, AppConfig::class.java) ?: AppConfig()
            val safeBaseUrl = if (parsed.baseUrl.isNullOrBlank()) {
                "https://courses.zju.edu.cn"
            } else {
                parsed.baseUrl
            }
            val safeMode = if (parsed.pollingScheduleMode == null) {
                PollingScheduleMode.ALL_TIME
            } else {
                parsed.pollingScheduleMode
            }
            val safeWaitMode = if (parsed.autoSignWaitMode == null) {
                AutoSignWaitMode.PERCENTAGE
            } else {
                parsed.autoSignWaitMode
            }
            val safeThemeMode = parsed.themeMode ?: AppThemeMode.SYSTEM
            val safeAnimationMode = parsed.animationMode ?: AppAnimationMode.MICRO_FADE
            val safeWaitPercent = if (parsed.autoSignWaitPercent <= 0) {
                AppConfig.DEFAULT_WAIT_PERCENT
            } else {
                parsed.autoSignWaitPercent.coerceIn(AppConfig.MIN_WAIT_PERCENT, AppConfig.MAX_WAIT_PERCENT)
            }
            val safeWaitCount = if (parsed.autoSignWaitCount <= 0) {
                AppConfig.DEFAULT_WAIT_COUNT
            } else {
                parsed.autoSignWaitCount.coerceIn(AppConfig.MIN_WAIT_COUNT, AppConfig.MAX_WAIT_COUNT)
            }
            val migratedInterval = if (schemaVer < 2 && parsed.pollIntervalSeconds == 6) {
                AppConfig.DEFAULT_POLL_INTERVAL_SECONDS
            } else {
                AppConfig.snapPollIntervalSeconds(parsed.pollIntervalSeconds)
            }
            val safeCustomConfigured = if (raw.contains("\"customLocationConfigured\"")) {
                parsed.customLocationConfigured
            } else {
                parsed.useCustomDefaultLocation
            }
            val safeAlarmNumber = if (raw.contains("\"alarmOnNumberRollcall\"")) {
                parsed.alarmOnNumberRollcall
            } else {
                true
            }
            val safeAlarmQr = if (raw.contains("\"alarmOnQrRollcall\"")) {
                parsed.alarmOnQrRollcall
            } else {
                true
            }
            val safeAlarmVibration = if (raw.contains("\"enableAlarmVibration\"")) {
                parsed.enableAlarmVibration
            } else {
                parsed.enableFullscreenAlarm
            }
            val safeAlarmSound = if (raw.contains("\"enableAlarmSound\"")) {
                parsed.enableAlarmSound
            } else {
                parsed.enableFullscreenAlarm
            }
            val safeZhiyunPreloadEnabled = if (raw.contains("\"zhiyunAlarmPreloadEnabled\"")) {
                parsed.zhiyunAlarmPreloadEnabled
            } else {
                true
            }
            val safeZhiyunPreloadMinutes = AppConfig.sanitizeZhiyunPreloadMinutes(parsed.zhiyunPreloadRetentionMinutes)
            val safeZhiyunPreloadWifiOnly = if (raw.contains("\"zhiyunPreloadWifiOnly\"")) {
                parsed.zhiyunPreloadWifiOnly
            } else {
                false
            }
            val normalizedPreset = ZjuCampusPresets.normalizeId(parsed.defaultPresetId.orEmpty().ifBlank { "zjg_east" })
            val cleanCustomCampus = sanitizeCustomCampusName(parsed.customCampusName.orEmpty())
            val safeCampus = ZjuCampusPresets.normalizeCampus(
                parsed.selectedCampus,
                fallbackPresetId = normalizedPreset,
                customCampusName = cleanCustomCampus
            )
            val cleanCustomLocs = sanitizeCustomLocations(parsed.savedCustomLocations ?: emptyList(), cleanCustomCampus)
            val safeSelectedCustomId = parsed.selectedCustomLocationId.orEmpty()
                .takeIf { id -> id.isNotBlank() && cleanCustomLocs.any { it.id == id } }
                .orEmpty()
            val sanitized = parsed.copy(
                baseUrl = safeBaseUrl,
                studentId = parsed.studentId.orEmpty(),
                pollingScheduleMode = safeMode,
                pollIntervalSeconds = migratedInterval,
                alarmOnNumberRollcall = safeAlarmNumber,
                alarmOnQrRollcall = safeAlarmQr,
                autoSignWaitMode = safeWaitMode,
                autoSignWaitPercent = safeWaitPercent,
                autoSignWaitCount = safeWaitCount,
                zhiyunAlarmPreloadEnabled = safeZhiyunPreloadEnabled,
                zhiyunPreloadRetentionMinutes = safeZhiyunPreloadMinutes,
                zhiyunPreloadWifiOnly = safeZhiyunPreloadWifiOnly,
                selectedCampus = safeCampus,
                customCampusName = cleanCustomCampus,
                defaultPresetId = normalizedPreset,
                savedCustomLocations = cleanCustomLocs,
                selectedCustomLocationId = safeSelectedCustomId,
                customLatitude = sanitizeLatitude(parsed.customLatitude),
                customLongitude = sanitizeLongitude(parsed.customLongitude),
                customLocationConfigured = safeCustomConfigured,
                enableAlarmVibration = safeAlarmVibration,
                enableAlarmSound = safeAlarmSound,
                customAlarmRingtoneUri = parsed.customAlarmRingtoneUri.orEmpty().trim(),
                customAlarmRingtoneTitle = parsed.customAlarmRingtoneTitle.orEmpty().trim(),
                themeMode = safeThemeMode,
                animationMode = safeAnimationMode,
                customQrRelayUrl = io.github.genzju.tronalarm.data.protocol.CoreProtocols
                    .normalizeCustomRelayUrl(parsed.customQrRelayUrl.orEmpty())
                    .orEmpty()
            )
            if (schemaVer < CURRENT_SCHEMA_VERSION) {
                prefs.edit()
                    .putInt(KEY_CONFIG_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
                    .putString(KEY_APP_CONFIG, gson.toJson(sanitized))
                    .apply()
            }
            sanitized
        } catch (_: Exception) {
            AppConfig()
        }
    }

    private fun loadPresetOverridesInternal(): Map<String, PresetCoordinateOverride> {
        val raw = prefs.getString(KEY_PRESET_OVERRIDES, null) ?: return emptyMap()
        return try {
            val type = object : TypeToken<Map<String, PresetCoordinateOverride>>() {}.type
            val parsed: Map<String, PresetCoordinateOverride> = gson.fromJson(raw, type) ?: emptyMap()
            parsed.filterKeys { id -> ZjuCampusPresets.ALL.any { it.id == id } }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun loadCourseBindingsInternal(): List<CourseLocationBinding> {
        val raw = prefs.getString(KEY_COURSE_BINDINGS, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<CourseLocationBinding>>() {}.type
            gson.fromJson<List<CourseLocationBinding>>(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadCourseSchedulesInternal(): List<CourseScheduleSlot> {
        val raw = prefs.getString(KEY_COURSE_SCHEDULES, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<CourseScheduleSlot>>() {}.type
            gson.fromJson<List<CourseScheduleSlot>>(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadExcludedPollingCoursesInternal(): Set<String> {
        val raw = prefs.getString(KEY_EXCLUDED_POLLING_COURSES, null) ?: return emptySet()
        return try {
            val type = object : TypeToken<List<String>>() {}.type
            (gson.fromJson<List<String>>(raw, type) ?: emptyList()).toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun loadCustomPollingWindowsInternal(): List<CustomPollingWindow> {
        val raw = prefs.getString(KEY_CUSTOM_POLLING_WINDOWS, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<CustomPollingWindow?>>() {}.type
            (gson.fromJson<List<CustomPollingWindow?>>(raw, type) ?: emptyList())
                .mapNotNull { it?.sanitized() }
                .distinctBy { it.id }
                .take(MAX_CUSTOM_POLLING_WINDOWS)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadAcademicCalendarInternal(): ZjuAcademicCalendarConfig? {
        val raw = prefs.getString(KEY_ACADEMIC_CALENDAR, null) ?: return null
        return try {
            gson.fromJson(raw, ZjuAcademicCalendarConfig::class.java)?.takeIf { it.isValid() }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadHistoryInternal(): List<SignHistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val histType = object : TypeToken<List<SignHistoryEntry>>() {}.type
            gson.fromJson<List<SignHistoryEntry>>(raw, histType) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadGuardStatisticsInternal(): GuardStatistics {
        val raw = prefs.getString(KEY_GUARD_STATISTICS, null) ?: return GuardStatistics()
        return try {
            gson.fromJson(raw, GuardStatistics::class.java) ?: GuardStatistics()
        } catch (_: Exception) {
            GuardStatistics()
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encryptStringOrNull(plain: String): String? {
        for (attempt in 0..1) {
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
                val iv = cipher.iv
                val encrypted = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
                val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
                val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
                return "$ivB64:$dataB64"
            } catch (_: Exception) {
                if (attempt == 0) Thread.yield()
            }
        }
        return null
    }

    private fun decryptStringOrNull(payload: String): String? {
        val parts = payload.split(":", limit = 2)
        if (parts.size != 2) return null
        for (attempt in 0..1) {
            try {
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
                return String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
            } catch (_: Exception) {
                if (attempt == 0) Thread.yield()
            }
        }
        return null
    }

    companion object {
        private const val PREFS_NAME = "tronalarm_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "tronalarm_master_aes_key"

        private const val CURRENT_SCHEMA_VERSION = 4
        private const val KEY_CONFIG_SCHEMA_VERSION = "config_schema_version"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_APP_CONFIG = "app_config_json"
        private const val KEY_PRESET_OVERRIDES = "campus_preset_coord_overrides"
        private const val KEY_ENC_PASSWORD = "enc_zju_password"
        private const val KEY_ENC_COOKIES = "enc_zju_cookies"
        private const val KEY_ENC_ACCOUNTS_VAULT = "enc_zju_accounts_vault"
        private const val KEY_ACTIVE_ACCOUNT_ID = "active_zju_account_id"
        private const val KEY_LEGACY_MIGRATION_DONE = "legacy_account_migration_done"
        private const val KEY_COURSE_BINDINGS = "course_location_bindings"
        private const val KEY_COURSE_SCHEDULES = "current_semester_course_schedules"
        private const val KEY_SCHEDULE_SYNC_META = "course_schedule_sync_meta"
        private const val KEY_EXCLUDED_POLLING_COURSES = "excluded_polling_courses"
        private const val KEY_CUSTOM_POLLING_WINDOWS = "custom_polling_windows"
        private const val KEY_ACADEMIC_CALENDAR = "zju_academic_calendar_config"
        private const val KEY_ACCOUNT_SCHEDULES_MAP = "per_account_schedule_buckets"
        private const val MAX_CUSTOM_POLLING_WINDOWS = 30
        private const val KEY_ACCOUNT_PROFILE_SETTINGS_MAP = "per_account_profile_settings"
        private const val KEY_KNOWN_COURSE_NAMES = "known_tronalarm_course_names"
        private const val KEY_HISTORY = "sign_history_entries"
        private const val KEY_GUARD_STATISTICS = "guard_statistics_json"
        private const val KEY_MONITOR_ENABLED = "monitor_enabled_by_user"
        private const val KEY_LAST_DAILY_ONLINE_CHECK_DATE = "last_daily_online_check_date"
        private const val KEY_LAST_DAILY_CALENDAR_SYNC_DATE = "last_daily_calendar_sync_date"
        private const val KEY_LAST_UPDATE_CHECK_MILLIS = "last_github_update_check_millis"
        private const val KEY_IGNORED_UPDATE_TAG = "ignored_github_update_tag"

        private const val MAX_HISTORY_SIZE = 120
        private const val DEFAULT_CUSTOM_LATITUDE = 30.301426
        private const val DEFAULT_CUSTOM_LONGITUDE = 120.089781
        const val DEFINITIVE_AUTH_FAILURE_THRESHOLD = 2
        const val GENERAL_AUTH_FAILURE_THRESHOLD = 5

        fun sanitizeLatitude(lat: Double?, fallback: Double = DEFAULT_CUSTOM_LATITUDE): Double =
            if (lat != null && lat.isFinite() && lat in -90.0..90.0) lat else fallback

        fun sanitizeLongitude(lng: Double?, fallback: Double = DEFAULT_CUSTOM_LONGITUDE): Double =
            if (lng != null && lng.isFinite() && lng in -180.0..180.0) lng else fallback

        fun sanitizeCustomCampusName(raw: String?): String {
            val clean = raw?.trim().orEmpty().take(12)
            return if (clean.isEmpty() || clean in ZjuCampusPresets.CAMPUSES) "" else clean
        }

        @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
        fun sanitizeCustomLocations(
            raw: List<SavedCustomLocation?>,
            customCampusName: String = ""
        ): List<SavedCustomLocation> {
            val allowedCampuses = ZjuCampusPresets.allCampuses(customCampusName)
            return raw.mapNotNull { item ->
                if (item == null) return@mapNotNull null
                val cleanId = (item.id ?: "").trim()
                val cleanName = (item.name ?: "").trim()
                if (cleanId.isEmpty() || cleanName.isEmpty()) return@mapNotNull null
                if (!item.latitude.isFinite() || !item.longitude.isFinite()) return@mapNotNull null
                if (item.latitude !in -85.0..85.0 || item.longitude !in -180.0..180.0) return@mapNotNull null
                val rawCampus = (item.campus ?: "").trim()
                val cleanCampus = if (rawCampus in allowedCampuses) {
                    rawCampus
                } else {
                    ZjuCampusPresets.CAMPUS_ZIJINGANG
                }
                SavedCustomLocation(
                    id = cleanId,
                    name = cleanName,
                    latitude = item.latitude,
                    longitude = item.longitude,
                    campus = cleanCampus
                )
            }.distinctBy { it.id }
        }

        @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
        fun parseRadarLocationExportBundle(gson: Gson, rawJson: String): RadarLocationExportBundle? {
            if (rawJson.isBlank()) return null
            return try {
                val raw = gson.fromJson(rawJson, RawRadarLocationExportBundle::class.java) ?: return null
                val hasKnownField = raw.selectedCampus != null ||
                    raw.defaultPresetId != null ||
                    raw.savedCustomLocations != null ||
                    raw.presetOverrides != null ||
                    raw.courseBindings != null ||
                    raw.customCampusName != null
                if (!hasKnownField) return null

                val cleanCustomCampus = sanitizeCustomCampusName(raw.customCampusName)
                val normalizedPreset = ZjuCampusPresets.normalizeId(
                    raw.defaultPresetId?.takeIf { it.isNotBlank() } ?: "zjg_east"
                )
                val safeCampus = ZjuCampusPresets.normalizeCampus(
                    raw.selectedCampus,
                    fallbackPresetId = normalizedPreset,
                    customCampusName = cleanCustomCampus
                )
                val cleanCustomLocs = sanitizeCustomLocations(raw.savedCustomLocations ?: emptyList(), cleanCustomCampus)
                val safeSelectedCustomId = raw.selectedCustomLocationId.orEmpty()
                    .takeIf { id -> id.isNotBlank() && cleanCustomLocs.any { it.id == id } }
                    .orEmpty()
                val cleanOverrides = buildMap<String, PresetCoordinateOverride> {
                    raw.presetOverrides?.forEach { (k, v) ->
                        val normKey = k?.takeIf { it.isNotBlank() }?.let { ZjuCampusPresets.normalizeId(it) }
                        if (normKey != null &&
                            v != null &&
                            v.latitude.isFinite() &&
                            v.longitude.isFinite() &&
                            v.latitude in -90.0..90.0 &&
                            v.longitude in -180.0..180.0 &&
                            ZjuCampusPresets.ALL.any { it.id == normKey }
                        ) {
                            put(normKey, PresetCoordinateOverride(normKey, v.latitude, v.longitude))
                        }
                    }
                }
                val cleanBindings = raw.courseBindings
                    ?.mapNotNull { b ->
                        if (b == null) return@mapNotNull null
                        val cleanName = (b.courseName ?: "").trim()
                        val cleanLabel = (b.label ?: "").trim()
                        if (b.courseId <= 0L ||
                            cleanName.isEmpty() ||
                            !b.latitude.isFinite() ||
                            !b.longitude.isFinite() ||
                            b.latitude !in -90.0..90.0 ||
                            b.longitude !in -180.0..180.0
                        ) {
                            return@mapNotNull null
                        }
                        CourseLocationBinding(
                            courseId = b.courseId,
                            courseName = cleanName,
                            latitude = b.latitude,
                            longitude = b.longitude,
                            label = cleanLabel,
                            autoLearned = b.autoLearned
                        )
                    }
                    ?.distinctBy { it.courseId }
                    .orEmpty()

                RadarLocationExportBundle(
                    version = 1,
                    selectedCampus = safeCampus,
                    customCampusName = cleanCustomCampus,
                    defaultPresetId = normalizedPreset,
                    useCustomDefaultLocation = (raw.useCustomDefaultLocation ?: false) && safeSelectedCustomId.isNotEmpty(),
                    selectedCustomLocationId = safeSelectedCustomId,
                    presetOverrides = cleanOverrides,
                    savedCustomLocations = cleanCustomLocs,
                    courseBindings = cleanBindings
                )
            } catch (_: Exception) {
                null
            }
        }

        fun shouldWriteEncryptedValue(plain: String, encrypted: String?): Boolean =
            plain.isNotEmpty() && !encrypted.isNullOrBlank() && encrypted.contains(':')

        fun sortAccountRecordsLexicographically(records: List<StoredAccountRecord>): List<StoredAccountRecord> =
            records.sortedWith(
                compareBy<StoredAccountRecord>(
                    { it.studentId.trim().ifBlank { it.accountId.trim() } },
                    { it.accountId.trim() }
                )
            )

        fun sortAccountSummariesLexicographically(accounts: List<SavedAccountSummary>): List<SavedAccountSummary> =
            accounts.sortedWith(
                compareBy<SavedAccountSummary>(
                    { it.studentId.trim().ifBlank { it.accountId.trim() } },
                    { it.accountId.trim() }
                )
            )

        fun computeAuthFailureTransition(
            currentFailures: Int,
            currentDefinitiveFailures: Int = 0,
            wasNeedsRelogin: Boolean,
            reason: String,
            isDefinitiveAuthRejection: Boolean
        ): AuthFailureTransition {
            val nextTotal = currentFailures + 1
            val nextDefinitive = if (isDefinitiveAuthRejection) {
                currentDefinitiveFailures + 1
            } else {
                currentDefinitiveFailures
            }
            val nextNeedsRelogin = wasNeedsRelogin ||
                nextDefinitive >= DEFINITIVE_AUTH_FAILURE_THRESHOLD ||
                nextTotal >= GENERAL_AUTH_FAILURE_THRESHOLD
            val newlyTripped = !wasNeedsRelogin && nextNeedsRelogin
            return AuthFailureTransition(
                consecutiveFailures = nextTotal,
                consecutiveDefinitiveFailures = nextDefinitive,
                needsRelogin = nextNeedsRelogin,
                newlyTripped = newlyTripped,
                reason = reason.trim()
            )
        }

        fun extractProfileSettings(
            config: AppConfig,
            presetOverrides: Map<String, PresetCoordinateOverride>,
            courseBindings: List<CourseLocationBinding>
        ): StoredAccountProfileSettings {
            val cleanCustomCampus = sanitizeCustomCampusName(config.customCampusName)
            val normalizedPreset = ZjuCampusPresets.normalizeId(config.defaultPresetId)
            return StoredAccountProfileSettings(
                pollingScheduleMode = config.pollingScheduleMode,
                pollIntervalSeconds = AppConfig.snapPollIntervalSeconds(config.pollIntervalSeconds),
                autoSignNormal = config.autoSignNormal,
                autoSignRadar = config.autoSignRadar,
                alarmOnNumberRollcall = config.alarmOnNumberRollcall,
                alarmOnQrRollcall = config.alarmOnQrRollcall,
                tryFallbackPresetsOnRadarFail = config.tryFallbackPresetsOnRadarFail,
                monitorExamReminder = config.monitorExamReminder,
                waitBeforeAutoSignEnabled = config.waitBeforeAutoSignEnabled,
                autoSignWaitMode = config.autoSignWaitMode,
                autoSignWaitPercent = config.autoSignWaitPercent.coerceIn(AppConfig.MIN_WAIT_PERCENT, AppConfig.MAX_WAIT_PERCENT),
                autoSignWaitCount = config.autoSignWaitCount.coerceIn(AppConfig.MIN_WAIT_COUNT, AppConfig.MAX_WAIT_COUNT),
                zhiyunAlarmPreloadEnabled = config.zhiyunAlarmPreloadEnabled,
                zhiyunPreloadRetentionMinutes = AppConfig.sanitizeZhiyunPreloadMinutes(config.zhiyunPreloadRetentionMinutes),
                zhiyunPreloadWifiOnly = config.zhiyunPreloadWifiOnly,
                selectedCampus = ZjuCampusPresets.normalizeCampus(config.selectedCampus, normalizedPreset, cleanCustomCampus),
                customCampusName = cleanCustomCampus,
                defaultPresetId = normalizedPreset,
                savedCustomLocations = sanitizeCustomLocations(config.savedCustomLocations, cleanCustomCampus),
                selectedCustomLocationId = config.selectedCustomLocationId,
                customLatitude = config.customLatitude,
                customLongitude = config.customLongitude,
                useCustomDefaultLocation = config.useCustomDefaultLocation,
                customLocationConfigured = config.customLocationConfigured,
                presetOverrides = presetOverrides.filterKeys { id -> ZjuCampusPresets.ALL.any { it.id == id } },
                courseBindings = courseBindings.toList()
            )
        }

        fun applyProfileSettingsToConfig(
            base: AppConfig,
            profile: StoredAccountProfileSettings,
            studentId: String = base.studentId
        ): AppConfig {
            val cleanCustomCampus = sanitizeCustomCampusName(profile.customCampusName)
            val normalizedPreset = ZjuCampusPresets.normalizeId(profile.defaultPresetId)
            val cleanCustomLocs = sanitizeCustomLocations(profile.savedCustomLocations, cleanCustomCampus)
            val safeSelectedCustomId = profile.selectedCustomLocationId
                .takeIf { id -> id.isNotBlank() && cleanCustomLocs.any { it.id == id } }
                .orEmpty()
            return base.copy(
                studentId = studentId,
                pollingScheduleMode = profile.pollingScheduleMode,
                pollIntervalSeconds = AppConfig.snapPollIntervalSeconds(profile.pollIntervalSeconds),
                autoSignNormal = profile.autoSignNormal,
                autoSignRadar = profile.autoSignRadar,
                alarmOnNumberRollcall = profile.alarmOnNumberRollcall,
                alarmOnQrRollcall = profile.alarmOnQrRollcall,
                tryFallbackPresetsOnRadarFail = profile.tryFallbackPresetsOnRadarFail,
                monitorExamReminder = profile.monitorExamReminder,
                waitBeforeAutoSignEnabled = profile.waitBeforeAutoSignEnabled,
                autoSignWaitMode = profile.autoSignWaitMode,
                autoSignWaitPercent = profile.autoSignWaitPercent.coerceIn(AppConfig.MIN_WAIT_PERCENT, AppConfig.MAX_WAIT_PERCENT),
                autoSignWaitCount = profile.autoSignWaitCount.coerceIn(AppConfig.MIN_WAIT_COUNT, AppConfig.MAX_WAIT_COUNT),
                zhiyunAlarmPreloadEnabled = profile.zhiyunAlarmPreloadEnabled,
                zhiyunPreloadRetentionMinutes = AppConfig.sanitizeZhiyunPreloadMinutes(profile.zhiyunPreloadRetentionMinutes),
                zhiyunPreloadWifiOnly = profile.zhiyunPreloadWifiOnly,
                selectedCampus = ZjuCampusPresets.normalizeCampus(profile.selectedCampus, normalizedPreset, cleanCustomCampus),
                customCampusName = cleanCustomCampus,
                defaultPresetId = normalizedPreset,
                savedCustomLocations = cleanCustomLocs,
                selectedCustomLocationId = safeSelectedCustomId,
                customLatitude = profile.customLatitude,
                customLongitude = profile.customLongitude,
                useCustomDefaultLocation = profile.useCustomDefaultLocation,
                customLocationConfigured = profile.customLocationConfigured
            )
        }

        fun parseAccountProfileSettingsJson(
            gson: Gson,
            raw: String
        ): MutableMap<String, StoredAccountProfileSettings> {
            return try {
                val type = object : TypeToken<Map<String?, RawStoredAccountProfileSettings?>>() {}.type
                val parsed: Map<String?, RawStoredAccountProfileSettings?>? = gson.fromJson(raw, type)
                if (parsed == null) return mutableMapOf()
                val result = mutableMapOf<String, StoredAccountProfileSettings>()
                val defaults = StoredAccountProfileSettings()
                for ((key, item) in parsed) {
                    if (key.isNullOrBlank()) continue
                    val autoRadar = item?.autoSignRadar ?: defaults.autoSignRadar
                    val cleanOverrides = buildMap<String, PresetCoordinateOverride> {
                        item?.presetOverrides?.forEach { (ovKey, ovVal) ->
                            if (!ovKey.isNullOrBlank() &&
                                ovVal != null &&
                                ovVal.latitude.isFinite() &&
                                ovVal.longitude.isFinite() &&
                                ovVal.latitude in -90.0..90.0 &&
                                ovVal.longitude in -180.0..180.0 &&
                                ZjuCampusPresets.ALL.any { it.id == ovKey }
                            ) {
                                put(ovKey, ovVal)
                            }
                        }
                    }
                    val cleanBindings = item?.courseBindings
                        ?.filterNotNull()
                        ?.filter {
                            it.latitude.isFinite() &&
                                it.longitude.isFinite() &&
                                it.latitude in -90.0..90.0 &&
                                it.longitude in -180.0..180.0
                        }
                        .orEmpty()
                    val cleanCustomCampus = sanitizeCustomCampusName(item?.customCampusName)
                    val normalizedPreset = ZjuCampusPresets.normalizeId(
                        item?.defaultPresetId?.takeIf { it.isNotBlank() } ?: defaults.defaultPresetId
                    )
                    val cleanCustomLocs = sanitizeCustomLocations(item?.savedCustomLocations ?: emptyList(), cleanCustomCampus)
                    val safeSelectedCustomId = item?.selectedCustomLocationId.orEmpty()
                        .takeIf { id -> id.isNotBlank() && cleanCustomLocs.any { it.id == id } }
                        .orEmpty()
                    result[key] = StoredAccountProfileSettings(
                        pollingScheduleMode = item?.pollingScheduleMode ?: defaults.pollingScheduleMode,
                        pollIntervalSeconds = AppConfig.snapPollIntervalSeconds(
                            item?.pollIntervalSeconds ?: defaults.pollIntervalSeconds
                        ),
                        autoSignNormal = item?.autoSignNormal ?: defaults.autoSignNormal,
                        autoSignRadar = autoRadar,
                        alarmOnNumberRollcall = item?.alarmOnNumberRollcall ?: defaults.alarmOnNumberRollcall,
                        alarmOnQrRollcall = item?.alarmOnQrRollcall ?: defaults.alarmOnQrRollcall,
                        tryFallbackPresetsOnRadarFail = item?.tryFallbackPresetsOnRadarFail ?: defaults.tryFallbackPresetsOnRadarFail,
                        monitorExamReminder = item?.monitorExamReminder ?: defaults.monitorExamReminder,
                        waitBeforeAutoSignEnabled = item?.waitBeforeAutoSignEnabled ?: defaults.waitBeforeAutoSignEnabled,
                        autoSignWaitMode = item?.autoSignWaitMode ?: defaults.autoSignWaitMode,
                        autoSignWaitPercent = (item?.autoSignWaitPercent ?: defaults.autoSignWaitPercent)
                            .coerceIn(AppConfig.MIN_WAIT_PERCENT, AppConfig.MAX_WAIT_PERCENT),
                        autoSignWaitCount = (item?.autoSignWaitCount ?: defaults.autoSignWaitCount)
                            .coerceIn(AppConfig.MIN_WAIT_COUNT, AppConfig.MAX_WAIT_COUNT),
                        zhiyunAlarmPreloadEnabled = item?.zhiyunAlarmPreloadEnabled
                            ?: defaults.zhiyunAlarmPreloadEnabled,
                        zhiyunPreloadRetentionMinutes = AppConfig.sanitizeZhiyunPreloadMinutes(
                            item?.zhiyunPreloadRetentionMinutes ?: defaults.zhiyunPreloadRetentionMinutes
                        ),
                        zhiyunPreloadWifiOnly = item?.zhiyunPreloadWifiOnly
                            ?: defaults.zhiyunPreloadWifiOnly,
                        selectedCampus = ZjuCampusPresets.normalizeCampus(item?.selectedCampus, normalizedPreset, cleanCustomCampus),
                        customCampusName = cleanCustomCampus,
                        defaultPresetId = normalizedPreset,
                        savedCustomLocations = cleanCustomLocs,
                        selectedCustomLocationId = safeSelectedCustomId,
                        customLatitude = sanitizeLatitude(item?.customLatitude, defaults.customLatitude),
                        customLongitude = sanitizeLongitude(item?.customLongitude, defaults.customLongitude),
                        useCustomDefaultLocation = item?.useCustomDefaultLocation ?: defaults.useCustomDefaultLocation,
                        customLocationConfigured = item?.customLocationConfigured
                            ?: (item?.useCustomDefaultLocation ?: defaults.useCustomDefaultLocation),
                        presetOverrides = cleanOverrides,
                        courseBindings = cleanBindings
                    )
                }
                result
            } catch (_: Exception) {
                mutableMapOf()
            }
        }

        fun parseVaultRecordsJson(gson: Gson, raw: String): List<StoredAccountRecord> {
            return try {
                val type = object : TypeToken<List<RawStoredAccountRecord?>>() {}.type
                val parsed: List<RawStoredAccountRecord?>? = gson.fromJson(raw, type)
                if (parsed == null) return emptyList()
                val now = System.currentTimeMillis()
                parsed.mapNotNull { item ->
                    val id = item?.accountId?.trim().orEmpty()
                    if (id.isBlank()) return@mapNotNull null
                    StoredAccountRecord(
                        accountId = id,
                        studentId = item?.studentId.orEmpty(),
                        displayName = item?.displayName.orEmpty(),
                        password = item?.password.orEmpty(),
                        cookiesJson = item?.cookiesJson.orEmpty(),
                        lastUsedMillis = item?.lastUsedMillis ?: now,
                        deviceId = item?.deviceId.orEmpty(),
                        consecutiveAuthFailures = (item?.consecutiveAuthFailures ?: 0).coerceAtLeast(0),
                        consecutiveDefinitiveAuthFailures = (item?.consecutiveDefinitiveAuthFailures ?: 0).coerceAtLeast(0),
                        needsRelogin = item?.needsRelogin ?: false,
                        reloginReason = item?.reloginReason.orEmpty()
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun parseScheduleBucketsJson(gson: Gson, raw: String): MutableMap<String, StoredAccountScheduleBucket> {
            return try {
                val type = object : TypeToken<Map<String?, RawStoredAccountScheduleBucket?>>() {}.type
                val parsed: Map<String?, RawStoredAccountScheduleBucket?>? = gson.fromJson(raw, type)
                if (parsed == null) return mutableMapOf()
                val result = mutableMapOf<String, StoredAccountScheduleBucket>()
                for ((key, bucket) in parsed) {
                    if (key.isNullOrBlank()) continue
                    result[key] = StoredAccountScheduleBucket(
                        slots = bucket?.slots?.filterNotNull().orEmpty(),
                        meta = bucket?.meta.orEmpty(),
                        excludedCourses = bucket?.excludedCourses?.filterNotNull().orEmpty(),
                        customPollingWindows = bucket?.customPollingWindows
                            ?.mapNotNull { it?.sanitized() }
                            ?.distinctBy { it.id }
                            ?.take(MAX_CUSTOM_POLLING_WINDOWS)
                            .orEmpty()
                    )
                }
                result
            } catch (_: Exception) {
                mutableMapOf()
            }
        }
    }
}
