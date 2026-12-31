package io.github.genzju.tronalarm.ui.theme

import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationInstance
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.LocalRippleTheme
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material.ripple.RippleTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.unit.dp
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.model.AppThemeMode

val ZjuBlue = Color(0xFF003F88)
val ZjuBlueLight = Color(0xFF1D63B8)
val AlarmCrimson = Color(0xFFD62828)
val SuccessGreen = Color(0xFF1B8A5A)

// 顶部状态卡片与底部导航栏完全统一的中性冷灰底色
val UnifiedBarGrayLight = Color(0xFFEAECEF)
val UnifiedBarGrayDark = Color(0xFF1F242E)

/**
 * 全局四档圆角规范：
 * - Modal (20.dp)：全应用弹窗与悬浮卡片
 * - Card (16.dp)：全部一级功能卡片（含总开关卡、常规卡、历史记录卡、紧急面板卡）
 * - SubCard (12.dp)：一级卡片内部嵌套分组块、列表行与分段容器
 * - Chip (8.dp)：状态徽章、权限标签、单选胶囊与快捷小按钮
 */
object AppShapes {
    val Modal = RoundedCornerShape(20.dp)
    val Card = RoundedCornerShape(16.dp)
    val SubCard = RoundedCornerShape(12.dp)
    val Chip = RoundedCornerShape(8.dp)
    val PillButton = RoundedCornerShape(10.dp)
}

/**
 * 全局统一排版密度与间距标尺（4dp 基准网格）：
 * - PageHorizontal (16.dp) / PageVertical (12.dp)：三个主 Tab 及独立页统一外边距
 * - CardGap (12.dp)：所有一级卡片与模块之间统一纵向间距
 * - CardPadding (16.dp)：常规一级卡片与可折叠卡片统一内边距
 * - CompactCardPadding (16.dp x 12.dp)：轻量列表型一级卡片（如历史记录项）内边距
 * - EmptyCardPadding (16.dp x 20.dp)：空状态占位卡片统一内边距
 * - CollapsibleContentTop (10.dp)：可折叠卡片展开后标题与首段内容的统一光学顶距
 * - SectionDividerGap (10.dp) / SubCardDividerGap (8.dp)：分隔线上下对称留白
 * - SubCardPadding (12.dp) / SubCardItemGap (8.dp)：二级分组容器统一内边距与条目间距
 * - ItemGap (8.dp) / CompactGap (6.dp) / TightGap (4.dp)：元素级微间距三档
 * - SwitchRowVertical (6.dp) / SwitchRowSingleLineVertical (4.dp)：开关行统一纵向呼吸感
 */
object AppSpacing {
    val PageHorizontal = 16.dp
    val PageVertical = 12.dp
    val PageContentPadding = PaddingValues(horizontal = PageHorizontal, vertical = PageVertical)

    val CardGap = 12.dp
    val CardPadding = 16.dp
    val CardContentPadding = PaddingValues(CardPadding)
    val CompactCardPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    val EmptyCardPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp)

    val CollapsibleContentTop = 10.dp
    val SectionDividerGap = 10.dp
    val SubCardDividerGap = 8.dp

    val SubCardPadding = 12.dp
    val SubCardItemGap = 8.dp

    val ItemGap = 8.dp
    val CompactGap = 6.dp
    val TightGap = 4.dp

    val SwitchRowVertical = 6.dp
    val SwitchRowSingleLineVertical = 4.dp
}

private val MaterialAppShapes = Shapes(
    extraSmall = AppShapes.Chip,
    small = AppShapes.Chip,
    medium = AppShapes.SubCard,
    large = AppShapes.Card,
    extraLarge = AppShapes.Modal
)

/**
 * 随深浅色自动切换的统一语义状态色板（成功绿 / 警告琥珀 / 危险红 / 中性灰）
 */
@Immutable
data class SemanticStatusTone(
    val fg: Color,
    val bg: Color,
    val border: Color,
    val dot: Color
)

@Immutable
data class AppStatusPalette(
    val success: SemanticStatusTone,
    val warning: SemanticStatusTone,
    val danger: SemanticStatusTone,
    val neutral: SemanticStatusTone
)

private val LightStatusPalette = AppStatusPalette(
    success = SemanticStatusTone(
        fg = Color(0xFF166534),
        bg = SuccessGreen.copy(alpha = 0.14f),
        border = SuccessGreen.copy(alpha = 0.45f),
        dot = SuccessGreen
    ),
    warning = SemanticStatusTone(
        fg = Color(0xFF9A5B00),
        bg = Color(0xFFFFB300).copy(alpha = 0.18f),
        border = Color(0xFFD98200).copy(alpha = 0.50f),
        dot = Color(0xFFF5A623)
    ),
    danger = SemanticStatusTone(
        fg = AlarmCrimson,
        bg = AlarmCrimson.copy(alpha = 0.13f),
        border = AlarmCrimson.copy(alpha = 0.55f),
        dot = AlarmCrimson
    ),
    neutral = SemanticStatusTone(
        fg = Color(0xFF4A505C),
        bg = Color(0xFFE4E7EC),
        border = Color(0xFFCBD2DC),
        dot = Color(0xFF9E9E9E)
    )
)

