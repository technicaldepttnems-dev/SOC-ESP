package com.example.runtime

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.content.ContextCompat
import com.example.audio.VoiceAlertSpeaker
import com.example.audio.VoiceStatus
import com.example.data.GoogleMapsShareParser
import com.example.data.PreferencesRepository
import com.example.data.StoredSettings
import com.example.hardware.Esp32BleClient
import com.example.hardware.EspWifiMapClient
import com.example.hardware.EspWifiPostResult
import com.example.hardware.GpsTelemetryEngine
import com.example.map.GeoPoint
import com.example.map.MapLayerMode
import com.example.map.RouteResult
import com.example.map.WifiMapFrameRenderer
import com.example.model.ApOtaInfo
import com.example.model.BleDeviceItem
import com.example.model.CustomAlertCategory
import com.example.model.CustomAlertPoint
import com.example.model.CydTouchPage
import com.example.model.DestinationTarget
import com.example.model.EspConnectionState
import com.example.model.GofaIcons
import com.example.model.GofaSimBadge
import com.example.model.GofaSigns
import com.example.model.Esp32Protocol
import com.example.model.GpsTelemetry
import com.example.model.HudLayoutMode
import com.example.model.HudState
import com.example.model.HudThemePreset
import com.example.model.ManeuverType
import com.example.model.OtaState
import com.example.model.PacketLogEntry
import com.example.model.RepinavBgMode
import com.example.model.RoadSignType
import com.example.model.VehicleMode
import com.example.service.HudSyncService
import com.example.service.RepinavBubble
import com.example.service.ListenerStatus
import com.example.service.NavigationNotificationHub
import com.example.ui.components.GofaPopupEvent
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Process-scoped runtime hosting BLE GATT, GPS telemetry, NotificationListener
 * aggregation, and the periodic ESP32 push loop so background syncing keeps
 * working seamlessly even when the screen turns off or Google Maps is open.
 */
object HudRuntime {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
  private val logTimeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

  @Volatile
  private var initialized = false
  private var appContext: Context? = null

  lateinit var prefsRepo: PreferencesRepository
    private set
  lateinit var gpsEngine: GpsTelemetryEngine
    private set
  lateinit var bleClient: Esp32BleClient
    private set
  lateinit var voiceSpeaker: VoiceAlertSpeaker
    private set

  private val _settings = MutableStateFlow(StoredSettings())
  val settings: StateFlow<StoredSettings> = _settings.asStateFlow()

  private val _hudState = MutableStateFlow(HudState(clockText = timeFmt.format(Date())))
  val hudState: StateFlow<HudState> = _hudState.asStateFlow()

  private val _activeDestination = MutableStateFlow<DestinationTarget?>(null)
  val activeDestination: StateFlow<DestinationTarget?> = _activeDestination.asStateFlow()

  private val _packetLog = MutableStateFlow<List<PacketLogEntry>>(emptyList())
  val packetLog: StateFlow<List<PacketLogEntry>> = _packetLog.asStateFlow()

  private val _touchPreviewPage = MutableStateFlow(CydTouchPage.HUD)
  val touchPreviewPage: StateFlow<CydTouchPage> = _touchPreviewPage.asStateFlow()

  private val _toastMessage = MutableStateFlow<String?>(null)
  val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

  private val _bgServiceRunning = MutableStateFlow(false)
  val bgServiceRunning: StateFlow<Boolean> = _bgServiceRunning.asStateFlow()

  private val _otaState = MutableStateFlow<OtaState>(OtaState.Idle)
  val otaState: StateFlow<OtaState> = _otaState.asStateFlow()

  private val _apOtaInfo = MutableStateFlow(ApOtaInfo())
  val apOtaInfo: StateFlow<ApOtaInfo> = _apOtaInfo.asStateFlow()

  private val _overspeedSimActive = MutableStateFlow(false)
  val overspeedSimActive: StateFlow<Boolean> = _overspeedSimActive.asStateFlow()
  private var overspeedSimJob: Job? = null

  private val _gofaAutoCycleActive = MutableStateFlow(false)
  val gofaAutoCycleActive: StateFlow<Boolean> = _gofaAutoCycleActive.asStateFlow()
  private var gofaAutoCycleJob: Job? = null

  private val _simulatedPopup = MutableStateFlow<GofaPopupEvent?>(null)
  val simulatedPopup: StateFlow<GofaPopupEvent?> = _simulatedPopup.asStateFlow()

  private val _espMapMode = MutableStateFlow(0) // 0=REPINAV (default), 1..4=SD/Sim Map, 5=Wi-Fi Live Satellite
  val espMapMode: StateFlow<Int> = _espMapMode.asStateFlow()
  private val _lastNonZeroEspMapMode = MutableStateFlow(5) // Default map mode: 5 = Wi-Fi Live Satellite
  val lastNonZeroEspMapMode: StateFlow<Int> = _lastNonZeroEspMapMode.asStateFlow()

  private val wifiMapClient = EspWifiMapClient()
  private var wifiMapRenderer: WifiMapFrameRenderer? = null
  private var wifiMapStreamJob: Job? = null
  private val _wifiMapConnState = MutableStateFlow(0) // 0=off/idle, 1=connecting, 2=connected
  val wifiMapConnState: StateFlow<Int> = _wifiMapConnState.asStateFlow()
  private val _wifiMapEspIp = MutableStateFlow("")
  val wifiMapEspIp: StateFlow<String> = _wifiMapEspIp.asStateFlow()
  private val _wifiMapFramesSent = MutableStateFlow(0)
  val wifiMapFramesSent: StateFlow<Int> = _wifiMapFramesSent.asStateFlow()
  private val _wifiMapLastKb = MutableStateFlow(0f)
  val wifiMapLastKb: StateFlow<Float> = _wifiMapLastKb.asStateFlow()
  private val _wifiMapLastError = MutableStateFlow<String?>(null)
  val wifiMapLastError: StateFlow<String?> = _wifiMapLastError.asStateFlow()
  private val _wifiMapRssiDbm = MutableStateFlow(0)
  val wifiMapRssiDbm: StateFlow<Int> = _wifiMapRssiDbm.asStateFlow()
  private val _wifiMapHeapKb = MutableStateFlow(0)
  val wifiMapHeapKb: StateFlow<Int> = _wifiMapHeapKb.asStateFlow()
  private val _wifiMapFwAckReceived = MutableStateFlow(false)
  val wifiMapFwAckReceived: StateFlow<Boolean> = _wifiMapFwAckReceived.asStateFlow()
  private var lastWmapCfgSentMs = 0L
  private var lastWifiFrameSig = ""
  private var lastWifiFrameSentMs = 0L
  @Volatile private var sharedWifiRoute: RouteResult? = null
  @Volatile private var sharedWifiDestLabel: String? = null
  @Volatile private var sharedWifiHeadingUp: Boolean = false
  @Volatile private var sharedSimPoint: GeoPoint? = null
  @Volatile private var sharedSimHeading: Float? = null
  @Volatile private var sharedSimSpeedKmh: Int? = null

  private var simLimitIdx = 0
  private var simCamIdx = 0

  private val _defaultVoiceStatus = MutableStateFlow(VoiceStatus())
  val voiceStatus: StateFlow<VoiceStatus>
    get() = if (initialized) voiceSpeaker.status else _defaultVoiceStatus

  val gpsTelemetry: StateFlow<GpsTelemetry> get() = gpsEngine.telemetry
  val bleDevices: StateFlow<List<BleDeviceItem>> get() = bleClient.devices
  val bleConnectionState: StateFlow<EspConnectionState> get() = bleClient.connectionState
  val listenerStatus: StateFlow<ListenerStatus> get() = NavigationNotificationHub.status

  private var syncLoopJob: Job? = null
  private var otaJob: Job? = null
  @Volatile
  private var otaBusy = false
  @Volatile
  private var otaReadySignal: CompletableDeferred<Pair<Boolean, String?>>? = null
  @Volatile
  private var otaDoneSignal: CompletableDeferred<Pair<Boolean, String?>>? = null

  // Voice alert anti-spam tracking
  private var lastSpokenLimit = -1
  private var wasOverSpeed = false
  private var lastOverspeedSpeakMs = 0L
  private var lastSpokenCam = RoadSignType.NONE
  private var lastCamSpeakMs = 0L
  private var lastSpokenSign = RoadSignType.NONE
  private var lastSignSpeakMs = 0L
  private var lastSpokenManeuver: ManeuverType? = null
  private var lastTurnSpeakMs = 0L
  private var voiceBaselineCaptured = false

  // Custom offline GPS alert tracking (runs seamlessly even when screen is locked)
  private var lastExternalAlertMs = 0L
  private var customCamActive = false
  private var customSignActive = false
  private var customSpeedActive = false
  private var lastCustomAlertPushMs = 0L

  // Explicit Google Maps / manual navigation ownership (prevents idle APK from blocking GOFA 0x3038)
  @Volatile
  private var lastMapsNotifMs = 0L
  @Volatile
  private var lastMapsPollMs = 0L
  @Volatile
  private var manualNavOverrideUntilMs = 0L
  @Volatile
  private var lastSentNavActive = false

  private fun isMapsNavActiveNow(nowMs: Long = System.currentTimeMillis()): Boolean {
    if (nowMs < manualNavOverrideUntilMs) return true
    if (!NavigationNotificationHub.mapsActive.value || lastMapsNotifMs <= 0L) return false
    // Keep Maps active while listener confirms the notification is still on the status bar.
    // Only apply a staleness timeout if the listener itself is disconnected.
    return NavigationNotificationHub.status.value.serviceConnected || (nowMs - lastMapsNotifMs) < 45_000L
  }

