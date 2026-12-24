package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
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
import com.example.runtime.HudRuntime
import com.example.ui.components.CompactSpeedBubble
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs

/** Bong bóng tốc độ/biển báo dạng vuông tối khi app chạy ẩn. Kéo để di chuyển, chạm để mở app. */
object RepinavBubble {
  const val MIN_SIZE_DP = 64
  const val MAX_SIZE_DP = 180
  const val DEFAULT_SIZE_DP = 104

  private const val PREFS_NAME = "bubble"
  private const val KEY_ENABLED = "enabled"
  private const val KEY_SIZE_DP = "size_dp"
  private const val KEY_EXCLUDED_PKGS = "excluded_pkgs"
  private const val KEY_POS_X = "x"
  private const val KEY_POS_Y = "y"

  private val mainHandler = Handler(Looper.getMainLooper())
  private var view: FrameLayout? = null
  private var layoutParams: WindowManager.LayoutParams? = null
  private var owner: Owner? = null
  private val sizeDpFlow = MutableStateFlow(DEFAULT_SIZE_DP)

  @Volatile var appVisible = false
  @Volatile private var foregroundPkg: String = ""

  private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, true)

  fun setEnabled(context: Context, enabled: Boolean) {
    prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    refresh(context)
  }

  fun getSizeDp(context: Context): Int =
    prefs(context).getInt(KEY_SIZE_DP, DEFAULT_SIZE_DP).coerceIn(MIN_SIZE_DP, MAX_SIZE_DP)

  fun setSizeDp(context: Context, dp: Int) {
    val clamped = dp.coerceIn(MIN_SIZE_DP, MAX_SIZE_DP)
    prefs(context).edit().putInt(KEY_SIZE_DP, clamped).apply()
    sizeDpFlow.value = clamped
    runOnMain {
      val current = view
      val params = layoutParams
      if (current != null && params != null) {
        val wm = context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = context.applicationContext.resources.displayMetrics
        val px = (clamped * dm.density).toInt()
        params.width = px
        params.height = px
        params.x = params.x.coerceIn(0, (dm.widthPixels - px).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (dm.heightPixels - px).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(current, params) }
      }
    }
  }

  fun getExcludedPackages(context: Context): Set<String> =
    prefs(context).getStringSet(KEY_EXCLUDED_PKGS, emptySet())?.toSet() ?: emptySet()

  fun setExcludedPackages(context: Context, packages: Set<String>) {
    val clean = packages.filter { it.isNotBlank() && it != context.packageName }.toSet()
    prefs(context).edit().putStringSet(KEY_EXCLUDED_PKGS, HashSet(clean)).apply()
    refresh(context)
  }

  fun isExcluded(context: Context, pkg: String): Boolean {
    if (pkg.isBlank()) return false
    return pkg in (prefs(context).getStringSet(KEY_EXCLUDED_PKGS, emptySet()) ?: emptySet())
  }

  fun getForegroundPackage(): String = foregroundPkg

  fun setForegroundPackage(context: Context, pkg: String) {
    if (pkg.isBlank()) return
    if (pkg == context.packageName) return
    if (pkg == "android" || pkg == "com.android.systemui") return
    if (pkg == foregroundPkg) return
    foregroundPkg = pkg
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

  private fun runOnMain(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
      block()
    } else {
      mainHandler.post(block)
    }
  }

  /** An toàn gọi từ mọi luồng. */
  fun refresh(context: Context) {
    val app = context.applicationContext
    runOnMain {
      val excluded = isExcluded(app, foregroundPkg)
      val wanted = !appVisible &&
        !excluded &&
        isEnabled(app) &&
        Settings.canDrawOverlays(app) &&
        HudRuntime.bgServiceRunning.value
      if (wanted) show(app) else hide(app)
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun show(context: Context) {
    if (view != null) return
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val dm = context.resources.displayMetrics
    val density = dm.density
    val store = prefs(context)
    val curSizeDp = getSizeDp(context)
    sizeDpFlow.value = curSizeDp
    val sizePx = (curSizeDp * density).toInt()

    @Suppress("DEPRECATION")
    val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
      WindowManager.LayoutParams.TYPE_PHONE
    }
    val params = WindowManager.LayoutParams(
      sizePx,
      sizePx,
      type,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
      PixelFormat.TRANSLUCENT,
    ).apply {
      gravity = Gravity.TOP or Gravity.START
      x = store.getInt(KEY_POS_X, 0).coerceIn(0, (dm.widthPixels - sizePx).coerceAtLeast(0))
      y = store.getInt(KEY_POS_Y, (90 * density).toInt()).coerceIn(0, (dm.heightPixels - sizePx).coerceAtLeast(0))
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
              val curDm = resources.displayMetrics
              params.x = (startX + (e.rawX - downX).toInt())
                .coerceIn(0, (curDm.widthPixels - params.width).coerceAtLeast(0))
              params.y = (startY + (e.rawY - downY).toInt())
                .coerceIn(0, (curDm.heightPixels - params.height).coerceAtLeast(0))
              runCatching { wm.updateViewLayout(this, params) }
            }
          }
          MotionEvent.ACTION_UP -> if (moved) {
            store.edit().putInt(KEY_POS_X, params.x).putInt(KEY_POS_Y, params.y).apply()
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
        val liveSizeDp by sizeDpFlow.collectAsState()
        CompactSpeedBubble(
          hud = hud,
          sizeDp = liveSizeDp.dp,
          samplePreview = false,
        )
      }
    })
    runCatching { wm.addView(container, params) }.onSuccess {
      view = container
      layoutParams = params
      owner = newOwner
    }
  }

  private fun hide(context: Context) {
    val current = view ?: return
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    runCatching { wm.removeView(current) }
    owner?.registry?.currentState = Lifecycle.State.DESTROYED
    view = null
    layoutParams = null
    owner = null
  }
}
