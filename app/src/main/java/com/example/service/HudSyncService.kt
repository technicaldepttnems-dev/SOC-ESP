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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground Service keeping GPS + BLE GATT HUD streaming alive even when the
 * app is swiped away from Recents, the screen is locked, or the user is inside
 * Google Maps / VietMap Live / Gofa / WYN.
 *
 * The "Dừng" notification action targets this service via PendingIntent.getService()
 * so stopping works directly from the notification shade or lock screen without
 * reopening the app.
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
  private var observerJob: Job? = null
  @Volatile
  private var isStopping = false
  private var lastNotifTitle = ""
  private var lastNotifBody = ""

  override fun onCreate() {
    super.onCreate()
    HudRuntime.init(applicationContext)
    createChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      performCleanStop()
      return START_NOT_STICKY
    }

    isStopping = false
    acquireWakeLock()
    val initialTitle = "CYD MapHUD • Chạy nền sẵn sàng"
    val initialBody = "Chờ kết nối ESP32-2432S028"
    startAsForeground(buildNotification(initialTitle, initialBody))
    lastNotifTitle = initialTitle
    lastNotifBody = initialBody
    HudRuntime.setBgServiceRunning(true)
    RepinavBubble.refresh(this)
    HudRuntime.ensureEspConnected()

    ensureObserverRunning()
    return START_STICKY
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    super.onTaskRemoved(rootIntent)
    // Stay alive when the user swipes the app away from Recents (like Google Maps navigation)
    if (!isStopping && HudRuntime.bgServiceRunning.value) {
      acquireWakeLock()
      val title = lastNotifTitle.ifBlank { "CYD MapHUD • Đang chạy nền" }
      val body = lastNotifBody.ifBlank { "Đang giữ kết nối Bluetooth & GPS" }
      startAsForeground(buildNotification(title, body))
    }
  }

  private fun ensureObserverRunning() {
    if (observerJob?.isActive == true) return
    observerJob = scope.launch {
      combine(
        HudRuntime.bleConnectionState,
        HudRuntime.hudState,
        HudRuntime.mapNavSimActive,
      ) { conn, hud, simActive -> Triple(conn, hud, simActive) }.collect { (conn, hud, simActive) ->
        if (isStopping) return@collect
        val overSpeed = hud.speedLimit > 0 && hud.speedValue > hud.speedLimit
        val title = when {
          simActive && overSpeed -> "CYD MapHUD • Mô phỏng GPS • VƯỢT TĐ!"
          simActive -> "CYD MapHUD • Đang mô phỏng GPS"
          conn is EspConnectionState.Connected && overSpeed -> "CYD MapHUD • VƯỢT TỐC ĐỘ!"
          conn is EspConnectionState.Connected -> "CYD MapHUD • BLE Đã kết nối"
          conn is EspConnectionState.Connecting -> "CYD MapHUD • ${conn.target}"
          conn is EspConnectionState.Scanning -> "CYD MapHUD • Đang quét BLE"
          conn is EspConnectionState.Error -> "CYD MapHUD • Lỗi BLE"
          overSpeed -> "CYD MapHUD • VƯỢT TỐC ĐỘ!"
          else -> "CYD MapHUD • Chạy nền sẵn sàng"
        }
        val navPart = if (hud.distanceValue > 0) " • Rẽ ${hud.distanceValue}${hud.distanceUnit}" else ""
        val limitPart = if (hud.speedLimit > 0) " (Max ${hud.speedLimit})" else ""
        val body = "${hud.speedValue} ${hud.speedUnit}$limitPart$navPart"

        if (title != lastNotifTitle || body != lastNotifBody) {
          lastNotifTitle = title
          lastNotifBody = body
          val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
          nm.notify(NOTIF_ID, buildNotification(title, body, overSpeed))
        }
      }
    }
  }

  private fun performCleanStop() {
    isStopping = true
    observerJob?.cancel()
    observerJob = null
    lastNotifTitle = ""
    lastNotifBody = ""
    // Disconnect BLE (disables auto-reconnect), stop GPS, mark bgServiceRunning=false
    HudRuntime.stopFromNotification()
    releaseWakeLock()
    RepinavBubble.refresh(this)
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
    nm.cancel(NOTIF_ID)
    stopSelf()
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

  private fun buildNotification(title: String, content: String, overSpeed: Boolean = false): Notification {
    val openIntent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openPending = PendingIntent.getActivity(
      this,
      0,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // Headless Service PendingIntent — stops immediately without reopening the app
    val stopIntent = Intent(this, HudSyncService::class.java).apply {
      action = ACTION_STOP
    }
    val stopPending = PendingIntent.getService(
      this,
      1,
      stopIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val builder = NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(title)
      .setContentText(content)
      .setOngoing(true)
      .setAutoCancel(false)
      .setOnlyAlertOnce(true)
      .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(openPending)
      .addAction(0, getString(R.string.bg_service_stop), stopPending)

    if (overSpeed) {
      builder.setColor(0xFFFF172E.toInt()).setColorized(true)
    }

    return builder.build()
  }

  private fun createChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val ch = NotificationChannel(
        CHANNEL_ID,
        getString(R.string.bg_service_channel_name),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = "Giữ kết nối Bluetooth BLE và truyền HUD sang ESP32 khi vuốt thoát hoặc khóa màn hình"
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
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
    observerJob?.cancel()
    observerJob = null
    if (isStopping) {
      HudRuntime.setBgServiceRunning(false)
    }
    releaseWakeLock()
    scope.cancel()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null
}
