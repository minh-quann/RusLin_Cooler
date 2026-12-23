package app.ruslin.cooler.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ruslin.cooler.core.ConnectionState
import app.ruslin.cooler.core.ScannedCoolerDevice
import app.ruslin.cooler.ui.theme.CoolerPalette
import app.ruslin.glass.components.LiquidBottomSheet
import app.ruslin.glass.components.LiquidButton
import app.ruslin.glass.components.LiquidModalPosition
import app.ruslin.glass.components.LiquidSurface
import app.ruslin.glass.core.ContinuousRoundedRectangle
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.theme.RegularGlassAppearance

@Composable
fun DevicePickerSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    backdrop: GlassBackdrop?,
    appearance: RegularGlassAppearance,
    connectionState: ConnectionState,
    devices: List<ScannedCoolerDevice>,
    onStartScan: () -> Unit,
    onConnectDevice: (ScannedCoolerDevice) -> Unit,
) {
    LiquidBottomSheet(
        visible = visible,
        onDismiss = onDismiss,
        backdrop = backdrop,
        position = LiquidModalPosition.Bottom,
        cornerRadius = 28.dp,
        surfaceColor = Color(0xFF1C1C1E).copy(alpha = 0.72f),
        blurRadius = 18.dp,
        refractionHeight = 16.dp,
        refractionAmount = 32.dp,
        showDragHandle = true,
        enableDragToDismiss = true,
        horizontalPadding = 12.dp,
        bottomPadding = 12.dp,
        appearance = appearance,
    ) { sheetBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Chọn thiết bị tản nhiệt",
                        color = appearance.ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (connectionState == ConnectionState.SCANNING) {
                            "Đang quét BLE (DS*)..."
                        } else {
                            "Tìm thấy ${devices.size} thiết bị tương thích"
                        },
                        color = appearance.secondaryInk,
                        fontSize = 12.sp,
                    )
                }
                LiquidButton(
                    onClick = onStartScan,
                    backdrop = sheetBackdrop,
                    tint = CoolerPalette.ArcticCyan,
                    appearance = appearance,
                ) {
                    Text(
                        text = if (connectionState == ConnectionState.SCANNING) "Đang quét" else "Quét lại",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (devices.isEmpty()) {
                Text(
                    text = "Hãy cấp nguồn cho sò Kiri TH28 Pro Max và đặt gần điện thoại.",
                    color = appearance.secondaryInk,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            } else {
                devices.forEach { dev ->
                    LiquidSurface(
                        backdrop = sheetBackdrop,
                        shape = ContinuousRoundedRectangle(16.dp),
                        appearance = appearance,
                        blurRadius = 6.dp,
                        refractionHeight = 10.dp,
                        refractionAmount = 18.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable {
                                onConnectDevice(dev)
                                onDismiss()
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = dev.name,
                                    color = appearance.ink,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = dev.address,
                                    color = appearance.secondaryInk,
                                    fontSize = 12.sp,
                                )
                            }
                            Text(
                                text = "${dev.rssi} dBm",
                                color = CoolerPalette.ArcticCyan,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