  @Synchronized
  fun init(context: Context) {
    if (initialized) return
    val app = context.applicationContext
    appContext = app
    prefsRepo = PreferencesRepository(app)
    gpsEngine = GpsTelemetryEngine(app)
    bleClient = Esp32BleClient(app)
    voiceSpeaker = VoiceAlertSpeaker(app)
    initialized = true

    scope.launch {
      prefsRepo.settingsFlow.collect { stored ->
        _settings.value = stored
        val vehMode = VehicleMode.fromCode(stored.vehicleModeCode)
        _hudState.update { cur ->
          cur.copy(
            speedUnit = if (stored.useMph) "mph" else "km/h",
            distanceUnit = if (stored.useImperialDist) "ft" else "m",
            themePreset = HudThemePreset.fromCode(stored.hudThemeCode),
            brightness = stored.hudBrightness,
            rotation = stored.hudRotation,
            autoDimLdr = stored.hudAutoDim,
            layoutMode = HudLayoutMode.fromCode(stored.hudLayoutCode),
            voiceMuted = stored.hudVoiceMuted,
            touchEnabled = stored.hudTouchEnabled,
            repinavBg = RepinavBgMode.fromCode(stored.repinavBgCode),
            vehicleMode = vehMode,
            speedLimit = vehMode.applySpeedLimit(cur.rawSpeedLimit),
          )
        }
        voiceSpeaker.setMuted(stored.hudVoiceMuted)
        if (stored.wifiMapEspIp.isNotBlank() && _wifiMapEspIp.value.isBlank()) {
          _wifiMapEspIp.value = stored.wifiMapEspIp
        }
        if (stored.wifiMapEnabled && _espMapMode.value == 5 && wifiMapStreamJob?.isActive != true) {
          startWifiMapStreamLoop()
        } else if (!stored.wifiMapEnabled && wifiMapStreamJob?.isActive == true) {
          stopWifiMapStreamLoop()
        }
      }
    }

    // Automatic spoken Vietnamese alert observer (works even when screen is locked!)
    scope.launch {
      _hudState.collect { hud ->
        if (!voiceBaselineCaptured) {
          lastSpokenLimit = hud.speedLimit
          lastSpokenCam = hud.cameraAlert
          lastSpokenSign = hud.roadSign
          lastSpokenManeuver = hud.maneuver
          voiceBaselineCaptured = true
          return@collect
        }
        if (hud.voiceMuted || otaBusy) {
          wasOverSpeed = (hud.speedLimit > 0 && hud.speedValue > hud.speedLimit)
          return@collect
        }
        val now = System.currentTimeMillis()

        // 1) Overspeed alert (highest priority — immediate + repeat every 15s)
        val overSpeed = hud.speedLimit > 0 && hud.speedValue > hud.speedLimit
        if (overSpeed && (!wasOverSpeed || now - lastOverspeedSpeakMs >= 15_000L)) {
          lastOverspeedSpeakMs = now
          voiceSpeaker.speak(VoiceAlertSpeaker.buildOverspeedPhrase(hud.speedLimit), interrupt = true)
        }
        wasOverSpeed = overSpeed

        // 2) Speed limit change
        if (hud.speedLimit != lastSpokenLimit) {
          val newLim = hud.speedLimit
          lastSpokenLimit = newLim
          if (newLim > 0) {
            voiceSpeaker.speak(VoiceAlertSpeaker.buildSpeedLimitPhrase(newLim, hud.speedUnit))
          }
        }

        // 3) Camera / traffic-light alert
        if (hud.cameraAlert != lastSpokenCam) {
          lastSpokenCam = hud.cameraAlert
          if (hud.cameraAlert.isCameraAlert() && now - lastCamSpeakMs >= 4_000L) {
            lastCamSpeakMs = now
            VoiceAlertSpeaker.buildCameraPhrase(hud.cameraAlert, hud.cameraDistanceMeters)?.let {
              voiceSpeaker.speak(it)
            }
          }
        }

        // 4) Non-camera road sign alert
        if (hud.roadSign != lastSpokenSign) {
          lastSpokenSign = hud.roadSign
          if (hud.roadSign != RoadSignType.NONE && !hud.roadSign.isCameraAlert() && now - lastSignSpeakMs >= 4_000L) {
            lastSignSpeakMs = now
            VoiceAlertSpeaker.buildRoadSignPhrase(hud.roadSign, hud.signDistanceMeters)?.let {
              voiceSpeaker.speak(it)
            }
          }
        }

        // 5) Turn-by-turn maneuver change when actively navigating
        if (hud.distanceValue > 0 && hud.maneuver != lastSpokenManeuver) {
          lastSpokenManeuver = hud.maneuver
          if (now - lastTurnSpeakMs >= 6_000L) {
            lastTurnSpeakMs = now
            voiceSpeaker.speak(VoiceAlertSpeaker.buildTurnPhrase(hud.maneuver, hud.distanceValue, hud.distanceUnit))
          }
        } else if (hud.distanceValue <= 0) {
          lastSpokenManeuver = hud.maneuver
        }
      }
    }

    // Tốc độ GPS thực + sai số theo dải do người dùng nhập
    scope.launch {
      gpsEngine.telemetry.collect { gps ->
        val stored = _settings.value
        val calibratedKmh = calibrateKmh(gps.speedKmh, stored)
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

        val effectiveSpeed = if (_overspeedSimActive.value || _hudState.value.gofaSimActive) {
          _hudState.value.speedValue
        } else {
          displaySpeed.roundToInt()
        }
        _hudState.update {
          it.copy(
            speedValue = effectiveSpeed,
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

        applyCustomAlerts(gps, stored)
      }
    }

    // Receive touch-screen setting changes & OTA events from ESP32 via BLE Notify
    scope.launch {
      bleClient.incomingAck.collect { ackJson ->
        logPacket("BLE", "RX", ackJson, true)
        runCatching {
          val obj = JSONObject(ackJson)
          if (obj.optString("t") == "ota") {
            val st = obj.optString("st")
            val pct = obj.optInt("p", 0)
            val msg = obj.optString("m").takeIf { it.isNotBlank() }
            when (st) {
              "ready" -> otaReadySignal?.complete(true to null)
              "prog" -> {
                val cur = _otaState.value
                if (cur is OtaState.Sending) {
                  _otaState.value = cur.copy(
                    progressPct = pct.coerceIn(0, 100),
                    statusText = "Đang ghi flash trên ESP32 ($pct%)...",
                  )
                }
              }
              "ok" -> otaDoneSignal?.complete(true to null)
              "err" -> {
                val errText = msg ?: "Lỗi OTA trên ESP32"
                otaReadySignal?.complete(false to errText)
                otaDoneSignal?.complete(false to errText)
                if (otaBusy) {
                  _otaState.value = OtaState.Error(errText)
                }
              }
            }
            return@collect
          }
          if (obj.optString("t") == "ap") {
            val ssid = obj.optString("ssid", Esp32Protocol.AP_OTA_SSID)
            val pw = obj.optString("pw", Esp32Protocol.AP_OTA_PASS)
            val ip = obj.optString("ip", "192.168.4.1")
            _apOtaInfo.value = ApOtaInfo(
              active = true,
              ssid = ssid,
              password = pw,
              url = "http://$ip",
              statusText = "ESP32 đang khởi động lại sang Wi-Fi AP ($ssid)...",
            )
            _toastMessage.value = "ESP32 đang chuyển sang Wi-Fi AP: $ssid"
            return@collect
          }
          if (obj.optString("t") == "wmap") {
            val st = obj.optInt("st", 0).coerceIn(0, 2)
            val ip = obj.optString("ip", "").trim()
            val rssi = obj.optInt("rssi", 0)
            val heap = obj.optInt("heap", 0)
            val err = obj.optString("err", "").trim()
            _wifiMapFwAckReceived.value = true
            _wifiMapConnState.value = st
            _wifiMapRssiDbm.value = rssi
            if (heap > 0) _wifiMapHeapKb.value = heap / 1024
            if (err.isNotBlank() && err != "connecting") {
              _wifiMapLastError.value = formatWifiErrVn(err)
            } else if (st == 2 && err.isBlank()) {
              _wifiMapLastError.value = null
            }
            if (ip.isNotBlank()) {
              _wifiMapEspIp.value = ip
              prefsRepo.updateWifiMapEspIp(ip)
              if (_settings.value.wifiMapEnabled) {
                startWifiMapStreamLoop()
              }
            }
            return@collect
          }
          val th = obj.optInt("th", _hudState.value.themePreset.code)
          val br = obj.optInt("br", _hudState.value.brightness)
          val rt = obj.optInt("rt", _hudState.value.rotation)
          val ad = obj.optInt("ad", if (_hudState.value.autoDimLdr) 1 else 0) == 1
          val ui = obj.optInt("ui", _hudState.value.layoutMode.code)
          val vm = obj.optInt("vm", if (_hudState.value.voiceMuted) 1 else 0) == 1
          val tc = obj.optInt("tc", if (_hudState.value.touchEnabled) 1 else 0) == 1
          val rb = obj.optInt("rb", _hudState.value.repinavBg.code)
          val vh = obj.optInt("vh", _hudState.value.vehicleMode.code).coerceIn(0, 1)
          val vehMode = VehicleMode.fromCode(vh)
          _hudState.update { cur ->
            cur.copy(
              themePreset = HudThemePreset.fromCode(th),
              brightness = br,
              rotation = rt,
              autoDimLdr = ad,
              layoutMode = HudLayoutMode.fromCode(ui),
              voiceMuted = vm,
              touchEnabled = tc,
              repinavBg = RepinavBgMode.fromCode(rb),
              vehicleMode = vehMode,
              speedLimit = vehMode.applySpeedLimit(cur.rawSpeedLimit),
            )
          }
          voiceSpeaker.setMuted(vm)
          prefsRepo.updateHudConfig(th, br, rt, ad)
          prefsRepo.updateHudLayout(ui, vm)
          prefsRepo.updateHudTouchEnabled(tc)
          prefsRepo.updateRepinavBg(rb)
          prefsRepo.updateVehicleMode(vh)
        }
      }
    }

    // Auto-read Google Maps turn-by-turn navigation only (GOFA connects directly to ESP32 via BLE).
    scope.launch {
      NavigationNotificationHub.latestEvent.collect { update ->
        if (update == null || update.source != "MAPS" || !_settings.value.autoReadNotifications) return@collect
        lastMapsNotifMs = System.currentTimeMillis()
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
    }

    // Release ESP32 nav slot immediately when Google Maps navigation ends so GOFA 0x3038 takes over with zero lag.
    scope.launch {
      NavigationNotificationHub.mapsActive.collect { active ->
        if (!active) {
          lastMapsNotifMs = 0L
          if (lastSentNavActive && System.currentTimeMillis() >= manualNavOverrideUntilMs) {
            sendNavReleasedCommand()
          }
        }
      }
    }

    startPeriodicSync()
  }

  private fun startPeriodicSync() {
    syncLoopJob?.cancel()
    syncLoopJob = scope.launch {
      while (true) {
        val interval = _settings.value.refreshIntervalMs.coerceIn(250, 2000).toLong()
        _hudState.update { it.copy(clockText = timeFmt.format(Date())) }
        val nowMs = System.currentTimeMillis()
        if (_settings.value.autoReadNotifications && nowMs - lastMapsPollMs >= 5_000L) {
          lastMapsPollMs = nowMs
          val needReemit = lastMapsNotifMs == 0L || !NavigationNotificationHub.mapsActive.value
          com.example.service.NavNotificationListener.refreshActiveMapsNow(reemit = needReemit)
        }
        ensureEspConnected()
        if (!otaBusy && _settings.value.autoSync && isConnected()) {
          if (isMapsNavActiveNow(nowMs)) {
            pushHudNow(silent = true)
          } else if (lastSentNavActive) {
            sendNavReleasedCommand()
          }
        }
        delay(interval)
      }
    }
  }

  private var lastAutoConnectMs = 0L

  /** Tự nối ESP32 hub đã lưu (hoặc quét tìm) trừ khi người dùng đã chủ động ngắt. */
  fun ensureEspConnected() {
    if (!initialized || otaBusy) return
    val now = System.currentTimeMillis()
    if (now - lastAutoConnectMs < 15_000L) return
    lastAutoConnectMs = now
    bleClient.autoConnect()
  }

  private fun calibrateKmh(rawKmh: Float, s: StoredSettings): Float {
    if (rawKmh < 1.0f) return 0f
    val offset = when {
      rawKmh >= 50f -> s.offset50
      rawKmh >= 40f -> s.offset40
      rawKmh >= 30f -> s.offset30
      else -> 3
    }
    return (rawKmh + offset).coerceAtLeast(0f)
  }

  fun updateSpeedOffset(band: Int, value: Int) {
    scope.launch { prefsRepo.updateSpeedOffset(band, value) }
  }

  fun setVehicleMode(mode: VehicleMode) {
    _hudState.update { cur ->
      cur.copy(
        vehicleMode = mode,
        speedLimit = mode.applySpeedLimit(cur.rawSpeedLimit),
      )
    }
    scope.launch { prefsRepo.updateVehicleMode(mode.code) }
    sendConfigCommand()
    if (_hudState.value.gofaSimActive) {
      sendGofaSimCommand()
    }
    _toastMessage.value = if (mode == VehicleMode.MOTORCYCLE) {
      "Chế độ Xe máy: giới hạn tốc độ theo TT 38/2024 (80→60, ≥90→70)"
    } else {
      "Chế độ Ô tô: lấy nguyên tốc độ tối đa từ GOFA"
    }
  }

  /** Gọi khi Gofa được mở lại: chạy lại dịch vụ nền + bong bóng sau khi đã bấm Dừng. */
  fun resumeForGofa(context: Context) {
    init(context)
    if (_bgServiceRunning.value) return
    bleClient.allowAutoConnect()
    lastAutoConnectMs = 0L
    runCatching { startBackgroundService(context) }.onFailure {
      // Máy chặn khởi động dịch vụ từ nền: vẫn bật GPS và bong bóng
      _bgServiceRunning.value = true
      runCatching { gpsEngine.start() }
    }
    RepinavBubble.refresh(context)
    ensureEspConnected()
  }

  fun setBgServiceRunning(running: Boolean) {
    _bgServiceRunning.value = running
  }

  fun startBackgroundService(context: Context) {
    init(context)
    val intent = Intent(context, HudSyncService::class.java).apply {
      action = HudSyncService.ACTION_START
    }
    ContextCompat.startForegroundService(context, intent)
    // Start GPS if permission is already granted
    val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (hasLoc) gpsEngine.start()
  }

  fun stopBackgroundService(context: Context, disconnectBle: Boolean = false) {
    val intent = Intent(context, HudSyncService::class.java).apply {
      action = HudSyncService.ACTION_STOP
    }
    runCatching { context.stopService(intent) }
    _bgServiceRunning.value = false
    if (disconnectBle) {
      stopFromNotification()
    }
  }

  fun stopFromNotification() {
    _bgServiceRunning.value = false
    if (initialized) {
      voiceSpeaker.stop()
      gpsEngine.stop()
      bleClient.disconnect()
      _toastMessage.value = "Đã dừng chạy nền & ngắt Bluetooth"
    }
  }

  fun isConnected(): Boolean =
    initialized && bleClient.connectionState.value is EspConnectionState.Connected

  fun handleIncomingIntent(intent: Intent?) {
    val parsed = GoogleMapsShareParser.parseIntent(intent) ?: return
    setDestination(parsed, saveRecent = true)
    _toastMessage.value = "Đã nhận điểm đến: ${parsed.label}"
  }

  fun setDestination(target: DestinationTarget, saveRecent: Boolean = true) {
    _activeDestination.value = target
    manualNavOverrideUntilMs = System.currentTimeMillis() + 20_000L
    _hudState.update {
      it.copy(
        streetLabel = target.label,
        maneuver = ManeuverType.STRAIGHT,
      )
    }
    if (saveRecent) {
      scope.launch { prefsRepo.addRecentDestination(target) }
    }
    pushHudNow(silent = true)
  }

  fun removeRecentDestination(target: DestinationTarget) {
    scope.launch { prefsRepo.removeRecentDestination(target) }
  }

  fun setManualManeuver(maneuver: ManeuverType) {
    manualNavOverrideUntilMs = System.currentTimeMillis() + 15_000L
    _hudState.update { it.copy(maneuver = maneuver) }
    pushHudNow(silent = true)
  }

  fun setSpeedLimit(limit: Int) {
    val raw = limit.coerceIn(0, 200)
    _hudState.update { cur ->
      cur.copy(
        rawSpeedLimit = raw,
        speedLimit = cur.vehicleMode.applySpeedLimit(raw),
      )
    }
    pushHudNow(silent = true)
  }

  fun setRoadSign(sign: RoadSignType, distanceMeters: Int = _hudState.value.signDistanceMeters) {
    _hudState.update {
      when {
        sign == RoadSignType.NONE -> it.copy(
          roadSign = RoadSignType.NONE,
          signDistanceMeters = 0,
        )
        sign.isCameraAlert() -> it.copy(
          cameraAlert = sign,
          cameraDistanceMeters = distanceMeters.coerceAtLeast(0),
        )
        else -> it.copy(
          roadSign = sign,
          signDistanceMeters = distanceMeters.coerceAtLeast(0),
        )
      }
    }
    pushHudNow(silent = true)
  }

  fun setCameraAlert(alert: RoadSignType, distanceMeters: Int = _hudState.value.cameraDistanceMeters) {
    _hudState.update {
      if (alert.isCameraAlert()) {
        it.copy(
          cameraAlert = alert,
          cameraDistanceMeters = distanceMeters.coerceAtLeast(0),
        )
      } else {
        it.copy(
          cameraAlert = RoadSignType.NONE,
          cameraDistanceMeters = 0,
        )
      }
    }
    pushHudNow(silent = true)
  }

  fun clearAlerts() {
    customCamActive = false
    customSignActive = false
    _hudState.update {
      it.copy(
        roadSign = RoadSignType.NONE,
        signDistanceMeters = 0,
        cameraAlert = RoadSignType.NONE,
        cameraDistanceMeters = 0,
      )
    }
    pushHudNow(silent = true)
  }

  fun simulateSpeedLimitPopup() {
    val limits = listOf(30, 40, 50, 60, 70, 80, 90, 100, 120)
    var nextLimit = limits[simLimitIdx % limits.size]
    simLimitIdx++
    if (nextLimit == _hudState.value.rawSpeedLimit) {
      nextLimit = limits[simLimitIdx % limits.size]
      simLimitIdx++
    }
    val mode = _hudState.value.vehicleMode
    val effectiveLimit = mode.applySpeedLimit(nextLimit)
    val iconId = GofaIcons.speedIcon(effectiveLimit)
    customSpeedActive = false
    lastExternalAlertMs = System.currentTimeMillis()
    _hudState.update { it.copy(rawSpeedLimit = nextLimit, speedLimit = effectiveLimit, gofaSimActive = true) }
    if (iconId >= 0) {
      _simulatedPopup.value = GofaPopupEvent(iconId = iconId, distanceMeters = 0)
    }
    sendGofaSimCommand()
    _toastMessage.value = if (effectiveLimit != nextLimit) {
      "Mô phỏng GOFA $nextLimit → Xe máy giới hạn $effectiveLimit ${_hudState.value.speedUnit}"
    } else {
      "Mô phỏng biển tốc độ $effectiveLimit ${_hudState.value.speedUnit}"
    }
  }

  fun simulateCameraPopup() {
    val cams = listOf(
      Triple("cam_speed", 200, "Camera tốc độ"),
      Triple("cam_redlight", 300, "Camera đèn đỏ"),
      Triple("cam_ai", 250, "Camera AI"),
      Triple("cam", 150, "Camera phạt nguội"),
    )
    val (name, dist, label) = cams[simCamIdx % cams.size]
    simCamIdx++
    val iconId = GofaIcons.NAMES.indexOf(name)
    if (iconId < 0) return
    customCamActive = false
    lastExternalAlertMs = System.currentTimeMillis()
    _hudState.update {
      it.copy(
        camIcon = iconId,
        cameraAlert = GofaIcons.signType(iconId),
        cameraDistanceMeters = dist,
        leftCameras = listOf(GofaSimBadge(iconId, dist)),
        gofaSimActive = true,
      )
    }
    _simulatedPopup.value = GofaPopupEvent(iconId = iconId, distanceMeters = dist)
    sendGofaSimCommand()
    _toastMessage.value = "Mô phỏng $label ($dist m)"
  }

  fun setSimSpeed(speedKmh: Int) {
    val s = speedKmh.coerceIn(0, 180)
    _hudState.update { it.copy(speedValue = s, gofaSimActive = true) }
    sendGofaSimCommand()
  }

  fun setSimSpeedLimit(limit: Int) {
    val raw = limit.coerceIn(0, 120)
    customSpeedActive = false
    _hudState.update { cur ->
      cur.copy(
        rawSpeedLimit = raw,
        speedLimit = cur.vehicleMode.applySpeedLimit(raw),
        gofaSimActive = true,
      )
    }
    sendGofaSimCommand()
  }

  fun toggleSimRightSign(iconId: Int, defaultDist: Int = 250) {
    if (iconId !in GofaIcons.NAMES.indices || GofaIcons.isCamera(iconId)) return
    _hudState.update { cur ->
      val existing = cur.rightSigns.toMutableList()
      val idx = existing.indexOfFirst { it.iconId == iconId }
      if (idx >= 0) {
        existing.removeAt(idx)
      } else {
        if (existing.size >= 3) existing.removeAt(0)
        val dist = when (existing.size) {
          0 -> defaultDist
          1 -> defaultDist + 150
          else -> defaultDist + 300
        }
        existing.add(GofaSimBadge(iconId, dist))
      }
      val first = existing.firstOrNull()
      cur.copy(
        rightSigns = existing,
        signIcon = first?.iconId ?: -1,
        roadSign = first?.let { GofaIcons.signType(it.iconId) } ?: RoadSignType.NONE,
        signDistanceMeters = first?.distanceMeters ?: 0,
        gofaSimActive = true,
      )
    }
    sendGofaSimCommand()
  }

  fun toggleSimLeftCamera(iconId: Int, defaultDist: Int = 250) {
    if (iconId !in GofaIcons.NAMES.indices || !GofaIcons.isCamera(iconId)) return
    _hudState.update { cur ->
      val existing = cur.leftCameras.toMutableList()
      val idx = existing.indexOfFirst { it.iconId == iconId }
      if (idx >= 0) {
        existing.removeAt(idx)
      } else {
        if (existing.size >= 2) existing.removeAt(0)
        val dist = if (existing.isEmpty()) defaultDist else defaultDist + 150
        existing.add(GofaSimBadge(iconId, dist))
      }
      val first = existing.firstOrNull()
      cur.copy(
        leftCameras = existing,
        camIcon = first?.iconId ?: -1,
        cameraAlert = first?.let { GofaIcons.signType(it.iconId) } ?: RoadSignType.NONE,
        cameraDistanceMeters = first?.distanceMeters ?: 0,
        gofaSimActive = true,
      )
    }
    sendGofaSimCommand()
  }

  fun applySimPreset(preset: Int) {
    gofaAutoCycleJob?.cancel()
    _gofaAutoCycleActive.value = false
    when (preset) {
      1 -> {
        val rs = listOf(GofaSimBadge(3, 300)) // speed_60 BIG on right
        val lc = listOf(GofaSimBadge(24, 250)) // cam_speed BIG on left
        _hudState.update {
          it.copy(
            speedValue = 54,
            rawSpeedLimit = 60,
            speedLimit = it.vehicleMode.applySpeedLimit(60),
            rightSigns = rs, leftCameras = lc,
            signIcon = 3, roadSign = GofaIcons.signType(3), signDistanceMeters = 300,
            camIcon = 24, cameraAlert = RoadSignType.SPEED_CAM, cameraDistanceMeters = 250,
            gofaSimActive = true,
          )
        }
        _toastMessage.value = "Mô phỏng: 1 biển to + 1 Camera tốc độ"
      }
      2 -> {
        val rs = listOf(GofaSimBadge(9, 200), GofaSimBadge(11, 450)) // no_overtaking + urban_start
        val lc = listOf(GofaSimBadge(25, 180)) // cam_redlight
        _hudState.update {
          it.copy(
            speedValue = 48,
            rawSpeedLimit = 50,
            speedLimit = it.vehicleMode.applySpeedLimit(50),
            rightSigns = rs, leftCameras = lc,
            signIcon = 9, roadSign = GofaIcons.signType(9), signDistanceMeters = 200,
            camIcon = 25, cameraAlert = RoadSignType.RED_LIGHT_CAM, cameraDistanceMeters = 180,
            gofaSimActive = true,
          )
        }
        _toastMessage.value = "Mô phỏng: 2 biển + Camera đèn đỏ"
      }
      else -> {
        val rs = listOf(GofaSimBadge(2, 150), GofaSimBadge(9, 300), GofaSimBadge(17, 450)) // speed_50 + no_overtaking + no_left
        val lc = listOf(GofaSimBadge(24, 200), GofaSimBadge(25, 350)) // cam_speed + cam_redlight
        _hudState.update {
          it.copy(
            speedValue = 62,
            rawSpeedLimit = 50,
            speedLimit = it.vehicleMode.applySpeedLimit(50),
            rightSigns = rs, leftCameras = lc,
            signIcon = 2, roadSign = GofaIcons.signType(2), signDistanceMeters = 150,
            camIcon = 24, cameraAlert = RoadSignType.SPEED_CAM, cameraDistanceMeters = 200,
            gofaSimActive = true,
          )
        }
        _toastMessage.value = "Mô phỏng: 3 biển + 2 Camera (vượt tốc độ)"
      }
    }
    sendGofaSimCommand()
  }

  fun toggleGofaAutoCycle() {
    if (_gofaAutoCycleActive.value) {
      gofaAutoCycleJob?.cancel()
      gofaAutoCycleJob = null
      _gofaAutoCycleActive.value = false
      _toastMessage.value = "Đã dừng chạy vòng 27 biển GOFA"
      return
    }
    _gofaAutoCycleActive.value = true
    _toastMessage.value = "Đang chạy lần lượt toàn bộ 27 biển GOFA..."
    gofaAutoCycleJob?.cancel()
    gofaAutoCycleJob = scope.launch {
      // Every single GOFA sign (0..26), speed limit (30..120), camera (23..26), and speed alert level
      data class Step(val spd: Int, val lim: Int, val rs: List<GofaSimBadge>, val lc: List<GofaSimBadge>)
      val steps = listOf(
        Step(28, 30, listOf(GofaSimBadge(0, 200)), listOf(GofaSimBadge(23, 300))),
        Step(38, 40, listOf(GofaSimBadge(1, 250), GofaSimBadge(9, 400)), listOf(GofaSimBadge(24, 200))),
        Step(48, 50, listOf(GofaSimBadge(2, 150), GofaSimBadge(10, 300), GofaSimBadge(11, 450)), listOf(GofaSimBadge(25, 180))),
        Step(64, 60, listOf(GofaSimBadge(3, 180), GofaSimBadge(12, 320), GofaSimBadge(13, 480)), listOf(GofaSimBadge(24, 150), GofaSimBadge(25, 300))),
        Step(68, 70, listOf(GofaSimBadge(4, 220), GofaSimBadge(14, 350), GofaSimBadge(15, 500)), listOf(GofaSimBadge(26, 250))),
        Step(79, 80, listOf(GofaSimBadge(5, 200), GofaSimBadge(16, 350), GofaSimBadge(17, 500)), listOf(GofaSimBadge(23, 200), GofaSimBadge(26, 350))),
        Step(88, 90, listOf(GofaSimBadge(6, 200), GofaSimBadge(18, 360), GofaSimBadge(19, 520)), listOf(GofaSimBadge(24, 300))),
        Step(95, 100, listOf(GofaSimBadge(7, 250), GofaSimBadge(20, 400), GofaSimBadge(21, 550)), listOf(GofaSimBadge(25, 250))),
        Step(124, 120, listOf(GofaSimBadge(8, 300), GofaSimBadge(22, 480)), listOf(GofaSimBadge(24, 180), GofaSimBadge(26, 320))),
      )
      var idx = 0
      while (_gofaAutoCycleActive.value) {
        val st = steps[idx % steps.size]
        idx++
        val r0 = st.rs.firstOrNull()
        val c0 = st.lc.firstOrNull()
        _hudState.update {
          it.copy(
            speedValue = st.spd,
            rawSpeedLimit = st.lim,
            speedLimit = it.vehicleMode.applySpeedLimit(st.lim),
            rightSigns = st.rs,
            leftCameras = st.lc,
            signIcon = r0?.iconId ?: -1,
            roadSign = r0?.let { b -> GofaIcons.signType(b.iconId) } ?: RoadSignType.NONE,
            signDistanceMeters = r0?.distanceMeters ?: 0,
            camIcon = c0?.iconId ?: -1,
            cameraAlert = c0?.let { b -> GofaIcons.signType(b.iconId) } ?: RoadSignType.NONE,
            cameraDistanceMeters = c0?.distanceMeters ?: 0,
            gofaSimActive = true,
          )
        }
        sendGofaSimCommand()
        delay(2_800L)
      }
    }
  }

  fun stopGofaSimulation() {
    gofaAutoCycleJob?.cancel()
    gofaAutoCycleJob = null
    _gofaAutoCycleActive.value = false
    overspeedSimJob?.cancel()
    overspeedSimJob = null
    _overspeedSimActive.value = false
    val gps = gpsEngine.telemetry.value
    val stored = _settings.value
    val calibratedKmh = calibrateKmh(gps.speedKmh, stored)
    val restoreSpeed = if (stored.useMph) (calibratedKmh * 0.621371f).roundToInt() else calibratedKmh.roundToInt()
    _hudState.update {
      it.copy(
        speedValue = restoreSpeed,
        rightSigns = emptyList(),
        leftCameras = emptyList(),
        camIcon = -1,
        cameraAlert = RoadSignType.NONE,
        cameraDistanceMeters = 0,
        signIcon = -1,
        roadSign = RoadSignType.NONE,
        signDistanceMeters = 0,
        gofaSimActive = false,
      )
    }
    sendGofaSimOffCommand()
    _toastMessage.value = "Đã tắt mô phỏng — quay lại dữ liệu GOFA thực"
  }

  private fun sendGofaSimCommand() {
    val h = _hudState.value
    val rsArr = org.json.JSONArray()
    val rdArr = org.json.JSONArray()
    h.rightSigns.take(3).forEach {
      rsArr.put(it.iconId)
      rdArr.put(it.distanceMeters)
    }
    val lcArr = org.json.JSONArray()
    val ldArr = org.json.JSONArray()
    h.leftCameras.take(2).forEach {
      lcArr.put(it.iconId)
      ldArr.put(it.distanceMeters)
    }
    val json = JSONObject().apply {
      put("t", "sim")
      put("on", 1)
      put("s", h.speedValue)
      put("sl", h.speedLimit)
      put("rs", rsArr)
      put("rd", rdArr)
      put("lc", lcArr)
      put("ld", ldArr)
    }.toString()
    sendRawPayload(json, silent = true)
  }

  private fun sendGofaSimOffCommand() {
    val json = JSONObject().apply {
      put("t", "sim")
      put("on", 0)
    }.toString()
    sendRawPayload(json, silent = true)
  }

  fun dismissSimulatedPopup() {
    _simulatedPopup.value = null
  }

  fun toggleOverspeedSimulation() {
    if (_overspeedSimActive.value) {
      stopOverspeedSimulation()
      return
    }
    val curLimit = _hudState.value.speedLimit.let { if (it > 0) it else 50 }
    val yellowSpeed = (curLimit - 4).coerceAtLeast(1)
    val orangeSpeed = (curLimit - 1).coerceAtLeast(1)
    val redSpeed = curLimit + 12
    _overspeedSimActive.value = true
    _hudState.update { it.copy(speedLimit = curLimit, speedValue = yellowSpeed, gofaSimActive = true) }
    sendGofaSimCommand()
    _toastMessage.value = "Mô phỏng: Vàng $yellowSpeed → Cam $orangeSpeed → Đỏ $redSpeed / $curLimit km/h"
    overspeedSimJob?.cancel()
    overspeedSimJob = scope.launch {
      delay(3_500L)
      if (!_overspeedSimActive.value) return@launch
      _hudState.update { it.copy(speedValue = orangeSpeed, gofaSimActive = true) }
      sendGofaSimCommand()
      delay(3_500L)
      if (!_overspeedSimActive.value) return@launch
      _hudState.update { it.copy(speedValue = redSpeed, gofaSimActive = true) }
      sendGofaSimCommand()
      delay(5_000L)
      stopOverspeedSimulation()
    }
  }

  private fun stopOverspeedSimulation() {
    overspeedSimJob?.cancel()
    overspeedSimJob = null
    if (!_overspeedSimActive.value) return
    _overspeedSimActive.value = false
    val gps = gpsEngine.telemetry.value
    val stored = _settings.value
    val calibratedKmh = calibrateKmh(gps.speedKmh, stored)
    val restoreSpeed = if (stored.useMph) (calibratedKmh * 0.621371f).roundToInt() else calibratedKmh.roundToInt()
    val keepSim = _hudState.value.rightSigns.isNotEmpty() || _hudState.value.leftCameras.isNotEmpty() || _gofaAutoCycleActive.value
    _hudState.update { it.copy(speedValue = restoreSpeed, gofaSimActive = keepSim) }
    if (keepSim) sendGofaSimCommand() else sendGofaSimOffCommand()
    _toastMessage.value = "Đã dừng mô phỏng quá tốc độ"
  }

  fun addCustomAlert(point: CustomAlertPoint) {
    scope.launch {
      prefsRepo.addCustomAlert(point)
    }
    _toastMessage.value = "Đã ghim: ${point.label} (${point.summaryText()})"
  }

  fun removeCustomAlert(id: String) {
    scope.launch {
      prefsRepo.removeCustomAlert(id)
    }
    _toastMessage.value = "Đã xóa điểm cảnh báo"
  }

  fun updateCustomAlertsEnabled(enabled: Boolean) {
    scope.launch {
      prefsRepo.updateCustomAlertsEnabled(enabled)
    }
    if (!enabled) {
      _hudState.update { current ->
        current.copy(
          cameraAlert = if (customCamActive) RoadSignType.NONE else current.cameraAlert,
          cameraDistanceMeters = if (customCamActive) 0 else current.cameraDistanceMeters,
          roadSign = if (customSignActive) RoadSignType.NONE else current.roadSign,
          signDistanceMeters = if (customSignActive) 0 else current.signDistanceMeters,
        )
      }
      customCamActive = false
      customSignActive = false
      customSpeedActive = false
      pushHudNow(silent = true)
    }
  }

  private fun applyCustomAlerts(gps: GpsTelemetry, stored: StoredSettings) {
    if (!stored.customAlertsEnabled || stored.customAlerts.isEmpty()) return
    if (!gps.hasFix || gps.latitude == null || gps.longitude == null) return

    val now = System.currentTimeMillis()
    val externalFresh = (now - lastExternalAlertMs) < 8_000L

    var bestCam: Pair<CustomAlertPoint, Int>? = null
    var bestSign: Pair<CustomAlertPoint, Int>? = null
    var bestSpeed: Pair<CustomAlertPoint, Int>? = null

    for (pt in stored.customAlerts) {
      val (distF, _) = GpsTelemetryEngine.distanceAndBearing(
        gps.latitude, gps.longitude, pt.latitude, pt.longitude
      )
      val distM = distF.roundToInt()
      if (distM > pt.radiusMeters) continue
      when (pt.category) {
        CustomAlertCategory.CAMERA, CustomAlertCategory.TRAFFIC_LIGHT -> {
          if (bestCam == null || distM < bestCam!!.second) bestCam = pt to distM
        }
        CustomAlertCategory.ROAD_SIGN -> {
          if (bestSign == null || distM < bestSign!!.second) bestSign = pt to distM
        }
        CustomAlertCategory.SPEED_LIMIT -> {
          if (bestSpeed == null || distM < bestSpeed!!.second) bestSpeed = pt to distM
        }
      }
    }

    var changed = false
    var _iconReset = false
    var _signReset = false
    _hudState.update { current ->
      var nextCam = current.cameraAlert
      var nextCamDist = current.cameraDistanceMeters
      var nextSign = current.roadSign
      var nextSignDist = current.signDistanceMeters
      var nextRawLimit = current.rawSpeedLimit
      var nextLimit = current.speedLimit

      if (bestCam != null) {
        val (pt, distM) = bestCam!!
        val type = if (pt.category == CustomAlertCategory.TRAFFIC_LIGHT) RoadSignType.RED_LIGHT_CAM else RoadSignType.SPEED_CAM
        if (nextCam != type || nextCamDist != distM) changed = true
        nextCam = type
        _iconReset = true
        nextCamDist = distM
        customCamActive = true
      } else if (customCamActive && !externalFresh) {
        nextCam = RoadSignType.NONE
        nextCamDist = 0
        customCamActive = false
        changed = true
      }

      if (bestSign != null) {
        val (pt, distM) = bestSign!!
        if (nextSign != pt.roadSign || nextSignDist != distM) changed = true
        nextSign = pt.roadSign
        _signReset = true
        nextSignDist = distM
        customSignActive = true
      } else if (customSignActive && !externalFresh) {
        nextSign = RoadSignType.NONE
        nextSignDist = 0
        customSignActive = false
        changed = true
      }

      if (bestSpeed != null) {
        val (pt, _) = bestSpeed!!
        val eff = current.vehicleMode.applySpeedLimit(pt.speedLimit)
        if (nextLimit != eff) changed = true
        nextRawLimit = pt.speedLimit
        nextLimit = eff
        customSpeedActive = true
      } else if (customSpeedActive && !externalFresh) {
        customSpeedActive = false
      }

      current.copy(
        camIcon = if (_iconReset || nextCam == RoadSignType.NONE) -1 else current.camIcon,
        signIcon = if (_signReset || nextSign == RoadSignType.NONE) -1 else current.signIcon,
        cameraAlert = nextCam,
        cameraDistanceMeters = nextCamDist,
        roadSign = nextSign,
        signDistanceMeters = nextSignDist,
        rawSpeedLimit = nextRawLimit,
        speedLimit = nextLimit,
      )
    }

    if (changed && (now - lastCustomAlertPushMs) >= 400L && isConnected()) {
      lastCustomAlertPushMs = now
      pushHudNow(silent = true)
    }
  }

  fun setManualTurnInfo(label: String, distanceValue: Int, progress: Float = 0.65f) {
    manualNavOverrideUntilMs = System.currentTimeMillis() + 15_000L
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
    scope.launch {
      prefsRepo.updateHudConfig(preset.code, _hudState.value.brightness, _hudState.value.rotation, _hudState.value.autoDimLdr)
    }
    sendConfigCommand()
  }

  fun setHudBrightness(value: Int) {
    val clamped = value.coerceIn(10, 100)
    _hudState.update { it.copy(brightness = clamped, autoDimLdr = false) }
    scope.launch {
      prefsRepo.updateHudConfig(_hudState.value.themePreset.code, clamped, _hudState.value.rotation, false)
    }
    sendConfigCommand()
  }

  fun setAutoDimLdr(enabled: Boolean) {
    _hudState.update { it.copy(autoDimLdr = enabled) }
    scope.launch {
      prefsRepo.updateHudConfig(_hudState.value.themePreset.code, _hudState.value.brightness, _hudState.value.rotation, enabled)
    }
    sendConfigCommand()
  }

  fun setHudTouchEnabled(enabled: Boolean) {
    _hudState.update { it.copy(touchEnabled = enabled) }
    scope.launch {
      prefsRepo.updateHudTouchEnabled(enabled)
    }
    sendConfigCommand()
    _toastMessage.value = if (enabled) {
      "Đã bật cảm ứng màn hình ESP32"
    } else {
      "Đã khóa cảm ứng màn hình ESP32 (chống chạm nhầm)"
    }
  }

  fun setRepinavBg(mode: RepinavBgMode) {
    _hudState.update { it.copy(repinavBg = mode) }
    scope.launch {
      prefsRepo.updateRepinavBg(mode.code)
    }
    sendConfigCommand()
    _toastMessage.value = "Nền REPINAV: ${mode.label}"
  }

  fun setHudRotation(rotation: Int) {
    val rot = rotation and 3
    _hudState.update { it.copy(rotation = rot) }
    scope.launch {
      prefsRepo.updateHudConfig(_hudState.value.themePreset.code, _hudState.value.brightness, rot, _hudState.value.autoDimLdr)
    }
    sendConfigCommand()
  }

  fun rotateHudNext() {
    setHudRotation((_hudState.value.rotation + 1) % 4)
  }

  fun setHudLayoutMode(mode: HudLayoutMode) {
    // Both REPINAV & Classic HUD use 90° (320x240 landscape) by default
    val targetRot = 1
    _hudState.update { it.copy(layoutMode = mode, rotation = targetRot) }
    scope.launch {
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
    _toastMessage.value = if (mode == HudLayoutMode.REPINAV) {
      "Đã chuyển sang giao diện REPINAV (90°)"
    } else {
      "Đã chuyển sang Classic HUD (90°)"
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
    if (initialized) {
      voiceSpeaker.setMuted(next)
    }
    scope.launch {
      prefsRepo.updateHudLayout(_hudState.value.layoutMode.code, next)
    }
    sendConfigCommand()
    _toastMessage.value = if (next) "Đã tắt tiếng cảnh báo" else "Đã bật đọc cảnh báo ra loa"
  }

  fun testVoiceAlert() {
    if (!initialized) return
    voiceSpeaker.testSpeak()
    _toastMessage.value = "Đang đọc thử cảnh báo qua loa"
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

  fun connectBleDevice(device: BleDeviceItem) {
    bleClient.connect(device)
    appContext?.let { ctx ->
      // Keep BLE alive even if user locks screen or switches to Maps
      if (!_bgServiceRunning.value) {
        startBackgroundService(ctx)
      }
    }
  }

  fun disconnectBle() {
    bleClient.disconnect()
  }

  fun setAutoReconnectBle(enabled: Boolean) {
    bleClient.autoReconnectEnabled = enabled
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
      put("tc", if (h.touchEnabled) 1 else 0)
      put("rb", h.repinavBg.code)
      put("vh", h.vehicleMode.code)
    }.toString()
    sendRawPayload(json, silent = true)
  }

  private fun sendNavReleasedCommand() {
    lastSentNavActive = false
    val h = _hudState.value
    val json = JSONObject().apply {
      put("t", "hud")
      put("nav", 0)
      put("th", h.themePreset.code)
      put("br", h.brightness)
      put("rt", h.rotation)
      put("ad", if (h.autoDimLdr) 1 else 0)
      put("ui", h.layoutMode.code)
      put("vm", if (h.voiceMuted) 1 else 0)
      put("tc", if (h.touchEnabled) 1 else 0)
      put("rb", h.repinavBg.code)
      put("vh", h.vehicleMode.code)
    }.toString()
    sendRawPayload(json, silent = true)
  }

  fun pushHudNow(silent: Boolean = false) {
    if (!isMapsNavActiveNow()) {
      if (lastSentNavActive) {
        sendNavReleasedCommand()
      } else if (!silent) {
        sendConfigCommand()
      }
      return
    }
    val h = _hudState.value
    val asciiStreet = GoogleMapsShareParser.toAsciiHud(h.streetLabel)
    val rawStreet = h.streetLabel.trim()
    val vnStreet = if (rawStreet.isBlank() || rawStreet == "Chưa chọn điểm đến") {
      ""
    } else {
      java.text.Normalizer.normalize(rawStreet, java.text.Normalizer.Form.NFC).take(36)
    }
    lastSentNavActive = true
    val json = h.toNavOnlyJson(asciiStreet, vnStreet, navActive = true)
    sendRawPayload(json, silent = silent)
  }

  /**
   * Streams in-app Vietnamese route turn-by-turn navigation + compact mini 2D heading-up path
   * directly to ESP32 over BLE UART while letting GOFA continue owning speed, limits & signs.
   */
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
    zoom: Int = 16,
    sdMapMode: Int = 0, // 0=Off, 1=Sat SD, 2=Street SD, 3=Sim Sat, 4=Sim Street
  ) {
    if (!initialized || otaBusy) return
    val dVal: Int
    val dUnit: String
    if (distMeters >= 1000) {
      dVal = (distMeters / 1000.0).toInt().coerceAtLeast(1)
      dUnit = "km"
    } else {
      dVal = distMeters.coerceAtLeast(0)
      dUnit = "m"
    }
    val cleanVn = java.text.Normalizer.normalize(streetVn.trim(), java.text.Normalizer.Form.NFC).take(36)
    val ascii = GoogleMapsShareParser.toAsciiHud(cleanVn).take(28)
    val h = _hudState.value
    lastSentNavActive = true

    val navJson = JSONObject().apply {
      put("t", "hud")
      put("nav", 1)
      put("m", maneuver.code)
      put("d", dVal)
      put("du", dUnit)
      put("dp", 0.5)
      put("st", ascii)
      put("sv", cleanVn)
      put("eta", etaText)
      put("rm", remainText)
      put("th", h.themePreset.code)
      put("br", h.brightness)
      put("rt", h.rotation)
      put("ad", if (h.autoDimLdr) 1 else 0)
      put("ui", h.layoutMode.code)
      put("vm", if (h.voiceMuted) 1 else 0)
      put("tc", if (h.touchEnabled) 1 else 0)
      put("rb", h.repinavBg.code)
      put("vh", h.vehicleMode.code)
    }.toString()
    sendRawPayload(navJson, silent = true)

    if (miniPathFlatPx.size >= 4) {
      val pathArr = org.json.JSONArray()
      miniPathFlatPx.take(40).forEach { pathArr.put(it.coerceIn(-44, 44)) }
      val pathJson = JSONObject().apply {
        put("t", "mpath")
        put("p", pathArr)
      }.toString()
      sendRawPayload(pathJson, silent = true)
    }

    if (lat != null && lon != null) {
      val mode = sdMapMode.coerceIn(0, 5)
      _espMapMode.value = mode
      if (mode > 0) _lastNonZeroEspMapMode.value = mode
      val posJson = JSONObject().apply {
        put("t", "pos")
        put("lat", String.format(java.util.Locale.US, "%.6f", lat).toDouble())
        put("lon", String.format(java.util.Locale.US, "%.6f", lon).toDouble())
        put("hd", String.format(java.util.Locale.US, "%.1f", headingDeg).toDouble())
        put("z", zoom.coerceIn(5, 18))
        put("mm", mode)
      }.toString()
      sendRawPayload(posJson, silent = true)
    }
  }

  /** Streams a tiny GPS/heading-only packet for silky-smooth ESP32 map panning between route updates. */
  fun sendEspPosOnly(
    lat: Double,
    lon: Double,
    headingDeg: Float,
    zoom: Int,
    sdMapMode: Int,
  ) {
    if (!initialized || otaBusy) return
    val mode = sdMapMode.coerceIn(0, 5)
    _espMapMode.value = mode
    if (mode > 0) _lastNonZeroEspMapMode.value = mode
    val posJson = JSONObject().apply {
      put("t", "pos")
      put("lat", String.format(java.util.Locale.US, "%.6f", lat).toDouble())
      put("lon", String.format(java.util.Locale.US, "%.6f", lon).toDouble())
      put("hd", String.format(java.util.Locale.US, "%.1f", headingDeg).toDouble())
      put("z", zoom.coerceIn(5, 18))
      put("mm", mode)
    }.toString()
    sendRawPayload(posJson, silent = true)
  }

  /** Stops in-app route streaming cleanly and clears mini 2D path (keeps Wi-Fi Live mode if enabled). */
  fun stopInAppRouteToEsp() {
    if (!initialized || otaBusy) return
    sendRawPayload("{\"t\":\"mpath\",\"p\":[]}", silent = true)
    sendNavReleasedCommand()
    if (!_settings.value.wifiMapEnabled) {
      _espMapMode.value = 0
      sendRawPayload("{\"t\":\"pos\",\"mm\":0}", silent = true)
    }
  }

  /** Immediately switches the ESP32 display to REPINAV (keeps any mini path cached). */
  fun switchEspDisplayToRepinav() {
    if (!initialized || otaBusy) return
    _espMapMode.value = 0
    _hudState.update { it.copy(layoutMode = HudLayoutMode.REPINAV) }
    val bleConnected = isConnected()
    sendRawPayload("{\"t\":\"pos\",\"mm\":0}", silent = true)
    sendRawPayload("{\"t\":\"cfg\",\"ui\":1}", silent = true)
    _toastMessage.value = if (bleConnected) {
      "Đã chuyển màn hình ESP32 sang REPINAV"
    } else {
      "Chưa kết nối Bluetooth — đã chọn REPINAV"
    }
  }

  /** Immediately switches the ESP32 display to Map mode (SD, Simulation, or Cardless Wi-Fi Live). */
  fun switchEspDisplayToMap(
    mode: Int = _lastNonZeroEspMapMode.value,
    lat: Double? = null,
    lon: Double? = null,
    headingDeg: Float? = null,
    zoom: Int = 16,
  ) {
    if (!initialized || otaBusy) return
    val targetMode = mode.coerceIn(1, 5)
    _lastNonZeroEspMapMode.value = targetMode
    _espMapMode.value = targetMode
    if (targetMode == 5) {
      scope.launch { prefsRepo.updateWifiMapView(1, zoom) } // Always default Wi-Fi Live to Satellite
      if (_settings.value.wifiMapEnabled) {
        startWifiMapStreamLoop()
      }
    }
    val gps = gpsEngine.telemetry.value
    val useLat = lat ?: gps.latitude ?: 10.7769
    val useLon = lon ?: gps.longitude ?: 106.7009
    val useHeading = headingDeg ?: gps.headingDeg
    val bleConnected = isConnected()
    val posJson = JSONObject().apply {
      put("t", "pos")
      put("lat", String.format(java.util.Locale.US, "%.6f", useLat).toDouble())
      put("lon", String.format(java.util.Locale.US, "%.6f", useLon).toDouble())
      put("hd", String.format(java.util.Locale.US, "%.1f", useHeading).toDouble())
      put("z", zoom.coerceIn(5, 18))
      put("mm", targetMode)
    }.toString()
    sendRawPayload(posJson, silent = true)
    val label = when (targetMode) {
      1 -> "Bản đồ Vệ tinh (SD)"
      2 -> "Bản đồ Đường phố (SD)"
      3 -> "Bản đồ Mô phỏng Vệ tinh"
      4 -> "Bản đồ Mô phỏng Đường phố"
      else -> "Bản đồ Wi-Fi Live (không thẻ nhớ)"
    }
    _toastMessage.value = if (bleConnected) {
      "Đã chuyển màn hình ESP32 sang $label"
    } else {
      "Chưa kết nối Bluetooth — đã chọn $label"
    }
  }

  private fun formatWifiErrVn(code: String): String = when (code) {
    "no_ssid" -> "ESP32 không thấy mạng 2.4 GHz này — kiểm tra Hotspot đang bật & băng tần 2.4 GHz"
    "auth_fail" -> "Sai mật khẩu Wi-Fi Hotspot — hãy kiểm tra lại mật khẩu"
    "conn_lost" -> "Mất sóng Wi-Fi Hotspot — đang tự nối lại..."
    "timeout" -> "Không thấy Hotspot — ESP32 đã tự tắt Wi-Fi & quay về REPINAV để giữ Bluetooth ổn định"
    "low_heap" -> "ESP32 thiếu RAM để chứa ảnh JPEG — hãy tắt/bật nguồn ESP32"
    "too_large" -> "Khung ảnh hơi lớn hơn bộ đệm ESP32 — đang tự giảm chất lượng"
    "decode_err" -> "ESP32 giải mã ảnh bị lỗi — khung tiếp theo sẽ tự cập nhật"
    else -> code
  }

  /** Queries ESP32 Wi-Fi status over BLE and probes /api/map_status if an IP is known. */
  fun refreshWifiMapStatus() {
    if (!initialized) return
    if (isConnected()) {
      bleClient.sendJson("{\"t\":\"wmap_status\"}")
      logPacket("BLE", "TX", "{\"t\":\"wmap_status\"}", true)
    }
    val ip = _wifiMapEspIp.value.trim()
    if (ip.isNotBlank()) {
      scope.launch {
        val status = wifiMapClient.probeStatus(ip)
        if (status != null) {
          _wifiMapFwAckReceived.value = true
          _wifiMapConnState.value = 2
          _wifiMapRssiDbm.value = status.rssiDbm
          if (status.heapBytes > 0) _wifiMapHeapKb.value = status.heapBytes / 1024
          _wifiMapLastError.value = status.err.takeIf { it.isNotBlank() }?.let(::formatWifiErrVn)
          _toastMessage.value = "Kết nối Wi-Fi tới $ip tốt (${status.rssiDbm} dBm)"
        } else {
          _toastMessage.value = "Chưa gọi được http://$ip — kiểm tra ESP32 và Hotspot 2.4 GHz"
        }
      }
    }
  }

  /** Allows manually entering ESP32's IP shown on Xiaomi 15T Hotspot client list if BLE didn't send it. */
  fun setWifiMapManualIp(ip: String) {
    val clean = ip.trim()
    if (clean.isEmpty()) return
    _wifiMapEspIp.value = clean
    scope.launch { prefsRepo.updateWifiMapEspIp(clean) }
    lastWifiFrameSig = ""
    if (_settings.value.wifiMapEnabled) {
      _espMapMode.value = 5
      _lastNonZeroEspMapMode.value = 5
      startWifiMapStreamLoop()
      refreshWifiMapStatus()
    }
  }

  /** Saves Wi-Fi Hotspot credentials (no hardcoded passwords), sends to ESP32 over BLE, and toggles live JPEG streaming. */
  fun configureWifiMap(enabled: Boolean, ssid: String, password: String) {
    if (!initialized) return
    val cleanSsid = ssid.trim()
    scope.launch {
      prefsRepo.updateWifiMapConfig(enabled, cleanSsid, password)
      if (enabled) prefsRepo.updateWifiMapView(1, _settings.value.wifiMapZoom) // Satellite when activating Wi-Fi Live
    }
    val payload = JSONObject().apply {
      put("t", "wmap_cfg")
      put("en", if (enabled) 1 else 0)
      put("ssid", cleanSsid)
      put("pw", password)
    }.toString()
    val sent = if (isConnected()) bleClient.sendJson(payload) else false
    if (sent) logPacket("BLE", "TX", "{\"t\":\"wmap_cfg\",\"en\":${if (enabled) 1 else 0},\"ssid\":\"$cleanSsid\"}", true)

    if (enabled) {
      if (cleanSsid.isBlank()) {
        _toastMessage.value = "Vui lòng nhập tên Wi-Fi phát sóng (SSID)"
        return
      }
      _lastNonZeroEspMapMode.value = 5
      _espMapMode.value = 5
      _wifiMapLastError.value = null
      _wifiMapConnState.value = if (_wifiMapEspIp.value.isNotBlank()) _wifiMapConnState.value.coerceAtLeast(1) else 1
      _wifiMapFwAckReceived.value = false
      lastWmapCfgSentMs = System.currentTimeMillis()
      lastWifiFrameSig = ""
      startWifiMapStreamLoop()
      if (sent) {
        // Ask ESP32 to confirm status after a short beat so old firmware is detected clearly
        scope.launch {
          delay(4500L)
          if (_settings.value.wifiMapEnabled && !_wifiMapFwAckReceived.value && isConnected()) {
            bleClient.sendJson("{\"t\":\"wmap_status\"}")
            delay(2500L)
            if (_settings.value.wifiMapEnabled && !_wifiMapFwAckReceived.value) {
              _wifiMapLastError.value = "ESP32 chưa phản hồi Wi-Fi Live — hãy nạp lại firmware mới nhất (hoặc nhập IP thủ công nếu đã nạp)."
            }
          }
        }
      }
      _toastMessage.value = if (sent) {
        "Đã gửi cấu hình Wi-Fi '$cleanSsid' sang ESP32 — chờ nhận IP..."
      } else {
        "Đã lưu Wi-Fi '$cleanSsid' — hãy kết nối Bluetooth để gửi sang ESP32"
      }
    } else {
      stopWifiMapStreamLoop()
      _wifiMapConnState.value = 0
      _wifiMapLastError.value = null
      if (_espMapMode.value == 5) {
        _espMapMode.value = 0
      }
      sendRawPayload("{\"t\":\"pos\",\"mm\":0}", silent = true)
      _toastMessage.value = "Đã tắt truyền bản đồ Wi-Fi (không thẻ nhớ)"
    }
  }

  fun setWifiMapView(layer: Int, zoom: Int) {
    if (!initialized) return
    scope.launch {
      prefsRepo.updateWifiMapView(layer, zoom)
    }
    lastWifiFrameSig = ""
  }

  fun setSharedWifiMapRoute(
    route: RouteResult?,
    destLabel: String?,
    headingUp: Boolean = sharedWifiHeadingUp,
  ) {
    sharedWifiRoute = route
    sharedWifiDestLabel = destLabel
    sharedWifiHeadingUp = headingUp
    lastWifiFrameSig = ""
  }

  fun setSharedWifiSimState(point: GeoPoint?, headingDeg: Float?, speedKmh: Int?) {
    sharedSimPoint = point
    sharedSimHeading = headingDeg
    sharedSimSpeedKmh = speedKmh
  }

  private fun startWifiMapStreamLoop() {
    if (wifiMapStreamJob?.isActive == true) return
    wifiMapStreamJob = scope.launch {
      val ctx = appContext ?: return@launch
      val renderer = wifiMapRenderer ?: WifiMapFrameRenderer().also { wifiMapRenderer = it }
      var consecutiveFails = 0
      while (_settings.value.wifiMapEnabled) {
        val ip = _wifiMapEspIp.value.trim()
        val mode = _espMapMode.value
        if (ip.isBlank() || mode != 5 || otaBusy) {
          delay(800L)
          continue
        }
        val gps = gpsEngine.telemetry.value
        val curPoint = sharedSimPoint
          ?: if (gps.hasFix && gps.latitude != null && gps.longitude != null) {
            GeoPoint(gps.latitude, gps.longitude)
          } else {
            GeoPoint(10.7769, 106.7009)
          }
        val curHeading = sharedSimHeading ?: gps.headingDeg
        val hud = _hudState.value
        val curSpeed = sharedSimSpeedKmh ?: hud.speedValue
        val layer = if (_settings.value.wifiMapLayer == 1) MapLayerMode.SATELLITE else MapLayerMode.STREET
        val zoom = _settings.value.wifiMapZoom.coerceIn(5, 18)
        val route = sharedWifiRoute

        val tilesDirty = renderer.tilesUpdatedDirty.getAndSet(false)
        val sig = buildString {
          append(layer.ordinal).append('|')
          append(zoom).append('|')
          append((curPoint.lat * 100000).roundToInt()).append('|')
          append((curPoint.lon * 100000).roundToInt()).append('|')
          append((curHeading / 3f).roundToInt()).append('|')
          append(curSpeed).append('|')
          append(hud.speedLimit).append('|')
          append(hud.maneuver.code).append('|')
          append(hud.distanceValue).append(hud.distanceUnit).append('|')
          append(hud.camIcon).append('|')
          append(hud.cameraDistanceMeters).append('|')
          append(hud.streetLabel).append('|')
          append(route?.points?.size ?: 0).append('|')
          append(if (sharedWifiHeadingUp) 1 else 0)
        }
        val nowMs = System.currentTimeMillis()
        val unchanged = !tilesDirty && sig == lastWifiFrameSig
        val heartbeatDue = (nowMs - lastWifiFrameSentMs) >= 4000L
        if (unchanged && !heartbeatDue && consecutiveFails == 0) {
          delay(250L)
          continue
        }

        val jpeg = runCatching {
          renderer.renderJpeg(
            context = ctx,
            layerMode = layer,
            zoom = zoom,
            vehiclePoint = curPoint,
            vehicleHeading = curHeading,
            speedKmh = curSpeed,
            hud = hud,
            activeRoute = route,
            headingUp = sharedWifiHeadingUp,
          )
        }.getOrNull()

        if (jpeg != null && jpeg.size > 200) {
          when (val result = wifiMapClient.postJpegFrame(ip, jpeg)) {
            is EspWifiPostResult.Ok -> {
              consecutiveFails = 0
              lastWifiFrameSig = sig
              lastWifiFrameSentMs = System.currentTimeMillis()
              _wifiMapLastKb.value = jpeg.size / 1024f
              _wifiMapFramesSent.value = _wifiMapFramesSent.value + 1
              _wifiMapLastError.value = null
              _wifiMapFwAckReceived.value = true
              if (_wifiMapConnState.value != 2) _wifiMapConnState.value = 2
            }
            is EspWifiPostResult.HttpError -> {
              consecutiveFails++
              _wifiMapLastKb.value = jpeg.size / 1024f
              _wifiMapLastError.value = if (result.err.isNotBlank()) {
                formatWifiErrVn(result.err)
              } else {
                "ESP32 trả mã HTTP ${result.code}"
              }
            }
            is EspWifiPostResult.NetworkError -> {
              consecutiveFails++
              _wifiMapLastKb.value = jpeg.size / 1024f
              _wifiMapLastError.value = "Chưa gửi được tới $ip (${result.message.take(36)})"
            }
          }
        }
        // Sweet-spot cadence for ESP32 BLE+Wi-Fi coex (~1.8 fps moving, backoff on failures)
        val waitMs = when {
          consecutiveFails >= 3 -> 2400L
          consecutiveFails > 0 -> 1200L
          curSpeed >= 3 -> 550L
          else -> 1200L
        }
        delay(waitMs)
      }
    }
  }

  private fun stopWifiMapStreamLoop() {
    wifiMapStreamJob?.cancel()
    wifiMapStreamJob = null
  }

  /** One-tap toggle between ESP32 Map mode and REPINAV. */
  fun toggleEspMapRepinav() {
    if (_espMapMode.value > 0) {
      switchEspDisplayToRepinav()
    } else {
      switchEspDisplayToMap(_lastNonZeroEspMapMode.value)
    }
  }

  /** Requests a clean deferred ESP.restart() over BLE. */
  fun rebootEsp32() {
    if (!initialized) return
    if (otaBusy) {
      _toastMessage.value = "Đang cập nhật firmware, vui lòng chờ..."
      return
    }
    if (!isConnected()) {
      _toastMessage.value = "Chưa kết nối Bluetooth với ESP32"
      return
    }
    val cmd = "{\"t\":\"reboot\"}"
    val ok = bleClient.sendJson(cmd)
    logPacket("BLE", "TX", cmd, ok)
    _toastMessage.value = if (ok) {
      "Đang gửi lệnh khởi động lại ESP32..."
    } else {
      "Gửi lệnh Reset thất bại — hãy kiểm tra kết nối BLE"
    }
  }

  private fun sendRawPayload(json: String, silent: Boolean) {
    if (!initialized) return
    if (otaBusy) return
    val bleConnected = bleClient.connectionState.value is EspConnectionState.Connected
    if (bleConnected) {
      val ok = bleClient.sendJson(json)
      logPacket("BLE", "TX", json, ok)
      if (!silent) _toastMessage.value = if (ok) "Đã gửi khung HUD qua Bluetooth" else "Gửi BLE thất bại"
    } else if (!silent) {
      logPacket("LOCAL", "TX", json, false)
      _toastMessage.value = "Chưa kết nối Bluetooth — đã cập nhật xem trước"
    }
  }

  fun startBleOta(uri: Uri, context: Context) {
    init(context)
    if (otaBusy) return
    if (!isConnected()) {
      _otaState.value = OtaState.Error("Hãy kết nối Bluetooth với ESP32-CYD-HUD trước.")
      return
    }
    if (!bleClient.hasOtaCharacteristic()) {
      _otaState.value = OtaState.Error(
        "Firmware hiện tại trên ESP32 chưa hỗ trợ OTA. Hãy nạp file *_0x0.bin mới nhất qua esptool-js 1 lần trước!"
      )
      return
    }

    otaJob = scope.launch(Dispatchers.IO) {
      otaBusy = true
      _otaState.value = OtaState.Preparing
      try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
          ?: throw IllegalStateException("Không đọc được file .bin đã chọn.")

        if (bytes.size < Esp32Protocol.MIN_OTA_BYTES) {
          throw IllegalStateException("File quá nhỏ (${bytes.size / 1024} KB). Không đúng firmware ESP32.")
        }
        if (bytes.size > Esp32Protocol.MAX_OTA_BYTES) {
          throw IllegalStateException("File quá lớn (${bytes.size / 1024} KB). Giới hạn OTA là 1875 KB.")
        }
        // ESP32 app-only firmware.bin always begins with magic byte 0xE9
        if ((bytes[0].toInt() and 0xFF) != 0xE9) {
          throw IllegalStateException(
            "Đây không phải file *_ota.bin (có thể bạn chọn nhầm *_0x0.bin). Hãy chọn file CYD_MapMirror_*_ota.bin!"
          )
        }

        bleClient.setHighPriority(true)
        delay(80L)

        val ready = CompletableDeferred<Pair<Boolean, String?>>()
        otaReadySignal = ready
        val beginJson = JSONObject().apply {
          put("t", "ota_begin")
          put("sz", bytes.size)
        }.toString()
        if (!bleClient.sendJson(beginJson)) {
          throw IllegalStateException("Không gửi được lệnh bắt đầu OTA qua Bluetooth.")
        }
        val (okBegin, beginErr) = withTimeoutOrNull(8000L) { ready.await() }
          ?: throw IllegalStateException("ESP32 không phản hồi lệnh OTA (hãy kiểm tra bản *_0x0.bin mới).")
        if (!okBegin) {
          throw IllegalStateException(beginErr ?: "ESP32 từ chối OTA.")
        }

        val chunkSize = bleClient.otaChunkSize()
        val totalKb = (bytes.size + 1023) / 1024
        var offset = 0
        var lastUiPct = -1
        while (offset < bytes.size) {
          val end = (offset + chunkSize).coerceAtMost(bytes.size)
          val chunk = bytes.copyOfRange(offset, end)
          val sentOk = bleClient.writeOtaChunk(chunk)
          if (!sentOk) {
            throw IllegalStateException("Gửi gói dữ liệu OTA thất bại tại ${offset / 1024} KB.")
          }
          offset = end
          val pct = ((offset.toLong() * 100L) / bytes.size.toLong()).toInt().coerceIn(0, 99)
          if (pct != lastUiPct || offset == bytes.size) {
            lastUiPct = pct
            _otaState.value = OtaState.Sending(
              progressPct = pct,
              sentKb = offset / 1024,
              totalKb = totalKb,
              statusText = "Đang nạp qua Bluetooth ($pct%)...",
            )
          }
        }

        _otaState.value = OtaState.Verifying
        val done = CompletableDeferred<Pair<Boolean, String?>>()
        otaDoneSignal = done
        val endJson = JSONObject().apply { put("t", "ota_end") }.toString()
        bleClient.sendJson(endJson)

        val (okEnd, endErr) = withTimeoutOrNull(15_000L) { done.await() }
          ?: throw IllegalStateException("Hết thời gian chờ ESP32 xác minh firmware.")
        if (!okEnd) {
          throw IllegalStateException(endErr ?: "ESP32 xác minh firmware thất bại.")
        }

        _otaState.value = OtaState.Success("Cập nhật thành công! ESP32 đang tự khởi động lại...")
        _toastMessage.value = "OTA hoàn tất! ESP32 đang khởi động lại"
      } catch (e: kotlinx.coroutines.CancellationException) {
        bleClient.sendJson(JSONObject().apply { put("t", "ota_abort") }.toString())
        _otaState.value = OtaState.Error("Đã hủy cập nhật firmware.")
      } catch (e: Exception) {
        bleClient.sendJson(JSONObject().apply { put("t", "ota_abort") }.toString())
        _otaState.value = OtaState.Error(e.message ?: "Lỗi cập nhật OTA không xác định.")
      } finally {
        otaReadySignal = null
        otaDoneSignal = null
        bleClient.setHighPriority(false)
        otaBusy = false
      }
    }
  }

  fun cancelBleOta() {
    otaJob?.cancel()
    otaJob = null
  }

  fun resetOtaState() {
    if (!otaBusy) {
      _otaState.value = OtaState.Idle
    }
  }

  fun switchEspToApOta() {
    if (otaBusy) {
      _toastMessage.value = "Đang cập nhật firmware, vui lòng chờ..."
      return
    }
    scope.launch(Dispatchers.IO) {
      val cmd = JSONObject().apply { put("t", "ap_ota") }.toString()
      val ok = bleClient.sendJson(cmd)
      if (ok) {
        logPacket("BLE", "TX", cmd, true)
        _apOtaInfo.value = ApOtaInfo(
          active = true,
          statusText = "Đã gửi lệnh! ESP32 đang chuyển sang Wi-Fi AP (màn hình tím)...",
        )
        _toastMessage.value = "ESP32 đang chuyển sang AP Mode: ${Esp32Protocol.AP_OTA_SSID}"
      } else {
        logPacket("BLE", "TX", cmd, false)
        _toastMessage.value = "Chưa gửi được lệnh AP Mode — hãy kiểm tra kết nối BLE."
      }
    }
  }

  fun dismissApOtaInfo() {
    _apOtaInfo.value = ApOtaInfo(active = false)
  }

  @Suppress("DEPRECATION")
  private fun findWifiNetwork(context: Context): Network? {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
    return cm.allNetworks.firstOrNull { net ->
      cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }
  }

  private fun buildApHttpClient(context: Context): OkHttpClient {
    val builder = OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .writeTimeout(120, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .retryOnConnectionFailure(false)
    findWifiNetwork(context)?.let { wifiNet ->
      builder.socketFactory(wifiNet.socketFactory)
    }
    return builder.build()
  }

  fun uploadFirmwareViaAp(uri: Uri, context: Context) {
    if (otaBusy) return
    val baseUrl = _apOtaInfo.value.url.ifBlank { Esp32Protocol.AP_OTA_URL }
    otaJob?.cancel()
    otaJob = scope.launch(Dispatchers.IO) {
      otaBusy = true
      _otaState.value = OtaState.Preparing
      try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
          ?: throw IllegalStateException("Không đọc được file .bin đã chọn.")

        if (bytes.size < Esp32Protocol.MIN_OTA_BYTES) {
          throw IllegalStateException("File quá nhỏ (${bytes.size / 1024} KB). Không đúng firmware ESP32.")
        }
        if (bytes.size > Esp32Protocol.MAX_OTA_BYTES) {
          throw IllegalStateException("File quá lớn (${bytes.size / 1024} KB). Giới hạn OTA là 1875 KB.")
        }
        if ((bytes[0].toInt() and 0xFF) != 0xE9) {
          throw IllegalStateException(
            "Đây không phải file *_ota.bin (có thể bạn chọn nhầm *_0x0.bin). Hãy chọn file CYD_MapMirror_*_ota.bin!"
          )
        }

        val totalKb = (bytes.size + 1023) / 1024
        val client = buildApHttpClient(context)
        val fileBody = object : RequestBody() {
          override fun contentType() = "application/octet-stream".toMediaType()
          override fun contentLength() = bytes.size.toLong()
          override fun writeTo(sink: BufferedSink) {
            var offset = 0
            val chunk = 8192
            var lastPct = -1
            while (offset < bytes.size) {
              val len = (bytes.size - offset).coerceAtMost(chunk)
              sink.write(bytes, offset, len)
              sink.flush()
              offset += len
              val pct = ((offset.toLong() * 100L) / bytes.size.toLong()).toInt().coerceIn(0, 99)
              if (pct != lastPct || offset == bytes.size) {
                lastPct = pct
                _otaState.value = OtaState.Sending(
                  progressPct = pct,
                  sentKb = offset / 1024,
                  totalKb = totalKb,
                  statusText = "Đang nạp qua Wi-Fi AP ($pct%)...",
                )
              }
            }
          }
        }

        val multipart = MultipartBody.Builder()
          .setType(MultipartBody.FORM)
          .addFormDataPart("update", "firmware_ota.bin", fileBody)
          .build()

        val req = Request.Builder()
          .url("$baseUrl/update")
          .post(multipart)
          .build()

        _otaState.value = OtaState.Sending(0, 0, totalKb, "Đang kết nối tới $baseUrl...")
        client.newCall(req).execute().use { resp ->
          val respBody = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            val errMsg = runCatching { JSONObject(respBody).optString("error") }.getOrNull()
              ?.takeIf { it.isNotBlank() }
              ?: "ESP32 trả mã lỗi HTTP ${resp.code}"
            throw IllegalStateException(errMsg)
          }
        }

        _otaState.value = OtaState.Success("Nạp qua Wi-Fi AP thành công! ESP32 đang khởi động lại về BLE HUD...")
        _apOtaInfo.value = _apOtaInfo.value.copy(
          active = false,
          statusText = "Đã hoàn tất — ESP32 đang khởi động lại về BLE.",
        )
        _toastMessage.value = "OTA Wi-Fi AP hoàn tất!"
      } catch (e: kotlinx.coroutines.CancellationException) {
        _otaState.value = OtaState.Error("Đã hủy nạp firmware qua Wi-Fi AP.")
      } catch (e: Exception) {
        val msg = e.message ?: "Không kết nối được ${Esp32Protocol.AP_OTA_URL}"
        _otaState.value = OtaState.Error(
          "Lỗi AP OTA: $msg. Hãy kết nối Wi-Fi '${Esp32Protocol.AP_OTA_SSID}' (mật khẩu '${Esp32Protocol.AP_OTA_PASS}') rồi thử lại."
        )
      } finally {
        otaBusy = false
      }
    }
  }

  fun exitEspApMode(context: Context) {
    val baseUrl = _apOtaInfo.value.url.ifBlank { Esp32Protocol.AP_OTA_URL }
    scope.launch(Dispatchers.IO) {
      val ok = runCatching {
        val client = buildApHttpClient(context)
        val req = Request.Builder()
          .url("$baseUrl/exit")
          .post(RequestBody.create(null, ByteArray(0)))
          .build()
        client.newCall(req).execute().use { it.isSuccessful }
      }.getOrDefault(false)
      if (ok) {
        _apOtaInfo.value = ApOtaInfo(active = false)
        _toastMessage.value = "ESP32 đang thoát AP Mode và quay lại BLE HUD!"
      } else {
        _toastMessage.value = "Chưa gọi được $baseUrl/exit — hãy kết nối Wi-Fi ${Esp32Protocol.AP_OTA_SSID} hoặc chạm màn hình ESP32 để thoát."
      }
    }
  }

  fun logPacket(transport: String, direction: String, payload: String, ok: Boolean) {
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

  fun updateAppTheme(mode: AppThemeMode) {
    scope.launch { prefsRepo.updateThemeMode(mode) }
  }

  fun updateUnits(useMph: Boolean, useImperialDist: Boolean) {
    scope.launch { prefsRepo.updateUnits(useMph, useImperialDist) }
  }

  fun updateRefreshInterval(ms: Int) {
    scope.launch { prefsRepo.updateRefreshInterval(ms) }
  }

  fun updateKeepAwake(enabled: Boolean) {
    scope.launch { prefsRepo.updateKeepAwake(enabled) }
  }

  fun updateAutoSync(enabled: Boolean) {
    scope.launch { prefsRepo.updateAutoSync(enabled) }
  }

  fun updateAutoReadNotifications(enabled: Boolean) {
    scope.launch { prefsRepo.updateAutoReadNotifications(enabled) }
  }

  fun clearToast() {
    _toastMessage.value = null
  }
}
