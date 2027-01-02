package com.example.map

import android.content.Context
import android.os.PowerManager
import com.example.model.GpsTelemetry
import com.example.model.ManeuverType
import com.example.model.VehicleMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Default demo landmark (Nhà hát Thành phố / Nguyễn Huệ, TP.HCM) used when phone GPS has no fix yet
val DEFAULT_MAP_CENTER = GeoPoint(lat = 10.7769, lon = 106.7009)
val DEFAULT_MAP_DEST = GeoPoint(lat = 10.7721, lon = 106.6983) // Chợ Bến Thành

/**
 * Shared process-scoped state for in-app 2.5D route navigation & GPS simulation.
 * Hosted inside HudRuntime so live GPS tracking, simulation physics, off-route rerouting,
 * HUD/REPINAV updates, offline alerts, and BLE streaming continue seamlessly even when
 * the phone screen is turned off or the user switches tabs/apps.
 */
data class MapNavState(
  val vehiclePoint: GeoPoint = DEFAULT_MAP_CENTER,
  val vehicleHeading: Float = 20f,
  val destination: GeoPoint? = DEFAULT_MAP_DEST,
  val destinationLabel: String? = "Chợ Bến Thành",
  val userPickedDestination: Boolean = false,
  val gpsBootstrapped: Boolean = false,
  val activeRoute: RouteResult? = null,
  val indexedRoute: IndexedRoute? = null,
  val routeProgress: RouteProgress? = null,
  val routeStatus: String = "Đang tải lộ trình mẫu...",
  val isRouting: Boolean = false,
  val isSimulating: Boolean = false,
  val pendingStartSim: Boolean = false,
  val simSpeedKmh: Int = 0,
  val simArrived: Boolean = false,
  val simOffRouteHold: Boolean = false,
  val rerouteCount: Int = 0,
  val syncRouteToEsp: Boolean = true,
  val recenterToken: Int = 0,
  val focus25dToken: Int = 0,
)

