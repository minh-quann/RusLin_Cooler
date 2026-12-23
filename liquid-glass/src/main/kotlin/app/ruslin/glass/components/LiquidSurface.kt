package app.ruslin.glass.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.ruslin.glass.core.CapsuleShape
import app.ruslin.glass.core.ContinuousRoundedRectangle
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance

/**
 * Generic Liquid Glass container surface.
 */
@Composable
fun LiquidSurface(
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    shape: Shape = CapsuleShape,
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
    blurRadius: Dp = 1.dp,
    refractionHeight: Dp = 20.dp,
    refractionAmount: Dp = 40.dp,
    depthEffect: Boolean = false,
    chromaticAberration: Boolean = false,
    exportedBackdrop: GlassBackdrop? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.liquidGlass(
            backdrop = backdrop,
            shape = { shape },
            style = {
                LiquidGlassStyle(
                    blurRadius = blurRadius,
                    refractionHeight = refractionHeight,
                    refractionAmount = refractionAmount,
                    depthEffect = depthEffect,
                    chromaticAberration = chromaticAberration,
                    surfaceColor = appearance.surface,
                    highlightColor = appearance.highlight,
                    shadowColor = appearance.shadow,
                )
            },
            exportedBackdrop = exportedBackdrop,
        ),
        content = content,
    )
}

/**
 * Liquid Glass card with continuous rounded corners and default inner padding.
 */
@Composable
fun LiquidCard(
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
    exportedBackdrop: GlassBackdrop? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    LiquidSurface(
        backdrop = backdrop,
        modifier = modifier,
        shape = ContinuousRoundedRectangle(cornerRadius),
        appearance = appearance,
        exportedBackdrop = exportedBackdrop,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}
