package io.github.genzju.tronalarm.ui.theme

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import io.github.genzju.tronalarm.data.model.AppAnimationMode

/**
 * 全局统一动效算法、物理弹簧参数与零重组渲染组件（全部响应 LocalAppAnimationMode）：
 * - 采用 Material 3 Emphasized 贝塞尔减速度曲线（起手响应提速 2 倍、收尾丝滑无生硬急停）；
 * - 全部高频插值（按压缩放、箭头旋转、底部液态胶囊平移、扫描点呼吸）在 graphicsLayer / Draw 阶段读取 State<Float>，零重组 120Hz 渲染；
 * - 底部导航栏采用前导/尾随差速双弹簧算法，实现单胶囊跨栏快速拉伸平移与无缝收拢。
 */
object AppMotion {
    const val DURATION_FAST = 150
    const val DURATION_COLOR = 180
    const val DURATION_MODAL_IN = 190
    const val DURATION_MODAL_OUT = 135
    const val DURATION_SECTION_IN = 220
    const val DURATION_SECTION_OUT = 175
    const val DURATION_CAMERA_FLY = 260

    const val PRESS_SCALE_CARD = 0.978f
    const val PRESS_SCALE_BUTTON = 0.962f
    const val PRESS_SCALE_COMPACT = 0.93f

    // Material 3 Emphasized Decelerate（进场/展开/平移：首帧响应迅速，末段柔和落位）
    val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    // Material 3 Emphasized Accelerate（离场/收起：干脆利落不拖沓）
    val ExitEasing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

    fun colorSpec(
        mode: AppAnimationMode,
        durationMs: Int = DURATION_COLOR
    ): AnimationSpec<Color> =
        if (mode == AppAnimationMode.NONE) snap() else tween(durationMs, easing = StandardEasing)

    fun floatSpec(
        mode: AppAnimationMode,
        durationMs: Int = DURATION_SECTION_IN,
        delayMs: Int = 0
    ): FiniteAnimationSpec<Float> =
        if (mode == AppAnimationMode.NONE) {
            snap()
        } else {
            tween(durationMillis = durationMs, delayMillis = delayMs, easing = StandardEasing)
        }

    fun dpSpec(
        mode: AppAnimationMode,
        durationMs: Int = DURATION_SECTION_IN
    ): FiniteAnimationSpec<Dp> =
        if (mode == AppAnimationMode.NONE) snap() else tween(durationMs, easing = StandardEasing)

    fun intOffsetSpec(
        mode: AppAnimationMode,
        durationMs: Int = DURATION_SECTION_IN
    ): FiniteAnimationSpec<IntOffset> =
        if (mode == AppAnimationMode.NONE) snap() else tween(durationMs, easing = StandardEasing)

    /**
     * 单一连续流体按压弹簧（按下与抬手共享同一运动方程，保持 C1 速度/加速度连贯，杜绝顿挫）
     */
    fun pressBounceSpec(mode: AppAnimationMode): FiniteAnimationSpec<Float> =
        if (mode == AppAnimationMode.NONE) {
            snap()
        } else {
            spring(
                dampingRatio = 0.88f,
                stiffness = 520f
            )
        }

    /**
     * 底部栏液态胶囊「前导边」弹簧：先手快步探出，驱动胶囊行进中自然拉长
     */
    fun navPillLeadSpec(mode: AppAnimationMode): FiniteAnimationSpec<Float> =
        if (mode == AppAnimationMode.NONE) {
            snap()
        } else {
            spring(
                dampingRatio = 0.84f,
                stiffness = 680f
            )
        }

    /**
     * 底部栏液态胶囊「尾随边」弹簧：略后随行并迅速收拢，行进中与前导边形成流畅的弹性伸缩平移
     */
    fun navPillTrailSpec(mode: AppAnimationMode): FiniteAnimationSpec<Float> =
        if (mode == AppAnimationMode.NONE) {
            snap()
        } else {
            spring(
                dampingRatio = 0.88f,
                stiffness = 420f
            )
        }

