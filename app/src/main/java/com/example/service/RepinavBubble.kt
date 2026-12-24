package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.model.EspConnectionState
import com.example.runtime.HudRuntime
import com.example.ui.components.RepinavHudContent
import kotlin.math.abs

/** Bong bóng Repinav trên màn hình chính khi app chạy ẩn. Kéo để di chuyển, chạm để mở app. */
object RepinavBubble {
  private var view: FrameLayout? = null
  private var owner: Owner? = null
  @Volatile var appVisible = false

  private fun prefs(context: Context) = context.getSharedPreferences("bubble", Context.MODE_PRIVATE)

  fun isEnabled(context: Context) = prefs(context).getBoolean("enabled", true)

  fun setEnabled(context: Context, enabled: Boolean) {
    prefs(context).edit().putBoolean("enabled", enabled).apply()
    refresh(context)
  }

  private class Owner : LifecycleOwner, SavedStateRegistryOwner {
    val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    init {
      saved.performRestore(null)
      registry.currentState = Lifecycle.State.RESUMED
    }
  }

  /** Gọi trên main thread. */
  fun refresh(context: Context) {
    val app = context.applicationContext
    val wanted = !appVisible && isEnabled(app) && Settings.canDrawOverlays(app) &&
      HudRuntime.bgServiceRunning.value
    if (wanted) show(app) else hide(app)
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun show(context: Context) {
    if (view != null) return
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val density = context.resources.displayMetrics.density
    val store = prefs(context)
    @Suppress("DEPRECATION")
    val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
      WindowManager.LayoutParams.TYPE_PHONE
    }
    val params = WindowManager.LayoutParams(
      (150 * density).toInt(),
      (200 * density).toInt(),
      type,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
      PixelFormat.TRANSLUCENT,
    ).apply {
      gravity = Gravity.TOP or Gravity.START
      x = store.getInt("x", 0)
      y = store.getInt("y", (90 * density).toInt())
    }
    val newOwner = Owner()
    val container = object : FrameLayout(context) {
      private val slop = ViewConfiguration.get(context).scaledTouchSlop
      private var downX = 0f
      private var downY = 0f
      private var startX = 0
      private var startY = 0
      private var moved = false

      override fun onInterceptTouchEvent(ev: MotionEvent) = true

      override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
          MotionEvent.ACTION_DOWN -> {
            downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; moved = false
          }
          MotionEvent.ACTION_MOVE -> {
            if (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) moved = true
            if (moved) {
              params.x = startX + (e.rawX - downX).toInt()
              params.y = startY + (e.rawY - downY).toInt()
              runCatching { wm.updateViewLayout(this, params) }
            }
          }
          MotionEvent.ACTION_UP -> if (moved) {
            store.edit().putInt("x", params.x).putInt("y", params.y).apply()
          } else {
            runCatching {
              context.startActivity(
                Intent(context, MainActivity::class.java)
                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
              )
            }
          }
        }
        return true
      }
    }
    container.setViewTreeLifecycleOwner(newOwner)
    container.setViewTreeSavedStateRegistryOwner(newOwner)
    container.addView(ComposeView(context).apply {
      setContent {
        val hud by HudRuntime.hudState.collectAsState()
        val conn by HudRuntime.bleConnectionState.collectAsState()
        val base = LocalDensity.current
        // Vẽ giao diện 240x320 rồi thu nhỏ còn 150x200
        CompositionLocalProvider(LocalDensity provides Density(base.density * 0.625f, base.fontScale)) {
          Box(Modifier.size(240.dp, 320.dp).clip(RoundedCornerShape(20.dp))) {
            RepinavHudContent(
              hud = hud,
              bleConnected = conn is EspConnectionState.Connected,
              wifiConnected = false,
              landscape = false,
              onToggleLayout = {},
              onToggleMute = {},
              onOpenMaps = {},
              onOpenSettings = {},
            )
          }
        }
      }
    })
    runCatching { wm.addView(container, params) }.onSuccess {
      view = container
      owner = newOwner
    }
  }

  private fun hide(context: Context) {
    val current = view ?: return
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    runCatching { wm.removeView(current) }
    owner?.registry?.currentState = Lifecycle.State.DESTROYED
    view = null
    owner = null
  }
}
