package io.github.genzju.tronalarm.data.model

import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil

/**
 * 学在浙大（TronAlarm）四大签到类型
 */
enum class RollcallType(val displayName: String, val badgeText: String) {
    RADAR("雷达定位签到", "雷达"),
    NORMAL("普通一键签到", "普通"),
    NUMBER("数字口令签到", "数字"),
    QR("二维码动态签到", "扫码"),
    EXAM("课程考试提醒", "考试");

    val canFullyAutomate: Boolean
        get() = this == RADAR || this == NORMAL
}

/**
 * 应用外观深色模式（全局通用，默认跟随系统）
 */
enum class AppThemeMode(val displayName: String) {
    LIGHT("浅色"),
    DARK("深色"),
    SYSTEM("跟随系统")
}

/**
 * 页面切换动效类型（全局通用，可在「闹钟设置 -> 更多功能 -> 页面动效」中切换）
 */
enum class AppAnimationMode(
    val displayName: String,
    val description: String
) {
    @SerializedName(value = "MICRO_FADE", alternate = ["SMOOTH", "SPRING"])
    MICRO_FADE("微距淡入", "页面微距平移淡入"),

    @SerializedName(value = "SCALE_FADE", alternate = ["ZOOM"])
    SCALE_FADE("缩放渐显", "页面层叠缩放渐显"),

    @SerializedName(value = "BOTTOM_ONLY", alternate = ["MINIMAL"])
    BOTTOM_ONLY("仅底部", "仅保留底部导航栏动效"),

    @SerializedName(value = "NONE")
    NONE("无动效", "切换页面无过渡动效")
}

/**
 * 后台轮询时段状态分类（供界面渲染对应 Compose 原生矢量图标）
 */
enum class ScheduleWindowStateKind {
    NONE,
    STANDBY,
    ACTIVE_CLASS,
    WARNING
}

/**
 * 自动轮询时段模式（全时段轮询 vs 本学期上课期间及前后各5分钟轮询，并列可选）
 */
enum class PollingScheduleMode(
    val shortTitle: String,
    val subtitle: String
) {
    ALL_TIME(
        shortTitle = "全时段轮询",
        subtitle = "全天24h不间断巡检"
    ),
    CLASS_TIME_WINDOW(
        shortTitle = "上课期间轮询",
        subtitle = "上课期间±5min巡检"
    )
}

/**
 * 单场签到任务数据模型（对应 /api/radar/rollcalls 返回结构，兼容 status 与 status_name）
 */
data class RollcallTask(
    val rollcallId: Long,
    val courseId: Long,
    val courseTitle: String,
    val title: String,
    val teacherName: String,
    val status: String,
    val statusName: String = "",
    val rollcallStatus: String,
    val isRadar: Boolean,
    val isNumber: Boolean,
    val isExpired: Boolean,
    val source: String,
    val rollcallTime: String,
    val examId: Long = 0L,
    val rawType: String = ""
) {
    val type: RollcallType
        get() = when {
            source.equals("exam", ignoreCase = true) || rawType.equals("exam", ignoreCase = true) ->
                RollcallType.EXAM
            source.equals("qr", ignoreCase = true) ||
                rawType.equals("qr_rollcall", ignoreCase = true) ||
                rawType.contains("qr", ignoreCase = true) ->
                RollcallType.QR
            isNumber ||
                source.equals("number", ignoreCase = true) ||
                rawType.contains("number", ignoreCase = true) ->
                RollcallType.NUMBER
            isRadar ||
                source.equals("radar", ignoreCase = true) ||
                rawType.contains("radar", ignoreCase = true) ->
                RollcallType.RADAR
            else -> RollcallType.NORMAL
        }

    val isSelfRegistration: Boolean
        get() = source.equals("self_registration", ignoreCase = true) ||
            rawType.equals("self_registration", ignoreCase = true)

    val isSigned: Boolean
        get() = isConfirmedAttendance(status) || isConfirmedAttendance(statusName)

    val isOngoing: Boolean
        get() = !isExpired && !rollcallStatus.equals("finished", ignoreCase = true)

    val needsAction: Boolean
        get() = isOngoing && !isSigned

    companion object {
        fun isConfirmedAttendance(raw: String): Boolean {
            val s = raw.lowercase().trim()
            return s == "on_call_fine" ||
                s == "on_call" ||
                s == "present" ||
                s == "late" ||
                s == "tardy" ||
                s == "leave" ||
                s == "early_leave" ||
                s == "excused"
        }
    }
}

/**
 * 浙大紫金港与玉泉校区实测教学楼坐标预设
 * 数据参考 zjutools.top 收录开源项目 5dbwat4/ZJU-live-better (courses.zju/autosign.js RadarInfo)
 */
data class CampusLocationPreset(
    val id: String,
    val campus: String,
    val buildingName: String,
    val latitude: Double,
    val longitude: Double
) {
    val fullName: String get() = "$campus · $buildingName"
}

/**
 * 用户长按 3 秒微调后的预设默认位置经纬度覆盖项
 */
data class PresetCoordinateOverride(
    val presetId: String,
    val latitude: Double,
    val longitude: Double
)

/**
 * 用户新增并命名的自定义雷达坐标（与所属校区绑定，支持保存多个）
 */
data class SavedCustomLocation(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val campus: String = ZjuCampusPresets.CAMPUS_ZIJINGANG
)

/**
 * 雷达定位设置导入/导出快照（JSON）
 */
data class RadarLocationExportBundle(
    val version: Int = 1,
    val selectedCampus: String = ZjuCampusPresets.CAMPUS_ZIJINGANG,
    val customCampusName: String = "",
    val defaultPresetId: String = "zjg_east",
    val useCustomDefaultLocation: Boolean = false,
    val selectedCustomLocationId: String = "",
    val presetOverrides: Map<String, PresetCoordinateOverride> = emptyMap(),
    val savedCustomLocations: List<SavedCustomLocation> = emptyList(),
    val courseBindings: List<CourseLocationBinding> = emptyList()
)

object ZjuCampusPresets {
    const val CAMPUS_ZIJINGANG = "紫金港"
    const val CAMPUS_YUQUAN = "玉泉"

    val CAMPUSES: List<String> = listOf(CAMPUS_ZIJINGANG, CAMPUS_YUQUAN)

    val ALL: List<CampusLocationPreset> = listOf(
        // 紫金港校区（东教=东2教学楼中心、西教、北教、蒙民伟楼、计算中心=海洋大楼公共机房，GCJ-02 实测校准）
        CampusLocationPreset("zjg_east", CAMPUS_ZIJINGANG, "东教", 30.301426, 120.089781),
        CampusLocationPreset("zjg_west", CAMPUS_ZIJINGANG, "西教", 30.301730, 120.085042),
        CampusLocationPreset("zjg_north", CAMPUS_ZIJINGANG, "北教", 30.305142, 120.077135),
        CampusLocationPreset("zjg_mmw", CAMPUS_ZIJINGANG, "蒙民伟楼", 30.303850, 120.090300),
        CampusLocationPreset("zjg_lab", CAMPUS_ZIJINGANG, "计算中心", 30.302465, 120.083845),
        // 玉泉校区（教七 / 教四 / 教一）
        CampusLocationPreset("yq_j7", CAMPUS_YUQUAN, "教七", 30.263907, 120.120344),
        CampusLocationPreset("yq_j4", CAMPUS_YUQUAN, "教四", 30.261555, 120.122176),
        CampusLocationPreset("yq_j1", CAMPUS_YUQUAN, "教一", 30.262544, 120.123853)
    )

    val ZIJINGANG_PRESETS: List<CampusLocationPreset>
        get() = ALL.filter { it.campus == CAMPUS_ZIJINGANG }

    val YUQUAN_PRESETS: List<CampusLocationPreset>
        get() = ALL.filter { it.campus == CAMPUS_YUQUAN }

    fun allCampuses(customCampusName: String = ""): List<String> {
        val cleanCustom = customCampusName.trim()
        return if (cleanCustom.isNotEmpty() && cleanCustom !in CAMPUSES) {
            CAMPUSES + cleanCustom
        } else {
            CAMPUSES
        }
    }

    fun normalizeCampus(
        raw: String?,
        fallbackPresetId: String = "zjg_east",
        customCampusName: String = ""
    ): String {
        val clean = raw?.trim().orEmpty()
        val allowed = allCampuses(customCampusName)
        return if (clean in allowed) clean else findDefaultById(fallbackPresetId).campus
    }

    fun presetsForCampus(
        campus: String,
        overrides: Map<String, PresetCoordinateOverride> = emptyMap()
    ): List<CampusLocationPreset> {
        val clean = campus.trim()
        if (clean !in CAMPUSES) return emptyList()
        return allWithOverrides(overrides).filter { it.campus == clean }
    }

    fun normalizeId(id: String): String = when (id) {
        "zjg_dyp" -> "zjg_north"
        "zjg_far_west" -> "zjg_west"
        "zjg_haina", "zjg_chengjun", "zjg_hetong", "zjg_med", "zjg_cab" -> "zjg_east"
        "yq_j11" -> "yq_j4"
        else -> id
    }

    fun findDefaultById(id: String): CampusLocationPreset {
        val normalized = normalizeId(id)
        return ALL.firstOrNull { it.id == normalized } ?: ALL.first()
    }

    fun findById(
        id: String,
        overrides: Map<String, PresetCoordinateOverride> = emptyMap()
    ): CampusLocationPreset {
        val base = findDefaultById(id)
        val ov = overrides[base.id]
        return if (ov != null) {
            base.copy(latitude = ov.latitude, longitude = ov.longitude)
        } else {
            base
        }
    }

    fun allWithOverrides(
        overrides: Map<String, PresetCoordinateOverride> = emptyMap()
    ): List<CampusLocationPreset> {
        if (overrides.isEmpty()) return ALL
        return ALL.map { base ->
            val ov = overrides[base.id]
            if (ov != null) base.copy(latitude = ov.latitude, longitude = ov.longitude) else base
        }
    }
}

/**
 * 浙大本学期学年与学期判定器（用于严格剔除非本学期历史课程与常驻公共课）
 */
