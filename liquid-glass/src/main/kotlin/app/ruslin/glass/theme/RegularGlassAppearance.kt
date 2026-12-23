package app.ruslin.glass.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.delay

/**
 * Resolves light/dark polarity from the host's themed context rather than a system-wide override.
 */
object HostGlassTheme {
    @JvmStatic
    fun isDark(context: Context): Boolean {
        val attributes = context.obtainStyledAttributes(intArrayOf(android.R.attr.isLightTheme))
        return try {
            if (attributes.hasValue(0)) {
                !attributes.getBoolean(0, true)
            } else {
                (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            }
        } finally {
            attributes.recycle()
        }
    }
}

/**
 * RusLin's tuned Liquid Glass appearance state:
 * - Follows host light/dark theme exclusively (no luminance readback).
 * - Smooth 250 ms ink/surface/highlight/shadow transition.
 * - Pauses transitions while touching and holds 700 ms after release so the pill settles cleanly.
 */
@Stable
class RegularGlassAppearance(initialDark: Boolean) {
    var targetDark: Boolean by mutableStateOf(initialDark)
        private set

    var touching: Boolean by mutableStateOf(false)
        private set

    val progress = Animatable(if (initialDark) 1f else 0f)
    private var blockedUntil = 0L

    val ink: Color
        get() = lerp(Color(0xFF000000), Color(0xFFFFFFFF), progress.value)

    val secondaryInk: Color
        get() = lerp(
            Color(0xFF3C3C43).copy(alpha = 0.72f),
            Color(0xFFEBEBF5).copy(alpha = 0.65f),
            progress.value,
        )

    val surface: Color
        get() = lerp(
            Color(0xFFFCFCFC).copy(alpha = 0.52f),
            Color(0xFF222224).copy(alpha = 0.56f),
            progress.value,
        )

    val containerSurface: Color
        get() = lerp(
            Color(0xFFFCFCFC).copy(alpha = 0.64f),
            Color(0xFF252527).copy(alpha = 0.62f),
            progress.value,
        )

    val highlight: Color
        get() = lerp(
            Color.White.copy(alpha = 0.72f),
            Color.White.copy(alpha = 0.28f),
            progress.value,
        )

    val shadow: Color
        get() = lerp(
            Color.Black.copy(alpha = 0.06f),
            Color.Black.copy(alpha = 0.28f),
            progress.value,
        )

    val activeLensTint: Color
        get() = lerp(
            Color.Black.copy(alpha = 0.10f),
            Color.White.copy(alpha = 0.10f),
            progress.value,
        )

    fun followAppTheme(dark: Boolean) {
        targetDark = dark
    }

    fun setTouching(value: Boolean, nowMillis: Long = SystemClock.uptimeMillis()) {
        if (touching == value) return
        if (!value) blockedUntil = nowMillis + 700L
        touching = value
    }

    fun remainingHold(nowMillis: Long): Long = (blockedUntil - nowMillis).coerceAtLeast(0L)
}

@Composable
fun rememberRegularGlassAppearance(
    isDark: Boolean = isSystemInDarkTheme(),
): RegularGlassAppearance {
    val appearance = remember { RegularGlassAppearance(isDark) }
    LaunchedEffect(isDark) {
        appearance.followAppTheme(isDark)
    }
    RegularGlassTransition(appearance)
    return appearance
}

@Composable
fun RegularGlassTransition(appearance: RegularGlassAppearance) {
    LaunchedEffect(appearance.targetDark, appearance.touching) {
        if (!appearance.touching) {
            delay(appearance.remainingHold(SystemClock.uptimeMillis()))
            appearance.progress.animateTo(
                targetValue = if (appearance.targetDark) 1f else 0f,
                animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
            )
        }
    }
}

/**
 * Renders a bitmap icon tinted in the graphics layer outside composition.
 */
@Composable
fun RegularGlassIcon(
    bitmap: Bitmap,
    appearance: RegularGlassAppearance,
    modifier: Modifier = Modifier,
    accent: Color? = null,
) {
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = null,
        modifier = modifier.graphicsLayer {
            colorFilter = ColorFilter.tint(accent ?: appearance.ink)
        },
        contentScale = ContentScale.Fit,
        colorFilter = ColorFilter.tint(Color.White),
    )
}