private val DarkStatusPalette = AppStatusPalette(
    success = SemanticStatusTone(
        fg = Color(0xFF74DC9E),
        bg = SuccessGreen.copy(alpha = 0.20f),
        border = Color(0xFF74DC9E).copy(alpha = 0.45f),
        dot = SuccessGreen
    ),
    warning = SemanticStatusTone(
        fg = Color(0xFFFFD54F),
        bg = Color(0xFFFFB300).copy(alpha = 0.20f),
        border = Color(0xFFFFD54F).copy(alpha = 0.50f),
        dot = Color(0xFFF5A623)
    ),
    danger = SemanticStatusTone(
        fg = Color(0xFFFF8A80),
        bg = AlarmCrimson.copy(alpha = 0.18f),
        border = Color(0xFFFF8A80).copy(alpha = 0.55f),
        dot = AlarmCrimson
    ),
    neutral = SemanticStatusTone(
        fg = Color(0xFFA5ADBC),
        bg = Color(0xFF252B37),
        border = Color(0xFF363E4E),
        dot = Color(0xFF9E9E9E)
    )
)

val LocalAppDarkTheme = staticCompositionLocalOf { false }
val LocalAppAnimationMode = staticCompositionLocalOf { AppAnimationMode.MICRO_FADE }
val LocalAppStatusPalette = staticCompositionLocalOf { LightStatusPalette }

// 三级中性冷灰表面色阶：Background -> Surface (一级卡片，零紫偏色 surfaceTint) -> SubCardSurface (二级内嵌容器)
private val LightColors = lightColorScheme(
    primary = ZjuBlue,
    onPrimary = Color.White,
    primaryContainer = UnifiedBarGrayLight,
    onPrimaryContainer = Color(0xFF171A21),
    secondary = ZjuBlueLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE5F4),
    onSecondaryContainer = Color(0xFF0E2A4D),
    tertiary = AlarmCrimson,
    background = Color(0xFFF4F6F9),
    surface = Color(0xFFFFFFFF),
    surfaceTint = Color.Transparent,
    surfaceVariant = Color(0xFFF0F2F6),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = UnifiedBarGrayLight,
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE7EAF0),
    onSurface = Color(0xFF171A21),
    onSurfaceVariant = Color(0xFF4B5260),
    outline = Color(0xFF757D8C),
    outlineVariant = Color(0xFFD5DAE2),
    error = AlarmCrimson
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AB8FF),
    onPrimary = Color(0xFF002D64),
    primaryContainer = UnifiedBarGrayDark,
    onPrimaryContainer = Color(0xFFE6E9F0),
    secondary = Color(0xFFB5C8E8),
    secondaryContainer = Color(0xFF2A3548),
    onSecondaryContainer = Color(0xFFDCE6F7),
    tertiary = Color(0xFFFF8A80),
    background = Color(0xFF101319),
    surface = Color(0xFF181C24),
    surfaceTint = Color.Transparent,
    surfaceVariant = Color(0xFF212632),
    surfaceContainerLowest = Color(0xFF13171E),
    surfaceContainerLow = Color(0xFF181C24),
    surfaceContainer = UnifiedBarGrayDark,
    surfaceContainerHigh = Color(0xFF1D222C),
    surfaceContainerHighest = Color(0xFF252B37),
    onSurface = Color(0xFFE6E9F0),
    onSurfaceVariant = Color(0xFFA2AAB9),
    outline = Color(0xFF6E7787),
    outlineVariant = Color(0xFF2B313E),
    error = Color(0xFFFF8A80)
)

@Composable
fun resolveDarkTheme(themeMode: AppThemeMode): Boolean = when (themeMode) {
    AppThemeMode.LIGHT -> false
    AppThemeMode.DARK -> true
    AppThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun unifiedBarGrayColor(darkTheme: Boolean = LocalAppDarkTheme.current): Color {
    return if (darkTheme) UnifiedBarGrayDark else UnifiedBarGrayLight
}

@Composable
fun appSubCardColor(darkTheme: Boolean = LocalAppDarkTheme.current): Color {
    return if (darkTheme) Color(0xFF212632) else Color(0xFFF2F4F8)
}

@Composable
fun appSubtleBorderColor(darkTheme: Boolean = LocalAppDarkTheme.current): Color {
    return if (darkTheme) Color.White.copy(alpha = 0.08f) else Color(0xFF171A21).copy(alpha = 0.08f)
}

@Composable
fun appDividerColor(darkTheme: Boolean = LocalAppDarkTheme.current): Color {
    return if (darkTheme) Color.White.copy(alpha = 0.08f) else Color(0xFF171A21).copy(alpha = 0.08f)
}

@Composable
fun appStatusColors(): AppStatusPalette = LocalAppStatusPalette.current

private object NoIndicationInstance : IndicationInstance {
    override fun ContentDrawScope.drawIndication() {
        drawContent()
    }
}

private object NoIndication : Indication {
    @Composable
    override fun rememberUpdatedInstance(interactionSource: InteractionSource): IndicationInstance {
        return NoIndicationInstance
    }
}

private object NoRippleTheme : RippleTheme {
    private val zeroAlpha = RippleAlpha(0f, 0f, 0f, 0f)

    @Composable
    override fun defaultColor(): Color = Color.Transparent

    @Composable
    override fun rippleAlpha(): RippleAlpha = zeroAlpha
}

@Composable
fun ZjuAlarmTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    animationMode: AppAnimationMode = AppAnimationMode.MICRO_FADE,
    darkTheme: Boolean = resolveDarkTheme(themeMode),
    content: @Composable () -> Unit
) {
    val statusPalette = if (darkTheme) DarkStatusPalette else LightStatusPalette
    CompositionLocalProvider(
        LocalAppDarkTheme provides darkTheme,
        LocalAppAnimationMode provides animationMode,
        LocalAppStatusPalette provides statusPalette
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            shapes = MaterialAppShapes
        ) {
            // 统一屏蔽按压时显示的矩形/圆形触控高亮框，全应用改由按压回弹微缩动效反馈按压项
            CompositionLocalProvider(
                LocalIndication provides NoIndication,
                LocalRippleTheme provides NoRippleTheme,
                content = content
            )
        }
    }
}
