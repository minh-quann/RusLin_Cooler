package app.ruslin.cooler.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
 * Pure black OLED-friendly backdrop source for Liquid Glass surfaces.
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
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .backdropSource(backdrop),
        )
        content()
    }
}
