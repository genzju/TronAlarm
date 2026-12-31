package io.github.genzju.tronalarm.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.genzju.tronalarm.BuildConfig
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.ui.components.AppButton
import io.github.genzju.tronalarm.ui.components.AppIconButton
import io.github.genzju.tronalarm.ui.components.AppOutlinedButton
import io.github.genzju.tronalarm.ui.components.AppTonalButton
import io.github.genzju.tronalarm.ui.components.MarkdownNotesContent
import io.github.genzju.tronalarm.ui.theme.AnimatedExpandChevron
import io.github.genzju.tronalarm.ui.theme.AnimatedInlineState
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.AppSpacing
import io.github.genzju.tronalarm.ui.theme.ExpandableSection
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.appDividerColor
import io.github.genzju.tronalarm.ui.theme.appSubCardColor
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor
import io.github.genzju.tronalarm.ui.theme.instantPressTracker
import io.github.genzju.tronalarm.ui.theme.modalEntranceEffect
import io.github.genzju.tronalarm.ui.theme.pressBounceClickable
import io.github.genzju.tronalarm.ui.theme.rememberPressBounceScaleState
import io.github.genzju.tronalarm.util.AppCacheCleaner
import io.github.genzju.tronalarm.util.GithubReleaseInfo
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 关键锚点高亮/加粗的分档滑块：
 * - 标注锚点（如 5s/10s/20s/45s/120s 或 2.0min/5.0min/8.0min）在轨道上绘制更大且带高光环的圆点；
 * - 单击轨道时对高亮锚点附近应用磁吸吸附（更容易点中常用档位），按住左右拖动则保持全部刻度正常平滑步进；
 * - 下方锚点标签支持直接点击跳转，且在渲染层读取动画进度实现零重组丝滑滑动。
 */
