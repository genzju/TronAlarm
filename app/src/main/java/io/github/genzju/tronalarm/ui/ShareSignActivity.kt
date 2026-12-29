package io.github.genzju.tronalarm.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.data.qr.QrImageDecoder
import io.github.genzju.tronalarm.ui.components.AppButton
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.ZjuAlarmTheme
import io.github.genzju.tronalarm.ui.theme.appStatusColors
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor
import io.github.genzju.tronalarm.ui.theme.modalEntranceEffect
import kotlinx.coroutines.CancellationException

/**
 * 微信 / 钉钉 / QQ 群图片或文本一键「分享到 -> TronAlarm」透明悬浮卡片：
 * 同学在群里发课堂二维码照片时，无需保存图片再打开 App，直接点击系统「分享」选本应用，
 * 0.5 秒内完成离线识码 -> 提取动态 data -> 提交签到 -> 自动停掉正在响的手机闹钟！
 */
class ShareSignActivity : ComponentActivity() {

    private sealed interface ShareSignUiState {
        data class Processing(val step: String) : ShareSignUiState
        data class Done(val success: Boolean, val courseTitle: String, val detail: String) : ShareSignUiState
    }

    private var activeIntentState = mutableStateOf<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        activeIntentState.value = intent
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        activeIntentState.value = intent
        val app = application as ZjuRollcallApp

        setContent {
            val config by app.prefsStore.configFlow.collectAsState()
            ZjuAlarmTheme(
                themeMode = config.themeMode,
                animationMode = config.animationMode
            ) {
                val incomingIntent by activeIntentState
                var uiState by remember {
                    mutableStateOf<ShareSignUiState>(ShareSignUiState.Processing("正在读取分享的二维码..."))
                }

                LaunchedEffect(incomingIntent) {
                    uiState = ShareSignUiState.Processing("正在读取分享的二维码...")
                    uiState = try {
                        processIncomingShareIntent(app, incomingIntent)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        ShareSignUiState.Done(false, "二维码解析", "处理分享内容异常：${e.message ?: "请重试"}")
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val statusPalette = appStatusColors()
                    val animMode = LocalAppAnimationMode.current
                    Card(
                        shape = AppShapes.Modal,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, appSubtleBorderColor()),
                        elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .modalEntranceEffect()
                    ) {
                        AnimatedContent(
                            targetState = uiState,
                            contentKey = { it is ShareSignUiState.Done },
                            transitionSpec = { AppMotion.modalContentTransform(animMode) },
                            label = "shareSignStateTransition"
                        ) { s ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                when (s) {
                                    is ShareSignUiState.Processing -> {
                                        CircularProgressIndicator(modifier = Modifier.size(44.dp))
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            text = "TronAlarm 极速代签",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = s.step,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    is ShareSignUiState.Done -> {
                                        Icon(
                                            imageVector = if (s.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                            contentDescription = null,
                                            tint = if (s.success) statusPalette.success.dot else statusPalette.danger.dot,
                                            modifier = Modifier.size(52.dp)
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            text = if (s.success) "二维码秒签成功！" else "二维码签到未成功",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "课程：${s.courseTitle}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = s.detail,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.height(20.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            AppButton(onClick = { finish() }) {
                                                Text("完成并返回")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun processIncomingShareIntent(
        app: ZjuRollcallApp,
        incoming: Intent?
    ): ShareSignUiState {
        val action = incoming?.action
        if (incoming == null || (action != Intent.ACTION_SEND && action != Intent.ACTION_VIEW)) {
            return ShareSignUiState.Done(false, "未知", "未收到有效的分享内容")
        }

        val mime = incoming.type.orEmpty()
        if (action == Intent.ACTION_VIEW || mime.startsWith("image/")) {
            val imageUri: Uri? = if (action == Intent.ACTION_VIEW) {
                incoming.data
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                incoming.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (imageUri == null) {
                return ShareSignUiState.Done(false, "未知", "未能获取分享的图片地址")
            }

            val decodedRes = QrImageDecoder.decodeFromUri(this, imageUri)
            val qrText = decodedRes.getOrElse {
                return ShareSignUiState.Done(false, "二维码解析", it.message ?: "未识别到二维码")
            }
            val (signRes, courseTitle) = app.orchestrator.signWithQrPayload(qrText)
            return ShareSignUiState.Done(signRes.success, courseTitle, signRes.message)
        }

        if (mime.startsWith("text/")) {
            val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
            if (sharedText.isEmpty()) {
                return ShareSignUiState.Done(false, "未知", "分享的文本为空")
            }
            val (signRes, courseTitle) = app.orchestrator.signWithQrPayload(sharedText)
            return ShareSignUiState.Done(signRes.success, courseTitle, signRes.message)
        }

        return ShareSignUiState.Done(false, "未知", "暂不支持该分享类型: $mime")
    }
}