    /**
     * 底部栏各 Tab 图标与标签宽度形变弹簧（与液态胶囊双弹簧节奏耦合对齐）
     */
    fun navTabMorphSpec(mode: AppAnimationMode): FiniteAnimationSpec<Float> =
        if (mode == AppAnimationMode.NONE) {
            snap()
        } else {
            spring(
                dampingRatio = 0.88f,
                stiffness = 540f
            )
        }

    /**
     * 响铃停止时的柔和阻尼回正弹簧
     */
    fun settleSpringSpec(mode: AppAnimationMode): FiniteAnimationSpec<Float> =
        if (mode == AppAnimationMode.NONE) {
            snap()
        } else {
            spring(
                dampingRatio = 0.62f,
                stiffness = 380f
            )
        }

    fun pulseSpec(durationMs: Int = 750): InfiniteRepeatableSpec<Float> =
        infiniteRepeatable(
            animation = tween(durationMillis = durationMs, easing = StandardEasing),
            repeatMode = RepeatMode.Reverse
        )

    fun tabPageTransform(mode: AppAnimationMode, forward: Boolean): ContentTransform {
        val (enter, exit) = when (mode) {
            AppAnimationMode.MICRO_FADE -> {
                val slideIn = slideInHorizontally(
                    animationSpec = tween(DURATION_SECTION_IN, easing = StandardEasing)
                ) { fullWidth -> if (forward) fullWidth / 12 else -fullWidth / 12 }
                val slideOut = slideOutHorizontally(
                    animationSpec = tween(155, easing = ExitEasing)
                ) { fullWidth -> if (forward) -fullWidth / 14 else fullWidth / 14 }
                (slideIn + fadeIn(tween(190, easing = StandardEasing))) to
                    (slideOut + fadeOut(tween(120, easing = ExitEasing)))
            }
            AppAnimationMode.SCALE_FADE -> {
                val inScale = if (forward) 0.94f else 1.04f
                val outScale = if (forward) 1.03f else 0.95f
                (scaleIn(tween(DURATION_SECTION_IN, easing = StandardEasing), initialScale = inScale) +
                    fadeIn(tween(190, easing = StandardEasing))) to
                    (scaleOut(tween(155, easing = ExitEasing), targetScale = outScale) +
                        fadeOut(tween(120, easing = ExitEasing)))
            }
            AppAnimationMode.BOTTOM_ONLY, AppAnimationMode.NONE ->
                EnterTransition.None to ExitTransition.None
        }
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = SizeTransform(clip = true) { _, _ -> snap() }
        )
    }

    fun sectionEnter(mode: AppAnimationMode): EnterTransition = when (mode) {
        AppAnimationMode.NONE -> EnterTransition.None
        AppAnimationMode.SCALE_FADE ->
            expandVertically(
                animationSpec = tween(durationMillis = DURATION_SECTION_IN, easing = StandardEasing),
                expandFrom = Alignment.Top
            ) + scaleIn(
                animationSpec = tween(durationMillis = DURATION_SECTION_IN, easing = StandardEasing),
                initialScale = 0.94f,
                transformOrigin = TransformOrigin(0.5f, 0f)
            ) + fadeIn(animationSpec = tween(durationMillis = DURATION_COLOR, easing = StandardEasing))
        AppAnimationMode.MICRO_FADE, AppAnimationMode.BOTTOM_ONLY ->
            expandVertically(
                animationSpec = tween(durationMillis = DURATION_SECTION_IN, easing = StandardEasing),
                expandFrom = Alignment.Top
            ) + fadeIn(animationSpec = tween(durationMillis = DURATION_COLOR, easing = StandardEasing))
    }

    fun sectionExit(mode: AppAnimationMode): ExitTransition = when (mode) {
        AppAnimationMode.NONE -> ExitTransition.None
        AppAnimationMode.SCALE_FADE ->
            shrinkVertically(
                animationSpec = tween(durationMillis = DURATION_SECTION_OUT, easing = ExitEasing),
                shrinkTowards = Alignment.Top
            ) + scaleOut(
                animationSpec = tween(durationMillis = 160, easing = ExitEasing),
                targetScale = 0.95f,
                transformOrigin = TransformOrigin(0.5f, 0f)
            ) + fadeOut(animationSpec = tween(durationMillis = 125, easing = ExitEasing))
        AppAnimationMode.MICRO_FADE, AppAnimationMode.BOTTOM_ONLY ->
            shrinkVertically(
                animationSpec = tween(durationMillis = DURATION_SECTION_OUT, easing = ExitEasing),
                shrinkTowards = Alignment.Top
            ) + fadeOut(animationSpec = tween(durationMillis = 125, easing = ExitEasing))
    }

    fun overlayEnter(mode: AppAnimationMode): EnterTransition = when (mode) {
        AppAnimationMode.NONE -> EnterTransition.None
        AppAnimationMode.SCALE_FADE ->
            scaleIn(tween(DURATION_MODAL_IN, easing = StandardEasing), initialScale = 0.92f) +
                fadeIn(tween(170, easing = StandardEasing))
        AppAnimationMode.MICRO_FADE, AppAnimationMode.BOTTOM_ONLY ->
            scaleIn(tween(DURATION_MODAL_IN, easing = StandardEasing), initialScale = 0.96f) +
                fadeIn(tween(170, easing = StandardEasing))
    }

    fun overlayExit(mode: AppAnimationMode): ExitTransition = when (mode) {
        AppAnimationMode.NONE -> ExitTransition.None
        else ->
            scaleOut(tween(DURATION_MODAL_OUT, easing = ExitEasing), targetScale = 0.96f) +
                fadeOut(tween(115, easing = ExitEasing))
    }

    /**
     * 首页暖黄权限自检卡首次弹出/收起动效（保留标志性弹性弹出质感，同时统一响应 NONE 模式瞬切）
     */
    fun highlightCardEnter(mode: AppAnimationMode): EnterTransition =
        if (mode == AppAnimationMode.NONE) {
            EnterTransition.None
        } else {
            expandVertically(
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                expandFrom = Alignment.Top
            ) + scaleIn(
                animationSpec = spring(
                    dampingRatio = 0.65f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                initialScale = 0.84f,
                transformOrigin = TransformOrigin(0.5f, 0.35f)
            ) + fadeIn(
                animationSpec = tween(durationMillis = DURATION_SECTION_IN, easing = StandardEasing)
            )
        }

    fun highlightCardExit(mode: AppAnimationMode): ExitTransition =
        if (mode == AppAnimationMode.NONE) {
            ExitTransition.None
        } else {
            shrinkVertically(
                animationSpec = tween(durationMillis = 190, easing = ExitEasing),
                shrinkTowards = Alignment.Top
            ) + scaleOut(
                animationSpec = tween(durationMillis = DURATION_SECTION_OUT, easing = ExitEasing),
                targetScale = 0.88f,
                transformOrigin = TransformOrigin(0.5f, 0.35f)
            ) + fadeOut(
                animationSpec = tween(durationMillis = 140, easing = ExitEasing)
            )
        }

    fun topBannerEnter(mode: AppAnimationMode): EnterTransition =
        if (mode == AppAnimationMode.NONE) {
            EnterTransition.None
        } else {
            slideInVertically(tween(190, easing = StandardEasing)) { -it } +
                fadeIn(tween(165, easing = StandardEasing))
        }

    fun topBannerExit(mode: AppAnimationMode): ExitTransition =
        if (mode == AppAnimationMode.NONE) {
            ExitTransition.None
        } else {
            slideOutVertically(tween(145, easing = ExitEasing)) { -it } +
                fadeOut(tween(115, easing = ExitEasing))
        }

    fun inlineStateTransform(mode: AppAnimationMode): ContentTransform {
        val (enter, exit) = when (mode) {
            AppAnimationMode.SCALE_FADE ->
                (scaleIn(tween(DURATION_FAST, easing = StandardEasing), initialScale = 0.90f) +
                    fadeIn(tween(140, easing = StandardEasing))) to
                    (scaleOut(tween(115, easing = ExitEasing), targetScale = 1.05f) +
                        fadeOut(tween(90, easing = ExitEasing)))
            AppAnimationMode.MICRO_FADE, AppAnimationMode.BOTTOM_ONLY ->
                (slideInVertically(tween(DURATION_FAST, easing = StandardEasing)) { it / 3 } +
                    fadeIn(tween(145, easing = StandardEasing))) to
                    (slideOutVertically(tween(110, easing = ExitEasing)) { -it / 3 } +
                        fadeOut(tween(90, easing = ExitEasing)))
            AppAnimationMode.NONE ->
                EnterTransition.None to ExitTransition.None
        }
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = SizeTransform(clip = false) { _, _ -> snap() }
        )
    }

    /**
     * 带平滑宽高过渡的内联状态切换（适用于居中 Row 内带左侧图标的标题，如闹钟静音切换时图标平滑居中位移）
     */
    fun smoothInlineTransform(mode: AppAnimationMode): ContentTransform {
        val base = inlineStateTransform(mode)
        return ContentTransform(
            targetContentEnter = base.targetContentEnter,
            initialContentExit = base.initialContentExit,
            sizeTransform = SizeTransform(clip = false) { _, _ ->
                if (mode == AppAnimationMode.NONE) snap() else tween(DURATION_SECTION_IN, easing = StandardEasing)
            }
        )
    }

    fun blockContentTransform(mode: AppAnimationMode): ContentTransform {
        val (enter, exit) = when (mode) {
            AppAnimationMode.SCALE_FADE ->
                (scaleIn(tween(210, easing = StandardEasing), initialScale = 0.95f) +
                    fadeIn(tween(185, easing = StandardEasing))) to
                    (scaleOut(tween(145, easing = ExitEasing), targetScale = 0.97f) +
                        fadeOut(tween(115, easing = ExitEasing)))
            AppAnimationMode.MICRO_FADE, AppAnimationMode.BOTTOM_ONLY ->
                (slideInVertically(tween(210, easing = StandardEasing)) { it / 10 } +
                    fadeIn(tween(185, easing = StandardEasing))) to
                    fadeOut(tween(115, easing = ExitEasing))
            AppAnimationMode.NONE ->
                EnterTransition.None to ExitTransition.None
        }
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = SizeTransform(clip = false) { _, _ ->
                if (mode == AppAnimationMode.NONE) snap() else tween(200, easing = StandardEasing)
            }
        )
    }

    /**
     * 单层统一模态内容切换（仅交叉淡入淡出 + 单一平滑尺寸过渡，杜绝弹窗外框与文字各自缩放造成割裂感）
     */
    fun modalContentTransform(mode: AppAnimationMode): ContentTransform {
        if (mode == AppAnimationMode.NONE) {
            return ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = ExitTransition.None,
                sizeTransform = SizeTransform(clip = true) { _, _ -> snap() }
            )
        }
        return ContentTransform(
            targetContentEnter = fadeIn(tween(durationMillis = 180, delayMillis = 40, easing = StandardEasing)),
            initialContentExit = fadeOut(tween(durationMillis = 100, easing = ExitEasing)),
            sizeTransform = SizeTransform(clip = true) { _, _ ->
                tween(durationMillis = DURATION_SECTION_IN, easing = StandardEasing)
            }
        )
    }

    /**
     * 行内操作栏切换（如「修改」↔「取消 / 确认」）：无裁剪平滑宽度过渡 + 连续交叉淡入淡出，避免边缘裁切或突兀跳变
     */
    fun actionToggleTransform(mode: AppAnimationMode): ContentTransform {
        if (mode == AppAnimationMode.NONE) {
            return ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = ExitTransition.None,
                sizeTransform = SizeTransform(clip = false) { _, _ -> snap() }
            )
        }
        return ContentTransform(
            targetContentEnter = fadeIn(tween(durationMillis = 170, delayMillis = 35, easing = StandardEasing)),
            initialContentExit = fadeOut(tween(durationMillis = 110, easing = ExitEasing)),
            sizeTransform = SizeTransform(clip = false) { _, _ ->
                tween(durationMillis = DURATION_SECTION_IN, easing = StandardEasing)
            }
        )
    }

    /**
     * 选项胶囊内前置勾选图标的水平展开/收起过渡
     */
    fun chipIconEnter(mode: AppAnimationMode): EnterTransition =
        if (mode == AppAnimationMode.NONE) {
            EnterTransition.None
        } else {
            expandHorizontally(
                animationSpec = tween(durationMillis = DURATION_COLOR, easing = StandardEasing),
                expandFrom = Alignment.Start
            ) + fadeIn(tween(durationMillis = DURATION_FAST, easing = StandardEasing))
        }

    fun chipIconExit(mode: AppAnimationMode): ExitTransition =
        if (mode == AppAnimationMode.NONE) {
            ExitTransition.None
        } else {
            shrinkHorizontally(
                animationSpec = tween(durationMillis = DURATION_FAST, easing = ExitEasing),
                shrinkTowards = Alignment.Start
            ) + fadeOut(tween(durationMillis = 100, easing = ExitEasing))
        }
}

