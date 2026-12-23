package app.ruslin.cooler.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.core.app.NotificationCompat
import app.ruslin.cooler.MainActivity
import app.ruslin.cooler.R
import app.ruslin.cooler.ble.CoolerBleManager
import app.ruslin.cooler.core.CoolerMode
import app.ruslin.cooler.core.CoolerUiState
import app.ruslin.cooler.core.LedMode
import app.ruslin.cooler.core.SmartGuardConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lightweight `:ble` process foreground service that owns BLE GATT + Rust telemetry
 * and communicates with the UI process via Messenger IPC.
 */
class CoolerForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clientMessenger: Messenger? = null
    private var stateForwardJob: Job? = null

    private val incomingHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                MSG_REGISTER_CLIENT -> {
                    clientMessenger = msg.replyTo
                    CoolerBleManager.setUiForeground(true)
                    startForwardingState()
                    pushStateToClient(CoolerBleManager.uiState.value)
                }
                MSG_UNREGISTER_CLIENT -> {
                    clientMessenger = null
                    stateForwardJob?.cancel()
                    stateForwardJob = null
                    CoolerBleManager.setUiForeground(false)
                }
                MSG_AUTO_CONNECT -> CoolerBleManager.autoConnect(applicationContext)
                MSG_START_SCAN -> CoolerBleManager.startScan(autoConnectFirst = msg.arg1 != 0)
                MSG_STOP_SCAN -> CoolerBleManager.stopScan()
                MSG_CONNECT -> {
                    val addr = msg.data.getString(KEY_ADDR) ?: return
                    val name = msg.data.getString(KEY_NAME) ?: return
                    CoolerBleManager.connect(addr, name)
                }
                MSG_DISCONNECT -> CoolerBleManager.disconnect()
                MSG_SET_POWER -> CoolerBleManager.setPower(msg.arg1 != 0)
                MSG_SET_MODE -> CoolerBleManager.setMode(CoolerMode.fromCode(msg.arg1))
                MSG_SET_FAN -> CoolerBleManager.setFanSpeed(msg.arg1)
                MSG_SET_TURBO -> CoolerBleManager.setTurbo(msg.arg1 != 0)
                MSG_SET_DND -> CoolerBleManager.setDndLightOff(msg.arg1 != 0)
                MSG_SET_LED_MODE -> CoolerBleManager.setLedMode(LedMode.fromCode(msg.arg1))
                MSG_SET_LED_COLOR -> {
                    val rgb = msg.arg1
                    CoolerBleManager.setLedColor((rgb ushr 16) and 0xFF, (rgb ushr 8) and 0xFF, rgb and 0xFF)
                }
                MSG_SET_LED_BRIGHTNESS -> CoolerBleManager.setLedBrightness(msg.arg1)
                MSG_SET_SMART_GUARD -> {
                    CoolerBleManager.updateSmartGuard(
                        SmartGuardConfig(
                            enabled = msg.arg1 != 0,
                            targetPhoneC = msg.arg2,
                            antiCondensation = msg.data.getBoolean(KEY_ANTI_COND, true),
                        ),
                    )
                }
                MSG_SET_REMEMBER_SETUP -> CoolerBleManager.setRememberLastSetup(msg.arg1 != 0)
            }
        }
    }

    private val serviceMessenger = Messenger(incomingHandler)

    override fun onCreate() {
        super.onCreate()
        CoolerBleManager.init(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder = serviceMessenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        clientMessenger = null
        stateForwardJob?.cancel()
        stateForwardJob = null
        CoolerBleManager.setUiForeground(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stateForwardJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CoolerBleManager.init(applicationContext)
        when (intent?.action) {
            ACTION_TOGGLE_POWER -> {
                val cur = CoolerBleManager.uiState.value.status.powerOn
                CoolerBleManager.setPower(!cur)
            }
            ACTION_DISCONNECT -> {
                CoolerBleManager.disconnect()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        ensureChannel(this)
        val notification = buildNotification(this, CoolerBleManager.uiState.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    private fun startForwardingState() {
        stateForwardJob?.cancel()
        stateForwardJob = serviceScope.launch {
            CoolerBleManager.uiState.collect { state ->
                pushStateToClient(state)
            }
        }
    }

    private fun pushStateToClient(state: CoolerUiState) {
        val target = clientMessenger ?: return
        val msg = Message.obtain(null, MSG_STATE_UPDATE)
        msg.data = encodeStateBundle(state)
        try {
            target.send(msg)
        } catch (_: Exception) {
            clientMessenger = null
            stateForwardJob?.cancel()
            CoolerBleManager.setUiForeground(false)
        }
    }

    companion object {
        private const val CHANNEL_ID = "cooler_ble_status"
        private const val NOTIFICATION_ID = 2801
        private const val ACTION_TOGGLE_POWER = "app.ruslin.cooler.ACTION_TOGGLE_POWER"
        private const val ACTION_DISCONNECT = "app.ruslin.cooler.ACTION_DISCONNECT"

        const val MSG_REGISTER_CLIENT = 1
        const val MSG_UNREGISTER_CLIENT = 2
        const val MSG_STATE_UPDATE = 3
        const val MSG_AUTO_CONNECT = 4
        const val MSG_START_SCAN = 5
        const val MSG_STOP_SCAN = 6
        const val MSG_CONNECT = 7
        const val MSG_DISCONNECT = 8
        const val MSG_SET_POWER = 9
        const val MSG_SET_MODE = 10
        const val MSG_SET_FAN = 11
        const val MSG_SET_TURBO = 12
        const val MSG_SET_DND = 13
        const val MSG_SET_LED_MODE = 14
        const val MSG_SET_LED_COLOR = 15
        const val MSG_SET_LED_BRIGHTNESS = 16
        const val MSG_SET_SMART_GUARD = 17
        const val MSG_SET_REMEMBER_SETUP = 18

        const val KEY_ADDR = "addr"
        const val KEY_NAME = "name"
        const val KEY_ANTI_COND = "anti_cond"

        @Volatile
        private var lastNotifKey: String? = null

        fun start(context: Context) {
            lastNotifKey = null
            context.startForegroundService(Intent(context, CoolerForegroundService::class.java))
        }

        fun stop(context: Context) {
            lastNotifKey = null
            context.stopService(Intent(context, CoolerForegroundService::class.java))
        }

        fun updateNotification(context: Context, state: CoolerUiState) {
            val s = state.status
            val key = "${state.deviceName}|${s.powerOn}|${s.tempC}|${s.watts}|${s.fanPct}|${s.mode.code}"
            if (key == lastNotifKey) return
            lastNotifKey = key
            val mgr = context.getSystemService(NotificationManager::class.java) ?: return
            ensureChannel(context)
            mgr.notify(NOTIFICATION_ID, buildNotification(context, state))
        }

        private fun ensureChannel(context: Context) {
            val mgr = context.getSystemService(NotificationManager::class.java) ?: return
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Kết nối tản nhiệt Kiri TH28",
                    NotificationManager.IMPORTANCE_LOW,
                )
                mgr.createNotificationChannel(ch)
            }
        }

        private fun buildNotification(context: Context, state: CoolerUiState): Notification {
            val openApp = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val togglePower = PendingIntent.getService(
                context,
                1,
                Intent(context, CoolerForegroundService::class.java).setAction(ACTION_TOGGLE_POWER),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val s = state.status
            val title = state.deviceName ?: "Kiri TH28 Pro Max"
            val text = if (s.powerOn) {
                "${s.tempC}°C · ${s.watts}W · Quạt ${s.fanPct}% (${s.mode.label})"
            } else {
                "Đang chờ · ${s.tempC}°C"
            }

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_qs_cooler)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp)
                .addAction(
                    0,
                    if (s.powerOn) "Tắt sò" else "Bật sò",
                    togglePower,
                )
                .build()
        }

        fun encodeStateBundle(state: CoolerUiState): Bundle = Bundle().apply {
            putInt("conn", state.connectionState.ordinal)
            putString("dname", state.deviceName)
            putString("daddr", state.deviceAddress)
            putBoolean("p_on", state.status.powerOn)
            putInt("mode", state.status.mode.code)
            putInt("temp", state.status.tempC)
            putInt("fan", state.status.fanPct)
            putInt("vdv", state.status.voltageDv)
            putInt("watts", state.status.watts)
            putInt("lbright", state.led.brightness)
            putInt("lmode", state.led.mode.code)
            putInt("lspeed", state.led.speed)
            putInt("lr", state.led.r)
            putInt("lg", state.led.g)
            putInt("lb", state.led.b)
            putInt("pbatt", state.phoneThermal.batteryTempDc)
            putInt("psoc", state.phoneThermal.socTempDc)
            putBoolean("sgen", state.smartGuard.enabled)
            putInt("sgtgt", state.smartGuard.targetPhoneC)
            putBoolean("sganti", state.smartGuard.antiCondensation)
            putBoolean("rem", state.rememberLastSetup)
            putIntArray("chist", state.coolerHistory.toIntArray())
            putIntArray("phist", state.phoneHistoryDc.toIntArray())
            putStringArray("snames", state.scannedDevices.map { it.name }.toTypedArray())
            putStringArray("saddrs", state.scannedDevices.map { it.address }.toTypedArray())
            putIntArray("srssi", state.scannedDevices.map { it.rssi }.toIntArray())
            putString("err", state.lastError)
        }
    }
}