data class ZjuAcademicTermInfo(
    val startYear: Int,
    val endYear: Int,
    val termNumber: Int // 1 = 秋冬学期 (秋/冬/秋冬), 2 = 春夏学期 (春/夏/春夏)
) {
    val academicYearName: String get() = "$startYear-$endYear"
    val semesterId: String get() = "$startYear-$endYear-$termNumber"
    val courseCodePrefix: String get() = "($startYear-$endYear-$termNumber)"
    val termDisplayName: String
        get() = if (termNumber == 1) "$academicYearName 秋冬学期" else "$academicYearName 春夏学期"

    companion object {
        private val CODE_SEMESTER_REGEX = Regex("""\((\d{4}-\d{4})-([12])\)""")
        private val YEAR_PAIR_REGEX = Regex("""(20\d{2})\s*[-~至/]\s*(20\d{2})""")

        fun currentForDate(date: LocalDate = LocalDate.now()): ZjuAcademicTermInfo {
            val y = date.year
            val m = date.monthValue
            return when {
                // 8月 ~ 12月：当年开始的秋冬学期 (如 2026-12 -> 2026-2027-1)
                m >= 8 -> ZjuAcademicTermInfo(y, y + 1, 1)
                // 1月 ~ 2月上旬(寒假前)：上一自然年开始的秋冬学期末尾 (如 2027-01 -> 2026-2027-1)
                m == 1 || (m == 2 && date.dayOfMonth < 12) -> ZjuAcademicTermInfo(y - 1, y, 1)
                // 2月中旬 ~ 7月：上一自然年开始的春夏学期 (如 2027-03 -> 2026-2027-2)
                else -> ZjuAcademicTermInfo(y - 1, y, 2)
            }
        }

        /**
         * 严格判定学在浙大 /api/my-courses 条目是否属于当前在读本学期课程
         */
        fun isCourseInCurrentTerm(
            courseCode: String,
            academicYearName: String,
            academicYearActive: Boolean?,
            semesterName: String,
            startDateIso: String,
            endDateIso: String,
            today: LocalDate = LocalDate.now(),
            activeTerm: ZjuAcademicTermInfo = currentForDate(today)
        ): Boolean {
            val cleanCode = courseCode.trim()
            val cleanYear = academicYearName.trim()
            val cleanSem = semesterName.trim()

            // 1. 若明确给出了结束日期且已早于今天超过 3 天，视为已结课历史课程，直接剔除
            val parsedEnd = parseIsoLocalDate(endDateIso)
            if (parsedEnd != null && parsedEnd.isBefore(today.minusDays(3))) {
                return false
            }

            // 2. 浙大标准选课课号前缀判定：(YYYY-YYYY-1) 或 (YYYY-YYYY-2)
            val codeMatch = CODE_SEMESTER_REGEX.find(cleanCode)
            if (codeMatch != null) {
                val codeYear = codeMatch.groupValues[1]
                val codeTerm = codeMatch.groupValues[2].toIntOrNull()
                if (codeYear != activeTerm.academicYearName || codeTerm != activeTerm.termNumber) {
                    return false
                }
                return isSubSemesterActiveOrInCurrentBigTerm(cleanSem, activeTerm.termNumber)
            }

            // 3. 按 academic_year 字段判定（如 "2026-2027"）
            val yearMatch = YEAR_PAIR_REGEX.find(cleanYear)
            if (yearMatch != null) {
                val normalizedYear = "${yearMatch.groupValues[1]}-${yearMatch.groupValues[2]}"
                if (normalizedYear != activeTerm.academicYearName) {
                    return false
                }
                if (cleanSem.isNotEmpty()) {
                    return isSubSemesterActiveOrInCurrentBigTerm(cleanSem, activeTerm.termNumber)
                }
                return academicYearActive != false
            }

            // 4. 无标准学年与课号的课程（如新生养成教育、实验室安全、跨年常驻公开课）：
            // 仅当同时具备合法本学期起止日期窗口（总跨度 <= 210 天且覆盖当前日期）时才保留，否则一律剔除
            val parsedStart = parseIsoLocalDate(startDateIso)
            if (parsedStart != null && parsedEnd != null) {
                val spanDays = java.time.temporal.ChronoUnit.DAYS.between(parsedStart, parsedEnd)
                if (spanDays in 1..210 &&
                    !today.isBefore(parsedStart.minusDays(14)) &&
                    !today.isAfter(parsedEnd.plusDays(3))
                ) {
                    return true
                }
            }

            return false
        }

        private fun isSubSemesterActiveOrInCurrentBigTerm(semesterName: String, termNumber: Int): Boolean {
            if (semesterName.isBlank()) return true
            val hasAutumnWinter = semesterName.contains("秋") ||
                semesterName.contains("冬") ||
                semesterName.contains("第一学期") ||
                semesterName == "1"
            val hasSpringSummer = semesterName.contains("春") ||
                semesterName.contains("夏") ||
                semesterName.contains("第二学期") ||
                semesterName == "2"
            return if (termNumber == 1) {
                if (hasSpringSummer && !hasAutumnWinter) false else true
            } else {
                if (hasAutumnWinter && !hasSpringSummer) false else true
            }
        }

        /**
         * 针对课表时段轮询：判断短学期课程（仅"秋"或仅"冬"、仅"春"或仅"夏"）在指定日期是否处于行课期
         * 若已同步校历精确起止日期则优先按校历边界判断；未同步时回退至月日安全缓冲区间
         */
        fun isSubSemesterHavingClassOnDate(
            semesterHalf: String,
            date: LocalDate,
            calendar: ZjuAcademicCalendarConfig? = null
        ): Boolean {
            val s = semesterHalf.trim()
            if (s.isEmpty() || s.contains("秋冬") || s.contains("春夏")) return true
            val firstStart = calendar?.parsedFirstHalfStart()
            val firstEnd = calendar?.parsedFirstHalfEnd()
            val secondStart = calendar?.parsedSecondHalfStart()
            val secondEnd = calendar?.parsedSecondHalfEnd()
            val calMatchesTerm = calendar != null &&
                calendar.semesterId == currentForDate(date).semesterId &&
                firstStart != null && firstEnd != null && secondStart != null && secondEnd != null
            if (calMatchesTerm) {
                return when {
                    (s.contains("秋") && !s.contains("冬")) || (s.contains("春") && !s.contains("夏")) ->
                        !date.isBefore(firstStart) && !date.isAfter(firstEnd)
                    (s.contains("冬") && !s.contains("秋")) || (s.contains("夏") && !s.contains("春")) ->
                        !date.isBefore(secondStart) && !date.isAfter(secondEnd)
                    else -> true
                }
            }
            val m = date.monthValue
            val d = date.dayOfMonth
            return when {
                s.contains("秋") && !s.contains("冬") -> {
                    // 秋学期：8月下旬 ~ 11月24日（含考试/补课缓冲）
                    m in 8..10 || (m == 11 && d <= 24)
                }
                s.contains("冬") && !s.contains("秋") -> {
                    // 冬学期：11月8日 ~ 次年2月上旬
                    (m == 11 && d >= 8) || m == 12 || m == 1 || (m == 2 && d <= 12)
                }
                s.contains("春") && !s.contains("夏") -> {
                    // 春学期：2月中旬 ~ 5月12日
                    (m == 2 && d >= 10) || m in 3..4 || (m == 5 && d <= 12)
                }
                s.contains("夏") && !s.contains("春") -> {
                    // 夏学期：4月24日 ~ 7月下旬
                    (m == 4 && d >= 24) || m in 5..7
                }
                else -> true
            }
        }

        fun formatSemesterLabel(
            academicYearName: String,
            semesterName: String,
            fallbackAcademicYear: String = ""
        ): String {
            val cleanYear = academicYearName.trim().ifBlank { fallbackAcademicYear.trim() }
            val cleanSem = semesterName.trim()
            return when {
                cleanSem.isEmpty() -> cleanYear
                cleanYear.isEmpty() -> cleanSem
                cleanSem.contains(cleanYear) -> cleanSem
                else -> "$cleanYear $cleanSem"
            }
        }

        private fun parseIsoLocalDate(raw: String): LocalDate? {
            val trimmed = raw.trim()
            if (trimmed.length < 10) return null
            return runCatching { LocalDate.parse(trimmed.substring(0, 10)) }.getOrNull()
        }
    }
}

/**
 * 浙大校历单条调休对调记录（参考 Celechron exchange 结构：前 8 位放假日，后 8 位补课日）
 */
data class ZjuCalendarExchange(
    val holidayDateIso: String, // yyyy-MM-dd（原上课日改为放假）
    val workdayDateIso: String, // yyyy-MM-dd（实际按 holidayDateIso 课表行课）
    val name: String
)

enum class ZjuCalendarDayKind {
    NORMAL,
    HOLIDAY,
    EXCHANGE_HOLIDAY,
    EXCHANGE_WORKDAY
}

/**
 * 某一自然日经浙大校历解析后的实际行课语义
 */
data class ZjuCalendarDayAdjustment(
    val date: LocalDate,
    val kind: ZjuCalendarDayKind,
    val labelName: String = "",
    val effectiveSourceDate: LocalDate = date,
    val targetDate: LocalDate? = null
) {
    val isAdjusted: Boolean get() = kind != ZjuCalendarDayKind.NORMAL
    val isOffDay: Boolean get() = kind == ZjuCalendarDayKind.HOLIDAY || kind == ZjuCalendarDayKind.EXCHANGE_HOLIDAY

    /**
     * 后台签到守护卡片小字展示文本（仅当 isAdjusted == true 时非空）
     */
    val guardNoticeText: String?
        get() = when (kind) {
            ZjuCalendarDayKind.NORMAL -> null
            ZjuCalendarDayKind.HOLIDAY -> {
                val clean = labelName.ifBlank { "节假日" }
                "今日校历调休：${clean}放假（常规课表不轮询）"
            }
            ZjuCalendarDayKind.EXCHANGE_HOLIDAY -> {
                val clean = labelName.ifBlank { "节假日" }
                val srcWeek = ZjuBellSchedule.weekdayName(date.dayOfWeek.value)
                val targetPart = targetDate?.let { "，原${srcWeek}课调至 ${it.monthValue}月${it.dayOfMonth}日" }.orEmpty()
                "今日校历调休：${clean}放假$targetPart"
            }
            ZjuCalendarDayKind.EXCHANGE_WORKDAY -> {
                val clean = labelName.ifBlank { "节假日" }
                val srcWeek = ZjuBellSchedule.weekdayName(effectiveSourceDate.dayOfWeek.value)
                "今日校历调休：${clean}调休（按${srcWeek}课表行课）"
            }
        }

    /**
     * 常驻通知栏精简调休前缀
     */
    val compactNotificationTag: String?
        get() = when (kind) {
            ZjuCalendarDayKind.NORMAL -> null
            ZjuCalendarDayKind.HOLIDAY -> "${labelName.ifBlank { "节假日" }}放假"
            ZjuCalendarDayKind.EXCHANGE_HOLIDAY -> "${labelName.ifBlank { "节假日" }}放假"
            ZjuCalendarDayKind.EXCHANGE_WORKDAY ->
                "${labelName.ifBlank { "节假日" }}调休(按${ZjuBellSchedule.weekdayName(effectiveSourceDate.dayOfWeek.value)})"
        }
}

/**
 * 浙大校历与调休配置（兼容 Celechron `http://calendar.celechron.top/{semesterId}.json` 格式）
 */
