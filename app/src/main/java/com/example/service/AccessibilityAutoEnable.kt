package com.example.service

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Tự bật lại dịch vụ Trợ năng của CHÍNH app này. Chỉ chạy được sau khi cấp quyền một lần:
 * adb shell pm grant com.aistudio.cydmaphud.qvtrzm android.permission.WRITE_SECURE_SETTINGS
 * Các dịch vụ Trợ năng của app khác được giữ nguyên.
 */
object AccessibilityAutoEnable {
  private fun prefs(context: Context) = context.getSharedPreferences("bubble", Context.MODE_PRIVATE)

  fun isOn(context: Context) = prefs(context).getBoolean("auto_a11y", true)

  fun setOn(context: Context, on: Boolean) {
    prefs(context).edit().putBoolean("auto_a11y", on).apply()
    if (on) ensure(context)
  }

  fun hasPermission(context: Context) =
    context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

  fun ensure(context: Context) {
    if (!isOn(context) || !hasPermission(context)) return
    runCatching {
      val resolver = context.contentResolver
      val mine = ComponentName(context, NavOverlayAccessibilityService::class.java)
      val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
      val list = current.split(':').filter { it.isNotBlank() }
      if (list.none { ComponentName.unflattenFromString(it) == mine }) {
        Settings.Secure.putString(
          resolver,
          Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
          (list + mine.flattenToString()).joinToString(":"),
        )
      }
      Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
    }
  }
}
