package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.example.audio.VoiceStatus
import com.example.data.FirmwareAssetsRepository
import com.example.data.StoredSettings
import com.example.hardware.Esp32BleClient
import com.example.hardware.GpsTelemetryEngine
import com.example.map.GeoPoint
import com.example.map.MapNavState
import com.example.map.VectorRoad
import com.example.model.ApOtaInfo
import com.example.model.BleDeviceItem
import com.example.model.CustomAlertPoint
import com.example.model.CydHardwareVariant
import com.example.model.CydTouchPage
import com.example.model.DestinationTarget
import com.example.model.EspConnectionState
import com.example.model.FirmwareFileInfo
import com.example.model.GpsTelemetry
import com.example.model.HudLayoutMode
import com.example.model.HudState
import com.example.model.HudThemePreset
import com.example.model.ManeuverType
import com.example.model.OtaState
import com.example.model.PacketLogEntry
import com.example.model.PinoutRow
import com.example.model.RoadSignType
import com.example.model.VehicleMode
import com.example.runtime.HudRuntime
import com.example.service.ListenerStatus
import com.example.ui.components.GofaPopupEvent
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {
  private val firmwareRepo = FirmwareAssetsRepository(application)

  private val _selectedVariant = MutableStateFlow(CydHardwareVariant.ILI9341_MICRO)
  val selectedVariant: StateFlow<CydHardwareVariant> = _selectedVariant.asStateFlow()

  private val _firmwareFiles = MutableStateFlow<List<FirmwareFileInfo>>(emptyList())
  val firmwareFiles: StateFlow<List<FirmwareFileInfo>> = _firmwareFiles.asStateFlow()

  private val _selectedFileIndex = MutableStateFlow(0)
  val selectedFileIndex: StateFlow<Int> = _selectedFileIndex.asStateFlow()

  private val _autoReconnectBle = MutableStateFlow(true)
  val autoReconnectBle: StateFlow<Boolean> = _autoReconnectBle.asStateFlow()

  init {
    HudRuntime.init(application)
    _firmwareFiles.value = firmwareRepo.loadFirmwareFiles()
  }

  val gpsEngine: GpsTelemetryEngine get() = HudRuntime.gpsEngine
  val bleClient: Esp32BleClient get() = HudRuntime.bleClient

  val settings: StateFlow<StoredSettings> get() = HudRuntime.settings
  val hudState: StateFlow<HudState> get() = HudRuntime.hudState
  val activeDestination: StateFlow<DestinationTarget?> get() = HudRuntime.activeDestination
  val packetLog: StateFlow<List<PacketLogEntry>> get() = HudRuntime.packetLog
  val touchPreviewPage: StateFlow<CydTouchPage> get() = HudRuntime.touchPreviewPage
  val toastMessage: StateFlow<String?> get() = HudRuntime.toastMessage
  val bgServiceRunning: StateFlow<Boolean> get() = HudRuntime.bgServiceRunning
  val gpsTelemetry: StateFlow<GpsTelemetry> get() = HudRuntime.gpsTelemetry
  val bleDevices: StateFlow<List<BleDeviceItem>> get() = HudRuntime.bleDevices
  val bleConnectionState: StateFlow<EspConnectionState> get() = HudRuntime.bleConnectionState
  val listenerStatus: StateFlow<ListenerStatus> get() = HudRuntime.listenerStatus
  val otaState: StateFlow<OtaState> get() = HudRuntime.otaState
  val apOtaInfo: StateFlow<ApOtaInfo> get() = HudRuntime.apOtaInfo
  val voiceStatus: StateFlow<VoiceStatus> get() = HudRuntime.voiceStatus
  val overspeedSimActive: StateFlow<Boolean> get() = HudRuntime.overspeedSimActive
  val gofaAutoCycleActive: StateFlow<Boolean> get() = HudRuntime.gofaAutoCycleActive
  val simulatedPopup: StateFlow<GofaPopupEvent?> get() = HudRuntime.simulatedPopup
  val espMapMode: StateFlow<Int> get() = HudRuntime.espMapMode

  fun startBleOta(uri: Uri, context: Context) = HudRuntime.startBleOta(uri, context)
  fun cancelBleOta() = HudRuntime.cancelBleOta()
  fun resetOtaState() = HudRuntime.resetOtaState()
  fun switchEspToApOta() = HudRuntime.switchEspToApOta()
  fun dismissApOtaInfo() = HudRuntime.dismissApOtaInfo()
  fun uploadFirmwareViaAp(uri: Uri, context: Context) = HudRuntime.uploadFirmwareViaAp(uri, context)
  fun exitEspApMode(context: Context) = HudRuntime.exitEspApMode(context)
  fun bleHasOtaSupport(): Boolean = HudRuntime.bleClient.hasOtaCharacteristic()

  fun handleIncomingIntent(intent: Intent?) = HudRuntime.handleIncomingIntent(intent)
  fun setDestination(target: DestinationTarget, saveRecent: Boolean = true) = HudRuntime.setDestination(target, saveRecent)
  fun removeRecentDestination(target: DestinationTarget) = HudRuntime.removeRecentDestination(target)
  fun setManualManeuver(maneuver: ManeuverType) = HudRuntime.setManualManeuver(maneuver)
  fun setSpeedLimit(limit: Int) = HudRuntime.setSpeedLimit(limit)
  fun setRoadSign(sign: RoadSignType, distanceMeters: Int = hudState.value.signDistanceMeters) =
    HudRuntime.setRoadSign(sign, distanceMeters)
  fun setCameraAlert(alert: RoadSignType, distanceMeters: Int = hudState.value.cameraDistanceMeters) =
    HudRuntime.setCameraAlert(alert, distanceMeters)
  fun clearAlerts() = HudRuntime.clearAlerts()
  fun addCustomAlert(point: CustomAlertPoint) = HudRuntime.addCustomAlert(point)
  fun removeCustomAlert(id: String) = HudRuntime.removeCustomAlert(id)
  fun updateCustomAlertsEnabled(enabled: Boolean) = HudRuntime.updateCustomAlertsEnabled(enabled)
  fun setManualTurnInfo(label: String, distanceValue: Int, progress: Float = 0.65f) =
    HudRuntime.setManualTurnInfo(label, distanceValue, progress)
  fun setHudTheme(preset: HudThemePreset) = HudRuntime.setHudTheme(preset)
  fun setHudBrightness(value: Int) = HudRuntime.setHudBrightness(value)
  fun setAutoDimLdr(enabled: Boolean) = HudRuntime.setAutoDimLdr(enabled)
  fun setHudTouchEnabled(enabled: Boolean) = HudRuntime.setHudTouchEnabled(enabled)
  fun setRepinavBg(mode: com.example.model.RepinavBgMode) = HudRuntime.setRepinavBg(mode)
  fun setHudRotation(rotation: Int) = HudRuntime.setHudRotation(rotation)
  fun rotateHudNext() = HudRuntime.rotateHudNext()
  fun setHudLayoutMode(mode: HudLayoutMode) = HudRuntime.setHudLayoutMode(mode)
  fun toggleHudLayoutMode() = HudRuntime.toggleHudLayoutMode()
  fun updateSpeedOffset(band: Int, value: Int) = HudRuntime.updateSpeedOffset(band, value)
  fun toggleVoiceMuted() = HudRuntime.toggleVoiceMuted()
  fun testVoiceAlert() = HudRuntime.testVoiceAlert()
  fun simulateSpeedLimitPopup() = HudRuntime.simulateSpeedLimitPopup()
  fun simulateCameraPopup() = HudRuntime.simulateCameraPopup()
  fun setSimSpeed(speedKmh: Int) = HudRuntime.setSimSpeed(speedKmh)
  fun setSimSpeedLimit(limit: Int) = HudRuntime.setSimSpeedLimit(limit)
  fun toggleSimRightSign(iconId: Int, defaultDist: Int = 250) = HudRuntime.toggleSimRightSign(iconId, defaultDist)
  fun toggleSimLeftCamera(iconId: Int, defaultDist: Int = 250) = HudRuntime.toggleSimLeftCamera(iconId, defaultDist)
  fun applySimPreset(preset: Int) = HudRuntime.applySimPreset(preset)
  fun toggleGofaAutoCycle() = HudRuntime.toggleGofaAutoCycle()
  fun stopGofaSimulation() = HudRuntime.stopGofaSimulation()
  fun dismissSimulatedPopup() = HudRuntime.dismissSimulatedPopup()
  fun toggleOverspeedSimulation() = HudRuntime.toggleOverspeedSimulation()
  fun setTouchPreviewPage(page: CydTouchPage) = HudRuntime.setTouchPreviewPage(page)
  fun toggleCydBlePreview() = HudRuntime.toggleCydBlePreview()
  fun connectBleDevice(device: BleDeviceItem) = HudRuntime.connectBleDevice(device)
  fun disconnectActive() = HudRuntime.disconnectBle()
  fun pushHudNow(silent: Boolean = false) = HudRuntime.pushHudNow(silent)
  fun sendInAppRouteToEsp(
    maneuver: ManeuverType,
    distMeters: Int,
    streetVn: String,
    etaText: String,
    remainText: String,
    miniPathFlatPx: List<Int>,
    lat: Double? = null,
    lon: Double? = null,
    headingDeg: Float = 0f,
    turnProgress: Float = 0.5f,
  ) = HudRuntime.sendInAppRouteToEsp(
    maneuver, distMeters, streetVn, etaText, remainText, miniPathFlatPx,
    lat, lon, headingDeg, turnProgress,
  )
  fun stopInAppRouteToEsp() = HudRuntime.stopInAppRouteToEsp()
  val mapNavSimActive: StateFlow<Boolean> get() = HudRuntime.mapNavSimActive
  fun realGpsSnapshot(): GpsTelemetry = HudRuntime.gpsEngine.realTelemetrySnapshot
  fun setSimulatedNavFix(
    lat: Double,
    lon: Double,
    speedKmh: Float,
    headingDeg: Float,
    destLabel: String? = null,
    maneuver: ManeuverType? = null,
    distMeters: Int? = null,
    turnProgress: Float? = null,
    streetVn: String? = null,
    etaText: String? = null,
    remainText: String? = null,
  ) = HudRuntime.setSimulatedNavFix(
    lat = lat,
    lon = lon,
    speedKmh = speedKmh,
    headingDeg = headingDeg,
    destLabel = destLabel,
    maneuver = maneuver,
    distMeters = distMeters,
    turnProgress = turnProgress,
    streetVn = streetVn,
    etaText = etaText,
    remainText = remainText,
  )
  fun clearSimulatedNavFix() = HudRuntime.clearSimulatedNavFix()
  val mapNavState: StateFlow<MapNavState> get() = HudRuntime.mapNavState
  fun bootstrapMapNav() = HudRuntime.bootstrapMapNav()
  fun selectMapDestination(target: GeoPoint, label: String, anchorToUserGps: Boolean = true) =
    HudRuntime.selectMapDestination(target, label, anchorToUserGps)
  fun requestMapRoute(from: GeoPoint, to: GeoPoint, reason: String, isReroute: Boolean = false) =
    HudRuntime.requestMapRoute(from, to, reason, isReroute)
  fun toggleMapSimulation() = HudRuntime.toggleMapSimulation()
  fun stopMapSimulation() = HudRuntime.stopMapSimulation()
  fun simulateMapOffRoute() = HudRuntime.simulateMapOffRoute()
  fun clearMapRoute() = HudRuntime.clearMapRoute()
  fun setMapSyncRouteToEsp(enabled: Boolean) = HudRuntime.setMapSyncRouteToEsp(enabled)
  fun updateMapVectorRoads(roads: List<VectorRoad>) = HudRuntime.updateMapVectorRoads(roads)
  fun switchEspDisplayToRepinav() = HudRuntime.switchEspDisplayToRepinav()
  fun setEspDisplayMode(mode: HudLayoutMode) = HudRuntime.setEspDisplayMode(mode)
  fun sendMapRoadsToEsp(roadsFlat: List<Int>) = HudRuntime.sendMapRoadsToEsp(roadsFlat)
  fun toggleEspMapRepinav() = HudRuntime.toggleEspMapRepinav()
  fun rebootEsp32() = HudRuntime.rebootEsp32()
  fun clearPacketLog() = HudRuntime.clearPacketLog()
  fun clearToast() = HudRuntime.clearToast()

  fun setAutoReconnectBle(enabled: Boolean) {
    _autoReconnectBle.value = enabled
    HudRuntime.setAutoReconnectBle(enabled)
  }

  fun startBackgroundService(context: Context) = HudRuntime.startBackgroundService(context)
  fun stopBackgroundService(context: Context, disconnectBle: Boolean = false) =
    HudRuntime.stopBackgroundService(context, disconnectBle)

  fun selectVariant(variant: CydHardwareVariant) {
    _selectedVariant.value = variant
  }

  fun selectFirmwareFile(index: Int) {
    _selectedFileIndex.value = index.coerceIn(0, (_firmwareFiles.value.size - 1).coerceAtLeast(0))
  }

  fun pinoutRows(): List<PinoutRow> = firmwareRepo.pinoutFor(_selectedVariant.value)
  fun mergeCommand(): String = firmwareRepo.mergeCommand()

  fun updateAppTheme(mode: AppThemeMode) = HudRuntime.updateAppTheme(mode)
  fun updateUnits(useMph: Boolean, useImperialDist: Boolean) = HudRuntime.updateUnits(useMph, useImperialDist)
  fun updateRefreshInterval(ms: Int) = HudRuntime.updateRefreshInterval(ms)
  fun updateKeepAwake(enabled: Boolean) = HudRuntime.updateKeepAwake(enabled)
  fun updateAutoSync(enabled: Boolean) = HudRuntime.updateAutoSync(enabled)
  fun updateAutoReadNotifications(enabled: Boolean) = HudRuntime.updateAutoReadNotifications(enabled)
  fun setVehicleMode(mode: VehicleMode) = HudRuntime.setVehicleMode(mode)
}
