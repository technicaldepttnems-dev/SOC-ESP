package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.example.map.GeoPoint
import com.example.map.MapLayerMode
import com.example.map.MapSearchRepository
import com.example.map.MapTileRepository
import com.example.map.PlaceSearchResult
import com.example.map.RouteResult
import com.example.map.RouteStep
import com.example.map.TileKey
import com.example.map.VectorCacheStats
import com.example.map.VectorDownloadProgress
import com.example.map.VectorMapRepository
import com.example.map.VectorTileData
import com.example.map.WebMercator
import com.example.model.EspConnectionState
import com.example.model.GofaIcons
import com.example.model.GofaSimBadge
import com.example.model.ManeuverType
import com.example.ui.components.CockpitCard
import com.example.ui.components.EspQuickControlsRow
import com.example.ui.components.GofaVectorSign
import com.example.ui.components.GoogleMapsNavBar
import com.example.ui.components.InteractiveMapCanvas
import com.example.ui.components.MapSearchCard
import com.example.ui.components.OfflineVectorMapCard
import com.example.ui.components.RouteStepsList
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatArrivalClock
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

/**
 * Clean pre-SD baseline Map screen rebuilt from scratch around Offline 2.5D Vector Maps.
 * - Default mode: crisp offline 2.5D Vector (roads, Vietnamese street names, rivers, parks & extruded buildings).
 * - Optional Satellite / 2D fallback tiles for areas without vector cache yet.
 * - Destination search + Google Maps auto-link + automatic off-route rerouting (>35m).
 * - Pure-BLE ESP32 turn-by-turn arrow & mini route curve sync (zero SD card, zero Wi-Fi Live).
 * - Existing Google Maps notification sync & GOFA speed/camera alerts remain untouched.
 */
