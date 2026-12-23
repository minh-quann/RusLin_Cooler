package app.ruslin.cooler.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.ruslin.cooler.ble.CoolerBleManager
import app.ruslin.cooler.core.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Quick Settings Tile showing live cooler temperature/wattage and toggling power or reconnecting.
 */
class CoolerQsTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectorJob: Job? = null

    override fun onStartListening() {
        CoolerBleManager.init(this)
        collectorJob?.cancel()
        collectorJob = scope.launch {
            CoolerBleManager.uiState.collect { state ->
                val tile = qsTile ?: return@collect
                val connected = state.connectionState == ConnectionState.CONNECTED
                tile.state = when {
                    connected && state.status.powerOn -> Tile.STATE_ACTIVE
                    connected -> Tile.STATE_INACTIVE
                    else -> Tile.STATE_INACTIVE
                }
                tile.label = if (connected) {
                    "${state.status.tempC}°C · ${state.status.watts}W"
                } else {
                    "Tản nhiệt sò"
                }
                tile.subtitle = when {
                    connected && state.status.powerOn -> "${state.status.mode.label} · ${state.status.fanPct}%"
                    connected -> "Đã tắt"
                    else -> "Chạm để kết nối"
                }
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        collectorJob?.cancel()
        collectorJob = null
    }

    override fun onClick() {
        val state = CoolerBleManager.uiState.value
        if (state.connectionState == ConnectionState.CONNECTED) {
            CoolerBleManager.setPower(!state.status.powerOn)
        } else {
            if (!CoolerBleManager.reconnectLast(this)) {
                CoolerBleManager.startScan(autoConnectFirst = true)
            }
        }
    }
}