@Composable
internal fun AnchorHighlightedStepSlider(
    selectedIndex: Int,
    totalTicks: Int,
    highlightAnchors: List<Pair<Int, String>>,
    highlightIndices: Set<Int> = highlightAnchors.map { it.first }.toSet(),
    anchorTapSnapRadius: Float = 2.0f,
    onIndexChange: (Int) -> Unit,
    onIndexCommit: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val maxIndex = (totalTicks - 1).coerceAtLeast(1)
    val clampedIndex = selectedIndex.coerceIn(0, maxIndex)
    val highlightIndexSet = highlightIndices
    val currentOnIndexChange by rememberUpdatedState(onIndexChange)
    val currentOnIndexCommit by rememberUpdatedState(onIndexCommit)
    val currentSelected by rememberUpdatedState(clampedIndex)
    val haptic = LocalHapticFeedback.current
    val animMode = LocalAppAnimationMode.current

    var isDragging by remember { mutableStateOf(false) }
    val targetFraction = clampedIndex.toFloat() / maxIndex.toFloat()
    val thumbFractionState = animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (isDragging || animMode == AppAnimationMode.NONE) {
            AppMotion.floatSpec(AppAnimationMode.NONE)
        } else {
            AppMotion.floatSpec(animMode, durationMs = 150)
        },
        label = "anchorSliderFraction"
    )
    val thumbScaleState = animateFloatAsState(
        targetValue = if (isDragging) 1.14f else 1f,
        animationSpec = AppMotion.pressBounceSpec(animMode),
        label = "anchorSliderThumbScale"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
    val subtleTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .pointerInput(maxIndex, highlightIndexSet, anchorTapSnapRadius) {
                    val insetPx = 10.dp.toPx()
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        var horizontalDrag = false
                        var draggedChanged = false
                        var lastEmitted = currentSelected

                        fun rawIndexForX(x: Float): Float {
                            val trackW = (size.width - insetPx * 2f).coerceAtLeast(1f)
                            return (((x - insetPx) / trackW).coerceIn(0f, 1f)) * maxIndex
                        }

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (!horizontalDrag && !change.isConsumed) {
                                        val rawIdx = rawIndexForX(change.position.x)
                                        val nearestAnchor = if (anchorTapSnapRadius > 0f) {
                                            highlightIndexSet.minByOrNull { abs(rawIdx - it) }
                                        } else {
                                            null
                                        }
                                        val targetIdx = if (nearestAnchor != null && abs(rawIdx - nearestAnchor) <= anchorTapSnapRadius) {
                                            nearestAnchor
                                        } else {
                                            rawIdx.roundToInt().coerceIn(0, maxIndex)
                                        }
                                        if (targetIdx != lastEmitted) {
                                            lastEmitted = targetIdx
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            currentOnIndexChange(targetIdx)
                                            currentOnIndexCommit?.invoke(targetIdx)
                                        }
                                        change.consume()
                                    }
                                    break
                                }

                                val dx = change.position.x - downPos.x
                                val dy = change.position.y - downPos.y
                                if (!horizontalDrag) {
                                    if (abs(dx) > touchSlop && abs(dx) >= abs(dy)) {
                                        horizontalDrag = true
                                        isDragging = true
                                    } else if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                                        break
                                    }
                                }

                                if (horizontalDrag) {
                                    change.consume()
                                    val draggedIdx = rawIndexForX(change.position.x).roundToInt().coerceIn(0, maxIndex)
                                    if (draggedIdx != lastEmitted) {
                                        lastEmitted = draggedIdx
                                        draggedChanged = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentOnIndexChange(draggedIdx)
                                    }
                                }
                            }
                        } finally {
                            isDragging = false
                            if (horizontalDrag && draggedChanged) {
                                currentOnIndexCommit?.invoke(lastEmitted)
                            }
                        }
                    }
                }
        ) {
            val insetPx = 10.dp.toPx()
            val centerY = size.height * 0.5f
            val trackStartX = insetPx
            val trackEndX = (size.width - insetPx).coerceAtLeast(trackStartX + 1f)
            val trackW = trackEndX - trackStartX
            val trackStroke = 4.dp.toPx()
            val curFrac = thumbFractionState.value.coerceIn(0f, 1f)
            val thumbX = trackStartX + trackW * curFrac

            // 背景轨道与激活轨道
            drawLine(
                color = inactiveTrackColor,
                start = Offset(trackStartX, centerY),
                end = Offset(trackEndX, centerY),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = primaryColor,
                start = Offset(trackStartX, centerY),
                end = Offset(thumbX, centerY),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round
            )

            // 常规刻度点 + 高亮/加粗关键锚点
            val regularDotRadius = if (totalTicks <= 10) 2.4.dp.toPx() else 1.6.dp.toPx()
            for (idx in 0..maxIndex) {
                val frac = idx.toFloat() / maxIndex.toFloat()
                val x = trackStartX + trackW * frac
                val isActiveSide = frac <= curFrac + 1e-4f
                if (idx in highlightIndexSet) {
                    val outerR = 4.6.dp.toPx()
                    val innerR = 2.4.dp.toPx()
                    drawCircle(
                        color = primaryColor,
                        radius = outerR,
                        center = Offset(x, centerY)
                    )
                    drawCircle(
                        color = if (isActiveSide) onPrimaryColor else surfaceColor,
                        radius = innerR,
                        center = Offset(x, centerY)
                    )
                } else {
                    drawCircle(
                        color = if (isActiveSide) onPrimaryColor.copy(alpha = 0.78f) else subtleTickColor,
                        radius = regularDotRadius,
                        center = Offset(x, centerY)
                    )
                }
            }

            // 滑块圆钮
            val thumbRadius = 8.5.dp.toPx() * thumbScaleState.value
            drawCircle(
                color = surfaceColor,
                radius = thumbRadius + 1.5.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
            drawCircle(
                color = primaryColor,
                radius = thumbRadius,
                center = Offset(thumbX, centerY)
            )
        }

        // 高亮锚点像素对齐可点击标签
        Layout(
            modifier = Modifier.fillMaxWidth(),
            content = {
                highlightAnchors.forEach { (anchorIdx, label) ->
                    val isSelectedAnchor = clampedIndex == anchorIdx
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelectedAnchor) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelectedAnchor) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .pressBounceClickable(
                                scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                onClick = {
                                    if (clampedIndex != anchorIdx) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentOnIndexChange(anchorIdx)
                                        currentOnIndexCommit?.invoke(anchorIdx)
                                    }
                                }
                            )
                            .padding(horizontal = 2.dp, vertical = 1.dp)
                    )
                }
            }
        ) { measurables, constraints ->
            val thumbInsetPx = 10.dp.roundToPx()
            val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val placeables = measurables.map { it.measure(childConstraints) }
            val totalWidth = constraints.maxWidth
            val totalHeight = placeables.maxOfOrNull { it.height } ?: 0
            val usableTrackWidth = (totalWidth - thumbInsetPx * 2).coerceAtLeast(0)

            layout(totalWidth, totalHeight) {
                placeables.forEachIndexed { index, placeable ->
                    val fraction = (highlightAnchors[index].first.toFloat() / maxIndex.toFloat()).coerceIn(0f, 1f)
                    val centerX = thumbInsetPx + (usableTrackWidth * fraction).roundToInt()
                    val maxX = (totalWidth - placeable.width).coerceAtLeast(0)
                    val x = (centerX - placeable.width / 2).coerceIn(0, maxX)
                    placeable.placeRelative(x = x, y = 0)
                }
            }
        }
    }
}

