package app.ruslin.cooler.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ruslin.cooler.core.ConnectionState
import app.ruslin.cooler.core.CoolerStatus
import app.ruslin.cooler.core.PhoneThermalState
import app.ruslin.cooler.ui.theme.CoolerPalette
import app.ruslin.glass.components.LiquidCard
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.theme.RegularGlassAppearance
import java.util.Locale

@Composable
fun ThermalHeroCard(
    backdrop: GlassBackdrop?,
    appearance: RegularGlassAppearance,
    connectionState: ConnectionState,
    status: CoolerStatus,
    phoneThermal: PhoneThermalState,
    coolerHistory: List<Int>,
    modifier: Modifier = Modifier,
) {
    val connected = connectionState == ConnectionState.CONNECTED
    val tempColor = when {
        !connected || !status.powerOn -> appearance.secondaryInk
        status.tempC <= -8 -> CoolerPalette.ArcticCyan
        status.tempC <= 5 -> CoolerPalette.FrostTeal
        else -> CoolerPalette.WarmAmber
    }

    LiquidCard(
        backdrop = backdrop,
        appearance = appearance,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column {
                Text(
                    text = "NHIỆT ĐỘ BỀ MẶT SÒ",
                    color = appearance.secondaryInk,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (connected) "${status.tempC}°C" else "--°C",
                    color = tempColor,
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "CÔNG SUẤT (ƯỚC TÍNH)",
                    color = appearance.secondaryInk,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when {
                        !connected -> "--W"
                        !status.powerOn -> "0W"
                        else -> "~${status.watts}W"
                    },
                    color = appearance.ink,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (connected && status.voltageDv > 0) {
                    val vText = String.format(Locale.US, "%.1fV", status.voltageVolts)
                    val tag = if (status.powerOn) {
                        val rail = if (status.isPdFastPower) "PD" else "USB"
                        "$rail · $vText · ${status.mode.label}"
                    } else {
                        "Đang tắt · $vText"
                    }
                    Text(
                        text = tag,
                        color = if (status.isPdFastPower) CoolerPalette.ArcticCyan else CoolerPalette.WarmAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ThermalStatPill(
                label = "Pin máy",
                value = if (phoneThermal.batteryTempDc > 0) {
                    String.format(Locale.US, "%.1f°C", phoneThermal.batteryTempC)
                } else "--",
                accent = CoolerPalette.FrostTeal,
                appearance = appearance,
                modifier = Modifier.weight(1f),
            )
            ThermalStatPill(
                label = "SoC / CPU",
                value = if (phoneThermal.socTempDc > 0) {
                    String.format(Locale.US, "%.1f°C", phoneThermal.socTempC)
                } else "--",
                accent = CoolerPalette.WarmAmber,
                appearance = appearance,
                modifier = Modifier.weight(1f),
            )
            ThermalStatPill(
                label = "Quạt",
                value = if (connected) "${status.fanPct}%" else "--",
                accent = CoolerPalette.ArcticCyan,
                appearance = appearance,
                modifier = Modifier.weight(1f),
            )
        }

        if (coolerHistory.size >= 2) {
            Spacer(modifier = Modifier.height(14.dp))
            ThermalSparkline(
                samples = coolerHistory,
                lineColor = CoolerPalette.ArcticCyan,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            )
        }
    }
}

@Composable
private fun ThermalStatPill(
    label: String,
    value: String,
    accent: Color,
    appearance: RegularGlassAppearance,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            color = appearance.secondaryInk,
            fontSize = 11.sp,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ThermalSparkline(
    samples: List<Int>,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            if (samples.size < 2) return@Canvas
            val minV = (samples.minOrNull() ?: 0) - 2
            val maxV = (samples.maxOrNull() ?: 1).coerceAtLeast(minV + 4)
            val span = (maxV - minV).toFloat().coerceAtLeast(1f)
            val stepX = size.width / (samples.size - 1).coerceAtLeast(1)

            val strokePath = Path()
            val fillPath = Path()
            samples.forEachIndexed { idx, value ->
                val x = idx * stepX
                val norm = ((value - minV) / span).coerceIn(0f, 1f)
                val y = size.height * (1f - norm)
                if (idx == 0) {
                    strokePath.moveTo(x, y)
                    fillPath.moveTo(x, size.height)
                    fillPath.lineTo(x, y)
                } else {
                    strokePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                if (idx == samples.lastIndex) {
                    fillPath.lineTo(x, size.height)
                    fillPath.close()
                }
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.32f), Color.Transparent),
                ),
            )
            drawPath(
                path = strokePath,
                color = lineColor,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            val lastY = size.height * (1f - (((samples.last() - minV) / span).coerceIn(0f, 1f)))
            drawCircle(
                color = Color.White,
                radius = 3.2.dp.toPx(),
                center = Offset(size.width, lastY),
            )
        }
    }
}
