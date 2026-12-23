package app.ruslin.cooler.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.backdropSource

object CoolerPalette {
    val ArcticCyan = Color(0xFF38BDF8)
    val DeepCobalt = Color(0xFF2563EB)
    val FrostTeal = Color(0xFF2DD4BF)
    val WarmAmber = Color(0xFFF59E0B)
    val CrimsonHot = Color(0xFFEF4444)
    val EmeraldOk = Color(0xFF30D158)
}

/**
 * Dynamic thermal aurora background that shifts smoothly between sub-zero arctic cyan,
 * cool teal, and warm amber/slate depending on live cooler state and temperature.
 */
@Composable
fun ThermalAuroraBackdrop(
    backdrop: GlassBackdrop,
    powerOn: Boolean,
    tempC: Int,
    connected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val targetTop = when {
        !connected -> Color(0xFF0A1020)
        !powerOn -> Color(0xFF141824)
        tempC <= -8 -> Color(0xFF061A33)
        tempC <= 5 -> Color(0xFF092230)
        else -> Color(0xFF1D1B2A)
    }
    val targetOrbA = when {
        !connected -> Color(0xFF1E3A8A).copy(alpha = 0.45f)
        !powerOn -> Color(0xFF475569).copy(alpha = 0.35f)
        tempC <= -8 -> Color(0xFF0EA5E9).copy(alpha = 0.58f)
        tempC <= 5 -> Color(0xFF14B8A6).copy(alpha = 0.48f)
        else -> Color(0xFFF59E0B).copy(alpha = 0.40f)
    }
    val targetOrbB = when {
        !connected -> Color(0xFF312E81).copy(alpha = 0.42f)
        !powerOn -> Color(0xFF334155).copy(alpha = 0.30f)
        tempC <= -8 -> Color(0xFF6366F1).copy(alpha = 0.46f)
        tempC <= 5 -> Color(0xFF0284C7).copy(alpha = 0.44f)
        else -> Color(0xFFEF4444).copy(alpha = 0.36f)
    }

    val topColor by animateColorAsState(targetTop, tween(600), label = "auroraTop")
    val orbA by animateColorAsState(targetOrbA, tween(600), label = "auroraOrbA")
    val orbB by animateColorAsState(targetOrbB, tween(600), label = "auroraOrbB")

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .backdropSource(backdrop),
        ) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(topColor, Color(0xFF050811)),
                ),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbA, Color.Transparent),
                    center = Offset(size.width * 0.22f, size.height * 0.18f),
                    radius = size.maxDimension * 0.52f,
                ),
                center = Offset(size.width * 0.22f, size.height * 0.18f),
                radius = size.maxDimension * 0.52f,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbB, Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.62f),
                    radius = size.maxDimension * 0.56f,
                ),
                center = Offset(size.width * 0.85f, size.height * 0.62f),
                radius = size.maxDimension * 0.56f,
            )
        }
        content()
    }
}
