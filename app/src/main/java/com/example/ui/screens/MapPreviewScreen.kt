package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.map.BuildingFootprint
import com.example.map.BuildingRepository
import com.example.map.DownloadProgress
import com.example.map.GeoPoint
import com.example.map.MapLayerMode
import com.example.map.MapSearchRepository
import com.example.map.MapTileRepository
import com.example.map.OfflineCacheStats
import com.example.map.PlaceSearchResult
import com.example.map.RouteResult
import com.example.map.RouteStep
import com.example.map.SdMapExporter
import com.example.map.TileKey
import com.example.map.WebMercator
import com.example.model.GofaIcons
import com.example.model.GofaSimBadge
import com.example.model.ManeuverType
import com.example.ui.components.CockpitCard
import com.example.ui.components.GofaVectorSign
import com.example.ui.components.InteractiveMapCanvas
import com.example.ui.components.MapSearchCard
import com.example.ui.components.OfflineMapManagerCard
import com.example.ui.components.RouteStepsList
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatGofaDistance
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.SpaceGroteskFont
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

// Default demo landmark (Nhà hát Thành phố / Nguyễn Huệ, TP.HCM) used when phone GPS has no fix yet
private val DEFAULT_CENTER = GeoPoint(lat = 10.7769, lon = 106.7009)
private val DEFAULT_DEST = GeoPoint(lat = 10.7721, lon = 106.6983) // Chợ Bến Thành

private enum class MapViewTab(val label: String) {
  STREET_2D("2D"),
  SATELLITE("Vệ tinh"),
  MAP_3D("3D"),
}

