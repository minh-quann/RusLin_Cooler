package app.ruslin.glass.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.lerp
import app.ruslin.glass.core.CapsuleShape
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.physics.InteractiveHighlight
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

internal data class LiquidButtonTransform(
    val scaleX: Float,
    val scaleY: Float,
    val translationX: Float,
    val translationY: Float,
)

/**
 * Computes press expansion and damped directional stretch for [LiquidButton].
 * Keeps compact/pill buttons uniform while capping horizontal expansion on wide
 * full-width buttons so edges inside padded cards are not clipped flat.
 */
internal fun computeLiquidButtonTransform(
    width: Float,
    height: Float,
    pressExpansionPx: Float,
    pressProgress: Float,
    offsetX: Float,
    offsetY: Float,
): LiquidButtonTransform {
    val safeWidth = width.coerceAtLeast(1f)
    val safeHeight = height.coerceAtLeast(1f)
    val maxPressScaleYDelta = pressExpansionPx / safeHeight
    val maxPressScaleXDelta = minOf(maxPressScaleYDelta, (pressExpansionPx * 4f) / safeWidth)

    val baseScaleX = lerp(1f, 1f + maxPressScaleXDelta, pressProgress)
    val baseScaleY = lerp(1f, 1f + maxPressScaleYDelta, pressProgress)

    val maxOffset = minOf(safeWidth, safeHeight)
    val initialDerivative = 0.05f
    val tx = maxOffset * tanh((initialDerivative * offsetX / maxOffset).toDouble()).toFloat()
    val ty = maxOffset * tanh((initialDerivative * offsetY / maxOffset).toDouble()).toFloat()

    val offsetAngle = atan2(offsetY, offsetX)
    val maxDim = maxOf(safeWidth, safeHeight)
    val sx = baseScaleX +
        maxPressScaleXDelta * abs(cos(offsetAngle) * offsetX / maxDim) *
        (safeWidth / safeHeight).fastCoerceAtMost(1f)
    val sy = baseScaleY +
        maxPressScaleYDelta * abs(sin(offsetAngle) * offsetY / maxDim) *
        (safeHeight / safeWidth).fastCoerceAtMost(1f)

    return LiquidButtonTransform(
        scaleX = sx,
        scaleY = sy,
        translationX = tx,
        translationY = ty,
    )
}

/**
 * Interactive Liquid Glass pill button with radial touch highlight and press-scale physics.
 */
@Composable
fun LiquidButton(
    onClick: () -> Unit,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isInteractive: Boolean = enabled,
    tint: Color = Color.Unspecified,
    surfaceColor: Color = Color.Unspecified,
    shape: Shape = CapsuleShape,
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    content: @Composable RowScope.() -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val resolvedAppearance = appearance
    val interactive = enabled && isInteractive
    val haptic = LocalHapticFeedback.current
    val animationScope = rememberCoroutineScope()
    val interactiveHighlight = remember(animationScope) {
        InteractiveHighlight(animationScope = animationScope)
    }

    Row(
        modifier = modifier
            .liquidGlass(
                backdrop = backdrop,
                shape = { shape },
                style = {
                    val hasTint = tint != Color.Unspecified
                    LiquidGlassStyle(
                        blurRadius = 2.dp,
                        refractionHeight = 12.dp,
                        refractionAmount = 24.dp,
                        vibrancy = 1.5f,
                        chromaticAberration = false,
                        hueTint = if (hasTint) tint else Color.Unspecified,
                        tintColor = if (hasTint) tint.copy(alpha = 0.75f) else Color.Unspecified,
                        surfaceColor = if (surfaceColor != Color.Unspecified) surfaceColor else Color.Transparent,
                        highlightColor = Color.White.copy(alpha = 0.50f),
                        shadowColor = Color.Black.copy(alpha = 0.10f),
                    )
                },
                transformBlock = if (interactive) {
                    {
                        val transform = computeLiquidButtonTransform(
                            width = size.width,
                            height = size.height,
                            pressExpansionPx = 4f.dp.toPx(),
                            pressProgress = interactiveHighlight.pressProgress,
                            offsetX = interactiveHighlight.offset.x,
                            offsetY = interactiveHighlight.offset.y,
                        )
                        scaleX = transform.scaleX
                        scaleY = transform.scaleY
                        translationX = transform.translationX
                        translationY = transform.translationY
                    }
                } else {
                    null
                },
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = if (interactive) null else LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            )
            .then(
                if (interactive) {
                    Modifier
                        .then(interactiveHighlight.modifier)
                        .then(interactiveHighlight.gestureModifier)
                } else {
                    Modifier
                },
            )
            .height(48.dp)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