data class ZjuAcademicCalendarConfig(
    val semesterId: String = "",
    val firstHalfStartIso: String = "",
    val firstHalfEndIso: String = "",
    val secondHalfStartIso: String = "",
    val secondHalfEndIso: String = "",
    val holidays: Map<String, String> = emptyMap(), // yyyy-MM-dd -> 节假日名称（合并 holiday 与 dummy）
    val exchanges: List<ZjuCalendarExchange> = emptyList(),
    val fetchedAtMillis: Long = 0L,
    val sourceLabel: String = "Celechron 校历"
) {
    fun parsedFirstHalfStart(): LocalDate? = parseIso(firstHalfStartIso)
    fun parsedFirstHalfEnd(): LocalDate? = parseIso(firstHalfEndIso)
    fun parsedSecondHalfStart(): LocalDate? = parseIso(secondHalfStartIso)
    fun parsedSecondHalfEnd(): LocalDate? = parseIso(secondHalfEndIso)

    @Suppress("USELESS_ELVIS")
    fun isValid(): Boolean =
        (semesterId ?: "").isNotBlank() &&
            parsedFirstHalfStart() != null &&
            parsedFirstHalfEnd() != null &&
            parsedSecondHalfStart() != null &&
            parsedSecondHalfEnd() != null

    /**
     * 解析指定自然日 [date] 在校历下的放假/对调语义：
     * 1. 若命中小长假对调的补课端（workdayDate），按原放假日（holidayDate）课表行课；
     * 2. 若命中对调的放假端（holidayDate），当日放假并标注调往日期；
     * 3. 若命中 holiday / dummy，当日放假；
     * 4. 其余返回 NORMAL。
     */
    @Suppress("USELESS_ELVIS")
    fun resolveDate(date: LocalDate): ZjuCalendarDayAdjustment {
        val dateIso = date.toString()
        val safeExchanges = exchanges ?: emptyList()
        val safeHolidays = holidays ?: emptyMap()
        for (ex in safeExchanges) {
            if (ex.workdayDateIso == dateIso) {
                val src = parseIso(ex.holidayDateIso) ?: date
                return ZjuCalendarDayAdjustment(
                    date = date,
                    kind = ZjuCalendarDayKind.EXCHANGE_WORKDAY,
                    labelName = ex.name ?: "",
                    effectiveSourceDate = src,
                    targetDate = src
                )
            }
        }
        for (ex in safeExchanges) {
            if (ex.holidayDateIso == dateIso) {
                val target = parseIso(ex.workdayDateIso)
                return ZjuCalendarDayAdjustment(
                    date = date,
                    kind = ZjuCalendarDayKind.EXCHANGE_HOLIDAY,
                    labelName = ex.name ?: "",
                    effectiveSourceDate = date,
                    targetDate = target
                )
            }
        }
        val holName = safeHolidays[dateIso]
        if (holName != null) {
            return ZjuCalendarDayAdjustment(
                date = date,
                kind = ZjuCalendarDayKind.HOLIDAY,
                labelName = holName,
                effectiveSourceDate = date
            )
        }
        return ZjuCalendarDayAdjustment(
            date = date,
            kind = ZjuCalendarDayKind.NORMAL,
            effectiveSourceDate = date
        )
    }

    /**
     * 解析某一次性自定义日期参与校历调休后的实际执行日期：
     * - 若该日期在对调中被调往 workdayDate，则返回 workdayDate；
     * - 若该日期为纯放假日（无补课对调），返回 null（跳过）；
     * - 否则原样返回该日期。
     */
    fun resolveAdjustedOneTimeDate(originalDate: LocalDate): LocalDate? {
        val adj = resolveDate(originalDate)
        return when (adj.kind) {
            ZjuCalendarDayKind.EXCHANGE_HOLIDAY -> adj.targetDate
            ZjuCalendarDayKind.HOLIDAY -> null
            ZjuCalendarDayKind.NORMAL, ZjuCalendarDayKind.EXCHANGE_WORKDAY -> originalDate
        }
    }

    companion object {
        const val CELECHRON_CALENDAR_BASE_URL = "http://calendar.celechron.top/"
        private val COMPACT_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")

        fun buildCalendarUrl(semesterId: String): String =
            "$CELECHRON_CALENDAR_BASE_URL$semesterId.json"

        private fun parseCompactDate(raw: String?): LocalDate? {
            val s = raw?.trim().orEmpty()
            if (s.length != 8 || !s.all { it.isDigit() }) return null
            return runCatching { LocalDate.parse(s, COMPACT_DATE_FMT) }.getOrNull()
        }

        private fun parseIso(raw: String?): LocalDate? {
            val s = raw?.trim().orEmpty()
            if (s.length < 10) return null
            return runCatching { LocalDate.parse(s.substring(0, 10)) }.getOrNull()
        }

        fun parseCelechronJson(
            semesterId: String,
            rawJson: String,
            fetchedAtMillis: Long = System.currentTimeMillis()
        ): ZjuAcademicCalendarConfig? {
            val cleanSem = semesterId.trim()
            if (cleanSem.isEmpty() || rawJson.isBlank()) return null
            return runCatching {
                val root = JsonParser.parseString(rawJson).takeIf { it.isJsonObject }?.asJsonObject
                    ?: return null
                val startEndArr = root.get("startEnd")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?: return null
                if (startEndArr.size() != 4) return null
                val bounds = (0 until 4).map { idx ->
                    val el = startEndArr[idx]
                    val str = if (el != null && el.isJsonPrimitive) el.asString else ""
                    parseCompactDate(str) ?: return null
                }

                val exchanges = mutableListOf<ZjuCalendarExchange>()
                val exchangeWorkdayIsos = mutableSetOf<String>()
                root.get("exchange")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
                    val cleanKey = k.trim()
                    if (cleanKey.length >= 16) {
                        val holidayDate = parseCompactDate(cleanKey.substring(0, 8))
                        val workdayDate = parseCompactDate(cleanKey.substring(8, 16))
                        val name = if (v != null && v.isJsonPrimitive) v.asString.trim() else ""
                        if (holidayDate != null && workdayDate != null) {
                            exchanges.add(
                                ZjuCalendarExchange(
                                    holidayDateIso = holidayDate.toString(),
                                    workdayDateIso = workdayDate.toString(),
                                    name = name.ifBlank { "节假日" }
                                )
                            )
                            exchangeWorkdayIsos.add(workdayDate.toString())
                        }
                    }
                }

                val holidays = linkedMapOf<String, String>()
                fun harvestHolidays(key: String) {
                    root.get(key)?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
                        val date = parseCompactDate(k) ?: return@forEach
                        val iso = date.toString()
                        if (iso in exchangeWorkdayIsos) return@forEach
                        val name = if (v != null && v.isJsonPrimitive) v.asString.trim() else ""
                        holidays.putIfAbsent(iso, name.ifBlank { "节假日" })
                    }
                }
                harvestHolidays("holiday")
                harvestHolidays("dummy")

                ZjuAcademicCalendarConfig(
                    semesterId = cleanSem,
                    firstHalfStartIso = bounds[0].toString(),
                    firstHalfEndIso = bounds[1].toString(),
                    secondHalfStartIso = bounds[2].toString(),
                    secondHalfEndIso = bounds[3].toString(),
                    holidays = holidays,
                    exchanges = exchanges,
                    fetchedAtMillis = fetchedAtMillis,
                    sourceLabel = "Celechron 校历"
                )
            }.getOrNull()
        }
    }
}

/**
 * 用户自定义课表外轮询时段（支持每周多选或一次性指定日期，并可单独控制是否参与校历调休）
 */
data class CustomPollingWindow(
    val id: String,
    val label: String = "",
    val daysOfWeek: List<Int> = emptyList(),      // 1 = 周一 .. 7 = 周日
    val startMinuteOfDay: Int = 19 * 60,          // 0 .. 1438
    val endMinuteOfDay: Int = 21 * 60,            // start + 1 .. 1439
    val followCalendarAdjustment: Boolean = true, // 是否参与校历调休
    val isOneTime: Boolean = false,               // 是否为一次性时段
    val oneTimeDateIso: String = "",              // yyyy-MM-dd（仅 isOneTime == true 时有效）
    val enabled: Boolean = true
) {
    val displayTitle: String
        get() = label.trim().ifBlank { if (isOneTime) "一次性时段" else "自定义时段" }

    val timeRangeText: String
        get() = "${ZjuBellSchedule.formatMinuteOfDay(startMinuteOfDay)}-${ZjuBellSchedule.formatMinuteOfDay(endMinuteOfDay)}"

    fun pollWindowRangeText(bufferMinutes: Int = ZjuBellSchedule.DEFAULT_BUFFER_MINUTES): String {
        val s = (startMinuteOfDay - bufferMinutes).coerceAtLeast(MIN_START_MINUTE)
        val e = (endMinuteOfDay + bufferMinutes).coerceAtMost(MAX_END_MINUTE)
        return "${ZjuBellSchedule.formatMinuteOfDay(s)}-${ZjuBellSchedule.formatMinuteOfDay(e)}"
    }

    @Suppress("USELESS_ELVIS")
    fun parsedOneTimeDate(): LocalDate? {
        val s = (oneTimeDateIso ?: "").trim()
        if (s.length < 10) return null
        return runCatching { LocalDate.parse(s.substring(0, 10)) }.getOrNull()
    }

    fun effectiveOneTimeDate(calendar: ZjuAcademicCalendarConfig? = null): LocalDate? {
        if (!isOneTime) return null
        // 一次性时段始终按指定日期生效，不参与校历调休
        return parsedOneTimeDate()
    }

    fun isExpiredAt(
        now: LocalDateTime = LocalDateTime.now(),
        calendar: ZjuAcademicCalendarConfig? = null,
        bufferMinutes: Int = ZjuBellSchedule.DEFAULT_BUFFER_MINUTES
    ): Boolean {
        if (!isOneTime) return false
        val effDate = effectiveOneTimeDate(calendar) ?: return true
        val today = now.toLocalDate()
        if (effDate.isBefore(today)) return true
        if (effDate == today) {
            val nowSec = now.hour * 3600 + now.minute * 60 + now.second
            val effectiveEndMin = (endMinuteOfDay + bufferMinutes).coerceIn(0, MAX_END_MINUTE)
            return nowSec > effectiveEndMin * 60
        }
        return false
    }

    fun scheduleSummaryText(): String {
        if (isOneTime) {
            val d = parsedOneTimeDate()
            val datePart = if (d != null) "一次性 ${d.monthValue}月${d.dayOfMonth}日" else "一次性"
            return "$datePart $timeRangeText"
        }
        val sorted = daysOfWeek.filter { it in 1..7 }.distinct().sorted()
        val datePart = when {
            sorted.size == 7 -> "每天"
            sorted == listOf(1, 2, 3, 4, 5) -> "工作日"
            sorted == listOf(6, 7) -> "周末"
            sorted.isEmpty() -> "未选星期"
            else -> "每" + sorted.joinToString("、") { ZjuBellSchedule.weekdayName(it) }
        }
        val calPart = if (followCalendarAdjustment) "参与调休" else "不参与调休"
        return "$datePart $timeRangeText · $calPart"
    }

    @Suppress("USELESS_ELVIS")
    fun sanitized(): CustomPollingWindow? {
        val cleanId = (id ?: "").trim()
        if (cleanId.isEmpty()) return null
        val safeStart = startMinuteOfDay.coerceIn(MIN_START_MINUTE, MAX_START_MINUTE)
        val safeEnd = endMinuteOfDay.coerceIn(safeStart + 1, MAX_END_MINUTE)
        val safeDays = (daysOfWeek ?: emptyList()).filter { it in 1..7 }.distinct().sorted()
        val safeDate = parsedOneTimeDate()?.toString().orEmpty()
        if (isOneTime && safeDate.isEmpty()) return null
        if (!isOneTime && safeDays.isEmpty()) return null
        return copy(
            id = cleanId,
            label = (label ?: "").trim().take(24),
            daysOfWeek = if (isOneTime) emptyList() else safeDays,
            startMinuteOfDay = safeStart,
            endMinuteOfDay = safeEnd,
            followCalendarAdjustment = if (isOneTime) false else followCalendarAdjustment,
            oneTimeDateIso = if (isOneTime) safeDate else ""
        )
    }

    fun toPseudoScheduleSlot(effectiveDayOfWeek: Int): CourseScheduleSlot = CourseScheduleSlot(
        courseName = displayTitle,
        dayOfWeek = effectiveDayOfWeek.coerceIn(1, 7),
        startPeriod = 0,
        endPeriod = 0,
        startMinuteOfDay = startMinuteOfDay,
        endMinuteOfDay = endMinuteOfDay,
        semesterHalf = "",
        location = if (isOneTime) "一次性自定义" else "自定义时段",
        teacher = ""
    )

    companion object {
        const val MIN_START_MINUTE = 0
        const val MAX_START_MINUTE = 24 * 60 - 2 // 23:58
        const val MIN_END_MINUTE = 1             // 00:01
        const val MAX_END_MINUTE = 24 * 60 - 1   // 23:59
        const val WHEEL_MINUTE_STEP = 5
        const val DEFAULT_DURATION_MINUTES = 45

        fun snapMinuteOfDayToStep(
            minuteOfDay: Int,
            stepMinutes: Int = WHEEL_MINUTE_STEP
        ): Int {
            val step = stepMinutes.coerceAtLeast(1)
            val maxOnGrid = (MAX_END_MINUTE / step) * step
            val clamped = minuteOfDay.coerceIn(MIN_START_MINUTE, MAX_END_MINUTE)
            val snapped = ((clamped + step / 2) / step) * step
            return snapped.coerceIn(MIN_START_MINUTE, maxOnGrid)
        }

        /**
         * 调整开始时刻时自动保障起止区间严格合法且对齐滚轮步进（默认 5 分钟间隔：00:00 <= start < end <= 23:55）
         */
        fun adjustTimeRangeOnStartChanged(
            newStartMinute: Int,
            currentEndMinute: Int,
            defaultDurationMinutes: Int = DEFAULT_DURATION_MINUTES,
            stepMinutes: Int = WHEEL_MINUTE_STEP
        ): Pair<Int, Int> {
            val step = stepMinutes.coerceAtLeast(1)
            val maxEnd = (MAX_END_MINUTE / step) * step
            val maxStart = (maxEnd - step).coerceAtLeast(MIN_START_MINUTE)
            val safeStart = snapMinuteOfDayToStep(newStartMinute, step).coerceIn(MIN_START_MINUTE, maxStart)
            val snappedCurrentEnd = snapMinuteOfDayToStep(currentEndMinute, step)
            val safeEnd = if (snappedCurrentEnd > safeStart) {
                snappedCurrentEnd.coerceIn(safeStart + step, maxEnd)
            } else {
                val durAligned = ((defaultDurationMinutes.coerceAtLeast(step) + step - 1) / step) * step
                (safeStart + durAligned).coerceAtMost(maxEnd)
            }
            return safeStart to safeEnd
        }

        /**
         * 调整结束时刻时自动保障起止区间严格合法且对齐滚轮步进（默认 5 分钟间隔：00:00 <= start < end <= 23:55）
         */
        fun adjustTimeRangeOnEndChanged(
            currentStartMinute: Int,
            newEndMinute: Int,
            defaultDurationMinutes: Int = DEFAULT_DURATION_MINUTES,
            stepMinutes: Int = WHEEL_MINUTE_STEP
        ): Pair<Int, Int> {
            val step = stepMinutes.coerceAtLeast(1)
            val maxEnd = (MAX_END_MINUTE / step) * step
            val minEnd = step.coerceAtMost(maxEnd)
            val safeEnd = snapMinuteOfDayToStep(newEndMinute, step).coerceIn(minEnd, maxEnd)
            val snappedCurrentStart = snapMinuteOfDayToStep(currentStartMinute, step)
            val safeStart = if (snappedCurrentStart < safeEnd) {
                snappedCurrentStart.coerceIn(MIN_START_MINUTE, safeEnd - step)
            } else {
                val durAligned = ((defaultDurationMinutes.coerceAtLeast(step) + step - 1) / step) * step
                (safeEnd - durAligned).coerceAtLeast(MIN_START_MINUTE)
            }
            return safeStart to safeEnd
        }
    }
}

