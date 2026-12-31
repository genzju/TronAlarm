package io.github.genzju.tronalarm

import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.model.AppConfig
import io.github.genzju.tronalarm.data.model.AppThemeMode
import io.github.genzju.tronalarm.data.model.CourseBrief
import io.github.genzju.tronalarm.data.model.CourseLocationBinding
import io.github.genzju.tronalarm.data.model.CourseScheduleSlot
import io.github.genzju.tronalarm.data.model.CustomPollingWindow
import io.github.genzju.tronalarm.data.model.ExamTask
import io.github.genzju.tronalarm.data.model.GuardStatistics
import io.github.genzju.tronalarm.data.model.NetworkConnectivityReport
import io.github.genzju.tronalarm.data.model.NetworkProbeItem
import io.github.genzju.tronalarm.data.model.NetworkProbeStatus
import io.github.genzju.tronalarm.data.model.PollingScheduleMode
import io.github.genzju.tronalarm.data.model.PresetCoordinateOverride
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.model.RollcallType
import io.github.genzju.tronalarm.data.model.SavedAccountSummary
import io.github.genzju.tronalarm.data.model.SavedCustomLocation
import io.github.genzju.tronalarm.data.model.RadarLocationExportBundle
import io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper
import io.github.genzju.tronalarm.data.model.ZhiyunCourseCandidate
import io.github.genzju.tronalarm.data.model.ZjuAcademicCalendarConfig
import io.github.genzju.tronalarm.data.model.ZjuAcademicTermInfo
import io.github.genzju.tronalarm.data.model.ZjuBellSchedule
import io.github.genzju.tronalarm.data.model.ZjuCalendarDayKind
import io.github.genzju.tronalarm.data.model.ZjuCampusPresets
import io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient
import io.github.genzju.tronalarm.data.protocol.CoreProtocols
import io.github.genzju.tronalarm.data.qr.QrImageDecoder
import io.github.genzju.tronalarm.data.storage.SecurePrefsStore
import io.github.genzju.tronalarm.service.RollcallMonitorService
import io.github.genzju.tronalarm.util.AppCacheCleaner
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import io.github.genzju.tronalarm.util.DiagnosticLogExporter
import io.github.genzju.tronalarm.util.GeoCoordinateMath
import io.github.genzju.tronalarm.util.HyperOsPermissionHelper
import io.github.genzju.tronalarm.util.MapTileSource
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class CoreProtocolsTest {

    @Test
    fun testZjuCasSecurityJsExactGoldenVectors() {
        val modulus =
            "976fda4c1a673700fd0970e932f86f74965e675a4c97cf8b9973c88bcb1d044e51d19afb99e27af2a691dd1a666e08cd221de76a52afa6bbd5ff6cae141d9641"
        val exponent = "10001"

        assertEquals(
            "56781cf7863f52c1316514052de23c6df548a866914f6b740a8a399c07ba298be11e4067c1bf09baae11af5113d3223fcf8dc226349297287b15d14dbd0e0d28",
            CoreProtocols.encryptZjuCasPassword("Zju@2026#SeekTruth!", modulus, exponent)
        )
        assertEquals(
            "0c6d61bc07129ac98ec2d7ee49a7a3b417444364f410bfd19689005c1e2114e6bb31b319be3c20988b712a3b786a51819735203a0cb19eb62c74dc250c9a8af8",
            CoreProtocols.encryptZjuCasPassword("123456", modulus, exponent)
        )
    }

    @Test
    fun testHaversineDistanceBetweenCampusBuildings() {
        val east = ZjuCampusPresets.findDefaultById("zjg_east")
        val west = ZjuCampusPresets.findDefaultById("zjg_west")
        val d = CoreProtocols.haversineDistanceMeters(east.latitude, east.longitude, west.latitude, west.longitude)
        assertTrue("Expected ZJG East-West distance 300..550m, got $d m", d in 300.0..550.0)
    }

    @Test
    fun testNumberCodeZeroPaddingNormalization() {
        assertEquals("0372", CoreProtocols.normalizeNumberCode("372"))
        assertEquals("0008", CoreProtocols.normalizeNumberCode("8"))
        assertEquals("9527", CoreProtocols.normalizeNumberCode(" 9527 "))
        assertNull(CoreProtocols.normalizeNumberCode(null))
        assertNull(CoreProtocols.normalizeNumberCode(""))
        assertNull(CoreProtocols.normalizeNumberCode("null"))
        assertNull(CoreProtocols.normalizeNumberCode("12345"))
    }

    @Test
    fun testTronAlarmQrMultiFormatParser() {
        val url1 = "https://courses.zju.edu.cn/join?rollcall_id=987654&data=AbCd+EfG%2F123%3D"
        val p1 = CoreProtocols.parseTronAlarmQr(url1)
        assertEquals(987654L, p1.rollcallId)
        assertEquals("AbCd+EfG/123=", p1.dataToken)

        val url2 = "https://courses.zju.edu.cn/api/rollcall/556677/qr#/sign?code=TOKEN_HASH_99"
        val p2 = CoreProtocols.parseTronAlarmQr(url2)
        assertEquals(556677L, p2.rollcallId)
        assertEquals("TOKEN_HASH_99", p2.dataToken)

        val json = """{"rollcall_id": 112233, "data": "DYNAMIC_QR_TOKEN_XYZ"}"""
        val p3 = CoreProtocols.parseTronAlarmQr(json)
        assertEquals(112233L, p3.rollcallId)
        assertEquals("DYNAMIC_QR_TOKEN_XYZ", p3.dataToken)
    }

    @Test
    fun testPresetsCampusExpansionAndCustomOverrides() {
        assertEquals(8, ZjuCampusPresets.ALL.size)
        assertEquals(
            listOf("东教", "西教", "北教", "蒙民伟楼", "计算中心"),
            ZjuCampusPresets.ZIJINGANG_PRESETS.map { it.buildingName }
        )
        assertEquals(listOf("教七", "教四", "教一"), ZjuCampusPresets.YUQUAN_PRESETS.map { it.buildingName })
        assertFalse(ZjuCampusPresets.ALL.any { it.buildingName.contains("大西区") || it.buildingName.contains("紫金港") || it.buildingName.contains("玉泉") })
        assertEquals(ZjuCampusPresets.CAMPUS_ZIJINGANG, ZjuCampusPresets.normalizeCampus("紫金港"))
        assertEquals(ZjuCampusPresets.CAMPUS_YUQUAN, ZjuCampusPresets.normalizeCampus("玉泉"))
        assertEquals(ZjuCampusPresets.CAMPUS_YUQUAN, ZjuCampusPresets.normalizeCampus("未知校区", fallbackPresetId = "yq_j7"))
        assertEquals("海宁", ZjuCampusPresets.normalizeCampus("海宁", customCampusName = "海宁"))
        assertEquals(listOf("紫金港", "玉泉", "海宁"), ZjuCampusPresets.allCampuses("海宁"))
        assertEquals(5, ZjuCampusPresets.presetsForCampus("紫金港").size)
        assertEquals(3, ZjuCampusPresets.presetsForCampus("玉泉").size)

        // 东教校准至东2中心，新增公共机房（计算中心/海洋大楼）
        val dong2 = ZjuCampusPresets.findDefaultById("zjg_east")
        assertEquals(30.301426, dong2.latitude, 1e-6)
        assertEquals(120.089781, dong2.longitude, 1e-6)
        val lab = ZjuCampusPresets.findDefaultById("zjg_lab")
        assertEquals("计算中心", lab.buildingName)
        assertEquals(30.302465, lab.latitude, 1e-6)
        assertEquals(120.083845, lab.longitude, 1e-6)
        val mmw = ZjuCampusPresets.findDefaultById("zjg_mmw")
        assertEquals("蒙民伟楼", mmw.buildingName)
        assertEquals(30.303850, mmw.latitude, 1e-6)
        assertEquals(120.090300, mmw.longitude, 1e-6)

        // 验证旧版 zjg_far_west 自动回退至西教，已精简的紫金港院区 ID 回退至东教，且支持长按 3 秒微调经纬度覆盖
        assertEquals("西教", ZjuCampusPresets.findById("zjg_far_west").buildingName)
        assertEquals("东教", ZjuCampusPresets.findById("zjg_haina").buildingName)
        assertEquals("东教", ZjuCampusPresets.findById("zjg_med").buildingName)
        assertEquals("蒙民伟楼", ZjuCampusPresets.findById("zjg_mmw").buildingName)
        val overrides = mapOf("zjg_east" to PresetCoordinateOverride("zjg_east", 30.303000, 120.090000))
        val customEast = ZjuCampusPresets.findById("zjg_east", overrides)
        assertEquals(30.303000, customEast.latitude, 1e-7)
        assertEquals(120.090000, customEast.longitude, 1e-7)
    }

    @Test
    fun testSteppedPollIntervalDefaultAndRangeTicks() {
        // 默认 20 秒，分档刻度：5~10(1s) / 10~20(2s) / 20~45(5s) / 45~120(15s)，5 个高亮锚点
        assertEquals(20, AppConfig().pollIntervalSeconds)
        assertEquals(setOf(0, 5, 10, 15, 20), AppConfig.POLL_INTERVAL_HIGHLIGHT_INDICES)
        val expectedTicks = listOf(
            5, 6, 7, 8, 9, 10,
            12, 14, 16, 18, 20,
            25, 30, 35, 40, 45,
            60, 75, 90, 105, 120
        )
        assertEquals(expectedTicks, AppConfig.POLL_INTERVAL_TICKS)
        assertEquals(5, AppConfig.tickIndexToPollInterval(0))
        assertEquals(10, AppConfig.tickIndexToPollInterval(5))
        assertEquals(20, AppConfig.tickIndexToPollInterval(10))
        assertEquals(45, AppConfig.tickIndexToPollInterval(15))
        assertEquals(120, AppConfig.tickIndexToPollInterval(20))
        assertEquals(14, AppConfig.snapPollIntervalSeconds(15))
        assertEquals(60, AppConfig.snapPollIntervalSeconds(58))
        assertEquals("全天24h不间断巡检", PollingScheduleMode.ALL_TIME.subtitle)
        assertEquals("上课期间±5min巡检", PollingScheduleMode.CLASS_TIME_WINDOW.subtitle)
    }

    @Test
    fun testCurrentSemesterCourseFiltering() {
        val today = LocalDate.of(2026, 12, 14) // 2026-2027 秋冬学期
        val activeTerm = ZjuAcademicTermInfo.currentForDate(today)
        assertEquals("2026-2027", activeTerm.academicYearName)
        assertEquals(1, activeTerm.termNumber)

        // 1. 本学期标准选课课程应保留
        assertTrue(
            ZjuAcademicTermInfo.isCourseInCurrentTerm(
                courseCode = "(2026-2027-1)-CS2055M-001",
                academicYearName = "2026-2027",
                academicYearActive = true,
                semesterName = "秋冬",
                startDateIso = "",
                endDateIso = "",
                today = today,
                activeTerm = activeTerm
            )
        )

        // 2. 上一学年或春夏学期的未结课历史课程必须被剔除
        assertFalse(
            ZjuAcademicTermInfo.isCourseInCurrentTerm(
                courseCode = "(2025-2026-2)-MATH101-002",
                academicYearName = "2025-2026",
                academicYearActive = false,
                semesterName = "春夏",
                startDateIso = "",
                endDateIso = "",
                today = today,
                activeTerm = activeTerm
            )
        )

        // 3. 无学年与学期的常驻公共课（如往年新生养成教育、实验室安全）必须被剔除
        assertFalse(
            ZjuAcademicTermInfo.isCourseInCurrentTerm(
                courseCode = "PUB_SAFE_01",
                academicYearName = "",
                academicYearActive = null,
                semesterName = "",
                startDateIso = "",
                endDateIso = "",
                today = today,
                activeTerm = activeTerm
            )
        )
    }

    @Test
    fun testClassSchedulePlusMinus5MinutesPollingWindow() {
        // 周一 第 3-5 节：10:00 - 12:25 -> 自动轮询窗口应为 [09:55:00, 12:30:00]
        val (startMin, endMin) = ZjuBellSchedule.periodRangeToMinutes(3, 5)!!
        assertEquals(10 * 60, startMin)
        assertEquals(12 * 60 + 25, endMin)

        val slot = CourseScheduleSlot(
            courseName = "操作系统",
            dayOfWeek = 1, // Monday
            startPeriod = 3,
            endPeriod = 5,
            startMinuteOfDay = startMin,
            endMinuteOfDay = endMin,
            semesterHalf = "秋冬"
        )
        assertEquals("09:55-12:30", slot.pollWindowRangeText)

        // 2026-12-14 是周一
        val beforeWindow = ZjuBellSchedule.evaluatePollingWindow(
            listOf(slot),
            LocalDateTime.of(2026, 12, 14, 9, 54, 59)
        )
        assertFalse(beforeWindow.isActiveNow)
        assertEquals(1000L, beforeWindow.millisUntilNextWindow)

        val exactStart = ZjuBellSchedule.evaluatePollingWindow(
            listOf(slot),
            LocalDateTime.of(2026, 12, 14, 9, 55, 0)
        )
        assertTrue(exactStart.isActiveNow)
        assertEquals("操作系统", exactStart.activeSlot?.courseName)

        val exactEnd = ZjuBellSchedule.evaluatePollingWindow(
            listOf(slot),
            LocalDateTime.of(2026, 12, 14, 12, 30, 0)
        )
        assertTrue(exactEnd.isActiveNow)

        val afterWindow = ZjuBellSchedule.evaluatePollingWindow(
            listOf(slot),
            LocalDateTime.of(2026, 12, 14, 12, 30, 1)
        )
        assertFalse(afterWindow.isActiveNow)
    }

    @Test
    fun testRollcallStatusAndStatusNameClassification() {
        val unsignedQr = RollcallTask(
            rollcallId = 100L,
            courseId = 20L,
            courseTitle = "计算机组成",
            title = "课堂点名",
            teacherName = "王老师",
            status = "absent",
            rollcallStatus = "in_progress",
            isRadar = false,
            isNumber = false,
            isExpired = false,
            source = "qr",
            rollcallTime = "2026-12-14T08:05:00Z"
        )
        assertEquals(RollcallType.QR, unsignedQr.type)
        assertFalse(unsignedQr.isSigned)
        assertTrue(unsignedQr.needsAction)

        val signedViaStatusName = unsignedQr.copy(
            status = "",
            statusName = "on_call_fine",
            isRadar = true,
            source = "radar"
        )
        assertEquals(RollcallType.RADAR, signedViaStatusName.type)
        assertTrue(signedViaStatusName.isSigned)
        assertFalse(signedViaStatusName.needsAction)
    }

    @Test
    fun testFilterSelectedCourseSlotsForPolling() {
        val osSlot = CourseScheduleSlot(
            courseName = "操作系统",
            dayOfWeek = 1,
            startPeriod = 3,
            endPeriod = 5,
            startMinuteOfDay = 10 * 60,
            endMinuteOfDay = 12 * 60 + 25,
            semesterHalf = "秋冬"
        )
        val peSlot = CourseScheduleSlot(
            courseName = "体育课",
            dayOfWeek = 1,
            startPeriod = 6,
            endPeriod = 7,
            startMinuteOfDay = 13 * 60 + 25,
            endMinuteOfDay = 15 * 60,
            semesterHalf = "秋冬"
        )
        val all = listOf(osSlot, peSlot)
        val filtered = ZjuBellSchedule.filterSelectedSlots(all, setOf("体育课"))
        assertEquals(1, filtered.size)
        assertEquals("操作系统", filtered.first().courseName)

        // 2026-12-14 (周一) 13:40 属于体育课时间，但取消勾选后不应触发轮询
        val eval = ZjuBellSchedule.evaluatePollingWindow(
            filtered,
            LocalDateTime.of(2026, 12, 14, 13, 40, 0)
        )
        assertFalse(eval.isActiveNow)

        // 全部取消勾选则列表为空且不会触发轮询
        assertTrue(ZjuBellSchedule.filterSelectedSlots(all, setOf("操作系统", "体育课")).isEmpty())
    }

    @Test
    fun testAutoLearnedBindingAndDiagnosticLogBuffer() {
        val manual = CourseLocationBinding(1L, "编译原理", 30.30, 120.08, "紫金港 · 东教")
        assertFalse(manual.autoLearned)

        val learned = manual.copy(label = "雷达反解自动记忆", autoLearned = true)
        assertTrue(learned.autoLearned)

        DiagnosticLogBuffer.clear()
        DiagnosticLogBuffer.log("TEST", "unit-check-entry")
        val snap = DiagnosticLogBuffer.snapshot()
        assertEquals(1, snap.size)
        assertTrue(snap.first().contains("[TEST] unit-check-entry"))
        DiagnosticLogBuffer.clear()
        assertTrue(DiagnosticLogBuffer.snapshot().isEmpty())
    }

    @Test
    fun testKeepAliveSelfCheckCoreVsRecommendedAndCourseDateRange() {
        val coreMissingNotif = HyperOsPermissionHelper.KeepAliveSelfCheckState(
            isXiaomiDevice = true,
            ignoringBatteryOpt = true,
            notificationsAllowed = false,
            showOnLockScreenAllowed = true,
            backgroundPopupAllowed = true,
            fullScreenIntentAllowed = true,
            fineLocationAllowed = true,
            cameraAllowed = true
        )
        assertFalse(coreMissingNotif.coreAllGood)
        assertTrue(coreMissingNotif.recommendedAllGood)
        assertFalse(coreMissingNotif.allGood)

        val recommendedMissing = coreMissingNotif.copy(
            notificationsAllowed = true,
            fineLocationAllowed = false,
            cameraAllowed = true
        )
        assertTrue(recommendedMissing.coreAllGood)
        assertFalse(recommendedMissing.recommendedAllGood)
        assertFalse(recommendedMissing.allGood)

        val allGranted = recommendedMissing.copy(fineLocationAllowed = true)
        assertTrue(allGranted.coreAllGood)
        assertTrue(allGranted.recommendedAllGood)
        assertTrue(allGranted.allGood)

        val brief = CourseBrief(
            courseId = 99L,
            name = "微积分",
            instructors = "张老师",
            semesterLabel = "2026-2027 秋冬",
            dateRange = "2026-09-14 ~ 2027-01-18"
        )
        assertEquals("2026-09-14 ~ 2027-01-18", brief.dateRange)
    }

    @Test
    fun testSemesterLabelDeduplication() {
        assertEquals(
            "2026-2027秋",
            ZjuAcademicTermInfo.formatSemesterLabel("2026-2027", "2026-2027秋")
        )
        assertEquals(
            "2026-2027秋冬",
            ZjuAcademicTermInfo.formatSemesterLabel("2026-2027", "2026-2027秋冬")
        )
        assertEquals(
            "2026-2027 秋冬",
            ZjuAcademicTermInfo.formatSemesterLabel("2026-2027", "秋冬")
        )
        assertEquals(
            "2026-2027",
            ZjuAcademicTermInfo.formatSemesterLabel("", "", fallbackAcademicYear = "2026-2027")
        )
    }

    @Test
    fun testLegacyConfigDeserializationAndSavedAccountLabel() {
        val legacyJson = """{"studentId":"3000100001","pollIntervalSeconds":10,"signSettingsCollapsed":true}"""
        val parsed = Gson().fromJson(legacyJson, AppConfig::class.java)
        assertEquals("3000100001", parsed.studentId)
        assertFalse(parsed.dashboardPermissionSelfCheckDismissed)
        assertFalse(parsed.hideFromRecents)
        assertEquals(AppAnimationMode.MICRO_FADE, AppConfig().animationMode)
        assertEquals(
            listOf("微距淡入", "缩放渐显", "仅底部", "无动效"),
            AppAnimationMode.entries.map { it.displayName }
        )

        val accWithName = SavedAccountSummary("3000100001", "3000100001", displayName = "张三")
        assertEquals("3000100001（张三）", accWithName.primaryLabel)
        val accIdOnly = SavedAccountSummary("3000100001", "3000100001")
        assertEquals("3000100001", accIdOnly.primaryLabel)
        val accWeb = SavedAccountSummary("web_1", "")
        assertEquals("网页会话", accWeb.primaryLabel)
    }

    @Test
    fun testCollapsedAlarmSummariesAndMultiAccountLegacyGsonDefaults() {
        val alarmDefault = AppConfig()
        assertEquals(
            "锁屏弹窗 · 振动 · 闹钟(80%高音量)",
            alarmDefault.collapsedAlarmSettingsSummary()
        )
        assertEquals(
            "闹钟响铃",
            alarmDefault.copy(
                enableFullscreenAlarm = false,
                enableAlarmVibration = false,
                enableAlarmSound = true,
                forceMaxAlarmVolume = false
            ).collapsedAlarmSettingsSummary()
        )
        assertEquals(
            "仅状态栏通知",
            alarmDefault.copy(
                enableFullscreenAlarm = false,
                enableAlarmVibration = false,
                enableAlarmSound = false,
                forceMaxAlarmVolume = true
            ).collapsedAlarmSettingsSummary()
        )

        assertFalse(AppConfig().tryFallbackPresetsOnRadarFail)
        val legacyParsed = Gson().fromJson("""{"studentId":"3000100001"}""", AppConfig::class.java)
        assertFalse(legacyParsed.tryFallbackPresetsOnRadarFail)
        assertEquals("", legacyParsed.customCampusName)
    }

    @Test
    fun testLegacyV150StoredAccountRecordMigrationAndCopySafety() {
        val gson = Gson()
        val legacyVaultJson = """
            [
              {
                "accountId": "3000100001",
                "studentId": "3000100001",
                "displayName": "测试甲",
                "password": "secret",
                "cookiesJson": "{\"zju.edu.cn\":[]}",
                "lastUsedMillis": 1700000000000
              },
              {
                "accountId": "3000100002",
                "studentId": null,
                "displayName": null,
                "password": null,
                "cookiesJson": null,
                "lastUsedMillis": null,
                "deviceId": null,
                "enrolledCourseIds": [101, null, 102, 101]
              },
              {
                "accountId": "   ",
                "studentId": "bad"
              }
            ]
        """.trimIndent()

        val records = SecurePrefsStore.parseVaultRecordsJson(gson, legacyVaultJson)
        assertEquals(2, records.size)

        val first = records[0]
        assertEquals("3000100001", first.accountId)
        assertEquals("", first.deviceId)
        val copiedFirst = first.copy(cookiesJson = "{\"updated\":true}", lastUsedMillis = 999L)
        assertEquals("{\"updated\":true}", copiedFirst.cookiesJson)
        assertEquals(999L, copiedFirst.lastUsedMillis)
        assertEquals("", copiedFirst.deviceId)

        val second = records[1]
        assertEquals("3000100002", second.accountId)
        assertEquals("", second.studentId)
        assertEquals("", second.displayName)
        assertEquals("", second.password)
        assertEquals("", second.cookiesJson)
        assertEquals("", second.deviceId)
        val copiedSecond = second.copy(cookiesJson = "{}")
        assertEquals("{}", copiedSecond.cookiesJson)
    }

    @Test
    fun testLegacyScheduleBucketsNullSafety() {
        val gson = Gson()
        val bucketsJson = """
            {
              "3000100001": {
                "slots": null,
                "meta": null,
                "excludedCourses": ["体育", null, "音乐"]
              },
              "   ": {
                "meta": "ignored"
              }
            }
        """.trimIndent()
        val buckets = SecurePrefsStore.parseScheduleBucketsJson(gson, bucketsJson)
        assertEquals(1, buckets.size)
        val b = buckets["3000100001"]!!
        assertTrue(b.slots.isEmpty())
        assertEquals("", b.meta)
        assertEquals(listOf("体育", "音乐"), b.excludedCourses)
        assertEquals("ok", b.copy(meta = "ok").meta)
    }

    @Test
    fun testAutoStartCoreCheck() {
        val missingAutoStart = HyperOsPermissionHelper.KeepAliveSelfCheckState(
            isXiaomiDevice = true,
            ignoringBatteryOpt = true,
            notificationsAllowed = true,
            showOnLockScreenAllowed = true,
            backgroundPopupAllowed = true,
            fullScreenIntentAllowed = true,
            fineLocationAllowed = true,
            cameraAllowed = true,
            autoStartAllowed = false
        )
        assertFalse(missingAutoStart.coreAllGood)
        assertTrue(missingAutoStart.copy(autoStartAllowed = true).coreAllGood)
        assertTrue(missingAutoStart.copy(autoStartAllowed = null).coreAllGood)
    }

    @Test
    fun testNewAppConfigFlagsDefaultFalseForLegacyJson() {
        val parsed = Gson().fromJson("""{"studentId":"3000100001"}""", AppConfig::class.java)
        assertFalse(parsed.dashboardPermissionSelfCheckDismissed)
        assertFalse(parsed.hideFromRecents)
    }

    @Test
    fun testPerAccountProfileSettingsIsolationAndGlobalAlarmInvariance() {
        val customLoc = SavedCustomLocation("loc_haining", "海宁教学楼", 30.525000, 120.720000, campus = "海宁")
        val baseGlobal = AppConfig(
            studentId = "3000100001",
            pollingScheduleMode = PollingScheduleMode.CLASS_TIME_WINDOW,
            pollIntervalSeconds = 30,
            autoSignNormal = false,
            autoSignRadar = true,
            alarmOnNumberRollcall = false,
            alarmOnQrRollcall = true,
            tryFallbackPresetsOnRadarFail = true,
            waitBeforeAutoSignEnabled = true,
            autoSignWaitMode = io.github.genzju.tronalarm.data.model.AutoSignWaitMode.COUNT,
            autoSignWaitCount = 12,
            selectedCampus = "海宁",
            customCampusName = "海宁",
            defaultPresetId = "yq_j7",
            savedCustomLocations = listOf(customLoc),
            selectedCustomLocationId = customLoc.id,
            customLatitude = customLoc.latitude,
            customLongitude = customLoc.longitude,
            useCustomDefaultLocation = true,
            customLocationConfigured = true,
            // Tab 2 global alarm/permission/recents settings
            enableFullscreenAlarm = false,
            enableAlarmVibration = false,
            enableAlarmSound = true,
            forceMaxAlarmVolume = false,
            dashboardPermissionSelfCheckDismissed = true,
            hideFromRecents = true
        )
        val overridesA = mapOf("yq_j7" to PresetCoordinateOverride("yq_j7", 30.2640, 120.1204))
        val bindingsA = listOf(CourseLocationBinding(10L, "数学分析", 30.2639, 120.1203, "玉泉 · 教七"))

        val profileA = SecurePrefsStore.extractProfileSettings(baseGlobal, overridesA, bindingsA)
        val profileB = SecurePrefsStore.StoredAccountProfileSettings(
            pollingScheduleMode = PollingScheduleMode.ALL_TIME,
            pollIntervalSeconds = 20,
            autoSignNormal = true,
            autoSignRadar = true,
            alarmOnNumberRollcall = true,
            alarmOnQrRollcall = false,
            tryFallbackPresetsOnRadarFail = false,
            waitBeforeAutoSignEnabled = false,
            selectedCampus = ZjuCampusPresets.CAMPUS_ZIJINGANG,
            customCampusName = "",
            defaultPresetId = "zjg_east",
            useCustomDefaultLocation = false
        )

        val switchedToB = SecurePrefsStore.applyProfileSettingsToConfig(baseGlobal, profileB, studentId = "3000100002")
        assertEquals("3000100002", switchedToB.studentId)
        assertEquals(PollingScheduleMode.ALL_TIME, switchedToB.pollingScheduleMode)
        assertEquals(20, switchedToB.pollIntervalSeconds)
        assertTrue(switchedToB.autoSignNormal)
        assertTrue(switchedToB.alarmOnNumberRollcall)
        assertFalse(switchedToB.alarmOnQrRollcall)
        assertFalse(switchedToB.tryFallbackPresetsOnRadarFail)
        assertFalse(switchedToB.waitBeforeAutoSignEnabled)
        assertEquals(ZjuCampusPresets.CAMPUS_ZIJINGANG, switchedToB.selectedCampus)
        assertEquals("", switchedToB.customCampusName)
        assertEquals("zjg_east", switchedToB.defaultPresetId)
        assertFalse(switchedToB.useCustomDefaultLocation)
        assertTrue(switchedToB.savedCustomLocations.isEmpty())
        // Global Tab 2 settings must remain completely unchanged
        assertFalse(switchedToB.enableFullscreenAlarm)
        assertFalse(switchedToB.enableAlarmVibration)
        assertTrue(switchedToB.enableAlarmSound)
        assertFalse(switchedToB.forceMaxAlarmVolume)
        assertTrue(switchedToB.dashboardPermissionSelfCheckDismissed)
        assertTrue(switchedToB.hideFromRecents)

        val switchedBackToA = SecurePrefsStore.applyProfileSettingsToConfig(switchedToB, profileA, studentId = "3000100001")
        assertEquals(PollingScheduleMode.CLASS_TIME_WINDOW, switchedBackToA.pollingScheduleMode)
        assertEquals(30, switchedBackToA.pollIntervalSeconds)
        assertFalse(switchedBackToA.autoSignNormal)
        assertFalse(switchedBackToA.alarmOnNumberRollcall)
        assertTrue(switchedBackToA.alarmOnQrRollcall)
        assertTrue(switchedBackToA.tryFallbackPresetsOnRadarFail)
        assertTrue(switchedBackToA.waitBeforeAutoSignEnabled)
        assertEquals(io.github.genzju.tronalarm.data.model.AutoSignWaitMode.COUNT, switchedBackToA.autoSignWaitMode)
        assertEquals(12, switchedBackToA.autoSignWaitCount)
        assertEquals("海宁", switchedBackToA.selectedCampus)
        assertEquals("海宁", switchedBackToA.customCampusName)
        assertEquals("yq_j7", switchedBackToA.defaultPresetId)
        assertTrue(switchedBackToA.useCustomDefaultLocation)
        assertEquals(1, switchedBackToA.savedCustomLocations.size)
        assertEquals("海宁", switchedBackToA.savedCustomLocations.first().campus)
        assertEquals(customLoc.latitude to customLoc.longitude, switchedBackToA.resolveDefaultCoordinates())
    }

    @Test
    fun testLegacyAccountProfileSettingsJsonNullSafetyAndRememberedRadarScan() {
        val gson = Gson()
        val raw = """
            {
              "3000100001": {
                "pollingScheduleMode": null,
                "pollIntervalSeconds": 15,
                "autoSignNormal": null,
                "autoSignRadar": false,
                "tryFallbackPresetsOnRadarFail": true,
                "defaultPresetId": "zjg_far_west",
                "savedCustomLocations": [
                  {"id": "c1", "name": "海纳苑教室", "latitude": 30.2991, "longitude": 120.0749},
                  {"id": "c2", "name": "   ", "latitude": 30.30, "longitude": 120.08},
                  {"id": "c3", "name": "越界点", "latitude": 999.0, "longitude": 120.08}
                ],
                "presetOverrides": null,
                "courseBindings": [null]
              },
              "   ": {
                "pollIntervalSeconds": 5
              }
            }
        """.trimIndent()
        val map = SecurePrefsStore.parseAccountProfileSettingsJson(gson, raw)
        assertEquals(1, map.size)
        val p = map["3000100001"]!!
        assertEquals(PollingScheduleMode.ALL_TIME, p.pollingScheduleMode)
        assertEquals(14, p.pollIntervalSeconds)
        assertTrue(p.autoSignNormal)
        assertFalse(p.autoSignRadar)
        // 关键需求：雷达点名自动签到关闭时仍记忆 tryFallbackPresetsOnRadarFail 的开关状态（隐藏但不清零）
        assertTrue(p.tryFallbackPresetsOnRadarFail)
        assertEquals(ZjuCampusPresets.CAMPUS_ZIJINGANG, p.selectedCampus)
        assertEquals("zjg_west", p.defaultPresetId)
        assertEquals(1, p.savedCustomLocations.size)
        assertEquals("海纳苑教室", p.savedCustomLocations.first().name)
        assertTrue(p.presetOverrides.isEmpty())
        assertTrue(p.courseBindings.isEmpty())
        assertEquals("yq_j1", p.copy(defaultPresetId = "yq_j1").defaultPresetId)
    }

    @Test
    fun testCurrentTermFilterMatchesRealZjuFallWinterAndExcludesPriorYears() {
        val today = LocalDate.of(2026, 12, 20)
        val activeTerm = ZjuAcademicTermInfo.currentForDate(today)
        assertEquals("2026-2027", activeTerm.academicYearName)
        assertEquals(1, activeTerm.termNumber)

        val keptCases = listOf(
            Triple("(2026-2027-1)-DEMO1001G-0000001-1", "2026-2027", "2026-2027秋"),
            Triple("(2026-2027-1)-DEMO1002G-0000002-2", "2026-2027", "2026-2027冬"),
            Triple("(2026-2027-1)-DEMO1003M-0000003-1A", "2026-2027", "2026-2027秋冬")
        )
        keptCases.forEach { (code, year, sem) ->
            assertTrue(
                "Expected kept for $code / $sem",
                ZjuAcademicTermInfo.isCourseInCurrentTerm(code, year, true, sem, "", "", today, activeTerm)
            )
        }

        val droppedCases = listOf(
            Triple("(2025-2026-1)-MATH101-1", "2025-2026", "2025-2026秋冬"),
            Triple("(2025-2026-2)-CS101-1", "2025-2026", "2025-2026春夏"),
            Triple("LAB_SAFETY", "", "")
        )
        droppedCases.forEach { (code, year, sem) ->
            assertFalse(
                "Expected dropped for $code / $sem",
                ZjuAcademicTermInfo.isCourseInCurrentTerm(code, year, false, sem, "", "", today, activeTerm)
            )
        }
    }

    @Test
    fun testExamReminderConfigAndActiveDetection() {
        // Default OFF & legacy JSON defaults to false
        assertFalse(AppConfig().monitorExamReminder)
        val legacyParsed = Gson().fromJson("""{"studentId":"3000100001"}""", AppConfig::class.java)
        assertFalse(legacyParsed.monitorExamReminder)

        val enabled = AppConfig(
            pollingScheduleMode = PollingScheduleMode.CLASS_TIME_WINDOW,
            pollIntervalSeconds = 20,
            autoSignNormal = true,
            autoSignRadar = true,
            alarmOnNumberRollcall = true,
            alarmOnQrRollcall = true,
            tryFallbackPresetsOnRadarFail = true,
            monitorExamReminder = true
        )

        // Profile isolation preserves monitorExamReminder
        val profile = SecurePrefsStore.extractProfileSettings(enabled, emptyMap(), emptyList())
        assertTrue(profile.monitorExamReminder)
        val applied = SecurePrefsStore.applyProfileSettingsToConfig(AppConfig(monitorExamReminder = false), profile)
        assertTrue(applied.monitorExamReminder)

        // Closed / submitted exam must NOT trigger alert
        val now = Instant.parse("2026-12-20T08:00:00Z")
        assertFalse(
            ExamTask.isExamCurrentlyActive(
                published = true,
                isClosed = true,
                isInProgress = false,
                isStarted = true,
                startTimeIso = "2026-12-14T06:50:00Z",
                endTimeIso = "2026-12-14T07:01:00Z",
                now = now
            )
        )
        // Future exam not yet started must NOT trigger alert
        assertFalse(
            ExamTask.isExamCurrentlyActive(
                published = true,
                isClosed = false,
                isInProgress = false,
                isStarted = false,
                startTimeIso = "2026-12-21T06:50:00Z",
                endTimeIso = "2026-12-21T07:01:00Z",
                now = now
            )
        )
        // Active unsubmitted exam triggers alert
        val activeExam = ExamTask(
            examId = 20001L,
            courseId = 100200L,
            courseTitle = "示例课程B",
            title = "随堂测试",
            startTimeIso = "2026-12-20T07:50:00Z",
            endTimeIso = "2026-12-20T08:30:00Z",
            isPublished = true,
            isStarted = true,
            isInProgress = true,
            isClosed = false,
            submissionCount = 0
        )
        assertTrue(
            ExamTask.isExamCurrentlyActive(
                published = activeExam.isPublished,
                isClosed = activeExam.isClosed,
                isInProgress = activeExam.isInProgress,
                isStarted = activeExam.isStarted,
                startTimeIso = activeExam.startTimeIso,
                endTimeIso = activeExam.endTimeIso,
                now = now
            )
        )
        assertEquals(
            "https://courses.zju.edu.cn/course/100200/learning-activity/full-screen#/exam/20001",
            activeExam.examWebUrl("https://courses.zju.edu.cn")
        )
        assertEquals(RollcallType.EXAM, activeExam.toAlarmRollcallTask().type)
        assertEquals(20001L, activeExam.toAlarmRollcallTask().examId)
        assertEquals("12-20 15:50 ~ 16:30", activeExam.windowText)
        assertTrue(activeExam.copy(submissionCount = 1).isSubmitted)
    }

    @Test
    fun testAuthFailureCircuitBreakerSingleAndMultiAccount() {
        // 1. Definitive credential/CAPTCHA rejections trip on 2nd consecutive failure (not 1st!)
        val def1 = SecurePrefsStore.computeAuthFailureTransition(
            currentFailures = 0,
            currentDefinitiveFailures = 0,
            wasNeedsRelogin = false,
            reason = "浙大通行证学号或密码错误",
            isDefinitiveAuthRejection = true
        )
        assertEquals(1, def1.consecutiveFailures)
        assertEquals(1, def1.consecutiveDefinitiveFailures)
        assertFalse(def1.needsRelogin)
        assertFalse(def1.newlyTripped)

        val def2 = SecurePrefsStore.computeAuthFailureTransition(
            currentFailures = def1.consecutiveFailures,
            currentDefinitiveFailures = def1.consecutiveDefinitiveFailures,
            wasNeedsRelogin = def1.needsRelogin,
            reason = "浙大通行证学号或密码错误",
            isDefinitiveAuthRejection = true
        )
        assertEquals(2, def2.consecutiveFailures)
        assertEquals(2, def2.consecutiveDefinitiveFailures)
        assertTrue(def2.needsRelogin)
        assertTrue(def2.newlyTripped)

        // Subsequent failure stays tripped with newlyTripped = false (no repeat notification!)
        val def3 = SecurePrefsStore.computeAuthFailureTransition(
            currentFailures = def2.consecutiveFailures,
            currentDefinitiveFailures = def2.consecutiveDefinitiveFailures,
            wasNeedsRelogin = def2.needsRelogin,
            reason = "浙大通行证学号或密码错误",
            isDefinitiveAuthRejection = true
        )
        assertTrue(def3.needsRelogin)
        assertFalse(def3.newlyTripped)

        // 2. General non-network session failures trip on 5th consecutive failure
        var genState = SecurePrefsStore.AuthFailureTransition(0, 0, false, false, "")
        for (attempt in 1..4) {
            genState = SecurePrefsStore.computeAuthFailureTransition(
                currentFailures = genState.consecutiveFailures,
                currentDefinitiveFailures = genState.consecutiveDefinitiveFailures,
                wasNeedsRelogin = genState.needsRelogin,
                reason = "会话建立失败",
                isDefinitiveAuthRejection = false
            )
            assertEquals(attempt, genState.consecutiveFailures)
            assertEquals(0, genState.consecutiveDefinitiveFailures)
            assertFalse("Attempt $attempt must not trip yet", genState.needsRelogin)
            assertFalse(genState.newlyTripped)
        }
        val gen5 = SecurePrefsStore.computeAuthFailureTransition(
            currentFailures = genState.consecutiveFailures,
            currentDefinitiveFailures = genState.consecutiveDefinitiveFailures,
            wasNeedsRelogin = genState.needsRelogin,
            reason = "会话建立失败",
            isDefinitiveAuthRejection = false
        )
        assertEquals(5, gen5.consecutiveFailures)
        assertTrue(gen5.needsRelogin)
        assertTrue(gen5.newlyTripped)

        val gen6 = SecurePrefsStore.computeAuthFailureTransition(
            currentFailures = gen5.consecutiveFailures,
            currentDefinitiveFailures = gen5.consecutiveDefinitiveFailures,
            wasNeedsRelogin = gen5.needsRelogin,
            reason = "会话建立失败",
            isDefinitiveAuthRejection = false
        )
        assertTrue(gen6.needsRelogin)
        assertFalse(gen6.newlyTripped)

        // 3. Mixed sequence: 1 definitive + 4 general reaches total threshold 5 and trips
        var mixed = SecurePrefsStore.computeAuthFailureTransition(0, 0, false, "验证码", true)
        assertFalse(mixed.needsRelogin)
        repeat(3) {
            mixed = SecurePrefsStore.computeAuthFailureTransition(
                mixed.consecutiveFailures,
                mixed.consecutiveDefinitiveFailures,
                mixed.needsRelogin,
                "会话失败",
                false
            )
            assertFalse(mixed.needsRelogin)
        }
        mixed = SecurePrefsStore.computeAuthFailureTransition(
            mixed.consecutiveFailures,
            mixed.consecutiveDefinitiveFailures,
            mixed.needsRelogin,
            "会话失败",
            false
        )
        assertEquals(5, mixed.consecutiveFailures)
        assertEquals(1, mixed.consecutiveDefinitiveFailures)
        assertTrue(mixed.needsRelogin)
        assertTrue(mixed.newlyTripped)

        // 4. Legacy vault JSON without consecutiveDefinitiveAuthFailures deserializes safely
        val gson = Gson()
        val raw = """[{"accountId":"3000100001","studentId":"3000100001","needsRelogin":true,"reloginReason":"密码错误","consecutiveAuthFailures":2}]"""
        val parsed = SecurePrefsStore.parseVaultRecordsJson(gson, raw)
        assertEquals(1, parsed.size)
        assertTrue(parsed[0].needsRelogin)
        assertEquals("密码错误", parsed[0].reloginReason)
        assertEquals(2, parsed[0].consecutiveAuthFailures)
        assertEquals(0, parsed[0].consecutiveDefinitiveAuthFailures)
        assertTrue(parsed[0].toSummary().needsRelogin)
    }

    @Test
    fun testSessionProbeClassificationAndEncryptedWriteGuard() {
        // 429 & 5xx must be treated as transient NETWORK_ERROR, never EXPIRED (protects circuit breaker!)
        assertEquals(
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.SessionProbeResult.NETWORK_ERROR,
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.classifySessionProbeHttp(
                429, "courses.zju.edu.cn", "application/json", """{"message":"too many requests"}"""
            )
        )
        assertEquals(
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.SessionProbeResult.NETWORK_ERROR,
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.classifySessionProbeHttp(
                502, "courses.zju.edu.cn", "text/html", "<html>502 Bad Gateway</html>"
            )
        )
        assertEquals(
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.SessionProbeResult.NETWORK_ERROR,
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.classifySessionProbeHttp(
                503, "courses.zju.edu.cn", "text/html", "<html>Service Unavailable</html>"
            )
        )
        // SSO host redirect or 401/HTML means truly EXPIRED
        assertEquals(
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.SessionProbeResult.EXPIRED,
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.classifySessionProbeHttp(
                200, "zjuam.zju.edu.cn", "text/html", "<html>login</html>"
            )
        )
        assertEquals(
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.SessionProbeResult.EXPIRED,
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.classifySessionProbeHttp(
                401, "courses.zju.edu.cn", "application/json", """{"error":"unauthorized"}"""
            )
        )
        // 200 JSON on courses.zju.edu.cn means ALIVE
        assertEquals(
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.SessionProbeResult.ALIVE,
            io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.classifySessionProbeHttp(
                200, "courses.zju.edu.cn", "application/json; charset=utf-8", """{"todo_list":[]}"""
            )
        )

        // Ciphertext preservation guard prevents wiping KeyStore-encrypted vault with "" on transient failure
        assertFalse(SecurePrefsStore.shouldWriteEncryptedValue("non-empty-vault", null))
        assertFalse(SecurePrefsStore.shouldWriteEncryptedValue("non-empty-vault", ""))
        assertFalse(SecurePrefsStore.shouldWriteEncryptedValue("non-empty-vault", "malformed_no_colon"))
        assertFalse(SecurePrefsStore.shouldWriteEncryptedValue("", "iv:cipher"))
        assertTrue(SecurePrefsStore.shouldWriteEncryptedValue("non-empty-vault", "abc123IV:xyz987Cipher"))
    }

    @Test
    fun testRollcallAttendanceProgressParsingAndWaitGateEvaluation() {
        val rawRoster = """
            {
              "student_rollcalls": [
                {"user_no": "3000100001", "rollcall_status": "on_call_fine", "status": "on_call"},
                {"user_no": "3000100002", "rollcall_status": "on_call_fine", "status": "on_call"},
                {"user_no": "3000100003", "rollcall_status": "absent", "status": "on_call"},
                {"user_no": "3000100004", "rollcall_status": "absent", "status": "absent"},
                {"user_no": "3000100005", "rollcall_status": "absent", "status": "absent"},
                {"user_no": "3000100006", "rollcall_status": "absent", "status": "absent"},
                {"user_no": "3000100007", "rollcall_status": "absent", "status": "absent"},
                {"user_no": "3000100008", "rollcall_status": "absent", "status": "absent"},
                {"user_no": "3000100009", "rollcall_status": "absent", "status": "absent"},
                {"user_no": "3000100010", "rollcall_status": "absent", "status": "absent"}
              ]
            }
        """.trimIndent()
        val progress = io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.parseRollcallAttendanceProgressJson(rawRoster)
        assertNotNull(progress)
        // Crucial: student #3 has status="on_call" but rollcall_status="absent", must NOT be counted as signed!
        assertEquals(2, progress!!.signedCount)
        assertEquals(10, progress.totalCount)

        // 15% of 10 = ceil(1.5) = 2 -> 2 signed >= 2 -> should proceed!
        val eval15 = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress.evaluateWaitGate(
            progress = progress,
            mode = io.github.genzju.tronalarm.data.model.AutoSignWaitMode.PERCENTAGE,
            waitPercent = 15,
            waitCount = 10
        )
        assertEquals(2, eval15.requiredSignedCount)
        assertTrue(eval15.shouldProceed)

        // 30% of 10 = 3 -> 2 signed < 3 -> must wait!
        val eval30 = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress.evaluateWaitGate(
            progress = progress,
            mode = io.github.genzju.tronalarm.data.model.AutoSignWaitMode.PERCENTAGE,
            waitPercent = 30,
            waitCount = 10
        )
        assertEquals(3, eval30.requiredSignedCount)
        assertFalse(eval30.shouldProceed)
        assertTrue(eval30.progressBanner.contains("2/10"))

        // COUNT mode caps required wait count at total / 2 (integer division):
        // class of 6 with COUNT=15 -> clamped to 6 / 2 = 3
        val smallClassEval = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress.evaluateWaitGate(
            progress = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress(signedCount = 3, totalCount = 6),
            mode = io.github.genzju.tronalarm.data.model.AutoSignWaitMode.COUNT,
            waitPercent = 15,
            waitCount = 15
        )
        assertEquals(3, smallClassEval.requiredSignedCount)
        assertTrue(smallClassEval.shouldProceed)

        // Minimum wait count = 1 works properly
        val minCountEval = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress.evaluateWaitGate(
            progress = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress(signedCount = 1, totalCount = 40),
            mode = io.github.genzju.tronalarm.data.model.AutoSignWaitMode.COUNT,
            waitPercent = 15,
            waitCount = 1
        )
        assertEquals(1, minCountEval.requiredSignedCount)
        assertTrue(minCountEval.shouldProceed)

        // Odd class size 3 -> 3 / 2 = 1
        val oddClassEval = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress.evaluateWaitGate(
            progress = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress(signedCount = 0, totalCount = 3),
            mode = io.github.genzju.tronalarm.data.model.AutoSignWaitMode.COUNT,
            waitPercent = 15,
            waitCount = 5
        )
        assertEquals(1, oddClassEval.requiredSignedCount)
        assertFalse(oddClassEval.shouldProceed)

        // Solo class (total=1) proceeds immediately without deadlocking
        val soloEval = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress.evaluateWaitGate(
            progress = io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress(signedCount = 0, totalCount = 1),
            mode = io.github.genzju.tronalarm.data.model.AutoSignWaitMode.PERCENTAGE,
            waitPercent = 50,
            waitCount = 10
        )
        assertEquals(0, soloEval.requiredSignedCount)
        assertTrue(soloEval.shouldProceed)

        // Legacy JSON containing old autoSignLeakedNumber deserializes cleanly with wait gate default OFF
        val legacy = Gson().fromJson("""{"studentId":"3000100001","autoSignLeakedNumber":true}""", AppConfig::class.java)
        assertFalse(legacy.waitBeforeAutoSignEnabled)
        assertEquals(AppConfig.DEFAULT_WAIT_PERCENT, legacy.autoSignWaitPercent)
        assertEquals(AppConfig.DEFAULT_WAIT_COUNT, legacy.autoSignWaitCount)
    }

    @Test
    fun testZhiyunClassroomCourseMatchingAndUrlBuilder() {
        val now = 1_766_200_000L
        val candidates = listOf(
            io.github.genzju.tronalarm.data.model.ZhiyunCourseCandidate(
                courseId = "1001",
                subId = "5001",
                title = "数学分析Ⅲ",
                teacher = "张老师",
                startAtSec = now - 36000,
                endAtSec = now - 30000
            ),
            io.github.genzju.tronalarm.data.model.ZhiyunCourseCandidate(
                courseId = "1002",
                subId = "5002",
                title = "数学分析III",
                teacher = "李老师",
                startAtSec = now - 600,
                endAtSec = now + 4800,
                isLiveNow = true
            ),
            io.github.genzju.tronalarm.data.model.ZhiyunCourseCandidate(
                courseId = "2001",
                subId = "",
                title = "数据结构和算法（甲）",
                teacher = "王老师"
            )
        )

        // Roman numeral normalization + teacher & live-time disambiguation picks course 1002 / sub 5002
        val matchedMath = io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper.pickBestCandidate(
            targetCourseTitle = "数学分析Ⅲ",
            targetTeacher = "李老师",
            candidates = candidates,
            nowEpochSec = now
        )
        assertNotNull(matchedMath)
        assertEquals("1002", matchedMath!!.courseId)
        assertEquals("5002", matchedMath.subId)
        assertEquals(
            "https://classroom.zju.edu.cn/livingroom?course_id=1002&sub_id=5002&tenant_code=112",
            io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper.buildLivingRoomUrl(matchedMath.courseId, matchedMath.subId)
        )

        // Without subId falls back cleanly to coursedetail URL
        val matchedDs = io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper.pickBestCandidate(
            targetCourseTitle = "数据结构和算法",
            targetTeacher = "王老师",
            candidates = candidates,
            nowEpochSec = now
        )
        assertNotNull(matchedDs)
        assertEquals(
            "https://classroom.zju.edu.cn/coursedetail?course_id=2001&tenant_code=112",
            io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper.buildLivingRoomUrl(matchedDs!!.courseId, matchedDs.subId)
        )

        // Unrelated course returns null (caller falls back to classroom.zju.edu.cn home)
        assertNull(
            io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper.pickBestCandidate(
                targetCourseTitle = "游泳（初级）",
                targetTeacher = "赵老师",
                candidates = candidates,
                nowEpochSec = now
            )
        )
    }

    @Test
    fun testRollcallRawTypeRedundantFallbackAndSelfRegistrationDetection() {
        val base = RollcallTask(
            rollcallId = 200L,
            courseId = 30L,
            courseTitle = "操作系统",
            title = "课堂点名",
            teacherName = "陈老师",
            status = "absent",
            rollcallStatus = "in_progress",
            isRadar = false,
            isNumber = false,
            isExpired = false,
            source = "",
            rollcallTime = "2026-12-20T08:00:00Z",
            rawType = ""
        )

        // 1. Empty source + rawType="qr_rollcall" -> QR
        assertEquals(RollcallType.QR, base.copy(source = "", rawType = "qr_rollcall").type)

        // 2. Real self-registration payload: source="manual", type="self_registration"
        val selfReg = base.copy(source = "manual", rawType = "self_registration")
        assertEquals(RollcallType.NORMAL, selfReg.type)
        assertTrue(selfReg.isSelfRegistration)

        // 3. "another" type must NOT collide across manual/radar/number
        val manualAnother = base.copy(source = "manual", rawType = "another")
        assertEquals(RollcallType.NORMAL, manualAnother.type)
        assertFalse(manualAnother.isSelfRegistration)

        val radarAnother = base.copy(source = "manual", rawType = "another", isRadar = true)
        assertEquals(RollcallType.RADAR, radarAnother.type)

        val numberAnother = base.copy(source = "manual", rawType = "another", isNumber = true)
        assertEquals(RollcallType.NUMBER, numberAnother.type)

        // 4. rawType fallback when boolean flags omitted
        assertEquals(RollcallType.RADAR, base.copy(source = "", rawType = "radar_rollcall").type)
        assertEquals(RollcallType.NUMBER, base.copy(source = "", rawType = "number_rollcall").type)
    }

    @Test
    fun testRosterSelfAlreadySignedDetectionAndCoordinateSanitization() {
        val rawRoster = """
            {
              "student_rollcalls": [
                {"user_no": "3000100001", "rollcall_status": "on_call_fine", "status": "on_call"},
                {"student": {"student_no": "3000100002"}, "rollcall_status": "on_call_fine", "status": "on_call"},
                {"user_no": "3000100003", "rollcall_status": "absent", "status": "on_call"}
              ]
            }
        """.trimIndent()

        val p1 = io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.parseRollcallAttendanceProgressJson(
            rawRoster,
            selfStudentId = "3000100001"
        )
        assertNotNull(p1)
        assertTrue(p1!!.selfAlreadySigned)

        val p2 = io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.parseRollcallAttendanceProgressJson(
            rawRoster,
            selfStudentId = "3000100002"
        )
        assertNotNull(p2)
        assertTrue(p2!!.selfAlreadySigned)

        // Student #3 has status="on_call" but rollcall_status="absent" -> NOT signed!
        val p3 = io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.parseRollcallAttendanceProgressJson(
            rawRoster,
            selfStudentId = "3000100003"
        )
        assertNotNull(p3)
        assertFalse(p3!!.selfAlreadySigned)

        // Coordinate sanitization guards against NaN / Infinity / out-of-range coordinates (default = Dong-2 center)
        assertEquals(30.301426, SecurePrefsStore.sanitizeLatitude(Double.NaN), 1e-7)
        assertEquals(30.301426, SecurePrefsStore.sanitizeLatitude(Double.POSITIVE_INFINITY), 1e-7)
        assertEquals(30.301426, SecurePrefsStore.sanitizeLatitude(95.0), 1e-7)
        assertEquals(30.263907, SecurePrefsStore.sanitizeLatitude(30.263907), 1e-7)

        assertEquals(120.089781, SecurePrefsStore.sanitizeLongitude(Double.NaN), 1e-7)
        assertEquals(120.089781, SecurePrefsStore.sanitizeLongitude(-190.0), 1e-7)
        assertEquals(120.120344, SecurePrefsStore.sanitizeLongitude(120.120344), 1e-7)

        // Profile parser filters out out-of-range coordinate overrides & bindings while keeping valid ones
        val dirtyProfileJson = """
            {
              "3000100001": {
                "customLatitude": 999.0,
                "customLongitude": -999.0,
                "presetOverrides": {
                  "zjg_east": {"presetId": "zjg_east", "latitude": 30.303, "longitude": 120.090},
                  "yq_j7": {"presetId": "yq_j7", "latitude": 999.0, "longitude": 120.120}
                },
                "courseBindings": [
                  {"courseId": 1, "courseName": "正常课", "latitude": 30.302, "longitude": 120.089, "label": "东教", "autoLearned": false},
                  {"courseId": 2, "courseName": "越界课", "latitude": -120.0, "longitude": 120.089, "label": "坏点", "autoLearned": true}
                ]
              }
            }
        """.trimIndent()
        val parsedProfiles = SecurePrefsStore.parseAccountProfileSettingsJson(Gson(), dirtyProfileJson)
        val prof = parsedProfiles["3000100001"]!!
        assertEquals(30.301426, prof.customLatitude, 1e-7)
        assertEquals(120.089781, prof.customLongitude, 1e-7)
        assertEquals(1, prof.presetOverrides.size)
        assertTrue(prof.presetOverrides.containsKey("zjg_east"))
        assertEquals(1, prof.courseBindings.size)
        assertEquals(1L, prof.courseBindings.first().courseId)
    }

    @Test
    fun testAlarmAutoDismissAndRadarCampusScanWith8FailureCap() {
        val ongoingSignedTask = RollcallTask(
            rollcallId = 500L,
            courseId = 99L,
            courseTitle = "数据结构和算法",
            title = "课堂签到",
            teacherName = "王老师",
            status = "on_call_fine",
            statusName = "on_call_fine",
            rollcallStatus = "in_progress",
            isRadar = false,
            isNumber = true,
            isExpired = false,
            source = "number",
            rollcallTime = "2026-12-21T02:00:00Z"
        )
        assertTrue(io.github.genzju.tronalarm.service.RollcallOrchestrator.shouldDismissActiveAlarmOnPoll(ongoingSignedTask))
        assertFalse(io.github.genzju.tronalarm.service.RollcallOrchestrator.shouldDismissActiveAlarmOnPoll(ongoingSignedTask.copy(status = "absent", statusName = "absent")))
        assertTrue(io.github.genzju.tronalarm.service.RollcallOrchestrator.shouldDismissActiveAlarmOnPoll(ongoingSignedTask.copy(status = "absent", statusName = "absent", rollcallStatus = "finished")))
        assertTrue(io.github.genzju.tronalarm.service.RollcallOrchestrator.shouldDismissActiveAlarmOnPoll(null))

        // 1. 紫金港校区扫描：包含其余 4 个预设教学楼 + 同校区自定义坐标，排除玉泉预设与异校区自定义坐标，并自动剔除 45m 内重复点
        val east = ZjuCampusPresets.findDefaultById("zjg_east")
        val customPool = listOf(
            SavedCustomLocation("c_haina", "海纳苑2幢", 30.299180, 120.074920, campus = "紫金港"),
            SavedCustomLocation("c_dup_east", "东2附近重复点", 30.301430, 120.089790, campus = "紫金港"),
            SavedCustomLocation("c_yq_other", "玉泉图书馆", 30.265500, 120.123500, campus = "玉泉"),
            SavedCustomLocation("c_hn_1", "海宁A楼", 30.525000, 120.720000, campus = "海宁"),
            SavedCustomLocation("c_hn_2", "海宁B楼", 30.528000, 120.724000, campus = "海宁")
        )
        val zjgCandidates = io.github.genzju.tronalarm.service.RollcallOrchestrator.buildCampusScanCandidates(
            selectedCampus = ZjuCampusPresets.CAMPUS_ZIJINGANG,
            allPresets = ZjuCampusPresets.ALL,
            customLocations = customPool,
            primaryLat = east.latitude,
            primaryLng = east.longitude
        )
        assertEquals(5, zjgCandidates.size) // 西教/北教/蒙民伟楼/机房 + 海纳苑2幢 (东2与东2附近重复点被45m去重，玉泉/海宁被校区过滤)
        assertTrue(zjgCandidates.any { it.label.contains("海纳苑2幢") })
        assertFalse(zjgCandidates.any { it.label.contains("玉泉") || it.label.contains("海宁") || it.label.contains("东2附近重复点") })

        // 2. 连续失败 8 次上限验证：主坐标 1 次 + 最多 7 个额外扫描候选点 = 共 8 次
        val manyCustom = (1..12).map { i ->
            SavedCustomLocation("many_$i", "点位$i", 30.30 + i * 0.005, 120.08 + i * 0.005, campus = "紫金港")
        }
        val cappedCandidates = io.github.genzju.tronalarm.service.RollcallOrchestrator.buildCampusScanCandidates(
            selectedCampus = ZjuCampusPresets.CAMPUS_ZIJINGANG,
            allPresets = ZjuCampusPresets.ALL,
            customLocations = manyCustom,
            primaryLat = east.latitude,
            primaryLng = east.longitude
        )
        assertEquals(AppConfig.MAX_RADAR_SCAN_CONSECUTIVE_FAILURES - 1, cappedCandidates.size)
        assertEquals(8, AppConfig.MAX_RADAR_SCAN_CONSECUTIVE_FAILURES)

        // 3. 自定义校区（海宁）仅扫描绑定到海宁的其余自定义坐标
        val hainingCandidates = io.github.genzju.tronalarm.service.RollcallOrchestrator.buildCampusScanCandidates(
            selectedCampus = "海宁",
            allPresets = ZjuCampusPresets.ALL,
            customLocations = customPool,
            primaryLat = 30.525000,
            primaryLng = 120.720000
        )
        assertEquals(1, hainingCandidates.size)
        assertEquals("海宁·海宁B楼", hainingCandidates.first().label)
    }

    @Test
    fun testRadarLocationSettingsExportImportAndDrillDelayLinearSlider() {
        val gson = Gson()
        val sampleBundle = RadarLocationExportBundle(
            version = 1,
            selectedCampus = "海宁",
            customCampusName = "海宁",
            defaultPresetId = "zjg_lab",
            useCustomDefaultLocation = true,
            selectedCustomLocationId = "loc_hn_1",
            presetOverrides = mapOf("zjg_east" to PresetCoordinateOverride("zjg_east", 30.301500, 120.089800)),
            savedCustomLocations = listOf(
                SavedCustomLocation("loc_hn_1", "海纳苑 2 幢", 30.299180, 120.074920, campus = "海宁"),
                SavedCustomLocation("loc_zjg_1", "基础图书馆", 30.303500, 120.086200, campus = "紫金港")
            ),
            courseBindings = listOf(
                CourseLocationBinding(100200L, "示例课程B", 30.301426, 120.089781, "紫金港 · 东教")
            )
        )
        val exportedJson = gson.toJson(sampleBundle)
        val imported = SecurePrefsStore.parseRadarLocationExportBundle(gson, exportedJson)
        assertNotNull(imported)
        assertEquals("海宁", imported!!.customCampusName)
        assertEquals("海宁", imported.selectedCampus)
        assertEquals("zjg_lab", imported.defaultPresetId)
        assertTrue(imported.useCustomDefaultLocation)
        assertEquals("loc_hn_1", imported.selectedCustomLocationId)
        assertEquals(2, imported.savedCustomLocations.size)
        assertEquals(1, imported.presetOverrides.size)
        assertEquals(1, imported.courseBindings.size)

        // 坏 JSON / 空 JSON / 未知结构应返回 null
        assertNull(SecurePrefsStore.parseRadarLocationExportBundle(gson, ""))
        assertNull(SecurePrefsStore.parseRadarLocationExportBundle(gson, "{invalid"))
        assertNull(SecurePrefsStore.parseRadarLocationExportBundle(gson, """{"hello":"world"}"""))

        // 线性 7 档一键演练测试滑动条：0s..30s（步长 5s），默认 15s
        assertEquals(listOf(0, 5, 10, 15, 20, 25, 30), AppConfig.DRILL_DELAY_TICKS)
        assertEquals(15, AppConfig.DEFAULT_DRILL_DELAY_SECONDS)
        assertEquals(3, AppConfig.drillDelayToTickIndex(15))
        assertEquals(0, AppConfig.drillDelayToTickIndex(-5))
        assertEquals(6, AppConfig.drillDelayToTickIndex(99))
        assertEquals(15, AppConfig.tickIndexToDrillDelay(3))
    }

    @Test
    fun testNetworkConnectivityReportSummarization() {
        val okCourses = io.github.genzju.tronalarm.data.model.NetworkProbeItem(
            id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_COURSES,
            name = "学在浙大核心接口",
            host = "courses.zju.edu.cn",
            status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
            latencyMs = 45L,
            detail = "连通正常"
        )
        val okZjuam = io.github.genzju.tronalarm.data.model.NetworkProbeItem(
            id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_ZJUAM,
            name = "浙大统一身份认证",
            host = "zjuam.zju.edu.cn",
            status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
            latencyMs = 52L,
            detail = "正常"
        )
        val okZhiyun = io.github.genzju.tronalarm.data.model.NetworkProbeItem(
            id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_ZHIYUN,
            name = "智云课堂网页服务",
            host = "classroom.zju.edu.cn",
            status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
            latencyMs = 60L,
            detail = "正常"
        )
        val okZdbk = io.github.genzju.tronalarm.data.model.NetworkProbeItem(
            id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_ZDBK,
            name = "本科教务网课表",
            host = "zdbk.zju.edu.cn",
            status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
            latencyMs = 70L,
            detail = "正常"
        )

        val allOk = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.summarize(
            networkTransportLabel = "Wi-Fi",
            checkedAtText = "17:40:00",
            items = listOf(okCourses, okZjuam, okZhiyun, okZdbk)
        )
        assertTrue(allOk.coreAvailable)
        assertTrue(allOk.overallSummary.contains("全部核心与扩展功能均连通可用"))

        val offCampusZdbkWarn = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.summarize(
            networkTransportLabel = "蜂窝移动",
            checkedAtText = "17:40:05",
            items = listOf(
                okCourses,
                okZjuam,
                okZhiyun,
                okZdbk.copy(status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.WARN)
            )
        )
        assertTrue(offCampusZdbkWarn.coreAvailable)
        assertTrue(offCampusZdbkWarn.overallSummary.contains("核心签到服务连通正常"))

        val zjuamDown = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.summarize(
            networkTransportLabel = "Wi-Fi",
            checkedAtText = "17:40:10",
            items = listOf(
                okCourses,
                okZjuam.copy(status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.FAIL),
                okZhiyun,
                okZdbk
            )
        )
        assertTrue(zjuamDown.coreAvailable)
        assertTrue(zjuamDown.overallSummary.contains("统一身份认证不可达"))

        val coursesDown = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.summarize(
            networkTransportLabel = "未连接网络",
            checkedAtText = "17:40:15",
            items = listOf(
                okCourses.copy(status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.FAIL),
                okZjuam,
                okZhiyun,
                okZdbk
            )
        )
        assertFalse(coursesDown.coreAvailable)
        assertTrue(coursesDown.overallSummary.contains("核心接口不可达"))
    }

    @Test
    fun testAccountDotStatusYellowWarningRedCriticalAndDaily0625Scheduler() {
        val cleanAcc = SavedAccountSummary(accountId = "a1", studentId = "3000100001")
        assertEquals(
            io.github.genzju.tronalarm.data.model.AccountDotStatus.ACTIVE_OK,
            cleanAcc.resolveDotStatus(isActive = true)
        )
        assertEquals(
            io.github.genzju.tronalarm.data.model.AccountDotStatus.INACTIVE_OK,
            cleanAcc.resolveDotStatus(isActive = false)
        )

        // Single failure turns YELLOW (WARNING) before hitting circuit breaker
        val oneGeneralFail = cleanAcc.copy(consecutiveAuthFailures = 1, needsRelogin = false)
        assertTrue(oneGeneralFail.hasAuthWarning)
        assertEquals(
            io.github.genzju.tronalarm.data.model.AccountDotStatus.WARNING,
            oneGeneralFail.resolveDotStatus(isActive = true)
        )
        assertEquals(
            io.github.genzju.tronalarm.data.model.AccountDotStatus.WARNING,
            oneGeneralFail.resolveDotStatus(isActive = false)
        )

        val oneDefFail = cleanAcc.copy(consecutiveDefinitiveAuthFailures = 1, needsRelogin = false)
        assertTrue(oneDefFail.hasAuthWarning)
        assertEquals(
            io.github.genzju.tronalarm.data.model.AccountDotStatus.WARNING,
            oneDefFail.resolveDotStatus(isActive = false)
        )

        // Tripped circuit breaker (2 definitive or 5 general failures) turns RED (CRITICAL)
        val tripped = cleanAcc.copy(consecutiveAuthFailures = 2, consecutiveDefinitiveAuthFailures = 2, needsRelogin = true)
        assertFalse(tripped.hasAuthWarning)
        assertEquals(
            io.github.genzju.tronalarm.data.model.AccountDotStatus.CRITICAL,
            tripped.resolveDotStatus(isActive = true)
        )
        assertEquals(
            io.github.genzju.tronalarm.data.model.AccountDotStatus.CRITICAL,
            tripped.resolveDotStatus(isActive = false)
        )

        // Daily 06:25 scheduling & once-per-day cap
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val before0625 = java.time.ZonedDateTime.of(2026, 12, 22, 6, 24, 59, 0, zone)
        val expectedSameDay = java.time.ZonedDateTime.of(2026, 12, 22, 6, 25, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(
            expectedSameDay,
            io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler.computeNextDailyCheckTriggerMillis(before0625)
        )

        val exact0625 = java.time.ZonedDateTime.of(2026, 12, 22, 6, 25, 0, 0, zone)
        val expectedNextDay = java.time.ZonedDateTime.of(2026, 12, 23, 6, 25, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(
            expectedNextDay,
            io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler.computeNextDailyCheckTriggerMillis(exact0625)
        )

        // Service 06:25 gate waits until 06:25
        assertFalse(
            io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler.shouldRunDailyAutoCheck(
                lastCheckedDate = "2026-12-21",
                todayDate = "2026-12-22",
                nowTime = java.time.LocalTime.of(6, 24),
                requireAfterScheduledTime = true
            )
        )
        assertTrue(
            io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler.shouldRunDailyAutoCheck(
                lastCheckedDate = "2026-12-21",
                todayDate = "2026-12-22",
                nowTime = java.time.LocalTime.of(6, 25),
                requireAfterScheduledTime = true
            )
        )
        // App-open catch-up runs if today not checked yet, and NEVER runs twice on the same date
        assertTrue(
            io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler.shouldRunDailyAutoCheck(
                lastCheckedDate = "2026-12-21",
                todayDate = "2026-12-22",
                nowTime = java.time.LocalTime.of(9, 10),
                requireAfterScheduledTime = false
            )
        )
        assertFalse(
            io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler.shouldRunDailyAutoCheck(
                lastCheckedDate = "2026-12-22",
                todayDate = "2026-12-22",
                nowTime = java.time.LocalTime.of(9, 10),
                requireAfterScheduledTime = false
            )
        )
    }

    @Test
    fun testDiagnosticLogSanitizerMasksStudentIdsAndNames() {
        // 1. Adaptive ZJU student ID recognition & log masking with degree/grade/origin extraction
        assertTrue(DiagnosticLogExporter.isRecognizedZjuStudentId("3000100001"))
        assertTrue(DiagnosticLogExporter.isRecognizedZjuStudentId("3000300001"))
        assertTrue(DiagnosticLogExporter.isRecognizedZjuStudentId("20000001"))
        assertTrue(DiagnosticLogExporter.isRecognizedZjuStudentId("10000001"))
        assertFalse(DiagnosticLogExporter.isRecognizedZjuStudentId("3000200001"))
        assertFalse(DiagnosticLogExporter.isRecognizedZjuStudentId("300010001"))
        assertFalse(DiagnosticLogExporter.isRecognizedZjuStudentId("2000001"))
        assertFalse(DiagnosticLogExporter.isRecognizedZjuStudentId("9000100001"))

        assertEquals("300010****（本科生 | 00级 | 国内）", DiagnosticLogExporter.maskStudentId("3000100001"))
        assertEquals("300030****（本科生 | 00级 | 国际）", DiagnosticLogExporter.maskStudentId("3000300001"))
        assertEquals("200*****（硕士研究生 | 00级）", DiagnosticLogExporter.maskStudentId("20000001"))
        assertEquals("100*****（博士研究生 | 00级）", DiagnosticLogExporter.maskStudentId("10000001"))
        assertEquals("3*********（未知类型）", DiagnosticLogExporter.maskStudentId("3000200001"))
        assertEquals("9*****（未知类型）", DiagnosticLogExporter.maskStudentId("900001"))
        assertEquals("(未配置)", DiagnosticLogExporter.maskStudentId(""))

        val raw = "协同账号 3000109999（张三）与 20000001（李四） 《示例课程A》 courseId=100100 rollcallId=123456 date=20261225"
        val sanitized = DiagnosticLogExporter.sanitizeFreeTextForLog(raw)
        assertFalse(sanitized.contains("3000109999"))
        assertFalse(sanitized.contains("20000001"))
        assertFalse(sanitized.contains("9999"))
        assertFalse(sanitized.contains("张三"))
        assertFalse(sanitized.contains("李四"))
        assertTrue(sanitized.contains("300010****（本科生 | 00级 | 国内）"))
        assertTrue(sanitized.contains("200*****（硕士研究生 | 00级）"))
        assertTrue(sanitized.contains("rollcallId=123456"))
        assertTrue(sanitized.contains("date=20261225"))

        // 2. CourseAnonymizer hides real Chinese course names using real #courseId + normalized matching (no guillemets)
        val anonymizer = DiagnosticLogExporter.CourseAnonymizer()
        assertEquals("#100100", anonymizer.register(100100L, "示例课程A"))
        assertEquals("#100200", anonymizer.register(100200L, "示例课程B"))
        assertEquals("#100300", anonymizer.register(100300L, "示例课程III"))
        assertEquals("#100300", anonymizer.tagFor(courseName = "示例课程Ⅲ"))
        assertEquals("#100100", anonymizer.tagFor(courseName = "示例课程A"))
        assertEquals("#100200 · [考试/测试]", anonymizer.anonymizeCompositeTitle("示例课程B · 随堂测试"))
        assertEquals("#Unknown1", anonymizer.tagFor(courseName = "未匹配课表课A"))
        assertEquals("#Unknown1", anonymizer.tagFor(courseName = "未匹配课表课A"))
        assertEquals("#Unknown2", anonymizer.tagFor(courseName = "未匹配课表课B"))

        val fullAnon = anonymizer.sanitizeText(raw)
        assertFalse(fullAnon.contains("示例课程A"))
        assertFalse(fullAnon.contains("《"))
        assertFalse(fullAnon.contains("》"))
        assertTrue(fullAnon.contains("#100100"))
        assertTrue(fullAnon.contains("courseId=100100"))
        assertTrue(fullAnon.contains("300010****（本科生 | 00级 | 国内）"))

        val inlineBound = anonymizer.sanitizeText("检测到雷达点名 《示例课程D》 courseId=100400")
        assertFalse(inlineBound.contains("示例课程D"))
        assertFalse(inlineBound.contains("《"))
        assertFalse(inlineBound.contains("》"))
        assertTrue(inlineBound.contains("#100400"))
        assertTrue(inlineBound.contains("courseId=100400"))

        val unknownInText = anonymizer.sanitizeText("下次自动开启时段 明日 09:55（《未匹配课表课A》）")
        assertFalse(unknownInText.contains("《"))
        assertTrue(unknownInText.contains("（#Unknown1）"))

        val autoSilenceAnon = anonymizer.sanitizeText(
            "连续响铃超过 5 分钟无人操作，已自动停止响铃并恢复音量（《示例课程A》、《示例课程B》）"
        )
        assertFalse(autoSilenceAnon.contains("示例课程A"))
        assertFalse(autoSilenceAnon.contains("示例课程B"))
        assertTrue(autoSilenceAnon.contains("#100100"))
        assertTrue(autoSilenceAnon.contains("#100200"))

        // 3. Global AppThemeMode defaults to SYSTEM; unset custom location falls back safely to preset
        assertEquals(AppThemeMode.SYSTEM, AppConfig().themeMode)
        assertEquals("浅色", AppThemeMode.LIGHT.displayName)
        assertEquals("深色", AppThemeMode.DARK.displayName)
        assertEquals("跟随系统", AppThemeMode.SYSTEM.displayName)
        val unsetCustomCfg = AppConfig(
            defaultPresetId = "zjg_west",
            useCustomDefaultLocation = true,
            customLocationConfigured = false,
            customLatitude = 30.0,
            customLongitude = 120.0
        )
        assertEquals(30.301730 to 120.085042, unsetCustomCfg.resolveDefaultCoordinates())

        // 4. Ongoing class slots helper for all-class Zhiyun jump
        val sampleSlot = CourseScheduleSlot(
            courseName = "示例课程B",
            dayOfWeek = 1,
            startPeriod = 3,
            endPeriod = 5,
            startMinuteOfDay = 10 * 60,
            endMinuteOfDay = 12 * 60 + 25,
            semesterHalf = "秋冬",
            teacher = "周老师"
        )
        val ongoingAt1030 = ZjuBellSchedule.findOngoingClassSlots(
            slots = listOf(sampleSlot),
            now = LocalDateTime.of(2026, 12, 21, 10, 30) // Monday
        )
        assertEquals(1, ongoingAt1030.size)
        assertEquals("示例课程B", ongoingAt1030.first().courseName)
        val noneAt1500 = ZjuBellSchedule.findOngoingClassSlots(
            slots = listOf(sampleSlot),
            now = LocalDateTime.of(2026, 12, 21, 15, 0)
        )
        assertTrue(noneAt1500.isEmpty())
    }

    @Test
    fun testGeoCoordinateMathConversionAndAmapPrivacyDefaults() {
        // 1. Hangzhou Zijingang WGS-84 -> GCJ-02 offset & direction
        val zjgWgsLat = 30.303794
        val zjgWgsLng = 120.085051
        val (gcjLat, gcjLng) = GeoCoordinateMath.wgs84ToGcj02(zjgWgsLat, zjgWgsLng)
        val offsetMeters = CoreProtocols.haversineDistanceMeters(gcjLat, gcjLng, zjgWgsLat, zjgWgsLng)
        assertTrue("Expected Hangzhou GCJ-02 offset 400..650m, got $offsetMeters", offsetMeters in 400.0..650.0)
        assertTrue("Expected GCJ-02 longitude east of WGS-84 in Hangzhou", gcjLng > zjgWgsLng)

        // 2. Official AMap 3D SDK supports vector & satellite layers in GCJ-02
        assertEquals(listOf(MapTileSource.GAODE_VECTOR, MapTileSource.GAODE_SATELLITE), MapTileSource.entries)
        assertEquals(MapTileSource.GAODE_SATELLITE, MapTileSource.GAODE_VECTOR.next())
        assertEquals(MapTileSource.GAODE_VECTOR, MapTileSource.GAODE_SATELLITE.next())

        // Out-of-China identity
        assertEquals(51.5074 to -0.1278, GeoCoordinateMath.wgs84ToGcj02(51.5074, -0.1278))

        // 3. AMap privacy consent defaults strictly to false (including legacy JSON)
        assertFalse(AppConfig().amapPrivacyAgreed)
        assertFalse(Gson().fromJson("""{"studentId":"3000100001"}""", AppConfig::class.java).amapPrivacyAgreed)
    }

    @Test
    fun testRosterProgressRecognizesOnCallStatusConsistently() {
        val json = """
            {
              "student_rollcalls": [
                {"user_no": "3000100001", "rollcall_status": "on_call"},
                {"user_no": "3000100002", "rollcall_status": "on_call_fine"},
                {"user_no": "3000100003", "rollcall_status": "absent"}
              ]
            }
        """.trimIndent()
        val progress = ZjuTronAlarmClient.parseRollcallAttendanceProgressJson(json, selfStudentId = "3000100001")!!
        assertEquals(3, progress.totalCount)
        assertEquals(2, progress.signedCount)
        assertTrue(progress.selfAlreadySigned)

        val progressAbsentSelf = ZjuTronAlarmClient.parseRollcallAttendanceProgressJson(json, selfStudentId = "3000100003")!!
        assertEquals(3, progressAbsentSelf.totalCount)
        assertEquals(2, progressAbsentSelf.signedCount)
        assertFalse(progressAbsentSelf.selfAlreadySigned)
    }

    @Test
    fun testZhiyunLcsBigramAndTierConflictCourseMatching() {
        val candidates = listOf(
            ZhiyunCourseCandidate(courseId = "101", subId = "s1", title = "数值分析", teacher = "张老师"),
            ZhiyunCourseCandidate(courseId = "102", subId = "s2", title = "微积分（甲）Ⅱ", teacher = "李老师"),
            ZhiyunCourseCandidate(courseId = "103", subId = "s3", title = "微积分（乙）Ⅰ", teacher = "李老师"),
            ZhiyunCourseCandidate(courseId = "104", subId = "s4", title = "数据结构与算法", teacher = "王老师")
        )

        // "数学分析" must NOT falsely match "数值分析" (bag-of-chars 3/4=0.75 trap)
        assertNull(ZhiyunClassroomHelper.pickBestCandidate("数学分析", "陈老师", candidates))
        // "微积分（甲）Ⅰ" must NOT falsely match "微积分（甲）Ⅱ" or "微积分（乙）Ⅰ"
        assertNull(ZhiyunClassroomHelper.pickBestCandidate("微积分（甲）Ⅰ", "李老师", candidates))
        // "数据结构和算法" MUST cleanly match "数据结构与算法"
        val dsMatch = ZhiyunClassroomHelper.pickBestCandidate("数据结构和算法", "王老师", candidates)
        assertNotNull(dsMatch)
        assertEquals("104", dsMatch!!.courseId)
    }

    @Test
    fun testPageAnimationModesAndLegacyMigration() {
        val gson = Gson()
        assertEquals(
            AppAnimationMode.MICRO_FADE,
            gson.fromJson("""{"animationMode":"SMOOTH"}""", AppConfig::class.java).animationMode
        )
        assertEquals(
            AppAnimationMode.MICRO_FADE,
            gson.fromJson("""{"animationMode":"SPRING"}""", AppConfig::class.java).animationMode
        )
        assertEquals(
            AppAnimationMode.SCALE_FADE,
            gson.fromJson("""{"animationMode":"ZOOM"}""", AppConfig::class.java).animationMode
        )
        assertEquals(
            AppAnimationMode.BOTTOM_ONLY,
            gson.fromJson("""{"animationMode":"MINIMAL"}""", AppConfig::class.java).animationMode
        )
        assertEquals(
            AppAnimationMode.NONE,
            gson.fromJson("""{"animationMode":"NONE"}""", AppConfig::class.java).animationMode
        )
        assertEquals(
            AppAnimationMode.SCALE_FADE,
            gson.fromJson("""{"animationMode":"SCALE_FADE"}""", AppConfig::class.java).animationMode
        )
        assertEquals(
            AppAnimationMode.BOTTOM_ONLY,
            gson.fromJson("""{"animationMode":"BOTTOM_ONLY"}""", AppConfig::class.java).animationMode
        )
        assertEquals(1, AppConfig.MIN_WAIT_PERCENT)
        assertEquals(50, AppConfig.MAX_WAIT_PERCENT)
        assertEquals(5, AppConfig.DEFAULT_WAIT_PERCENT)
        assertEquals(1, AppConfig.DEFAULT_WAIT_COUNT)
        assertEquals(1, AppConfig.MIN_WAIT_COUNT)
        assertEquals(99, AppConfig.MAX_WAIT_COUNT)
    }

    @Test
    fun testRelayQrClassification() {
        assertEquals(
            CoreProtocols.RelayQrKind.SELF_RELAY_URL,
            CoreProtocols.classifyRelayQrPayload("https://qr.star-home.top/room/abc123")
        )
        assertEquals(
            CoreProtocols.RelayQrKind.TRONALARM_QR,
            CoreProtocols.classifyRelayQrPayload("https://courses.zju.edu.cn/api/radar/rollcalls/12345/answer_qr_rollcall?data=tok123")
        )
        assertEquals(
            CoreProtocols.RelayQrKind.TRONALARM_QR,
            CoreProtocols.classifyRelayQrPayload("""{"rollcall_id":9988,"data":"abcXYZ"}""")
        )
        assertEquals(
            CoreProtocols.RelayQrKind.TRONALARM_QR,
            CoreProtocols.classifyRelayQrPayload("eyJhbGciOiJIUzI1NiJ9.abcdef123456")
        )
        assertEquals(
            CoreProtocols.RelayQrKind.EXTERNAL_QR,
            CoreProtocols.classifyRelayQrPayload("https://qr.dingtalk.com/action/joingroup?code=xyz")
        )
        assertEquals(
            CoreProtocols.RelayQrKind.SELF_RELAY_URL,
            CoreProtocols.classifyRelayQrPayload(
                "https://relay.my-dorm.cn/watch/room88",
                currentPageHost = "relay.my-dorm.cn"
            )
        )
    }

    @Test
    fun testClipboardWatchUrlExtractionAndFiltering() {
        val shareMsg = "【实时中继】点击观看链接进入教室动态码房间：https://qr.star-home.top/watch/biwdcwvs，秒签！"
        assertEquals(
            "https://qr.star-home.top/watch/biwdcwvs",
            CoreProtocols.extractHttpUrlFromText(shareMsg)
        )
        assertTrue(CoreProtocols.isTrustedRelayUrl("https://qr.star-home.top/watch/biwdcwvs"))
        assertEquals(
            "https://qr.star-home.top/watch/biwdcwvs",
            CoreProtocols.extractRelayWatchUrlFromClipboard(shareMsg, currentUrl = "https://qr.star-home.top/")
        )
        // 已在该房间时不重复提示
        assertNull(
            CoreProtocols.extractRelayWatchUrlFromClipboard(
                shareMsg,
                currentUrl = "https://qr.star-home.top/watch/biwdcwvs"
            )
        )
        // 严格防钓鱼与域名篡改：仅允许 qr.star-home.top，严禁放行 zju.edu.cn/watch/... 或伪造子域名
        assertFalse(CoreProtocols.isTrustedRelayUrl("https://zju.edu.cn/watch/biwdcwvs"))
        assertNull(
            CoreProtocols.extractRelayWatchUrlFromClipboard(
                "https://zju.edu.cn/watch/biwdcwvs",
                currentUrl = "https://qr.star-home.top/"
            )
        )
        assertFalse(CoreProtocols.isTrustedRelayUrl("https://qr.star-home.top.evil.com/watch/biwdcwvs"))
        assertNull(
            CoreProtocols.extractRelayWatchUrlFromClipboard(
                "https://qr.star-home.top.evil.com/watch/biwdcwvs",
                currentUrl = "https://qr.star-home.top/"
            )
        )
        assertNull(
            CoreProtocols.extractRelayWatchUrlFromClipboard(
                "https://evil.com/?r=https://qr.star-home.top/watch/biwdcwvs",
                currentUrl = "https://qr.star-home.top/"
            )
        )
        // 裸中继首页或学在浙大直签码不应误弹进房横幅
        assertNull(
            CoreProtocols.extractRelayWatchUrlFromClipboard(
                "https://qr.star-home.top/",
                currentUrl = "https://example.com"
            )
        )
        assertNull(
            CoreProtocols.extractRelayWatchUrlFromClipboard(
                "https://courses.zju.edu.cn/join?rollcall_id=123&data=abc",
                currentUrl = "https://qr.star-home.top/"
            )
        )
    }

    @Test
    fun testSavedAccountsLexicographicalOrderAndClipboardPermission() {
        val records = listOf(
            SecurePrefsStore.StoredAccountRecord(accountId = "3000100002", studentId = "3000100002", lastUsedMillis = 9000L),
            SecurePrefsStore.StoredAccountRecord(accountId = "20000001", studentId = "20000001", lastUsedMillis = 1000L),
            SecurePrefsStore.StoredAccountRecord(accountId = "3000100001", studentId = "3000100001", lastUsedMillis = 5000L),
            SecurePrefsStore.StoredAccountRecord(accountId = "10000001", studentId = "10000001", lastUsedMillis = 2000L)
        )
        val sortedIds = SecurePrefsStore.sortAccountRecordsLexicographically(records).map { it.studentId }
        assertEquals(listOf("10000001", "20000001", "3000100001", "3000100002"), sortedIds)

        val summaries = records.map { it.toSummary() }
        assertEquals(
            listOf("10000001", "20000001", "3000100001", "3000100002"),
            SecurePrefsStore.sortAccountSummariesLexicographically(summaries).map { it.studentId }
        )

        // AppOps 读取剪切板模式判断：0(ALLOWED) 与 4(FOREGROUND) 为已允许，1(IGNORED) 与 5(MIUI_ASK) 为未允许
        assertTrue(HyperOsPermissionHelper.isClipboardOpModeAllowed(0))
        assertTrue(HyperOsPermissionHelper.isClipboardOpModeAllowed(4))
        assertFalse(HyperOsPermissionHelper.isClipboardOpModeAllowed(1))
        assertFalse(HyperOsPermissionHelper.isClipboardOpModeAllowed(5))

        val missingClipboard = HyperOsPermissionHelper.KeepAliveSelfCheckState(
            isXiaomiDevice = true,
            ignoringBatteryOpt = true,
            notificationsAllowed = true,
            showOnLockScreenAllowed = true,
            backgroundPopupAllowed = true,
            fullScreenIntentAllowed = true,
            fineLocationAllowed = true,
            cameraAllowed = true,
            autoStartAllowed = true,
            clipboardAllowed = false
        )
        assertTrue(missingClipboard.coreAllGood)
        assertFalse(missingClipboard.recommendedAllGood)
        assertFalse(missingClipboard.allGood)
        assertTrue(missingClipboard.copy(clipboardAllowed = true).allGood)
    }

    @Test
    fun testLowPowerStandbySleepPlanAndFrameSignature() {
        // 1. 距上课窗口 > 45s：始终保持 WakeLock 万无一失，休眠步长降至最长 5 分钟（较 20s 降频 15 倍）并附带 Alarm 兜底
        val twoHoursMs = 2 * 60 * 60 * 1000L
        val deepPlan = RollcallMonitorService.computeStandbySleepPlan(
            millisUntilNextWindow = twoHoursMs,
            ignoringBatteryOpt = true
        )
        assertFalse(deepPlan.releaseWakeLock)
        assertEquals(RollcallMonitorService.MAX_STANDBY_HOP_MS, deepPlan.coroutineSleepMs)
        assertEquals(RollcallMonitorService.MAX_STANDBY_HOP_MS, deepPlan.scheduleWakeAlarmDelayMs)

        // 2. 距上课窗口 2 分钟：精准在 T-15s (105s) 唤醒进入倒计时，全程不释放 WakeLock
        val twoMinPlan = RollcallMonitorService.computeStandbySleepPlan(
            millisUntilNextWindow = 120_000L,
            ignoringBatteryOpt = true
        )
        assertFalse(twoMinPlan.releaseWakeLock)
        assertEquals(105_000L, twoMinPlan.coroutineSleepMs)
        assertEquals(105_000L, twoMinPlan.scheduleWakeAlarmDelayMs)

        // 3. 距上课窗口 <= 45s：保持 WakeLock 精准倒计时迎接窗口开启
        val warmupPlan = RollcallMonitorService.computeStandbySleepPlan(
            millisUntilNextWindow = 10_000L,
            ignoringBatteryOpt = true
        )
        assertFalse(warmupPlan.releaseWakeLock)
        assertNull(warmupPlan.scheduleWakeAlarmDelayMs)
        assertEquals(10_000L, warmupPlan.coroutineSleepMs)

        // 4. 无待机窗口时仍保持 WakeLock，休眠 5 分钟且由 StateFlow 变更毫秒级唤醒
        val noWindowPlan = RollcallMonitorService.computeStandbySleepPlan(
            millisUntilNextWindow = null,
            ignoringBatteryOpt = false
        )
        assertFalse(noWindowPlan.releaseWakeLock)
        assertNull(noWindowPlan.scheduleWakeAlarmDelayMs)
        assertEquals(RollcallMonitorService.NO_WINDOW_IDLE_SLEEP_MS, noWindowPlan.coroutineSleepMs)

        // 5. 帧像素快速指纹：抗 1-bit GPU 抖动噪点，但画面二维码刷新时立即感知变化
        val frameA = IntArray(4096) { -0x1 }
        val frameDither = IntArray(4096) { -0x2 } // 最低 1 bit 抖动
        val frameQrChanged = frameA.copyOf().also {
            for (i in 0 until 4096 step 8) it[i] = -0x1000000
        }
        val sigA = QrImageDecoder.computeFrameSignature(frameA, frameA.size)
        assertEquals(sigA, QrImageDecoder.computeFrameSignature(frameDither, frameDither.size))
        assertTrue(sigA != QrImageDecoder.computeFrameSignature(frameQrChanged, frameQrChanged.size))
    }

    @Test
    fun testTrustedRelayHostStrictCameraOriginAllowlist() {
        assertTrue(CoreProtocols.isTrustedRelayHost("qr.star-home.top"))
        assertTrue(CoreProtocols.isTrustedRelayHost("QR.STAR-HOME.TOP"))
        assertTrue(CoreProtocols.isTrustedRelayHost("  qr.star-home.top  "))

        assertFalse(CoreProtocols.isTrustedRelayHost(null))
        assertFalse(CoreProtocols.isTrustedRelayHost(""))
        assertFalse(CoreProtocols.isTrustedRelayHost("evil.qr.star-home.top"))
        assertFalse(CoreProtocols.isTrustedRelayHost("qr.star-home.top.evil.com"))
        assertFalse(CoreProtocols.isTrustedRelayHost("zju.edu.cn"))
        assertFalse(CoreProtocols.isTrustedRelayHost("courses.zju.edu.cn"))
    }

    @Test
    fun testExpandedNetworkTestExtendedSitesWarningPreservesCoreAvailability() {
        val coreOk = listOf(
            io.github.genzju.tronalarm.data.model.NetworkProbeItem(
                id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_COURSES,
                name = "学在浙大核心接口",
                host = "courses.zju.edu.cn",
                status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
                latencyMs = 40L,
                detail = "正常"
            ),
            io.github.genzju.tronalarm.data.model.NetworkProbeItem(
                id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_ZJUAM,
                name = "浙大统一身份认证",
                host = "zjuam.zju.edu.cn",
                status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
                latencyMs = 50L,
                detail = "正常"
            ),
            io.github.genzju.tronalarm.data.model.NetworkProbeItem(
                id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_ZHIYUN,
                name = "智云课堂网页服务",
                host = "classroom.zju.edu.cn",
                status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
                latencyMs = 60L,
                detail = "正常"
            ),
            io.github.genzju.tronalarm.data.model.NetworkProbeItem(
                id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_ZHIYUN_API,
                name = "智云课堂课表接口",
                host = "yjapi.cmc.zju.edu.cn",
                status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
                latencyMs = 55L,
                detail = "正常"
            ),
            io.github.genzju.tronalarm.data.model.NetworkProbeItem(
                id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_ZDBK,
                name = "本科教务网课表",
                host = "zdbk.zju.edu.cn",
                status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.WARN,
                latencyMs = 120L,
                detail = "校外需连 VPN"
            ),
            io.github.genzju.tronalarm.data.model.NetworkProbeItem(
                id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_YJSY,
                name = "研究生院课表服务",
                host = "yjsy.zju.edu.cn",
                status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.WARN,
                latencyMs = 130L,
                detail = "校外需连 VPN"
            ),
            io.github.genzju.tronalarm.data.model.NetworkProbeItem(
                id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_RELAY,
                name = "二维码实时中继",
                host = "qr.star-home.top",
                status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.WARN,
                latencyMs = 95L,
                detail = "HTTPS 证书异常"
            ),
            io.github.genzju.tronalarm.data.model.NetworkProbeItem(
                id = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.ID_AMAP,
                name = "高德地图开放平台服务",
                host = "restapi.amap.com",
                status = io.github.genzju.tronalarm.data.model.NetworkProbeStatus.OK,
                latencyMs = 35L,
                detail = "正常"
            )
        )
        val report = io.github.genzju.tronalarm.data.model.NetworkConnectivityReport.summarize(
            networkTransportLabel = "5G",
            checkedAtText = "12:00:00",
            items = coreOk
        )
        assertEquals(8, report.items.size)
        assertTrue(report.coreAvailable)
        assertTrue(report.overallSummary.contains("核心签到服务连通正常"))
    }

    @Test
    fun testCustomQrRelayUrlNormalizationAndDynamicTrust() {
        // 默认配置指向官方默认中继
        val defaultCfg = AppConfig()
        assertEquals("https://qr.star-home.top/", defaultCfg.effectiveQrRelayUrl())
        assertEquals("qr.star-home.top", defaultCfg.effectiveQrRelayHost())

        // 合法 HTTPS 地址归一化（空值恢复默认、裸域名自动补全 https:// 与尾斜杠）
        assertEquals("", CoreProtocols.normalizeCustomRelayUrl("   "))
        assertEquals("https://relay.example.org/", CoreProtocols.normalizeCustomRelayUrl("relay.example.org"))
        assertEquals("https://relay.example.org/", CoreProtocols.normalizeCustomRelayUrl("HTTPS://Relay.Example.ORG"))
        assertEquals(
            "https://relay.example.org:8443/qrelay",
            CoreProtocols.normalizeCustomRelayUrl("https://relay.example.org:8443/qrelay?a=1#frag")
        )

        // 拦截不安全或敏感域名（明文 HTTP、浙大官方域、本地回环、非法字符）
        assertNull(CoreProtocols.normalizeCustomRelayUrl("http://relay.example.org/"))
        assertNull(CoreProtocols.normalizeCustomRelayUrl("https://courses.zju.edu.cn/"))
        assertNull(CoreProtocols.normalizeCustomRelayUrl("https://zjuam.zju.edu.cn/"))
        assertNull(CoreProtocols.normalizeCustomRelayUrl("https://localhost/"))
        assertNull(CoreProtocols.normalizeCustomRelayUrl("https://127.0.0.1/"))
        assertNull(CoreProtocols.normalizeCustomRelayUrl("javascript:alert(1)"))
        assertNull(CoreProtocols.normalizeCustomRelayUrl("not a domain"))

        // 动态可信域名隔离校验（自定义域名生效后仅放行自定义域名，拦截旧默认域名与仿冒域名）
        val customCfg = AppConfig(customQrRelayUrl = "https://my-qrelay.example.org/")
        val customHost = customCfg.effectiveQrRelayHost()
        assertEquals("my-qrelay.example.org", customHost)
        assertTrue(CoreProtocols.isTrustedRelayUrl("https://my-qrelay.example.org/watch/abcd1234", customHost))
        assertFalse(CoreProtocols.isTrustedRelayUrl("https://qr.star-home.top/watch/abcd1234", customHost))
        assertFalse(CoreProtocols.isTrustedRelayUrl("https://zju.edu.cn/watch/abcd1234", customHost))

        val extracted = CoreProtocols.extractRelayWatchUrlFromClipboard(
            rawClipboardText = "快来看码 https://my-qrelay.example.org/watch/abcd1234",
            currentUrl = "https://my-qrelay.example.org/",
            trustedHost = customHost
        )
        assertEquals("https://my-qrelay.example.org/watch/abcd1234", extracted)
        assertNull(
            CoreProtocols.extractRelayWatchUrlFromClipboard(
                rawClipboardText = "https://qr.star-home.top/watch/abcd1234",
                currentUrl = "https://my-qrelay.example.org/",
                trustedHost = customHost
            )
        )
        assertEquals(
            CoreProtocols.RelayQrKind.SELF_RELAY_URL,
            CoreProtocols.classifyRelayQrPayload(
                raw = "https://my-qrelay.example.org/watch/abcd1234",
                currentPageHost = customHost,
                trustedHost = customHost
            )
        )
    }

    @Test
    fun testSequentialCampusRadarScanOrderAndFailureCap() {
        val east = ZjuCampusPresets.findDefaultById("zjg_east")
        val west = ZjuCampusPresets.findDefaultById("zjg_west")
        val north = ZjuCampusPresets.findDefaultById("zjg_north")
        val mmw = ZjuCampusPresets.findDefaultById("zjg_mmw")
        val lab = ZjuCampusPresets.findDefaultById("zjg_lab")

        // 默认选中紫金港东教时，候选列表严格按校区预设顺序依次扫描其余定位点（剔除已试过的首轮东教），不依赖服务端 distance
        val sequential = io.github.genzju.tronalarm.service.RollcallOrchestrator.buildCampusScanCandidates(
            selectedCampus = ZjuCampusPresets.CAMPUS_ZIJINGANG,
            allPresets = ZjuCampusPresets.ALL,
            customLocations = emptyList(),
            primaryLat = east.latitude,
            primaryLng = east.longitude
        )
        assertEquals(
            listOf(west.fullName, north.fullName, mmw.fullName, lab.fullName),
            sequential.map { it.label }
        )

        // 当同校区存在多个自定义坐标时，总扫描次数仍严格受限于 8 次上限（首轮 1 次 + 最多 7 次额外扫描）
        val manyCustoms = (1..10).map { idx ->
            SavedCustomLocation(
                id = "c_$idx",
                name = "自定义点$idx",
                latitude = east.latitude + idx * 0.005,
                longitude = east.longitude + idx * 0.005,
                campus = ZjuCampusPresets.CAMPUS_ZIJINGANG
            )
        }
        val capped = io.github.genzju.tronalarm.service.RollcallOrchestrator.buildCampusScanCandidates(
            selectedCampus = ZjuCampusPresets.CAMPUS_ZIJINGANG,
            allPresets = ZjuCampusPresets.ALL,
            customLocations = manyCustoms,
            primaryLat = east.latitude,
            primaryLng = east.longitude
        )
        assertEquals(AppConfig.MAX_RADAR_SCAN_CONSECUTIVE_FAILURES - 1, capped.size)
        assertEquals(west.fullName, capped.first().label)
    }

    @Test
    fun testSinglePassScheduleWindowWrapAroundAndOrdering() {
        val monMorning = CourseScheduleSlot(
            courseName = "早八课",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            startMinuteOfDay = 8 * 60,
            endMinuteOfDay = 9 * 60 + 35,
            semesterHalf = "秋冬"
        )
        val monAfternoon = CourseScheduleSlot(
            courseName = "下午课",
            dayOfWeek = 1,
            startPeriod = 6,
            endPeriod = 7,
            startMinuteOfDay = 13 * 60 + 25,
            endMinuteOfDay = 15 * 60,
            semesterHalf = "秋冬"
        )
        val wedMorning = CourseScheduleSlot(
            courseName = "周三课",
            dayOfWeek = 3,
            startPeriod = 3,
            endPeriod = 5,
            startMinuteOfDay = 10 * 60,
            endMinuteOfDay = 12 * 60 + 25,
            semesterHalf = "秋冬"
        )

        // 2026-12-14 是周一：10:00 时下一节必为今日 13:20（下午课），无视输入列表乱序
        val evalSameDay = ZjuBellSchedule.evaluatePollingWindow(
            slots = listOf(wedMorning, monMorning, monAfternoon),
            now = LocalDateTime.of(2026, 12, 14, 10, 0, 0)
        )
        assertFalse(evalSameDay.isActiveNow)
        assertEquals("下午课", evalSameDay.nextSlot?.courseName)
        assertEquals("今日 13:20（《下午课》）", evalSameDay.nextWindowStartLabel)

        // 2026-12-14 周一 16:00（仅剩周一早八一门课）-> 自动回绕至下周一（+7天）
        val evalWrapNextWeek = ZjuBellSchedule.evaluatePollingWindow(
            slots = listOf(monMorning),
            now = LocalDateTime.of(2026, 12, 14, 16, 0, 0)
        )
        assertFalse(evalWrapNextWeek.isActiveNow)
        assertEquals("早八课", evalWrapNextWeek.nextSlot?.courseName)
        assertEquals("周一 07:55（《早八课》）", evalWrapNextWeek.nextWindowStartLabel)
        val expectedMillis = (7L * 86400L - (16 * 3600L) + (7 * 3600L + 55 * 60L)) * 1000L
        assertEquals(expectedMillis, evalWrapNextWeek.millisUntilNextWindow)
    }

    @Test
    fun testGithubUpdateSemVerAndReleaseJsonParsing() {
        val checker = io.github.genzju.tronalarm.util.GithubUpdateChecker

        // 1. 语义化版本比对
        assertTrue(checker.isNewerVersion("v1.2.0", "1.1.0"))
        assertTrue(checker.isNewerVersion("1.1.1", "1.1.0"))
        assertTrue(checker.isNewerVersion("v2.0.0", "1.9.9"))
        assertTrue(checker.isNewerVersion("v1.1.0", "1.1.0-debug"))
        assertTrue(checker.isNewerVersion("1.2.0", "1.2.0-beta.1"))
        assertFalse(checker.isNewerVersion("v1.1.0", "1.1.0"))
        assertFalse(checker.isNewerVersion("v1.0.9", "1.1.0"))
        assertFalse(checker.isNewerVersion("1.1.0-rc.1", "1.1.0"))

        // 2. GitHub 受信任下载域名与仓库路径白名单（拦截 HTTP、伪造子域、userinfo 伪装与跨仓库跳转）
        assertTrue(checker.isTrustedGithubUrl("https://github.com/genzju/TronAlarm/releases/download/v1.2.0/app-release.apk"))
        assertTrue(checker.isTrustedGithubUrl("https://objects.githubusercontent.com/github-production-release-asset/123"))
        assertFalse(checker.isTrustedGithubUrl("http://github.com/genzju/TronAlarm/releases/download/v1.2.0/app-release.apk"))
        assertFalse(checker.isTrustedGithubUrl("https://github.com.evil.example/app-release.apk"))
        assertFalse(checker.isTrustedGithubUrl("https://github.com:443@evil.example/genzju/TronAlarm/releases/download/v1.2.0/app.apk"))
        assertFalse(checker.isTrustedGithubUrl("https://github.com/otheruser/OtherRepo/releases/download/v1.2.0/app.apk"))
        assertFalse(checker.isTrustedGithubUrl("https://evil.example/app-release.apk"))

        // 3. 标准 GitHub /releases/latest JSON 解析（优先挑选 app-release.apk 并提取 sha256 digest）
        val sampleJson = """
            {
              "tag_name": "v1.2.0",
              "name": "TronAlarm v1.2.0",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-28T03:00:00Z",
              "html_url": "https://github.com/genzju/TronAlarm/releases/tag/v1.2.0",
              "body": "新增 GitHub 自动更新检测",
              "assets": [
                {
                  "name": "app-release.apk.sha256",
                  "size": 82,
                  "browser_download_url": "https://github.com/genzju/TronAlarm/releases/download/v1.2.0/app-release.apk.sha256"
                },
                {
                  "name": "app-release.apk",
                  "size": 45279884,
                  "digest": "sha256:e720edb08a9f1676c25fe0d8276c0dac10ebb3598097fcbd23adcc7350dd071a",
                  "browser_download_url": "https://github.com/genzju/TronAlarm/releases/download/v1.2.0/app-release.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = checker.parseLatestReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("v1.2.0", parsed!!.tagName)
        assertEquals("1.2.0", parsed.versionName)
        assertEquals("app-release.apk", parsed.apkFileName)
        assertEquals(45279884L, parsed.apkSizeBytes)
        assertEquals("e720edb08a9f1676c25fe0d8276c0dac10ebb3598097fcbd23adcc7350dd071a", parsed.apkSha256)
        assertEquals(
            "https://github.com/genzju/TronAlarm/releases/download/v1.2.0/app-release.apk",
            parsed.apkDownloadUrl
        )

        // 草稿与预发布版本必须跳过；恶意第三方 APK 下载地址必须被丢弃回退至官方 Release 页
        assertNull(checker.parseLatestReleaseJson("""{"tag_name":"v1.3.0","draft":true,"prerelease":false}"""))
        assertNull(checker.parseLatestReleaseJson("""{"tag_name":"v1.3.0-rc1","draft":false,"prerelease":true}"""))
        val untrustedAsset = checker.parseLatestReleaseJson(
            """
            {
              "tag_name": "v1.2.1",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/genzju/TronAlarm/releases/tag/v1.2.1",
              "assets": [
                {"name": "app-release.apk", "size": 1024, "browser_download_url": "https://evil.example/fake.apk"}
              ]
            }
            """.trimIndent()
        )!!
        assertEquals("", untrustedAsset.apkDownloadUrl)
        assertEquals("https://github.com/genzju/TronAlarm/releases/tag/v1.2.1", untrustedAsset.preferredOpenUrl)
    }

    @Test
    fun testZhiyunDirectLiveRoomFallbackAndPreloadUrlStrategy() {
        val nowSec = 1_766_900_000L
        val liveA = ZhiyunCourseCandidate(
            courseId = "9001",
            subId = "sub_live_1",
            title = "Linear Algebra (Honors)",
            teacher = "李明",
            startAtSec = nowSec - 600L,
            endAtSec = nowSec + 2400L,
            isLiveNow = true
        )
        val finishedB = ZhiyunCourseCandidate(
            courseId = "9002",
            subId = "sub_old_2",
            title = "大学物理",
            teacher = "王五",
            startAtSec = nowSec - 7200L,
            endAtSec = nowSec - 3600L,
            isLiveNow = false
        )

        // 标题命名差异导致标题未命中时，兜底精准命中唯一进行中的直播间
        val uniqueLive = ZhiyunClassroomHelper.pickOngoingLiveFallback(
            targetTeacher = "",
            candidates = listOf(liveA, finishedB),
            nowEpochSec = nowSec
        )
        assertEquals("sub_live_1", uniqueLive?.subId)

        // 同时间段有多门直播时，靠教师名精准消歧；无教师线索时不误跳
        val liveC = liveA.copy(courseId = "9003", subId = "sub_live_3", teacher = "陈教授")
        assertEquals(
            "sub_live_3",
            ZhiyunClassroomHelper.pickOngoingLiveFallback("陈教授", listOf(liveA, liveC), nowSec)?.subId
        )
        assertNull(ZhiyunClassroomHelper.pickOngoingLiveFallback("", listOf(liveA, liveC), nowSec))

        // 识别选课主页 / 课程详情页 vs 直播间 URL
        assertTrue(ZhiyunClassroomHelper.isZhiyunHomeOrCourseListUrl("https://classroom.zju.edu.cn/"))
        assertTrue(ZhiyunClassroomHelper.isZhiyunHomeOrCourseListUrl("https://classroom.zju.edu.cn/#/home"))
        assertTrue(ZhiyunClassroomHelper.isZhiyunHomeOrCourseListUrl("https://classroom.zju.edu.cn/coursedetail?course_id=9001"))
        assertFalse(ZhiyunClassroomHelper.isZhiyunHomeOrCourseListUrl("https://classroom.zju.edu.cn/livingroom?course_id=9001&sub_id=sub_live_1&tenant_code=112"))
        assertFalse(ZhiyunClassroomHelper.isZhiyunHomeOrCourseListUrl("https://zjuam.zju.edu.cn/cas/login"))

        // 首跳策略：已有 _token 直接进直播间；缺 _token 时通过 tgmedia SSO forward 参数直达直播间
        val liveUrl = ZhiyunClassroomHelper.buildLivingRoomUrl("9001", "sub_live_1")
        val sessionWithToken = io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient.ZhiyunWebViewSession(
            ownerAccountId = "acc1",
            jump = io.github.genzju.tronalarm.data.model.ZhiyunJumpResult(liveUrl, true, true, "线性代数"),
            bearerToken = "jwt.mock.token",
            cookiesForWebView = emptyList(),
            studentId = "",
            password = ""
        )
        assertEquals(liveUrl, io.github.genzju.tronalarm.ui.ZhiyunPreloadManager.resolveInitialWebViewUrl(sessionWithToken))

        val sessionWithoutToken = sessionWithToken.copy(bearerToken = "")
        val ssoInitial = io.github.genzju.tronalarm.ui.ZhiyunPreloadManager.resolveInitialWebViewUrl(sessionWithoutToken)
        assertTrue(ssoInitial.startsWith("https://tgmedia.cmc.zju.edu.cn/index.php?r=auth/login&auType=cmc&tenant_code=112&forward="))
        assertTrue(ssoInitial.contains("livingroom"))

        // 智云课堂报警预热配置：默认开启且保留 5.0min，默认非仅Wi-Fi，0.5..9.5min 步进滑块与多账号隔离
        val defCfg = AppConfig()
        assertTrue(defCfg.zhiyunAlarmPreloadEnabled)
        assertEquals(5.0, defCfg.zhiyunPreloadRetentionMinutes, 1e-6)
        assertFalse(defCfg.zhiyunPreloadWifiOnly)
        assertEquals(5.0, AppConfig.sanitizeZhiyunPreloadMinutes(null), 1e-6)
        assertEquals(5.0, AppConfig.sanitizeZhiyunPreloadMinutes(0.0), 1e-6)
        assertEquals(5.0, AppConfig.sanitizeZhiyunPreloadMinutes(Double.NaN), 1e-6)
        assertEquals(0.5, AppConfig.sanitizeZhiyunPreloadMinutes(0.2), 1e-6)
        assertEquals(9.5, AppConfig.sanitizeZhiyunPreloadMinutes(20.0), 1e-6)
        assertEquals(19, AppConfig.ZHIYUN_PRELOAD_TICKS.size)
        assertEquals(setOf(3, 9, 15), AppConfig.ZHIYUN_PRELOAD_HIGHLIGHT_INDICES)
        assertEquals(2.0, AppConfig.tickIndexToZhiyunPreload(3), 1e-6)
        assertEquals(5.0, AppConfig.tickIndexToZhiyunPreload(9), 1e-6)
        assertEquals(8.0, AppConfig.tickIndexToZhiyunPreload(15), 1e-6)
        assertEquals(9, AppConfig.zhiyunPreloadToTickIndex(5.0))
        assertEquals("2.5", AppConfig.formatZhiyunPreloadMinutes(2.5))
        assertEquals("5.0", AppConfig.formatZhiyunPreloadMinutes(5.0))

        // 智云 JWT 过期判定与 WebView Cookie 规则（不向 classroom.zju.edu.cn 注入非法 Domain=cmc.zju.edu.cn，并正确镜像 _token 与 iPlanetDirectoryPro）
        val expiredPayload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"exp":1000}""".toByteArray(java.nio.charset.StandardCharsets.UTF_8))
        val futurePayload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"exp":5000}""".toByteArray(java.nio.charset.StandardCharsets.UTF_8))
        assertTrue(ZjuTronAlarmClient.isZhiyunJwtExpired("hdr.$expiredPayload.sig", nowEpochSec = 1000L))
        assertFalse(ZjuTronAlarmClient.isZhiyunJwtExpired("hdr.$futurePayload.sig", nowEpochSec = 1000L))
        assertFalse(ZjuTronAlarmClient.isZhiyunJwtExpired("plain_non_jwt_token", nowEpochSec = 1000L))

        val cmcTokenCookie = okhttp3.Cookie.Builder()
            .name("_token")
            .value("eyJhbGciOiJIUzI1NiJ9.$futurePayload.sig")
            .domain("cmc.zju.edu.cn")
            .path("/")
            .secure()
            .build()
        val ssoCookie = okhttp3.Cookie.Builder()
            .name("iPlanetDirectoryPro")
            .value("tgt_demo_value")
            .domain("zju.edu.cn")
            .path("/")
            .secure()
            .build()
        val webViewPairs = ZjuTronAlarmClient.buildWebViewCookiePairs(listOf(cmcTokenCookie, ssoCookie))
        assertFalse(
            webViewPairs.any { (url, hdr) ->
                url.startsWith("https://classroom.zju.edu.cn") && hdr.contains("Domain=cmc.zju.edu.cn", ignoreCase = true)
            }
        )
        assertTrue(
            webViewPairs.any { (url, hdr) ->
                url == "https://classroom.zju.edu.cn/" && hdr.startsWith("_token=") && !hdr.contains("Domain=")
            }
        )
        assertTrue(
            webViewPairs.any { (url, hdr) ->
                url == "https://zjuam.zju.edu.cn/" && hdr.startsWith("iPlanetDirectoryPro=tgt_demo_value")
            }
        )

        val preloadProf = SecurePrefsStore.extractProfileSettings(
            defCfg.copy(
                zhiyunAlarmPreloadEnabled = false,
                zhiyunPreloadRetentionMinutes = 3.5,
                zhiyunPreloadWifiOnly = true
            ),
            emptyMap(),
            emptyList()
        )
        val appliedPreload = SecurePrefsStore.applyProfileSettingsToConfig(AppConfig(), preloadProf)
        assertFalse(appliedPreload.zhiyunAlarmPreloadEnabled)
        assertEquals(3.5, appliedPreload.zhiyunPreloadRetentionMinutes, 1e-6)
        assertTrue(appliedPreload.zhiyunPreloadWifiOnly)

        val legacyPreloadProfiles = SecurePrefsStore.parseAccountProfileSettingsJson(
            Gson(),
            """{"3000100001":{"autoSignRadar":true}}"""
        )
        assertTrue(legacyPreloadProfiles["3000100001"]!!.zhiyunAlarmPreloadEnabled)
        assertEquals(5.0, legacyPreloadProfiles["3000100001"]!!.zhiyunPreloadRetentionMinutes, 1e-6)
        assertFalse(legacyPreloadProfiles["3000100001"]!!.zhiyunPreloadWifiOnly)

        // 校准确认：蒙民伟楼(圆形主楼中心) 与 计算中心(海洋大楼东翼) 坐标
        val mmw = ZjuCampusPresets.findDefaultById("zjg_mmw")
        val lab = ZjuCampusPresets.findDefaultById("zjg_lab")
        assertEquals(30.303850, mmw.latitude, 1e-6)
        assertEquals(120.090300, mmw.longitude, 1e-6)
        assertEquals(30.302465, lab.latitude, 1e-6)
        assertEquals(120.083845, lab.longitude, 1e-6)
    }

    @Test
    fun testSafeNetworkBackoffAndConcurrentAlarmMuteRemaining() {
        // 1. 2 号安全退避：低于阈值不退避；连续纯网络失败 >=2 次时温和退避并封顶 45s；大间隔不反向提速
        assertEquals(20, RollcallMonitorService.computeEffectivePollIntervalSec(20, hasActiveWaitingGate = false, consecutiveNetworkFailures = 0))
        assertEquals(20, RollcallMonitorService.computeEffectivePollIntervalSec(20, hasActiveWaitingGate = false, consecutiveNetworkFailures = 1))
        assertEquals(40, RollcallMonitorService.computeEffectivePollIntervalSec(20, hasActiveWaitingGate = false, consecutiveNetworkFailures = 2))
        assertEquals(30, RollcallMonitorService.computeEffectivePollIntervalSec(5, hasActiveWaitingGate = false, consecutiveNetworkFailures = 3))
        assertEquals(45, RollcallMonitorService.computeEffectivePollIntervalSec(30, hasActiveWaitingGate = false, consecutiveNetworkFailures = 5))
        assertEquals(60, RollcallMonitorService.computeEffectivePollIntervalSec(60, hasActiveWaitingGate = false, consecutiveNetworkFailures = 5))
        assertEquals(120, RollcallMonitorService.computeEffectivePollIntervalSec(120, hasActiveWaitingGate = false, consecutiveNetworkFailures = 5))
        // 等待同学达标期间完全免疫退避，坚持 <=5s 高频追踪
        assertEquals(5, RollcallMonitorService.computeEffectivePollIntervalSec(20, hasActiveWaitingGate = true, consecutiveNetworkFailures = 10))
        assertTrue(RollcallMonitorService.isLikelyNetworkError(java.io.IOException("timeout")))
        assertTrue(RollcallMonitorService.isLikelyNetworkError(IllegalStateException("网络连接失败")))
        assertFalse(RollcallMonitorService.isLikelyNetworkError(IllegalStateException("学在浙大登录状态已过期")))

        // 2. 3 号多场并发闹钟关闭本场并静音剩余队列
        val taskA = RollcallTask(101L, 1L, "课程A", "数字", "张老师", "absent", "", "in_progress", false, true, false, "number", "")
        val taskB = RollcallTask(102L, 2L, "课程B", "扫码", "李老师", "absent", "", "in_progress", false, false, false, "qr", "")
        val stateA = io.github.genzju.tronalarm.alarm.PhoneAlarmController.ActiveAlarmState(taskA, "数字点名", isRinging = true)
        val stateB = io.github.genzju.tronalarm.alarm.PhoneAlarmController.ActiveAlarmState(taskB, "扫码点名", isRinging = true)
        val (afterRemove, selAfterRemove) = io.github.genzju.tronalarm.alarm.PhoneAlarmController.AlarmQueueReducer.removeByTask(
            current = listOf(stateA, stateB),
            currentSelectedKey = stateA.queueKey,
            rollcallId = taskA.rollcallId,
            type = taskA.type
        )
        assertEquals(1, afterRemove.size)
        assertEquals(stateB.queueKey, selAfterRemove?.queueKey)
        val (mutedList, mutedSel) = io.github.genzju.tronalarm.alarm.PhoneAlarmController.AlarmQueueReducer.markAllMuted(
            afterRemove,
            selAfterRemove?.queueKey
        )
        assertEquals(1, mutedList.size)
        assertFalse(mutedList.first().isRinging)
        assertFalse(mutedSel!!.isRinging)
    }

    @Test
    fun testZjuAcademicCalendarRescheduleAndStudentFestivalExchange() {
        val sampleJson = """
            {
              "startEnd": ["20260914", "20261108", "20261109", "20270103"],
              "holiday": {
                "20261001": "国庆节"
              },
              "dummy": {
                "20270101": "元旦"
              },
              "exchange": {
                "2026123120270104": "学生节"
              }
            }
        """.trimIndent()

        val cal = ZjuAcademicCalendarConfig.parseCelechronJson("2026-2027-1", sampleJson, fetchedAtMillis = 1234L)
        assertNotNull(cal)
        assertTrue(cal!!.isValid())
        assertEquals("http://calendar.celechron.top/2026-2027-1.json", ZjuAcademicCalendarConfig.buildCalendarUrl("2026-2027-1"))
        assertNull(ZjuAcademicCalendarConfig.parseCelechronJson("2026-2027-1", """{"startEnd":["20260914"]}"""))

        // 1. 2026-12-31 (周四) 学生节放假 -> 调至 2027-01-04
        val adjDec31 = cal.resolveDate(LocalDate.of(2026, 12, 31))
        assertEquals(ZjuCalendarDayKind.EXCHANGE_HOLIDAY, adjDec31.kind)
        assertTrue(adjDec31.isOffDay)
        assertTrue(adjDec31.guardNoticeText!!.contains("学生节放假"))
        assertTrue(adjDec31.guardNoticeText!!.contains("1月4日"))

        // 2. 2027-01-01 (周五) 元旦放假 (dummy)
        val adjJan1 = cal.resolveDate(LocalDate.of(2027, 1, 1))
        assertEquals(ZjuCalendarDayKind.HOLIDAY, adjJan1.kind)
        assertTrue(adjJan1.isOffDay)
        assertTrue(adjJan1.guardNoticeText!!.contains("元旦放假"))

        // 3. 2027-01-04 (周一，晚于 secondHalfEnd 2027-01-03) -> 按 2026-12-31 (周四) 课表行课
        val adjJan4 = cal.resolveDate(LocalDate.of(2027, 1, 4))
        assertEquals(ZjuCalendarDayKind.EXCHANGE_WORKDAY, adjJan4.kind)
        assertFalse(adjJan4.isOffDay)
        assertEquals(LocalDate.of(2026, 12, 31), adjJan4.effectiveSourceDate)
        assertTrue(adjJan4.guardNoticeText!!.contains("学生节调休"))
        assertTrue(adjJan4.guardNoticeText!!.contains("周四"))

        val thuWinterSlot = CourseScheduleSlot(
            courseName = "示例周四冬课",
            dayOfWeek = 4,
            startPeriod = 1,
            endPeriod = 2,
            startMinuteOfDay = 8 * 60,
            endMinuteOfDay = 9 * 60 + 35,
            semesterHalf = "冬"
        )
        val monWinterSlot = CourseScheduleSlot(
            courseName = "示例周一冬课",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            startMinuteOfDay = 8 * 60,
            endMinuteOfDay = 9 * 60 + 35,
            semesterHalf = "冬"
        )
        val allSlots = listOf(thuWinterSlot, monWinterSlot)

        // 2026-12-31 08:15 放假不轮询，也不应出现在进行中课堂列表中
        val evalDec31 = ZjuBellSchedule.evaluatePollingWindow(
            slots = allSlots,
            now = LocalDateTime.of(2026, 12, 31, 8, 15),
            calendar = cal
        )
        assertFalse(evalDec31.isActiveNow)
        assertTrue(
            ZjuBellSchedule.findOngoingClassSlots(
                slots = allSlots,
                now = LocalDateTime.of(2026, 12, 31, 8, 15),
                calendar = cal
            ).isEmpty()
        )
        // 下次开启窗口应跳过 12/31 与 1/1，落在 2027-01-04 07:55（周四冬课）
        assertNotNull(evalDec31.nextWindowStartLabel)
        assertTrue(evalDec31.nextWindowStartLabel!!.contains("示例周四冬课"))

        // 2027-01-04 08:15 调休按周四行课：命中周四冬课而非周一冬课（即使 2027-01-04 > 2027-01-03）
        val evalJan4 = ZjuBellSchedule.evaluatePollingWindow(
            slots = allSlots,
            now = LocalDateTime.of(2027, 1, 4, 8, 15),
            calendar = cal
        )
        assertTrue(evalJan4.isActiveNow)
        assertEquals("示例周四冬课", evalJan4.activeSlot?.courseName)
        val ongoingJan4 = ZjuBellSchedule.findOngoingClassSlots(
            slots = allSlots,
            now = LocalDateTime.of(2027, 1, 4, 8, 15),
            calendar = cal
        )
        assertEquals(listOf("示例周四冬课"), ongoingJan4.map { it.courseName })
    }

    @Test
    fun testCustomPollingWindowsRecurringOneTimeAndCalendarToggle() {
        val sampleJson = """
            {
              "startEnd": ["20260914", "20261108", "20261109", "20270103"],
              "holiday": {},
              "dummy": { "20270101": "元旦" },
              "exchange": { "2026123120270104": "学生节" }
            }
        """.trimIndent()
        val cal = ZjuAcademicCalendarConfig.parseCelechronJson("2026-2027-1", sampleJson)!!

        val recurringFollow = CustomPollingWindow(
            id = "cw_follow",
            label = "周四实验",
            daysOfWeek = listOf(4),
            startMinuteOfDay = 19 * 60,
            endMinuteOfDay = 21 * 60,
            followCalendarAdjustment = true,
            isOneTime = false
        )
        val recurringIgnore = CustomPollingWindow(
            id = "cw_ignore",
            label = "固定晚自习",
            daysOfWeek = listOf(4),
            startMinuteOfDay = 14 * 60,
            endMinuteOfDay = 16 * 60,
            followCalendarAdjustment = false,
            isOneTime = false
        )
        val oneTimeIgnore = CustomPollingWindow(
            id = "cw_once_raw",
            label = "跨年讲座",
            startMinuteOfDay = 10 * 60,
            endMinuteOfDay = 11 * 60,
            followCalendarAdjustment = false,
            isOneTime = true,
            oneTimeDateIso = "2026-12-31"
        )
        val oneTimeFollowExchange = CustomPollingWindow(
            id = "cw_once_ex",
            label = "调休补考",
            startMinuteOfDay = 15 * 60,
            endMinuteOfDay = 16 * 60,
            followCalendarAdjustment = true,
            isOneTime = true,
            oneTimeDateIso = "2026-12-31"
        )
        val oneTimeFollowHoliday = CustomPollingWindow(
            id = "cw_once_hol",
            label = "元旦取消",
            startMinuteOfDay = 10 * 60,
            endMinuteOfDay = 11 * 60,
            followCalendarAdjustment = true,
            isOneTime = true,
            oneTimeDateIso = "2027-01-01"
        )

        // 1. 参与调休的周四周期时段：12/31 放假跳过，1/4 补课触发
        assertFalse(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2026, 12, 31, 19, 30),
                customWindows = listOf(recurringFollow),
                calendar = cal
            ).isActiveNow
        )
        val hitFollowJan4 = ZjuBellSchedule.evaluatePollingWindow(
            slots = emptyList(),
            now = LocalDateTime.of(2027, 1, 4, 19, 30),
            customWindows = listOf(recurringFollow),
            calendar = cal
        )
        assertTrue(hitFollowJan4.isActiveNow)
        assertEquals("cw_follow", hitFollowJan4.activeCustomWindow?.id)

        // 2. 不参与调休的周四周期时段：12/31 照常触发，1/4 周一不触发
        assertTrue(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2026, 12, 31, 14, 30),
                customWindows = listOf(recurringIgnore),
                calendar = cal
            ).isActiveNow
        )
        assertFalse(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2027, 1, 4, 14, 30),
                customWindows = listOf(recurringIgnore),
                calendar = cal
            ).isActiveNow
        )

        // 3. 一次性时段强制不参与校历调休（默认前后各 ±5 分钟缓冲；即便传入 followCalendarAdjustment=true 或命中节假日/调休日，也始终按原日期生效）
        assertTrue(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2026, 12, 31, 9, 55),
                customWindows = listOf(oneTimeIgnore),
                calendar = cal
            ).isActiveNow
        )
        assertFalse(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2026, 12, 31, 9, 54),
                customWindows = listOf(oneTimeIgnore),
                calendar = cal
            ).isActiveNow
        )
        assertTrue(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2026, 12, 31, 11, 5),
                customWindows = listOf(oneTimeIgnore),
                calendar = cal
            ).isActiveNow
        )
        assertFalse(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2026, 12, 31, 11, 6),
                customWindows = listOf(oneTimeIgnore),
                calendar = cal
            ).isActiveNow
        )
        assertFalse(oneTimeIgnore.isExpiredAt(LocalDateTime.of(2026, 12, 31, 11, 5), cal))
        assertTrue(oneTimeIgnore.isExpiredAt(LocalDateTime.of(2026, 12, 31, 11, 6), cal))
        assertFalse(oneTimeIgnore.scheduleSummaryText().contains("调休"))

        // 周期自定义时段同样默认 ±5 分钟缓冲
        assertTrue(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2027, 1, 4, 18, 55),
                customWindows = listOf(recurringFollow),
                calendar = cal
            ).isActiveNow
        )
        assertTrue(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2027, 1, 4, 21, 5),
                customWindows = listOf(recurringFollow),
                calendar = cal
            ).isActiveNow
        )
        assertFalse(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2027, 1, 4, 21, 6),
                customWindows = listOf(recurringFollow),
                calendar = cal
            ).isActiveNow
        )

        assertEquals(LocalDate.of(2026, 12, 31), oneTimeFollowExchange.effectiveOneTimeDate(cal))
        assertEquals(false, oneTimeFollowExchange.sanitized()!!.followCalendarAdjustment)
        assertTrue(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2026, 12, 31, 15, 30),
                customWindows = listOf(oneTimeFollowExchange),
                calendar = cal
            ).isActiveNow
        )
        assertFalse(
            ZjuBellSchedule.evaluatePollingWindow(
                slots = emptyList(),
                now = LocalDateTime.of(2027, 1, 4, 15, 30),
                customWindows = listOf(oneTimeFollowExchange),
                calendar = cal
            ).isActiveNow
        )
        assertEquals(LocalDate.of(2027, 1, 1), oneTimeFollowHoliday.effectiveOneTimeDate(cal))
        assertEquals(false, oneTimeFollowHoliday.sanitized()!!.followCalendarAdjustment)

        // 3B. 5 分钟步进滚轮选时器起止联动合法区间约束（00:00 <= start < end <= 23:55）与 ±5 分钟巡检文本
        assertEquals(19 * 60 to 21 * 60 + 15, CustomPollingWindow.adjustTimeRangeOnStartChanged(19 * 60, 21 * 60 + 15))
        assertEquals(22 * 60 to 22 * 60 + 45, CustomPollingWindow.adjustTimeRangeOnStartChanged(22 * 60, 21 * 60 + 15))
        assertEquals(23 * 60 + 50 to 23 * 60 + 55, CustomPollingWindow.adjustTimeRangeOnStartChanged(23 * 60 + 55, 23 * 60 + 55))
        assertEquals(0 to 5, CustomPollingWindow.adjustTimeRangeOnEndChanged(8 * 60, 0))
        assertEquals(6 * 60 + 45 to 7 * 60 + 30, CustomPollingWindow.adjustTimeRangeOnEndChanged(8 * 60, 7 * 60 + 30))
        assertEquals(0 to 15, CustomPollingWindow.adjustTimeRangeOnEndChanged(30, 15))
        assertEquals(16 * 60 + 15, CustomPollingWindow.snapMinuteOfDayToStep(16 * 60 + 17))
        assertEquals(
            "16:10-17:55",
            CustomPollingWindow(
                id = "cw_pm2",
                daysOfWeek = listOf(1),
                startMinuteOfDay = 16 * 60 + 15,
                endMinuteOfDay = 17 * 60 + 50
            ).pollWindowRangeText()
        )

        // 4. 超过 14 天之后的未来一次性时段仍可正确算出下次自动开启时间（含提前 5 分钟缓冲）
        val farFutureOnce = CustomPollingWindow(
            id = "cw_far",
            label = "期末答辩",
            startMinuteOfDay = 9 * 60,
            endMinuteOfDay = 11 * 60,
            followCalendarAdjustment = false,
            isOneTime = true,
            oneTimeDateIso = "2027-01-25"
        )
        val farEval = ZjuBellSchedule.evaluatePollingWindow(
            slots = emptyList(),
            now = LocalDateTime.of(2027, 1, 1, 8, 0),
            customWindows = listOf(farFutureOnce),
            calendar = cal
        )
        assertFalse(farEval.isActiveNow)
        assertEquals("1月25日 08:55（期末答辩）", farEval.nextWindowStartLabel)

        // 5. 多账号课表桶持久化解析兼容（含新字段与旧版缺省字段）
        val bucketJson = """
            {
              "3000100001": {
                "slots": [],
                "meta": "",
                "excludedCourses": [],
                "customPollingWindows": [
                  {
                    "id": "cw_1",
                    "label": "晚间实验",
                    "daysOfWeek": [3, 1, 3],
                    "startMinuteOfDay": 1140,
                    "endMinuteOfDay": 1260,
                    "followCalendarAdjustment": true,
                    "isOneTime": false,
                    "enabled": true
                  }
                ]
              },
              "3000100002": { "slots": [], "meta": "", "excludedCourses": [] }
            }
        """.trimIndent()
        val parsedBuckets = SecurePrefsStore.parseScheduleBucketsJson(Gson(), bucketJson)
        assertEquals(listOf(1, 3), parsedBuckets["3000100001"]!!.customPollingWindows.single().daysOfWeek)
        assertTrue(parsedBuckets["3000100002"]!!.customPollingWindows.isEmpty())
    }

    @Test
    fun testRevisedCacheCleanerIsolationAndLogRollingRetention() {
        AppCacheCleaner.resetRuntimeFlagsForTest()
        val root = java.nio.file.Files.createTempDirectory("tronalarm_cache_test").toFile()
        try {
            val cacheDir = java.io.File(root, "cache").apply { mkdirs() }
            val extCacheDir = java.io.File(root, "ext_cache").apply { mkdirs() }
            val extFilesDir = java.io.File(root, "ext_files").apply { mkdirs() }
            val dataDir = java.io.File(root, "data").apply { mkdirs() }

            fun writeSized(file: java.io.File, bytes: Int): java.io.File {
                file.parentFile?.mkdirs()
                file.writeBytes(ByteArray(bytes) { 1 })
                return file
            }

            // 1. 构造全量目录树（验证零重复计数 + 精确保留边界）
            writeSized(java.io.File(cacheDir, "misc.tmp"), 100)
            writeSized(java.io.File(extCacheDir, "ext.tmp"), 200)
            writeSized(java.io.File(cacheDir, "exported_logs/tronalarm_log_261230_010000.txt"), 300)

            // 高德缓存：res920 必须保留且不计入 amapCacheBytes；data_v6/data/VMAP2 与旧 externalFilesDir/amap 计入并可清理
            val amapRes920 = writeSized(java.io.File(cacheDir, "amap_cache/res920/style.bin"), 4000)
            val amapDataV6 = writeSized(java.io.File(cacheDir, "amap_cache/data_v6/tile.bin"), 400)
            val amapData = writeSized(java.io.File(cacheDir, "amap_cache/data/idx.bin"), 500)
            val amapVmap2 = writeSized(java.io.File(cacheDir, "amap_cache/VMAP2/v.bin"), 600)
            val legacyAmap = writeSized(java.io.File(extFilesDir, "amap/render/old.bin"), 700)

            // WebView 现代与旧版缓存：仅统计 HTTP/Code Cache；严禁统计或触碰 GPUCache / Service Worker / Cookies
            val wvModHttp = writeSized(java.io.File(cacheDir, "WebView/Default/HTTP Cache/f1"), 800)
            val wvModCode = writeSized(java.io.File(cacheDir, "WebView/Default/Code Cache/f2"), 900)
            val wvOrgHttp = writeSized(java.io.File(cacheDir, "org.chromium.android_webview/Default/HTTP Cache/f3"), 1000)
            val wvOrgCode = writeSized(java.io.File(cacheDir, "org.chromium.android_webview/Default/Code Cache/f4"), 1100)
            val wvLegacyCache = writeSized(java.io.File(dataDir, "app_webview/Default/Cache/f5"), 1200)
            val wvLegacyCode = writeSized(java.io.File(dataDir, "app_webview/Default/Code Cache/f6"), 1300)
            val wvLegacyRoot = writeSized(java.io.File(dataDir, "app_webview/Cache/f7"), 1400)
            val wvGpuProtected = writeSized(java.io.File(cacheDir, "WebView/Default/GPUCache/g1"), 5000)
            val wvSwProtected = writeSized(java.io.File(cacheDir, "WebView/Default/Service Worker/CacheStorage/s1"), 6000)
            val wvCookiesProtected = writeSized(java.io.File(dataDir, "app_webview/Default/Cookies"), 7000)

            val stats = AppCacheCleaner.inspectCacheStatsForDirs(cacheDir, extCacheDir, extFilesDir, dataDir)
            assertEquals(100L, stats.cacheDirBytes)
            assertEquals(200L, stats.externalCacheBytes)
            assertEquals(300L, stats.exportedLogBytes)
            assertEquals(1, stats.exportedLogCount)
            assertEquals(400L + 500L + 600L + 700L, stats.amapCacheBytes)
            assertEquals(800L + 900L + 1000L + 1100L + 1200L + 1300L + 1400L, stats.webViewCacheBytes)
            assertEquals(
                stats.cacheDirBytes + stats.exportedLogBytes + stats.externalCacheBytes +
                    stats.amapCacheBytes + stats.webViewCacheBytes,
                stats.totalBytes
            )

            // 2. 活跃保护测试：地图弹窗活跃且 Chromium 已初始化时，严禁直接删高德或 WebView 目录
            AppCacheCleaner.cleanColdCachesForDirs(
                cacheDir = cacheDir,
                externalCacheDir = extCacheDir,
                externalFilesDir = extFilesDir,
                dataDir = dataDir,
                skipAmapCleanup = true,
                skipDirectWebViewFileDelete = true
            )
            assertTrue(amapDataV6.exists())
            assertTrue(legacyAmap.exists())
            assertTrue(wvModHttp.exists())
            assertTrue(wvLegacyCache.exists())
            assertTrue(amapRes920.exists())

            // 3. 冷进程全清理测试：清掉高德可回收项与全部 7 个 WebView HTTP/Code Cache，但严格保留 res920 / GPUCache / SW / Cookies
            val cleanRes = AppCacheCleaner.cleanColdCachesForDirs(
                cacheDir = cacheDir,
                externalCacheDir = extCacheDir,
                externalFilesDir = extFilesDir,
                dataDir = dataDir,
                skipAmapCleanup = false,
                skipDirectWebViewFileDelete = false
            )
            assertTrue(cleanRes.freedBytes > 0L)
            assertFalse(amapDataV6.exists())
            assertFalse(amapData.exists())
            assertFalse(amapVmap2.exists())
            assertFalse(legacyAmap.exists())
            assertFalse(wvModHttp.exists())
            assertFalse(wvModCode.exists())
            assertFalse(wvOrgHttp.exists())
            assertFalse(wvOrgCode.exists())
            assertFalse(wvLegacyCache.exists())
            assertFalse(wvLegacyCode.exists())
            assertFalse(wvLegacyRoot.exists())
            assertTrue("amap_cache/res920 must be preserved", amapRes920.exists())
            assertTrue("WebView GPUCache must be untouched", wvGpuProtected.exists())
            assertTrue("WebView Service Worker must be untouched", wvSwProtected.exists())
            assertTrue("WebView Cookies must be untouched", wvCookiesProtected.exists())

            val afterCold = AppCacheCleaner.inspectCacheStatsForDirs(cacheDir, extCacheDir, extFilesDir, dataDir)
            assertEquals(0L, afterCold.totalBytes)

            // 4. 导出诊断日志滚动保留最新 3 份（按 lastModified 降序、文件名降序；不误删非日志文件）
            val logDir = java.io.File(cacheDir, DiagnosticLogExporter.EXPORT_DIR_NAME).apply { mkdirs() }
            val f1 = writeSized(java.io.File(logDir, "tronalarm_log_261230_010001.txt"), 10).apply { setLastModified(1000L) }
            val f2 = writeSized(java.io.File(logDir, "tronalarm_log_261230_010002.txt"), 10).apply { setLastModified(2000L) }
            val f3 = writeSized(java.io.File(logDir, "tronalarm_log_261230_010003.txt"), 10).apply { setLastModified(3000L) }
            val f4 = writeSized(java.io.File(logDir, "tronalarm_log_261230_010004.txt"), 10).apply { setLastModified(3000L) }
            val f5 = writeSized(java.io.File(logDir, "tronalarm_log_261230_010005.txt"), 10).apply { setLastModified(5000L) }
            val unrelated = writeSized(java.io.File(logDir, "notes.txt"), 10)

            val pruned = DiagnosticLogExporter.pruneOldExportedLogs(logDir, keepCount = 3)
            assertEquals(2, pruned)
            assertFalse(f1.exists())
            assertFalse(f2.exists())
            assertTrue(f3.exists())
            assertTrue(f4.exists())
            assertTrue(f5.exists())
            assertTrue(unrelated.exists())

            // 5. 进程存活时长格式化
            assertEquals("45s", DiagnosticLogExporter.formatProcessUptime(45_000L))
            assertEquals("12m 5s", DiagnosticLogExporter.formatProcessUptime((12 * 60 + 5) * 1000L))
            assertEquals("2h 10m", DiagnosticLogExporter.formatProcessUptime((2 * 3600 + 10 * 60) * 1000L))
            assertEquals("1d 3h 5m", DiagnosticLogExporter.formatProcessUptime((27 * 3600 + 5 * 60) * 1000L))
        } finally {
            root.deleteRecursively()
            AppCacheCleaner.resetRuntimeFlagsForTest()
        }
    }

    @Test
    fun testBrowserDesktopUserAgentHasNoAndroidIdentifierAndConfigRoundTrip() {
        val desktopUa = io.github.genzju.tronalarm.ui.BrowserUserAgentHelper.resolveUserAgent(desktopMode = true)
        val mobileUa = io.github.genzju.tronalarm.ui.BrowserUserAgentHelper.resolveUserAgent(desktopMode = false)

        // 电脑端 UA 必须纯桌面标识：严格不包含 Android / Mobile / wv，且包含桌面平台与 Chrome 标识
        assertFalse(
            "Desktop UA must not contain Android/Mobile/wv: $desktopUa",
            io.github.genzju.tronalarm.ui.BrowserUserAgentHelper.containsMobileOrAndroidIdentifier(desktopUa)
        )
        assertTrue(desktopUa.contains("Windows NT"))
        assertTrue(desktopUa.contains("Chrome/"))
        assertTrue(
            "Mobile UA should be recognized as mobile: $mobileUa",
            io.github.genzju.tronalarm.ui.BrowserUserAgentHelper.containsMobileOrAndroidIdentifier(mobileUa)
        )

        // 桌面视口与 JS 适配脚本包含 Win32 与 1280px 视口配置，不含 Android 标识
        val patchJs = io.github.genzju.tronalarm.ui.BrowserUserAgentHelper.DESKTOP_MODE_PATCH_JS
        assertTrue(patchJs.contains("Win32"))
        assertTrue(patchJs.contains("width=1280"))
        assertFalse(patchJs.contains("Android", ignoreCase = true))

        // AppConfig.browserDesktopMode 默认关闭，切号配置合并时保持全局不变且支持 JSON 序列化/旧版平滑迁移
        val gson = Gson()
        val defaultCfg = AppConfig()
        assertFalse(defaultCfg.browserDesktopMode)
        val desktopCfg = defaultCfg.copy(browserDesktopMode = true)
        val roundTripped = gson.fromJson(gson.toJson(desktopCfg), AppConfig::class.java)
        assertTrue(roundTripped.browserDesktopMode)
        val migratedLegacy = gson.fromJson("""{"studentId":"3000100001"}""", AppConfig::class.java)
        assertFalse(migratedLegacy.browserDesktopMode)
        val afterSwitch = SecurePrefsStore.applyProfileSettingsToConfig(
            base = desktopCfg,
            profile = SecurePrefsStore.StoredAccountProfileSettings(),
            studentId = "3000100002"
        )
        assertTrue("browserDesktopMode must remain preserved across account switches", afterSwitch.browserDesktopMode)
    }

    @Test
    fun testV110QuickNumberPickCalendarProbeAndCustomRingtoneFallback() {
        // 1. 智云课堂内嵌 4 位数字签到码匹配：优先命中当前直播课程，忽略已签/非数字点名，未同名时兜底首条未签数字点名
        fun makeTask(id: Long, title: String, isNum: Boolean, signed: Boolean, finished: Boolean = false) = RollcallTask(
            rollcallId = id,
            courseId = id * 10,
            courseTitle = title,
            title = "点名",
            teacherName = "王老师",
            status = if (signed) "on_call_fine" else "absent",
            rollcallStatus = if (finished) "finished" else "in_progress",
            isRadar = !isNum,
            isNumber = isNum,
            isExpired = finished,
            source = if (isNum) "number" else "radar",
            rollcallTime = "2026-12-31 10:00:00"
        )
        val tRadar = makeTask(1L, "微积分（甲）", isNum = false, signed = false)
        val tNumSigned = makeTask(2L, "大学物理（甲）", isNum = true, signed = true)
        val tNumOther = makeTask(3L, "离散数学", isNum = true, signed = false)
        val tNumExact = makeTask(4L, "微积分（甲）Ⅰ", isNum = true, signed = false)

        val matchedExact = io.github.genzju.tronalarm.ui.ZhiyunBrowserActivity.pickActiveNumberRollcall(
            tasks = listOf(tRadar, tNumSigned, tNumOther, tNumExact),
            courseTitle = "微积分(甲)I"
        )
        assertEquals(4L, matchedExact?.rollcallId)

        val matchedFallback = io.github.genzju.tronalarm.ui.ZhiyunBrowserActivity.pickActiveNumberRollcall(
            tasks = listOf(tRadar, tNumSigned, tNumOther),
            courseTitle = "线性代数"
        )
        assertEquals(3L, matchedFallback?.rollcallId)

        val matchedNone = io.github.genzju.tronalarm.ui.ZhiyunBrowserActivity.pickActiveNumberRollcall(
            tasks = listOf(tRadar, tNumSigned, makeTask(5L, "离散数学", isNum = true, signed = false, finished = true)),
            courseTitle = "离散数学"
        )
        assertNull(matchedNone)

        // 2. 校历站点纳入网络诊断：校历站 WARN 时核心签到服务仍判定 coreAvailable = true，且汇总提示扩展项提醒
        val reportWithCalWarn = NetworkConnectivityReport.summarize(
            networkTransportLabel = "Wi-Fi",
            checkedAtText = "10:00:00",
            items = listOf(
                NetworkProbeItem(NetworkConnectivityReport.ID_COURSES, "学在浙大核心接口", "courses.zju.edu.cn", NetworkProbeStatus.OK, 40, "正常"),
                NetworkProbeItem(NetworkConnectivityReport.ID_ZJUAM, "浙大统一身份认证", "zjuam.zju.edu.cn", NetworkProbeStatus.OK, 35, "正常"),
                NetworkProbeItem(NetworkConnectivityReport.ID_CALENDAR, "浙大校历调休服务", "calendar.celechron.top", NetworkProbeStatus.WARN, 120, "暂未发布")
            )
        )
        assertTrue(reportWithCalWarn.coreAvailable)
        assertTrue(reportWithCalWarn.overallSummary.contains("扩展接口"))

        // 3. 自定义闹钟铃声候选链：自选 URI 排首位，自动去重，并逐级保留系统默认回退链
        val chain = io.github.genzju.tronalarm.alarm.PhoneAlarmController.buildAlarmRingtoneUriStrings(
            customUriRaw = "content://media/internal/audio/media/42",
            defaultAlarmUri = "content://settings/system/alarm_alert",
            systemDefaultAlarmUri = "content://settings/system/alarm_alert",
            defaultRingtoneUri = "content://settings/system/ringtone",
            defaultNotificationUri = "content://settings/system/notification_sound"
        )
        assertEquals(
            listOf(
                "content://media/internal/audio/media/42",
                "content://settings/system/alarm_alert",
                "content://settings/system/ringtone",
                "content://settings/system/notification_sound"
            ),
            chain
        )

        val defaultOnlyChain = io.github.genzju.tronalarm.alarm.PhoneAlarmController.buildAlarmRingtoneUriStrings(
            customUriRaw = "   ",
            defaultAlarmUri = "content://settings/system/alarm_alert",
            systemDefaultAlarmUri = null,
            defaultRingtoneUri = "content://settings/system/ringtone",
            defaultNotificationUri = null
        )
        assertEquals(
            listOf("content://settings/system/alarm_alert", "content://settings/system/ringtone"),
            defaultOnlyChain
        )

        // 4. AppConfig 自定义铃声字段：默认空字符串、JSON 持久化正常、切号全局保留
        val gson = Gson()
        val cfg = AppConfig().copy(
            customAlarmRingtoneUri = "content://media/internal/audio/media/42",
            customAlarmRingtoneTitle = "晨曦铃声"
        )
        val decoded = gson.fromJson(gson.toJson(cfg), AppConfig::class.java)
        assertEquals("content://media/internal/audio/media/42", decoded.customAlarmRingtoneUri)
        assertEquals("晨曦铃声", decoded.customAlarmRingtoneTitle)
        val switched = SecurePrefsStore.applyProfileSettingsToConfig(
            base = cfg,
            profile = SecurePrefsStore.StoredAccountProfileSettings(),
            studentId = "3000100009"
        )
        assertEquals("content://media/internal/audio/media/42", switched.customAlarmRingtoneUri)
        assertEquals("晨曦铃声", switched.customAlarmRingtoneTitle)
    }

    @Test
    fun testGuardStatisticsBucketsAndShareRelayLinkExtraction() {
        val dPrevYear = LocalDate.of(2025, 12, 31)
        val dPrevMonth = LocalDate.of(2026, 11, 20)
        val dYesterday = LocalDate.of(2026, 12, 30)
        val dToday = LocalDate.of(2026, 12, 31)

        var stats = GuardStatistics()
        stats = stats.recordPoll(success = true, today = dPrevYear)
        stats = stats.recordSign(success = true, today = dPrevYear)
        stats = stats.recordPoll(success = true, today = dPrevMonth)
        stats = stats.recordPoll(success = false, today = dYesterday)
        stats = stats.recordPoll(success = true, today = dToday)
        stats = stats.recordPoll(success = true, today = dToday)
        stats = stats.recordPoll(success = false, today = dToday)
        stats = stats.recordSign(success = true, today = dToday)
        stats = stats.recordSign(success = false, today = dToday)

        assertEquals("2025-12-31", stats.firstRecordedDateIso)
        // 日
        assertEquals(3L, stats.todayBucket(dToday).polls)
        assertEquals(2L, stats.todayBucket(dToday).pollSuccess)
        assertEquals(1L, stats.todayBucket(dToday).pollFailure)
        assertEquals(1L, stats.todayBucket(dToday).signSuccess)
        assertEquals(1L, stats.todayBucket(dToday).signFailure)
        // 月（12/30 + 12/31）
        assertEquals(4L, stats.monthBucket(dToday).polls)
        assertEquals(2L, stats.monthBucket(dToday).pollSuccess)
        assertEquals(2L, stats.monthBucket(dToday).pollFailure)
        // 年（2026-11 + 2026-12）
        assertEquals(5L, stats.yearBucket(dToday).polls)
        // 总计（2025 + 2026）
        assertEquals(6L, stats.totalBucket().polls)
        assertEquals(4L, stats.totalBucket().pollSuccess)
        assertEquals(2L, stats.totalBucket().pollFailure)
        assertEquals(2L, stats.totalBucket().signSuccess)
        assertEquals(1L, stats.totalBucket().signFailure)

        // 近 7 日序列与 JSON 往返
        val series = stats.recentDailySeries(days = 7, today = dToday)
        assertEquals(7, series.size)
        assertEquals(dToday, series.last().first)
        assertEquals(3L, series.last().second.polls)
        assertEquals(1L, series[5].second.pollFailure)

        val gson = Gson()
        val roundTripped = gson.fromJson(gson.toJson(stats), GuardStatistics::class.java)
        assertEquals(stats.totalBucket(), roundTripped.totalBucket())
        assertEquals(stats.todayBucket(dToday), roundTripped.todayBucket(dToday))

        // 微信分享文本中的实时中继链接识别（仅放行受信任中继域名）
        val trustedHost = CoreProtocols.TRUSTED_RELAY_HOST
        val chatMsg = "快扫码！实时中继观看房间：https://$trustedHost/watch/room9527，抓紧！"
        assertEquals(
            "https://$trustedHost/watch/room9527",
            io.github.genzju.tronalarm.ui.ShareSignActivity.extractTrustedRelayUrlFromShareText(chatMsg, trustedHost)
        )
        assertNull(
            io.github.genzju.tronalarm.ui.ShareSignActivity.extractTrustedRelayUrlFromShareText(
                "https://evil.example.com/watch/room9527",
                trustedHost
            )
        )
    }
}
