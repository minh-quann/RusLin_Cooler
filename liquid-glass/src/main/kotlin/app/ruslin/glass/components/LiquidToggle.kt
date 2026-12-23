package app.ruslin.glass.components

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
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
 * Draggable Liquid Glass toggle switch with capsule proportions, scaled track refraction,
 * tap-vs-drag threshold detection, and host-synced press transitions.
 */
@Composable
fun LiquidToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    accentColor: Color = Color.Unspecified,
    trackOffColor: Color = Color.Unspecified,
    trackWidth: Dp = 52.dp,
    trackHeight: Dp = 32.dp,
    thumbWidth: Dp = 28.dp,
    thumbHeight: Dp = 28.dp,
    pressedScale: Float = 1.65f,
    disabled: Boolean = false,
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
) {
    val isDark = appearance.progress.value >= 0.5f
    val effectiveAccentColor =
        if (accentColor.isSpecified) accentColor
        else if (isDark) Color(0xFF30D158)
        else Color(0xFF34C759)
    val effectiveTrackColor =
        if (trackOffColor.isSpecified) trackOffColor
        else if (isDark) Color(0xFF787880).copy(alpha = 0.36f)
        else Color(0xFF787878).copy(alpha = 0.2f)

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val padding = 2.dp
    val paddingPx = with(density) { padding.toPx() }
    val travelPx = with(density) { (trackWidth - thumbWidth - padding * 2).toPx() }.coerceAtLeast(0f)
    val touchSlopPx = with(density) { 8.dp.toPx() }

    val trackBackdrop = rememberGlassBackdrop()
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val currentDisabled by rememberUpdatedState(disabled)
    var dragStartTime by remember { mutableLongStateOf(0L) }
    var totalDragDistance by remember { mutableFloatStateOf(0f) }
    var didDrag by remember { mutableStateOf(false) }
    var releaseSyncNonce by remember { mutableIntStateOf(0) }

    val drag = remember(scope, travelPx, pressedScale) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = if (checked) 1f else 0f,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = pressedScale,
            onDragStarted = {
                dragStartTime = SystemClock.uptimeMillis()
                totalDragDistance = 0f
                didDrag = false
                appearance.setTouching(true, dragStartTime)
            },
            onDragStopped = {
                val now = SystemClock.uptimeMillis()
                val isTap = !didDrag
                val next =
                    if (currentDisabled) {
                        currentChecked
                    } else if (isTap) {
                        !currentChecked
                    } else {
                        targetValue >= 0.5f
                    }
                appearance.setTouching(false, now)
                if (!currentDisabled && next != currentChecked) {
                    currentOnCheckedChange(next)
                }
                // Re-sync spring state with `checked` so rejected toggles snap back cleanly.
                releaseSyncNonce++
                didDrag = false
            },
            onDrag = { _, dragAmount ->
                if (currentDisabled) return@DampedDragAnimation
                totalDragDistance += abs(dragAmount.x)
                if (totalDragDistance > touchSlopPx) {
                    didDrag = true
                }
                if (travelPx > 0f) {
                    val delta = dragAmount.x / travelPx
                    val next =
                        if (isLtr) (targetValue + delta).coerceIn(0f, 1f)
                        else (targetValue - delta).coerceIn(0f, 1f)
                    updateValue(next)
                }
            },
        )
    }

    LaunchedEffect(checked, releaseSyncNonce) {
        val target = if (checked) 1f else 0f
        if (abs(drag.targetValue - target) > 0.001f || releaseSyncNonce > 0) {
            drag.animateToValue(target)
        }
    }

    // Scales the captured track layer inward toward the thumb center during press/drag.
    val trackScaleTransform = remember(drag) {
        val block: androidx.compose.ui.graphics.drawscope.DrawScope.(
            androidx.compose.ui.geometry.Size,
            androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
        ) -> Unit = { targetSize, drawBackdrop ->
            val p = drag.pressProgress
            val sx = lerp(2f / 3f, 0.75f, p)
            val sy = lerp(0f, 0.75f, p)
            scale(sx, sy, pivot = Offset(targetSize.width / 2f, targetSize.height / 2f)) {
                drawBackdrop()
            }
        }
        block
    }
    val scaledTrackBackdrop = rememberTransformedGlassBackdrop(trackBackdrop, trackScaleTransform)
    val thumbBackdrop = rememberCombinedGlassBackdrop(backdrop, scaledTrackBackdrop)

    Box(
        modifier = modifier
            .size(width = trackWidth, height = trackHeight)
            .semantics {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .then(if (!disabled) drag.modifier else Modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .backdropSource(trackBackdrop, enabled = { drag.pressProgress > 0.001f })
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { CapsuleShape },
                    style = {
                        val f = drag.value.coerceIn(0f, 1f)
                        LiquidGlassStyle(
                            blurRadius = 2.dp,
                            refractionHeight = 6.dp,
                            refractionAmount = 10.dp,
                            chromaticAberration = false,
                            surfaceColor = lerp(effectiveTrackColor, effectiveAccentColor, f),
                            highlightColor = appearance.highlight.copy(alpha = 0.45f),
                            innerShadowRadius = 3.dp,
                            innerShadowOffsetY = 1.dp,
                            innerShadowColor = Color.Black.copy(alpha = 0.22f),
                        )
                    },
                )
                .size(width = trackWidth, height = trackHeight),
        )

        Box(
            modifier = Modifier
                .size(width = thumbWidth, height = thumbHeight)
                .liquidGlass(
                    backdrop = thumbBackdrop,
                    shape = { CapsuleShape },
                    style = {
                        val p = drag.pressProgress
                        LiquidGlassStyle(
                            blurRadius = 8.dp * (1f - p),
                            refractionHeight = (5f * p).dp,
                            refractionAmount = (10f * p).dp,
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
                        val f = drag.value.coerceIn(0f, 1f)
                        translationX =
                            if (isLtr) lerp(paddingPx, paddingPx + travelPx, f)
                            else lerp(-paddingPx, -(paddingPx + travelPx), f)
                        val velocity = drag.velocity / 50f
                        scaleX = drag.scaleX / (1f - (velocity * 0.75f).coerceIn(-0.2f, 0.2f))
                        scaleY = drag.scaleY * (1f - (velocity * 0.25f).coerceIn(-0.2f, 0.2f))
                    },
                ),
        )
    }
}