/**
 * 浙江大学官方作息时间表（第 1 ~ 15 节精确起止分钟数）与上下课 ±5 分钟轮询窗口计算器（支持校历调休与自定义时段）
 */
object ZjuBellSchedule {
    const val DEFAULT_BUFFER_MINUTES = 5
    private const val MAX_LOOKAHEAD_DAYS = 14

    // periodNumber -> Pair(startMinuteOfDay, endMinuteOfDay)
    private val PERIOD_MINUTES: Map<Int, Pair<Int, Int>> = mapOf(
        1 to (8 * 60 + 0 to 8 * 60 + 45),     // 08:00 - 08:45
        2 to (8 * 60 + 50 to 9 * 60 + 35),    // 08:50 - 09:35
        3 to (10 * 60 + 0 to 10 * 60 + 45),   // 10:00 - 10:45
        4 to (10 * 60 + 50 to 11 * 60 + 35),  // 10:50 - 11:35
        5 to (11 * 60 + 40 to 12 * 60 + 25),  // 11:40 - 12:25
        6 to (13 * 60 + 25 to 14 * 60 + 10),  // 13:25 - 14:10
        7 to (14 * 60 + 15 to 15 * 60 + 0),   // 14:15 - 15:00
        8 to (15 * 60 + 5 to 15 * 60 + 50),   // 15:05 - 15:50
        9 to (16 * 60 + 15 to 17 * 60 + 0),   // 16:15 - 17:00
        10 to (17 * 60 + 5 to 17 * 60 + 50),  // 17:05 - 17:50
        11 to (18 * 60 + 50 to 19 * 60 + 35), // 18:50 - 19:35
        12 to (19 * 60 + 40 to 20 * 60 + 25), // 19:40 - 20:25
        13 to (20 * 60 + 30 to 21 * 60 + 15), // 20:30 - 21:15
        14 to (21 * 60 + 20 to 22 * 60 + 5),  // 21:20 - 22:05
        15 to (22 * 60 + 10 to 22 * 60 + 55)  // 22:10 - 22:55
    )

    fun periodRangeToMinutes(startPeriod: Int, endPeriod: Int): Pair<Int, Int>? {
        val s = PERIOD_MINUTES[startPeriod]?.first ?: return null
        val e = PERIOD_MINUTES[endPeriod.coerceAtLeast(startPeriod)]?.second ?: return null
        return s to e
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val clamped = minuteOfDay.coerceIn(0, 24 * 60 - 1)
        val h = clamped / 60
        val m = clamped % 60
        return "%02d:%02d".format(h, m)
    }

