package app.ruslin.cooler.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ruslin.cooler.core.CoolerNative
import app.ruslin.cooler.core.LedMode
import app.ruslin.cooler.core.LedState
import app.ruslin.cooler.ui.theme.CoolerPalette
import app.ruslin.glass.components.LiquidButton
import app.ruslin.glass.components.LiquidCard
import app.ruslin.glass.components.LiquidSlider
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.rememberGlassBackdrop
import app.ruslin.glass.theme.RegularGlassAppearance
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val PRESET_COLORS = listOf(
    Color(0xFFFF0005),
    Color(0xFFFF6A00),
    Color(0xFFFFEA00),
    Color(0xFF14FF00),
    Color(0xFFEC268F),
    Color(0xFF7B2CFF),
    Color(0xFF0215FF),
    Color(0xFF38BDF8),
    Color(0xFF66FFA6),
    Color(0xFFFFFFFF),
)

@Composable
fun LedControlCard(
    backdrop: GlassBackdrop?,
    appearance: RegularGlassAppearance,
    led: LedState,
    onSelectMode: (LedMode) -> Unit,
    onColorChange: (r: Int, g: Int, b: Int) -> Unit,
    onBrightnessChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var brightnessSlider by remember { mutableFloatStateOf(led.brightness.toFloat()) }
    var isDraggingBrightness by remember { mutableStateOf(false) }
    LaunchedEffect(led.brightness, isDraggingBrightness) {
        if (!isDraggingBrightness) {
            brightnessSlider = led.brightness.toFloat()
        }
    }
    val cardBackdrop = rememberGlassBackdrop()

    LiquidCard(
        backdrop = backdrop,
        appearance = appearance,
        exportedBackdrop = cardBackdrop,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "HIỆU ỨNG ĐÈN LED RGB",
                color = appearance.secondaryInk,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
            )
            Text(
                text = if (led.isDndOff) "Đã tắt đèn" else "${brightnessSlider.roundToInt()}%",
                color = if (led.isDndOff) appearance.secondaryInk else CoolerPalette.ArcticCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        val rows = LedMode.entries.chunked(3)
        rows.forEachIndexed { rIdx, rowItems ->
            if (rIdx > 0) Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { mode ->
                    val selected = led.mode == mode
                    LiquidButton(
                        onClick = { onSelectMode(mode) },
                        backdrop = cardBackdrop,
                        tint = if (selected) CoolerPalette.ArcticCyan else Color.Unspecified,
                        appearance = appearance,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = mode.label,
                            color = if (selected) Color.White else appearance.ink,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (led.mode.supportsColor) {
            Spacer(modifier = Modifier.height(16.dp))
            RgbColorWheel(
                r = led.r,
                g = led.g,
                b = led.b,
                onColorPicked = onColorChange,
                modifier = Modifier
                    .size(188.dp)
                    .align(Alignment.CenterHorizontally),
            )

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PRESET_COLORS.forEach { swatch ->
                    val sr = (swatch.red * 255f).roundToInt()
                    val sg = (swatch.green * 255f).roundToInt()
                    val sb = (swatch.blue * 255f).roundToInt()
                    val isMatch = kotlin.math.abs(sr - led.r) < 12 &&
                        kotlin.math.abs(sg - led.g) < 12 &&
                        kotlin.math.abs(sb - led.b) < 12
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(
                                width = if (isMatch) 2.5.dp else 1.dp,
                                color = if (isMatch) Color.White else Color.White.copy(alpha = 0.35f),
                                shape = CircleShape,
                            )
                            .clickable { onColorChange(sr, sg, sb) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Độ sáng đèn quạt",
            color = appearance.ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(modifier = Modifier.height(8.dp))
        LiquidSlider(
            value = brightnessSlider,
            onValueChange = {
                isDraggingBrightness = true
                brightnessSlider = it
            },
            onValueChangeFinished = {
                isDraggingBrightness = false
                onBrightnessChange(it.roundToInt())
            },
            backdrop = cardBackdrop,
            valueRange = 0f..100f,
            accentColor = Color(led.r, led.g, led.b),
            appearance = appearance,
        )
    }
}

@Composable
private fun RgbColorWheel(
    r: Int,
    g: Int,
    b: Int,
    onColorPicked: (r: Int, g: Int, b: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hsv = remember(r, g, b) { CoolerNative.rgbToHsv(r, g, b) }
    val curHue = hsv.getOrElse(0) { 200f }
    val curSat = hsv.getOrElse(1) { 1f }

    fun handleTouch(offset: Offset, width: Float, height: Float) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val radius = minOf(cx, cy).coerceAtLeast(1f)
        val dx = offset.x - cx
        val dy = offset.y - cy
        val dist = hypot(dx, dy).coerceAtMost(radius)
        val sat = (dist / radius).coerceIn(0f, 1f)
        var deg = (atan2(dy, dx) * 180.0 / PI).toFloat()
        if (deg < 0f) deg += 360f
        val packed = CoolerNative.hsvToRgb(deg, sat, 1f)
        onColorPicked((packed ushr 16) and 0xFF, (packed ushr 8) and 0xFF, packed and 0xFF)
    }

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        handleTouch(offset, size.width.toFloat(), size.height.toFloat())
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        handleTouch(change.position, size.width.toFloat(), size.height.toFloat())
                    }
                },
        ) {
            val radius = minOf(size.width, size.height) * 0.5f
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val hueStops = listOf(
                Color.Red,
                Color.Yellow,
                Color.Green,
                Color.Cyan,
                Color.Blue,
                Color.Magenta,
                Color.Red,
            )
            drawCircle(
                brush = Brush.sweepGradient(hueStops, center),
                radius = radius,
                center = center,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, Color.Transparent),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.25f),
                radius = radius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )

            val rad = (curHue * PI / 180.0).toFloat()
            val selX = center.x + cos(rad) * (curSat * radius)
            val selY = center.y + sin(rad) * (curSat * radius)
            drawCircle(
                color = Color(r, g, b),
                radius = 10.dp.toPx(),
                center = Offset(selX, selY),
            )
            drawCircle(
                color = Color.White,
                radius = 10.dp.toPx(),
                center = Offset(selX, selY),
                style = Stroke(width = 2.5.dp.toPx()),
            )
        }
    }
}