@Composable
internal fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    singleLineTitle: Boolean = false,
    verticalPadding: Dp = AppSpacing.SwitchRowVertical,
    onDisabledClick: (() -> Unit)? = null
) {
    val contentAlpha = if (enabled) 1f else 0.48f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressBounceClickable(
                enabled = enabled || onDisabledClick != null,
                scaleDown = AppMotion.PRESS_SCALE_CARD,
                onClick = {
                    if (enabled) {
                        onCheckedChange(!checked)
                    } else {
                        onDisabledClick?.invoke()
                    }
                }
            )
            .padding(vertical = verticalPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = if (singleLineTitle) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
                )
            }
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = { if (enabled) onCheckedChange(it) }
        )
    }
}

internal data class BottomNavTabSpec(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
internal fun AppBottomNavigationBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    containerColor: Color
) {
    val navAnimMode = LocalAppAnimationMode.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val pillColor = MaterialTheme.colorScheme.secondaryContainer

    // 全部采用 Material 标准核心图标库（未选中 Outlined 线框 ↔ 选中 Rounded 圆润填充）
    val items = remember {
        listOf(
            BottomNavTabSpec("签到守护", Icons.Rounded.CheckCircle, Icons.Outlined.CheckCircle),
            BottomNavTabSpec("浙大与定位", Icons.Rounded.LocationOn, Icons.Outlined.LocationOn),
            BottomNavTabSpec("闹钟设置", Icons.Rounded.Notifications, Icons.Outlined.Notifications)
        )
    }

    // 预计算每个 Tab 展开态与收起态的精确像素宽度（零二次布局测量，第 0 帧即锁定目标胶囊边界）
    val pillHeightPx = with(density) { 40.dp.toPx() }
    val iconPx = with(density) { 22.dp.toPx() }
    val iconGapPx = with(density) { 5.dp.toPx() }
    val horizontalInsetPx = with(density) { 12.dp.toPx() }
    val collapsedWidthPx = horizontalInsetPx * 2f + iconPx
    val expandedWidthsPx = remember(items, labelStyle, density) {
        items.map { item ->
            val labelW = textMeasurer.measure(
                text = item.label,
                style = labelStyle,
                maxLines = 1,
                softWrap = false
            ).size.width.toFloat()
            horizontalInsetPx * 2f + iconPx + iconGapPx + labelW + 2f
        }
    }

    var rowWidthPx by remember { mutableIntStateOf(0) }
    var pillInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(rowWidthPx) {
        if (rowWidthPx > 0 && !pillInitialized) {
            pillInitialized = true
        }
    }
    var lastTab by remember { mutableIntStateOf(selectedTab) }
    var movingRight by remember { mutableStateOf(true) }
    if (selectedTab != lastTab) {
        movingRight = selectedTab > lastTab
        lastTab = selectedTab
    }

    // 三等分固定锚点中心：选中胶囊围绕自身锚点中心对称展开，其余未选中图标纹丝不动、绝不被挤兑位移
    val safeSelected = selectedTab.coerceIn(0, items.lastIndex)
    val slotWidthF = if (rowWidthPx > 0) rowWidthPx.toFloat() / items.size else 0f
    val targetCenter = slotWidthF * (safeSelected + 0.5f)
    val targetExpW = expandedWidthsPx[safeSelected].coerceAtMost(rowWidthPx.toFloat().coerceAtLeast(1f))
    val targetPillLeft = (targetCenter - targetExpW * 0.5f)
        .coerceIn(0f, (rowWidthPx - targetExpW).coerceAtLeast(0f))
    val targetPillRight = targetPillLeft + targetExpW

    val effectiveAnimMode = if (pillInitialized) navAnimMode else AppAnimationMode.NONE
    // 单一共享液态胶囊：前导边与尾随边采用差速双弹簧，切换 Tab 时快速伸缩平移过去，永不消失重建
    val pillLeftState = animateFloatAsState(
        targetValue = targetPillLeft,
        animationSpec = if (movingRight) {
            AppMotion.navPillTrailSpec(effectiveAnimMode)
        } else {
            AppMotion.navPillLeadSpec(effectiveAnimMode)
        },
        label = "navPillLeft"
    )
    val pillRightState = animateFloatAsState(
        targetValue = targetPillRight,
        animationSpec = if (movingRight) {
            AppMotion.navPillLeadSpec(effectiveAnimMode)
        } else {
            AppMotion.navPillTrailSpec(effectiveAnimMode)
        },
        label = "navPillRight"
    )

    val tabMorphSpec = AppMotion.navTabMorphSpec(effectiveAnimMode)
    val tabProgressStates = items.indices.map { i ->
        animateFloatAsState(
            targetValue = if (safeSelected == i) 1f else 0f,
            animationSpec = tabMorphSpec,
            label = "navTabProgress_$i"
        )
    }
    val tabTouchPressed = remember { List(items.size) { mutableStateOf(false) } }
    val tabPressScaleStates = items.indices.map { i ->
        rememberPressBounceScaleState(
            pressed = tabTouchPressed[i].value,
            scaleDown = AppMotion.PRESS_SCALE_COMPACT
        )
    }

    Surface(
        color = containerColor,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            AppDivider()
            Layout(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(NavigationBarDefaults.windowInsets)
                    .height(58.dp)
                    .padding(horizontal = 8.dp)
                    .onSizeChanged { rowWidthPx = it.width }
                    .drawBehind {
                        if (rowWidthPx <= 0) return@drawBehind
                        val rawLeft = pillLeftState.value
                        val rawRight = pillRightState.value
                        val rawW = (rawRight - rawLeft).coerceAtLeast(pillHeightPx)
                        val targetW = expandedWidthsPx[safeSelected].coerceAtLeast(1f)
                        // 行进中横向拉长时伴随轻微面积守恒纵缩（~6%），落地自然还原，强化液态伸缩质感
                        val stretchFrac = ((rawW - targetW) / targetW).coerceIn(0f, 0.55f)
                        val activePressScale = tabPressScaleStates[safeSelected].value
                        val drawW = rawW * activePressScale
                        val drawH = pillHeightPx * (1f - 0.10f * stretchFrac) * activePressScale
                        val cx = (rawLeft + rawRight) * 0.5f
                        val cy = size.height * 0.5f
                        val radius = drawH * 0.5f
                        drawRoundRect(
                            color = pillColor,
                            topLeft = Offset(cx - drawW * 0.5f, cy - drawH * 0.5f),
                            size = Size(drawW, drawH),
                            cornerRadius = CornerRadius(radius, radius)
                        )
                    }
                    .selectableGroup(),
                content = {
                    // 触控热区层（0..n-1）：三等分铺满整条 58dp 高度与 100% 宽度，无触控死角
                    items.forEachIndexed { index, _ ->
                        val selected = safeSelected == index
                        val interactionSource = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .selectable(
                                    selected = selected,
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelectTab(index) }
                                )
                                .instantPressTracker(
                                    enabled = true,
                                    pass = PointerEventPass.Initial,
                                    requireUnconsumed = false,
                                    onPressedChanged = { tabTouchPressed[index].value = it }
                                )
                        )
                    }
                    // 视觉内容层（n..2n-1）：独立锁定在各自三等分固定中心，互不挤兑
                    items.forEachIndexed { index, item ->
                        val selected = safeSelected == index
                        val progressState = tabProgressStates[index]
                        val pressScaleState = tabPressScaleStates[index]
                        val contentTint by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = AppMotion.colorSpec(navAnimMode, durationMs = 175),
                            label = "bottomNavContentTint"
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val s = pressScaleState.value
                                    scaleX = s
                                    scaleY = s
                                }
                                .clip(CircleShape)
                                .padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Crossfade(
                                targetState = selected,
                                animationSpec = AppMotion.floatSpec(navAnimMode, durationMs = 150),
                                label = "bottomNavIconMorph"
                            ) { isSel ->
                                Icon(
                                    imageVector = if (isSel) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = contentTint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = item.label,
                                style = labelStyle,
                                color = contentTint,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.graphicsLayer {
                                    val p = progressState.value.coerceIn(0f, 1f)
                                    alpha = ((p - 0.12f) / 0.88f).coerceIn(0f, 1f)
                                    translationX = (1f - p) * -8f
                                }
                            )
                        }
                    }
                }
            ) { measurables, constraints ->
                val count = items.size
                val totalW = constraints.maxWidth
                val totalH = constraints.maxHeight
                val pillHInt = pillHeightPx.roundToInt().coerceAtMost(totalH)
                val colW = totalW.toFloat() / count

                val visWidths = IntArray(count) { i ->
                    val p = tabProgressStates[i].value.coerceIn(0f, 1f)
                    val maxW = expandedWidthsPx[i].coerceAtMost(totalW.toFloat().coerceAtLeast(1f))
                    (collapsedWidthPx + (maxW - collapsedWidthPx) * p)
                        .roundToInt()
                        .coerceAtLeast(1)
                }

                // 每个 Tab 始终围绕自身固定三等分中心展开/收起，未选中图标像素级静止不动
                val visLefts = IntArray(count) { i ->
                    val slotCx = colW * (i + 0.5f)
                    val maxLeft = (totalW - visWidths[i]).coerceAtLeast(0).toFloat()
                    (slotCx - visWidths[i] * 0.5f).coerceIn(0f, maxLeft).roundToInt()
                }

                // 各 Tab 触控热区按固定三等分铺满全部 58dp 高度与 100% 宽度
                val hitLefts = IntArray(count) { i -> (colW * i).roundToInt() }
                val hitRights = IntArray(count) { i ->
                    if (i == count - 1) totalW else (colW * (i + 1)).roundToInt()
                }

                val touchPlaceables = List(count) { i ->
                    val hw = (hitRights[i] - hitLefts[i]).coerceAtLeast(1)
                    measurables[i].measure(Constraints.fixed(width = hw, height = totalH))
                }
                val visualPlaceables = List(count) { i ->
                    measurables[count + i].measure(Constraints.fixed(width = visWidths[i], height = pillHInt))
                }

                layout(totalW, totalH) {
                    val visY = ((totalH - pillHInt) * 0.5f).roundToInt()
                    for (i in 0 until count) {
                        touchPlaceables[i].placeRelative(x = hitLefts[i], y = 0)
                    }
                    for (i in 0 until count) {
                        visualPlaceables[i].placeRelative(x = visLefts[i], y = visY)
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnimatedInlineButtonState(
    stateKey: String,
    content: @Composable (String) -> Unit
) = AnimatedInlineState(targetState = stateKey, content = content)

@Composable
internal fun AppCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentPadding: PaddingValues = AppSpacing.CardContentPadding,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = AppShapes.Card,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
internal fun AppDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        color = appDividerColor()
    )
}

@Composable
internal fun AppSectionDivider(
    verticalGap: Dp = AppSpacing.SectionDividerGap,
    modifier: Modifier = Modifier
) {
    AppDivider(modifier = modifier.padding(vertical = verticalGap))
}

@Composable
internal fun CollapsibleAppCard(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    collapsedSummary: (@Composable ColumnScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    expandedContent: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = AppShapes.Card,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (!expanded) {
                    Modifier.pressBounceClickable(
                        scaleDown = AppMotion.PRESS_SCALE_CARD,
                        onClick = onToggle
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppSpacing.CardPadding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (expanded) {
                            Modifier.pressBounceClickable(
                                scaleDown = AppMotion.PRESS_SCALE_CARD,
                                onClick = onToggle
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (collapsedSummary != null) {
                        ExpandableSection(expanded = !expanded) {
                            Column(
                                modifier = Modifier.padding(top = 2.dp),
                                content = collapsedSummary
                            )
                        }
                    }
                }
                AnimatedExpandChevron(
                    expanded = expanded,
                    contentDescription = if (expanded) "收起" else "展开"
                )
            }
            ExpandableSection(
                expanded = expanded,
                content = expandedContent
            )
        }
    }
}

@Composable
internal fun AppSelectChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 12.sp,
    horizontalPadding: Dp = 6.dp,
    verticalPadding: Dp = 8.dp,
    leadingIcon: (@Composable (tint: Color) -> Unit)? = null
) {
    val animMode = LocalAppAnimationMode.current
    val colorSpec = AppMotion.colorSpec(animMode)
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        animationSpec = colorSpec,
        label = "chipBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else appSubtleBorderColor(),
        animationSpec = colorSpec,
        label = "chipBorder"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        animationSpec = colorSpec,
        label = "chipFg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = colorSpec,
        label = "chipIconTint"
    )
    Surface(
        shape = AppShapes.PillButton,
        color = bgColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        modifier = modifier.pressBounceClickable(
            scaleDown = AppMotion.PRESS_SCALE_BUTTON,
            onClick = onClick
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                leadingIcon(iconTint)
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = label,
                fontSize = fontSize,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

internal class ImeFocusGuard {
    @Volatile
    var lastFocusGainUptimeMs: Long = 0L

    fun markFocusGained() {
        lastFocusGainUptimeMs = SystemClock.uptimeMillis()
    }
}

internal val LocalImeFocusGuard = compositionLocalOf<ImeFocusGuard?> { null }

@Composable
internal fun Modifier.trackImeFocusGain(): Modifier {
    val guard = LocalImeFocusGuard.current
    return this.onFocusChanged { state ->
        if (state.isFocused) {
            guard?.markFocusGained()
        }
    }
}

/**
 * 软键盘收起首帧零延迟自动消光标：
 * - 直接监听 Compose 原生 WindowInsets.ime 像素高度变化（不依赖子 View，绝不受 CONSUMED Insets 阻断）；
 * - 软键盘下落动画刚移动超过 12dp（第 1~2 帧，约 16ms）即刻清除焦点与闪烁光标，无需等待约 300ms 的键盘滑落动画结束；
 * - 仅当输入框在 540ms 内刚刚获得焦点（例如从学号数字键盘切换至系统安全密码键盘）时自动启用换盘保护窗口，兼顾瞬时响应与零闪退。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClearFocusOnImeDismissed(guard: ImeFocusGuard) {
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val imeVisible = WindowInsets.isImeVisible
    val shrinkThresholdPx = remember(density) { with(density) { 12.dp.roundToPx() }.coerceAtLeast(8) }

    var hadImeOpen by remember { mutableStateOf(false) }
    var peakImeBottomPx by remember { mutableIntStateOf(0) }
    var clearedForCurrentHide by remember { mutableStateOf(false) }

    LaunchedEffect(imeBottomPx) {
        if (imeBottomPx > 0) {
            if (!hadImeOpen) {
                hadImeOpen = true
                clearedForCurrentHide = false
                peakImeBottomPx = imeBottomPx
            } else if (imeBottomPx >= peakImeBottomPx) {
                peakImeBottomPx = imeBottomPx
                clearedForCurrentHide = false
            } else if (!clearedForCurrentHide && peakImeBottomPx - imeBottomPx >= shrinkThresholdPx) {
                val elapsed = SystemClock.uptimeMillis() - guard.lastFocusGainUptimeMs
                if (elapsed > 540L) {
                    clearedForCurrentHide = true
                    hadImeOpen = false
                    peakImeBottomPx = 0
                    focusManager.clearFocus()
                }
            }
        }
    }

    LaunchedEffect(imeVisible) {
        if (imeVisible) {
            hadImeOpen = true
            clearedForCurrentHide = false
        } else if (hadImeOpen && !clearedForCurrentHide) {
            val elapsed = SystemClock.uptimeMillis() - guard.lastFocusGainUptimeMs
            if (elapsed in 0L..540L) {
                delay((550L - elapsed).coerceIn(100L, 480L))
            }
            clearedForCurrentHide = true
            hadImeOpen = false
            peakImeBottomPx = 0
            focusManager.clearFocus()
        }
    }
}

/**
 * 从左到右按真实笔画顺序绘制的矢量打勾动效（用于学号格式校验通过提示）
 */
@Composable
internal fun AnimatedCheckTickIcon(
    visible: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val animMode = LocalAppAnimationMode.current
    val progressState = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = AppMotion.floatSpec(
            mode = animMode,
            durationMs = if (visible) 260 else 120
        ),
        label = "checkTickStrokeProgress"
    )
    val fullPath = remember { Path() }
    val segmentPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    Canvas(modifier = modifier) {
        val progress = progressState.value
        if (progress <= 0.005f) return@Canvas
        fullPath.reset()
        fullPath.moveTo(size.width * 0.16f, size.height * 0.53f)
        fullPath.lineTo(size.width * 0.40f, size.height * 0.76f)
        fullPath.lineTo(size.width * 0.85f, size.height * 0.26f)

        pathMeasure.setPath(fullPath, false)
        segmentPath.reset()
        pathMeasure.getSegment(
            startDistance = 0f,
            stopDistance = pathMeasure.length * progress.coerceIn(0f, 1f),
            destination = segmentPath,
            startWithMoveTo = true
        )
        drawPath(
            path = segmentPath,
            color = tint,
            style = Stroke(
                width = 2.2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

@Composable
internal fun AppModalDialog(
    title: String,
    onDismiss: () -> Unit,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogImeGuard = remember { ImeFocusGuard() }
        CompositionLocalProvider(LocalImeFocusGuard provides dialogImeGuard) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
        ClearFocusOnImeDismissed(guard = dialogImeGuard)
        Surface(
            shape = AppShapes.Modal,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, appSubtleBorderColor()),
            tonalElevation = 0.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .systemBarsPadding()
                .imePadding()
                .modalEntranceEffect()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.CardGap)
            ) {
                DialogHeaderWithClose(
                    title = title,
                    onDismiss = onDismiss
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.ItemGap),
                    content = content
                )
                if (actions != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        actions()
                    }
                }
            }
        }
        }
        }
    }
}