    fun weekdayName(dayOfWeek: Int): String = when (dayOfWeek) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> "周$dayOfWeek"
    }

    data class WindowEvaluation(
        val isActiveNow: Boolean,
        val activeSlot: CourseScheduleSlot? = null,
        val activeCustomWindow: CustomPollingWindow? = null,
        val nextSlot: CourseScheduleSlot? = null,
        val nextWindowStartLabel: String? = null,
        val millisUntilNextWindow: Long? = null,
        val todayAdjustment: ZjuCalendarDayAdjustment? = null
    )

    /**
     * 过滤掉用户取消勾选轮询的课程时段（默认全部课程均参与轮询）
     */
    fun filterSelectedSlots(
        slots: List<CourseScheduleSlot>,
        excludedCourses: Set<String>
    ): List<CourseScheduleSlot> {
        if (excludedCourses.isEmpty()) return slots
        return slots.filterNot { it.courseName in excludedCourses }
    }

    /**
     * 支持校历调休与自定义课表外时段的轮询窗口计算器：
     * - 常规课表时段自动遵循校历放假（holiday/dummy）与对调（exchange，补课日按原放假日星期与短学期判定）并带 ±bufferMinutes 缓冲；
     * - 自定义课表外时段支持周期每周多选与一次性指定日期，按各条目的 followCalendarAdjustment 独立决定是否跟随校历调休；
     * - 未命中当前窗口时向前扫描最多 14 天（覆盖国庆等长假跨周场景）及全部未过期一次性时段，算出精确的下次自动开启时间。
     */
    fun evaluatePollingWindow(
        slots: List<CourseScheduleSlot>,
        now: LocalDateTime = LocalDateTime.now(),
        bufferMinutes: Int = DEFAULT_BUFFER_MINUTES,
        customWindows: List<CustomPollingWindow> = emptyList(),
        calendar: ZjuAcademicCalendarConfig? = null
    ): WindowEvaluation {
        val today = now.toLocalDate()
        val todayAdj = calendar?.resolveDate(today)
        val activeCustom = customWindows.filter { it.enabled }
        if (slots.isEmpty() && activeCustom.isEmpty()) {
            return WindowEvaluation(
                isActiveNow = false,
                todayAdjustment = todayAdj
            )
        }

        val nowSecondOfDay = now.hour * 3600 + now.minute * 60 + now.second
        val maxEndMinute = 24 * 60 - 1

        var bestNextSlot: CourseScheduleSlot? = null
        var bestNextTitle: String = ""
        var bestSecondsUntil = Long.MAX_VALUE
        var bestDayOffset = Long.MAX_VALUE
        var bestWinStartMin = Int.MAX_VALUE
        var bestCandidateDate: LocalDate = today

        fun considerNextCandidate(
            candidateDate: LocalDate,
            dayOffset: Long,
            winStartMin: Int,
            slot: CourseScheduleSlot,
            displayTitle: String
        ) {
            val winStartSec = winStartMin * 60
            val secondsUntil = if (dayOffset == 0L) {
                (winStartSec - nowSecondOfDay).toLong()
            } else {
                (dayOffset * 86400L) - nowSecondOfDay + winStartSec
            }
            if (secondsUntil <= 0L) return
            if (secondsUntil < bestSecondsUntil ||
                (secondsUntil == bestSecondsUntil && slot.startMinuteOfDay < (bestNextSlot?.startMinuteOfDay ?: Int.MAX_VALUE))
            ) {
                bestSecondsUntil = secondsUntil
                bestNextSlot = slot
                bestNextTitle = displayTitle
                bestDayOffset = dayOffset
                bestWinStartMin = winStartMin
                bestCandidateDate = candidateDate
            }
        }

        // 1. 按天遍历 [0..MAX_LOOKAHEAD_DAYS]（含今天）评估常规课表与周期自定义时段
        for (offset in 0..MAX_LOOKAHEAD_DAYS) {
            val date = today.plusDays(offset.toLong())
            val dayAdj = calendar?.resolveDate(date)
            val isOffDay = dayAdj?.isOffDay == true
            val effectiveSourceDate = dayAdj?.effectiveSourceDate ?: date
            val effectiveDow = effectiveSourceDate.dayOfWeek.value
            val naturalDow = date.dayOfWeek.value

            // 1A. 常规课表时段（始终参与校历调休）
            if (!isOffDay) {
                for (slot in slots) {
                    if (slot.dayOfWeek != effectiveDow) continue
                    if (!ZjuAcademicTermInfo.isSubSemesterHavingClassOnDate(slot.semesterHalf, effectiveSourceDate, calendar)) {
                        continue
                    }
                    val winStartMin = (slot.startMinuteOfDay - bufferMinutes).coerceAtLeast(0)
                    val winStartSec = winStartMin * 60
                    val winEndSec = (slot.endMinuteOfDay + bufferMinutes).coerceAtMost(maxEndMinute) * 60
                    if (offset == 0 && nowSecondOfDay in winStartSec..winEndSec) {
                        return WindowEvaluation(
                            isActiveNow = true,
                            activeSlot = slot,
                            todayAdjustment = todayAdj
                        )
                    }
                    if (offset > 0 || winStartSec > nowSecondOfDay) {
                        considerNextCandidate(
                            candidateDate = date,
                            dayOffset = offset.toLong(),
                            winStartMin = winStartMin,
                            slot = slot,
                            displayTitle = "《${slot.courseName}》"
                        )
                    }
                }
            }

            // 1B. 周期自定义课表外时段（默认同样在所选起止时间前后各延伸 bufferMinutes）
            for (cw in activeCustom) {
                if (cw.isOneTime) continue
                val matchedToday = if (cw.followCalendarAdjustment) {
                    !isOffDay && effectiveDow in cw.daysOfWeek
                } else {
                    naturalDow in cw.daysOfWeek
                }
                if (!matchedToday) continue
                val winStartMin = (cw.startMinuteOfDay - bufferMinutes).coerceIn(0, maxEndMinute)
                val winStartSec = winStartMin * 60
                val winEndSec = (cw.endMinuteOfDay + bufferMinutes).coerceIn(winStartMin, maxEndMinute) * 60
                val pseudoSlot = cw.toPseudoScheduleSlot(if (cw.followCalendarAdjustment) effectiveDow else naturalDow)
                if (offset == 0 && nowSecondOfDay in winStartSec..winEndSec) {
                    return WindowEvaluation(
                        isActiveNow = true,
                        activeSlot = pseudoSlot,
                        activeCustomWindow = cw,
                        todayAdjustment = todayAdj
                    )
                }
                if (offset > 0 || winStartSec > nowSecondOfDay) {
                    considerNextCandidate(
                        candidateDate = date,
                        dayOffset = offset.toLong(),
                        winStartMin = winStartMin,
                        slot = pseudoSlot,
                        displayTitle = cw.displayTitle
                    )
                }
            }
        }

        // 2. 评估所有一次性自定义时段（允许超过 14 天之后的未来指定日期，默认前后各延伸 bufferMinutes）
        for (cw in activeCustom) {
            if (!cw.isOneTime) continue
            val effDate = cw.effectiveOneTimeDate(calendar) ?: continue
            val dayOffset = ChronoUnit.DAYS.between(today, effDate)
            if (dayOffset < 0L) continue
            val winStartMin = (cw.startMinuteOfDay - bufferMinutes).coerceIn(0, maxEndMinute)
            val winStartSec = winStartMin * 60
            val winEndSec = (cw.endMinuteOfDay + bufferMinutes).coerceIn(winStartMin, maxEndMinute) * 60
            val pseudoSlot = cw.toPseudoScheduleSlot(effDate.dayOfWeek.value)
            if (dayOffset == 0L && nowSecondOfDay in winStartSec..winEndSec) {
                return WindowEvaluation(
                    isActiveNow = true,
                    activeSlot = pseudoSlot,
                    activeCustomWindow = cw,
                    todayAdjustment = todayAdj
                )
            }
            if (dayOffset > 0L || winStartSec > nowSecondOfDay) {
                considerNextCandidate(
                    candidateDate = effDate,
                    dayOffset = dayOffset,
                    winStartMin = winStartMin,
                    slot = pseudoSlot,
                    displayTitle = cw.displayTitle
                )
            }
        }

        val next = bestNextSlot ?: return WindowEvaluation(
            isActiveNow = false,
            todayAdjustment = todayAdj
        )
        val dayPrefix = when {
            bestDayOffset == 0L -> "今日"
            bestDayOffset == 1L -> "明日"
            bestDayOffset in 2L..7L -> weekdayName(bestCandidateDate.dayOfWeek.value)
            else -> "${bestCandidateDate.monthValue}月${bestCandidateDate.dayOfMonth}日"
        }
        val label = "$dayPrefix ${formatMinuteOfDay(bestWinStartMin)}（$bestNextTitle）"
        return WindowEvaluation(
            isActiveNow = false,
            nextSlot = next,
            nextWindowStartLabel = label,
            millisUntilNextWindow = (bestSecondsUntil * 1000L).coerceAtLeast(1000L),
            todayAdjustment = todayAdj
        )
    }

    /**
     * 返回当前时刻正在进行中的全部课堂时段（用于「课堂实时列表」全上课期间直接展示智云课堂跳转入口，支持校历调休）
     */
    fun findOngoingClassSlots(
        slots: List<CourseScheduleSlot>,
        now: LocalDateTime = LocalDateTime.now(),
        bufferMinutes: Int = DEFAULT_BUFFER_MINUTES,
        calendar: ZjuAcademicCalendarConfig? = null
    ): List<CourseScheduleSlot> {
        if (slots.isEmpty()) return emptyList()
        val today = now.toLocalDate()
        val dayAdj = calendar?.resolveDate(today)
        if (dayAdj?.isOffDay == true) return emptyList()
        val effectiveSourceDate = dayAdj?.effectiveSourceDate ?: today
        val effectiveDow = effectiveSourceDate.dayOfWeek.value
        val nowSecondOfDay = now.hour * 3600 + now.minute * 60 + now.second
        return slots
            .filter { slot ->
                slot.dayOfWeek == effectiveDow &&
                    ZjuAcademicTermInfo.isSubSemesterHavingClassOnDate(slot.semesterHalf, effectiveSourceDate, calendar)
            }
            .filter { slot ->
                val winStartSec = (slot.startMinuteOfDay - bufferMinutes).coerceAtLeast(0) * 60
                val winEndSec = (slot.endMinuteOfDay + bufferMinutes).coerceAtMost(24 * 60 - 1) * 60
                nowSecondOfDay in winStartSec..winEndSec
            }
            .distinctBy { it.courseName.trim() }
    }
}

/**
 * 本学期单次每周课程上课时间段
 */
data class CourseScheduleSlot(
    val courseName: String,
    val dayOfWeek: Int,         // 1 = 周一 .. 7 = 周日
    val startPeriod: Int,       // 起始节次 (1..15)
    val endPeriod: Int,         // 结束节次 (1..15)
    val startMinuteOfDay: Int,  // 上课时刻（如 08:00 = 480）
    val endMinuteOfDay: Int,    // 下课时刻（如 09:35 = 575）
    val semesterHalf: String = "",
    val location: String = "",
    val teacher: String = ""
) {
    val weekdayText: String
        get() = ZjuBellSchedule.weekdayName(dayOfWeek)

    val classTimeRangeText: String
        get() = "${ZjuBellSchedule.formatMinuteOfDay(startMinuteOfDay)}-${ZjuBellSchedule.formatMinuteOfDay(endMinuteOfDay)}"

    val pollWindowRangeText: String
        get() {
            val s = (startMinuteOfDay - ZjuBellSchedule.DEFAULT_BUFFER_MINUTES).coerceAtLeast(0)
            val e = (endMinuteOfDay + ZjuBellSchedule.DEFAULT_BUFFER_MINUTES).coerceAtMost(24 * 60 - 1)
            return "${ZjuBellSchedule.formatMinuteOfDay(s)}-${ZjuBellSchedule.formatMinuteOfDay(e)}"
        }

    val periodRangeText: String
        get() = if (startPeriod == endPeriod) "第${startPeriod}节" else "第${startPeriod}-${endPeriod}节"
}

/**
 * 本学期课程列表项（用于绑定每门课专属教室坐标）
 */
data class CourseBrief(
    val courseId: Long,
    val name: String,
    val instructors: String,
    val department: String = "",
    val semesterLabel: String = "",
    val courseCode: String = "",
    val dateRange: String = ""
)

/**
 * 课程专属坐标覆盖配置
 */
data class CourseLocationBinding(
    val courseId: Long,
    val courseName: String,
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val autoLearned: Boolean = false
)

/**
 * 签到提交结果
 */
data class SignResult(
    val success: Boolean,
    val message: String,
    val confirmedStatus: String = "",
    val httpCode: Int = 0
)

/**
 * 学在浙大（TronAlarm）课程考试 / 随堂测试任务模型
 * 对应 /api/todos 与 /api/courses/{courseId}/exam-list 返回结构
 */
data class ExamTask(
    val examId: Long,
    val courseId: Long,
    val courseTitle: String,
    val title: String,
    val startTimeIso: String = "",
    val endTimeIso: String = "",
    val isPublished: Boolean = true,
    val isStarted: Boolean = false,
    val isInProgress: Boolean = false,
    val isClosed: Boolean = false,
    val submissionCount: Int = 0
) {
    val isSubmitted: Boolean
        get() = submissionCount > 0

    val isActiveNow: Boolean
        get() = isExamCurrentlyActive(
            published = isPublished,
            isClosed = isClosed,
            isInProgress = isInProgress,
            isStarted = isStarted,
            startTimeIso = startTimeIso,
            endTimeIso = endTimeIso
        )

    val needsAlert: Boolean
        get() = isActiveNow && !isSubmitted

    val windowText: String
        get() = formatBeijingWindow(startTimeIso, endTimeIso)

    fun examWebUrl(baseUrl: String = "https://courses.zju.edu.cn"): String =
        buildExamWebUrl(baseUrl, courseId, examId)

    fun toAlarmRollcallTask(): RollcallTask = RollcallTask(
        rollcallId = ALARM_ID_BASE + examId,
        courseId = courseId,
        courseTitle = courseTitle.ifBlank { "课程 #$courseId" },
        title = title.ifBlank { "课程考试 / 课堂测试" },
        teacherName = "",
        status = if (isSubmitted) "present" else "absent",
        statusName = if (isSubmitted) "已提交" else "待作答",
        rollcallStatus = if (isClosed) "finished" else "in_progress",
        isRadar = false,
        isNumber = false,
        isExpired = isClosed,
        source = "exam",
        rollcallTime = windowText,
        examId = examId
    )

    companion object {
        const val ALARM_ID_BASE = 1_000_000_000L
        private val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
        private val FULL_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
        private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val EXAM_TODO_TYPES = setOf("exam", "quiz", "testing", "classroom_exam")

        fun isExamTodoType(rawType: String): Boolean =
            rawType.trim().lowercase() in EXAM_TODO_TYPES

        fun buildExamWebUrl(baseUrl: String, courseId: Long, examId: Long): String {
            val cleanBase = baseUrl.trim().trimEnd('/').ifEmpty { "https://courses.zju.edu.cn" }
            return if (courseId > 0L && examId > 0L) {
                "$cleanBase/course/$courseId/learning-activity/full-screen#/exam/$examId"
            } else {
                "$cleanBase/user/index"
            }
        }

        private fun parseIsoInstant(raw: String): Instant? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return runCatching { Instant.parse(trimmed) }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(trimmed).toInstant() }.getOrNull()
        }

        fun isExamCurrentlyActive(
            published: Boolean,
            isClosed: Boolean,
            isInProgress: Boolean,
            isStarted: Boolean,
            startTimeIso: String,
            endTimeIso: String,
            now: Instant = Instant.now()
        ): Boolean {
            if (!published || isClosed) return false
            val endInstant = parseIsoInstant(endTimeIso)
            if (endInstant != null && now.isAfter(endInstant)) return false
            val startInstant = parseIsoInstant(startTimeIso)
            if (startInstant != null && now.isBefore(startInstant)) return false
            return isInProgress || isStarted || (startTimeIso.isBlank() && !isClosed)
        }

        fun formatBeijingWindow(startTimeIso: String, endTimeIso: String): String {
            val startLdt = parseIsoInstant(startTimeIso)?.atZone(SHANGHAI_ZONE)?.toLocalDateTime()
            val endLdt = parseIsoInstant(endTimeIso)?.atZone(SHANGHAI_ZONE)?.toLocalDateTime()
            return when {
                startLdt != null && endLdt != null -> {
                    if (startLdt.toLocalDate() == endLdt.toLocalDate()) {
                        "${startLdt.format(FULL_FMT)} ~ ${endLdt.format(TIME_FMT)}"
                    } else {
                        "${startLdt.format(FULL_FMT)} ~ ${endLdt.format(FULL_FMT)}"
                    }
                }
                startLdt != null -> "${startLdt.format(FULL_FMT)} 开始"
                endLdt != null -> "截止 ${endLdt.format(FULL_FMT)}"
                else -> ""
            }
        }
    }
}

