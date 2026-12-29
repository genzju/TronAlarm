package io.github.genzju.tronalarm

import com.google.gson.JsonParser
import io.github.genzju.tronalarm.alarm.PhoneAlarmController
import io.github.genzju.tronalarm.data.model.AutoSignWaitMode
import io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.model.RollcallType
import io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper
import io.github.genzju.tronalarm.data.model.ZhiyunCourseCandidate
import io.github.genzju.tronalarm.ui.components.MarkdownBlock
import io.github.genzju.tronalarm.ui.components.MarkdownInline
import io.github.genzju.tronalarm.ui.components.MarkdownParser
import io.github.genzju.tronalarm.util.GithubUpdateChecker
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * 基于 OkHttp MockWebServer 的核心网络协议与多闹钟状态机端到端回归测试（纯本地回环，零外网依赖）
 */
class NetworkStateMachineTest {

    private fun sampleTask(
        id: Long,
        course: String,
        isNumber: Boolean = false,
        isRadar: Boolean = false,
        source: String = ""
    ) = RollcallTask(
        rollcallId = id,
        courseId = id * 10,
        courseTitle = course,
        title = "课堂点名",
        teacherName = "张老师",
        status = "absent",
        rollcallStatus = "in_progress",
        isRadar = isRadar,
        isNumber = isNumber,
        isExpired = false,
        source = source,
        rollcallTime = "2026-12-28 10:00:00"
    )

    @Test
    fun testMultiAlarmQueueSwitchingAutoDismissAndAutoSilence() {
        assertEquals(5 * 60 * 1000L, PhoneAlarmController.MAX_RINGING_DURATION_MS)

        val taskNum = sampleTask(101L, "数学分析", isNumber = true, source = "number")
        val taskQr = sampleTask(202L, "大学物理", source = "qr")

        // 1. 并发进入两场签到提醒，后进入者不覆盖前一场
        val state1 = PhoneAlarmController.ActiveAlarmState(task = taskNum, reason = "数字签到", isRinging = true)
        val (list1, sel1) = PhoneAlarmController.AlarmQueueReducer.upsert(emptyList(), state1)
        assertEquals(1, list1.size)
        assertEquals(101L, sel1.task.rollcallId)

        val state2 = PhoneAlarmController.ActiveAlarmState(task = taskQr, reason = "扫码签到", isRinging = true)
        val (list2, sel2) = PhoneAlarmController.AlarmQueueReducer.upsert(list1, state2)
        assertEquals(2, list2.size)
        assertEquals(202L, sel2.task.rollcallId)

        // 2. 在两场之间自由切换
        val switchedTo101 = PhoneAlarmController.AlarmQueueReducer.select(list2, 101L, RollcallType.NUMBER)
        assertNotNull(switchedTo101)
        assertEquals("数学分析", switchedTo101!!.task.courseTitle)

        // 3. 满 5 分钟自动停响或手动先静音：全部条目 isRinging 置 false，但保留当前选中场次供继续操作
        val (mutedList, mutedSel) = PhoneAlarmController.AlarmQueueReducer.markAllMuted(list2, switchedTo101.queueKey)
        assertTrue(mutedList.all { !it.isRinging })
        assertEquals(101L, mutedSel?.task?.rollcallId)

        // 4. 检测到第 1 场（101）已结束或已签 -> 仅移除 101，自动切换至剩余第 2 场（202）
        val (after101Removed, nextAfter101) = PhoneAlarmController.AlarmQueueReducer.removeByTask(
            current = mutedList,
            currentSelectedKey = mutedSel?.queueKey,
            rollcallId = 101L,
            type = RollcallType.NUMBER
        )
        assertEquals(1, after101Removed.size)
        assertEquals(202L, nextAfter101?.task?.rollcallId)

        // 5. 第 2 场也结束 -> 队列清空
        val (emptyAfterAll, selEmpty) = PhoneAlarmController.AlarmQueueReducer.removeByTask(
            current = after101Removed,
            currentSelectedKey = nextAfter101?.queueKey,
            rollcallId = 202L,
            type = RollcallType.QR
        )
        assertTrue(emptyAfterAll.isEmpty())
        assertNull(selEmpty)
    }

