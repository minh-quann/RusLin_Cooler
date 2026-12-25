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
import app.ruslin.cooler.core.CoolerStatus
import app.ruslin.cooler.core.CoolerUiState
import app.ruslin.cooler.core.DecodedBlePacket
import app.ruslin.cooler.core.LedMode
import app.ruslin.cooler.core.LedState
import app.ruslin.cooler.core.PhoneThermalState
import app.ruslin.cooler.core.ScannedCoolerDevice
import app.ruslin.cooler.core.SmartGuardConfig
import app.ruslin.cooler.service.CoolerForegroundService
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.withTimeoutOrNull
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
    private const val KEY_LED_SPEED = "setup_led_speed"
    private const val KEY_LED_R = "setup_led_r"
    private const val KEY_LED_G = "setup_led_g"
    private const val KEY_LED_B = "setup_led_b"
    private const val KEY_SMART_ENABLED = "setup_smart_enabled"
    private const val KEY_SMART_TARGET_C = "setup_smart_target_c"
    private const val KEY_SMART_ANTI_COND = "setup_smart_anti_cond"
    private const val PENDING_CMD_HOLD_MS = 1_600L

    private data class SavedSetup(
        val hasSaved: Boolean = false,
        val powerOn: Boolean = true,
        val mode: CoolerMode = CoolerMode.L3,
        val fanPct: Int = 50,
        val ledMode: LedMode = LedMode.RAINBOW,
        val ledBrightness: Int = 100,
        val ledSpeed: Int = 50,
        val ledR: Int = 0x38,
        val ledG: Int = 0xBD,
        val ledB: Int = 0xF8,
        val smartGuard: SmartGuardConfig = SmartGuardConfig(),
    )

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
    private var savedSetup: SavedSetup = SavedSetup()
    private var lastReportedPowerOn: Boolean? = null
    private var lastReportedMode: CoolerMode? = null
    private var lastSmartGuardApplyMs: Long = 0L

    @Volatile
    private var pendingPower: Boolean? = null
    private var pendingPowerUntilMs: Long = 0L

    @Volatile
    private var pendingMode: CoolerMode? = null
    private var pendingModeUntilMs: Long = 0L

    @Volatile
    private var pendingFanPct: Int? = null
    private var pendingFanUntilMs: Long = 0L

    @Volatile
    private var pendingLed: LedState? = null
    private var pendingLedUntilMs: Long = 0L

    @Volatile
    private var initialStatusProbe: CompletableDeferred<CoolerStatus>? = null

    @Volatile
    private var initialLedProbe: CompletableDeferred<LedState>? = null

    @Volatile
    private var restoringSetup: Boolean = false

    @Volatile
    private var servicesDiscovered: Boolean = false

    @Volatile
    private var uiForeground: Boolean = false

    @Volatile
    private var userInitiatedDisconnect: Boolean = false

    private var scanJob: Job? = null
    private var pollJob: Job? = null
    private var restoreJob: Job? = null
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
            savedSetup = SavedSetup(hasSaved = false)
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
        val ledSpeed = prefs.getInt(KEY_LED_SPEED, 50).coerceIn(0, 100)
        if (ledBright > 0) lastNonZeroBrightness = ledBright
        val ledR = prefs.getInt(KEY_LED_R, 0x38).coerceIn(0, 255)
        val ledG = prefs.getInt(KEY_LED_G, 0xBD).coerceIn(0, 255)
        val ledB = prefs.getInt(KEY_LED_B, 0xF8).coerceIn(0, 255)
        val smartCfg = SmartGuardConfig(
            enabled = prefs.getBoolean(KEY_SMART_ENABLED, false),
            targetPhoneC = prefs.getInt(KEY_SMART_TARGET_C, 36).coerceIn(28, 45),
            antiCondensation = prefs.getBoolean(KEY_SMART_ANTI_COND, true),
        )
        savedSetup = SavedSetup(
            hasSaved = true,
            powerOn = powerOn,
            mode = mode,
            fanPct = fanPct,
            ledMode = ledMode,
            ledBrightness = ledBright,
            ledSpeed = ledSpeed,
            ledR = ledR,
            ledG = ledG,
            ledB = ledB,
            smartGuard = smartCfg,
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
                    speed = ledSpeed,
                    r = ledR,
                    g = ledG,
                    b = ledB,
                ),
                smartGuard = smartCfg,
            )
        }
    }

    private fun persistSavedSetup(setup: SavedSetup) {
        val ctx = appContext ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_REMEMBER_SETUP, _uiState.value.rememberLastSetup)
            .putBoolean(KEY_HAS_SAVED_SETUP, setup.hasSaved)
            .putBoolean(KEY_POWER_ON, setup.powerOn)
            .putInt(KEY_MODE_CODE, setup.mode.code)
            .putInt(KEY_FAN_PCT, setup.fanPct)
            .putInt(KEY_LED_MODE_CODE, setup.ledMode.code)
            .putInt(KEY_LED_BRIGHT, setup.ledBrightness)
            .putInt(KEY_LED_SPEED, setup.ledSpeed)
            .putInt(KEY_LED_R, setup.ledR)
            .putInt(KEY_LED_G, setup.ledG)
            .putInt(KEY_LED_B, setup.ledB)
            .putBoolean(KEY_SMART_ENABLED, setup.smartGuard.enabled)
            .putInt(KEY_SMART_TARGET_C, setup.smartGuard.targetPhoneC)
            .putBoolean(KEY_SMART_ANTI_COND, setup.smartGuard.antiCondensation)
            .apply()
    }

    private fun updateSavedSetup(transform: (SavedSetup) -> SavedSetup) {
        val next = transform(savedSetup).copy(hasSaved = true)
        savedSetup = next
        persistSavedSetup(next)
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
        servicesDiscovered = false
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
        cancelRestore(resumePolling = false)
        pollJob?.cancel()
        pollJob = null
        writeChar = null
        activeDeviceId = null
        lastReportedPowerOn = null
        lastReportedMode = null
        clearPendingCommands()
        initialStatusProbe?.cancel()
        initialStatusProbe = null
        initialLedProbe?.cancel()
        initialLedProbe = null
        servicesDiscovered = false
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

    private fun triggerDiscoverServicesOnce(g: BluetoothGatt) {
        if (servicesDiscovered) return
        servicesDiscovered = true
        g.discoverServices()
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                servicesDiscovered = false
                if (!g.requestMtu(131)) {
                    triggerDiscoverServicesOnce(g)
                } else {
                    scope.launch {
                        delay(800L)
                        if (!servicesDiscovered && gatt === g) {
                            triggerDiscoverServicesOnce(g)
                        }
                    }
                }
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

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            triggerDiscoverServicesOnce(g)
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

    private fun clearPendingCommands() {
        pendingPower = null
        pendingPowerUntilMs = 0L
        pendingMode = null
        pendingModeUntilMs = 0L
        pendingFanPct = null
        pendingFanUntilMs = 0L
        pendingLed = null
        pendingLedUntilMs = 0L
    }

    private fun cancelRestore(resumePolling: Boolean) {
        restoreJob?.cancel()
        restoreJob = null
        restoringSetup = false
        if (resumePolling && _uiState.value.connectionState == ConnectionState.CONNECTED && pollJob?.isActive != true) {
            startPollingLoop()
        }
    }

    private fun onReadyForPolling() {
        _uiState.update { it.copy(connectionState = ConnectionState.CONNECTED, lastError = null) }
        appContext?.let { CoolerForegroundService.start(it) }
        restoreJob?.cancel()
        restoreJob = scope.launch {
            val devId = activeDeviceId ?: return@launch
            if (_uiState.value.rememberLastSetup && savedSetup.hasSaved) {
                val statusDeferred = CompletableDeferred<CoolerStatus>()
                val ledDeferred = CompletableDeferred<LedState>()
                initialStatusProbe = statusDeferred
                initialLedProbe = ledDeferred
                enqueueFrame(CoolerNative.buildPollStatus(devId, nextSeq(), nextTs()))
                delay(100L)
                enqueueFrame(CoolerNative.buildPollLed(devId, nextSeq(), nextTs()))
                val liveStatus = withTimeoutOrNull(700L) { statusDeferred.await() }
                val liveLed = withTimeoutOrNull(400L) { ledDeferred.await() }
                initialStatusProbe = null
                initialLedProbe = null

                when {
                    liveStatus == null -> {
                        applySavedSetupSequence(devId, savedSetup, includePowerCommand = true)
                    }
                    !liveStatus.powerOn -> {
                        if (savedSetup.powerOn) {
                            applySavedSetupSequence(devId, savedSetup, includePowerCommand = true)
                        } else {
                            startPollingLoop()
                        }
                    }
                    liveStatus.mode != CoolerMode.L3 && liveStatus.mode != savedSetup.mode -> {
                        // Respect physical button changes made on the cooler while disconnected
                        updateSavedSetup {
                            it.copy(
                                powerOn = true,
                                mode = liveStatus.mode,
                                fanPct = if (liveStatus.mode == CoolerMode.CUSTOM) liveStatus.fanPct else it.fanPct,
                            )
                        }
                        startPollingLoop()
                    }
                    else -> {
                        val needsModeOrFan = savedSetup.mode != liveStatus.mode ||
                            (savedSetup.mode == CoolerMode.CUSTOM && savedSetup.fanPct != liveStatus.fanPct)
                        val needsLed = liveLed != null &&
                            (liveLed.brightness != savedSetup.ledBrightness || liveLed.mode != savedSetup.ledMode)
                        if (savedSetup.powerOn && (needsModeOrFan || needsLed)) {
                            applySavedSetupSequence(devId, savedSetup, includePowerCommand = false)
                        } else {
                            startPollingLoop()
                        }
                    }
                }
            } else {
                startPollingLoop()
            }
        }
    }

    private suspend fun applySavedSetupSequence(
        devId: ByteArray,
        setup: SavedSetup,
        includePowerCommand: Boolean,
    ) {
        restoringSetup = true
        clearPendingCommands()
        pollJob?.cancel()
        pollJob = null
        // Drain stale poll frames so writeQueue starts clean with the restore sequence
        while (writeQueue.tryReceive().isSuccess) {
        }
        try {
            if (includePowerCommand && !setup.powerOn) {
                lastReportedPowerOn = false
                _uiState.update { it.copy(status = it.status.copy(powerOn = false)) }
                enqueueFrame(CoolerNative.buildSetPower(devId, nextSeq(), nextTs(), false))
                delay(300L)
            } else {
                lastReportedPowerOn = true
                lastReportedMode = setup.mode
                _uiState.update { state ->
                    state.copy(
                        status = state.status.copy(
                            powerOn = true,
                            mode = setup.mode,
                            fanPct = if (setup.mode == CoolerMode.CUSTOM) setup.fanPct else state.status.fanPct,
                        ),
                        led = LedState(
                            brightness = setup.ledBrightness,
                            mode = setup.ledMode,
                            speed = setup.ledSpeed,
                            r = setup.ledR,
                            g = setup.ledG,
                            b = setup.ledB,
                        ),
                    )
                }
                if (includePowerCommand) {
                    enqueueFrame(CoolerNative.buildSetPower(devId, nextSeq(), nextTs(), true))
                    // Wait for Kiri TH28 MCU internal power-on reset (~240ms) to settle
                    delay(450L)
                }
                enqueueFrame(CoolerNative.buildSetMode(devId, nextSeq(), nextTs(), setup.mode))
                delay(140L)
                if (setup.mode == CoolerMode.CUSTOM) {
                    enqueueFrame(CoolerNative.buildSetFan(devId, nextSeq(), nextTs(), setup.fanPct))
                    delay(140L)
                }
                enqueueFrame(
                    CoolerNative.buildSetLed(
                        devId = devId,
                        seq = nextSeq(),
                        ts = nextTs(),
                        brightness = setup.ledBrightness,
                        ledMode = setup.ledMode,
                        speed = setup.ledSpeed,
                        r = setup.ledR,
                        g = setup.ledG,
                        b = setup.ledB,
                    ),
                )
                delay(220L)
            }
        } finally {
            restoringSetup = false
        }
        if (_uiState.value.connectionState == ConnectionState.CONNECTED) {
            startPollingLoop()
        }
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
        val now = SystemClock.uptimeMillis()
        // Unsolicited physical cooler button push carries seq=0, ts_hi=0 in bytes[9..10]
        val isHardwarePush = bytes.size >= 11 && bytes[9].toInt() == 0 && bytes[10].toInt() == 0
        when (val pkt = CoolerNative.decodeFrame(bytes)) {
            is DecodedBlePacket.Status -> {
                initialStatusProbe?.complete(pkt.status)
                val phone = readPhoneThermalWithFallback()
                CoolerNative.pushTempSample(pkt.status.tempC, phone.maxTempDc)
                // Skip allocating history arrays when the UI is in background
                val cHist = if (uiForeground) CoolerNative.getCoolerHistory() else _uiState.value.coolerHistory
                val pHist = if (uiForeground) CoolerNative.getPhoneHistory() else _uiState.value.phoneHistoryDc
                val isRestoring = restoringSetup
                if (isHardwarePush) {
                    pendingPower = null
                    pendingMode = null
                    pendingFanPct = null
                } else {
                    if (pendingPower != null && (pkt.status.powerOn == pendingPower || now >= pendingPowerUntilMs)) {
                        pendingPower = null
                    }
                    if (pendingMode != null && (pkt.status.mode == pendingMode || now >= pendingModeUntilMs)) {
                        pendingMode = null
                    }
                    if (pendingFanPct != null && (pkt.status.fanPct == pendingFanPct || now >= pendingFanUntilMs)) {
                        pendingFanPct = null
                    }
                }
                val effectiveStatus = pkt.status.copy(
                    powerOn = pendingPower ?: pkt.status.powerOn,
                    mode = pendingMode ?: pkt.status.mode,
                    fanPct = pendingFanPct ?: pkt.status.fanPct,
                )
                if (!isRestoring && (isHardwarePush || (pendingPower == null && pendingMode == null))) {
                    // Sync hardware-initiated physical button changes (ignoring SmartGuard auto-adjusts)
                    val changedByDevice = lastReportedMode != null &&
                        (effectiveStatus.mode != lastReportedMode || effectiveStatus.powerOn != lastReportedPowerOn)
                    if (changedByDevice) {
                        val recentlySmartGuard = (now - lastSmartGuardApplyMs) < 2_500L
                        if (!recentlySmartGuard) {
                            updateSavedSetup {
                                it.copy(
                                    powerOn = effectiveStatus.powerOn,
                                    mode = effectiveStatus.mode,
                                    fanPct = if (effectiveStatus.mode == CoolerMode.CUSTOM) effectiveStatus.fanPct else it.fanPct,
                                )
                            }
                        }
                    }
                    lastReportedPowerOn = effectiveStatus.powerOn
                    lastReportedMode = effectiveStatus.mode
                }
                _uiState.update { state ->
                    val mergedStatus = if (isRestoring) {
                        pkt.status.copy(
                            powerOn = state.status.powerOn,
                            mode = state.status.mode,
                            fanPct = state.status.fanPct,
                        )
                    } else {
                        effectiveStatus
                    }
                    state.copy(
                        status = mergedStatus,
                        phoneThermal = phone,
                        coolerHistory = cHist,
                        phoneHistoryDc = pHist,
                    )
                }
                appContext?.let { CoolerForegroundService.updateNotification(it, _uiState.value) }
                if (!isRestoring) {
                    maybeRunSmartGuard(effectiveStatus.powerOn, effectiveStatus.tempC, phone.maxTempDc)
                }
            }

            is DecodedBlePacket.Led -> {
                initialLedProbe?.complete(pkt.led)
                if (restoringSetup) return
                val pending = pendingLed
                if (pending != null) {
                    val matches = pkt.led.mode == pending.mode &&
                        pkt.led.brightness == pending.brightness &&
                        (!pending.mode.supportsColor || (pkt.led.r == pending.r && pkt.led.g == pending.g && pkt.led.b == pending.b))
                    if (matches || now >= pendingLedUntilMs) {
                        pendingLed = null
                    } else {
                        return
                    }
                }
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
        lastSmartGuardApplyMs = SystemClock.uptimeMillis()
        if (decision.targetMode == CoolerMode.CUSTOM) {
            setFanSpeed(decision.targetFanPct, persist = false)
        } else {
            setMode(decision.targetMode, persist = false)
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
        cancelRestore(resumePolling = false)
        pendingPower = on
        pendingPowerUntilMs = SystemClock.uptimeMillis() + PENDING_CMD_HOLD_MS
        if (!on) {
            pendingMode = null
            pendingFanPct = null
        }
        lastReportedPowerOn = on
        // Only update powerOn in savedSetup; keep saved mode/fan/LED intact across OFF -> ON
        updateSavedSetup { it.copy(powerOn = on) }
        if (on && _uiState.value.rememberLastSetup && savedSetup.hasSaved) {
            restoreJob = scope.launch {
                applySavedSetupSequence(devId, savedSetup, includePowerCommand = true)
            }
        } else {
            enqueueFrame(CoolerNative.buildSetPower(devId, nextSeq(), nextTs(), on))
            _uiState.update { it.copy(status = it.status.copy(powerOn = on)) }
            if (_uiState.value.connectionState == ConnectionState.CONNECTED && pollJob?.isActive != true) {
                startPollingLoop()
            }
        }
    }

    fun setMode(mode: CoolerMode, persist: Boolean = true) {
        val devId = activeDeviceId ?: return
        if (persist) {
            cancelRestore(resumePolling = true)
        }
        pendingMode = mode
        pendingModeUntilMs = SystemClock.uptimeMillis() + PENDING_CMD_HOLD_MS
        if (mode != CoolerMode.CUSTOM) {
            pendingFanPct = null
        }
        lastReportedMode = mode
        enqueueFrame(CoolerNative.buildSetMode(devId, nextSeq(), nextTs(), mode))
        _uiState.update { it.copy(status = it.status.copy(mode = mode)) }
        if (persist) {
            updateSavedSetup { it.copy(mode = mode) }
        }
    }

    fun setFanSpeed(pct: Int, persist: Boolean = true) {
        val devId = activeDeviceId ?: return
        if (persist) {
            cancelRestore(resumePolling = true)
        }
        val clamped = pct.coerceIn(0, 100)
        val now = SystemClock.uptimeMillis()
        pendingMode = CoolerMode.CUSTOM
        pendingModeUntilMs = now + PENDING_CMD_HOLD_MS
        pendingFanPct = clamped
        pendingFanUntilMs = now + PENDING_CMD_HOLD_MS
        lastReportedMode = CoolerMode.CUSTOM
        if (_uiState.value.status.mode != CoolerMode.CUSTOM) {
            enqueueFrame(CoolerNative.buildSetMode(devId, nextSeq(), nextTs(), CoolerMode.CUSTOM))
        }
        enqueueFrame(CoolerNative.buildSetFan(devId, nextSeq(), nextTs(), clamped))
        _uiState.update {
            it.copy(status = it.status.copy(mode = CoolerMode.CUSTOM, fanPct = clamped))
        }
        if (persist) {
            updateSavedSetup { it.copy(mode = CoolerMode.CUSTOM, fanPct = clamped) }
        }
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
        cancelRestore(resumePolling = true)
        val clampedB = brightness.coerceIn(0, 100)
        val clampedR = r.coerceIn(0, 255)
        val clampedG = g.coerceIn(0, 255)
        val clampedBlue = b.coerceIn(0, 255)
        pendingLed = LedState(
            brightness = clampedB,
            mode = mode,
            speed = speed,
            r = clampedR,
            g = clampedG,
            b = clampedBlue,
        )
        pendingLedUntilMs = SystemClock.uptimeMillis() + PENDING_CMD_HOLD_MS
        enqueueFrame(
            CoolerNative.buildSetLed(
                devId = devId,
                seq = nextSeq(),
                ts = nextTs(),
                brightness = clampedB,
                ledMode = mode,
                speed = speed,
                r = clampedR,
                g = clampedG,
                b = clampedBlue,
            ),
        )
        _uiState.update {
            it.copy(
                led = it.led.copy(
                    brightness = clampedB,
                    mode = mode,
                    speed = speed,
                    r = clampedR,
                    g = clampedG,
                    b = clampedBlue,
                ),
            )
        }
        updateSavedSetup {
            it.copy(
                ledBrightness = clampedB,
                ledMode = mode,
                ledSpeed = speed,
                ledR = clampedR,
                ledG = clampedG,
                ledB = clampedBlue,
            )
        }
    }

    fun updateSmartGuard(config: SmartGuardConfig) {
        if (!config.enabled) {
            CoolerNative.resetSmartControl()
        }
        _uiState.update { it.copy(smartGuard = config) }
        updateSavedSetup { it.copy(smartGuard = config) }
    }

    fun setRememberLastSetup(enabled: Boolean) {
        _uiState.update { it.copy(rememberLastSetup = enabled) }
        if (enabled) {
            val state = _uiState.value
            val snapshot = SavedSetup(
                hasSaved = true,
                powerOn = state.status.powerOn,
                mode = state.status.mode,
                fanPct = state.status.fanPct,
                ledMode = state.led.mode,
                ledBrightness = state.led.brightness,
                ledSpeed = state.led.speed,
                ledR = state.led.r,
                ledG = state.led.g,
                ledB = state.led.b,
                smartGuard = state.smartGuard,
            )
            savedSetup = snapshot
            persistSavedSetup(snapshot)
        } else {
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putBoolean(KEY_REMEMBER_SETUP, false)
                ?.apply()
        }
    }
}