/**
 * 历史签到与闹钟日志条目
 */
data class SignHistoryEntry(
    val id: Long = System.currentTimeMillis(),
    val timestampMillis: Long = System.currentTimeMillis(),
    val rollcallId: Long,
    val courseTitle: String,
    val type: RollcallType,
    val success: Boolean,
    val autoTriggered: Boolean,
    val detail: String,
    val courseId: Long = 0L
)

/**
 * 守护统计单桶计数（用于日 / 月 / 年 / 总四个维度聚合）
 */
data class GuardStatBucket(
    val polls: Long = 0L,
    val pollSuccess: Long = 0L,
    val pollFailure: Long = 0L,
    val signSuccess: Long = 0L,
    val signFailure: Long = 0L
) {
    operator fun plus(other: GuardStatBucket): GuardStatBucket = GuardStatBucket(
        polls = polls + other.polls,
        pollSuccess = pollSuccess + other.pollSuccess,
        pollFailure = pollFailure + other.pollFailure,
        signSuccess = signSuccess + other.signSuccess,
        signFailure = signFailure + other.signFailure
    )

    val totalSigns: Long get() = signSuccess + signFailure

    val pollSuccessRatePct: Double
        get() = if (polls > 0L) pollSuccess * 100.0 / polls else 0.0

    val signSuccessRatePct: Double
        get() = if (totalSigns > 0L) signSuccess * 100.0 / totalSigns else 0.0
}

/**
 * 持久化守护统计快照（类似 AI Token 用量统计：按日 / 月 / 年 / 总精确累计轮询次数与成功/失败数）
 */
data class GuardStatistics(
    val firstRecordedDateIso: String = "",
    val total: GuardStatBucket = GuardStatBucket(),
    val dailyBuckets: Map<String, GuardStatBucket> = emptyMap(),
    val monthlyBuckets: Map<String, GuardStatBucket> = emptyMap(),
    val yearlyBuckets: Map<String, GuardStatBucket> = emptyMap()
) {
    @Suppress("USELESS_ELVIS")
    fun todayBucket(today: LocalDate = LocalDate.now()): GuardStatBucket =
        (dailyBuckets ?: emptyMap())[today.toString()] ?: GuardStatBucket()

    @Suppress("USELESS_ELVIS")
    fun monthBucket(today: LocalDate = LocalDate.now()): GuardStatBucket {
        val key = "%04d-%02d".format(today.year, today.monthValue)
        return (monthlyBuckets ?: emptyMap())[key] ?: GuardStatBucket()
    }

    @Suppress("USELESS_ELVIS")
    fun yearBucket(today: LocalDate = LocalDate.now()): GuardStatBucket =
        (yearlyBuckets ?: emptyMap())[today.year.toString()] ?: GuardStatBucket()

    @Suppress("USELESS_ELVIS")
    fun totalBucket(): GuardStatBucket = total ?: GuardStatBucket()

    @Suppress("USELESS_ELVIS")
    fun recentDailySeries(days: Int = 7, today: LocalDate = LocalDate.now()): List<Pair<LocalDate, GuardStatBucket>> {
        val map = dailyBuckets ?: emptyMap()
        val safeDays = days.coerceIn(1, 30)
        return (safeDays - 1 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            d to (map[d.toString()] ?: GuardStatBucket())
        }
    }

    fun recordPoll(success: Boolean, today: LocalDate = LocalDate.now()): GuardStatistics =
        recordDelta(
            delta = GuardStatBucket(
                polls = 1L,
                pollSuccess = if (success) 1L else 0L,
                pollFailure = if (success) 0L else 1L
            ),
            today = today
        )

    fun recordSign(success: Boolean, today: LocalDate = LocalDate.now()): GuardStatistics =
        recordDelta(
            delta = GuardStatBucket(
                signSuccess = if (success) 1L else 0L,
                signFailure = if (success) 0L else 1L
            ),
            today = today
        )

    @Suppress("USELESS_ELVIS")
    private fun recordDelta(delta: GuardStatBucket, today: LocalDate): GuardStatistics {
        val dayKey = today.toString()
        val monthKey = "%04d-%02d".format(today.year, today.monthValue)
        val yearKey = today.year.toString()

        val safeDaily = (dailyBuckets ?: emptyMap()).toMutableMap()
        safeDaily[dayKey] = (safeDaily[dayKey] ?: GuardStatBucket()) + delta
        if (safeDaily.size > MAX_DAILY_BUCKETS) {
            val cutoffIso = today.minusDays(MAX_DAILY_BUCKETS.toLong()).toString()
            safeDaily.keys.removeAll { it < cutoffIso }
        }

        val safeMonthly = (monthlyBuckets ?: emptyMap()).toMutableMap()
        safeMonthly[monthKey] = (safeMonthly[monthKey] ?: GuardStatBucket()) + delta
        if (safeMonthly.size > MAX_MONTHLY_BUCKETS) {
            val cutoffMonth = today.minusMonths(MAX_MONTHLY_BUCKETS.toLong())
            val cutoffKey = "%04d-%02d".format(cutoffMonth.year, cutoffMonth.monthValue)
            safeMonthly.keys.removeAll { it < cutoffKey }
        }

        val safeYearly = (yearlyBuckets ?: emptyMap()).toMutableMap()
        safeYearly[yearKey] = (safeYearly[yearKey] ?: GuardStatBucket()) + delta

        val firstDate = (firstRecordedDateIso ?: "").ifBlank { dayKey }
        return GuardStatistics(
            firstRecordedDateIso = firstDate,
            total = (total ?: GuardStatBucket()) + delta,
            dailyBuckets = safeDaily,
            monthlyBuckets = safeMonthly,
            yearlyBuckets = safeYearly
        )
    }

    companion object {
        private const val MAX_DAILY_BUCKETS = 400
        private const val MAX_MONTHLY_BUCKETS = 24
    }
}

enum class AccountDotStatus {
    ACTIVE_OK,
    INACTIVE_OK,
    WARNING,
    CRITICAL
}

/**
 * 已保存账号脱敏摘要（供多账号快捷选号列表展示，不包含密码与 Cookie 原文）
 */
data class SavedAccountSummary(
    val accountId: String,
    val studentId: String,
    val displayName: String = "",
    val hasSavedPassword: Boolean = false,
    val hasSavedCookies: Boolean = false,
    val lastUsedMillis: Long = System.currentTimeMillis(),
    val needsRelogin: Boolean = false,
    val reloginReason: String = "",
    val consecutiveAuthFailures: Int = 0,
    val consecutiveDefinitiveAuthFailures: Int = 0
) {
    val primaryLabel: String
        get() = when {
            studentId.isNotBlank() && displayName.isNotBlank() -> "$studentId（$displayName）"
            studentId.isNotBlank() -> studentId
            displayName.isNotBlank() -> displayName
            else -> "网页会话"
        }

    val hasAuthWarning: Boolean
        get() = !needsRelogin && (consecutiveAuthFailures > 0 || consecutiveDefinitiveAuthFailures > 0)

    fun resolveDotStatus(isActive: Boolean): AccountDotStatus = when {
        needsRelogin -> AccountDotStatus.CRITICAL
        hasAuthWarning -> AccountDotStatus.WARNING
        isActive -> AccountDotStatus.ACTIVE_OK
        else -> AccountDotStatus.INACTIVE_OK
    }
}

/**
 * 用户全局配置（支持多账号快捷切换、自定义校区/预设/多自定义坐标与分项闹钟提醒）
 */