/**
 * 0ms 零延迟单一信源触摸按压追踪器：
 * 彻底消除滚动容器内 clickable 默认 100ms 延迟以及轻点抬手后迟发 PressInteraction 导致的二次回弹抖动；
 * 滑动超过 touchSlop 或列表接管手势时立刻平滑复位，零干扰页面滚动。
 */
@Composable
fun Modifier.instantPressTracker(
    enabled: Boolean,
    pass: PointerEventPass = PointerEventPass.Main,
    requireUnconsumed: Boolean = true,
    onPressedChanged: (Boolean) -> Unit
): Modifier {
    val currentOnPressed by rememberUpdatedState(onPressedChanged)
    return this.pointerInput(enabled, pass, requireUnconsumed) {
        if (!enabled) {
            currentOnPressed(false)
            return@pointerInput
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = requireUnconsumed, pass = pass)
            currentOnPressed(true)
            val touchSlop = viewConfiguration.touchSlop
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        break
                    }
                    val movedDist = (change.position - down.position).getDistance()
                    if (movedDist > touchSlop || (change.position != change.previousPosition && change.isConsumed)) {
                        break
                    }
                }
            } finally {
                currentOnPressed(false)
            }
        }
    }
}

/**
 * 返回 State<Float> 而非拆包 Float，供 graphicsLayer / drawBehind 在渲染阶段零重组读取。
 */
