package app.ruslin.cooler.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ruslin.cooler.core.CoolerMode
import app.ruslin.cooler.core.SmartGuardConfig
import app.ruslin.cooler.ui.theme.CoolerPalette
import app.ruslin.glass.components.LiquidCard
import app.ruslin.glass.components.LiquidHeadingBar
import app.ruslin.glass.components.LiquidHeadingTab
import app.ruslin.glass.components.LiquidSlider
import app.ruslin.glass.components.LiquidToggle
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.rememberGlassBackdrop
import app.ruslin.glass.theme.RegularGlassAppearance
import kotlin.math.roundToInt

private val COOLING_TABS = listOf(
    LiquidHeadingTab(CoolerMode.L1.name, "L1"),
    LiquidHeadingTab(CoolerMode.L2.name, "L2"),
    LiquidHeadingTab(CoolerMode.L3.name, "L3"),
    LiquidHeadingTab(CoolerMode.AI.name, "AI"),
)

@Composable
fun CoolingControlCard(
    backdrop: GlassBackdrop?,
    appearance: RegularGlassAppearance,
    currentMode: CoolerMode,
    fanPct: Int,
    smartGuard: SmartGuardConfig,
    rememberLastSetup: Boolean,
    onSelectMode: (CoolerMode) -> Unit,
    onFanSpeedChange: (Int) -> Unit,
    onRequestTurbo: (Boolean) -> Unit,
    onSmartGuardChange: (SmartGuardConfig) -> Unit,
    onRememberLastSetupChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var sliderFan by remember { mutableFloatStateOf(fanPct.toFloat()) }
    var isDraggingFan by remember { mutableStateOf(false) }
    LaunchedEffect(fanPct) {
        if (!isDraggingFan) {
            sliderFan = fanPct.toFloat()
        }
    }
    val isTurbo = currentMode == CoolerMode.CUSTOM && sliderFan.roundToInt() >= 98
    val cardBackdrop = rememberGlassBackdrop()

    LiquidCard(
        backdrop = backdrop,
        appearance = appearance,
        exportedBackdrop = cardBackdrop,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = "CHẾ ĐỘ LÀM MÁT",
            color = appearance.secondaryInk,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
        )
        Spacer(modifier = Modifier.height(10.dp))

        LiquidHeadingBar(
            tabs = COOLING_TABS,
            selectedKey = if (currentMode == CoolerMode.CUSTOM) "" else currentMode.name,
            onTabSelect = { key ->
                CoolerMode.entries.firstOrNull { it.name == key }?.let(onSelectMode)
            },
            backdrop = cardBackdrop,
            flexTabs = true,
            appearance = appearance,
            accentColor = CoolerPalette.ArcticCyan,
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Tốc độ quạt tùy chỉnh",
                color = appearance.ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "${sliderFan.roundToInt()}%",
                color = CoolerPalette.ArcticCyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        LiquidSlider(
            value = sliderFan,
            onValueChange = {
                isDraggingFan = true
                sliderFan = it
            },
            onValueChangeFinished = {
                isDraggingFan = false
                onFanSpeedChange(it.roundToInt())
            },
            backdrop = cardBackdrop,
            valueRange = 0f..100f,
            accentColor = CoolerPalette.ArcticCyan,
            appearance = appearance,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Chế độ siêu tốc (Turbo 100%)",
                    color = appearance.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Công suất tối đa, độ ồn quạt cao",
                    color = appearance.secondaryInk,
                    fontSize = 12.sp,
                )
            }
            LiquidToggle(
                checked = isTurbo,
                onCheckedChange = onRequestTurbo,
                backdrop = cardBackdrop,
                accentColor = CoolerPalette.DeepCobalt,
                appearance = appearance,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Tự động theo nhiệt máy (Rust)",
                    color = appearance.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Tự chỉnh L1–Turbo theo nhiệt độ pin & SoC",
                    color = appearance.secondaryInk,
                    fontSize = 12.sp,
                )
            }
            LiquidToggle(
                checked = smartGuard.enabled,
                onCheckedChange = { enabled ->
                    onSmartGuardChange(smartGuard.copy(enabled = enabled))
                },
                backdrop = cardBackdrop,
                accentColor = CoolerPalette.EmeraldOk,
                appearance = appearance,
            )
        }

        if (smartGuard.enabled) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Mục tiêu nhiệt độ máy",
                    color = appearance.secondaryInk,
                    fontSize = 13.sp,
                )
                Text(
                    text = "${smartGuard.targetPhoneC}°C",
                    color = CoolerPalette.EmeraldOk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            LiquidSlider(
                value = smartGuard.targetPhoneC.toFloat(),
                onValueChange = { target ->
                    onSmartGuardChange(smartGuard.copy(targetPhoneC = target.roundToInt()))
                },
                backdrop = cardBackdrop,
                valueRange = 28f..45f,
                accentColor = CoolerPalette.EmeraldOk,
                appearance = appearance,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Chống đọng sương (< 2°C)",
                    color = appearance.secondaryInk,
                    fontSize = 13.sp,
                )
                LiquidToggle(
                    checked = smartGuard.antiCondensation,
                    onCheckedChange = { anti ->
                        onSmartGuardChange(smartGuard.copy(antiCondensation = anti))
                    },
                    backdrop = cardBackdrop,
                    accentColor = CoolerPalette.FrostTeal,
                    appearance = appearance,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Nhớ thiết lập lần cuối",
                    color = appearance.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Tự khôi phục chế độ, quạt & LED khi bật / kết nối lại",
                    color = appearance.secondaryInk,
                    fontSize = 12.sp,
                )
            }
            LiquidToggle(
                checked = rememberLastSetup,
                onCheckedChange = onRememberLastSetupChange,
                backdrop = cardBackdrop,
                accentColor = CoolerPalette.ArcticCyan,
                appearance = appearance,
            )
        }
    }
}
