package app.ruslin.glass.core

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Pure Kotlin pill/capsule shape replacing external capsule library dependencies.
 */
object CapsuleShape : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val radius = min(size.width, size.height) * 0.5f
        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(radius, radius),
            ),
        )
    }
}

/**
 * Rounded rectangle shape aligned with AGSL SDF `cornerRadii` so clip outlines,
 * specular highlights, shadows, and lens refraction align to the subpixel.
 */
class ContinuousRoundedRectangle(
    val cornerRadius: Dp,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val maxRadius = min(size.width, size.height) * 0.5f
        val r = with(density) { cornerRadius.toPx() }.coerceIn(0f, maxRadius)
        if (r <= 0f) {
            return RoundedCornerShape(0.dp).createOutline(size, layoutDirection, density)
        }
        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(r, r),
            ),
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ContinuousRoundedRectangle && cornerRadius == other.cornerRadius
    }

    override fun hashCode(): Int = cornerRadius.hashCode()
}
