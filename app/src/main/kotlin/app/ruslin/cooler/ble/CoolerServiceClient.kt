package app.ruslin.cooler.ble

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import app.ruslin.cooler.core.ConnectionState
import app.ruslin.cooler.core.CoolerMode
import app.ruslin.cooler.core.CoolerStatus
import app.ruslin.cooler.core.CoolerUiState
import app.ruslin.cooler.core.LedMode
import app.ruslin.cooler.core.LedState
import app.ruslin.cooler.core.PhoneThermalState
import app.ruslin.cooler.core.ScannedCoolerDevice
import app.ruslin.cooler.core.SmartGuardConfig
import app.ruslin.cooler.service.CoolerForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * UI-process IPC client binding to [CoolerForegroundService] in the `:ble` process.
 */
object CoolerServiceClient {
    private val _uiState = MutableStateFlow(CoolerUiState())
    val uiState: StateFlow<CoolerUiState> = _uiState.asStateFlow()

    private var boundContext: Context? = null
    private var serviceMessenger: Messenger? = null
    private var autoConnectOnBind: Boolean = false
    private var isBound: Boolean = false

    private val incomingHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == CoolerForegroundService.MSG_STATE_UPDATE) {
                _uiState.value = decodeStateBundle(msg.data)
            }
        }
    }
    private val replyMessenger = Messenger(incomingHandler)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            serviceMessenger = Messenger(binder)
            send(CoolerForegroundService.MSG_REGISTER_CLIENT, includeReplyTo = true)
            if (autoConnectOnBind) {
                autoConnectOnBind = false
                send(CoolerForegroundService.MSG_AUTO_CONNECT)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceMessenger = null
        }
    }

    fun bind(context: Context, autoConnect: Boolean) {
        val appCtx = context.applicationContext
        boundContext = appCtx
        autoConnectOnBind = autoConnect
        if (!isBound) {
            val intent = Intent(appCtx, CoolerForegroundService::class.java)
            isBound = appCtx.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } else if (serviceMessenger != null) {
            send(CoolerForegroundService.MSG_REGISTER_CLIENT, includeReplyTo = true)
            if (autoConnect) {
                autoConnectOnBind = false
                send(CoolerForegroundService.MSG_AUTO_CONNECT)
            }
        }
    }

    fun unbind() {
        if (isBound) {
            send(CoolerForegroundService.MSG_UNREGISTER_CLIENT)
            try {
                boundContext?.unbindService(connection)
            } catch (_: Exception) {
            }
            isBound = false
            serviceMessenger = null
        }
    }

    fun autoConnect() = send(CoolerForegroundService.MSG_AUTO_CONNECT)
    fun startScan(autoConnectFirst: Boolean = false) =
        send(CoolerForegroundService.MSG_START_SCAN, arg1 = if (autoConnectFirst) 1 else 0)
    fun stopScan() = send(CoolerForegroundService.MSG_STOP_SCAN)

    fun connect(address: String, name: String) {
        val b = Bundle().apply {
            putString(CoolerForegroundService.KEY_ADDR, address)
            putString(CoolerForegroundService.KEY_NAME, name)
        }
        send(CoolerForegroundService.MSG_CONNECT, data = b)
    }

    fun disconnect() = send(CoolerForegroundService.MSG_DISCONNECT)
    fun setPower(on: Boolean) = send(CoolerForegroundService.MSG_SET_POWER, arg1 = if (on) 1 else 0)
    fun setMode(mode: CoolerMode) = send(CoolerForegroundService.MSG_SET_MODE, arg1 = mode.code)
    fun setFanSpeed(pct: Int) = send(CoolerForegroundService.MSG_SET_FAN, arg1 = pct)
    fun setTurbo(enabled: Boolean) = send(CoolerForegroundService.MSG_SET_TURBO, arg1 = if (enabled) 1 else 0)
    fun setDndLightOff(enabled: Boolean) = send(CoolerForegroundService.MSG_SET_DND, arg1 = if (enabled) 1 else 0)
    fun setLedMode(mode: LedMode) = send(CoolerForegroundService.MSG_SET_LED_MODE, arg1 = mode.code)
    fun setLedColor(r: Int, g: Int, b: Int) {
        val packed = ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
        send(CoolerForegroundService.MSG_SET_LED_COLOR, arg1 = packed)
    }
    fun setLedBrightness(pct: Int) = send(CoolerForegroundService.MSG_SET_LED_BRIGHTNESS, arg1 = pct)
    fun updateSmartGuard(config: SmartGuardConfig) {
        val b = Bundle().apply {
            putBoolean(CoolerForegroundService.KEY_ANTI_COND, config.antiCondensation)
        }
        send(
            CoolerForegroundService.MSG_SET_SMART_GUARD,
            arg1 = if (config.enabled) 1 else 0,
            arg2 = config.targetPhoneC,
            data = b,
        )
    }
    fun setRememberLastSetup(enabled: Boolean) =
        send(CoolerForegroundService.MSG_SET_REMEMBER_SETUP, arg1 = if (enabled) 1 else 0)

    private fun send(
        what: Int,
        arg1: Int = 0,
        arg2: Int = 0,
        data: Bundle? = null,
        includeReplyTo: Boolean = false,
    ) {
        val target = serviceMessenger ?: return
        val msg = Message.obtain(null, what, arg1, arg2)
        if (data != null) msg.data = data
        if (includeReplyTo) msg.replyTo = replyMessenger
        try {
            target.send(msg)
        } catch (_: Exception) {
        }
    }

    private fun decodeStateBundle(b: Bundle): CoolerUiState {
        val connIdx = b.getInt("conn", 0).coerceIn(0, ConnectionState.entries.lastIndex)
        val snames = b.getStringArray("snames") ?: emptyArray()
        val saddrs = b.getStringArray("saddrs") ?: emptyArray()
        val srssi = b.getIntArray("srssi") ?: IntArray(0)
        val scanned = snames.indices.map { i ->
            ScannedCoolerDevice(
                name = snames[i],
                address = saddrs.getOrElse(i) { "" },
                rssi = srssi.getOrElse(i) { -99 },
            )
        }
        return CoolerUiState(
            connectionState = ConnectionState.entries[connIdx],
            deviceName = b.getString("dname"),
            deviceAddress = b.getString("daddr"),
            status = CoolerStatus(
                powerOn = b.getBoolean("p_on"),
                mode = CoolerMode.fromCode(b.getInt("mode", CoolerMode.L3.code)),
                tempC = b.getInt("temp"),
                fanPct = b.getInt("fan", 50),
                voltageDv = b.getInt("vdv"),
                watts = b.getInt("watts"),
            ),
            led = LedState(
                brightness = b.getInt("lbright", 100),
                mode = LedMode.fromCode(b.getInt("lmode", LedMode.RAINBOW.code)),
                speed = b.getInt("lspeed", 0x32),
                r = b.getInt("lr", 0x38),
                g = b.getInt("lg", 0xBD),
                b = b.getInt("lb", 0xF8),
            ),
            phoneThermal = PhoneThermalState(
                batteryTempDc = b.getInt("pbatt"),
                socTempDc = b.getInt("psoc"),
            ),
            smartGuard = SmartGuardConfig(
                enabled = b.getBoolean("sgen"),
                targetPhoneC = b.getInt("sgtgt", 36),
                antiCondensation = b.getBoolean("sganti", true),
            ),
            rememberLastSetup = b.getBoolean("rem", true),
            coolerHistory = (b.getIntArray("chist") ?: IntArray(0)).toList(),
            phoneHistoryDc = (b.getIntArray("phist") ?: IntArray(0)).toList(),
            scannedDevices = scanned,
            lastError = b.getString("err"),
        )
    }
}
