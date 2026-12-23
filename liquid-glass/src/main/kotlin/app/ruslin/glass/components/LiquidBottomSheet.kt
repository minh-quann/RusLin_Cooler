package app.ruslin.glass.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.ruslin.glass.core.ContinuousRoundedRectangle
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.core.rememberGlassBackdrop
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance
import kotlinx.coroutines.launch
import kotlin.math.tanh

/**
 * Spring and Bézier motion curves aligned with Honor MagicOS 11 `HnBottomSheet`
 * (`ViewDragHelper` springs) and framework `Animation.Magic.Dialog` specs.
 */
object HonorSheetMotion {
    // Slide-up enter spring from HnBottomSheet ViewDragHelper (stiffness = 322.27, damping = 32.31)
    val EnterSpring = spring<Float>(
        dampingRatio = 0.90f,
        stiffness = 322.27f,
        visibilityThreshold = 0.0005f,
    )

    // Programmatic dismiss spring from HnBottomSheet ViewDragHelper (stiffness = 194.98, damping = 25.13)
    val ExitSpring = spring<Float>(
        dampingRatio = 0.90f,
        stiffness = 194.98f,
        visibilityThreshold = 0.0005f,
    )

    // Downward fling dismiss spring from HnBottomSheet ViewDragHelper (stiffness = 322.27, damping = 32.31)
    val FlingExitSpring = spring<Float>(
        dampingRatio = 0.90f,
        stiffness = 322.27f,
        visibilityThreshold = 0.0005f,
    )

    // Drag bounce-back spring from HnBottomSheet ANIMATE_TYPE_BOUNCE_BACK
    val BounceBackSpring = spring<Float>(
        dampingRatio = 0.90f,
        stiffness = 194.98f,
        visibilityThreshold = 0.5f,
    )

    // Center dialog exit curve matching framework dialog_exit.xml fast_out_slow_in (150ms)
    val CenterExitEasing = CubicBezierEasing(0.40f, 0.0f, 0.20f, 1.0f)
    val CenterExitSpec = tween<Float>(
        durationMillis = 150,
        easing = CenterExitEasing,
    )

    val ScrimEasing = CubicBezierEasing(0.20f, 0.0f, 0.20f, 1.0f)

    const val FLING_DISMISS_VELOCITY_PX: Float = 900f
}

/**
 * Computed per-frame visual transform for a [LiquidBottomSheet] container.
 */
internal data class BottomSheetFrameTransform(
    val translationY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val alpha: Float,
    val pivotY: Float,
)

/**
 * Computes normalized progress `[0, 1]` at drag release so dismissing hands off cleanly
 * from the finger's exact offset without double-counting translation.
 */
internal fun computeDragHandoffProgress(
    dragOffsetY: Float,
    travelPx: Float,
): Float {
    val safeTravel = travelPx.coerceAtLeast(1f)
    return (1f - dragOffsetY / safeTravel).coerceIn(0f, 1f)
}

/**
 * Converts a downward pixel velocity (`px/s`) into normalized progress velocity (`1/s`)
 * suitable for driving `animProgress` toward `0f`.
 */
internal fun computeNormalizedFlingVelocity(
    velocityY: Float,
    travelPx: Float,
): Float {
    val safeTravel = travelPx.coerceAtLeast(1f)
    return -(velocityY.coerceAtLeast(0f) / safeTravel).coerceAtMost(12f)
}

/**
 * Computes the exact per-frame transform matching Honor MagicOS 11 edge-to-edge sheets,
 * floating bottom cards, and centered dialogs.
 */
