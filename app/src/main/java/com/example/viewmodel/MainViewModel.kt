package com.example.viewmodel

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FirmwareAssetsRepository
import com.example.data.GoogleMapsShareParser
import com.example.data.PreferencesRepository
import com.example.data.StoredSettings
import com.example.hardware.Esp32BleClient
import com.example.hardware.Esp32WifiClient
import com.example.hardware.GpsTelemetryEngine
import com.example.model.BleDeviceItem
import com.example.model.CydHardwareVariant
import com.example.model.CydTouchPage
import com.example.model.DestinationTarget
import com.example.model.EspConnectionState
import com.example.model.EspWifiScanItem
import com.example.model.FirmwareFileInfo
import com.example.model.GpsTelemetry
import com.example.model.HudLayoutMode
import com.example.model.HudState
import com.example.model.HudThemePreset
import com.example.model.ManeuverType
import com.example.model.PacketLogEntry
import com.example.model.PinoutRow
import com.example.model.RoadSignType
import com.example.model.TransportMode
import com.example.service.ListenerStatus
import com.example.service.NavigationNotificationHub
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainViewModel(application: Application) : AndroidViewModel(application) {
  private val prefsRepo = PreferencesRepository(application)
  private val firmwareRepo = FirmwareAssetsRepository(application)
  val gpsEngine = GpsTelemetryEngine(application)
  val bleClient = Esp32BleClient(application)
  val wifiClient = Esp32WifiClient(application)

  private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
  private val logTimeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

  private val _settings = MutableStateFlow(StoredSettings())
  val settings: StateFlow<StoredSettings> = _settings.asStateFlow()

  private val _hudState = MutableStateFlow(HudState(clockText = timeFmt.format(Date())))
  val hudState: StateFlow<HudState> = _hudState.asStateFlow()

  private val _activeDestination = MutableStateFlow<DestinationTarget?>(null)
  val activeDestination: StateFlow<DestinationTarget?> = _activeDestination.asStateFlow()

  private val _transportMode = MutableStateFlow(TransportMode.BLE)
  val transportMode: StateFlow<TransportMode> = _transportMode.asStateFlow()

  private val _wifiConnectionState = MutableStateFlow<EspConnectionState>(EspConnectionState.Disconnected)
  val wifiConnectionState: StateFlow<EspConnectionState> = _wifiConnectionState.asStateFlow()

  private val _wifiLatencyMs = MutableStateFlow<Long?>(null)
  val wifiLatencyMs: StateFlow<Long?> = _wifiLatencyMs.asStateFlow()

  private val _packetLog = MutableStateFlow<List<PacketLogEntry>>(emptyList())
  val packetLog: StateFlow<List<PacketLogEntry>> = _packetLog.asStateFlow()

  private val _touchPreviewPage = MutableStateFlow(CydTouchPage.HUD)
  val touchPreviewPage: StateFlow<CydTouchPage> = _touchPreviewPage.asStateFlow()

  private val _selectedVariant = MutableStateFlow(CydHardwareVariant.ILI9341_MICRO)
  val selectedVariant: StateFlow<CydHardwareVariant> = _selectedVariant.asStateFlow()

  private val _firmwareFiles = MutableStateFlow<List<FirmwareFileInfo>>(emptyList())
  val firmwareFiles: StateFlow<List<FirmwareFileInfo>> = _firmwareFiles.asStateFlow()

  private val _selectedFileIndex = MutableStateFlow(0)
  val selectedFileIndex: StateFlow<Int> = _selectedFileIndex.asStateFlow()

  private val _toastMessage = MutableStateFlow<String?>(null)
  val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

  private val _espWifiStatusText = MutableStateFlow("Chưa nhận phản hồi từ ESP32")
  val espWifiStatusText: StateFlow<String> = _espWifiStatusText.asStateFlow()

  private val _espScannedNetworks = MutableStateFlow<List<EspWifiScanItem>>(emptyList())
  val espScannedNetworks: StateFlow<List<EspWifiScanItem>> = _espScannedNetworks.asStateFlow()

  private val _espWifiScanning = MutableStateFlow(false)
  val espWifiScanning: StateFlow<Boolean> = _espWifiScanning.asStateFlow()

  val gpsTelemetry: StateFlow<GpsTelemetry> = gpsEngine.telemetry
  val bleDevices: StateFlow<List<BleDeviceItem>> = bleClient.devices
  val bleConnectionState: StateFlow<EspConnectionState> = bleClient.connectionState
  val listenerStatus: StateFlow<ListenerStatus> = NavigationNotificationHub.status

  private var syncLoopJob: Job? = null

  init {
    _firmwareFiles.value = firmwareRepo.loadFirmwareFiles()

    viewModelScope.launch {
      prefsRepo.settingsFlow.collect { stored ->
        _settings.value = stored
        _hudState.update {
          it.copy(
            speedUnit = if (stored.useMph) "mph" else "km/h",
            distanceUnit = if (stored.useImperialDist) "ft" else "m",
            themePreset = HudThemePreset.fromCode(stored.hudThemeCode),
            brightness = stored.hudBrightness,
            rotation = stored.hudRotation,
            autoDimLdr = stored.hudAutoDim,
            layoutMode = HudLayoutMode.fromCode(stored.hudLayoutCode),
            voiceMuted = stored.hudVoiceMuted,
          )
        }
      }
    }

    // Observe real GPS & rotation-vector compass telemetry
    viewModelScope.launch {
      gpsEngine.telemetry.collect { gps ->
        val stored = _settings.value
        // Apply +4 km/h speedometer calibration offset when moving
        val calibratedKmh = if (gps.speedKmh >= 1.0f) gps.speedKmh + 4.0f else 0f
        val displaySpeed = if (stored.useMph) (calibratedKmh * 0.621371f) else calibratedKmh
        val dest = _activeDestination.value
        var distVal = _hudState.value.distanceValue
        var distUnit = _hudState.value.distanceUnit
        var bearing = -1f
        var remainText = _hudState.value.remainingText
        var etaText = _hudState.value.etaText
        var progress = _hudState.value.distanceProgress

        if (gps.hasFix && gps.latitude != null && gps.longitude != null &&
          dest?.latitude != null && dest.longitude != null
        ) {
          val (distMeters, destBearing) = GpsTelemetryEngine.distanceAndBearing(
            gps.latitude, gps.longitude, dest.latitude, dest.longitude
          )
          bearing = destBearing
          if (stored.useImperialDist) {
            val miles = distMeters / 1609.34f
            if (miles >= 0.5f) {
              distVal = (miles * 10f).roundToInt() / 10
              distUnit = "mi"
              remainText = String.format(Locale.US, "%.1f mi", miles)
            } else {
              distVal = (distMeters * 3.28084f).roundToInt()
              distUnit = "ft"
              remainText = "$distVal ft"
            }
          } else {
            if (distMeters >= 1000f) {
              val km = distMeters / 1000f
              distVal = km.roundToInt()
              distUnit = "km"
              remainText = String.format(Locale.US, "%.1f km", km)
            } else {
              distVal = distMeters.roundToInt()
              distUnit = "m"
              remainText = "$distVal m"
            }
          }
          progress = (1f - (distMeters / 1000f).coerceIn(0f, 1f))
          val speedMps = (gps.speedKmh / 3.6f).coerceAtLeast(1.5f)
          val etaMillis = System.currentTimeMillis() + ((distMeters / speedMps) * 1000f).toLong()
          etaText = timeFmt.format(Date(etaMillis))
        }

        _hudState.update {
          it.copy(
            speedValue = displaySpeed.roundToInt(),
            speedUnit = if (stored.useMph) "mph" else "km/h",
            headingDeg = gps.headingDeg,
            bearingDeg = bearing,
            distanceValue = distVal,
            distanceUnit = distUnit,
            distanceProgress = progress,
            remainingText = remainText,
            etaText = etaText,
            gpsLive = gps.hasFix,
            clockText = timeFmt.format(Date()),
          )
        }
      }
    }

    // Receive touch-screen setting changes back from ESP32 via BLE Notify
    viewModelScope.launch {
      bleClient.incomingAck.collect { ackJson ->
        logPacket("BLE", "RX", ackJson, true)
        runCatching {
          val obj = JSONObject(ackJson)
          val msgType = obj.optString("t", "ack")
          if (msgType == "wflist") {
            val arr = obj.optJSONArray("nets")
            val parsed = buildList {
              if (arr != null) {
                for (i in 0 until arr.length()) {
                  val item = arr.optJSONObject(i) ?: continue
                  val ssid = item.optString("s")
                  if (ssid.isNotBlank()) add(EspWifiScanItem(ssid, item.optInt("r", -80)))
                }
              }
            }
            _espScannedNetworks.value = parsed
            _espWifiScanning.value = false
            _toastMessage.value = if (parsed.isNotEmpty()) {
              "ESP32 tìm thấy ${parsed.size} mạng Wi-Fi 2.4GHz"
            } else {
              "ESP32 không thấy mạng Wi-Fi 2.4GHz nào"
            }
            return@runCatching
          }
          val th = obj.optInt("th", _hudState.value.themePreset.code)
          val br = obj.optInt("br", _hudState.value.brightness)
          val rt = obj.optInt("rt", _hudState.value.rotation)
          val ad = obj.optInt("ad", if (_hudState.value.autoDimLdr) 1 else 0) == 1
          val ui = obj.optInt("ui", _hudState.value.layoutMode.code)
          val vm = obj.optInt("vm", if (_hudState.value.voiceMuted) 1 else 0) == 1
          val ip = obj.optString("ip", _hudState.value.cydIp)
          val wst = obj.optString("wst", "")
          if (wst.isNotBlank()) {
            _espWifiStatusText.value = "$wst • IP: $ip"
          }
          _hudState.update {
            it.copy(
              themePreset = HudThemePreset.fromCode(th),
              brightness = br,
              rotation = rt,
              autoDimLdr = ad,
              layoutMode = HudLayoutMode.fromCode(ui),
              voiceMuted = vm,
              cydIp = ip,
            )
          }
          prefsRepo.updateHudConfig(th, br, rt, ad)
          prefsRepo.updateHudLayout(ui, vm)
        }
      }
    }

    // Receive live turn-by-turn and road sign updates from local Google Maps & Gofa notifications
    viewModelScope.launch {
      NavigationNotificationHub.latestEvent.collect { update ->
        if (update == null || !_settings.value.autoReadNotifications) return@collect
        when (update.source) {
          "MAPS" -> {
            _hudState.update { current ->
              val nextDistVal = update.turnDistValue ?: current.distanceValue
              val nextDistUnit = update.turnDistUnit ?: current.distanceUnit
              val nextProgress = if (update.turnDistValue != null && update.turnDistUnit != null) {
                val distMeters = when (update.turnDistUnit) {
                  "km" -> update.turnDistValue * 1000f
                  "mi" -> update.turnDistValue * 1609.34f
                  "ft" -> update.turnDistValue * 0.3048f
                  else -> update.turnDistValue.toFloat()
                }
                (1f - (distMeters / 1000f).coerceIn(0f, 1f)).coerceIn(0.08f, 1f)
              } else {
                current.distanceProgress
              }
              current.copy(
                maneuver = update.maneuver ?: current.maneuver,
                distanceValue = nextDistVal,
                distanceUnit = nextDistUnit,
                distanceProgress = nextProgress,
                streetLabel = update.streetLabel?.takeIf { it.isNotBlank() } ?: current.streetLabel,
                etaText = update.etaText ?: current.etaText,
                remainingText = update.remainText ?: current.remainingText,
              )
            }
            pushHudNow(silent = true)
          }
          "GOFA" -> {
            _hudState.update { current ->
              current.copy(
                speedLimit = update.speedLimit ?: current.speedLimit,
                roadSign = update.roadSign ?: current.roadSign,
                signDistanceMeters = update.signDistMeters ?: current.signDistanceMeters,
              )
            }
            pushHudNow(silent = true)
          }
        }
      }
    }

    startPeriodicSync()
  }

  private fun startPeriodicSync() {
    syncLoopJob?.cancel()
    syncLoopJob = viewModelScope.launch {
      while (true) {
        val interval = _settings.value.refreshIntervalMs.coerceIn(250, 2000).toLong()
        _hudState.update { it.copy(clockText = timeFmt.format(Date())) }
        if (_settings.value.autoSync && isConnected()) {
          pushHudNow(silent = true)
        }
        delay(interval)
      }
    }
  }

  fun isConnected(): Boolean =
    bleConnectionState.value is EspConnectionState.Connected ||
      wifiConnectionState.value is EspConnectionState.Connected

  fun handleIncomingIntent(intent: Intent?) {
    val parsed = GoogleMapsShareParser.parseIntent(intent) ?: return
    setDestination(parsed, saveRecent = true)
    _toastMessage.value = "Đã nhận điểm đến: ${parsed.label}"
  }

  fun setDestination(target: DestinationTarget, saveRecent: Boolean = true) {
    _activeDestination.value = target
    _hudState.update {
      it.copy(
        streetLabel = target.label,
        maneuver = ManeuverType.STRAIGHT,
      )
    }
    if (saveRecent) {
      viewModelScope.launch { prefsRepo.addRecentDestination(target) }
    }
    pushHudNow(silent = true)
  }

  fun removeRecentDestination(target: DestinationTarget) {
    viewModelScope.launch { prefsRepo.removeRecentDestination(target) }
  }

  fun setManualManeuver(maneuver: ManeuverType) {
    _hudState.update { it.copy(maneuver = maneuver) }
    pushHudNow(silent = true)
  }

  fun setSpeedLimit(limit: Int) {
    _hudState.update { it.copy(speedLimit = limit.coerceIn(0, 200)) }
    pushHudNow(silent = true)
  }

  fun setRoadSign(sign: RoadSignType, distanceMeters: Int = _hudState.value.signDistanceMeters) {
    _hudState.update {
      it.copy(
        roadSign = sign,
        signDistanceMeters = if (sign == RoadSignType.NONE) 0 else distanceMeters.coerceAtLeast(0),
      )
    }
    pushHudNow(silent = true)
  }

  fun setManualTurnInfo(label: String, distanceValue: Int, progress: Float = 0.65f) {
    _hudState.update {
      it.copy(
        streetLabel = label.ifBlank { "Đang dẫn đường" },
        distanceValue = distanceValue.coerceAtLeast(0),
        distanceProgress = progress.coerceIn(0f, 1f),
      )
    }
    pushHudNow(silent = false)
  }

  fun setHudTheme(preset: HudThemePreset) {
    _hudState.update { it.copy(themePreset = preset) }
    viewModelScope.launch {
      prefsRepo.updateHudConfig(preset.code, _hudState.value.brightness, _hudState.value.rotation, _hudState.value.autoDimLdr)
    }
    sendConfigCommand()
  }

  fun setHudBrightness(value: Int) {
    val clamped = value.coerceIn(10, 100)
    _hudState.update { it.copy(brightness = clamped, autoDimLdr = false) }
    viewModelScope.launch {
      prefsRepo.updateHudConfig(_hudState.value.themePreset.code, clamped, _hudState.value.rotation, false)
    }
    sendConfigCommand()
  }

  fun setAutoDimLdr(enabled: Boolean) {
    _hudState.update { it.copy(autoDimLdr = enabled) }
    viewModelScope.launch {
      prefsRepo.updateHudConfig(_hudState.value.themePreset.code, _hudState.value.brightness, _hudState.value.rotation, enabled)
    }
    sendConfigCommand()
  }

  fun setHudRotation(rotation: Int) {
    val rot = rotation and 3
    _hudState.update { it.copy(rotation = rot) }
    viewModelScope.launch {
      prefsRepo.updateHudConfig(_hudState.value.themePreset.code, _hudState.value.brightness, rot, _hudState.value.autoDimLdr)
    }
    sendConfigCommand()
  }

  fun rotateHudNext() {
    setHudRotation((_hudState.value.rotation + 1) % 4)
  }

  fun setHudLayoutMode(mode: HudLayoutMode, autoRotate: Boolean = true) {
    val targetRot = if (autoRotate) {
      if (mode == HudLayoutMode.REPINAV) 0 else 1
    } else {
      _hudState.value.rotation
    }
    _hudState.update { it.copy(layoutMode = mode, rotation = targetRot) }
    viewModelScope.launch {
      prefsRepo.updateHudLayout(mode.code, _hudState.value.voiceMuted)
      prefsRepo.updateHudConfig(
        _hudState.value.themePreset.code,
        _hudState.value.brightness,
        targetRot,
        _hudState.value.autoDimLdr,
      )
    }
    _touchPreviewPage.value = CydTouchPage.HUD
    sendConfigCommand()
    pushHudNow(silent = true)
    _toastMessage.value = if (mode == HudLayoutMode.REPINAV) {
      "Đã chuyển sang giao diện REPINAV (Dọc 240×320)"
    } else {
      "Đã quay lại giao diện Classic HUD"
    }
  }

  fun toggleHudLayoutMode() {
    val next = if (_hudState.value.layoutMode == HudLayoutMode.REPINAV) {
      HudLayoutMode.CLASSIC
    } else {
      HudLayoutMode.REPINAV
    }
    setHudLayoutMode(next)
  }

  fun toggleVoiceMuted() {
    val next = !_hudState.value.voiceMuted
    _hudState.update { it.copy(voiceMuted = next) }
    viewModelScope.launch {
      prefsRepo.updateHudLayout(_hudState.value.layoutMode.code, next)
    }
    sendConfigCommand()
  }

  fun setTouchPreviewPage(page: CydTouchPage) {
    _touchPreviewPage.value = page
    val screenKey = if (page == CydTouchPage.HUD) "hud" else "settings"
    val json = JSONObject().apply {
      put("t", "scr")
      put("p", screenKey)
    }.toString()
    sendRawPayload(json, silent = true)
  }

  fun toggleCydBlePreview() {
    _hudState.update { it.copy(bleEnabledOnCyd = !it.bleEnabledOnCyd) }
  }

  fun setCydWifiModePreview(mode: Int) {
    val ip = when (mode) {
      0 -> "OFF"
      1 -> "192.168.4.1"
      else -> _settings.value.espWifiIp
    }
    _hudState.update { it.copy(wifiModeOnCyd = mode, cydIp = ip) }
  }

  fun setTransportMode(mode: TransportMode) {
    _transportMode.value = mode
  }

  fun connectBleDevice(device: BleDeviceItem) {
    bleClient.connect(device)
  }

  fun disconnectActive() {
    bleClient.disconnect()
    _wifiConnectionState.value = EspConnectionState.Disconnected
    _wifiLatencyMs.value = null
  }

  fun updateWifiEndpointFromBle(ip: String) {
    val clean = ip.trim()
    if (clean.isBlank() || clean == "OFF") return
    viewModelScope.launch {
      prefsRepo.updateWifiEndpoint(clean, _settings.value.espWifiPort)
    }
    _transportMode.value = TransportMode.WIFI
    _toastMessage.value = "Đã chuyển IP sang $clean"
  }

  fun requestEspWifiScanOverBle() {
    if (bleConnectionState.value !is EspConnectionState.Connected) {
      _toastMessage.value = "Hãy kết nối BLE với ESP32 trước"
      return
    }
    _espWifiScanning.value = true
    _espWifiStatusText.value = "Đang quét mạng 2.4GHz từ ESP32..."
    val json = JSONObject().apply { put("t", "wfscan") }.toString()
    val ok = bleClient.sendJson(json)
    logPacket("BLE", "TX", json, ok)
    if (!ok) {
      _espWifiScanning.value = false
      _toastMessage.value = "Gửi lệnh quét Wi-Fi qua BLE thất bại"
    }
  }

  fun configureEspWifiOverBle(ssid: String, password: String, mode: Int) {
    if (bleConnectionState.value !is EspConnectionState.Connected) {
      _toastMessage.value = "Hãy kết nối BLE với ESP32 trước"
      return
    }
    val json = JSONObject().apply {
      put("t", "wifi")
      put("m", mode.coerceIn(0, 2))
      put("ssid", ssid.trim())
      put("pass", password)
    }.toString()
    val ok = bleClient.sendJson(json)
    logPacket("BLE", "TX", json, ok)
    _espWifiStatusText.value = when (mode) {
      0 -> "Đã gửi lệnh tắt Wi-Fi"
      1 -> "Đã gửi lệnh bật AP (CYD-MapHUD)"
      else -> "Đang kết nối ESP32 tới ${ssid.trim()}..."
    }
    _toastMessage.value = if (ok) {
      "Đã gửi cấu hình Wi-Fi/4G qua Bluetooth!"
    } else {
      "Gửi cấu hình qua BLE thất bại"
    }
  }

  fun testWifiConnection(ip: String, port: Int) {
    viewModelScope.launch {
      prefsRepo.updateWifiEndpoint(ip, port)
      _wifiConnectionState.value = EspConnectionState.Connecting("$ip:$port")
      val res = wifiClient.pingStatus(ip, port)
      if (res.ok) {
        _wifiLatencyMs.value = res.latencyMs
        _wifiConnectionState.value = EspConnectionState.Connected(
          name = "ESP32-CYD-HUD (Wi-Fi)",
          address = "$ip:$port",
          transport = TransportMode.WIFI,
        )
        _hudState.update { it.copy(cydIp = ip) }
        logPacket("WIFI", "RX", res.statusJson.ifBlank { "{\"ok\":true}" }, true)
        _toastMessage.value = "Kết nối Wi-Fi thành công (${res.latencyMs} ms)"
      } else {
        _wifiLatencyMs.value = null
        _wifiConnectionState.value = EspConnectionState.Error(res.error ?: "Không kết nối được Wi-Fi")
        logPacket("WIFI", "RX", res.error ?: "Timeout", false)
      }
    }
  }

  private fun sendConfigCommand() {
    val h = _hudState.value
    val json = JSONObject().apply {
      put("t", "cfg")
      put("th", h.themePreset.code)
      put("br", h.brightness)
      put("rt", h.rotation)
      put("ad", if (h.autoDimLdr) 1 else 0)
      put("ui", h.layoutMode.code)
      put("vm", if (h.voiceMuted) 1 else 0)
    }.toString()
    sendRawPayload(json, silent = true)
  }

  fun pushHudNow(silent: Boolean = false) {
    val h = _hudState.value
    val asciiStreet = GoogleMapsShareParser.toAsciiHud(h.streetLabel)
    val json = h.toCompactJson(asciiStreet)
    sendRawPayload(json, silent = silent)
  }

  private fun sendRawPayload(json: String, silent: Boolean) {
    val bleConnected = bleConnectionState.value is EspConnectionState.Connected
    val wifiConnected = wifiConnectionState.value is EspConnectionState.Connected
    if (bleConnected) {
      val ok = bleClient.sendJson(json)
      logPacket("BLE", "TX", json, ok)
      if (!silent) _toastMessage.value = if (ok) "Đã gửi khung HUD qua BLE" else "Gửi BLE thất bại"
    } else if (wifiConnected) {
      val s = _settings.value
      viewModelScope.launch {
        val ok = wifiClient.postHudJson(s.espWifiIp, s.espWifiPort, json)
        logPacket("WIFI", "TX", json, ok)
        if (!silent) _toastMessage.value = if (ok) "Đã gửi khung HUD qua Wi-Fi" else "Gửi Wi-Fi thất bại"
      }
    } else if (!silent) {
      logPacket("LOCAL", "TX", json, false)
      _toastMessage.value = "Chưa kết nối ESP32 — đã cập nhật xem trước"
    }
  }

  private fun logPacket(transport: String, direction: String, payload: String, ok: Boolean) {
    val entry = PacketLogEntry(
      timestamp = logTimeFmt.format(Date()),
      transport = transport,
      direction = direction,
      payload = payload,
      ok = ok,
    )
    _packetLog.update { (listOf(entry) + it).take(40) }
  }

  fun clearPacketLog() {
    _packetLog.value = emptyList()
  }

  fun selectVariant(variant: CydHardwareVariant) {
    _selectedVariant.value = variant
  }

  fun selectFirmwareFile(index: Int) {
    _selectedFileIndex.value = index.coerceIn(0, (_firmwareFiles.value.size - 1).coerceAtLeast(0))
  }

  fun pinoutRows(): List<PinoutRow> = firmwareRepo.pinoutFor(_selectedVariant.value)
  fun mergeCommand(): String = firmwareRepo.mergeCommand()

  fun updateAppTheme(mode: AppThemeMode) {
    viewModelScope.launch { prefsRepo.updateThemeMode(mode) }
  }

  fun updateUnits(useMph: Boolean, useImperialDist: Boolean) {
    viewModelScope.launch { prefsRepo.updateUnits(useMph, useImperialDist) }
  }

  fun updateRefreshInterval(ms: Int) {
    viewModelScope.launch { prefsRepo.updateRefreshInterval(ms) }
  }

  fun updateKeepAwake(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.updateKeepAwake(enabled) }
  }

  fun updateAutoSync(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.updateAutoSync(enabled) }
  }

  fun updateAutoReadNotifications(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.updateAutoReadNotifications(enabled) }
  }

  fun clearToast() {
    _toastMessage.value = null
  }

  override fun onCleared() {
    gpsEngine.stop()
    bleClient.disconnect()
    super.onCleared()
  }
}