@Composable
fun rememberPressBounceScaleState(
    pressed: Boolean,
    scaleDown: Float = AppMotion.PRESS_SCALE_BUTTON
): State<Float> {
    val mode = LocalAppAnimationMode.current
    return animateFloatAsState(
        targetValue = if (pressed) scaleDown else 1f,
        animationSpec = AppMotion.pressBounceSpec(mode),
        label = "pressBounceScale"
    )
}

/**
 * 叶节点交互组件按压缩放（Button / IconButton）：
 * 渲染阶段读取 State<Float> 零重组，单一 0ms Initial 通道触摸信源 + 连续流体弹簧。
 */
@Composable
fun Modifier.pressBounceScale(
    enabled: Boolean = true,
    scaleDown: Float = AppMotion.PRESS_SCALE_BUTTON,
    transformOrigin: TransformOrigin = TransformOrigin.Center
): Modifier {
    var touchPressed by remember(enabled) { mutableStateOf(false) }
    val scaleState = rememberPressBounceScaleState(pressed = enabled && touchPressed, scaleDown = scaleDown)
    return this
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
            this.transformOrigin = transformOrigin
        }
        .instantPressTracker(
            enabled = enabled,
            pass = PointerEventPass.Initial,
            requireUnconsumed = false,
            onPressedChanged = { touchPressed = it }
        )
}

