package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.CustomAlertCategory
import com.example.model.CustomAlertPoint
import com.example.model.DestinationTarget
import com.example.model.RoadSignType
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.cydDataStore: DataStore<Preferences> by preferencesDataStore(name = "cyd_maphud_prefs")

data class StoredSettings(
  val themeMode: AppThemeMode = AppThemeMode.DARK,
  val useMph: Boolean = false,
  val useImperialDist: Boolean = false,
  val refreshIntervalMs: Int = 500,
  val keepScreenAwake: Boolean = true,
  val autoSync: Boolean = true,
  val offset30: Int = 3,
  val offset40: Int = 3,
  val offset50: Int = 3,
  val espWifiIp: String = "192.168.4.1",
  val espWifiPort: Int = 80,
  val hudThemeCode: Int = 0,
  val hudBrightness: Int = 88,
  val hudRotation: Int = 1,
  val hudAutoDim: Boolean = false,
  val hudLayoutCode: Int = 1,
  val hudVoiceMuted: Boolean = false,
  val hudTouchEnabled: Boolean = false,
  val repinavBgCode: Int = 0,
  val vehicleModeCode: Int = 0, // 0 = Xe máy (default), 1 = Ô tô
  val wifiMapEnabled: Boolean = false,
  val wifiMapSsid: String = "",
  val wifiMapPassword: String = "",
  val wifiMapEspIp: String = "",
  val wifiMapLayer: Int = 1, // 0 = 2D Street, 1 = Satellite (default for Wi-Fi Live)
  val wifiMapZoom: Int = 16,
  val autoReadNotifications: Boolean = true,
  val customAlertsEnabled: Boolean = true,
  val recentDestinations: List<DestinationTarget> = emptyList(),
  val customAlerts: List<CustomAlertPoint> = emptyList(),
)