@Composable
fun MapPreviewScreen(viewModel: MainViewModel) {
  val context = LocalContext.current
  val gps by viewModel.gpsTelemetry.collectAsStateWithLifecycle()
  val hud by viewModel.hudState.collectAsStateWithLifecycle()
  val bleState by viewModel.bleConnectionState.collectAsStateWithLifecycle()
  val espMapMode by viewModel.espMapMode.collectAsStateWithLifecycle()
  val bleConnected = bleState is EspConnectionState.Connected
  val scope = rememberCoroutineScope()
  val focusManager = LocalFocusManager.current

  // Default directly to Offline 2.5D Vector mode!
  var vector25dMode by remember { mutableStateOf(true) }
  var fallbackLayer by remember { mutableStateOf(MapLayerMode.STREET) }
  var headingUp by remember { mutableStateOf(true) }
  var espOverlayOn by remember { mutableStateOf(true) }
  var zoom by remember { mutableIntStateOf(16) }
  var followVehicle by remember { mutableStateOf(true) }
  var syncRouteToEsp by remember { mutableStateOf(false) }

  var vectorData by remember { mutableStateOf(VectorTileData()) }
  var vectorStats by remember { mutableStateOf(VectorCacheStats()) }
  var vectorDownloadProgress by remember { mutableStateOf(VectorDownloadProgress()) }
  var vectorDownloadNote by remember { mutableStateOf<String?>(null) }
  var vectorDownloadJob by remember { mutableStateOf<Job?>(null) }
  var vectorLoading by remember { mutableStateOf(false) }

  var centerPoint by remember { mutableStateOf(DEFAULT_CENTER) }
  var vehiclePoint by remember { mutableStateOf(DEFAULT_CENTER) }
  var vehicleHeading by remember { mutableFloatStateOf(20f) }
  var simSpeedKmh by remember { mutableIntStateOf(0) }
  var isSimulating by remember { mutableStateOf(false) }
  var gpsBootstrapped by remember { mutableStateOf(false) }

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
  var autoLinkGoogleMaps by remember { mutableStateOf(false) }

  var canvasSize by remember { mutableStateOf(IntSize(640, 480)) }
  val tileBitmaps = remember { mutableStateMapOf<TileKey, Bitmap>() }

  LaunchedEffect(Unit) {
    MapTileRepository.purgeStaleCartoCacheIfNeeded(context)
    vectorStats = VectorMapRepository.getCacheStats(context)
  }

  // Offline-first 2.5D vector loader (reads local disk instantly, fetches once if missing)
  val vectorCell = remember(centerPoint) { VectorMapRepository.cellCoords(centerPoint) }
  LaunchedEffect(vector25dMode, vectorCell, vectorStats.cellCount) {
    val cached = VectorMapRepository.loadCachedAround(context, centerPoint, ringRadius = 1)
    if (!cached.isEmpty) {
      vectorData = cached
    }
    if (vector25dMode && cached.isEmpty) {
      vectorLoading = true
      val loaded = VectorMapRepository.fetchAround(context, centerPoint, ringRadius = 1)
      vectorLoading = false
      if (!loaded.isEmpty) {
        vectorData = loaded
        vectorStats = VectorMapRepository.getCacheStats(context)
      }
    }
  }

  // Fallback raster tiles (used smoothly when viewing 2D/Satellite OR while vector cell is still empty)
  val needRasterTiles = !vector25dMode || vectorData.isEmpty
  val centerTileFrac = WebMercator.latLonToTileFrac(centerPoint.lat, centerPoint.lon, zoom)
  val tileRadiusX = remember(canvasSize.width, headingUp) {
    val mult = if (headingUp) 1.42 else 1.0
    val span = canvasSize.width.coerceAtLeast(320) * mult
    ceil(span / (2.0 * WebMercator.TILE_SIZE)).toInt().coerceIn(1, 3) + 1
  }
  val tileRadiusY = remember(canvasSize.height, headingUp) {
    val mult = if (headingUp) 1.42 else 1.0
    val span = canvasSize.height.coerceAtLeast(240) * mult
    ceil(span / (2.0 * WebMercator.TILE_SIZE)).toInt().coerceIn(1, 3) + 1
  }

  LaunchedEffect(
    needRasterTiles,
    fallbackLayer,
    zoom,
    floor(centerTileFrac.first).toInt(),
    floor(centerTileFrac.second).toInt(),
    tileRadiusX,
    tileRadiusY,
  ) {
    if (!needRasterTiles) return@LaunchedEffect
    val cx = floor(centerTileFrac.first).toInt()
    val cy = floor(centerTileFrac.second).toInt()
    val maxIdx = (1 shl zoom) - 1
    val keys = ArrayList<Pair<Int, TileKey>>()
    for (dy in -tileRadiusY..tileRadiusY) {
      val ty = cy + dy
      if (ty < 0 || ty > maxIdx) continue
      for (dx in -tileRadiusX..tileRadiusX) {
        val rawX = cx + dx
        val tx = ((rawX % (maxIdx + 1)) + (maxIdx + 1)) % (maxIdx + 1)
        keys.add((dx * dx + dy * dy) to TileKey(fallbackLayer, zoom, tx, ty))
      }
    }
    keys.sortBy { it.first }
    for ((_, key) in keys) {
      if (tileBitmaps.containsKey(key)) continue
      MapTileRepository.getCached(key)?.let {
        tileBitmaps[key] = it
        continue
      }
      launch {
        MapTileRepository.fetchTile(context, key)?.let { tileBitmaps[key] = it }
      }
    }
  }

  // Stream pure-BLE turn-by-turn arrow + Vietnamese street + mini route curve to ESP32 REPINAV
  LaunchedEffect(syncRouteToEsp, activeRoute, isSimulating) {
    if (!syncRouteToEsp || activeRoute == null) return@LaunchedEffect
    while (syncRouteToEsp && activeRoute != null) {
      val route = activeRoute ?: break
      val stepInfo = pickUpcomingStep(route.steps, vehiclePoint, destinationLabel)
      val miniPath = buildEspMiniPath(route.points, vehiclePoint, vehicleHeading)
      val kmLeft = route.distanceMeters / 1000.0
      val remainText = if (kmLeft >= 1.0) {
        String.format(Locale.US, "%.1f km", kmLeft)
      } else {
        "${route.distanceMeters.roundToInt()} m"
      }
      val etaText = formatArrivalClock(route.durationSeconds)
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
      )
      delay(if (isSimulating) 550L else 950L)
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
        searchError = "Không tìm thấy địa điểm khớp — bấm nút Google Maps để mở trực tiếp."
      }
    }
  }

  fun requestRoute(from: GeoPoint, to: GeoPoint, reason: String, isReroute: Boolean = false) {
    isRouting = true
    routeStatus = reason
    if (isReroute) lastAutoRerouteMs = System.currentTimeMillis()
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
        val distLabel = if (km >= 1.0) String.format(Locale.US, "%.1f km", km) else "${result.distanceMeters.roundToInt()} m"
        val min = (result.durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
        routeStatus = if (isReroute) {
          "Đã tự chỉnh tuyến mới (lần $rerouteCount): $distLabel • ~$min phút"
        } else {
          "Lộ trình 2.5D: $distLabel • ~$min phút (chạm bản đồ để đổi điểm đến)"
        }
      } else {
        routeStatus = "Chưa tải được tuyến đường — kiểm tra mạng hoặc mở Google Maps"
      }
    }
  }

  // Bootstrap once from real GPS or demo route Nguyễn Huệ -> Bến Thành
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
    if (gpsBootstrapped) {
      val nearby = WebMercator.offsetMeters(start, northMeters = 650.0, eastMeters = 450.0)
      destination = nearby
      requestRoute(start, nearby, "Đang tính lộ trình từ GPS...")
    } else {
      requestRoute(start, DEFAULT_DEST, "Đang tải lộ trình mẫu...")
    }
  }

  // Live phone GPS tracking + automatic off-route rerouting (>35m, 8s cooldown)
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
              reason = "Lệch tuyến ${offDist.roundToInt()}m → đang tự chỉnh lại tuyến...",
              isReroute = true,
            )
          }
        } else {
          offRouteCount = 0
        }
      }
    }
  }

  // Smooth simulated drive along the active route + automatic off-route rerouting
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
      val newPos = GeoPoint(
        lat = p1.lat + (p2.lat - p1.lat) * nextProgress,
        lon = p1.lon + (p2.lon - p1.lon) * nextProgress,
      )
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
            reason = "Lệch ${offDist.roundToInt()}m → đang tự chỉnh lại tuyến...",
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
              text = "Vector Offline 2.5D",
              style = MaterialTheme.typography.headlineSmall,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = "Tải bản đồ Vector 2.5D trong APK • Liên kết Google Maps & BLE REPINAV",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusPill(
            text = if (vectorStats.cellCount > 0) "${vectorStats.cellCount} vùng offline" else "Chưa tải vùng",
            color = if (vectorStats.cellCount > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            backgroundColor = if (vectorStats.cellCount > 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
            contentDesc = "Trạng thái dữ liệu bản đồ vector 2.5D offline",
          )
        }
      }

      // Destination Search & Google Maps Auto-Link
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
            followVehicle = true
            centerPoint = item.point
            vector25dMode = true
            headingUp = true
            if (zoom < 15) zoom = 16
            requestRoute(vehiclePoint, item.point, "Đang lấy đường đi đến ${item.name}...")
            if (autoLinkGoogleMaps) {
              launchGoogleMapsNavigation(context, item.point, item.name)
            }
          },
          onFetchRouteFromInput = {
            focusManager.clearFocus()
            val raw = searchQuery.trim()
            if (raw.isEmpty() && destination != null) {
              vector25dMode = true
              headingUp = true
              if (zoom < 15) zoom = 16
              requestRoute(vehiclePoint, destination!!, "Đang tính lại đường đi đến ${destinationLabel ?: "điểm đến"}...")
              if (autoLinkGoogleMaps) {
                launchGoogleMapsNavigation(context, destination, destinationLabel)
              }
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
                  followVehicle = true
                  centerPoint = target.point
                  vector25dMode = true
                  headingUp = true
                  if (zoom < 15) zoom = 16
                  requestRoute(vehiclePoint, target.point, "Đang lấy đường đi đến ${target.name}...")
                  if (autoLinkGoogleMaps) {
                    launchGoogleMapsNavigation(context, target.point, target.name)
                  }
                } else {
                  searchError = "Không lấy được tọa độ — bấm Google Maps để mở trực tiếp."
                }
              }
            }
          },
          onOpenGoogleMapsNav = {
            focusManager.clearFocus()
            val raw = searchQuery.trim()
            val currentDest = destination
            if (currentDest != null && (raw.isEmpty() || raw.equals(destinationLabel, ignoreCase = true))) {
              launchGoogleMapsNavigation(context, currentDest, destinationLabel)
            } else if (raw.length >= 2) {
              scope.launch {
                val found = MapSearchRepository.searchPlaces(raw, vehiclePoint)
                if (found.isNotEmpty()) {
                  val target = found.first()
                  destination = target.point
                  destinationLabel = target.name
                  vector25dMode = true
                  headingUp = true
                  requestRoute(vehiclePoint, target.point, "Đang vẽ tuyến đến ${target.name}...")
                  launchGoogleMapsNavigation(context, target.point, target.name)
                } else {
                  launchGoogleMapsNavigation(context, null, raw)
                }
              }
            }
          },
          autoLinkGoogleMaps = autoLinkGoogleMaps,
          onToggleAutoLinkGoogleMaps = { autoLinkGoogleMaps = it },
          onClearQuery = {
            searchJob?.cancel()
            searchQuery = ""
            searchResults = emptyList()
            searchError = null
          },
        )
      }

      // Main Interactive Offline 2.5D Vector Canvas
      item {
        val aspectMod = if (espOverlayOn) Modifier.aspectRatio(4f / 3f) else Modifier.height(380.dp)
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
              layerMode = fallbackLayer,
              is3DMode = vector25dMode,
              pitchDeg = if (vector25dMode) 50f else 0f,
              headingUp = headingUp,
              showBuildings3D = vector25dMode,
              centerPoint = centerPoint,
              vehiclePoint = vehiclePoint,
              vehicleHeading = vehicleHeading,
              isMoving = (if (isSimulating) simSpeedKmh else hud.speedValue) >= 3,
              zoom = zoom,
              destination = destination,
              activeRoute = activeRoute,
              tileBitmaps = tileBitmaps,
              buildings = if (vector25dMode) vectorData.buildings else emptyList(),
              vectorMode25D = vector25dMode,
              vectorData = if (vector25dMode) vectorData else null,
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
                requestRoute(vehiclePoint, tapped, "Đang tính lộ trình mới...")
              },
            )

            // Live routing / vector loading badge
            if (isRouting || vectorLoading) {
              Surface(
                shape = RoundedCornerShape(50),
                color = if (isRouting) Color(0xDD0369A1) else Color(0xCC0F172A),
                modifier = Modifier
                  .align(Alignment.TopCenter)
                  .padding(top = 8.dp)
                  .testTag("map_tile_status_pill"),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                  Text(
                    text = if (isRouting) "Đang tự chỉnh tuyến..." else "Đang tải Vector 2.5D...",
                    fontSize = 10.sp,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                  )
                }
              }
            }

            // Live GOFA + Google Maps HUD overlay
            if (espOverlayOn) {
              val displaySpeed = if (isSimulating) simSpeedKmh else hud.speedValue
              val displayLimit = hud.speedLimit
              val overSpeed = displayLimit > 0 && displaySpeed > displayLimit
              val limitIconId = GofaIcons.speedIcon(displayLimit)

              val liveCameras = remember(hud.leftCameras, hud.camIcon, hud.cameraDistanceMeters) {
                if (hud.leftCameras.isNotEmpty()) hud.leftCameras.take(2)
                else if (hud.camIcon >= 0) listOf(GofaSimBadge(hud.camIcon, hud.cameraDistanceMeters))
                else emptyList()
              }
              val liveSigns = remember(hud.rightSigns, hud.signIcon, hud.signDistanceMeters) {
                if (hud.rightSigns.isNotEmpty()) hud.rightSigns.take(3)
                else if (hud.signIcon >= 0) listOf(GofaSimBadge(hud.signIcon, hud.signDistanceMeters))
                else emptyList()
              }

              // Top-left: GOFA speed limit sign
              if (limitIconId >= 0) {
                Box(modifier = Modifier.align(Alignment.TopStart).padding(10.dp)) {
                  GofaVectorSign(id = limitIconId, size = 68.dp)
                }
              } else {
                Surface(
                  shape = RoundedCornerShape(50),
                  color = Color(0xCC0F172A),
                  border = BorderStroke(2.dp, Color(0x99FFFFFF)),
                  modifier = Modifier.align(Alignment.TopStart).padding(10.dp).size(48.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Text("--", fontFamily = SpaceGroteskFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
                  }
                }
              }

              // Top-right: Live speed badge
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

              // Bottom-left: GOFA cameras
              if (liveCameras.isNotEmpty()) {
                Column(
                  modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 64.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  liveCameras.forEach { badge ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                      GofaVectorSign(id = badge.iconId, size = 38.dp)
                      if (badge.distanceMeters > 0) {
                        Surface(shape = RoundedCornerShape(6.dp), color = Color(0xDD0F172A)) {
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

              // Right-center: GOFA warning signs
              if (liveSigns.isNotEmpty()) {
                Column(
                  modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp, top = 12.dp, bottom = 52.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  liveSigns.forEach { badge ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                      GofaVectorSign(id = badge.iconId, size = 36.dp)
                      if (badge.distanceMeters > 0) {
                        Surface(shape = RoundedCornerShape(6.dp), color = Color(0xDD0F172A)) {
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

              val upcomingStep = remember(activeRoute, vehiclePoint, destinationLabel, hud.maneuver, hud.distanceValue, hud.distanceUnit, hud.streetLabel) {
                val r = activeRoute
                if (r != null) {
                  pickUpcomingStep(r.steps, vehiclePoint, destinationLabel)
                } else {
                  val hudMeters = if (hud.distanceUnit.equals("km", ignoreCase = true)) hud.distanceValue * 1000 else hud.distanceValue
                  UpcomingStepInfo(hud.maneuver, hudMeters, hud.streetLabel)
                }
              }
              val barEtaText = remember(activeRoute, hud.etaText) {
                val r = activeRoute
                if (r != null) formatArrivalClock(r.durationSeconds) else hud.etaText
              }
              GoogleMapsNavBar(
                maneuver = upcomingStep.maneuver,
                distanceMeters = upcomingStep.distMeters,
                streetText = upcomingStep.streetVn,
                etaClockText = barEtaText,
                modifier = Modifier.align(Alignment.BottomCenter),
              )
            }

            // Attribution chip
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = Color.Black.copy(alpha = 0.52f),
              modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 6.dp, bottom = if (espOverlayOn) 60.dp else 6.dp),
            ) {
              Text(
                text = if (vector25dMode) "© OpenStreetMap Vector" else "© Esri / OSM",
                fontSize = 9.sp,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
              )
            }
          }
        }
      }

      // Clean Mode Selector: Vector 2.5D (default) | Vệ tinh | Hướng Bắc / Xoay theo xe
      item {
        CockpitCard {
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
              selected = vector25dMode,
              onClick = {
                vector25dMode = true
                if (zoom < 15) zoom = 16
              },
              shape = SegmentedButtonDefaults.itemShape(0, 2),
              icon = { Icon(Icons.Rounded.LocationCity, contentDescription = null, modifier = Modifier.size(16.dp)) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("map_layer_vec25d"),
            ) {
              Text("Vector 2.5D", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SegmentedButton(
              selected = !vector25dMode && fallbackLayer == MapLayerMode.SATELLITE,
              onClick = {
                vector25dMode = false
                fallbackLayer = MapLayerMode.SATELLITE
              },
              shape = SegmentedButtonDefaults.itemShape(1, 2),
              icon = { Icon(Icons.Rounded.SatelliteAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("map_layer_sat"),
            ) {
              Text("Vệ tinh", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }

          Spacer(Modifier.height(10.dp))
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf(true to "Xoay theo xe", false to "Hướng Bắc").forEachIndexed { idx, (hUp, label) ->
              SegmentedButton(
                selected = headingUp == hUp,
                onClick = { headingUp = hUp },
                shape = SegmentedButtonDefaults.itemShape(idx, 2),
                icon = { Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(16.dp)) },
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
              Text(if (espOverlayOn) "Khung HUD" else "Khung rộng", maxLines = 1)
            }
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceContainer,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                  onClick = { zoom = (zoom - 1).coerceAtLeast(13) },
                  enabled = zoom > 13,
                  modifier = Modifier.testTag("map_zoom_out"),
                ) {
                  Icon(Icons.Rounded.Remove, contentDescription = "Thu nhỏ")
                }
                Text("Z$zoom", fontFamily = JetBrainsMonoFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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

      // Navigation Simulation, Auto-Reroute Test & Pure-BLE ESP32 Route Sync
      item {
        CockpitCard {
          SectionHeader(title = "Dẫn đường 2.5D & Tự chỉnh lại tuyến", icon = Icons.Rounded.AltRoute)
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
                  requestRoute(vehiclePoint, destination!!, "Đang tính lộ trình...")
                }
                followVehicle = true
                if (!isSimulating) {
                  vector25dMode = true
                  headingUp = true
                  if (zoom < 15) zoom = 16
                }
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
                requestRoute(deviated, targetDest, "Đã lệch tuyến ~100m → đang tự chỉnh lại tuyến...", isReroute = true)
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
                routeStatus = "Chạm bất kỳ điểm nào trên bản đồ để tạo tuyến mới"
              },
              modifier = Modifier.heightIn(min = 48.dp).testTag("map_clear_route_btn"),
            ) {
              Icon(Icons.Rounded.Close, contentDescription = "Xóa lộ trình", modifier = Modifier.size(18.dp))
            }
          }

          // Pure-BLE sync to ESP32 REPINAV (turn arrows, Vietnamese street name & mini route curve)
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
                  text = "Gửi mũi tên & đường mini sang ESP32 (BLE)",
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = if (syncRouteToEsp) "Đang gửi chỉ đường BLE sang REPINAV (song song GOFA)" else "Chỉ dùng Bluetooth — không cần thẻ SD hay Wi-Fi",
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

          Spacer(Modifier.height(8.dp))
          EspQuickControlsRow(
            espMapMode = espMapMode,
            bleConnected = bleConnected,
            onToggleMapRepinav = viewModel::toggleEspMapRepinav,
            onConfirmResetEsp = viewModel::rebootEsp32,
            toggleTestTag = "map_toggle_repinav_classic_btn",
            resetTestTag = "map_reset_esp_btn",
          )

          activeRoute?.let { route ->
            RouteStepsList(steps = route.steps)
          }
        }
      }

      // Offline 2.5D Vector Map Downloader Card (main offline storage manager)
      item {
        OfflineVectorMapCard(
          cacheStats = vectorStats,
          progress = vectorDownloadProgress,
          statusNote = vectorDownloadNote,
          isVector25dActive = vector25dMode,
          onEnableVector25d = {
            vector25dMode = true
            if (zoom < 15) zoom = 16
          },
          onDownloadPreset = { preset ->
            vectorDownloadJob?.cancel()
            vectorDownloadNote = null
            preset.center?.let { target ->
              followVehicle = false
              centerPoint = target
              if (zoom < 15) zoom = 16
            }
            vectorDownloadJob = scope.launch {
              try {
                val res = VectorMapRepository.downloadPreset(
                  context = context,
                  preset = preset,
                  centerFallback = centerPoint,
                ) { prog ->
                  vectorDownloadProgress = prog
                }
                vectorStats = VectorMapRepository.getCacheStats(context)
                vectorData = VectorMapRepository.loadCachedAround(context, centerPoint, ringRadius = 1)
                vectorDownloadNote = "Đã tải xong ${res.label}: ${res.done - res.failed}/${res.total} vùng (${res.skipped} có sẵn, ${res.failed} lỗi)."
              } catch (_: CancellationException) {
                vectorDownloadProgress = VectorDownloadProgress(active = false)
                vectorStats = VectorMapRepository.getCacheStats(context)
                vectorDownloadNote = "Đã hủy tải bản đồ Vector 2.5D."
              }
            }
          },
          onCancelDownload = { vectorDownloadJob?.cancel() },
          onClearCache = {
            scope.launch {
              VectorMapRepository.clearCache(context)
              vectorData = VectorTileData()
              vectorStats = VectorCacheStats()
              vectorDownloadNote = "Đã xóa dữ liệu Vector 2.5D offline."
            }
          },
        )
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
  if (steps.isEmpty()) return UpcomingStepInfo(ManeuverType.STRAIGHT, 0, destLabel ?: "")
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
  val scale = 0.22

  val out = ArrayList<Int>(40)
  var lastX = Int.MIN_VALUE
  var lastY = Int.MIN_VALUE

  val startBackIdx = (nearestIdx - 5).coerceAtLeast(0)
  for (i in startBackIdx until nearestIdx) {
    val pt = routePoints[i]
    val eastM = (pt.lon - vehicle.lon) * 111_320.0 * cosLat
    val northM = (pt.lat - vehicle.lat) * 111_320.0
    val forwardM = eastM * sinH + northM * cosH
    val rightM = eastM * cosH - northM * sinH
    if (forwardM < -140.0 || forwardM > 4.0) continue
    val px = (rightM * scale).roundToInt().coerceIn(-48, 48)
    val py = (-forwardM * scale).roundToInt().coerceIn(-48, 48)
    if (px == lastX && py == lastY) continue
    out.add(px)
    out.add(py)
    lastX = px
    lastY = py
    if (out.size >= 10) break
  }

  if (!(lastX == 0 && lastY == 0)) {
    out.add(0)
    out.add(0)
    lastX = 0
    lastY = 0
  }

  for (i in nearestIdx..routePoints.lastIndex) {
    val pt = routePoints[i]
    val eastM = (pt.lon - vehicle.lon) * 111_320.0 * cosLat
    val northM = (pt.lat - vehicle.lat) * 111_320.0
    val forwardM = eastM * sinH + northM * cosH
    val rightM = eastM * cosH - northM * sinH
    if (forwardM < -6.0) continue
    val px = (rightM * scale).roundToInt().coerceIn(-48, 48)
    val py = (-forwardM * scale).roundToInt().coerceIn(-48, 48)
    if (px == lastX && py == lastY) continue
    out.add(px)
    out.add(py)
    lastX = px
    lastY = py
    if (out.size >= 40 || forwardM > 220.0) break
  }
  return out
}

/**
 * Opens Google Maps turn-by-turn navigation directly (Google Maps auto-selects the fastest route
 * and reroutes off-course), with a browser fallback if the app is absent.
 * Existing NavNotificationListener keeps syncing Google Maps' arrows & distances to ESP32 + HUD.
 */
private fun launchGoogleMapsNavigation(
  context: Context,
  destination: GeoPoint?,
  label: String?,
) {
  val query = if (destination != null) {
    String.format(Locale.US, "%.6f,%.6f", destination.lat, destination.lon)
  } else {
    label?.trim().orEmpty()
  }
  if (query.isBlank()) return

  val encodedQuery = Uri.encode(query)
  val navIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encodedQuery&mode=d")).apply {
    setPackage("com.google.android.apps.maps")
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  }
  val launchedNative = runCatching {
    context.startActivity(navIntent)
    true
  }.getOrDefault(false)

  if (!launchedNative) {
    val webUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encodedQuery&travelmode=driving")
    runCatching {
      context.startActivity(Intent(Intent.ACTION_VIEW, webUri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }
  }
}