/**
 * 容器型可点击元素统一按压回弹修饰符（卡片、开关行、芯片、账号行、课程行等）：
 * - 禁用矩形/圆形触控高亮框（indication = null）
 * - 渲染阶段读取 State<Float> 零重组；单一 0ms Main 通道未消费落点追踪，点击子按钮时父容器绝不误触发缩放
 */
@Composable
fun Modifier.pressBounceClickable(
    enabled: Boolean = true,
    scaleDown: Float = AppMotion.PRESS_SCALE_CARD,
    role: Role? = null,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    var touchPressed by remember(enabled) { mutableStateOf(false) }
    val scaleState = rememberPressBounceScaleState(pressed = enabled && touchPressed, scaleDown = scaleDown)
    return this
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick
        )
        .instantPressTracker(
            enabled = enabled,
            pass = PointerEventPass.Main,
            requireUnconsumed = true,
            onPressedChanged = { touchPressed = it }
        )
}

/**
 * 全局统一的展开/收起垂直区域容器
 */
@Composable
fun ExpandableSection(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val mode = LocalAppAnimationMode.current
    AnimatedVisibility(
        visible = expanded,
        enter = AppMotion.sectionEnter(mode),
        exit = AppMotion.sectionExit(mode),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

/**
 * 全局统一的折叠箭头旋转图标（graphicsLayer 阶段读取角度，零重组 120Hz 旋转）
 */
@Composable
fun AnimatedExpandChevron(
    expanded: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current
) {
    val mode = LocalAppAnimationMode.current
    val rotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AppMotion.floatSpec(mode, durationMs = AppMotion.DURATION_SECTION_IN),
        label = "expandChevronRotation"
    )
    Icon(
        imageVector = Icons.Default.ExpandMore,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.graphicsLayer { rotationZ = rotationState.value }
    )
}

/**
 * 全局统一的内联状态切换容器（按钮文案/计数/图标切换）
 */
@Composable
fun <T> AnimatedInlineState(
    targetState: T,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    smoothSize: Boolean = false,
    content: @Composable (T) -> Unit
) {
    val mode = LocalAppAnimationMode.current
    AnimatedContent(
        targetState = targetState,
        transitionSpec = {
            if (smoothSize) {
                AppMotion.smoothInlineTransform(mode)
            } else {
                AppMotion.inlineStateTransform(mode)
            }
        },
        contentAlignment = contentAlignment,
        modifier = modifier,
        label = "inlineStateTransition"
    ) { target ->
        content(target)
    }
}

/**
 * 全局统一的模态弹窗 / 悬浮卡片轻量入场动效（纯 GPU graphicsLayer 变换，零重排抖动、不干扰软键盘 Insets）
 */
@Composable
fun Modifier.modalEntranceEffect(): Modifier {
    val mode = LocalAppAnimationMode.current
    val progress = remember { Animatable(if (mode == AppAnimationMode.NONE) 1f else 0f) }
    LaunchedEffect(mode) {
        if (mode == AppAnimationMode.NONE) {
            progress.snapTo(1f)
        } else if (progress.value < 1f) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = AppMotion.DURATION_MODAL_IN,
                    easing = AppMotion.StandardEasing
                )
            )
        }
    }
    val initialScale = if (mode == AppAnimationMode.SCALE_FADE) 0.91f else 0.95f
    return this.graphicsLayer {
        val p = progress.value.coerceIn(0f, 1f)
        alpha = p
        val s = initialScale + (1f - initialScale) * p
        scaleX = s
        scaleY = s
    }
}
