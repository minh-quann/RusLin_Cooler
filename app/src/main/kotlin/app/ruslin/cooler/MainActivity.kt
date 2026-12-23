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
import app.ruslin.cooler.ble.CoolerServiceClient
import app.ruslin.cooler.ui.CoolerDashboardScreen

class MainActivity : ComponentActivity() {
    private var hasBlePermissions by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        hasBlePermissions = checkBlePermissions()
        if (hasBlePermissions) {
            CoolerServiceClient.bind(this, autoConnect = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasBlePermissions = checkBlePermissions()
        if (!hasBlePermissions) {
            requestRequiredPermissions()
        }

        setContent {
            val state by CoolerServiceClient.uiState.collectAsState()
            CoolerDashboardScreen(
                state = state,
                hasBlePermissions = hasBlePermissions,
                onRequestPermissions = { requestRequiredPermissions() },
                onStartScan = { CoolerServiceClient.startScan(autoConnectFirst = false) },
                onConnectDevice = { dev -> CoolerServiceClient.connect(dev.address, dev.name) },
                onDisconnect = { CoolerServiceClient.disconnect() },
                onTogglePower = { on -> CoolerServiceClient.setPower(on) },
                onToggleDnd = { dnd -> CoolerServiceClient.setDndLightOff(dnd) },
                onSelectMode = { mode -> CoolerServiceClient.setMode(mode) },
                onFanSpeedChange = { pct -> CoolerServiceClient.setFanSpeed(pct) },
                onSetTurbo = { enable -> CoolerServiceClient.setTurbo(enable) },
                onSmartGuardChange = { cfg -> CoolerServiceClient.updateSmartGuard(cfg) },
                onRememberLastSetupChange = { enabled -> CoolerServiceClient.setRememberLastSetup(enabled) },
                onSelectLedMode = { mode -> CoolerServiceClient.setLedMode(mode) },
                onLedColorChange = { r, g, b -> CoolerServiceClient.setLedColor(r, g, b) },
                onLedBrightnessChange = { pct -> CoolerServiceClient.setLedBrightness(pct) },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        hasBlePermissions = checkBlePermissions()
        CoolerServiceClient.bind(this, autoConnect = hasBlePermissions)
    }

    override fun onStop() {
        super.onStop()
        CoolerServiceClient.unbind()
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