internal fun computeSheetFrameTransform(
    progress: Float,
    dragOffsetY: Float,
    measuredHeightPx: Float,
    bottomPaddingPx: Float,
    isBottom: Boolean,
    subtleBottomScale: Boolean,
    isExiting: Boolean,
): BottomSheetFrameTransform {
    if (measuredHeightPx <= 1f) {
        return BottomSheetFrameTransform(
            translationY = if (isBottom) 10_000f else 0f,
            scaleX = 1f,
            scaleY = 1f,
            alpha = 0f,
            pivotY = 0.5f,
        )
    }

    if (isBottom) {
        val travelPx = measuredHeightPx + bottomPaddingPx
        // Edge-to-edge sheets clamp at 1f so slight spring overshoot never reveals a bottom gap
        val effectiveProgress = if (bottomPaddingPx <= 0.5f) {
            progress.coerceIn(0f, 1f)
        } else {
            progress.coerceAtLeast(0f)
        }
        val translationY = lerp(travelPx, 0f, effectiveProgress) + dragOffsetY
        val scale = if (subtleBottomScale) {
            lerp(0.95f, 1.0f, progress.coerceIn(0f, 1f))
        } else {
            1f
        }
        return BottomSheetFrameTransform(
            translationY = translationY,
            scaleX = scale,
            scaleY = scale,
            alpha = 1f,
            pivotY = 1f,
        )
    }

    val clampedProgress = progress.coerceIn(0f, 1f)
    val scale = if (isExiting) {
        lerp(0.90f, 1.0f, clampedProgress)
    } else {
        lerp(0.85f, 1.0f, progress.coerceAtLeast(0f))
    }
    val alpha = if (isExiting) {
        clampedProgress
    } else {
        (clampedProgress * 1.6f).coerceIn(0f, 1f)
    }
    return BottomSheetFrameTransform(
        translationY = 0f,
        scaleX = scale,
        scaleY = scale,
        alpha = alpha,
        pivotY = 0.5f,
    )
}

/**
 * Maps finger vertical delta into sheet Y offset: 1:1 follow-hand downward and damped
 * rubberband resistance when pulled above resting offset `0f`.
 */
internal fun computeSheetDragOffset(
    currentOffsetY: Float,
    deltaY: Float,
    maxUpwardRubberbandPx: Float = 24f,
): Float {
    val next = currentOffsetY + deltaY
    return if (next >= 0f) {
        next
    } else {
        val safeCap = maxUpwardRubberbandPx.coerceAtLeast(1f)
        -safeCap * tanh(((-next) / (safeCap * 3f)).toDouble()).toFloat()
    }
}

/**
 * Decides whether releasing a dragged sheet should dismiss it based on downward fling velocity
 * or dragged travel distance relative to sheet height.
 */
internal fun shouldDismissSheet(
    offsetY: Float,
    velocityY: Float,
    sheetHeightPx: Float,
    maxDragThresholdPx: Float,
): Boolean {
    if (velocityY >= HonorSheetMotion.FLING_DISMISS_VELOCITY_PX && offsetY > 0f) {
        return true
    }
    val threshold = minOf(sheetHeightPx * 0.28f, maxDragThresholdPx).coerceAtLeast(48f)
    return offsetY >= threshold
}

/**
 * Animated Liquid Glass modal container with slide-up/slide-down spring motion,
 * progressive backdrop scrim dimming, and follow-hand vertical drag-to-dismiss.
 */