data class AppConfig(
    val baseUrl: String = "https://courses.zju.edu.cn",
    val studentId: String = "",
    val pollIntervalSeconds: Int = DEFAULT_POLL_INTERVAL_SECONDS,
    val pollingScheduleMode: PollingScheduleMode = PollingScheduleMode.ALL_TIME,
    val autoSignNormal: Boolean = true,
    val autoSignRadar: Boolean = true,
    val alarmOnNumberRollcall: Boolean = true,
    val alarmOnQrRollcall: Boolean = true,
    val monitorExamReminder: Boolean = false,
    val waitBeforeAutoSignEnabled: Boolean = false,
    val autoSignWaitMode: AutoSignWaitMode = AutoSignWaitMode.PERCENTAGE,
    val autoSignWaitPercent: Int = DEFAULT_WAIT_PERCENT,
    val autoSignWaitCount: Int = DEFAULT_WAIT_COUNT,
    val zhiyunAlarmPreloadEnabled: Boolean = true,
    val zhiyunPreloadRetentionMinutes: Double = DEFAULT_ZHIYUN_PRELOAD_MINUTES,
    val zhiyunPreloadWifiOnly: Boolean = false,
    val selectedCampus: String = ZjuCampusPresets.CAMPUS_ZIJINGANG,
    val customCampusName: String = "",
    val defaultPresetId: String = "zjg_east",
    val savedCustomLocations: List<SavedCustomLocation> = emptyList(),
    val selectedCustomLocationId: String = "",
    val customLatitude: Double = 30.301426,
    val customLongitude: Double = 120.089781,
    val useCustomDefaultLocation: Boolean = false,
    val customLocationConfigured: Boolean = false,
    val tryFallbackPresetsOnRadarFail: Boolean = false,

    // 手机闹钟提醒分项配置（全局通用）
    val enableFullscreenAlarm: Boolean = true,
    val enableAlarmVibration: Boolean = true,
    val enableAlarmSound: Boolean = true,
    val forceMaxAlarmVolume: Boolean = true,     // 闹钟声道强制拉升至 80% 音量（仅调用闹钟功能开启时生效）
    val customAlarmRingtoneUri: String = "",     // 空字符串表示使用系统默认闹钟铃声
    val customAlarmRingtoneTitle: String = "",   // 展示用铃声名称，空则显示「系统默认闹钟铃声」

    // 权限自检与保活增强配置
    val dashboardPermissionSelfCheckDismissed: Boolean = false,
    val hideFromRecents: Boolean = false,

    // 全局外观主题、页面动效、第三方地图 SDK 隐私合规状态、自定义中继地址与内置浏览器电脑端模式（不随账号切换变化）
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val animationMode: AppAnimationMode = AppAnimationMode.MICRO_FADE,
    val amapPrivacyAgreed: Boolean = false,
    val customQrRelayUrl: String = "",
    val browserDesktopMode: Boolean = false
) {
    fun effectiveQrRelayUrl(): String =
        io.github.genzju.tronalarm.data.protocol.CoreProtocols
            .normalizeCustomRelayUrl(customQrRelayUrl)
            ?.takeIf { it.isNotBlank() }
            ?: io.github.genzju.tronalarm.data.protocol.CoreProtocols.DEFAULT_RELAY_URL

    fun effectiveQrRelayHost(): String =
        io.github.genzju.tronalarm.data.protocol.CoreProtocols.extractRelayHost(effectiveQrRelayUrl())
    fun resolveSelectedCustomLocation(): SavedCustomLocation? {
        if (!useCustomDefaultLocation || selectedCustomLocationId.isBlank()) return null
        return savedCustomLocations.firstOrNull { it.id == selectedCustomLocationId }
    }

    fun collapsedAlarmSettingsSummary(): String = buildList {
        if (enableFullscreenAlarm) add("锁屏弹窗")
        if (enableAlarmVibration) add("振动")
        if (enableAlarmSound) {
            add(if (forceMaxAlarmVolume) "闹钟(80%高音量)" else "闹钟响铃")
        }
    }.ifEmpty { listOf("仅状态栏通知") }.joinToString(" · ")

    fun resolveDefaultCoordinates(
        presetOverrides: Map<String, PresetCoordinateOverride> = emptyMap()
    ): Pair<Double, Double> {
        resolveSelectedCustomLocation()?.let { return it.latitude to it.longitude }
        return if (useCustomDefaultLocation && customLocationConfigured) {
            customLatitude to customLongitude
        } else {
            val preset = ZjuCampusPresets.findById(defaultPresetId, presetOverrides)
            preset.latitude to preset.longitude
        }
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_SECONDS = 20
        const val MAX_RADAR_SCAN_CONSECUTIVE_FAILURES = 8
        const val DEFAULT_DRILL_DELAY_SECONDS = 15
        val DRILL_DELAY_TICKS: List<Int> = listOf(0, 5, 10, 15, 20, 25, 30)

        fun drillDelayToTickIndex(seconds: Int): Int {
            val snapped = DRILL_DELAY_TICKS.minByOrNull { abs(it - seconds) }
                ?: DEFAULT_DRILL_DELAY_SECONDS
            return DRILL_DELAY_TICKS.indexOf(snapped).coerceIn(0, DRILL_DELAY_TICKS.lastIndex)
        }

        fun tickIndexToDrillDelay(index: Int): Int =
            DRILL_DELAY_TICKS[index.coerceIn(0, DRILL_DELAY_TICKS.lastIndex)]
        const val DEFAULT_WAIT_PERCENT = 5
        const val MIN_WAIT_PERCENT = 1
        const val MAX_WAIT_PERCENT = 50
        const val DEFAULT_WAIT_COUNT = 1
        const val MIN_WAIT_COUNT = 1
        const val MAX_WAIT_COUNT = 99
        const val DEFAULT_ZHIYUN_PRELOAD_MINUTES = 5.0
        const val MIN_ZHIYUN_PRELOAD_MINUTES = 0.5
        const val MAX_ZHIYUN_PRELOAD_MINUTES = 9.5

        val ZHIYUN_PRELOAD_TICKS: List<Double> = (1..19).map { it * 0.5 }
        val ZHIYUN_PRELOAD_HIGHLIGHT_INDICES: Set<Int> = setOf(3, 9, 15) // 2.0min, 5.0min, 8.0min

        fun sanitizeZhiyunPreloadMinutes(raw: Double?): Double {
            if (raw == null || !raw.isFinite() || raw <= 0.0) {
                return DEFAULT_ZHIYUN_PRELOAD_MINUTES
            }
            val snappedHalf = kotlin.math.round(raw * 2.0) / 2.0
            return snappedHalf.coerceIn(MIN_ZHIYUN_PRELOAD_MINUTES, MAX_ZHIYUN_PRELOAD_MINUTES)
        }

        fun zhiyunPreloadToTickIndex(minutes: Double): Int {
            val safe = sanitizeZhiyunPreloadMinutes(minutes)
            return ((safe - MIN_ZHIYUN_PRELOAD_MINUTES) / 0.5)
                .let { kotlin.math.round(it).toInt() }
                .coerceIn(0, ZHIYUN_PRELOAD_TICKS.lastIndex)
        }

        fun tickIndexToZhiyunPreload(index: Int): Double =
            ZHIYUN_PRELOAD_TICKS[index.coerceIn(0, ZHIYUN_PRELOAD_TICKS.lastIndex)]

        fun formatZhiyunPreloadMinutes(minutes: Double): String {
            val safe = sanitizeZhiyunPreloadMinutes(minutes)
            return String.format(java.util.Locale.US, "%.1f", safe)
        }

        /**
         * 分档轮询间隔刻度表（共 21 档，默认 20s）：
         * - 5s ~ 10s：每格 1s  -> 5, 6, 7, 8, 9, 10
         * - 10s ~ 20s：每格 2s -> 10, 12, 14, 16, 18, 20
         * - 20s ~ 45s：每格 5s -> 20, 25, 30, 35, 40, 45
         * - 45s ~ 120s：每格 15s -> 45, 60, 75, 90, 105, 120
         */
        val POLL_INTERVAL_TICKS: List<Int> = listOf(
            5, 6, 7, 8, 9, 10,
            12, 14, 16, 18, 20,
            25, 30, 35, 40, 45,
            60, 75, 90, 105, 120
        )
        val POLL_INTERVAL_HIGHLIGHT_INDICES: Set<Int> = setOf(0, 5, 10, 15, 20) // 5s, 10s, 20s, 45s, 120s

        fun snapPollIntervalSeconds(rawSeconds: Int): Int {
            return POLL_INTERVAL_TICKS.minByOrNull { abs(it - rawSeconds) }
                ?: DEFAULT_POLL_INTERVAL_SECONDS
        }

        fun pollIntervalToTickIndex(seconds: Int): Int {
            val snapped = snapPollIntervalSeconds(seconds)
            val idx = POLL_INTERVAL_TICKS.indexOf(snapped)
            return if (idx >= 0) idx else POLL_INTERVAL_TICKS.indexOf(DEFAULT_POLL_INTERVAL_SECONDS)
        }

        fun tickIndexToPollInterval(index: Int): Int {
            return POLL_INTERVAL_TICKS[index.coerceIn(0, POLL_INTERVAL_TICKS.lastIndex)]
        }
    }
}

/**
 * 自动签到前等待同学签到的门槛模式（按全班已签比例 % 或按全班已签人数）
 */
enum class AutoSignWaitMode(val shortTitle: String, val unitSuffix: String) {
    PERCENTAGE("按已签比例", "%"),
    COUNT("按已签人数", "人")
}

/**
 * 全班实时签到进度快照（来自学生端 /api/rollcall/{id}/student_rollcalls）
 */
data class RollcallAttendanceProgress(
    val signedCount: Int,
    val totalCount: Int,
    val selfAlreadySigned: Boolean = false
) {
    val signedPercent: Double
        get() = if (totalCount > 0) signedCount * 100.0 / totalCount else 0.0

    companion object {
        fun evaluateWaitGate(
            progress: RollcallAttendanceProgress,
            mode: AutoSignWaitMode,
            waitPercent: Int,
            waitCount: Int
        ): AutoSignWaitEvaluation {
            val safePercent = waitPercent.coerceIn(AppConfig.MIN_WAIT_PERCENT, AppConfig.MAX_WAIT_PERCENT)
            val safeCount = waitCount.coerceIn(AppConfig.MIN_WAIT_COUNT, AppConfig.MAX_WAIT_COUNT)
            val total = progress.totalCount.coerceAtLeast(0)
            val signed = progress.signedCount.coerceAtLeast(0)

            val required = when {
                total == 1 -> 0
                mode == AutoSignWaitMode.PERCENTAGE -> {
                    if (total <= 0) {
                        1
                    } else {
                        ceil(total * safePercent / 100.0).toInt().coerceIn(1, total - 1)
                    }
                }
                else -> {
                    if (total >= 2) {
                        val maxWaitByHalf = (total / 2).coerceAtLeast(1)
                        safeCount.coerceIn(1, maxWaitByHalf)
                    } else {
                        safeCount
                    }
                }
            }
            val configuredVal = if (mode == AutoSignWaitMode.PERCENTAGE) safePercent else safeCount
            return AutoSignWaitEvaluation(
                shouldProceed = signed >= required,
                requiredSignedCount = required,
                signedCount = signed,
                totalCount = total,
                mode = mode,
                configuredValue = configuredVal
            )
        }
    }
}

data class AutoSignWaitEvaluation(
    val shouldProceed: Boolean,
    val requiredSignedCount: Int,
    val signedCount: Int,
    val totalCount: Int,
    val mode: AutoSignWaitMode,
    val configuredValue: Int
) {
    val progressBanner: String
        get() = when {
            totalCount > 0 && mode == AutoSignWaitMode.PERCENTAGE -> {
                val pctStr = String.format("%.1f", signedCount * 100.0 / totalCount)
                "等待同学签到：$signedCount/$totalCount 人（已签 $pctStr%，需达 $configuredValue% / $requiredSignedCount 人）"
            }
            totalCount > 0 -> {
                "等待同学签到：$signedCount/$totalCount 人（需达 $requiredSignedCount 人）"
            }
            else -> {
                "等待同学签到：已签 $signedCount 人（需达 $requiredSignedCount 人）"
            }
        }
}

/**
 * 智云课堂课程/课次候选与跳转结果（对齐 zjutools.top 收录的 ZJU-live-better / zju-learning-assistant 接口）
 */
data class ZhiyunCourseCandidate(
    val courseId: String,
    val subId: String = "",
    val title: String,
    val teacher: String = "",
    val startAtSec: Long = 0L,
    val endAtSec: Long = 0L,
    val isLiveNow: Boolean = false
)

data class ZhiyunJumpResult(
    val url: String,
    val matched: Boolean,
    val isLiveRoom: Boolean,
    val label: String
)

