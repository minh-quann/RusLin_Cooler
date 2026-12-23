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
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.ruslin.cooler.MainActivity
import app.ruslin.cooler.R
import app.ruslin.cooler.ble.CoolerBleManager
import app.ruslin.cooler.core.CoolerUiState

/**
 * Foreground service keeping the BLE GATT connection alive for live cooler telemetry and Smart Guard.
 */
class CoolerForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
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

    companion object {
        private const val CHANNEL_ID = "cooler_ble_status"
        private const val NOTIFICATION_ID = 2801
        private const val ACTION_TOGGLE_POWER = "app.ruslin.cooler.ACTION_TOGGLE_POWER"
        private const val ACTION_DISCONNECT = "app.ruslin.cooler.ACTION_DISCONNECT"

        fun start(context: Context) {
            val intent = Intent(context, CoolerForegroundService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CoolerForegroundService::class.java))
        }

        fun updateNotification(context: Context, state: CoolerUiState) {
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
    }
}
