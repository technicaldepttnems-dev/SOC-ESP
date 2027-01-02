package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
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
import com.example.map.DEFAULT_MAP_CENTER
import com.example.map.GeoPoint
import com.example.map.MapLayerMode
import com.example.map.MapSearchRepository
import com.example.map.MapTileRepository
import com.example.map.PlaceSearchResult
import com.example.map.TileKey
import com.example.map.VectorMapRepository
import com.example.map.VectorTileData
import com.example.map.WebMercator
import com.example.model.EspConnectionState
import com.example.model.GofaIcons
import com.example.ui.components.CockpitCard
import com.example.ui.components.DarkCompactSpeedChip
import com.example.ui.components.DarkMapTurnBottomPill
import com.example.ui.components.EspQuickControlsRow
import com.example.ui.components.GofaVectorSign
import com.example.ui.components.InteractiveMapCanvas
import com.example.ui.components.MapSearchCard
import com.example.ui.components.RepinavMapLeftCameras
import com.example.ui.components.RepinavMapRightColumn
import com.example.ui.components.RepinavMapStatusDot
import com.example.ui.components.RouteStepsList
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatCompactDurationVi
import com.example.ui.components.formatGoogleNavDistance
import com.example.ui.components.resolveMapCameras
import com.example.ui.components.resolveMapRightSigns
import com.example.model.RepinavBgMode
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.SpaceGroteskFont
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Clean pre-SD baseline Map screen rebuilt from scratch around Offline 2.5D Vector Maps.
 * - Default mode: crisp offline 2.5D Vector (roads, Vietnamese street names, rivers, parks & extruded buildings).
 * - Optional Satellite / 2D fallback tiles for areas without vector cache yet.
 * - Destination search + Google Maps auto-link + automatic off-route rerouting (>35m).
 * - Process-scoped navigation & GPS simulation hosted inside HudRuntime so it keeps running
 *   seamlessly even when the screen turns off or the user switches tabs/apps.
 * - Pure-BLE ESP32 turn-by-turn arrow & mini route curve sync (zero SD card, zero Wi-Fi Live).
 * - Existing Google Maps notification sync & GOFA speed/camera alerts remain untouched.
 */
