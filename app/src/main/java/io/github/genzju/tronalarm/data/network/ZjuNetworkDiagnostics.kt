package io.github.genzju.tronalarm.data.network

import io.github.genzju.tronalarm.data.model.NetworkConnectivityReport
import io.github.genzju.tronalarm.data.model.NetworkProbeItem
import io.github.genzju.tronalarm.data.model.NetworkProbeStatus
import io.github.genzju.tronalarm.data.model.ZjuAcademicCalendarConfig
import io.github.genzju.tronalarm.data.model.ZjuAcademicTermInfo
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 当前网络环境连通性诊断：并发探测学在浙大、统一身份认证、智云课堂、教务/研究生院课表、浙大校历调休、实时中继与高德服务（9 站点），返回分项状态与耗时
 */
internal suspend fun ZjuTronAlarmClient.runNetworkConnectivityTestImpl(
    networkTransportLabel: String
): NetworkConnectivityReport = withContext(Dispatchers.IO) {
    val probeClient = netDiagClient
    val noRedirectProbeClient = netDiagNoRedirectClient
    val noCookieNoRedirectClient = noRedirectProbeClient.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .build()
    val hasLoggedInAccount = store.hasCredentialsOrCookies()
    val base = baseUrl()
    val coursesHost = base.toHttpUrlOrNull()?.host ?: "courses.zju.edu.cn"

    val items = coroutineScope {
        val coursesDeferred = async(Dispatchers.IO) {
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url("$base/api/todos?no-intercept=true")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .header("Accept", "application/json")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .get()
                    .build()
                probeClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    val body = resp.body?.string().orEmpty().trimStart()
                    val probe = ZjuTronAlarmClient.classifySessionProbeHttp(
                        httpCode = resp.code,
                        finalHost = resp.request.url.host,
                        contentType = resp.header("Content-Type").orEmpty(),
                        bodyTrimmed = body
                    )
                    when (probe) {
                        ZjuTronAlarmClient.SessionProbeResult.ALIVE -> NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_COURSES,
                            name = "学在浙大核心接口",
                            host = coursesHost,
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "连通正常，当前账号会话在线有效"
                        )
                        ZjuTronAlarmClient.SessionProbeResult.EXPIRED -> if (hasLoggedInAccount) {
                            NetworkProbeItem(
                                id = NetworkConnectivityReport.ID_COURSES,
                                name = "学在浙大核心接口",
                                host = coursesHost,
                                status = NetworkProbeStatus.WARN,
                                latencyMs = ms,
                                detail = "网络可达，但当前账号会话已过期（建议重新登录）"
                            )
                        } else {
                            NetworkProbeItem(
                                id = NetworkConnectivityReport.ID_COURSES,
                                name = "学在浙大核心接口",
                                host = coursesHost,
                                status = NetworkProbeStatus.OK,
                                latencyMs = ms,
                                detail = "网络连通正常（尚未登录账号）"
                            )
                        }
                        ZjuTronAlarmClient.SessionProbeResult.NETWORK_ERROR -> NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_COURSES,
                            name = "学在浙大核心接口",
                            host = coursesHost,
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = if (resp.code == 429) {
                                "服务器可达，但当前触发限流 (HTTP 429)"
                            } else {
                                "学在浙大服务端暂时异常 (HTTP ${resp.code})"
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_COURSES,
                    name = "学在浙大核心接口",
                    host = coursesHost,
                    status = NetworkProbeStatus.FAIL,
                    latencyMs = ms,
                    detail = "连接失败：${e.message?.take(48) ?: e.javaClass.simpleName}"
                )
            }
        }

        val zjuamDeferred = async(Dispatchers.IO) {
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url(ZjuTronAlarmClient.ZJU_CAS_PUBKEY_URL)
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .header("Accept", "application/json")
                    .get()
                    .build()
                probeClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    val body = resp.body?.string().orEmpty()
                    val validKey = resp.isSuccessful && body.contains("modulus") && body.contains("exponent")
                    if (validKey) {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_ZJUAM,
                            name = "浙大统一身份认证",
                            host = "zjuam.zju.edu.cn",
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "通行证直连登录与自动续期接口正常"
                        )
                    } else {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_ZJUAM,
                            name = "浙大统一身份认证",
                            host = "zjuam.zju.edu.cn",
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "接口响应异常 (HTTP ${resp.code})"
                        )
                    }
                }
            } catch (e: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_ZJUAM,
                    name = "浙大统一身份认证",
                    host = "zjuam.zju.edu.cn",
                    status = NetworkProbeStatus.FAIL,
                    latencyMs = ms,
                    detail = "连接失败：${e.message?.take(48) ?: e.javaClass.simpleName}"
                )
            }
        }

        val zhiyunDeferred = async(Dispatchers.IO) {
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url("https://classroom.zju.edu.cn/")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .get()
                    .build()
                noRedirectProbeClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (resp.code in 200..399) {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_ZHIYUN,
                            name = "智云课堂网页服务",
                            host = "classroom.zju.edu.cn",
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "一键跳转智云课堂网页端可用"
                        )
                    } else {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_ZHIYUN,
                            name = "智云课堂网页服务",
                            host = "classroom.zju.edu.cn",
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "服务端返回 HTTP ${resp.code}"
                        )
                    }
                }
            } catch (e: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_ZHIYUN,
                    name = "智云课堂网页服务",
                    host = "classroom.zju.edu.cn",
                    status = NetworkProbeStatus.FAIL,
                    latencyMs = ms,
                    detail = "暂不可达：${e.message?.take(48) ?: e.javaClass.simpleName}"
                )
            }
        }

        val zhiyunApiDeferred = async(Dispatchers.IO) {
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url("https://yjapi.cmc.zju.edu.cn/")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .get()
                    .build()
                noRedirectProbeClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (resp.code in 200..499) {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_ZHIYUN_API,
                            name = "智云课堂课表接口",
                            host = "yjapi.cmc.zju.edu.cn",
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "直播课次精准匹配与智云兜底课表可达"
                        )
                    } else {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_ZHIYUN_API,
                            name = "智云课堂课表接口",
                            host = "yjapi.cmc.zju.edu.cn",
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "服务端返回 HTTP ${resp.code}"
                        )
                    }
                }
            } catch (e: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_ZHIYUN_API,
                    name = "智云课堂课表接口",
                    host = "yjapi.cmc.zju.edu.cn",
                    status = NetworkProbeStatus.WARN,
                    latencyMs = ms,
                    detail = "暂不可达：${e.message?.take(44) ?: e.javaClass.simpleName}"
                )
            }
        }

        val zdbkDeferred = async(Dispatchers.IO) {
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url("https://zdbk.zju.edu.cn/jwglxt/xtgl/login_slogin.html")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .get()
                    .build()
                noRedirectProbeClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (resp.code in 200..399) {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_ZDBK,
                            name = "本科教务网课表",
                            host = "zdbk.zju.edu.cn",
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "教务网直连可达，可读取本学期课表"
                        )
                    } else {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_ZDBK,
                            name = "本科教务网课表",
                            host = "zdbk.zju.edu.cn",
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "返回 HTTP ${resp.code}（校外可能需连接浙大 VPN）"
                        )
                    }
                }
            } catch (_: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_ZDBK,
                    name = "本科教务网课表",
                    host = "zdbk.zju.edu.cn",
                    status = NetworkProbeStatus.WARN,
                    latencyMs = ms,
                    detail = "教务网不可达（校外需连浙大 VPN；签到守护不受影响）"
                )
            }
        }

        val yjsyDeferred = async(Dispatchers.IO) {
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url("https://yjsy.zju.edu.cn/")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .get()
                    .build()
                noRedirectProbeClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (resp.code in 200..399) {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_YJSY,
                            name = "研究生院课表服务",
                            host = "yjsy.zju.edu.cn",
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "研究生本学期课表读取服务可达"
                        )
                    } else {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_YJSY,
                            name = "研究生院课表服务",
                            host = "yjsy.zju.edu.cn",
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "返回 HTTP ${resp.code}（校外可能需连接浙大 VPN）"
                        )
                    }
                }
            } catch (_: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_YJSY,
                    name = "研究生院课表服务",
                    host = "yjsy.zju.edu.cn",
                    status = NetworkProbeStatus.WARN,
                    latencyMs = ms,
                    detail = "研究生院不可达（非研究生或校外未连 VPN 可忽略）"
                )
            }
        }

        val calendarDeferred = async(Dispatchers.IO) {
            val term = ZjuAcademicTermInfo.currentForDate(LocalDate.now(ZjuTronAlarmClient.SHANGHAI_ZONE))
            val calUrl = ZjuAcademicCalendarConfig.buildCalendarUrl(term.semesterId)
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url(calUrl)
                    .header("Accept", "application/json")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .get()
                    .build()
                noCookieNoRedirectClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    val body = if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                    val validJson = resp.isSuccessful &&
                        ZjuAcademicCalendarConfig.parseCelechronJson(term.semesterId, body) != null
                    when {
                        validJson -> NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_CALENDAR,
                            name = "浙大校历调休服务",
                            host = "calendar.celechron.top",
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "${term.semesterId} 校历与节假日调休数据正常可用"
                        )
                        resp.code == 404 -> NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_CALENDAR,
                            name = "浙大校历调休服务",
                            host = "calendar.celechron.top",
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "站点可达，但 ${term.semesterId} 校历暂未发布 (HTTP 404)"
                        )
                        else -> NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_CALENDAR,
                            name = "浙大校历调休服务",
                            host = "calendar.celechron.top",
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "校历响应异常 (HTTP ${resp.code}，将沿用本地缓存)"
                        )
                    }
                }
            } catch (e: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_CALENDAR,
                    name = "浙大校历调休服务",
                    host = "calendar.celechron.top",
                    status = NetworkProbeStatus.WARN,
                    latencyMs = ms,
                    detail = "暂不可达：${e.message?.take(42) ?: e.javaClass.simpleName}"
                )
            }
        }

        val relayDeferred = async(Dispatchers.IO) {
            val cfg = store.configFlow.value
            val relayUrl = cfg.effectiveQrRelayUrl()
            val relayHost = cfg.effectiveQrRelayHost()
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url(relayUrl)
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .get()
                    .build()
                noRedirectProbeClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (resp.code in 200..399) {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_RELAY,
                            name = "二维码实时中继",
                            host = relayHost,
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "实时中继分享与观看房间服务正常"
                        )
                    } else {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_RELAY,
                            name = "二维码实时中继",
                            host = relayHost,
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "中继站返回 HTTP ${resp.code}"
                        )
                    }
                }
            } catch (_: javax.net.ssl.SSLException) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_RELAY,
                    name = "二维码实时中继",
                    host = relayHost,
                    status = NetworkProbeStatus.WARN,
                    latencyMs = ms,
                    detail = "站点可达，但 HTTPS 证书异常（中继页可手动放行）"
                )
            } catch (e: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_RELAY,
                    name = "二维码实时中继",
                    host = relayHost,
                    status = NetworkProbeStatus.WARN,
                    latencyMs = ms,
                    detail = "暂不可达：${e.message?.take(44) ?: e.javaClass.simpleName}"
                )
            }
        }

        val amapDeferred = async(Dispatchers.IO) {
            val startNs = System.nanoTime()
            try {
                val req = Request.Builder()
                    .url("https://restapi.amap.com/")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .head()
                    .build()
                noRedirectProbeClient.newCall(req).execute().use { resp ->
                    val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    if (resp.code in 200..499) {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_AMAP,
                            name = "高德地图开放平台服务",
                            host = "restapi.amap.com",
                            status = NetworkProbeStatus.OK,
                            latencyMs = ms,
                            detail = "高德 3D SDK 网关连通正常"
                        )
                    } else {
                        NetworkProbeItem(
                            id = NetworkConnectivityReport.ID_AMAP,
                            name = "高德地图开放平台服务",
                            host = "restapi.amap.com",
                            status = NetworkProbeStatus.WARN,
                            latencyMs = ms,
                            detail = "高德网关返回 HTTP ${resp.code}"
                        )
                    }
                }
            } catch (e: Exception) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                NetworkProbeItem(
                    id = NetworkConnectivityReport.ID_AMAP,
                    name = "高德地图开放平台服务",
                    host = "restapi.amap.com",
                    status = NetworkProbeStatus.WARN,
                    latencyMs = ms,
                    detail = "高德服务暂不可达：${e.message?.take(44) ?: e.javaClass.simpleName}"
                )
            }
        }

        listOf(
            coursesDeferred.await(),
            zjuamDeferred.await(),
            zhiyunDeferred.await(),
            zhiyunApiDeferred.await(),
            zdbkDeferred.await(),
            yjsyDeferred.await(),
            calendarDeferred.await(),
            relayDeferred.await(),
            amapDeferred.await()
        )
    }

    val checkedAt = LocalDateTime.now().format(DIAG_NET_CHECK_TIME_FMT)
    val report = NetworkConnectivityReport.summarize(
        networkTransportLabel = networkTransportLabel,
        checkedAtText = checkedAt,
        items = items
    )
    lastNetworkConnectivityReport = report
    DiagnosticLogBuffer.log(
        "NET_TEST",
        "网络[$networkTransportLabel] -> ${report.overallSummary} (" +
            items.joinToString(", ") { "${it.id}=${it.status}/${it.latencyMs}ms" } + ")"
    )
    report
}


private val DIAG_NET_CHECK_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
