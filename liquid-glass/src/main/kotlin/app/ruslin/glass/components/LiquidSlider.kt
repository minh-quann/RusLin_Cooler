package app.ruslin.glass.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.ruslin.glass.core.CapsuleShape
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.backdropSource
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.core.rememberCombinedGlassBackdrop
import app.ruslin.glass.core.rememberGlassBackdrop
import app.ruslin.glass.core.rememberTransformedGlassBackdrop
import app.ruslin.glass.physics.DampedDragAnimation
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance
import kotlin.math.abs

/**
 * Continuous Liquid Glass slider with capsule geometry, track tap gestures,
 * and scaled internal track refraction during drag/press.
 */
@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    accentColor: Color = Color(0xFF0088FF),
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
    onValueChangeFinished: ((Float) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val thumbWidth = 40.dp
    val thumbHeight = 24.dp
    val thumbWidthPx = with(density) { thumbWidth.toPx() }

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val normalized = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)

    val trackBackdrop = rememberGlassBackdrop()

    val isDark = appearance.progress.value >= 0.5f
    val trackBg = if (isDark) Color(0xFF787880).copy(alpha = 0.36f) else Color(0xFF787878).copy(alpha = 0.2f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val halfThumbPx = thumbWidthPx * 0.5f

        val drag = remember(scope, trackWidthPx, valueRange) {
            DampedDragAnimation(
                animationScope = scope,
                initialValue = normalized,
                valueRange = 0f..1f,
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 1.5f,
                onDragStarted = {
                    appearance.setTouching(true, SystemClock.uptimeMillis())
                },
                onDragStopped = {
                    currentOnValueChange(valueRange.start + targetValue * span)
                    appearance.setTouching(false, SystemClock.uptimeMillis())
                },
                onDrag = { _, dragAmount ->
                    val delta = dragAmount.x / trackWidthPx
                    val next =
                        if (isLtr) (targetValue + delta).coerceIn(0f, 1f)
                        else (targetValue - delta).coerceIn(0f, 1f)
                    updateValue(next)
                    currentOnValueChange(valueRange.start + next * span)
                },
            )
        }

        LaunchedEffect(normalized) {
            if (!drag.isDragging && drag.pressProgress <= 0.01f && abs(drag.targetValue - normalized) > 0.001f) {
                drag.snapToValue(normalized)
            }
        }

        val trackScaleTransform = remember(drag) {
            val block: androidx.compose.ui.graphics.drawscope.DrawScope.(
                androidx.compose.ui.geometry.Size,
                androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
            ) -> Unit = { targetSize, drawBackdrop ->
                val p = drag.pressProgress
                val sx = lerp(2f / 3f, 1f, p)
                val sy = lerp(0f, 1f, p)
                scale(sx, sy, pivot = Offset(targetSize.width / 2f, targetSize.height / 2f)) {
                    drawBackdrop()
                }
            }
            block
        }
        val scaledTrackBackdrop = rememberTransformedGlassBackdrop(trackBackdrop, trackScaleTransform)
        val thumbBackdrop = rememberCombinedGlassBackdrop(backdrop, scaledTrackBackdrop)

        fun xToNormalized(x: Float): Float =
            (if (isLtr) x / trackWidthPx else 1f - x / trackWidthPx).coerceIn(0f, 1f)

        // Handle touch/drag in fixed outer track coordinates so thumb translation & 1.5x scale
        // never distort finger delta feedback, and yield immediately to parent vertical scroll.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(scope, trackWidthPx, isLtr, valueRange, touchSlop) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val initialNorm = drag.progress.coerceIn(0f, 1f)
                        val rawCenterX = (if (isLtr) initialNorm else 1f - initialNorm) * trackWidthPx
                        val thumbCenterX = rawCenterX.coerceIn(
                            halfThumbPx,
                            (trackWidthPx - halfThumbPx).coerceAtLeast(halfThumbPx),
                        )
                        val grabbedThumb = abs(down.position.x - thumbCenterX) <= thumbWidthPx * 0.9f
                        val grabOffset = if (grabbedThumb) down.position.x - thumbCenterX else 0f
                        var lastNorm = initialNorm
                        var horizontallyLocked = false
                        var cancelledByScroll = false
                        var didTap = false
                        var pressedOnDown = false

                        if (grabbedThumb) {
                            // Expand the glass thumb immediately on touch down, matching LiquidBottomTabs.
                            drag.press()
                            appearance.setTouching(true, down.uptimeMillis)
                            pressedOnDown = true
                        }

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: run {
                                    cancelledByScroll = true
                                    break
                                }
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (!horizontallyLocked) {
                                    if (change.isConsumed || (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.1f)) {
                                        cancelledByScroll = true
                                        break
                                    }
                                    if (change.changedToUp()) {
                                        didTap = true
                                        break
                                    }
                                    val horizontalSlop = if (grabbedThumb) touchSlop * 0.45f else touchSlop
                                    if (abs(dx) > horizontalSlop && abs(dx) > abs(dy) * 1.15f) {
                                        horizontallyLocked = true
                                        if (!pressedOnDown) {
                                            appearance.setTouching(true, change.uptimeMillis)
                                        }
                                        val startNorm = if (grabbedThumb) initialNorm else xToNormalized(change.position.x)
                                        val startTime = if (grabbedThumb) down.uptimeMillis else change.uptimeMillis
                                        lastNorm = startNorm
                                        drag.beginPointer(startNorm, startTime)
                                    }
                                } else if (change.changedToUpIgnoreConsumed()) {
                                    break
                                }

                                if (horizontallyLocked) {
                                    change.consume()
                                    val nextNorm = xToNormalized(change.position.x - grabOffset)
                                    lastNorm = nextNorm
                                    drag.movePointer(nextNorm, change.uptimeMillis)
                                    currentOnValueChange(valueRange.start + nextNorm * span)
                                }
                            }
                        } finally {
                            if (horizontallyLocked) {
                                drag.endPointer(lastNorm)
                                appearance.setTouching(false, SystemClock.uptimeMillis())
                                val finalVal = valueRange.start + lastNorm * span
                                currentOnValueChange(finalVal)
                                currentOnValueChangeFinished?.invoke(finalVal)
                            } else if (pressedOnDown) {
                                appearance.setTouching(false, SystemClock.uptimeMillis())
                                if (cancelledByScroll || !didTap) {
                                    drag.release()
                                }
                            }
                        }

                        if (!horizontallyLocked && didTap && !cancelledByScroll) {
                            val tapNorm = xToNormalized(down.position.x)
                            drag.animateToValue(tapNorm)
                            val tapVal = valueRange.start + tapNorm * span
                            currentOnValueChange(tapVal)
                            currentOnValueChangeFinished?.invoke(tapVal)
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            // Track background + active fill drawn in the draw phase to avoid per-frame layout passes.
            Box(
                modifier = Modifier
                    .backdropSource(trackBackdrop, enabled = { drag.pressProgress > 0.001f })
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CapsuleShape)
                    .drawBehind {
                        drawRect(trackBg)
                        val fillWidth = (size.width * drag.progress.coerceIn(0f, 1f)).coerceIn(0f, size.width)
                        if (fillWidth > 0f) {
                            val radius = size.height * 0.5f
                            drawRoundRect(
                                color = accentColor,
                                topLeft = Offset(if (isLtr) 0f else size.width - fillWidth, 0f),
                                size = Size(fillWidth, size.height),
                                cornerRadius = CornerRadius(radius, radius),
                            )
                        }
                    },
            )

            // Draggable Liquid Glass capsule thumb.
            Box(
                modifier = Modifier
                    .size(width = thumbWidth, height = thumbHeight)
                    .liquidGlass(
                        backdrop = thumbBackdrop,
                        shape = { CapsuleShape },
                        style = {
                            val p = drag.pressProgress
                            LiquidGlassStyle(
                                blurRadius = 0.dp,
                                refractionHeight = (10f * p).dp,
                                refractionAmount = (14f * p).dp,
                                chromaticAberration = true,
                                surfaceColor = Color.White.copy(alpha = 1f - p),
                                highlightColor = Color.White.copy(alpha = 0.38f * p),
                                highlightWidth = 0.5.dp / 1.5f,
                                highlightBlurRadius = 0.25.dp / 1.5f,
                                highlightBlendMode = BlendMode.SrcOver,
                                useAmbientHighlight = true,
                                innerShadowRadius = (4f * p).dp,
                                innerShadowOffsetY = (4f * p).dp,
                                innerShadowColor = Color.Black.copy(alpha = 0.15f * p),
                                shadowRadius = 4.dp,
                                shadowOffsetY = 4.dp / 6f,
                                shadowColor = Color.Black.copy(alpha = 0.05f),
                                // When at rest the thumb surface is opaque white, so skip offscreen blur/refraction sampling
                                bypassBackdrop = p <= 0.001f,
                            )
                        },
                        transformBlock = {
                            val p = drag.pressProgress.coerceIn(0f, 1f)
                            val restMaxX = (trackWidthPx - thumbWidthPx).coerceAtLeast(0f)
                            val minX = lerp(0f, -thumbWidthPx / 4f, p)
                            val maxX = lerp(restMaxX, trackWidthPx - thumbWidthPx * 3f / 4f, p)
                            val rawX = -thumbWidthPx / 2f + trackWidthPx * drag.progress
                            val clampedX = if (minX <= maxX) rawX.coerceIn(minX, maxX) else 0f
                            translationX = clampedX * if (isLtr) 1f else -1f

                            val velocity = drag.velocity / 10f
                            scaleX = drag.scaleX / (1f - (velocity * 0.75f).coerceIn(-0.2f, 0.2f))
                            scaleY = drag.scaleY * (1f - (velocity * 0.25f).coerceIn(-0.2f, 0.2f))
                        },
                    ),
            )
        }
    }
}