class MapNavController(
  private val scope: CoroutineScope,
  private val getAppContext: () -> Context?,
  private val getRealGps: () -> GpsTelemetry,
  private val getVehicleMode: () -> VehicleMode,
  private val getSpeedLimitKmh: () -> Int,
  private val getEffectiveLiveSpeedKmh: () -> Int,
  private val ensureForegroundService: () -> Unit,
  private val onApplySimFix: (
    lat: Double,
    lon: Double,
    speedKmh: Float,
    headingDeg: Float,
    destLabel: String?,
    maneuver: ManeuverType?,
    distMeters: Int?,
    turnProgress: Float?,
    streetVn: String?,
    etaText: String?,
    remainText: String?,
  ) -> Unit,
  private val onClearSimFix: () -> Unit,
  private val onPushBleRoute: (
    maneuver: ManeuverType,
    distMeters: Int,
    streetVn: String,
    etaText: String,
    remainText: String,
    miniPathFlatPx: List<Int>,
    lat: Double,
    lon: Double,
    headingDeg: Float,
    turnProgress: Float,
  ) -> Unit,
  private val onPushBleRoads: (List<Int>) -> Unit,
  private val onPushBleLabels: (List<EspRoadLabel>) -> Unit = {},
  private val onPushBleWidePath: (List<Int>) -> Unit = {},
  private val onStopBleRoute: () -> Unit,
) {
  private val _state = MutableStateFlow(MapNavState())
  val state: StateFlow<MapNavState> = _state.asStateFlow()

  private var routeJob: Job? = null
  private var simJob: Job? = null
  private var bleStreamJob: Job? = null

  @Volatile
  private var cachedRoads: List<VectorRoad> = emptyList()
  @Volatile
  private var simAlongMeters = 0.0
  @Volatile
  private var simSpeedMps = 0.0
  @Volatile
  private var lastProgSeg = 0
  @Volatile
  private var offRouteCount = 0
  @Volatile
  private var lastAutoRerouteMs = 0L
  @Volatile
  private var bootstrappedOnce = false

  private fun isScreenInteractive(): Boolean {
    val ctx = getAppContext() ?: return true
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return pm.isInteractive
  }

  private fun resolveStartPoint(): GeoPoint {
    val realGps = getRealGps()
    if (realGps.hasFix && realGps.latitude != null && realGps.longitude != null) {
      return GeoPoint(realGps.latitude, realGps.longitude)
    }
    val cur = _state.value
    return if (!cur.isSimulating) cur.vehiclePoint else DEFAULT_MAP_CENTER
  }

  fun updateVectorRoads(roads: List<VectorRoad>) {
    if (roads.isNotEmpty()) {
      cachedRoads = roads
    }
  }

  /** Initializes default route once from real GPS (if locked) or demo landmarks. */
  fun bootstrapIfNeeded() {
    if (bootstrappedOnce) return
    bootstrappedOnce = true
    val realGps = getRealGps()
    val hasRealFix = realGps.hasFix && realGps.latitude != null && realGps.longitude != null
    val start = if (hasRealFix) GeoPoint(realGps.latitude!!, realGps.longitude!!) else DEFAULT_MAP_CENTER
    val dest = if (hasRealFix) {
      WebMercator.offsetMeters(start, northMeters = 650.0, eastMeters = 450.0)
    } else {
      DEFAULT_MAP_DEST
    }
    val destName = if (hasRealFix) "Điểm đến gần bạn" else "Chợ Bến Thành"
    _state.update { cur ->
      if (cur.userPickedDestination) cur
      else cur.copy(
        vehiclePoint = start,
        vehicleHeading = if (hasRealFix) realGps.headingDeg else cur.vehicleHeading,
        destination = dest,
        destinationLabel = destName,
        gpsBootstrapped = hasRealFix,
        recenterToken = cur.recenterToken + 1,
      )
    }
    if (!_state.value.userPickedDestination) {
      requestRoute(
        from = start,
        to = dest,
        reason = if (hasRealFix) "Đang tính lộ trình từ GPS..." else "Đang tải lộ trình mẫu...",
      )
    }
    if (_state.value.syncRouteToEsp) {
      ensureBleStreamRunning()
    }
  }

  /**
   * Selects a destination and ALWAYS anchors the route start at the user's real current
   * coordinates (never warping the vehicle/camera away to the destination).
   */
  fun selectDestination(
    target: GeoPoint,
    label: String,
    anchorToUserGps: Boolean = true,
  ) {
    stopSimulation(restoreGps = true, clearPending = true)
    val startPt = if (anchorToUserGps) resolveStartPoint() else _state.value.vehiclePoint
    val realGps = getRealGps()
    _state.update { cur ->
      cur.copy(
        vehiclePoint = startPt,
        vehicleHeading = if (anchorToUserGps && realGps.hasFix) realGps.headingDeg else cur.vehicleHeading,
        destination = target,
        destinationLabel = label,
        userPickedDestination = true,
        gpsBootstrapped = cur.gpsBootstrapped || realGps.hasFix,
        simArrived = false,
        simOffRouteHold = false,
        recenterToken = cur.recenterToken + 1,
        focus25dToken = cur.focus25dToken + 1,
      )
    }
    requestRoute(startPt, target, "Đang lấy đường đi từ vị trí của bạn đến $label...")
  }

  fun requestRoute(
    from: GeoPoint,
    to: GeoPoint,
    reason: String,
    isReroute: Boolean = false,
  ) {
    routeJob?.cancel()
    if (isReroute) lastAutoRerouteMs = System.currentTimeMillis()
    _state.update { it.copy(isRouting = true, routeStatus = reason) }
    routeJob = scope.launch {
      val result = MapTileRepository.fetchRoute(from, to)
      if (result != null) {
        val indexed = IndexedRoute.from(result)
        simAlongMeters = 0.0
        lastProgSeg = 0
        offRouteCount = 0
        if (!isReroute) {
          simSpeedMps = 0.0
        }
        val distLabel = formatRemainingDistance(result.distanceMeters)
        val min = (result.durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
        val shouldAutoStart = !isReroute && _state.value.pendingStartSim && indexed != null
        val resumeSimAfterReroute = isReroute && _state.value.isSimulating && indexed != null
        val curDestLabel = _state.value.destinationLabel
        val initialProg = indexed?.computeProgress(
          point = from,
          destLabel = curDestLabel,
          currentSpeedMps = if (resumeSimAfterReroute) simSpeedMps.takeIf { it >= 2.0 } else null,
          minStartSeg = 0,
        )
        _state.update { cur ->
          val nextReroute = if (isReroute) cur.rerouteCount + 1 else cur.rerouteCount
          cur.copy(
            activeRoute = result,
            indexedRoute = indexed,
            routeProgress = initialProg,
            isRouting = false,
            simArrived = false,
            simOffRouteHold = false,
            simSpeedKmh = if (isReroute) cur.simSpeedKmh else 0,
            rerouteCount = nextReroute,
            pendingStartSim = false,
            routeStatus = if (isReroute) {
              "Đã tự chỉnh tuyến mới (lần $nextReroute): $distLabel • ~$min phút"
            } else {
              "Lộ trình 2.5D: $distLabel • ~$min phút (chạm bản đồ để đổi điểm đến)"
            },
          )
        }
        if (shouldAutoStart) {
          startSimulation()
        } else if (resumeSimAfterReroute) {
          ensureSimLoopRunning()
        }
      } else {
        _state.update { cur ->
          cur.copy(
            isRouting = false,
            simOffRouteHold = false,
            pendingStartSim = false,
            routeStatus = "Chưa tải được tuyến đường — kiểm tra mạng hoặc mở Google Maps",
          )
        }
      }
    }
  }

  /** Called by HudRuntime whenever real hardware GPS updates while NOT simulating. */
  fun onRealGpsUpdate(gps: GpsTelemetry) {
    if (_state.value.isSimulating || gps.sourceLabel.startsWith("Mô phỏng")) return
    if (!gps.hasFix || gps.latitude == null || gps.longitude == null) return
    val pt = GeoPoint(gps.latitude, gps.longitude)
    val cur = _state.value

    if (!cur.gpsBootstrapped) {
      val autoDest = if (cur.userPickedDestination && cur.destination != null) {
        cur.destination
      } else {
        WebMercator.offsetMeters(pt, northMeters = 650.0, eastMeters = 450.0)
      }
      val autoLabel = if (cur.userPickedDestination) cur.destinationLabel else "Điểm đến gần bạn"
      _state.update {
        it.copy(
          gpsBootstrapped = true,
          vehiclePoint = pt,
          vehicleHeading = gps.headingDeg,
          destination = autoDest,
          destinationLabel = autoLabel,
          recenterToken = it.recenterToken + 1,
        )
      }
      requestRoute(pt, autoDest, "Đang tính lộ trình từ GPS...")
      return
    }

    val liveSpeedKmh = getEffectiveLiveSpeedKmh()
    val movingNow = gps.speedKmh >= 3f || liveSpeedKmh >= 3
    val nextHeading = if (movingNow) lerpAngleDeg(cur.vehicleHeading, gps.headingDeg, 0.35f) else cur.vehicleHeading
    val ir = cur.indexedRoute
    val dest = cur.destination
    val prog = ir?.computeProgress(
      point = pt,
      destLabel = cur.destinationLabel,
      currentSpeedMps = (liveSpeedKmh / 3.6).takeIf { it >= 2.0 },
      minStartSeg = 0,
    )

    _state.update {
      it.copy(
        vehiclePoint = pt,
        vehicleHeading = nextHeading,
        routeProgress = prog ?: it.routeProgress,
        routeStatus = if (prog?.hasArrived == true) {
          "Đã đến ${it.destinationLabel ?: "điểm đến"}!"
        } else {
          it.routeStatus
        },
      )
    }

    if (prog != null && dest != null && !cur.isRouting) {
      if (prog.offRouteMeters > 35.0) {
        offRouteCount++
        val nowMs = System.currentTimeMillis()
        if (offRouteCount >= 2 && nowMs - lastAutoRerouteMs >= 8_000L) {
          requestRoute(
            from = pt,
            to = dest,
            reason = "Lệch tuyến ${prog.offRouteMeters.roundToInt()}m → đang tự chỉnh lại tuyến...",
            isReroute = true,
          )
        }
      } else {
        offRouteCount = 0
      }
    }
  }

  fun toggleSimulation() {
    val cur = _state.value
    if (cur.isSimulating || cur.pendingStartSim) {
      stopSimulation(restoreGps = true, clearPending = true)
    } else {
      startSimulation()
    }
  }

  fun startSimulation() {
    val cur = _state.value
    if (cur.indexedRoute == null) {
      if (cur.destination != null) {
        _state.update {
          it.copy(
            pendingStartSim = true,
            focus25dToken = it.focus25dToken + 1,
            recenterToken = it.recenterToken + 1,
          )
        }
        if (!cur.isRouting) {
          requestRoute(resolveStartPoint(), cur.destination, "Đang tính lộ trình để mô phỏng...")
        }
      }
      return
    }
    // Keep CPU awake so simulation, voice alerts, and BLE streaming keep running with screen OFF!
    ensureForegroundService()
    if (cur.simArrived) {
      simAlongMeters = 0.0
      lastProgSeg = 0
      simSpeedMps = 0.0
    }
    _state.update {
      it.copy(
        isSimulating = true,
        pendingStartSim = false,
        simArrived = false,
        simOffRouteHold = false,
        focus25dToken = it.focus25dToken + 1,
        recenterToken = it.recenterToken + 1,
      )
    }
    ensureSimLoopRunning()
  }

  fun stopSimulation(restoreGps: Boolean = true, clearPending: Boolean = true) {
    simJob?.cancel()
    simJob = null
    simSpeedMps = 0.0
    _state.update { cur ->
      cur.copy(
        isSimulating = false,
        pendingStartSim = if (clearPending) false else cur.pendingStartSim,
        simSpeedKmh = 0,
        simOffRouteHold = false,
      )
    }
    if (restoreGps) {
      onClearSimFix()
    }
  }

  fun simulateOffRoute() {
    val cur = _state.value
    val targetDest = cur.destination ?: return
    val deviated = WebMercator.offsetMeters(cur.vehiclePoint, northMeters = 35.0, eastMeters = 95.0)
    if (cur.isSimulating) {
      // Pause forward loop briefly so vehicle stays visibly off-route until auto-reroute finishes
      simJob?.cancel()
      simJob = null
      onApplySimFix(
        deviated.lat,
        deviated.lon,
        cur.simSpeedKmh.toFloat(),
        cur.vehicleHeading,
        cur.destinationLabel,
        cur.routeProgress?.upcomingManeuver,
        cur.routeProgress?.distanceToTurnMeters,
        cur.routeProgress?.turnProgress,
        cur.routeProgress?.upcomingStreetVn,
        cur.routeProgress?.etaClockText,
        cur.routeProgress?.remainingText,
      )
    }
    _state.update {
      it.copy(
        vehiclePoint = deviated,
        simOffRouteHold = it.isSimulating,
        recenterToken = it.recenterToken + 1,
      )
    }
    requestRoute(
      from = deviated,
      to = targetDest,
      reason = "Đã lệch tuyến ~100m → đang tự chỉnh lại tuyến...",
      isReroute = true,
    )
  }

  fun clearRoute() {
    routeJob?.cancel()
    stopSimulation(restoreGps = true, clearPending = true)
    val startPt = resolveStartPoint()
    val realGps = getRealGps()
    _state.update { cur ->
      cur.copy(
        vehiclePoint = startPt,
        vehicleHeading = if (realGps.hasFix) realGps.headingDeg else cur.vehicleHeading,
        destination = null,
        destinationLabel = null,
        userPickedDestination = true,
        activeRoute = null,
        indexedRoute = null,
        routeProgress = null,
        isRouting = false,
        simArrived = false,
        simOffRouteHold = false,
        recenterToken = cur.recenterToken + 1,
        routeStatus = "Chạm bất kỳ điểm nào trên bản đồ để tạo tuyến mới",
      )
    }
  }

  fun setSyncRouteToEsp(enabled: Boolean) {
    _state.update { it.copy(syncRouteToEsp = enabled) }
    if (enabled) {
      ensureForegroundService()
      ensureBleStreamRunning()
    } else {
      bleStreamJob?.cancel()
      bleStreamJob = null
      onStopBleRoute()
    }
  }

  /** Called when user presses "Dừng" in the background service notification. */
  fun stopAllOnServiceStop() {
    stopSimulation(restoreGps = true, clearPending = true)
    if (_state.value.syncRouteToEsp) {
      setSyncRouteToEsp(false)
    }
  }

  private fun ensureSimLoopRunning() {
    simJob?.cancel()
    simJob = scope.launch {
      var lastTickNs = System.nanoTime()
      var lastRuntimePushMs = 0L
      while (_state.value.isSimulating && !_state.value.simOffRouteHold) {
        val ir = _state.value.indexedRoute ?: break
        val nowNs = System.nanoTime()
        val dtSec = ((nowNs - lastTickNs) / 1_000_000_000.0).coerceIn(0.016, 0.35)
        lastTickNs = nowNs

        val targetSpeedMps = computeSimulatedTargetSpeedMps(
          indexed = ir,
          alongMeters = simAlongMeters,
          vehicleMode = getVehicleMode(),
          speedLimitKmh = getSpeedLimitKmh(),
        )
        // Natural acceleration (~2.8 m/s²) and gentle braking (~4.2 m/s²)
        val maxDelta = if (targetSpeedMps > simSpeedMps) 2.8 * dtSec else 4.2 * dtSec
        simSpeedMps = when {
          targetSpeedMps > simSpeedMps -> (simSpeedMps + maxDelta).coerceAtMost(targetSpeedMps)
          targetSpeedMps < simSpeedMps -> (simSpeedMps - maxDelta).coerceAtLeast(targetSpeedMps)
          else -> simSpeedMps
        }
        val speedKmh = (simSpeedMps * 3.6).roundToInt().coerceAtLeast(0)

        val nextAlong = (simAlongMeters + simSpeedMps * dtSec).coerceAtMost(ir.totalMeters)
        val (newPos, roadBearing, segIdx) = ir.sampleAtDistance(nextAlong)
        simAlongMeters = nextAlong
        lastProgSeg = segIdx

        val curHeading = _state.value.vehicleHeading
        val nextHeading = if (speedKmh >= 3) {
          lerpAngleDeg(curHeading, roadBearing, (dtSec * 4.5).toFloat().coerceIn(0.08f, 0.45f))
        } else {
          curHeading
        }

        val destLabel = _state.value.destinationLabel
        val prog = ir.computeProgress(
          point = newPos,
          destLabel = destLabel,
          currentSpeedMps = simSpeedMps.takeIf { it >= 2.0 },
          minStartSeg = segIdx,
        )

        if (prog.hasArrived) {
          simSpeedMps = 0.0
          _state.update {
            it.copy(
              vehiclePoint = newPos,
              vehicleHeading = nextHeading,
              simSpeedKmh = 0,
              routeProgress = prog,
              simArrived = true,
              isSimulating = false,
              routeStatus = "Đã đến ${destLabel ?: "điểm đến"}! Bấm Chạy thử để đi lại.",
            )
          }
          onClearSimFix()
          break
        }

        _state.update {
          it.copy(
            vehiclePoint = newPos,
            vehicleHeading = nextHeading,
            simSpeedKmh = speedKmh,
            routeProgress = prog,
          )
        }

        val nowMs = System.currentTimeMillis()
        if (nowMs - lastRuntimePushMs >= 150L) {
          lastRuntimePushMs = nowMs
          onApplySimFix(
            newPos.lat,
            newPos.lon,
            (simSpeedMps * 3.6).toFloat(),
            nextHeading,
            destLabel,
            prog.upcomingManeuver,
            prog.distanceToTurnMeters,
            prog.turnProgress,
            prog.upcomingStreetVn,
            prog.etaClockText,
            prog.remainingText,
          )
        }

        val dest = _state.value.destination
        if (prog.offRouteMeters > 35.0 && !_state.value.isRouting && dest != null) {
          offRouteCount++
          if (offRouteCount >= 2 && nowMs - lastAutoRerouteMs >= 8_000L) {
            requestRoute(
              from = newPos,
              to = dest,
              reason = "Lệch ${prog.offRouteMeters.roundToInt()}m → đang tự chỉnh lại tuyến...",
              isReroute = true,
            )
            break
          }
        } else {
          offRouteCount = 0
        }

        // Smooth 30 FPS when screen is ON; calm 5 Hz when screen is OFF to save battery
        delay(if (isScreenInteractive()) 33L else 200L)
      }
    }
  }

  private var lastRoadsSent: List<Int> = emptyList()
  private var lastLabelsSent: List<EspRoadLabel> = emptyList()
  private var lastWidePathSent: List<Int> = emptyList()
  private var lastBgMapPushMs: Long = 0L

  private fun ensureBleStreamRunning() {
    bleStreamJob?.cancel()
    lastRoadsSent = emptyList()
    lastLabelsSent = emptyList()
    lastWidePathSent = emptyList()
    lastBgMapPushMs = 0L
    var lastRouteJsonPushMs = 0L
    var lastLabelPushMs = 0L
    var lastManeuverSent: ManeuverType? = null
    var lastStreetSent = ""
    bleStreamJob = scope.launch {
      while (_state.value.syncRouteToEsp) {
        val cur = _state.value
        val ir = cur.indexedRoute
        if (ir != null) {
          val nowMs = System.currentTimeMillis()
          val liveSpeed = if (cur.isSimulating) cur.simSpeedKmh else getEffectiveLiveSpeedKmh()
          val prog = ir.computeProgress(
            point = cur.vehiclePoint,
            destLabel = cur.destinationLabel,
            currentSpeedMps = (liveSpeed / 3.6).takeIf { it >= 2.0 },
            minStartSeg = if (cur.isSimulating) lastProgSeg else 0,
          )
          val routeJsonGap = if (cur.isSimulating) 420L else 750L
          val navChanged = (prog.upcomingManeuver != lastManeuverSent || prog.upcomingStreetVn != lastStreetSent)
          if (navChanged || nowMs - lastRouteJsonPushMs >= routeJsonGap) {
            lastRouteJsonPushMs = nowMs
            lastManeuverSent = prog.upcomingManeuver
            lastStreetSent = prog.upcomingStreetVn
            val miniPath = buildEspMiniPath(ir.points, cur.vehiclePoint, cur.vehicleHeading)
            onPushBleRoute(
              prog.upcomingManeuver,
              prog.distanceToTurnMeters,
              prog.upcomingStreetVn,
              prog.etaClockText,
              prog.remainingText,
              miniPath,
              cur.vehiclePoint.lat,
              cur.vehiclePoint.lon,
              cur.vehicleHeading,
              prog.turnProgress,
            )
          }
          val widePath = buildEspWideMiniPath(ir.points, cur.vehiclePoint, cur.vehicleHeading)
          if (widePath.size >= 4 && widePath != lastWidePathSent) {
            lastWidePathSent = widePath
            onPushBleWidePath(widePath)
          }
          val roads = cachedRoads
          val roadsGap = if (cur.isSimulating) 260L else 520L
          if (roads.isNotEmpty() && nowMs - lastBgMapPushMs >= roadsGap) {
            lastBgMapPushMs = nowMs
            val nearRoads = buildEspNearbyRoads(roads, cur.vehiclePoint, cur.vehicleHeading)
            if (nearRoads.size >= 5 && nearRoads != lastRoadsSent) {
              lastRoadsSent = nearRoads
              onPushBleRoads(nearRoads)
            }
          }
          if (roads.isNotEmpty() && nowMs - lastLabelPushMs >= 800L) {
            lastLabelPushMs = nowMs
            val nearLabels = buildEspNearbyLabels(roads, cur.vehiclePoint, cur.vehicleHeading)
            if (nearLabels != lastLabelsSent) {
              lastLabelsSent = nearLabels
              onPushBleLabels(nearLabels)
            }
          }
        }
        delay(if (cur.isSimulating) 140L else 280L)
      }
    }
  }
}