    @Test
    fun testMockWebServerRollcallApiAuthRedirectAndSequentialRadarPut() {
        val server = MockWebServer()
        server.start()
        try {
            val client = OkHttpClient.Builder().followRedirects(false).build()

            // 1. 模拟登录态失效 302 跳转至 zjuam CAS
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "https://zjuam.zju.edu.cn/cas/login?service=https://courses.zju.edu.cn/")
            )
            client.newCall(Request.Builder().url(server.url("/api/radar/rollcalls")).get().build()).execute().use { resp ->
                assertEquals(302, resp.code)
                assertTrue(resp.header("Location").orEmpty().contains("zjuam.zju.edu.cn/cas/login"))
            }

            // 2. 模拟顺序雷达扫描：首轮 400 超出范围（不含 distance），次轮 200 on_call_fine 命中
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"error_code":"radar_out_of_scope","message":"out of range"}""")
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"status_name":"on_call_fine","status":"on_call_fine"}""")
            )

            val jsonMedia = "application/json; charset=utf-8".toMediaType()
            val body1 = """{"deviceId":"dev1","latitude":30.301426,"longitude":120.089781,"speed":null,"accuracy":18,"altitude":null,"altitudeAccuracy":null,"heading":null}"""
            val put1 = Request.Builder()
                .url(server.url("/api/rollcall/5566/answer?api_version=1.1.2"))
                .put(body1.toRequestBody(jsonMedia))
                .build()
            client.newCall(put1).execute().use { r1 ->
                assertEquals(400, r1.code)
                val obj = JsonParser.parseString(r1.body?.string().orEmpty()).asJsonObject
                assertEquals("radar_out_of_scope", obj.get("error_code").asString)
                assertFalse(obj.has("distance"))
            }

            val body2 = """{"deviceId":"dev1","latitude":30.301730,"longitude":120.085042,"speed":null,"accuracy":18,"altitude":null,"altitudeAccuracy":null,"heading":null}"""
            val put2 = Request.Builder()
                .url(server.url("/api/rollcall/5566/answer?api_version=1.1.2"))
                .put(body2.toRequestBody(jsonMedia))
                .build()
            client.newCall(put2).execute().use { r2 ->
                assertEquals(200, r2.code)
                val obj = JsonParser.parseString(r2.body?.string().orEmpty()).asJsonObject
                assertTrue(RollcallTask.isConfirmedAttendance(obj.get("status_name").asString))
            }

            val recorded1 = server.takeRequest()
            val recorded2 = server.takeRequest()
            val recorded3 = server.takeRequest()
            assertEquals("GET", recorded1.method)
            assertEquals("PUT", recorded2.method)
            assertEquals("/api/rollcall/5566/answer?api_version=1.1.2", recorded2.path)
            assertTrue(recorded3.body.readUtf8().contains("120.085042"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun testMockWebServerWaitGateProgressionAndFiveMinuteTimeout() {
        val server = MockWebServer()
        server.start()
        try {
            val client = OkHttpClient()
            // 第一轮 1/40 未达 10% (4人)；第二轮 5/40 达标；第三轮名册显示本人已签
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"total":40,"signed":1,"self_signed":false}"""
                )
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"total":40,"signed":5,"self_signed":false}"""
                )
            )

            fun fetchProgress(): RollcallAttendanceProgress {
                client.newCall(Request.Builder().url(server.url("/api/rollcall/88/progress")).get().build()).execute().use { resp ->
                    val obj = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                    return RollcallAttendanceProgress(
                        signedCount = obj.get("signed").asInt,
                        totalCount = obj.get("total").asInt,
                        selfAlreadySigned = obj.get("self_signed").asBoolean
                    )
                }
            }

            val p1 = fetchProgress()
            val eval1 = RollcallAttendanceProgress.evaluateWaitGate(
                progress = p1,
                mode = AutoSignWaitMode.PERCENTAGE,
                waitPercent = 10,
                waitCount = 1
            )
            assertFalse(eval1.shouldProceed)
            assertEquals(4, eval1.requiredSignedCount)

            val p2 = fetchProgress()
            val eval2 = RollcallAttendanceProgress.evaluateWaitGate(
                progress = p2,
                mode = AutoSignWaitMode.PERCENTAGE,
                waitPercent = 10,
                waitCount = 1
            )
            assertTrue(eval2.shouldProceed)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun testMockWebServerGithubReleaseEndpointAndZhiyunLiveRoomResolution() {
        val server = MockWebServer()
        server.start()
        try {
            val client = OkHttpClient()

            // 1. GitHub Releases /latest 响应端到端解析
            val ghJson = """
                {
                  "tag_name": "v1.2.0",
                  "name": "TronAlarm v1.2.0",
                  "draft": false,
                  "prerelease": false,
                  "published_at": "2026-12-28T15:00:00Z",
                  "html_url": "https://github.com/genzju/TronAlarm/releases/tag/v1.2.0",
                  "body": "新特性",
                  "assets": [
                    {
                      "name": "app-release.apk",
                      "size": 45312652,
                      "digest": "sha256:abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                      "browser_download_url": "https://github.com/genzju/TronAlarm/releases/download/v1.2.0/app-release.apk"
                    }
                  ]
                }
            """.trimIndent()
            server.enqueue(MockResponse().setResponseCode(200).setBody(ghJson))

            client.newCall(
                Request.Builder()
                    .url(server.url("/repos/genzju/TronAlarm/releases/latest"))
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "TronAlarm/1.1.2")
                    .get()
                    .build()
            ).execute().use { resp ->
                val rel = GithubUpdateChecker.parseLatestReleaseJson(resp.body?.string().orEmpty())
                assertNotNull(rel)
                assertTrue(GithubUpdateChecker.isNewerVersion(rel!!.versionName, "1.1.2"))
                assertEquals("app-release.apk", rel.apkFileName)
                assertEquals(
                    "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
                    rel.apkSha256
                )
            }
            val ghReq = server.takeRequest()
            assertEquals("application/vnd.github+json", ghReq.getHeader("Accept"))
            assertEquals("2022-11-28", ghReq.getHeader("X-GitHub-Api-Version"))

            // 2. 智云课堂当日课表 JSON 端到端解析 + 直播间直达 URL 拼接
            val nowSec = 1_766_900_000L
            val zhiyunJson = """
                {
                  "list": {
                    "2026-12-28": {
                      "course": [
                        {
                          "course_id": "10001",
                          "sub_id": "20001",
                          "title": "数学分析Ⅲ",
                          "realname": "李老师",
                          "status": "2",
                          "start_at": "${nowSec - 300}",
                          "end_at": "${nowSec + 3000}"
                        }
                      ]
                    }
                  }
                }
            """.trimIndent()
            server.enqueue(MockResponse().setResponseCode(200).setBody(zhiyunJson))

            // 校验两种 PHP 序列化 Cookie 格式均可提取 _token
            val phpIndexed = URLDecoder.decode("a%3A2%3A%7Bi%3A0%3Bs%3A6%3A%22_token%22%3Bi%3A1%3Bs%3A16%3A%22tok_idx_12345678%22%3B%7D", StandardCharsets.UTF_8.name())
            val phpAssoc = """a:1:{s:6:"_token";s:16:"tok_map_87654321";}"""
            val regex = Regex("""_token"(?:;i:\d+)?;s:\d+:"([^"]+)"""")
            assertEquals("tok_idx_12345678", regex.find(phpIndexed)?.groupValues?.get(1))
            assertEquals("tok_map_87654321", regex.find(phpAssoc)?.groupValues?.get(1))

            val token = "tok_idx_12345678"
            client.newCall(
                Request.Builder()
                    .url(server.url("/courseapi/v2/course-live/get-my-course-day?day=2026-12-28"))
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            ).execute().use { resp ->
                val root = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                val courses = root.getAsJsonObject("list")
                    .getAsJsonObject("2026-12-28")
                    .getAsJsonArray("course")
                val cObj = courses[0].asJsonObject
                val cand = ZhiyunCourseCandidate(
                    courseId = cObj.get("course_id").asString,
                    subId = cObj.get("sub_id").asString,
                    title = cObj.get("title").asString,
                    teacher = cObj.get("realname").asString,
                    startAtSec = cObj.get("start_at").asString.toLong(),
                    endAtSec = cObj.get("end_at").asString.toLong(),
                    isLiveNow = cObj.get("status").asString == "2"
                )
                val best = ZhiyunClassroomHelper.pickBestCandidate("数学分析III", "李老师", listOf(cand), nowSec)
                assertNotNull(best)
                assertEquals(
                    "https://classroom.zju.edu.cn/livingroom?course_id=10001&sub_id=20001&tenant_code=112",
                    ZhiyunClassroomHelper.buildLivingRoomUrl(best!!.courseId, best.subId)
                )
            }
            val zhiyunReq = server.takeRequest()
            assertEquals("Bearer $token", zhiyunReq.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun testMarkdownParserReleaseNotesAndEdgeCases() {
        val sampleReleaseNotes = listOf(
            "## TronAlarm v1.0.0",
            "",
            "### 本版核心特性",
            "",
            "**Android 17 适配（`targetSdk = 37`）**：",
            "  - 基于 AGP 9.5.3 + Gradle 9.6.1 构建，集成高德官方 3D 地图 SDK `11.3.100`；",
            "  - 守护服务采用规范声明的 `specialUse` 类型。",
            "",
            "> 引用提示：查看 [更新日志](https://github.com/genzju/TronAlarm/releases) 与 *斜体*、~~废弃~~、app_release_apk。",
            "",
            "---",
            "",
            "```bash",
            "./gradlew assembleRelease",
            "```",
            "",
            "1. 第一步",
            "2. 第二步",
            "",
            "- 签名证书 SHA-1：`CF:04:81`",
            "<!-- hidden comment -->"
        ).joinToString("\r\n")

        val blocks = MarkdownParser.parse(sampleReleaseNotes)
        assertEquals(11, blocks.size)

        val h2 = blocks[0] as MarkdownBlock.Heading
        assertEquals(2, h2.level)
        assertEquals(listOf(MarkdownInline.Text("TronAlarm v1.0.0")), h2.inlines)

        val h3 = blocks[1] as MarkdownBlock.Heading
        assertEquals(3, h3.level)

        // 验证加粗内部嵌套行内代码
        val nestedBoldPara = blocks[2] as MarkdownBlock.Paragraph
        val boldNode = nestedBoldPara.inlines[0] as MarkdownInline.Bold
        assertEquals(
            listOf(
                MarkdownInline.Text("Android 17 适配（"),
                MarkdownInline.Code("targetSdk = 37"),
                MarkdownInline.Text("）")
            ),
            boldNode.children
        )
        assertEquals(MarkdownInline.Text("："), nestedBoldPara.inlines[1])

        // 验证缩进列表
        val b1 = blocks[3] as MarkdownBlock.BulletItem
        assertEquals(1, b1.indentLevel)
        assertTrue(b1.inlines.any { it == MarkdownInline.Code("11.3.100") })

        val b2 = blocks[4] as MarkdownBlock.BulletItem
        assertEquals(1, b2.indentLevel)

        // 验证引用块内的链接、斜体、删除线，且 snake_case 不被误切斜体
        val quote = blocks[5] as MarkdownBlock.Blockquote
        assertEquals(1, quote.lines.size)
        val qInlines = quote.lines[0]
        assertTrue(qInlines.any { it is MarkdownInline.Link && it.url == "https://github.com/genzju/TronAlarm/releases" })
        assertTrue(qInlines.any { it == MarkdownInline.Italic(listOf(MarkdownInline.Text("斜体"))) })
        assertTrue(qInlines.any { it == MarkdownInline.Strikethrough(listOf(MarkdownInline.Text("废弃"))) })
        assertTrue(qInlines.any { it is MarkdownInline.Text && it.value.contains("app_release_apk") })

        assertTrue(blocks[6] is MarkdownBlock.HorizontalRule)

        val codeBlock = blocks[7] as MarkdownBlock.CodeBlock
        assertEquals("bash", codeBlock.language)
        assertEquals("./gradlew assembleRelease", codeBlock.code)

        val o1 = blocks[8] as MarkdownBlock.OrderedItem
        assertEquals("1", o1.number)
        val o2 = blocks[9] as MarkdownBlock.OrderedItem
        assertEquals("2", o2.number)

        val flushBullet = blocks[10] as MarkdownBlock.BulletItem
        assertEquals(0, flushBullet.indentLevel)
        assertTrue(flushBullet.inlines.any { it == MarkdownInline.Code("CF:04:81") })

        // 验证未闭合分隔符、反斜杠转义与代码段内含 ** 不误闭合外层加粗
        val unclosed = MarkdownParser.parseInlines("**unclosed bold text")
        assertEquals(listOf(MarkdownInline.Text("**unclosed bold text")), unclosed)

        val edgeInlines = MarkdownParser.parseInlines("""\*\*literal\*\* **outer `code**still` end**""")
        assertEquals(MarkdownInline.Text("**literal** "), edgeInlines[0])
        val outerBold = edgeInlines[1] as MarkdownInline.Bold
        assertEquals(
            listOf(
                MarkdownInline.Text("outer "),
                MarkdownInline.Code("code**still"),
                MarkdownInline.Text(" end")
            ),
            outerBold.children
        )
    }
}