@Composable
internal fun DialogHeaderWithClose(
    title: String,
    onDismiss: () -> Unit,
    fontSize: TextUnit = 18.sp
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        AppIconButton(
            onClick = onDismiss,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "关闭",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
internal fun AboutAndPrivacyDialog(
    amapPrivacyAgreed: Boolean,
    onResetAmapPrivacy: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AppModalDialog(
        title = "关于与隐私",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. 应用基本信息
            Surface(
                shape = AppShapes.SubCard,
                color = appSubCardColor(),
                border = BorderStroke(1.dp, appSubtleBorderColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "TronAlarm",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "版本：v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "包名：io.github.genzju.tronalarm",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "开源协议：Apache License 2.0",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 2. 非官方独立工具免责声明
            Surface(
                shape = AppShapes.SubCard,
                color = appSubCardColor(),
                border = BorderStroke(1.dp, appSubtleBorderColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "非官方独立工具声明",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "本应用为个人独立开发并开源的学习辅助工具，与浙江大学官方、「学在浙大」及「智云课堂」无任何隶属、授权或合作关系。请合理使用并遵守学校教学秩序与课程考勤规定。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 3. 本地隐私保护与 13 项权限用途
            Surface(
                shape = AppShapes.SubCard,
                color = appSubCardColor(),
                border = BorderStroke(1.dp, appSubtleBorderColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "隐私保护与权限说明",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "· 零收集：不含任何第三方统计埋点或广告 SDK，不会向开发者或无关第三方上传学号、密码、课表或签到记录。\n" +
                            "· 本地加密：账号密码与登录会话采用 AndroidKeyStore 硬件密钥与 AES-256-GCM 仅存储于本机，删除账号或卸载后即清除。\n" +
                            "· 最小权限（13 项）：网络与网络状态（HTTPS 直连校园接口）、通知与全屏意图（点名/测试闹钟唤醒）、振动与唤醒锁、前台专用守护服务与开机自启、电池优化豁免、相机（扫码与中继分享）、精确/粗略位置（手动点击采集当前教室坐标）。全程无陀螺仪、无短信、无通讯录与外部存储权限。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 4. 第三方地图 SDK 披露（高德 3D 地图 SDK）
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
                        text = "第三方 SDK 披露：高德地图",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "本应用集成高德开放平台 Android 3D 地图 SDK（仅保留底图选点功能，后台定位与搜索服务已从清单剥离）。仅在您主动点击「采用地图选点坐标」并确认同意其隐私权政策后才会初始化加载地图瓦片；未使用地图选点时不会初始化或联网。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppOutlinedButton(
                            onClick = { onOpenUrl("https://lbs.amap.com/pages/privacy/") },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("高德隐私权政策", fontSize = 11.5.sp, maxLines = 1)
                        }
                        if (amapPrivacyAgreed) {
                            AppTonalButton(
                                onClick = onResetAmapPrivacy,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("撤回地图同意", fontSize = 11.5.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 5. 第三方开源组件与致谢
            Surface(
                shape = AppShapes.SubCard,
                color = appSubCardColor(),
                border = BorderStroke(1.dp, appSubtleBorderColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "第三方开源许可与致谢",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "· AndroidX / Jetpack Compose / Material3（Apache-2.0）\n" +
                            "· Kotlin Standard Library & Coroutines（Apache-2.0）\n" +
                            "· OkHttp 4 / Google Gson / ZXing Core（Apache-2.0）\n" +
                            "· 协议与生态参考：login-ZJU、ZJU-live-better、qrelay 等浙大与开源社区项目。完整版权声明详见仓库根目录 THIRD_PARTY_NOTICES.md 与 PRIVACY.md。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
internal fun UpdateAvailableDialog(
    release: GithubReleaseInfo,
    onDownloadApk: () -> Unit,
    onOpenReleasePage: () -> Unit,
    onOpenExternalLink: (String) -> Unit,
    onIgnoreVersion: () -> Unit,
    onDismiss: () -> Unit
) {
    val sizeText = remember(release.apkSizeBytes) {
        if (release.apkSizeBytes > 0L) AppCacheCleaner.formatBytes(release.apkSizeBytes) else ""
    }
    val dateText = remember(release.publishedAtIso) {
        release.publishedAtIso.take(10)
    }

    AppModalDialog(
        title = "发现新版本 ${release.tagName}",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = AppShapes.SubCard,
                color = appSubCardColor(),
                border = BorderStroke(1.dp, appSubtleBorderColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "当前版本 v${BuildConfig.VERSION_NAME}  ->  最新版本 ${release.tagName}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val metaParts = buildList {
                        if (dateText.isNotBlank()) add("发布日期：$dateText")
                        if (sizeText.isNotBlank()) add("安装包：$sizeText")
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (release.apkSha256.isNotBlank()) {
                        Text(
                            text = "SHA-256：${release.apkSha256.take(16)}...${release.apkSha256.takeLast(8)}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (release.bodyNotes.isNotBlank()) {
                Surface(
                    shape = AppShapes.SubCard,
                    color = appSubCardColor(),
                    border = BorderStroke(1.dp, appSubtleBorderColor()),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        MarkdownNotesContent(
                            markdown = release.bodyNotes,
                            onLinkClick = onOpenExternalLink
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppOutlinedButton(
                    onClick = onOpenReleasePage,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInBrowser,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Release 页", fontSize = 12.sp, maxLines = 1)
                }
                AppButton(
                    onClick = onDownloadApk,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (release.apkDownloadUrl.isNotBlank()) "下载 APK" else "前往下载",
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }

            AppOutlinedButton(
                onClick = onIgnoreVersion,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "暂不提醒此版本",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
