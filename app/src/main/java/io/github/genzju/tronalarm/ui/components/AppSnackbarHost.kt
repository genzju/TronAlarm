package io.github.genzju.tronalarm.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.appStatusColors
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor

/**
 * 全局统一的 Compose 原生提示栏（替代系统 Toast）：
 * - 统一圆角卡片、语义图标与边框色，深浅色主题自适应；
 * - 配合 showInstantMessage() 实现连续触发即时替换不排队。
 */
@Composable
fun AppSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
    ) { data ->
        val status = appStatusColors()
        val msg = data.visuals.message
        val isErr = msg.contains("失败") || msg.contains("异常") || msg.contains("无法") ||
            msg.contains("错误") || msg.contains("超时") || msg.contains("未能") ||
            msg.contains("已拦截")
        val isWarn = !isErr && (
            msg.contains("未读取") || msg.contains("未识别") || msg.contains("暂未检测") ||
                msg.contains("请先") || msg.contains("仅允许")
            )
        val isOk = !isErr && !isWarn && (
            msg.contains("成功") || msg.contains("已保存") || msg.contains("已读取") ||
                msg.contains("已释放") || msg.contains("已更新") || msg.contains("已采用") ||
                msg.contains("已将") || msg.contains("检测到") || msg.contains("已加载") ||
                msg.contains("巡检完成") || msg.contains("已跳转") || msg.contains("已打开") ||
                msg.contains("已复制")
            )
        val (iconVec, iconTint, borderTone) = when {
            isErr -> Triple(Icons.Default.ErrorOutline, status.danger.fg, status.danger.border)
            isWarn -> Triple(Icons.Default.WarningAmber, status.warning.fg, status.warning.border)
            isOk -> Triple(Icons.Default.CheckCircle, status.success.fg, status.success.border)
            else -> Triple(Icons.Default.Info, MaterialTheme.colorScheme.primary, appSubtleBorderColor())
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            shape = AppShapes.SubCard,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, borderTone),
            tonalElevation = 0.dp,
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = iconVec,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

suspend fun SnackbarHostState.showInstantMessage(
    message: String,
    duration: SnackbarDuration = SnackbarDuration.Short
) {
    currentSnackbarData?.dismiss()
    showSnackbar(message = message, duration = duration)
}
