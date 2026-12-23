package app.ruslin.cooler.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.painterResource
import app.ruslin.cooler.R
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.ruslin.cooler.core.ConnectionState
import app.ruslin.cooler.core.CoolerMode
import app.ruslin.cooler.core.CoolerUiState
import app.ruslin.cooler.core.LedMode
import app.ruslin.cooler.core.ScannedCoolerDevice
import app.ruslin.cooler.core.SmartGuardConfig
import app.ruslin.cooler.ui.components.CoolingControlCard
import app.ruslin.cooler.ui.components.DevicePickerSheet
import app.ruslin.cooler.ui.components.LedControlCard
import app.ruslin.cooler.ui.components.ThermalHeroCard
import app.ruslin.cooler.ui.theme.CoolerPalette
import app.ruslin.glass.components.LiquidButton
import app.ruslin.glass.components.LiquidCard
import app.ruslin.glass.components.LiquidConfirmationModal
import app.ruslin.glass.components.LiquidModalPosition
import app.ruslin.glass.core.backdropSource
import app.ruslin.glass.core.rememberGlassBackdrop
import app.ruslin.glass.theme.rememberRegularGlassAppearance

@Composable
fun CoolerDashboardScreen(
    state: CoolerUiState,
    hasBlePermissions: Boolean,
    onRequestPermissions: () -> Unit,
    onStartScan: () -> Unit,
    onConnectDevice: (ScannedCoolerDevice) -> Unit,
    onDisconnect: () -> Unit,
    onTogglePower: (Boolean) -> Unit,
    onToggleDnd: (Boolean) -> Unit,
    onSelectMode: (CoolerMode) -> Unit,
    onFanSpeedChange: (Int) -> Unit,
    onSetTurbo: (Boolean) -> Unit,
    onSmartGuardChange: (SmartGuardConfig) -> Unit,
    onRememberLastSetupChange: (Boolean) -> Unit,
    onSelectLedMode: (LedMode) -> Unit,
    onLedColorChange: (Int, Int, Int) -> Unit,
    onLedBrightnessChange: (Int) -> Unit,
) {
    val baseBackdrop = rememberGlassBackdrop(backgroundColor = Color.Black)
    val screenBackdrop = rememberGlassBackdrop(backgroundColor = Color.Black)
    val appearance = rememberRegularGlassAppearance(isDark = true)
    val scrollState = rememberScrollState()

    var showScanner by remember { mutableStateOf(false) }
    var showTurboConfirm by remember { mutableStateOf(false) }

    val connected = state.connectionState == ConnectionState.CONNECTED

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Screen-level backdrop captures both black canvas and live scrolling dashboard cards
        //    so modals & bottom sheets refract and blur the real content behind them.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .backdropSource(screenBackdrop, enabled = { showScanner || showTurboConfirm }),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .backdropSource(baseBackdrop),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Top bar: device status pill + scan/connect button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "RusLin Cooler",
                            color = appearance.ink,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val dotColor = when (state.connectionState) {
                                ConnectionState.CONNECTED -> CoolerPalette.EmeraldOk
                                ConnectionState.CONNECTING, ConnectionState.SCANNING -> CoolerPalette.WarmAmber
                                ConnectionState.DISCONNECTED -> appearance.secondaryInk
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                            Text(
                                text = when (state.connectionState) {
                                    ConnectionState.CONNECTED -> state.deviceName ?: "Đã kết nối"
                                    ConnectionState.CONNECTING -> "Đang kết nối ${state.deviceName ?: ""}..."
                                    ConnectionState.SCANNING -> "Đang tìm sò Kiri..."
                                    ConnectionState.DISCONNECTED -> "Chưa kết nối"
                                },
                                color = appearance.secondaryInk,
                                fontSize = 13.sp,
                            )
                        }
                    }

                    LiquidButton(
                        onClick = {
                            if (!hasBlePermissions) {
                                onRequestPermissions()
                            } else if (connected) {
                                onDisconnect()
                            } else {
                                onStartScan()
                                showScanner = true
                            }
                        },
                        backdrop = baseBackdrop,
                        tint = if (connected) CoolerPalette.EmeraldOk else CoolerPalette.ArcticCyan,
                        appearance = appearance,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (connected) R.drawable.ic_bluetooth else R.drawable.ic_bluetooth_searching,
                            ),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = when {
                                !hasBlePermissions -> "Cấp quyền"
                                connected -> "Ngắt"
                                else -> "Kết nối"
                            },
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                if (state.lastError != null) {
                    LiquidCard(
                        backdrop = baseBackdrop,
                        appearance = appearance,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.lastError,
                            color = CoolerPalette.WarmAmber,
                            fontSize = 13.sp,
                        )
                    }
                }

                // Thermal hero card with live temp, wattage, phone temp, and sparkline
                ThermalHeroCard(
                    backdrop = baseBackdrop,
                    appearance = appearance,
                    connectionState = state.connectionState,
                    status = state.status,
                    phoneThermal = state.phoneThermal,
                    coolerHistory = state.coolerHistory,
                )

                // Quick Power & DND Light actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LiquidButton(
                        onClick = { onTogglePower(!state.status.powerOn) },
                        enabled = connected,
                        backdrop = baseBackdrop,
                        tint = if (state.status.powerOn) CoolerPalette.DeepCobalt else Color.Unspecified,
                        appearance = appearance,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_power),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (state.status.powerOn) "Đang bật" else "Đã tắt",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    LiquidButton(
                        onClick = { onToggleDnd(!state.led.isDndOff) },
                        enabled = connected,
                        backdrop = baseBackdrop,
                        tint = if (state.led.isDndOff) CoolerPalette.WarmAmber else Color.Unspecified,
                        appearance = appearance,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_nights_stay),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (state.led.isDndOff) "Đèn: Tắt" else "Tắt đèn",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                // Cooling modes, fan speed, turbo, and Smart Guard
                CoolingControlCard(
                    backdrop = baseBackdrop,
                    appearance = appearance,
                    currentMode = state.status.mode,
                    fanPct = state.status.fanPct,
                    smartGuard = state.smartGuard,
                    rememberLastSetup = state.rememberLastSetup,
                    onSelectMode = onSelectMode,
                    onFanSpeedChange = onFanSpeedChange,
                    onRequestTurbo = { enable ->
                        if (enable) {
                            showTurboConfirm = true
                        } else {
                            onSetTurbo(false)
                        }
                    },
                    onSmartGuardChange = onSmartGuardChange,
                    onRememberLastSetupChange = onRememberLastSetupChange,
                )

                // RGB LED mode selector, HSV color wheel, and brightness
                LedControlCard(
                    backdrop = baseBackdrop,
                    appearance = appearance,
                    led = state.led,
                    onSelectMode = onSelectLedMode,
                    onColorChange = onLedColorChange,
                    onBrightnessChange = onLedBrightnessChange,
                )

                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        // 2. Modals placed outside screenBackdrop so they refract & blur the live dashboard
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(25f),
        ) {
            DevicePickerSheet(
                visible = showScanner,
                onDismiss = { showScanner = false },
                backdrop = screenBackdrop,
                appearance = appearance,
                connectionState = state.connectionState,
                devices = state.scannedDevices,
                onStartScan = onStartScan,
                onConnectDevice = onConnectDevice,
            )

            LiquidConfirmationModal(
                visible = showTurboConfirm,
                onCancel = { showTurboConfirm = false },
                onConfirm = {
                    showTurboConfirm = false
                    onSetTurbo(true)
                },
                backdrop = screenBackdrop,
                title = "Bật chế độ siêu tốc?",
                message = "Quạt sẽ chạy ở mức 100% công suất và độ ồn sẽ tăng đáng kể.",
                confirmText = "Bật 100%",
                cancelText = "Hủy",
                position = LiquidModalPosition.Center,
                accentColor = CoolerPalette.DeepCobalt,
                appearance = appearance,
            )
        }
    }
}