@Composable
fun MapPreviewScreen(viewModel: MainViewModel) {
  val context = LocalContext.current
  val gps by viewModel.gpsTelemetry.collectAsStateWithLifecycle()
  val hud by viewModel.hudState.collectAsStateWithLifecycle()
  val nav by viewModel.mapNavState.collectAsStateWithLifecycle()
  val bleState by viewModel.bleConnectionState.collectAsStateWithLifecycle()
  val espMapMode by viewModel.espMapMode.collectAsStateWithLifecycle()
  val bleConnected = bleState is EspConnectionState.Connected
  val scope = rememberCoroutineScope()
  val focusManager = LocalFocusManager.current

  // Default directly to Satellite imagery with smooth pinch & button zoom (Z12..Z21)
  var vector25dMode by remember { mutableStateOf(false) }
  var fallbackLayer by remember { mutableStateOf(MapLayerMode.SATELLITE) }
  var headingUp by remember { mutableStateOf(true) }
  var espOverlayOn by remember { mutableStateOf(true) }
  var zoom by remember { mutableStateOf(18) }
  var followVehicle by remember { mutableStateOf(true) }

  var vectorData by remember { mutableStateOf(VectorTileData()) }
  var vectorLoading by remember { mutableStateOf(false) }

  // Read live navigation & simulation state from process-scoped HudRuntime (persists with screen OFF)
  val vehiclePoint = nav.vehiclePoint
  val vehicleHeading = nav.vehicleHeading
  val destination = nav.destination
  val destinationLabel = nav.destinationLabel
  val activeRoute = nav.activeRoute
  val routeProgress = nav.routeProgress
  val routeStatus = nav.routeStatus
  val isRouting = nav.isRouting
  val isSimulating = nav.isSimulating
  val pendingStartSim = nav.pendingStartSim
  val simSpeedKmh = nav.simSpeedKmh
  val simOffRouteHold = nav.simOffRouteHold
  val syncRouteToEsp = nav.syncRouteToEsp

  var centerPoint by remember { mutableStateOf(nav.vehiclePoint.takeIf { it != DEFAULT_MAP_CENTER } ?: DEFAULT_MAP_CENTER) }

  // Single unified speed calculation used identically by simulation and real GPS
  val effectiveSpeedKmh = if (isSimulating) {
    simSpeedKmh
  } else if (hud.speedValue > 0) {
    hud.speedValue
  } else {
    gps.speedKmh.roundToInt()
  }

  var searchQuery by remember { mutableStateOf("") }
  var searchResults by remember { mutableStateOf<List<PlaceSearchResult>>(emptyList()) }
  var isSearching by remember { mutableStateOf(false) }
  var searchError by remember { mutableStateOf<String?>(null) }
  var searchJob by remember { mutableStateOf<Job?>(null) }
  var autoLinkGoogleMaps by remember { mutableStateOf(true) }

  var canvasSize by remember { mutableStateOf(IntSize(640, 480)) }
  val tileBitmaps = remember { mutableStateMapOf<TileKey, Bitmap>() }

  val mapLocationPermLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { result ->
    val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
      result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    if (granted) {
      viewModel.gpsEngine.start()
      followVehicle = true
    }
  }

  LaunchedEffect(Unit) {
    MapTileRepository.purgeStaleCartoCacheIfNeeded(context)
    val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (hasLoc) {
      viewModel.gpsEngine.start()
    } else {
      mapLocationPermLauncher.launch(
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
      )
    }
    viewModel.bootstrapMapNav()
    followVehicle = true
    centerPoint = nav.vehiclePoint
  }

  // Keep camera synced smoothly to user/simulated vehicle when following or on recenter/destination change
  LaunchedEffect(nav.recenterToken) {
    followVehicle = true
    centerPoint = nav.vehiclePoint
  }
  LaunchedEffect(nav.focus25dToken) {
    if (nav.focus25dToken > 0) {
      headingUp = true
    }
  }
  LaunchedEffect(gps.hasFix) {
    if (gps.hasFix && !isSimulating && followVehicle) {
      centerPoint = nav.vehiclePoint
    }
  }
  // Keep user's manual pan/zoom active while browsing & picking destinations (recenter via button or new route)
  LaunchedEffect(nav.vehiclePoint, followVehicle) {
    if (followVehicle) {
      centerPoint = nav.vehiclePoint
    }
  }

  // Always keep 2D vector road network fresh for ESP32 (even while APK shows Satellite!)
  val vehicleVectorCell = remember(vehiclePoint) { VectorMapRepository.cellCoords(vehiclePoint) }
  LaunchedEffect(vehicleVectorCell) {
    val cached = VectorMapRepository.loadCachedAround(context, vehiclePoint, ringRadius = 1)
    if (!cached.isEmpty) {
      if (vectorData.isEmpty || followVehicle) vectorData = cached
      viewModel.updateMapVectorRoads(cached.roads)
    } else {
      if (vector25dMode) vectorLoading = true
      val loaded = VectorMapRepository.fetchAround(context, vehiclePoint, ringRadius = 1)
      if (vector25dMode) vectorLoading = false
      if (!loaded.isEmpty) {
        if (vectorData.isEmpty || followVehicle) vectorData = loaded
        viewModel.updateMapVectorRoads(loaded.roads)
      }
    }
  }
  // When user pans far away on APK Vector 2D mode, load visible tiles locally without overwriting ESP32 vehicle roads
  val browseVectorCell = remember(centerPoint) { VectorMapRepository.cellCoords(centerPoint) }
  LaunchedEffect(vector25dMode, browseVectorCell) {
    if (!vector25dMode || browseVectorCell == vehicleVectorCell) return@LaunchedEffect
    val cached = VectorMapRepository.loadCachedAround(context, centerPoint, ringRadius = 1)
    if (!cached.isEmpty) {
      vectorData = cached
    } else {
      vectorLoading = true
      val loaded = VectorMapRepository.fetchAround(context, centerPoint, ringRadius = 1)
      vectorLoading = false
      if (!loaded.isEmpty) vectorData = loaded
    }
  }

  // Fallback raster tiles (cap satellite downloads at native Esri Z19; Z20/Z21 crop parent tiles crisply)
  val needRasterTiles = !vector25dMode || vectorData.isEmpty
  val fetchZoom = zoom.coerceAtMost(19)
  val centerTileFrac = WebMercator.latLonToTileFrac(centerPoint.lat, centerPoint.lon, fetchZoom)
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
  val fetchRadiusX = remember(tileRadiusX, zoom, fetchZoom) {
    val div = 1 shl (zoom - fetchZoom)
    ((tileRadiusX + div - 1) / div).coerceAtLeast(1)
  }
  val fetchRadiusY = remember(tileRadiusY, zoom, fetchZoom) {
    val div = 1 shl (zoom - fetchZoom)
    ((tileRadiusY + div - 1) / div).coerceAtLeast(1)
  }

  LaunchedEffect(
    needRasterTiles,
    fallbackLayer,
    fetchZoom,
    floor(centerTileFrac.first).toInt(),
    floor(centerTileFrac.second).toInt(),
    fetchRadiusX,
    fetchRadiusY,
  ) {
    if (!needRasterTiles) return@LaunchedEffect
    val cx = floor(centerTileFrac.first).toInt()
    val cy = floor(centerTileFrac.second).toInt()
    val maxIdx = (1 shl fetchZoom) - 1
    val keys = ArrayList<Pair<Int, TileKey>>()
    for (dy in -fetchRadiusY..fetchRadiusY) {
      val ty = cy + dy
      if (ty < 0 || ty > maxIdx) continue
      for (dx in -fetchRadiusX..fetchRadiusX) {
        val rawX = cx + dx
        val tx = ((rawX % (maxIdx + 1)) + (maxIdx + 1)) % (maxIdx + 1)
        keys.add((dx * dx + dy * dy) to TileKey(fallbackLayer, fetchZoom, tx, ty))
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
              text = if (vector25dMode) "Vector Offline 2D" else "Bản đồ Vệ tinh",
              style = MaterialTheme.typography.headlineSmall,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = "Kéo & thu phóng 2 ngón • Chạm bản đồ để chọn điểm đến",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusPill(
            text = if (vector25dMode) "Vector 2D" else "Vệ tinh",
            color = if (vector25dMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            backgroundColor = if (vector25dMode) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
            contentDesc = "Chế độ hiển thị bản đồ",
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
            searchQuery = item.name
            searchResults = emptyList()
            searchError = null
            followVehicle = true
            viewModel.selectMapDestination(item.point, item.name, anchorToUserGps = true)
          },
          onFetchRouteFromInput = {
            focusManager.clearFocus()
            val raw = searchQuery.trim()
            if (raw.isEmpty() && destination != null) {
              followVehicle = true
              viewModel.selectMapDestination(destination, destinationLabel ?: "điểm đến", anchorToUserGps = true)
            } else if (raw.length >= 2) {
              searchJob?.cancel()
              searchJob = scope.launch {
                isSearching = true
                searchError = null
                val found = MapSearchRepository.searchPlaces(raw, vehiclePoint)
                isSearching = false
                if (found.isNotEmpty()) {
                  val target = found.first()
                  searchResults = emptyList()
                  searchQuery = target.name
                  followVehicle = true
                  viewModel.selectMapDestination(target.point, target.name, anchorToUserGps = true)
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
                  followVehicle = true
                  viewModel.selectMapDestination(target.point, target.name, anchorToUserGps = true)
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
              is3DMode = false,
              pitchDeg = 0f,
              headingUp = headingUp,
              showBuildings3D = false,
              centerPoint = centerPoint,
              vehiclePoint = vehiclePoint,
              vehicleHeading = vehicleHeading,
              isMoving = effectiveSpeedKmh >= 3,
              zoom = zoom,
              destination = destination,
              activeRoute = activeRoute,
              tileBitmaps = tileBitmaps,
              buildings = emptyList(),
              vectorMode25D = vector25dMode,
              vectorData = if (vector25dMode) vectorData else null,
              darkNightMode = false,
              tileRadiusX = tileRadiusX,
              tileRadiusY = tileRadiusY,
              onSizeChanged = { canvasSize = it },
              onPan = { next ->
                followVehicle = false
                centerPoint = next
              },
              onZoomChange = { nextZoom ->
                zoom = nextZoom.coerceIn(12, 21)
              },
              onTapGround = { tapped ->
                val coordLabel = String.format(Locale.US, "%.4f, %.4f", tapped.lat, tapped.lon)
                searchQuery = coordLabel
                searchResults = emptyList()
                searchError = null
                viewModel.selectMapDestination(tapped, coordLabel, anchorToUserGps = true)
              },
            )

            // Prominent simulation / routing / vector loading badge (never confused with real GPS)
            if (isSimulating || isRouting || vectorLoading) {
              val badgeText = when {
                isSimulating && isRouting -> "Mô phỏng GPS • Đang chỉnh tuyến..."
                isSimulating -> "Mô phỏng GPS"
                isRouting -> "Đang tự chỉnh tuyến..."
                else -> "Đang tải Vector 2D..."
              }
              val badgeColor = when {
                isSimulating -> Color(0xE6D97706)
                isRouting -> Color(0xDD0369A1)
                else -> Color(0xCC0F172A)
              }
              Surface(
                shape = RoundedCornerShape(50),
                color = badgeColor,
                modifier = Modifier
                  .align(Alignment.TopCenter)
                  .padding(top = 10.dp)
                  .testTag("map_tile_status_pill"),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                  Text(
                    text = badgeText,
                    fontSize = 10.sp,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                  )
                }
              }
            }

            // Dark night-mode navigation overlay matching the user's video
            if (espOverlayOn) {
              val displaySpeed = effectiveSpeedKmh
              val displayLimit = hud.speedLimit
              val overSpeed = displayLimit > 0 && displaySpeed > displayLimit
              val limitIconId = GofaIcons.speedIcon(displayLimit)

              val effectiveCams = remember(hud.leftCameras, hud.camIcon, hud.cameraDistanceMeters, hud.roadSign) {
                resolveMapCameras(hud)
              }
              val effectiveRightSigns = remember(hud.rightSigns, hud.signIcon, hud.signDistanceMeters, hud.roadSign) {
                resolveMapRightSigns(hud)
              }

              val barManeuver = routeProgress?.upcomingManeuver ?: hud.maneuver
              val barDistMeters = routeProgress?.distanceToTurnMeters ?: if (hud.distanceUnit.equals("km", ignoreCase = true)) hud.distanceValue * 1000 else hud.distanceValue
              val barDistText = routeProgress?.distanceToTurnMeters?.let { formatGoogleNavDistance(it) } ?: hud.formattedDistanceVi()
              val barStreetText = routeProgress?.upcomingStreetVn ?: hud.streetLabel

              // Top-left: GOFA connection status dot + EXTRA-LARGE 78dp speed-limit sign + speed chip + REPINAV-style cameras
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                  .align(Alignment.TopStart)
                  .padding(start = 10.dp, top = 6.dp),
              ) {
                RepinavMapStatusDot(connected = bleConnected, dotSize = 10.dp, haloPadding = 2.5.dp)
                if (limitIconId >= 0) {
                  GofaVectorSign(id = limitIconId, size = 78.dp)
                }
                DarkCompactSpeedChip(
                  speedKmh = displaySpeed,
                  overSpeed = overSpeed,
                  lightMode = hud.repinavBg != RepinavBgMode.CYAN_DARK,
                  bgMode = hud.repinavBg,
                )
                if (effectiveCams.isNotEmpty()) {
                  Spacer(Modifier.height(2.dp))
                  RepinavMapLeftCameras(
                    cameras = effectiveCams,
                    singleIconSize = 44.dp,
                    dualIconSize = 33.dp,
                    singleFontSize = 10.sp,
                    dualFontSize = 8.sp,
                  )
                }
              }

              // Top-right: REPINAV-style borderless non-camera warning signs with colored distance capsules
              RepinavMapRightColumn(
                signs = effectiveRightSigns,
                compact = false,
                modifier = Modifier
                  .align(Alignment.TopEnd)
                  .padding(end = 10.dp, top = 10.dp),
              )

              // Bottom: sleek rounded turn pill synced with REPINAV bg ("↱  1,7 km  Rẽ phải  Lê Lợi")
              DarkMapTurnBottomPill(
                maneuver = barManeuver,
                distanceMeters = barDistMeters,
                distanceText = barDistText,
                streetText = barStreetText,
                onClose = if (isSimulating || pendingStartSim) { { viewModel.stopMapSimulation() } } else null,
                compact = false,
                lightMode = hud.repinavBg != RepinavBgMode.CYAN_DARK,
                bgMode = hud.repinavBg,
                modifier = Modifier
                  .align(Alignment.BottomCenter)
                  .padding(horizontal = 10.dp, vertical = 10.dp),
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
              },
              shape = SegmentedButtonDefaults.itemShape(0, 2),
              icon = { Icon(Icons.Rounded.LocationCity, contentDescription = null, modifier = Modifier.size(16.dp)) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("map_layer_vec25d"),
            ) {
              Text("Vector 2D", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                  onClick = { zoom = (zoom - 1).coerceIn(12, 21) },
                  enabled = zoom > 12,
                  modifier = Modifier.testTag("map_zoom_out_btn"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Thu nhỏ bản đồ",
                  )
                }
                Text(
                  text = "Z$zoom",
                  fontFamily = JetBrainsMonoFont,
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp,
                  color = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.padding(horizontal = 4.dp),
                )
                IconButton(
                  onClick = { zoom = (zoom + 1).coerceIn(12, 21) },
                  enabled = zoom < 21,
                  modifier = Modifier.testTag("map_zoom_in_btn"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Phóng to bản đồ",
                  )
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
          val liveStatusLine = if (routeProgress != null && !isRouting && !simOffRouteHold) {
            if (routeProgress.hasArrived) {
              "Đã đến ${destinationLabel ?: "điểm đến"}! Bấm Chạy thử để đi lại."
            } else {
              val mins = (routeProgress.remainingDurationSeconds / 60.0).roundToInt().coerceAtLeast(1)
              val prefix = if (isSimulating) "Mô phỏng GPS ($effectiveSpeedKmh km/h)" else "Còn lại"
              "$prefix: ${routeProgress.remainingText} • ~$mins phút • Đến lúc ${routeProgress.etaClockText}"
            }
          } else {
            routeStatus
          }
          Text(
            text = liveStatusLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (isSimulating) {
            Spacer(Modifier.height(2.dp))
            Text(
              text = "Đang chạy nền — tắt màn hình hoặc chuyển tab vẫn mô phỏng bình thường.",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = {
                followVehicle = true
                if (!isSimulating) {
                  headingUp = true
                }
                viewModel.toggleMapSimulation()
              },
              enabled = activeRoute != null || destination != null || isRouting,
              colors = ButtonDefaults.buttonColors(
                containerColor = if (isSimulating || pendingStartSim) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
              ),
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("map_sim_drive_btn"),
            ) {
              Icon(
                imageVector = if (isSimulating || pendingStartSim) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(4.dp))
              val btnLabel = when {
                isSimulating -> "Dừng chạy"
                pendingStartSim && isRouting -> "Đang tính..."
                else -> "Chạy thử"
              }
              Text(btnLabel, maxLines = 1)
            }
            FilledTonalButton(
              onClick = {
                followVehicle = true
                viewModel.simulateMapOffRoute()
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
                followVehicle = true
                viewModel.clearMapRoute()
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
                  viewModel.setMapSyncRouteToEsp(enabled)
                },
                modifier = Modifier.testTag("map_sync_esp32_switch"),
              )
            }
          }

          Spacer(Modifier.height(8.dp))
          EspQuickControlsRow(
            espMapMode = espMapMode,
            bleConnected = bleConnected,
            currentLayoutMode = hud.layoutMode,
            onSelectLayoutMode = viewModel::setEspDisplayMode,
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
    }
  }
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
