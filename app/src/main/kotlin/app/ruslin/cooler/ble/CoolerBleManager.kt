package app.ruslin.cooler.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import app.ruslin.cooler.core.ConnectionState
import app.ruslin.cooler.core.CoolerMode
import app.ruslin.cooler.core.CoolerNative
import app.ruslin.cooler.core.CoolerUiState
import app.ruslin.cooler.core.DecodedBlePacket
import app.ruslin.cooler.core.LedMode
import app.ruslin.cooler.core.PhoneThermalState
import app.ruslin.cooler.core.ScannedCoolerDevice
import app.ruslin.cooler.core.SmartGuardConfig
import app.ruslin.cooler.service.CoolerForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Singleton BLE GATT manager for Kiri TH28 Pro Max (`DS*`) coolers.
 * Runs inside the lightweight `:ble` process to minimize background RAM usage,
 * and supports fast active scan + pending low-power GATT auto-reconnect.
 */
@SuppressLint("MissingPermission")
object CoolerBleManager {
    private val NUS_SERVICE_UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
    private val NUS_WRITE_UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    private val NUS_NOTIFY_UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    private val CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private const val PREFS_NAME = "ruslin_cooler_prefs"
    private const val KEY_LAST_ADDR = "last_device_address"
    private const val KEY_LAST_NAME = "last_device_name"
    private const val KEY_REMEMBER_SETUP = "remember_last_setup"
    private const val KEY_HAS_SAVED_SETUP = "has_saved_setup"
    private const val KEY_POWER_ON = "setup_power_on"
    private const val KEY_MODE_CODE = "setup_mode_code"
    private const val KEY_FAN_PCT = "setup_fan_pct"
    private const val KEY_LED_MODE_CODE = "setup_led_mode_code"
    private const val KEY_LED_BRIGHT = "setup_led_brightness"
    private const val KEY_LED_R = "setup_led_r"
    private const val KEY_LED_G = "setup_led_g"
    private const val KEY_LED_B = "setup_led_b"
    private const val KEY_SMART_ENABLED = "setup_smart_enabled"
    private const val KEY_SMART_TARGET_C = "setup_smart_target_c"
    private const val KEY_SMART_ANTI_COND = "setup_smart_anti_cond"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seqCounter = AtomicInteger(1)
    private val writeQueue = Channel<ByteArray>(capacity = 64)

    private val _uiState = MutableStateFlow(CoolerUiState())
    val uiState: StateFlow<CoolerUiState> = _uiState.asStateFlow()

    private var appContext: Context? = null
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var activeDeviceId: ByteArray? = null
    private var lastNonZeroBrightness: Int = 100

    @Volatile
    private var uiForeground: Boolean = false

    @Volatile
    private var userInitiatedDisconnect: Boolean = false