object ZhiyunClassroomHelper {
    const val ZHIYUN_HOME_URL = "https://classroom.zju.edu.cn/"
    const val ZJU_TENANT_CODE = "112"
    private val COURSE_TITLE_PUNCT_REGEX = Regex("""[\s·•\-_—:：,，、()【】\[\]《》]+""")
    private val TEACHER_SPLIT_REGEX = Regex("""[,，、\s/]+""")
    private val ROMAN_III_REGEX = Regex("""(?<![A-Za-z])III(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val ROMAN_IV_REGEX = Regex("""(?<![A-Za-z])IV(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val ROMAN_II_REGEX = Regex("""(?<![A-Za-z])II(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val ROMAN_I_REGEX = Regex("""(?<![A-Za-z])I(?![A-Za-z])""")

    fun buildLivingRoomUrl(courseId: String, subId: String): String {
        val cid = courseId.trim()
        val sid = subId.trim()
        return when {
            cid.isNotEmpty() && sid.isNotEmpty() ->
                "https://classroom.zju.edu.cn/livingroom?course_id=$cid&sub_id=$sid&tenant_code=$ZJU_TENANT_CODE"
            cid.isNotEmpty() -> buildCourseDetailUrl(cid)
            else -> ZHIYUN_HOME_URL
        }
    }

    fun buildCourseDetailUrl(courseId: String): String {
        val cid = courseId.trim()
        return if (cid.isNotEmpty()) {
            "https://classroom.zju.edu.cn/coursedetail?course_id=$cid&tenant_code=$ZJU_TENANT_CODE"
        } else {
            ZHIYUN_HOME_URL
        }
    }

    fun normalizeCourseTitle(raw: String): String {
        return raw.trim()
            .replace("与", "和")
            .replace("（", "(")
            .replace("）", ")")
            .replace("Ⅰ", "i")
            .replace("Ⅱ", "ii")
            .replace("Ⅲ", "iii")
            .replace("Ⅳ", "iv")
            .replace("Ⅴ", "v")
            .replace("Ⅵ", "vi")
            .replace(COURSE_TITLE_PUNCT_REGEX, "")
            .lowercase()
    }

    private fun extractRomanLevelTag(raw: String): Int? {
        val s = raw.trim()
        return when {
            s.contains("Ⅲ") || ROMAN_III_REGEX.containsMatchIn(s) -> 3
            s.contains("Ⅳ") || ROMAN_IV_REGEX.containsMatchIn(s) -> 4
            s.contains("Ⅱ") || ROMAN_II_REGEX.containsMatchIn(s) -> 2
            s.contains("Ⅰ") || ROMAN_I_REGEX.containsMatchIn(s) -> 1
            else -> null
        }
    }

    private fun extractChineseTierTag(raw: String): Char? {
        for (tier in charArrayOf('甲', '乙', '丙')) {
            if (raw.contains(tier)) return tier
        }
        return null
    }

    private fun lcsLength(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        var prev = IntArray(b.length + 1)
        var curr = IntArray(b.length + 1)
        for (i in a.indices) {
            val ca = a[i]
            for (j in b.indices) {
                curr[j + 1] = if (ca == b[j]) {
                    prev[j] + 1
                } else {
                    maxOf(prev[j + 1], curr[j])
                }
            }
            val tmp = prev
            prev = curr
            curr = tmp
            curr.fill(0)
        }
        return prev[b.length]
    }

    private fun bigramDiceSimilarity(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
        val countsA = HashMap<String, Int>(a.length)
        for (i in 0 until a.length - 1) {
            val bg = a.substring(i, i + 2)
            countsA[bg] = (countsA[bg] ?: 0) + 1
        }
        var intersection = 0
        for (i in 0 until b.length - 1) {
            val bg = b.substring(i, i + 2)
            val left = countsA[bg] ?: 0
            if (left > 0) {
                intersection++
                countsA[bg] = left - 1
            }
        }
        return (2.0 * intersection) / ((a.length - 1) + (b.length - 1)).toDouble()
    }

    fun pickBestCandidate(
        targetCourseTitle: String,
        targetTeacher: String,
        candidates: List<ZhiyunCourseCandidate>,
        nowEpochSec: Long = Instant.now().epochSecond
    ): ZhiyunCourseCandidate? {
        val targetNorm = normalizeCourseTitle(targetCourseTitle)
        if (targetNorm.isEmpty() || candidates.isEmpty()) return null
        val targetRoman = extractRomanLevelTag(targetCourseTitle)
        val targetTier = extractChineseTierTag(targetCourseTitle)
        val teacherTokens = targetTeacher.split(TEACHER_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 }

        var best: ZhiyunCourseCandidate? = null
        var bestScore = Int.MIN_VALUE

        for (c in candidates) {
            val candNorm = normalizeCourseTitle(c.title)
            if (candNorm.isEmpty()) continue

            val candRoman = extractRomanLevelTag(c.title)
            val candTier = extractChineseTierTag(c.title)
            val romanConflict = targetRoman != null && candRoman != null && targetRoman != candRoman
            val tierConflict = targetTier != null && candTier != null && targetTier != candTier

            val rawTitleScore = when {
                candNorm == targetNorm -> 100
                candNorm.contains(targetNorm) || targetNorm.contains(candNorm) -> 78
                else -> {
                    val shorterLen = minOf(candNorm.length, targetNorm.length)
                    if (shorterLen >= 3) {
                        val lcsRatio = lcsLength(candNorm, targetNorm).toDouble() / shorterLen.toDouble()
                        val dice = bigramDiceSimilarity(candNorm, targetNorm)
                        val combined = 0.55 * lcsRatio + 0.45 * dice
                        if (lcsRatio >= 0.75 && combined >= 0.68) (combined * 68).toInt() else 0
                    } else {
                        0
                    }
                }
            }
            val titleScore = rawTitleScore -
                (if (romanConflict) 45 else 0) -
                (if (tierConflict) 35 else 0)
            if (titleScore < 45) continue

            var totalScore = titleScore
            if (teacherTokens.isNotEmpty() && c.teacher.isNotBlank()) {
                if (teacherTokens.any { t -> c.teacher.contains(t, ignoreCase = true) }) {
                    totalScore += 30
                }
            }
            if (c.subId.isNotBlank()) {
                totalScore += 12
            }
            if (c.isLiveNow) {
                totalScore += 20
            }
            if (c.startAtSec > 0L) {
                val endSec = if (c.endAtSec > c.startAtSec) c.endAtSec else c.startAtSec + 5400L
                if (nowEpochSec in (c.startAtSec - 1200L)..(endSec + 1200L)) {
                    totalScore += 25
                } else {
                    val distHours = abs(nowEpochSec - c.startAtSec) / 3600L
                    if (distHours <= 6L) totalScore += 10
                }
            }

            if (totalScore > bestScore) {
                bestScore = totalScore
                best = c
            }
        }
        return best
    }

    /**
     * 当课程标题在学在浙大与智云课堂命名差异较大而未命中标题匹配时，
     * 从当日智云课表中兜底挑选「此刻正在直播/上课中」的唯一课次（若教师名匹配则优先命中），
     * 避免被回退至智云课堂选课主页。
     */
    fun pickOngoingLiveFallback(
        targetTeacher: String,
        candidates: List<ZhiyunCourseCandidate>,
        nowEpochSec: Long = Instant.now().epochSecond
    ): ZhiyunCourseCandidate? {
        val liveCandidates = candidates.filter { c ->
            if (c.courseId.isBlank() || c.subId.isBlank()) return@filter false
            if (c.isLiveNow) return@filter true
            if (c.startAtSec <= 0L) return@filter false
            val endSec = if (c.endAtSec > c.startAtSec) c.endAtSec else c.startAtSec + 5400L
            nowEpochSec in (c.startAtSec - 900L)..(endSec + 900L)
        }
        if (liveCandidates.isEmpty()) return null
        val teacherTokens = targetTeacher.split(TEACHER_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 }
        if (teacherTokens.isNotEmpty()) {
            val teacherMatched = liveCandidates.filter { c ->
                c.teacher.isNotBlank() && teacherTokens.any { t -> c.teacher.contains(t, ignoreCase = true) }
            }
            if (teacherMatched.size == 1) return teacherMatched.first()
            if (teacherMatched.isNotEmpty()) {
                return teacherMatched.firstOrNull { it.isLiveNow } ?: teacherMatched.first()
            }
        }
        return if (liveCandidates.size == 1) liveCandidates.first() else null
    }

    /**
     * 判断当前网页是否停留在智云课堂主页 / 选课列表页（而非目标直播间 livingroom）
     */
    fun isZhiyunHomeOrCourseListUrl(rawUrl: String): Boolean {
        val u = rawUrl.trim().lowercase()
        if (!u.startsWith("https://classroom.zju.edu.cn") &&
            !u.startsWith("http://classroom.zju.edu.cn")
        ) {
            return false
        }
        if (u.contains("/livingroom")) return false
        val afterHost = u.substringAfter("classroom.zju.edu.cn")
        val cleanPath = afterHost.substringBefore('?').substringBefore('#').trimEnd('/')
        return cleanPath.isEmpty() ||
            cleanPath == "/index" ||
            cleanPath == "/index.html" ||
            cleanPath == "/home" ||
            cleanPath == "/mycourse" ||
            cleanPath == "/course" ||
            cleanPath == "/courselist" ||
            cleanPath == "/coursedetail"
    }

    fun buildSsoForwardUrl(targetUrl: String): String {
        val safeTarget = targetUrl.trim().ifBlank { ZHIYUN_HOME_URL }
        val encoded = java.net.URLEncoder.encode(safeTarget, "UTF-8")
        return "https://tgmedia.cmc.zju.edu.cn/index.php?r=auth/login&auType=cmc&tenant_code=$ZJU_TENANT_CODE&forward=$encoded"
    }
}

enum class NetworkProbeStatus {
    OK,
    WARN,
    FAIL
}

data class NetworkProbeItem(
    val id: String,
    val name: String,
    val host: String,
    val status: NetworkProbeStatus,
    val latencyMs: Long,
    val detail: String
)

data class NetworkConnectivityReport(
    val networkTransportLabel: String,
    val checkedAtText: String,
    val items: List<NetworkProbeItem>,
    val overallSummary: String,
    val coreAvailable: Boolean
) {
    companion object {
        const val ID_COURSES = "courses"
        const val ID_ZJUAM = "zjuam"
        const val ID_ZHIYUN = "zhiyun"
        const val ID_ZHIYUN_API = "zhiyun_api"
        const val ID_ZDBK = "zdbk"
        const val ID_YJSY = "yjsy"
        const val ID_CALENDAR = "calendar"
        const val ID_RELAY = "relay"
        const val ID_AMAP = "amap"

        fun summarize(
            networkTransportLabel: String,
            checkedAtText: String,
            items: List<NetworkProbeItem>
        ): NetworkConnectivityReport {
            val coursesItem = items.firstOrNull { it.id == ID_COURSES }
            val zjuamItem = items.firstOrNull { it.id == ID_ZJUAM }
            val coursesFailed = coursesItem?.status == NetworkProbeStatus.FAIL
            val zjuamFailed = zjuamItem?.status == NetworkProbeStatus.FAIL
            val hasAnyWarnOrFail = items.any { it.status != NetworkProbeStatus.OK }

            val summary = when {
                coursesFailed -> "学在浙大核心接口不可达，当前网络无法执行签到守护"
                coursesItem?.status == NetworkProbeStatus.WARN && zjuamFailed ->
                    "学在浙大会话异常且统一身份认证不可达，请检查网络或代理"
                zjuamFailed -> "学在浙大连通正常，但统一身份认证不可达（会话过期后无法自动重登）"
                coursesItem?.status == NetworkProbeStatus.WARN ->
                    "学在浙大服务器可达，但账号会话或接口存在提醒，请查看下方详情"
                hasAnyWarnOrFail -> "核心签到服务连通正常（部分扩展接口存在提醒，详见下方）"
                else -> "当前网络下全部核心与扩展功能均连通可用"
            }

            return NetworkConnectivityReport(
                networkTransportLabel = networkTransportLabel,
                checkedAtText = checkedAtText,
                items = items,
                overallSummary = summary,
                coreAvailable = !coursesFailed
            )
        }
    }
}
