package app.ruslin.cooler

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.ruslin.cooler.ble.CoolerBleManager
import app.ruslin.cooler.ui.CoolerDashboardScreen

class MainActivity : ComponentActivity() {
    private var hasBlePermissions by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        hasBlePermissions = checkBlePermissions()
        if (hasBlePermissions) {
            autoConnectOnLaunch()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        CoolerBleManager.init(this)

        hasBlePermissions = checkBlePermissions()
        if (hasBlePermissions) {
            autoConnectOnLaunch()
        } else {
            requestRequiredPermissions()
        }

        setContent {
            val state by CoolerBleManager.uiState.collectAsState()
            CoolerDashboardScreen(
                state = state,
                hasBlePermissions = hasBlePermissions,
                onRequestPermissions = { requestRequiredPermissions() },
                onStartScan = { CoolerBleManager.startScan(autoConnectFirst = false) },
                onConnectDevice = { dev -> CoolerBleManager.connect(dev.address, dev.name) },
                onDisconnect = { CoolerBleManager.disconnect() },
                onTogglePower = { on -> CoolerBleManager.setPower(on) },
                onToggleDnd = { dnd -> CoolerBleManager.setDndLightOff(dnd) },
                onSelectMode = { mode -> CoolerBleManager.setMode(mode) },
                onFanSpeedChange = { pct -> CoolerBleManager.setFanSpeed(pct) },
                onSetTurbo = { enable -> CoolerBleManager.setTurbo(enable) },
                onSmartGuardChange = { cfg -> CoolerBleManager.updateSmartGuard(cfg) },
                onRememberLastSetupChange = { enabled -> CoolerBleManager.setRememberLastSetup(enabled) },
                onSelectLedMode = { mode -> CoolerBleManager.setLedMode(mode) },
                onLedColorChange = { r, g, b -> CoolerBleManager.setLedColor(r, g, b) },
                onLedBrightnessChange = { pct -> CoolerBleManager.setLedBrightness(pct) },
            )
        }
    }

    private fun autoConnectOnLaunch() {
        if (!CoolerBleManager.reconnectLast(this)) {
            CoolerBleManager.startScan(autoConnectFirst = true)
        }
    }

    private fun checkBlePermissions(): Boolean {
        val scanOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        val connOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        return scanOk && connOk
    }

    private fun requestRequiredPermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (perms.isNotEmpty()) {
            permissionLauncher.launch(perms.toTypedArray())
        }
    }
}