    private var scanJob: Job? = null
    private var pollJob: Job? = null
    private var writerJob: Job? = null
    private var phoneMonitorJob: Job? = null
    private var reconnectJob: Job? = null
    private var activeScanCallback: ScanCallback? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        loadSavedSetup(context.applicationContext)
        startWriterLoop()
    }

    fun setUiForeground(foreground: Boolean) {
        uiForeground = foreground
        if (foreground) {
            startPhoneTempMonitorLoop()
            if (_uiState.value.connectionState == ConnectionState.CONNECTED) {
                _uiState.update {
                    it.copy(
                        coolerHistory = CoolerNative.getCoolerHistory(),
                        phoneHistoryDc = CoolerNative.getPhoneHistory(),
                    )
                }
            }
        } else {
            phoneMonitorJob?.cancel()
            phoneMonitorJob = null
        }
    }

    private fun loadSavedSetup(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val remember = prefs.getBoolean(KEY_REMEMBER_SETUP, true)
        val hasSaved = prefs.getBoolean(KEY_HAS_SAVED_SETUP, false)
        val lastAddr = prefs.getString(KEY_LAST_ADDR, null)
        val lastName = prefs.getString(KEY_LAST_NAME, null)
        if (!hasSaved) {
            _uiState.update {
                it.copy(
                    rememberLastSetup = remember,
                    deviceAddress = lastAddr,
                    deviceName = lastName,
                )
            }
            return
        }
        val powerOn = prefs.getBoolean(KEY_POWER_ON, true)
        val mode = CoolerMode.fromCode(prefs.getInt(KEY_MODE_CODE, CoolerMode.L3.code))
        val fanPct = prefs.getInt(KEY_FAN_PCT, 50).coerceIn(0, 100)
        val ledMode = LedMode.fromCode(prefs.getInt(KEY_LED_MODE_CODE, LedMode.RAINBOW.code))
        val ledBright = prefs.getInt(KEY_LED_BRIGHT, 100).coerceIn(0, 100)
        if (ledBright > 0) lastNonZeroBrightness = ledBright
        val ledR = prefs.getInt(KEY_LED_R, 0x38).coerceIn(0, 255)
        val ledG = prefs.getInt(KEY_LED_G, 0xBD).coerceIn(0, 255)
        val ledB = prefs.getInt(KEY_LED_B, 0xF8).coerceIn(0, 255)
        val smartCfg = SmartGuardConfig(
            enabled = prefs.getBoolean(KEY_SMART_ENABLED, false),
            targetPhoneC = prefs.getInt(KEY_SMART_TARGET_C, 36).coerceIn(28, 45),
            antiCondensation = prefs.getBoolean(KEY_SMART_ANTI_COND, true),
        )
        _uiState.update { state ->
            state.copy(
                deviceAddress = lastAddr,
                deviceName = lastName,
                rememberLastSetup = remember,
                status = state.status.copy(powerOn = powerOn, mode = mode, fanPct = fanPct),
                led = state.led.copy(
                    brightness = ledBright,
                    mode = ledMode,
                    r = ledR,
                    g = ledG,
                    b = ledB,
                ),
                smartGuard = smartCfg,
            )
        }
    }

    private fun saveCurrentSetup() {
        val ctx = appContext ?: return
        val state = _uiState.value
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_REMEMBER_SETUP, state.rememberLastSetup)
            .putBoolean(KEY_HAS_SAVED_SETUP, true)
            .putBoolean(KEY_POWER_ON, state.status.powerOn)
            .putInt(KEY_MODE_CODE, state.status.mode.code)
            .putInt(KEY_FAN_PCT, state.status.fanPct)
            .putInt(KEY_LED_MODE_CODE, state.led.mode.code)
            .putInt(KEY_LED_BRIGHT, state.led.brightness)
            .putInt(KEY_LED_R, state.led.r)
            .putInt(KEY_LED_G, state.led.g)
            .putInt(KEY_LED_B, state.led.b)
            .putBoolean(KEY_SMART_ENABLED, state.smartGuard.enabled)
            .putInt(KEY_SMART_TARGET_C, state.smartGuard.targetPhoneC)
            .putBoolean(KEY_SMART_ANTI_COND, state.smartGuard.antiCondensation)
            .apply()
    }

    private fun nextSeq(): Int = seqCounter.getAndIncrement() and 0xFF
    private fun nextTs(): Int = (SystemClock.uptimeMillis() and 0xFFFF).toInt()

    private fun adapter(): BluetoothAdapter? {
        val ctx = appContext ?: return null
        val mgr = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return mgr?.adapter
    }

    fun getLastSavedDevice(context: Context): Pair<String, String>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val addr = prefs.getString(KEY_LAST_ADDR, null) ?: return null
        val name = prefs.getString(KEY_LAST_NAME, null) ?: return null
        return addr to name
    }

    private fun saveLastDevice(address: String, name: String) {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(KEY_LAST_ADDR, address)
            ?.putString(KEY_LAST_NAME, name)
            ?.apply()
    }

    /**
     * Automatically connects to the saved cooler (or any nearby `DS*` cooler):
     * runs a fast 4-second low-latency scan first, then falls back to Android's
     * low-power pending GATT autoConnect (`autoConnect=true`) so plugging in the
     * cooler connects automatically without user interaction.
     */
    fun autoConnect(context: Context) {
        init(context)
        userInitiatedDisconnect = false
        val cur = _uiState.value.connectionState
        if (cur == ConnectionState.CONNECTED || cur == ConnectionState.CONNECTING) return

        val saved = getLastSavedDevice(context)
        startScanInternal(
            autoConnectFirst = true,
            preferredAddress = saved?.first,
            timeoutMs = 4_000L,
            onTimeoutWithoutDevice = {
                if (!userInitiatedDisconnect && saved != null && gatt == null) {
                    connect(saved.first, saved.second, autoReconnect = true)
                }
            },
        )
    }

    fun reconnectLast(context: Context): Boolean {
        init(context)
        val (addr, name) = getLastSavedDevice(context) ?: return false
        userInitiatedDisconnect = false
        connect(addr, name, autoReconnect = false)
        return true
    }

    fun startScan(autoConnectFirst: Boolean = false) {
        if (autoConnectFirst) userInitiatedDisconnect = false
        startScanInternal(
            autoConnectFirst = autoConnectFirst,
            preferredAddress = appContext?.let { getLastSavedDevice(it)?.first },
            timeoutMs = 10_000L,
            onTimeoutWithoutDevice = null,
        )
    }

    private fun startScanInternal(
        autoConnectFirst: Boolean,
        preferredAddress: String?,
        timeoutMs: Long,
        onTimeoutWithoutDevice: (() -> Unit)?,
    ) {
        val btAdapter = adapter()
        if (btAdapter == null || !btAdapter.isEnabled) {
            _uiState.update { it.copy(lastError = "Bluetooth chưa bật") }
            return
        }
        val scanner: BluetoothLeScanner = btAdapter.bluetoothLeScanner ?: run {
            _uiState.update { it.copy(lastError = "Không khởi tạo được BLE Scanner") }
            return
        }

        stopScan()
        _uiState.update {
            it.copy(
                connectionState = if (it.connectionState == ConnectionState.CONNECTED) {
                    ConnectionState.CONNECTED
                } else {
                    ConnectionState.SCANNING
                },
                scannedDevices = emptyList(),
                lastError = null,
            )
        }

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val name = result.scanRecord?.deviceName ?: dev.name ?: return
                if (!name.startsWith("DS")) return
                if (CoolerNative.parseDeviceId(name) == null) return

                val entry = ScannedCoolerDevice(name = name, address = dev.address, rssi = result.rssi)
                _uiState.update { state ->
                    val filtered = state.scannedDevices.filterNot { it.address == entry.address }
                    state.copy(scannedDevices = (filtered + entry).sortedByDescending { it.rssi })
                }

                if (autoConnectFirst && gatt == null) {
                    val isPreferred = preferredAddress == null || dev.address == preferredAddress
                    if (isPreferred) {
                        stopScan()
                        connect(dev.address, name, autoReconnect = false)
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.DISCONNECTED,
                        lastError = "Lỗi quét BLE ($errorCode)",
                    )
                }
            }
        }
        activeScanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, callback)

        scanJob = scope.launch {
            delay(timeoutMs)
            val foundAny = _uiState.value.scannedDevices.isNotEmpty()
            val firstFound = _uiState.value.scannedDevices.firstOrNull()
            stopScan()
            if (autoConnectFirst && !userInitiatedDisconnect && gatt == null) {
                if (foundAny && firstFound != null) {
                    connect(firstFound.address, firstFound.name, autoReconnect = false)
                } else {
                    onTimeoutWithoutDevice?.invoke()
                }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        val cb = activeScanCallback ?: return
        activeScanCallback = null
        try {
            adapter()?.bluetoothLeScanner?.stopScan(cb)
        } catch (_: Exception) {
        }
        _uiState.update { state ->
            if (state.connectionState == ConnectionState.SCANNING) {
                state.copy(connectionState = ConnectionState.DISCONNECTED)
            } else {
                state
            }
        }
    }

    fun connect(address: String, name: String, autoReconnect: Boolean = false) {
        stopScan()
        reconnectJob?.cancel()
        reconnectJob = null
        userInitiatedDisconnect = false

        val ctx = appContext ?: return
        val btAdapter = adapter() ?: return
        val parsedId = CoolerNative.parseDeviceId(name)
        if (parsedId == null) {
            _uiState.update { it.copy(lastError = "Tên thiết bị không hợp lệ: $name") }
            return
        }

        disconnectInternal(keepError = false, stopService = false)
        activeDeviceId = parsedId
        saveLastDevice(address, name)

        _uiState.update {
            it.copy(
                connectionState = ConnectionState.CONNECTING,
                deviceName = name,
                deviceAddress = address,
                lastError = null,
            )
        }

        val device: BluetoothDevice = btAdapter.getRemoteDevice(address)
        gatt = device.connectGatt(ctx, autoReconnect, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        userInitiatedDisconnect = true
        reconnectJob?.cancel()
        reconnectJob = null
        disconnectInternal(keepError = false, stopService = true)
    }

    private fun disconnectInternal(keepError: Boolean, stopService: Boolean) {
        pollJob?.cancel()
        pollJob = null
        writeChar = null
        activeDeviceId = null
        CoolerNative.resetSmartControl()
        CoolerNative.clearTempHistory()

        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null

        if (stopService) {
            appContext?.let { CoolerForegroundService.stop(it) }
        }
        _uiState.update { state ->
            state.copy(
                connectionState = ConnectionState.DISCONNECTED,
                coolerHistory = emptyList(),
                phoneHistoryDc = emptyList(),
                lastError = if (keepError) state.lastError else null,
            )
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.requestMtu(131)
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val shouldAutoRetry = !userInitiatedDisconnect
                disconnectInternal(
                    keepError = status != BluetoothGatt.GATT_SUCCESS && !shouldAutoRetry,
                    stopService = !shouldAutoRetry,
                )
                if (shouldAutoRetry) {
                    scheduleAutoReconnect()
                } else if (status != BluetoothGatt.GATT_SUCCESS) {
                    _uiState.update { it.copy(lastError = "Mất kết nối BLE (status=$status)") }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                _uiState.update { it.copy(lastError = "Không tìm thấy dịch vụ GATT") }
                return
            }
            val service = g.getService(NUS_SERVICE_UUID) ?: run {
                _uiState.update { it.copy(lastError = "Thiếu dịch vụ Nordic UART") }
                return
            }
            val wChar = service.getCharacteristic(NUS_WRITE_UUID)
            val nChar = service.getCharacteristic(NUS_NOTIFY_UUID)
            if (wChar == null || nChar == null) {
                _uiState.update { it.copy(lastError = "Thiếu characteristic 6e400002/03") }
                return
            }
            writeChar = wChar
            g.setCharacteristicNotification(nChar, true)
            val cccd = nChar.getDescriptor(CCCD_UUID)
            if (cccd != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(cccd)
                }
            } else {
                onReadyForPolling()
            }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (descriptor.uuid == CCCD_UUID) {
                onReadyForPolling()
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            @Suppress("DEPRECATION")
            handleIncomingNotification(characteristic.value ?: return)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleIncomingNotification(value)
        }
    }

    private fun scheduleAutoReconnect() {
        val ctx = appContext ?: return
        val (addr, name) = getLastSavedDevice(ctx) ?: return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(1_500L)
            if (!userInitiatedDisconnect && gatt == null) {
                connect(addr, name, autoReconnect = true)
            }
        }
    }

    private fun onReadyForPolling() {
        _uiState.update { it.copy(connectionState = ConnectionState.CONNECTED, lastError = null) }
        appContext?.let { CoolerForegroundService.start(it) }
        scope.launch {
            val ctx = appContext
            val hasSaved = ctx?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.getBoolean(KEY_HAS_SAVED_SETUP, false) == true
            if (_uiState.value.rememberLastSetup && hasSaved) {
                applySavedSetupOnConnect()
                delay(300L)
            }
            startPollingLoop()
        }
    }

    private fun applySavedSetupOnConnect() {
        val devId = activeDeviceId ?: return
        val state = _uiState.value
        enqueueFrame(CoolerNative.buildSetPower(devId, nextSeq(), nextTs(), state.status.powerOn))
        enqueueFrame(CoolerNative.buildSetMode(devId, nextSeq(), nextTs(), state.status.mode))
        if (state.status.mode == CoolerMode.CUSTOM) {
            enqueueFrame(CoolerNative.buildSetFan(devId, nextSeq(), nextTs(), state.status.fanPct))
        }
        enqueueFrame(
            CoolerNative.buildSetLed(
                devId = devId,
                seq = nextSeq(),
                ts = nextTs(),
                brightness = state.led.brightness,
                ledMode = state.led.mode,
                speed = state.led.speed,
                r = state.led.r,
                g = state.led.g,
                b = state.led.b,
            ),
        )
    }

    private fun readPhoneThermalWithFallback(): PhoneThermalState {
        val native = CoolerNative.readPhoneTemps()
        if (native.batteryTempDc > 0) return native
        val ctx = appContext ?: return native
        val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val battDc = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        return native.copy(batteryTempDc = battDc.coerceAtLeast(0))
    }

    private fun handleIncomingNotification(bytes: ByteArray) {
        when (val pkt = CoolerNative.decodeFrame(bytes)) {
            is DecodedBlePacket.Status -> {
                val phone = readPhoneThermalWithFallback()
                CoolerNative.pushTempSample(pkt.status.tempC, phone.maxTempDc)
                // Skip allocating history arrays when the UI is in background
                val cHist = if (uiForeground) CoolerNative.getCoolerHistory() else _uiState.value.coolerHistory
                val pHist = if (uiForeground) CoolerNative.getPhoneHistory() else _uiState.value.phoneHistoryDc
                _uiState.update { state ->
                    state.copy(
                        status = pkt.status,
                        phoneThermal = phone,
                        coolerHistory = cHist,
                        phoneHistoryDc = pHist,
                    )
                }
                appContext?.let { CoolerForegroundService.updateNotification(it, _uiState.value) }
                maybeRunSmartGuard(pkt.status.powerOn, pkt.status.tempC, phone.maxTempDc)
            }

            is DecodedBlePacket.Led -> {
                if (pkt.led.brightness > 0) {
                    lastNonZeroBrightness = pkt.led.brightness
                }
                _uiState.update { it.copy(led = pkt.led) }
            }

            is DecodedBlePacket.Ack, null -> Unit
        }
    }

    private fun maybeRunSmartGuard(powerOn: Boolean, coolerTempC: Int, phoneTempDc: Int) {
        val guard = _uiState.value.smartGuard
        if (!guard.enabled || !powerOn || phoneTempDc <= 0) return
        val decision = CoolerNative.evaluateSmartControl(
            phoneTempDc = phoneTempDc,
            coolerTempC = coolerTempC,
            config = guard,
            nowMs = SystemClock.uptimeMillis(),
        )
        if (!decision.shouldApply) return
        if (decision.targetMode == CoolerMode.CUSTOM) {
            setFanSpeed(decision.targetFanPct)
        } else {
            setMode(decision.targetMode)
        }
    }

    private fun startPollingLoop() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && _uiState.value.connectionState == ConnectionState.CONNECTED) {
                val devId = activeDeviceId ?: break
                enqueueFrame(CoolerNative.buildPollStatus(devId, nextSeq(), nextTs()))
                if (uiForeground) {
                    delay(120L)
                    enqueueFrame(CoolerNative.buildPollLed(devId, nextSeq(), nextTs()))
                    delay(880L)
                } else {
                    val intervalMs = if (_uiState.value.smartGuard.enabled) 1_500L else 2_500L
                    delay(intervalMs)
                }
            }
        }
    }

    private fun startPhoneTempMonitorLoop() {
        if (phoneMonitorJob?.isActive == true) return
        phoneMonitorJob = scope.launch {
            while (isActive && uiForeground) {
                if (_uiState.value.connectionState != ConnectionState.CONNECTED) {
                    val temps = readPhoneThermalWithFallback()
                    _uiState.update { it.copy(phoneThermal = temps) }
                }
                delay(2_000L)
            }
        }
    }

    private fun startWriterLoop() {
        writerJob?.cancel()
        writerJob = scope.launch {
            for (payload in writeQueue) {
                val g = gatt ?: continue
                val ch = writeChar ?: continue
                if (payload.isEmpty()) continue
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        g.writeCharacteristic(
                            ch,
                            payload,
                            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                        @Suppress("DEPRECATION")
                        ch.value = payload
                        @Suppress("DEPRECATION")
                        g.writeCharacteristic(ch)
                    }
                } catch (_: Exception) {
                }
                delay(65L)
            }
        }
    }

    private fun enqueueFrame(frame: ByteArray) {
        if (frame.isNotEmpty()) {
            writeQueue.trySend(frame)
        }
    }

    fun setPower(on: Boolean) {
        val devId = activeDeviceId ?: return
        enqueueFrame(CoolerNative.buildSetPower(devId, nextSeq(), nextTs(), on))
        _uiState.update { it.copy(status = it.status.copy(powerOn = on)) }
        saveCurrentSetup()
    }

    fun setMode(mode: CoolerMode) {
        val devId = activeDeviceId ?: return
        enqueueFrame(CoolerNative.buildSetMode(devId, nextSeq(), nextTs(), mode))
        _uiState.update { it.copy(status = it.status.copy(mode = mode)) }
        saveCurrentSetup()
    }

    fun setFanSpeed(pct: Int) {
        val devId = activeDeviceId ?: return
        val clamped = pct.coerceIn(0, 100)
        if (_uiState.value.status.mode != CoolerMode.CUSTOM) {
            enqueueFrame(CoolerNative.buildSetMode(devId, nextSeq(), nextTs(), CoolerMode.CUSTOM))
        }
        enqueueFrame(CoolerNative.buildSetFan(devId, nextSeq(), nextTs(), clamped))
        _uiState.update {
            it.copy(status = it.status.copy(mode = CoolerMode.CUSTOM, fanPct = clamped))
        }
        saveCurrentSetup()
    }

    fun setTurbo(enabled: Boolean) {
        setFanSpeed(if (enabled) 100 else 50)
    }

    fun setDndLightOff(enabled: Boolean) {
        val current = _uiState.value.led
        val targetBrightness = if (enabled) 0 else lastNonZeroBrightness.coerceIn(10, 100)
        sendLedFrame(
            brightness = targetBrightness,
            mode = current.mode,
            speed = current.speed,
            r = current.r,
            g = current.g,
            b = current.b,
        )
    }

    fun setLedMode(mode: LedMode) {
        val current = _uiState.value.led
        val brightness = if (current.brightness == 0) lastNonZeroBrightness else current.brightness
        sendLedFrame(brightness, mode, current.speed, current.r, current.g, current.b)
    }

    fun setLedColor(r: Int, g: Int, b: Int) {
        val current = _uiState.value.led
        val brightness = if (current.brightness == 0) lastNonZeroBrightness else current.brightness
        val mode = if (current.mode.supportsColor) current.mode else LedMode.MONO
        sendLedFrame(brightness, mode, current.speed, r, g, b)
    }

    fun setLedBrightness(pct: Int) {
        val current = _uiState.value.led
        val clamped = pct.coerceIn(0, 100)
        if (clamped > 0) lastNonZeroBrightness = clamped
        sendLedFrame(clamped, current.mode, current.speed, current.r, current.g, current.b)
    }

    private fun sendLedFrame(
        brightness: Int,
        mode: LedMode,
        speed: Int,
        r: Int,
        g: Int,
        b: Int,
    ) {
        val devId = activeDeviceId ?: return
        enqueueFrame(
            CoolerNative.buildSetLed(
                devId = devId,
                seq = nextSeq(),
                ts = nextTs(),
                brightness = brightness,
                ledMode = mode,
                speed = speed,
                r = r,
                g = g,
                b = b,
            ),
        )
        _uiState.update {
            it.copy(
                led = it.led.copy(
                    brightness = brightness.coerceIn(0, 100),
                    mode = mode,
                    speed = speed,
                    r = r.coerceIn(0, 255),
                    g = g.coerceIn(0, 255),
                    b = b.coerceIn(0, 255),
                ),
            )
        }
        saveCurrentSetup()
    }

    fun updateSmartGuard(config: SmartGuardConfig) {
        if (!config.enabled) {
            CoolerNative.resetSmartControl()
        }
        _uiState.update { it.copy(smartGuard = config) }
        saveCurrentSetup()
    }

    fun setRememberLastSetup(enabled: Boolean) {
        _uiState.update { it.copy(rememberLastSetup = enabled) }
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putBoolean(KEY_REMEMBER_SETUP, enabled)
            ?.apply()
        if (enabled) {
            saveCurrentSetup()
        }
    }
}