@Composable
fun LiquidBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    position: LiquidModalPosition = LiquidModalPosition.Bottom,
    cornerRadius: Dp = 28.dp,
    surfaceColor: Color = Color.Unspecified,
    blurRadius: Dp = 16.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 26.dp,
    showDragHandle: Boolean = position == LiquidModalPosition.Bottom,
    enableDragToDismiss: Boolean = position == LiquidModalPosition.Bottom,
    dismissOnScrimClick: Boolean = true,
    horizontalPadding: Dp = if (position == LiquidModalPosition.Bottom) 12.dp else 16.dp,
    bottomPadding: Dp = if (position == LiquidModalPosition.Bottom) 12.dp else 16.dp,
    applyNavigationBarsPadding: Boolean = true,
    subtleBottomScale: Boolean = position == LiquidModalPosition.Bottom && bottomPadding > 0.dp,
    scrimAlpha: Float? = null,
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
    content: @Composable ColumnScope.(sheetBackdrop: GlassBackdrop) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val animProgress = remember { Animatable(0f, 0.0005f) }
    val dragOffsetY = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var pendingExitFlingVelocity by remember { mutableFloatStateOf(0f) }
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val visibleState = rememberUpdatedState(visible)
    val currentVisible by visibleState

    val isBottom = position == LiquidModalPosition.Bottom
    val bottomPaddingPx = with(density) { bottomPadding.toPx() }
    val maxDragThresholdPx = with(density) { 120.dp.toPx() }

    LaunchedEffect(visible) {
        if (visible) {
            pendingExitFlingVelocity = 0f
            dragOffsetY.snapTo(0f)
            animProgress.animateTo(
                targetValue = 1f,
                animationSpec = HonorSheetMotion.EnterSpring,
            )
        } else {
            if (animProgress.value > 0.002f) {
                val flingVel = pendingExitFlingVelocity
                pendingExitFlingVelocity = 0f
                if (isBottom) {
                    val effectiveHeight = if (sheetHeightPx > 1f) sheetHeightPx else 420f
                    val travelPx = (effectiveHeight + bottomPaddingPx).coerceAtLeast(1f)
                    if (flingVel >= HonorSheetMotion.FLING_DISMISS_VELOCITY_PX) {
                        animProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = HonorSheetMotion.FlingExitSpring,
                            initialVelocity = computeNormalizedFlingVelocity(flingVel, travelPx),
                        )
                    } else {
                        animProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = HonorSheetMotion.ExitSpring,
                        )
                    }
                } else {
                    animProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = HonorSheetMotion.CenterExitSpec,
                    )
                }
            } else {
                pendingExitFlingVelocity = 0f
            }
            dragOffsetY.snapTo(0f)
        }
    }

    val isRendered by remember {
        derivedStateOf { visibleState.value || animProgress.value > 0.002f }
    }
    if (!isRendered) return

    val baseDimAlpha = scrimAlpha ?: if (appearance.targetDark) 0.44f else 0.22f

    fun settleOrDismissDrag(velocityY: Float) {
        if (!currentVisible) return
        val effectiveHeight = if (sheetHeightPx > 1f) sheetHeightPx else 420f
        if (shouldDismissSheet(dragOffsetY.value, velocityY, effectiveHeight, maxDragThresholdPx)) {
            val travelPx = (effectiveHeight + bottomPaddingPx).coerceAtLeast(1f)
            val handoffP = computeDragHandoffProgress(dragOffsetY.value, travelPx)
            pendingExitFlingVelocity = velocityY.coerceAtLeast(0f)
            scope.launch {
                animProgress.snapTo(handoffP)
                dragOffsetY.snapTo(0f)
                currentOnDismiss()
            }
        } else {
            scope.launch {
                dragOffsetY.animateTo(0f, HonorSheetMotion.BounceBackSpring)
            }
        }
    }

    val dragModifier = if (isBottom && enableDragToDismiss) {
        val nestedConnection = remember(maxDragThresholdPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    val current = dragOffsetY.value
                    if (source == NestedScrollSource.UserInput && current > 0f && available.y < 0f) {
                        val consumedY = maxOf(available.y, -current)
                        scope.launch { dragOffsetY.snapTo((current + consumedY).coerceAtLeast(0f)) }
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) {
                        val next = computeSheetDragOffset(dragOffsetY.value, available.y)
                        scope.launch { dragOffsetY.snapTo(next) }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (dragOffsetY.value > 0f) {
                        settleOrDismissDrag(available.y)
                        return available
                    }
                    return Velocity.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    if (dragOffsetY.value != 0f) {
                        settleOrDismissDrag(available.y)
                    }
                    return Velocity.Zero
                }
            }
        }

        Modifier
            .nestedScroll(nestedConnection)
            .pointerInput(enableDragToDismiss) {
                val velocityTracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                    },
                    onDragEnd = {
                        settleOrDismissDrag(velocityTracker.calculateVelocity().y)
                    },
                    onDragCancel = {
                        scope.launch { dragOffsetY.animateTo(0f, HonorSheetMotion.BounceBackSpring) }
                    },
                ) { change, dragAmount ->
                    change.consume()
                    val next = computeSheetDragOffset(dragOffsetY.value, dragAmount)
                    velocityTracker.addPosition(change.uptimeMillis, Offset(0f, next))
                    scope.launch { dragOffsetY.snapTo(next) }
                }
            }
    } else {
        Modifier
    }

    val resolvedSurfaceColor = if (surfaceColor != Color.Unspecified) {
        surfaceColor
    } else {
        appearance.containerSurface
    }
    val modalShape = ContinuousRoundedRectangle(cornerRadius)
    val sheetBackdrop = rememberGlassBackdrop()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val dragFade = if (sheetHeightPx > 1f) {
                    1f - (dragOffsetY.value / sheetHeightPx).coerceIn(0f, 1f) * 0.65f
                } else {
                    1f
                }
                val rawVisibleFraction = (animProgress.value.coerceIn(0f, 1f) * dragFade).coerceIn(0f, 1f)
                val scrimAlpha = baseDimAlpha * HonorSheetMotion.ScrimEasing.transform(rawVisibleFraction)
                if (scrimAlpha > 0.001f) {
                    drawRect(Color.Black.copy(alpha = scrimAlpha))
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = dismissOnScrimClick,
                onClick = { if (dismissOnScrimClick) currentOnDismiss() },
            ),
        contentAlignment = if (isBottom) Alignment.BottomCenter else Alignment.Center,
    ) {
        Column(
            modifier = modifier
                .statusBarsPadding()
                .padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = if (isBottom) 8.dp else 16.dp,
                    bottom = bottomPadding,
                )
                .then(if (isBottom) Modifier.fillMaxWidth() else Modifier.widthIn(max = 420.dp).fillMaxWidth())
                .onSizeChanged { size ->
                    if (size.height > 0) sheetHeightPx = size.height.toFloat()
                }
                .graphicsLayer {
                    val measuredH = if (size.height > 1f) size.height else sheetHeightPx
                    val frame = computeSheetFrameTransform(
                        progress = animProgress.value,
                        dragOffsetY = dragOffsetY.value,
                        measuredHeightPx = measuredH,
                        bottomPaddingPx = bottomPaddingPx,
                        isBottom = isBottom,
                        subtleBottomScale = subtleBottomScale,
                        isExiting = !visible,
                    )
                    transformOrigin = TransformOrigin(0.5f, frame.pivotY)
                    translationY = frame.translationY
                    scaleX = frame.scaleX
                    scaleY = frame.scaleY
                    alpha = frame.alpha
                }
                .then(dragModifier)
                .liquidGlass(
                    backdrop = backdrop,
                    exportedBackdrop = sheetBackdrop,
                    shape = { modalShape },
                    style = {
                        val isMoving = animProgress.value < 0.995f || dragOffsetY.value > 0.5f
                        LiquidGlassStyle(
                            bypassBackdrop = isMoving,
                            blurRadius = if (isMoving) 0.dp else blurRadius,
                            refractionHeight = if (isMoving) 0.dp else refractionHeight,
                            refractionAmount = if (isMoving) 0.dp else refractionAmount,
                            chromaticAberration = false,
                            surfaceColor = resolvedSurfaceColor,
                            highlightColor = appearance.highlight,
                            shadowRadius = 22.dp,
                            shadowColor = appearance.shadow,
                        )
                    },
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .imePadding()
                .then(if (isBottom && applyNavigationBarsPadding) Modifier.navigationBarsPadding() else Modifier),
        ) {
            if (showDragHandle) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(appearance.secondaryInk.copy(alpha = 0.42f)),
                    )
                }
            }
            content(sheetBackdrop)
        }
    }
}