@Composable
fun MapPreviewScreen(viewModel: MainViewModel) {
  val context = LocalContext.current
  val gps by viewModel.gpsTelemetry.collectAsStateWithLifecycle()
  val hud by viewModel.hudState.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()

  var viewTab by remember { mutableStateOf(MapViewTab.STREET_2D) }
  var layerMode by remember { mutableStateOf(MapLayerMode.STREET) }
  var headingUp by remember { mutableStateOf(false) }
  var pitchDeg by remember { mutableFloatStateOf(56f) }
  var showBuildings3D by remember { mutableStateOf(true) }
  var espOverlayOn by remember { mutableStateOf(true) }
  var zoom by remember { mutableIntStateOf(16) }
  var followVehicle by remember { mutableStateOf(true) }

  val is3DMode = viewTab == MapViewTab.MAP_3D

  var offlineStats by remember { mutableStateOf(OfflineCacheStats()) }
  var downloadProgress by remember { mutableStateOf(DownloadProgress()) }
  var downloadNote by remember { mutableStateOf<String?>(null) }
  var downloadJob by remember { mutableStateOf<Job?>(null) }

  var tileLoadingCount by remember { mutableIntStateOf(0) }
  var tileFailedCount by remember { mutableIntStateOf(0) }
  var tileRetryNonce by remember { mutableIntStateOf(0) }

  var buildings by remember { mutableStateOf<List<BuildingFootprint>>(emptyList()) }
  var buildingsLoading by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    offlineStats = MapTileRepository.getOfflineStats(context)
  }

  var centerPoint by remember { mutableStateOf(DEFAULT_CENTER) }
  var vehiclePoint by remember { mutableStateOf(DEFAULT_CENTER) }
  var vehicleHeading by remember { mutableFloatStateOf(20f) }
  var simSpeedKmh by remember { mutableIntStateOf(0) }
  var isSimulating by remember { mutableStateOf(false) }
  var gpsBootstrapped by remember { mutableStateOf(false) }

  val focusManager = LocalFocusManager.current
  var destination by remember { mutableStateOf<GeoPoint?>(DEFAULT_DEST) }
  var destinationLabel by remember { mutableStateOf<String?>("Chợ Bến Thành") }
  var activeRoute by remember { mutableStateOf<RouteResult?>(null) }
  var routeStatus by remember { mutableStateOf("Đang tải lộ trình mẫu...") }
  var isRouting by remember { mutableStateOf(false) }
  var offRouteCount by remember { mutableIntStateOf(0) }
  var rerouteCount by remember { mutableIntStateOf(0) }
  var lastAutoRerouteMs by remember { mutableStateOf(0L) }
  var simSegmentIndex by remember { mutableIntStateOf(0) }
  var simSegmentProgress by remember { mutableDoubleStateOf(0.0) }

  var searchQuery by remember { mutableStateOf("") }
  var searchResults by remember { mutableStateOf<List<PlaceSearchResult>>(emptyList()) }
  var isSearching by remember { mutableStateOf(false) }
  var searchError by remember { mutableStateOf<String?>(null) }
  var searchJob by remember { mutableStateOf<Job?>(null) }

  var canvasSize by remember { mutableStateOf(IntSize(640, 480)) }
  val tileBitmaps = remember { mutableStateMapOf<TileKey, Bitmap>() }
  var syncRouteToEsp by remember { mutableStateOf(false) }
  var sdMapMode by remember { mutableIntStateOf(3) } // 0=Off, 1=Sat SD, 2=Street SD, 3=Sim Sat, 4=Sim Street
  var isExportingSd by remember { mutableStateOf(false) }
  var exportSdNote by remember { mutableStateOf<String?>(null) }

  val sdZipLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/zip")
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      isExportingSd = true
      exportSdNote = "Đang chuyển đổi ô ảnh sang RGB565..."
      val res = SdMapExporter.exportCachedLayerToZip(context, uri, layerMode) { done, total ->
        exportSdNote = "Đang đóng gói $done/$total ô (${layerMode.label})..."
      }
      isExportingSd = false
      exportSdNote = if (res.tileCount > 0) {
        val mb = res.sizeBytes / (1024.0 * 1024.0)
        String.format(Locale.US, "Đã xuất %d ô RGB565 (%.1f MB). Giải nén thư mục tiles/ vào gốc thẻ MicroSD!", res.tileCount, mb)
      } else {
        "Chưa có ô ${layerMode.label} nào trong bộ nhớ đệm — hãy xem hoặc tải offline trước."
      }
    }
  }

  // Helper: stream live maneuver, Vietnamese street name, mini 2D path & SD/Sim map position to ESP32 over BLE
  LaunchedEffect(syncRouteToEsp, activeRoute, sdMapMode) {
    val allowNoRouteSim = (sdMapMode == 3 || sdMapMode == 4)
    if (!syncRouteToEsp || (activeRoute == null && !allowNoRouteSim)) {
      return@LaunchedEffect
    }
    while (syncRouteToEsp && (activeRoute != null || allowNoRouteSim)) {
      val route = activeRoute
      val stepInfo = if (route != null) {
        pickUpcomingStep(route.steps, vehiclePoint, destinationLabel)
      } else {
        UpcomingStepInfo(ManeuverType.STRAIGHT, 0, destinationLabel ?: "Mô phỏng bản đồ 2D")
      }
      val miniPath = if (route != null) {
        buildEspMiniPath(route.points, vehiclePoint, vehicleHeading)
      } else {
        emptyList()
      }
      val kmLeft = ((route?.distanceMeters ?: 0.0) / 1000.0)
      val remainText = when {
        route == null -> "--"
        kmLeft >= 1.0 -> String.format(Locale.US, "%.1f km", kmLeft)
        else -> "${route.distanceMeters.roundToInt()} m"
      }
      val etaText = if (route != null) {
        val minsLeft = (route.durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
        "${minsLeft}p"
      } else {
        "--"
      }
      viewModel.sendInAppRouteToEsp(
        maneuver = stepInfo.maneuver,
        distMeters = stepInfo.distMeters,
        streetVn = stepInfo.streetVn,
        etaText = etaText,
        remainText = remainText,
        miniPathFlatPx = miniPath,
        lat = vehiclePoint.lat,
        lon = vehiclePoint.lon,
        headingDeg = vehicleHeading,
        zoom = zoom,
        sdMapMode = sdMapMode,
      )
      delay(1500L)
    }
  }

  fun runPlaceSearch(query: String, immediate: Boolean = false) {
    searchJob?.cancel()
    val trimmed = query.trim()
    if (trimmed.length < 2) {
      searchResults = emptyList()
      isSearching = false
      searchError = null
      return
    }
    searchJob = scope.launch {
      if (!immediate) delay(420L)
      isSearching = true
      searchError = null
      val found = MapSearchRepository.searchPlaces(trimmed, vehiclePoint)
      isSearching = false
      searchResults = found
      if (found.isEmpty()) {
        searchError = "Không tìm thấy địa điểm khớp — bạn vẫn có thể bấm Mở Google Maps để tìm trực tiếp."
      }
    }
  }

  // Helper to fetch a route cleanly via free public OSRM API (auto-pushes to ESP32 when syncRouteToEsp is ON)
  fun requestRoute(from: GeoPoint, to: GeoPoint, reason: String, isReroute: Boolean = false) {
    isRouting = true
    routeStatus = reason
    if (isReroute) {
      lastAutoRerouteMs = System.currentTimeMillis()
    }
    scope.launch {
      val result = MapTileRepository.fetchRoute(from, to)
      isRouting = false
      if (result != null) {
        activeRoute = result
        simSegmentIndex = 0
        simSegmentProgress = 0.0
        offRouteCount = 0
        if (isReroute) rerouteCount++
        val km = result.distanceMeters / 1000.0
        val distLabel = if (km >= 1.0) {
          String.format(Locale.US, "%.1f km", km)
        } else {
          "${result.distanceMeters.roundToInt()} m"
        }
        val min = (result.durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
        routeStatus = if (isReroute) {
          "Đã tự vẽ lại tuyến mới (lần $rerouteCount): $distLabel • ~$min phút"
        } else {
          "Lộ trình OSRM: $distLabel • ~$min phút (chạm bản đồ để đổi điểm đến)"
        }
      } else {
        routeStatus = "Chưa tải được tuyến OSRM — kiểm tra kết nối mạng"
      }
    }
  }

  // Bootstrap once from real GPS if available; otherwise fetch demo route Nguyễn Huệ -> Bến Thành
  LaunchedEffect(Unit) {
    val start = if (gps.hasFix && gps.latitude != null && gps.longitude != null) {
      gpsBootstrapped = true
      val realPt = GeoPoint(gps.latitude!!, gps.longitude!!)
      vehiclePoint = realPt
      centerPoint = realPt
      vehicleHeading = gps.headingDeg
      realPt
    } else {
      DEFAULT_CENTER
    }
    val dest = destination ?: DEFAULT_DEST
    if (gpsBootstrapped) {
      val nearby = WebMercator.offsetMeters(start, northMeters = 650.0, eastMeters = 450.0)
      destination = nearby
      requestRoute(start, nearby, "Đang tính lộ trình từ GPS...")
    } else {
      requestRoute(start, dest, "Đang tải lộ trình mẫu...")
    }
  }

  // Sync live phone GPS when not simulating + automatic off-route rerouting (35m threshold, 8s cooldown)
  LaunchedEffect(gps.latitude, gps.longitude, gps.headingDeg, gps.hasFix, isSimulating) {
    if (!isSimulating && gps.hasFix && gps.latitude != null && gps.longitude != null) {
      val pt = GeoPoint(gps.latitude!!, gps.longitude!!)
      if (!gpsBootstrapped) {
        gpsBootstrapped = true
        centerPoint = pt
        destination = WebMercator.offsetMeters(pt, northMeters = 650.0, eastMeters = 450.0)
        destination?.let { requestRoute(pt, it, "Đang tính lộ trình từ GPS...") }
      }
      vehiclePoint = pt
      vehicleHeading = gps.headingDeg
      if (followVehicle) centerPoint = pt

      val routePts = activeRoute?.points
      val dest = destination
      if (routePts != null && routePts.size >= 2 && dest != null && !isRouting) {
        val offDist = WebMercator.distanceToPolylineMeters(pt, routePts)
        if (offDist > 35.0) {
          offRouteCount++
          val nowMs = System.currentTimeMillis()
          if (offRouteCount >= 2 && nowMs - lastAutoRerouteMs >= 8_000L) {
            requestRoute(
              from = pt,
              to = dest,
              reason = "Lệch tuyến ${offDist.roundToInt()}m → đang tự vẽ lại lộ trình...",
              isReroute = true,
            )
          }
        } else {
          offRouteCount = 0
        }
      }
    }
  }

  // Smooth simulated drive along the real OSRM polyline + automatic off-route reroute
  LaunchedEffect(isSimulating, activeRoute) {
    val route = activeRoute
    if (!isSimulating || route == null || route.points.size < 2) {
      if (!isSimulating) simSpeedKmh = 0
      return@LaunchedEffect
    }
    val stepSpeedMps = 12.5 // ~45 km/h urban scooter speed
    simSpeedKmh = 45
    while (isSimulating) {
      val pts = route.points
      if (simSegmentIndex >= pts.lastIndex) {
        simSegmentIndex = 0
        simSegmentProgress = 0.0
      }
      val a = pts[simSegmentIndex]
      val b = pts[simSegmentIndex + 1]
      val segLen = WebMercator.haversineMeters(a, b).coerceAtLeast(1.0)
      val delta = (stepSpeedMps * 0.12) / segLen
      var nextProgress = simSegmentProgress + delta
      var nextIdx = simSegmentIndex
      while (nextProgress >= 1.0 && nextIdx < pts.lastIndex) {
        nextProgress -= 1.0
        nextIdx++
      }
      if (nextIdx >= pts.lastIndex) {
        nextIdx = 0
        nextProgress = 0.0
      }
      val p1 = pts[nextIdx]
      val p2 = pts[(nextIdx + 1).coerceAtMost(pts.lastIndex)]
      val curLat = p1.lat + (p2.lat - p1.lat) * nextProgress
      val curLon = p1.lon + (p2.lon - p1.lon) * nextProgress
      val newPos = GeoPoint(curLat, curLon)
      vehicleHeading = WebMercator.bearingDegrees(p1, p2)
      vehiclePoint = newPos
      if (followVehicle) centerPoint = newPos
      simSegmentIndex = nextIdx
      simSegmentProgress = nextProgress

      val offDist = WebMercator.distanceToPolylineMeters(newPos, pts)
      if (offDist > 35.0 && !isRouting && destination != null) {
        offRouteCount++
        val nowMs = System.currentTimeMillis()
        if (offRouteCount >= 2 && nowMs - lastAutoRerouteMs >= 8_000L) {
          requestRoute(
            from = newPos,
            to = destination!!,
            reason = "Lệch ${offDist.roundToInt()}m → đang tự vẽ lại lộ trình...",
            isReroute = true,
          )
          break
        }
      } else {
        offRouteCount = 0
      }
      delay(120L)
    }
  }

  // Load real OSM 3D building footprints when in 3D mode (cached offline on disk)
  val buildingCell = remember(centerPoint) { BuildingRepository.cellKey(centerPoint) }
  LaunchedEffect(is3DMode, showBuildings3D, zoom >= 14, buildingCell) {
    if (!is3DMode || !showBuildings3D || zoom < 14) return@LaunchedEffect
    buildingsLoading = true
    buildings = BuildingRepository.fetchBuildingsAround(context, centerPoint)
    buildingsLoading = false
  }

  // Load visible map tiles asynchronously, center-outward, with live failure/loading feedback
  val centerTileFrac = WebMercator.latLonToTileFrac(centerPoint.lat, centerPoint.lon, zoom)
  val tileRadiusX = remember(canvasSize.width, headingUp, is3DMode) {
    val mult = if (is3DMode) 1.55 else if (headingUp) 1.42 else 1.0
    val span = canvasSize.width.coerceAtLeast(320) * mult
    ceil(span / (2.0 * WebMercator.TILE_SIZE)).toInt().coerceIn(1, 3) + 1
  }
  val tileRadiusY = remember(canvasSize.height, headingUp, is3DMode) {
    val mult = if (is3DMode) 1.55 else if (headingUp) 1.42 else 1.0
    val span = canvasSize.height.coerceAtLeast(240) * mult
    ceil(span / (2.0 * WebMercator.TILE_SIZE)).toInt().coerceIn(1, 3) + 1
  }

  LaunchedEffect(
    layerMode,
    zoom,
    floor(centerTileFrac.first).toInt(),
    floor(centerTileFrac.second).toInt(),
    tileRadiusX,
    tileRadiusY,
    tileRetryNonce,
  ) {
    val cx = floor(centerTileFrac.first).toInt()
    val cy = floor(centerTileFrac.second).toInt()
    val maxIdx = (1 shl zoom) - 1
    val extraY = if (is3DMode) 1 else 0

    // Sort tiles closest to center first so visible road right under the vehicle pops in immediately
    val keys = ArrayList<Pair<Int, TileKey>>()
    for (dy in -(tileRadiusY + extraY)..tileRadiusY) {
      val ty = cy + dy
      if (ty < 0 || ty > maxIdx) continue
      for (dx in -tileRadiusX..tileRadiusX) {
        val rawX = cx + dx
        val tx = ((rawX % (maxIdx + 1)) + (maxIdx + 1)) % (maxIdx + 1)
        keys.add((dx * dx + dy * dy) to TileKey(layerMode, zoom, tx, ty))
      }
    }
    keys.sortBy { it.first }

    tileFailedCount = 0
    var pending = 0
    val toFetch = ArrayList<TileKey>()
    for ((_, key) in keys) {
      if (tileBitmaps.containsKey(key)) continue
      MapTileRepository.getCached(key)?.let {
        tileBitmaps[key] = it
        continue
      }
      toFetch.add(key)
    }
    pending = toFetch.size
    tileLoadingCount = pending
    for (key in toFetch) {
      launch {
        val bmp = MapTileRepository.fetchTile(context, key)
        if (bmp != null) {
          tileBitmaps[key] = bmp
        } else {
          tileFailedCount++
        }
        pending = (pending - 1).coerceAtLeast(0)
        tileLoadingCount = pending
      }
    }
  }

  val est5 = remember(centerPoint.lat, zoom) { WebMercator.estimateOfflineRgb565(centerPoint.lat, zoom, 5) }
  val est10 = remember(centerPoint.lat, zoom) { WebMercator.estimateOfflineRgb565(centerPoint.lat, zoom, 10) }
  val est20 = remember(centerPoint.lat, zoom) { WebMercator.estimateOfflineRgb565(centerPoint.lat, zoom, 20) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier
        .widthIn(max = 680.dp)
        .fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Header
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Bản đồ 2D / Vệ tinh / 3D",
              style = MaterialTheme.typography.headlineSmall,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = "Tìm địa điểm tiếng Việt • Dẫn đường & Vẽ tuyến mini 2D lên ESP32",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusPill(
            text = if (syncRouteToEsp) "Đang gửi ESP32" else "Sẵn sàng ESP32",
            color = if (syncRouteToEsp) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            backgroundColor = if (syncRouteToEsp) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
            contentDesc = "Trạng thái đồng bộ lộ trình sang ESP32",
          )
        }
      }

      // Destination Search & Google Maps Link Route Fetcher (stays inside APK)
      item {
        MapSearchCard(
          query = searchQuery,
          onQueryChange = { next ->
            searchQuery = next
            runPlaceSearch(next, immediate = false)
          },
          onSearchSubmit = {
            focusManager.clearFocus()
            runPlaceSearch(searchQuery, immediate = true)
          },
          isSearching = isSearching,
          isRouting = isRouting,
          results = searchResults,
          searchError = searchError,
          vehiclePoint = vehiclePoint,
          selectedDestLabel = destinationLabel,
          onSelectResult = { item ->
            focusManager.clearFocus()
            isSimulating = false
            searchQuery = item.name
            searchResults = emptyList()
            searchError = null
            destination = item.point
            destinationLabel = item.name
            followVehicle = false
            centerPoint = item.point
            if (zoom < 14) zoom = 15
            requestRoute(vehiclePoint, item.point, "Đang lấy đường đi đến ${item.name}...")
          },
          onFetchRouteFromInput = {
            focusManager.clearFocus()
            val raw = searchQuery.trim()
            if (raw.isEmpty() && destination != null) {
              requestRoute(vehiclePoint, destination!!, "Đang tính lại đường đi đến ${destinationLabel ?: "điểm đến"}...")
            } else if (raw.length >= 2) {
              searchJob?.cancel()
              searchJob = scope.launch {
                isSearching = true
                searchError = null
                val found = MapSearchRepository.searchPlaces(raw, vehiclePoint)
                isSearching = false
                if (found.isNotEmpty()) {
                  val target = found.first()
                  isSimulating = false
                  searchResults = emptyList()
                  searchQuery = target.name
                  destination = target.point
                  destinationLabel = target.name
                  followVehicle = false
                  centerPoint = target.point
                  if (zoom < 14) zoom = 15
                  requestRoute(vehiclePoint, target.point, "Đang lấy đường đi đến ${target.name}...")
                } else {
                  searchError = "Không lấy được tọa độ từ nội dung này. Hãy thử dán link Google Maps đầy đủ hoặc gõ tên đường/quận rõ hơn."
                }
              }
            }
          },
          onClearQuery = {
            searchJob?.cancel()
            searchQuery = ""
            searchResults = emptyList()
            searchError = null
          },
        )
      }

      // Interactive 2D / Satellite / 3D Perspective Map Card
      item {
        val aspectMod = if (espOverlayOn) {
          Modifier.aspectRatio(4f / 3f)
        } else {
          Modifier.height(360.dp)
        }
        Surface(
          shape = RoundedCornerShape(20.dp),
          border = BorderStroke(
            width = if (espOverlayOn) 2.5.dp else 1.dp,
            color = if (espOverlayOn) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline,
          ),
          modifier = Modifier
            .fillMaxWidth()
            .then(aspectMod)
            .testTag("map_preview_surface"),
        ) {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .clipToBounds(),
          ) {
            InteractiveMapCanvas(
              modifier = Modifier.fillMaxSize(),
              layerMode = layerMode,
              is3DMode = is3DMode,
              pitchDeg = pitchDeg,
              headingUp = headingUp,
              showBuildings3D = showBuildings3D,
              centerPoint = centerPoint,
              vehiclePoint = vehiclePoint,
              vehicleHeading = vehicleHeading,
              zoom = zoom,
              destination = destination,
              activeRoute = activeRoute,
              tileBitmaps = tileBitmaps,
              buildings = buildings,
              tileRadiusX = tileRadiusX,
              tileRadiusY = tileRadiusY,
              onSizeChanged = { canvasSize = it },
              onPan = { next ->
                followVehicle = false
                centerPoint = next
              },
              onTapGround = { tapped ->
                destination = tapped
                destinationLabel = String.format(Locale.US, "%.4f, %.4f", tapped.lat, tapped.lon)
                requestRoute(vehiclePoint, tapped, "Đang tính lộ trình OSRM...")
              },
            )

            // Live rerouting / tile loading / retry status pill
            if (isRouting || tileFailedCount > 0 || tileLoadingCount > 0) {
              val isError = !isRouting && tileFailedCount > 0 && tileLoadingCount == 0
              val bgCol = when {
                isRouting -> Color(0xDD0369A1)
                isError -> Color(0xDD991B1B)
                else -> Color(0xBB0F172A)
              }
              Surface(
                shape = RoundedCornerShape(50),
                color = bgCol,
                modifier = Modifier
                  .align(Alignment.TopCenter)
                  .padding(top = 8.dp)
                  .minimumInteractiveComponentSize()
                  .clickable(enabled = isError) { tileRetryNonce++ }
                  .testTag("map_tile_status_pill"),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                  if (isRouting) {
                    Icon(
                      imageVector = Icons.Rounded.AltRoute,
                      contentDescription = "Đang tự vẽ lại tuyến",
                      tint = Color.White,
                      modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                      text = "Đang tự vẽ lại tuyến...",
                      fontSize = 10.sp,
                      color = Color.White,
                      fontWeight = FontWeight.SemiBold,
                    )
                  } else if (isError) {
                    Icon(
                      imageVector = Icons.Rounded.Refresh,
                      contentDescription = "Thử tải lại bản đồ",
                      tint = Color.White,
                      modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                      text = "Lỗi $tileFailedCount ô • Chạm để thử lại",
                      fontSize = 10.sp,
                      color = Color.White,
                      fontWeight = FontWeight.Medium,
                    )
                  } else {
                    Text(
                      text = "Đang tải $tileLoadingCount ô...",
                      fontSize = 10.sp,
                      color = Color.White,
                    )
                  }
                }
              }
            }

            // Optional ESP32 CYD 320x240 HUD preview overlay powered by LIVE GOFA + GPS data
            if (espOverlayOn) {
              val displaySpeed = if (isSimulating) simSpeedKmh else hud.speedValue
              val displayLimit = hud.speedLimit
              val overSpeed = displayLimit > 0 && displaySpeed > displayLimit
              val limitIconId = GofaIcons.speedIcon(displayLimit)

              // Live GOFA cameras (max 2, left stack)
              val liveCameras = remember(hud.leftCameras, hud.camIcon, hud.cameraDistanceMeters) {
                if (hud.leftCameras.isNotEmpty()) {
                  hud.leftCameras.take(2)
                } else if (hud.camIcon >= 0) {
                  listOf(GofaSimBadge(hud.camIcon, hud.cameraDistanceMeters))
                } else {
                  emptyList()
                }
              }

              // Live GOFA road warning signs (max 3, right stack)
              val liveSigns = remember(hud.rightSigns, hud.signIcon, hud.signDistanceMeters) {
                if (hud.rightSigns.isNotEmpty()) {
                  hud.rightSigns.take(3)
                } else if (hud.signIcon >= 0) {
                  listOf(GofaSimBadge(hud.signIcon, hud.signDistanceMeters))
                } else {
                  emptyList()
                }
              }

              // Top-left: Real GOFA speed limit sign (or '--' badge when GOFA has no limit yet)
              if (limitIconId >= 0) {
                Box(modifier = Modifier.align(Alignment.TopStart).padding(10.dp)) {
                  GofaVectorSign(id = limitIconId, size = 56.dp)
                }
              } else {
                Surface(
                  shape = RoundedCornerShape(50),
                  color = Color(0xCC0F172A),
                  border = BorderStroke(2.dp, Color(0x99FFFFFF)),
                  modifier = Modifier.align(Alignment.TopStart).padding(10.dp).size(50.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Text(
                      text = "--",
                      fontFamily = SpaceGroteskFont,
                      fontWeight = FontWeight.Bold,
                      fontSize = 18.sp,
                      color = Color.White,
                    )
                  }
                }
              }

              // Top-right: Live speed badge (turns red when exceeding GOFA speed limit)
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (overSpeed) Color(0xE6B91C1C) else Color(0xCC062C36),
                border = BorderStroke(
                  width = if (overSpeed) 1.5.dp else 1.dp,
                  color = if (overSpeed) Color(0xFFFCA5A5) else Color(0x664DD0E1),
                ),
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
              ) {
                Column(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  Text(
                    text = "$displaySpeed",
                    fontFamily = SpaceGroteskFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    color = Color.White,
                    lineHeight = 26.sp,
                  )
                  Text(
                    text = if (overSpeed) "QUÁ TỐC" else "km/h",
                    fontFamily = JetBrainsMonoFont,
                    fontSize = 9.sp,
                    color = if (overSpeed) Color(0xFFFECACA) else Color(0xFF80DEEA),
                    fontWeight = if (overSpeed) FontWeight.Bold else FontWeight.Normal,
                  )
                }
              }

              // Bottom-left: Live GOFA camera alerts (up to 2) with exact distances
              if (liveCameras.isNotEmpty()) {
                Column(
                  modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 34.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  liveCameras.forEach { badge ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                      GofaVectorSign(id = badge.iconId, size = 38.dp)
                      if (badge.distanceMeters > 0) {
                        Surface(
                          shape = RoundedCornerShape(6.dp),
                          color = Color(0xDD0F172A),
                        ) {
                          Text(
                            text = formatGofaDistance(badge.distanceMeters),
                            fontFamily = JetBrainsMonoFont,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                          )
                        }
                      }
                    }
                  }
                }
              }

              // Right-center: Live GOFA road signs (up to 3) with exact distances
              if (liveSigns.isNotEmpty()) {
                Column(
                  modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp, top = 26.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  liveSigns.forEach { badge ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                      GofaVectorSign(id = badge.iconId, size = 36.dp)
                      if (badge.distanceMeters > 0) {
                        Surface(
                          shape = RoundedCornerShape(6.dp),
                          color = Color(0xDD0F172A),
                        ) {
                          Text(
                            text = formatGofaDistance(badge.distanceMeters),
                            fontFamily = JetBrainsMonoFont,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                          )
                        }
                      }
                    }
                  }
                }
              }

              val modeBadge = if (is3DMode) "3D ${pitchDeg.roundToInt()}°" else layerMode.label
              Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xCC0F172A),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
              ) {
                Text(
                  text = "320×240 • $modeBadge • ${if (headingUp) "Xoay theo xe" else "Hướng Bắc"} • Z$zoom",
                  fontFamily = JetBrainsMonoFont,
                  fontSize = 9.sp,
                  color = Color.White,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
              }
            }

            // Attribution chip
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = Color.Black.copy(alpha = 0.52f),
              modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
            ) {
              Text(
                text = when {
                  layerMode == MapLayerMode.SATELLITE -> "© Esri"
                  is3DMode && showBuildings3D -> "© Esri / OSM 3D"
                  else -> "© Esri / CARTO / OSM"
                },
                fontSize = 9.sp,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
              )
            }
          }
        }
      }

      // Layer / 3D Mode & Orientation Switchers
      item {
        CockpitCard {
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            MapViewTab.entries.forEachIndexed { idx, tab ->
              SegmentedButton(
                selected = viewTab == tab,
                onClick = {
                  viewTab = tab
                  when (tab) {
                    MapViewTab.STREET_2D -> layerMode = MapLayerMode.STREET
                    MapViewTab.SATELLITE -> layerMode = MapLayerMode.SATELLITE
                    MapViewTab.MAP_3D -> {
                      headingUp = true
                      if (zoom < 15) zoom = 16
                    }
                  }
                },
                shape = SegmentedButtonDefaults.itemShape(idx, MapViewTab.entries.size),
                icon = {
                  val icon = when (tab) {
                    MapViewTab.STREET_2D -> Icons.Rounded.Layers
                    MapViewTab.SATELLITE -> Icons.Rounded.SatelliteAlt
                    MapViewTab.MAP_3D -> Icons.Rounded.ViewInAr
                  }
                  Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("map_tab_${tab.name.lowercase()}"),
              ) {
                Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }

          // Dedicated 3D Perspective & Real OSM Buildings Controls
          AnimatedVisibility(visible = is3DMode) {
            Column(modifier = Modifier.padding(top = 10.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                FilterChip(
                  selected = layerMode == MapLayerMode.STREET,
                  onClick = { layerMode = MapLayerMode.STREET },
                  label = { Text("Đường phố", maxLines = 1) },
                  leadingIcon = { Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("map3d_base_street"),
                )
                FilterChip(
                  selected = layerMode == MapLayerMode.SATELLITE,
                  onClick = { layerMode = MapLayerMode.SATELLITE },
                  label = { Text("Vệ tinh", maxLines = 1) },
                  leadingIcon = { Icon(Icons.Rounded.SatelliteAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("map3d_base_sat"),
                )
                FilterChip(
                  selected = showBuildings3D,
                  onClick = { showBuildings3D = !showBuildings3D },
                  label = {
                    val bText = when {
                      !showBuildings3D -> "Tòa nhà"
                      buildingsLoading -> "Đang tải..."
                      zoom < 14 -> "Zoom ≥14"
                      else -> "${buildings.size} nhà"
                    }
                    Text(bText, maxLines = 1)
                  },
                  leadingIcon = { Icon(Icons.Rounded.Apartment, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("map3d_buildings_toggle"),
                )
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Text(
                  text = "Nghiêng ${pitchDeg.roundToInt()}°",
                  fontFamily = JetBrainsMonoFont,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.width(86.dp),
                )
                Slider(
                  value = pitchDeg,
                  onValueChange = { pitchDeg = it },
                  valueRange = 28f..65f,
                  modifier = Modifier.weight(1f).testTag("map3d_pitch_slider"),
                )
              }
            }
          }

          Spacer(Modifier.height(10.dp))
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf(false to "Hướng Bắc (nét nhất)", true to "Xoay theo xe").forEachIndexed { idx, (hUp, label) ->
              SegmentedButton(
                selected = headingUp == hUp,
                onClick = { headingUp = hUp },
                shape = SegmentedButtonDefaults.itemShape(idx, 2),
                icon = {
                  Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("map_orient_$idx"),
              ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            FilledTonalButton(
              onClick = { espOverlayOn = !espOverlayOn },
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("map_toggle_esp_overlay"),
            ) {
              Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text(if (espOverlayOn) "Khung 320×240" else "Khung rộng", maxLines = 1)
            }
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceContainer,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                  onClick = { zoom = (zoom - 1).coerceAtLeast(5) },
                  enabled = zoom > 5,
                  modifier = Modifier.testTag("map_zoom_out"),
                ) {
                  Icon(Icons.Rounded.Remove, contentDescription = "Thu nhỏ")
                }
                Text(
                  text = "Z$zoom",
                  fontFamily = JetBrainsMonoFont,
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp,
                )
                IconButton(
                  onClick = { zoom = (zoom + 1).coerceAtMost(18) },
                  enabled = zoom < 18,
                  modifier = Modifier.testTag("map_zoom_in"),
                ) {
                  Icon(Icons.Rounded.Add, contentDescription = "Phóng to")
                }
              }
            }
            IconButton(
              onClick = {
                followVehicle = true
                centerPoint = vehiclePoint
              },
              modifier = Modifier.testTag("map_recenter_btn"),
            ) {
              Icon(
                imageVector = Icons.Rounded.MyLocation,
                contentDescription = "Về vị trí hiện tại",
                tint = if (followVehicle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      // Live OSRM Routing & Auto-Reroute Demo Card
      item {
        CockpitCard {
          SectionHeader(title = "Dẫn đường & Tự tính lại lộ trình", icon = Icons.Rounded.AltRoute)
          Spacer(Modifier.height(6.dp))
          Text(
            text = routeStatus,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = {
                if (!isSimulating && activeRoute == null && destination != null) {
                  requestRoute(vehiclePoint, destination!!, "Đang tính lộ trình OSRM...")
                }
                followVehicle = true
                isSimulating = !isSimulating
              },
              enabled = activeRoute != null,
              colors = ButtonDefaults.buttonColors(
                containerColor = if (isSimulating) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
              ),
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("map_sim_drive_btn"),
            ) {
              Icon(
                imageVector = if (isSimulating) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(4.dp))
              Text(if (isSimulating) "Dừng chạy" else "Chạy thử", maxLines = 1)
            }
            FilledTonalButton(
              onClick = {
                val targetDest = destination ?: return@FilledTonalButton
                val deviated = WebMercator.offsetMeters(vehiclePoint, northMeters = 35.0, eastMeters = 95.0)
                vehiclePoint = deviated
                centerPoint = deviated
                followVehicle = true
                requestRoute(deviated, targetDest, "Đã lệch tuyến ~100m → đang tự vẽ lại lộ trình...", isReroute = true)
              },
              enabled = destination != null && !isRouting,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("map_offroute_btn"),
            ) {
              Icon(Icons.Rounded.AltRoute, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Thử đi lệch", maxLines = 1)
            }
            OutlinedButton(
              onClick = {
                isSimulating = false
                destination = null
                destinationLabel = null
                activeRoute = null
                if (syncRouteToEsp) {
                  syncRouteToEsp = false
                  viewModel.stopInAppRouteToEsp()
                }
                routeStatus = "Chạm vào bất kỳ điểm nào trên bản đồ để tạo tuyến mới"
              },
              modifier = Modifier.heightIn(min = 48.dp).testTag("map_clear_route_btn"),
            ) {
              Icon(Icons.Rounded.Close, contentDescription = "Xóa lộ trình", modifier = Modifier.size(18.dp))
            }
          }

          // Toggle to push live turn-by-turn arrow + Vietnamese street + mini 2D road curve to ESP32
          Spacer(Modifier.height(10.dp))
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (syncRouteToEsp) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(
              1.dp,
              if (syncRouteToEsp) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
            ),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Gửi chỉ đường & tuyến 2D sang ESP32",
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = if (syncRouteToEsp) "Đang gửi mũi tên rẽ, tên đường tiếng Việt & đường vẽ mini" else "Bật khi muốn hiển thị trực tiếp lên màn CYD (song song GOFA)",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Spacer(Modifier.width(8.dp))
              Switch(
                checked = syncRouteToEsp,
                onCheckedChange = { enabled ->
                  syncRouteToEsp = enabled
                  if (!enabled) viewModel.stopInAppRouteToEsp()
                },
                modifier = Modifier.testTag("map_sync_esp32_switch"),
              )
            }
          }

          AnimatedVisibility(visible = syncRouteToEsp) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                listOf(0 to "Tắt bản đồ", 1 to "Vệ tinh SD", 2 to "Đường phố SD").forEach { (mode, lbl) ->
                  FilterChip(
                    selected = sdMapMode == mode,
                    onClick = { sdMapMode = mode },
                    label = { Text(lbl, maxLines = 1, fontSize = 11.sp) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("esp_sd_mode_$mode"),
                  )
                }
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                listOf(3 to "Mô phỏng Vệ tinh", 4 to "Mô phỏng Đường phố").forEach { (mode, lbl) ->
                  FilterChip(
                    selected = sdMapMode == mode,
                    onClick = { sdMapMode = mode },
                    label = { Text(lbl, maxLines = 1, fontSize = 11.sp) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("esp_sd_mode_$mode"),
                  )
                }
              }
              Text(
                text = "Chưa có thẻ SD? Chọn Mô phỏng Vệ tinh / Đường phố để xem thử ngay trên ESP32.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          // Expandable Vietnamese turn-by-turn directions directly inside the APK
          activeRoute?.let { route ->
            RouteStepsList(steps = route.steps)
          }
        }
      }

      // Offline Vietnam & City Map Downloader Card
      item {
        OfflineMapManagerCard(
          layerMode = layerMode,
          cacheStats = offlineStats,
          progress = downloadProgress,
          statusNote = downloadNote,
          onDownloadPreset = { preset ->
            downloadJob?.cancel()
            downloadNote = null
            preset.previewCenter?.let { target ->
              followVehicle = false
              centerPoint = target
              zoom = if (preset.id == "vn_overview") 6 else 15
              if (preset.id == "vn_overview" && is3DMode) {
                viewTab = if (layerMode == MapLayerMode.SATELLITE) MapViewTab.SATELLITE else MapViewTab.STREET_2D
              }
            }
            downloadJob = scope.launch {
              try {
                val res = MapTileRepository.downloadRegion(
                  context = context,
                  layer = layerMode,
                  preset = preset,
                  centerFallback = centerPoint,
                ) { prog ->
                  downloadProgress = prog
                }
                offlineStats = MapTileRepository.getOfflineStats(context)
                downloadNote = "Đã xong ${res.label}: ${res.done - res.failed}/${res.total} ô (${res.skipped} có sẵn, ${res.failed} lỗi)."
              } catch (_: CancellationException) {
                downloadProgress = DownloadProgress(active = false)
                offlineStats = MapTileRepository.getOfflineStats(context)
                downloadNote = "Đã hủy tải bản đồ offline."
              }
            }
          },
          onCancelDownload = { downloadJob?.cancel() },
          onClearCache = {
            scope.launch {
              MapTileRepository.clearOfflineCache(context)
              BuildingRepository.clearCache(context)
              tileBitmaps.clear()
              buildings = emptyList()
              offlineStats = OfflineCacheStats()
              tileRetryNonce++
              exportSdNote = null
              downloadNote = "Đã xóa toàn bộ bộ nhớ đệm bản đồ & tòa nhà 3D."
            }
          },
          isExportingSd = isExportingSd,
          exportNote = exportSdNote,
          onExportSdZip = {
            val fileName = "cyd_sd_${layerMode.folder}_rgb565.zip"
            sdZipLauncher.launch(fileName)
          },
        )
      }

      // Offline MicroSD Card Storage Estimator
      item {
        CockpitCard {
          SectionHeader(title = "Ước tính thẻ nhớ MicroSD (RGB565)", icon = Icons.Rounded.SdStorage)
          Spacer(Modifier.height(6.dp))
          Text(
            text = "Mỗi ô bản đồ 256×256 RGB565 (2D / vệ tinh) cố định 128 KB — mức zoom hiện tại: Z$zoom",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            listOf("5×5 km" to est5, "10×10 km" to est10, "20×20 km" to est20).forEach { (area, est) ->
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.weight(1f),
              ) {
                Column(
                  modifier = Modifier.padding(10.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  Text(
                    text = area,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Text(
                    text = String.format(Locale.US, "%.0f MB", est.second),
                    fontFamily = SpaceGroteskFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  Text(
                    text = "${est.first} tiles",
                    fontFamily = JetBrainsMonoFont,
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

private data class UpcomingStepInfo(
  val maneuver: ManeuverType,
  val distMeters: Int,
  val streetVn: String,
)

private fun pickUpcomingStep(
  steps: List<RouteStep>,
  vehicle: GeoPoint,
  destLabel: String?,
): UpcomingStepInfo {
  if (steps.isEmpty()) {
    return UpcomingStepInfo(ManeuverType.STRAIGHT, 0, destLabel ?: "")
  }
  // Pick closest upcoming step ahead (skip initial depart if already moving near next step)
  var bestIdx = 0
  var bestDist = Double.MAX_VALUE
  steps.forEachIndexed { idx, s ->
    val d = WebMercator.haversineMeters(vehicle, s.location)
    if (d < bestDist) {
      bestDist = d
      bestIdx = idx
    }
  }
  val target = steps.getOrNull(if (bestDist < 22.0 && bestIdx < steps.lastIndex) bestIdx + 1 else bestIdx) ?: steps.first()
  val dist = WebMercator.haversineMeters(vehicle, target.location).roundToInt().coerceAtLeast(0)
  val man = osrmToManeuver(target.maneuverType, target.modifier)
  val label = target.streetName.ifBlank { target.instruction }.ifBlank { destLabel ?: "" }
  return UpcomingStepInfo(man, dist, label)
}

private fun osrmToManeuver(type: String, modifier: String): ManeuverType = when {
  type == "arrive" -> ManeuverType.ARRIVE
  type == "roundabout" || type == "rotary" || type == "exit roundabout" -> ManeuverType.ROUNDABOUT
  modifier == "uturn" -> ManeuverType.UTURN
  modifier == "sharp left" -> ManeuverType.SHARP_LEFT
  modifier == "left" -> ManeuverType.LEFT
  modifier == "slight left" -> ManeuverType.SLIGHT_LEFT
  modifier == "sharp right" -> ManeuverType.SHARP_RIGHT
  modifier == "right" -> ManeuverType.RIGHT
  modifier == "slight right" -> ManeuverType.SLIGHT_RIGHT
  else -> ManeuverType.STRAIGHT
}

/**
 * Projects up to 18 upcoming route points (~240 m ahead) into heading-up screen offsets
 * inside -40..+40 px for the ESP32 REPINAV mini 2D route line.
 */
private fun buildEspMiniPath(
  routePoints: List<GeoPoint>,
  vehicle: GeoPoint,
  headingDeg: Float,
): List<Int> {
  if (routePoints.size < 2) return emptyList()
  var nearestIdx = 0
  var nearestDist = Double.MAX_VALUE
  routePoints.forEachIndexed { idx, pt ->
    val d = WebMercator.haversineMeters(vehicle, pt)
    if (d < nearestDist) {
      nearestDist = d
      nearestIdx = idx
    }
  }
  val headRad = Math.toRadians(headingDeg.toDouble())
  val cosH = cos(headRad)
  val sinH = sin(headRad)
  val cosLat = cos(Math.toRadians(vehicle.lat)).coerceAtLeast(0.1)
  val scale = 0.22 // 200 m ≈ 44 px ahead

  val out = ArrayList<Int>(36)
  // Always anchor path start at the vehicle position (0, 0)
  out.add(0)
  out.add(0)
  var lastX = 0
  var lastY = 0
  for (i in nearestIdx..routePoints.lastIndex) {
    val pt = routePoints[i]
    val eastM = (pt.lon - vehicle.lon) * 111_320.0 * cosLat
    val northM = (pt.lat - vehicle.lat) * 111_320.0
    // Rotate world (east, north) into vehicle heading-up (screen right, screen down)
    val forwardM = eastM * sinH + northM * cosH
    val rightM = eastM * cosH - northM * sinH
    if (forwardM < -12.0 && out.size >= 4) continue
    val px = (rightM * scale).roundToInt().coerceIn(-42, 42)
    val py = (-forwardM * scale).roundToInt().coerceIn(-42, 42)
    if (px == lastX && py == lastY) continue
    out.add(px)
    out.add(py)
    lastX = px
    lastY = py
    if (out.size >= 36 || forwardM > 220.0) break
  }
  return out
}

