package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.EspConnectionState
import com.example.runtime.HudRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground Service keeping GPS + BLE GATT HUD streaming alive even when the
 * screen is turned off or the user switches to Google Maps / VietMap / Gofa / WYN.
 * Displays a persistent notification with a "Dừng" (Stop) action button.
 */
class HudSyncService : Service() {
  companion object {
    const val CHANNEL_ID = "cyd_maphud_bg_sync"
    const val NOTIF_ID = 2432
    const val ACTION_START = "com.example.action.START_BG_SYNC"
    const val ACTION_STOP = "com.example.action.STOP_BG_SYNC"
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var wakeLock: PowerManager.WakeLock? = null
  private var observerStarted = false

  override fun onCreate() {
    super.onCreate()
    HudRuntime.init(applicationContext)
    createChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      HudRuntime.stopFromNotification()
      releaseWakeLock()
      ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }

    acquireWakeLock()
    startAsForeground(buildNotification("Đang khởi động Bluetooth chạy nền...", "Chờ kết nối ESP32-2432S028"))
    HudRuntime.setBgServiceRunning(true)

    if (!observerStarted) {
      observerStarted = true
      scope.launch {
        combine(
          HudRuntime.bleConnectionState,
          HudRuntime.hudState,
        ) { conn, hud -> conn to hud }.collect { (conn, hud) ->
          val title = when (conn) {
            is EspConnectionState.Connected -> "CYD MapHUD • BLE Đã kết nối"
            is EspConnectionState.Connecting -> "CYD MapHUD • ${conn.target}"
            is EspConnectionState.Scanning -> "CYD MapHUD • Đang quét BLE"
            is EspConnectionState.Error -> "CYD MapHUD • Lỗi BLE"
            EspConnectionState.Disconnected -> "CYD MapHUD • Chạy nền sẵn sàng"
          }
          val navPart = if (hud.distanceValue > 0) " • Rẽ ${hud.distanceValue}${hud.distanceUnit}" else ""
          val limitPart = if (hud.speedLimit > 0) " (Max ${hud.speedLimit})" else ""
          val body = "${hud.speedValue} ${hud.speedUnit}$limitPart$navPart"
          val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
          nm.notify(NOTIF_ID, buildNotification(title, body))
        }
      }
    }

    return START_STICKY
  }

  private fun startAsForeground(notification: Notification) {
    val hasLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
      ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
      if (hasLocation) {
        type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
      }
      type
    } else {
      0
    }

    runCatching {
      ServiceCompat.startForeground(this, NOTIF_ID, notification, fgsType)
    }.onFailure {
      // Fallback without location type if OS denies location FGS while backgrounded
      runCatching {
        val fallbackType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notification, fallbackType)
      }
    }
  }

  private fun buildNotification(title: String, content: String): Notification {
    val openIntent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openPending = PendingIntent.getActivity(
      this,
      0,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val stopIntent = Intent(this, HudSyncService::class.java).apply {
      action = ACTION_STOP
    }
    val stopPending = PendingIntent.getService(
      this,
      1,
      stopIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(title)
      .setContentText(content)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setContentIntent(openPending)
      .addAction(0, getString(R.string.bg_service_stop), stopPending)
      .build()
  }

  private fun createChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val ch = NotificationChannel(
        CHANNEL_ID,
        getString(R.string.bg_service_channel_name),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = "Giữ kết nối Bluetooth BLE và truyền HUD sang ESP32 khi tắt màn hình"
        setShowBadge(false)
      }
      val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
      nm.createNotificationChannel(ch)
    }
  }

  private fun acquireWakeLock() {
    if (wakeLock?.isHeld == true) return
    val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CYDMapHUD::BleSyncLock").apply {
      setReferenceCounted(false)
      acquire(6 * 60 * 60 * 1000L) // Safety cap: 6 hours
    }
  }

  private fun releaseWakeLock() {
    runCatching {
      if (wakeLock?.isHeld == true) wakeLock?.release()
    }
    wakeLock = null
  }

  override fun onDestroy() {
    HudRuntime.setBgServiceRunning(false)
    releaseWakeLock()
    scope.cancel()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null
}
