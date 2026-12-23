package app.ruslin.glass.physics

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.util.fastCoerceIn
import app.ruslin.glass.core.GlassShaders
import kotlinx.coroutines.launch

/**
 * Radial luminous Liquid Glass touch indication replacing Compose's gray Material ripple.
 * Renders an additive specular glow on dark surfaces and a clean sky-blue light bloom on
 * bright white cards so interactive cards never turn murky gray when pressed or held.
 */
data class LiquidGlassPressIndication(
    val isDark: Boolean,
) : IndicationNodeFactory {

    override fun create(interactionSource: InteractionSource): DelegatableNode =
        LiquidGlassPressIndicationNode(interactionSource = interactionSource, isDark = isDark)
}

private class LiquidGlassPressIndicationNode(
    private val interactionSource: InteractionSource,
    private val isDark: Boolean,
) : Modifier.Node(), DrawModifierNode {

    private val pressProgress = Animatable(0f, 0.001f)
    private var pressPosition: Offset = Offset.Unspecified

    private var highlightShader: RuntimeShader? = null
    private var highlightBrush: ShaderBrush? = null

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        pressPosition = interaction.pressPosition
                        pressProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                        )
                    }

                    is PressInteraction.Release,
                    is PressInteraction.Cancel,
                    -> {
                        pressProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.88f, stiffness = 320f),
                        )
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()

        val p = pressProgress.value.coerceIn(0f, 1.3f)
        if (p <= 0.001f) return

        val center = if (pressPosition.isSpecified) {
            Offset(
                x = pressPosition.x.fastCoerceIn(0f, size.width),
                y = pressPosition.y.fastCoerceIn(0f, size.height),
            )
        } else {
            size.center
        }
        val radius = (maxOf(size.width, size.height).coerceAtLeast(1f) * (0.45f + 0.65f * p))
            .coerceAtLeast(1f)

        if (isDark) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val shader = highlightShader ?: RuntimeShader(GlassShaders.INTERACTIVE_HIGHLIGHT).also {
                    highlightShader = it
                    highlightBrush = ShaderBrush(it)
                }
                shader.setFloatUniform("size", size.width, size.height)
                shader.setColorUniform("color", Color.White.copy(alpha = 0.22f * p).toArgb())
                shader.setFloatUniform("radius", radius)
                shader.setFloatUniform("position", center.x, center.y)

                drawRect(
                    color = Color.White.copy(alpha = 0.07f * p),
                    blendMode = BlendMode.Plus,
                )
                highlightBrush?.let { brush ->
                    drawRect(brush = brush, blendMode = BlendMode.Plus)
                }
            } else {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.24f * p),
                            Color.White.copy(alpha = 0.06f * p),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = radius,
                    ),
                    blendMode = BlendMode.Plus,
                )
            }
        } else {
            // Neutral pearlescent Liquid Glass spotlight on bright surfaces (zero blue cast, zero muddy gray).
            drawRect(color = Color.Black.copy(alpha = 0.045f * p))
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.65f * p),
                        Color.White.copy(alpha = 0.20f * p),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = radius,
                ),
            )
        }
    }
}