class PreferencesRepository(private val context: Context) {
  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val USE_MPH = booleanPreferencesKey("use_mph")
    val USE_IMPERIAL_DIST = booleanPreferencesKey("use_imperial_dist")
    val REFRESH_MS = intPreferencesKey("refresh_ms")
    val KEEP_AWAKE = booleanPreferencesKey("keep_awake")
    val OFFSET_30 = intPreferencesKey("speed_offset_30")
    val OFFSET_40 = intPreferencesKey("speed_offset_40")
    val OFFSET_50 = intPreferencesKey("speed_offset_50")
    val AUTO_SYNC = booleanPreferencesKey("auto_sync")
    val WIFI_IP = stringPreferencesKey("wifi_ip")
    val WIFI_PORT = intPreferencesKey("wifi_port")
    val HUD_THEME = intPreferencesKey("hud_theme")
    val HUD_BRIGHTNESS = intPreferencesKey("hud_brightness")
    val HUD_ROTATION = intPreferencesKey("hud_rotation")
    val HUD_AUTO_DIM = booleanPreferencesKey("hud_auto_dim")
    val HUD_LAYOUT = intPreferencesKey("hud_layout")
    val HUD_VOICE_MUTED = booleanPreferencesKey("hud_voice_muted")
    val HUD_TOUCH_ENABLED = booleanPreferencesKey("hud_touch_enabled")
    val REPINAV_BG = intPreferencesKey("repinav_bg")
    val VEHICLE_MODE = intPreferencesKey("vehicle_mode")
    val WMAP_ENABLED = booleanPreferencesKey("wmap_enabled")
    val WMAP_SSID = stringPreferencesKey("wmap_ssid")
    val WMAP_PASSWORD = stringPreferencesKey("wmap_password")
    val WMAP_ESP_IP = stringPreferencesKey("wmap_esp_ip")
    val WMAP_LAYER = intPreferencesKey("wmap_layer")
    val WMAP_ZOOM = intPreferencesKey("wmap_zoom")
    val AUTO_READ_NOTIFS = booleanPreferencesKey("auto_read_notifs")
    val CUSTOM_ALERTS_ENABLED = booleanPreferencesKey("custom_alerts_enabled")
    val RECENT_DESTS = stringPreferencesKey("recent_dests")
    val CUSTOM_ALERTS = stringPreferencesKey("custom_alerts")
  }

  val settingsFlow: Flow<StoredSettings> = context.cydDataStore.data.map { prefs ->
    StoredSettings(
      themeMode = runCatching {
        AppThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name)
      }.getOrDefault(AppThemeMode.DARK),
      useMph = prefs[Keys.USE_MPH] ?: false,
      useImperialDist = prefs[Keys.USE_IMPERIAL_DIST] ?: false,
      refreshIntervalMs = prefs[Keys.REFRESH_MS] ?: 500,
      keepScreenAwake = prefs[Keys.KEEP_AWAKE] ?: true,
      autoSync = prefs[Keys.AUTO_SYNC] ?: true,
      offset30 = prefs[Keys.OFFSET_30] ?: 3,
      offset40 = prefs[Keys.OFFSET_40] ?: 3,
      offset50 = prefs[Keys.OFFSET_50] ?: 3,
      espWifiIp = prefs[Keys.WIFI_IP] ?: "192.168.4.1",
      espWifiPort = prefs[Keys.WIFI_PORT] ?: 80,
      hudThemeCode = prefs[Keys.HUD_THEME] ?: 0,
      hudBrightness = prefs[Keys.HUD_BRIGHTNESS] ?: 88,
      hudRotation = prefs[Keys.HUD_ROTATION] ?: 1,
      hudAutoDim = prefs[Keys.HUD_AUTO_DIM] ?: false,
      hudLayoutCode = prefs[Keys.HUD_LAYOUT] ?: 1,
      hudVoiceMuted = prefs[Keys.HUD_VOICE_MUTED] ?: false,
      hudTouchEnabled = prefs[Keys.HUD_TOUCH_ENABLED] ?: false,
      repinavBgCode = (prefs[Keys.REPINAV_BG] ?: 0).coerceIn(0, 2),
      vehicleModeCode = (prefs[Keys.VEHICLE_MODE] ?: 0).coerceIn(0, 1),
      wifiMapEnabled = prefs[Keys.WMAP_ENABLED] ?: false,
      wifiMapSsid = prefs[Keys.WMAP_SSID] ?: "",
      wifiMapPassword = prefs[Keys.WMAP_PASSWORD] ?: "",
      wifiMapEspIp = prefs[Keys.WMAP_ESP_IP] ?: "",
      wifiMapLayer = (prefs[Keys.WMAP_LAYER] ?: 1).coerceIn(0, 1),
      wifiMapZoom = (prefs[Keys.WMAP_ZOOM] ?: 16).coerceIn(5, 18),
      autoReadNotifications = prefs[Keys.AUTO_READ_NOTIFS] ?: true,
      customAlertsEnabled = prefs[Keys.CUSTOM_ALERTS_ENABLED] ?: true,
      recentDestinations = decodeDestinations(prefs[Keys.RECENT_DESTS]),
      customAlerts = decodeCustomAlerts(prefs[Keys.CUSTOM_ALERTS]),
    )
  }

  suspend fun updateThemeMode(mode: AppThemeMode) {
    context.cydDataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun updateUnits(useMph: Boolean, useImperialDist: Boolean) {
    context.cydDataStore.edit {
      it[Keys.USE_MPH] = useMph
      it[Keys.USE_IMPERIAL_DIST] = useImperialDist
    }
  }

  suspend fun updateRefreshInterval(ms: Int) {
    context.cydDataStore.edit { it[Keys.REFRESH_MS] = ms }
  }

  suspend fun updateKeepAwake(enabled: Boolean) {
    context.cydDataStore.edit { it[Keys.KEEP_AWAKE] = enabled }
  }

  suspend fun updateSpeedOffset(band: Int, value: Int) {
    val key = when (band) {
      0 -> Keys.OFFSET_30
      1 -> Keys.OFFSET_40
      else -> Keys.OFFSET_50
    }
    context.cydDataStore.edit { it[key] = value.coerceIn(-20, 20) }
  }

  suspend fun updateAutoSync(enabled: Boolean) {
    context.cydDataStore.edit { it[Keys.AUTO_SYNC] = enabled }
  }

  suspend fun updateWifiEndpoint(ip: String, port: Int) {
    context.cydDataStore.edit {
      it[Keys.WIFI_IP] = ip.trim()
      it[Keys.WIFI_PORT] = port.coerceIn(1, 65535)
    }
  }

  suspend fun updateHudConfig(themeCode: Int, brightness: Int, rotation: Int, autoDim: Boolean) {
    context.cydDataStore.edit {
      it[Keys.HUD_THEME] = themeCode.coerceIn(0, 3)
      it[Keys.HUD_BRIGHTNESS] = brightness.coerceIn(10, 100)
      it[Keys.HUD_ROTATION] = rotation.coerceIn(0, 3)
      it[Keys.HUD_AUTO_DIM] = autoDim
    }
  }

  suspend fun updateAutoReadNotifications(enabled: Boolean) {
    context.cydDataStore.edit { it[Keys.AUTO_READ_NOTIFS] = enabled }
  }

  suspend fun updateCustomAlertsEnabled(enabled: Boolean) {
    context.cydDataStore.edit { it[Keys.CUSTOM_ALERTS_ENABLED] = enabled }
  }

  suspend fun updateHudLayout(layoutCode: Int, voiceMuted: Boolean) {
    context.cydDataStore.edit {
      it[Keys.HUD_LAYOUT] = layoutCode.coerceIn(0, 1)
      it[Keys.HUD_VOICE_MUTED] = voiceMuted
    }
  }

  suspend fun updateHudTouchEnabled(enabled: Boolean) {
    context.cydDataStore.edit {
      it[Keys.HUD_TOUCH_ENABLED] = enabled
    }
  }

  suspend fun updateRepinavBg(code: Int) {
    context.cydDataStore.edit {
      it[Keys.REPINAV_BG] = code.coerceIn(0, 2)
    }
  }

  suspend fun updateVehicleMode(code: Int) {
    context.cydDataStore.edit {
      it[Keys.VEHICLE_MODE] = code.coerceIn(0, 1)
    }
  }

  suspend fun updateWifiMapConfig(enabled: Boolean, ssid: String, password: String) {
    context.cydDataStore.edit {
      it[Keys.WMAP_ENABLED] = enabled
      it[Keys.WMAP_SSID] = ssid.trim()
      it[Keys.WMAP_PASSWORD] = password
    }
  }

  suspend fun updateWifiMapEspIp(ip: String) {
    context.cydDataStore.edit {
      it[Keys.WMAP_ESP_IP] = ip.trim()
    }
  }

  suspend fun updateWifiMapView(layer: Int, zoom: Int) {
    context.cydDataStore.edit {
      it[Keys.WMAP_LAYER] = layer.coerceIn(0, 1)
      it[Keys.WMAP_ZOOM] = zoom.coerceIn(5, 18)
    }
  }

  suspend fun addRecentDestination(target: DestinationTarget) {
    context.cydDataStore.edit { prefs ->
      val existing = decodeDestinations(prefs[Keys.RECENT_DESTS])
        .filterNot { it.label.equals(target.label, ignoreCase = true) }
      val updated = (listOf(target) + existing).take(8)
      prefs[Keys.RECENT_DESTS] = encodeDestinations(updated)
    }
  }

  suspend fun removeRecentDestination(target: DestinationTarget) {
    context.cydDataStore.edit { prefs ->
      val updated = decodeDestinations(prefs[Keys.RECENT_DESTS])
        .filterNot { it.label == target.label }
      prefs[Keys.RECENT_DESTS] = encodeDestinations(updated)
    }
  }

  suspend fun addCustomAlert(point: CustomAlertPoint) {
    context.cydDataStore.edit { prefs ->
      val existing = decodeCustomAlerts(prefs[Keys.CUSTOM_ALERTS])
        .filterNot { it.id == point.id }
      val updated = (listOf(point) + existing).take(120)
      prefs[Keys.CUSTOM_ALERTS] = encodeCustomAlerts(updated)
    }
  }

  suspend fun removeCustomAlert(id: String) {
    context.cydDataStore.edit { prefs ->
      val updated = decodeCustomAlerts(prefs[Keys.CUSTOM_ALERTS])
        .filterNot { it.id == id }
      prefs[Keys.CUSTOM_ALERTS] = encodeCustomAlerts(updated)
    }
  }

  private fun encodeDestinations(list: List<DestinationTarget>): String {
    val arr = JSONArray()
    list.forEach { d ->
      arr.put(JSONObject().apply {
        put("label", d.label)
        if (d.latitude != null) put("lat", d.latitude)
        if (d.longitude != null) put("lng", d.longitude)
        put("raw", d.rawSource)
      })
    }
    return arr.toString()
  }

  private fun decodeDestinations(raw: String?): List<DestinationTarget> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.getJSONObject(i)
          add(
            DestinationTarget(
              label = obj.optString("label"),
              latitude = if (obj.has("lat")) obj.getDouble("lat") else null,
              longitude = if (obj.has("lng")) obj.getDouble("lng") else null,
              rawSource = obj.optString("raw"),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun encodeCustomAlerts(list: List<CustomAlertPoint>): String {
    val arr = JSONArray()
    list.forEach { p ->
      arr.put(JSONObject().apply {
        put("id", p.id)
        put("label", p.label)
        put("lat", p.latitude)
        put("lng", p.longitude)
        put("cat", p.category.name)
        put("limit", p.speedLimit)
        put("sign", p.roadSign.name)
        put("rad", p.radiusMeters)
      })
    }
    return arr.toString()
  }

  private fun decodeCustomAlerts(raw: String?): List<CustomAlertPoint> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.getJSONObject(i)
          val id = obj.optString("id")
          if (id.isBlank() || !obj.has("lat") || !obj.has("lng")) continue
          val cat = runCatching {
            CustomAlertCategory.valueOf(obj.optString("cat"))
          }.getOrDefault(CustomAlertCategory.CAMERA)
          val sign = runCatching {
            RoadSignType.valueOf(obj.optString("sign"))
          }.getOrDefault(RoadSignType.RESIDENTIAL_IN)
          add(
            CustomAlertPoint(
              id = id,
              label = obj.optString("label").ifBlank { cat.label },
              latitude = obj.getDouble("lat"),
              longitude = obj.getDouble("lng"),
              category = cat,
              speedLimit = obj.optInt("limit", 50).coerceIn(20, 120),
              roadSign = sign,
              radiusMeters = obj.optInt("rad", 300).coerceIn(50, 1500),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }
}
