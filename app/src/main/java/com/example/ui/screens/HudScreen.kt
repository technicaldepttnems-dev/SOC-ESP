package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.GoogleMapsShareParser
import com.example.model.CydTouchPage
import com.example.model.DestinationTarget
import com.example.model.EspConnectionState
import com.example.model.HudLayoutMode
import com.example.model.HudThemePreset
import com.example.model.RepinavBgMode
import com.example.service.NavigationNotificationHub
import com.example.ui.components.CockpitCard
import com.example.ui.components.CydDisplayPreview
import com.example.ui.components.EspQuickControlsRow
import com.example.ui.components.GofaAlertPopupOverlay
import com.example.ui.components.GofaSimulatorCard
import com.example.ui.components.RepinavHudContent
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.VehicleModeToggleCard
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.SpaceGroteskFont
import com.example.viewmodel.MainViewModel
import kotlin.math.roundToInt

@Composable
fun HudScreen(
  viewModel: MainViewModel,
  onNavigateDevices: () -> Unit,
) {
  val context = LocalContext.current
  val hud by viewModel.hudState.collectAsStateWithLifecycle()
  val gps by viewModel.gpsTelemetry.collectAsStateWithLifecycle()
  val destination by viewModel.activeDestination.collectAsStateWithLifecycle()
  val bleState by viewModel.bleConnectionState.collectAsStateWithLifecycle()
  val bgRunning by viewModel.bgServiceRunning.collectAsStateWithLifecycle()
  val touchPage by viewModel.touchPreviewPage.collectAsStateWithLifecycle()
  val listenerStatus by viewModel.listenerStatus.collectAsStateWithLifecycle()
  val appSettings by viewModel.settings.collectAsStateWithLifecycle()
  val gofaAutoCycleActive by viewModel.gofaAutoCycleActive.collectAsStateWithLifecycle()
  val simulatedPopup by viewModel.simulatedPopup.collectAsStateWithLifecycle()
  val espMapMode by viewModel.espMapMode.collectAsStateWithLifecycle()

  val bleConnected = bleState is EspConnectionState.Connected
  val wifiConnected = false

  val lifecycleOwner = LocalLifecycleOwner.current
  var hasNotifAccess by remember { mutableStateOf(NavigationNotificationHub.isPermissionGranted(context)) }
  DisposableEffect(lifecycleOwner, context) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        hasNotifAccess = NavigationNotificationHub.isPermissionGranted(context)
        if (hasNotifAccess && !NavigationNotificationHub.status.value.serviceConnected) {
          NavigationNotificationHub.tryRebind(context)
        }
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  LaunchedEffect(hasNotifAccess) {
    if (hasNotifAccess && !listenerStatus.serviceConnected) {
      NavigationNotificationHub.tryRebind(context)
    }
  }

  var hasLocationPerm by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    )
  }
  val locationLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { result ->
    val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
      result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    hasLocationPerm = granted
    if (granted) viewModel.gpsEngine.start()
  }

  LaunchedEffect(hasLocationPerm) {
    if (hasLocationPerm) viewModel.gpsEngine.start()
  }

  val streetInput by remember(hud.streetLabel) { mutableStateOf(hud.streetLabel) }
  var showRepinavFullScreen by remember { mutableStateOf(false) }
  var dumpTitle by remember { mutableStateOf("Dữ liệu com.gofa.mobile") }
  var gofaDumpText by remember { mutableStateOf<String?>(null) }
  var gofaDumpCopied by remember { mutableStateOf(false) }

  val openGoogleMaps = {
    val target = destination ?: DestinationTarget(label = streetInput)
    val uri = GoogleMapsShareParser.buildGoogleMapsLaunchUri(target)
    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
      setPackage("com.google.android.apps.maps")
    }
    val fallback = Intent(Intent.ACTION_VIEW, uri)
    runCatching { context.startActivity(intent) }
      .onFailure { runCatching { context.startActivity(fallback) } }
  }

  if (showRepinavFullScreen) {
    BackHandler { showRepinavFullScreen = false }
    RepinavHudContent(
      hud = hud,
      bleConnected = bleConnected,
      wifiConnected = wifiConnected,
      landscape = false,
      fullScreen = true,
      onToggleLayout = {
        showRepinavFullScreen = false
        viewModel.toggleHudLayoutMode()
      },
      onToggleMute = viewModel::toggleVoiceMuted,
      onOpenMaps = { openGoogleMaps() },
      onOpenSettings = {
        showRepinavFullScreen = false
        viewModel.setTouchPreviewPage(CydTouchPage.SETTINGS)
      },
      modifier = Modifier
        .fillMaxSize()
        .testTag("repinav_fullscreen_view"),
    )
    return
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          listOf(
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.surfaceContainerLowest,
          )
        )
      ),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier
        .widthIn(max = 680.dp)
        .fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      // Top Cockpit Header
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column {
            Text(
              text = "CYD MapHUD",
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = "ESP32-2432S028 • Biển báo & Tốc độ tối đa",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusPill(
            text = when {
              bleConnected && bgRunning -> "BLE • Nền"
              bleConnected -> "BLE"
              else -> "Chưa nối"
            },
            color = when {
              bleConnected -> MaterialTheme.colorScheme.secondary
              else -> MaterialTheme.colorScheme.tertiary
            },
            backgroundColor = when {
              bleConnected -> MaterialTheme.colorScheme.secondaryContainer
              else -> MaterialTheme.colorScheme.tertiaryContainer
            },
            onClick = onNavigateDevices,
            modifier = Modifier.testTag("header_connection_pill"),
            contentDesc = "Trạng thái kết nối Bluetooth ESP32",
          )
        }
      }

      // Hero Interactive ESP32-2432S028 Virtual Touch Display
      item {
        CydDisplayPreview(
          hud = hud,
          page = touchPage,
          bleConnected = bleConnected,
          wifiConnected = wifiConnected,
          onSelectPage = viewModel::setTouchPreviewPage,
          onToggleBlePreview = viewModel::toggleCydBlePreview,
          onSetWifiModePreview = {},
          onSelectTheme = viewModel::setHudTheme,
          onAdjustBrightness = viewModel::setHudBrightness,
          onToggleAutoDim = { viewModel.setAutoDimLdr(!hud.autoDimLdr) },
          onRotate = viewModel::setHudRotation,
          onToggleLayout = viewModel::toggleHudLayoutMode,
          onToggleMute = viewModel::toggleVoiceMuted,
          onOpenMaps = { openGoogleMaps() },
        )
        Spacer(Modifier.height(10.dp))
        // Prominent UI Style Switcher button (Classic Cockpit <-> REPINAV)
        val isRepinav = hud.layoutMode == HudLayoutMode.REPINAV
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
          Button(
            onClick = viewModel::toggleHudLayoutMode,
            colors = ButtonDefaults.buttonColors(
              containerColor = if (isRepinav) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color(0xFF0F8A4D),
              contentColor = if (isRepinav) MaterialTheme.colorScheme.onSecondaryContainer else androidx.compose.ui.graphics.Color.White,
            ),
            modifier = Modifier
              .weight(1f)
              .testTag("toggle_repinav_ui_btn"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Layers,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = if (isRepinav) "Về Classic HUD" else "Chuyển giao diện REPINAV",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          FilledTonalButton(
            onClick = {
              if (!isRepinav) viewModel.setHudLayoutMode(HudLayoutMode.REPINAV)
              showRepinavFullScreen = true
            },
            modifier = Modifier.testTag("open_repinav_fullscreen_btn"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Fullscreen,
              contentDescription = "Mở REPINAV toàn màn hình",
              modifier = Modifier.size(18.dp),
            )
          }
        }
        Spacer(Modifier.height(8.dp))
        EspQuickControlsRow(
          espMapMode = espMapMode,
          bleConnected = bleConnected,
          onToggleMapRepinav = viewModel::toggleEspMapRepinav,
          onConfirmResetEsp = viewModel::rebootEsp32,
          toggleTestTag = "hud_toggle_map_repinav_btn",
          resetTestTag = "hud_reset_esp_btn",
        )
        Spacer(Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
          FilledTonalButton(
            onClick = {
              viewModel.setTouchPreviewPage(
                if (touchPage == CydTouchPage.HUD) CydTouchPage.SETTINGS else CydTouchPage.HUD
              )
            },
            modifier = Modifier.testTag("toggle_touch_settings_btn"),
          ) {
            Icon(
              imageVector = if (touchPage == CydTouchPage.HUD) Icons.Rounded.TouchApp else Icons.Rounded.Navigation,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(if (touchPage == CydTouchPage.HUD) "Thử menu cảm ứng" else "Về màn hình HUD")
          }
          OutlinedButton(
            onClick = viewModel::rotateHudNext,
            modifier = Modifier.testTag("rotate_hud_btn"),
          ) {
            Icon(
              imageVector = Icons.Rounded.ScreenRotation,
              contentDescription = stringResource(R.string.cd_rotate_screen),
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("${hud.rotation * 90}°")
          }
        }
      }

      // Vehicle Mode (Motorcycle default vs Car)
      item {
        VehicleModeToggleCard(
          vehicleMode = hud.vehicleMode,
          rawSpeedLimit = hud.rawSpeedLimit,
          effectiveSpeedLimit = hud.speedLimit,
          onSelectMode = viewModel::setVehicleMode,
          testTagPrefix = "hud_vehicle_mode",
        )
      }

      // Live Telemetry Row (Speed / Max Speed Limit / GPS Accuracy)
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          TelemetryTile(
            label = "Tốc độ GPS",
            value = "${hud.speedValue}",
            unit = hud.speedUnit,
            icon = Icons.Rounded.Speed,
            modifier = Modifier.weight(1f),
          )
          TelemetryTile(
            label = "Tối đa",
            value = if (hud.speedLimit > 0) "${hud.speedLimit}" else "--",
            unit = hud.speedUnit,
            icon = Icons.Rounded.Explore,
            modifier = Modifier.weight(1f),
          )
          TelemetryTile(
            label = "Độ chính xác",
            value = gps.accuracyMeters?.let { "±${it.roundToInt()}" } ?: "--",
            unit = if (gps.hasFix) "m" else "No Fix",
            icon = if (gps.hasFix) Icons.Rounded.GpsFixed else Icons.Rounded.GpsOff,
            modifier = Modifier.weight(1f),
          )
        }
      }

      // Bù sai số tốc độ GPS theo từng dải
      item {
        CockpitCard {
          SectionHeader(title = "Sai số tốc độ (km/h)", icon = Icons.Rounded.Speed)
          Spacer(Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            SpeedOffsetField("30 – 40", appSettings.offset30, Modifier.weight(1f)) {
              viewModel.updateSpeedOffset(0, it)
            }
            SpeedOffsetField("40 – 50", appSettings.offset40, Modifier.weight(1f)) {
              viewModel.updateSpeedOffset(1, it)
            }
            SpeedOffsetField("Từ 50", appSettings.offset50, Modifier.weight(1f)) {
              viewModel.updateSpeedOffset(2, it)
            }
          }
          Spacer(Modifier.height(6.dp))
          Text(
            text = "Số được cộng vào tốc độ GPS (nhập số âm để trừ). Dưới 30 km/h vẫn cộng 3.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // GPS Permission / Optional Quick Google Maps Card
      item {
        CockpitCard {
          SectionHeader(
            title = "GPS & Mở nhanh Maps / Gofa",
            icon = Icons.Rounded.Map,
            trailing = {
              if (!hasLocationPerm) {
                FilledTonalButton(
                  onClick = {
                    locationLauncher.launch(
                      arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                      )
                    )
                  },
                  modifier = Modifier.testTag("grant_gps_btn"),
                ) {
                  Text("Bật GPS", fontSize = 12.sp)
                }
              }
            },
          )
          Spacer(Modifier.height(10.dp))
          Text(
            text = destination?.let {
              val coords = if (it.latitude != null && it.longitude != null) {
                " (${String.format(java.util.Locale.US, "%.4f, %.4f", it.latitude, it.longitude)})"
              } else ""
              "Điểm đến ghim sẵn: ${it.label}$coords"
            } ?: "Mở nhanh Google Maps hoặc Gofa để nhập địa điểm dẫn đường trực tiếp. Khi đã cấp quyền đọc thông báo / bong bóng nổi, app sẽ tự động lấy dữ liệu sang ESP32.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = {
                val target = destination ?: DestinationTarget(label = streetInput)
                val uri = GoogleMapsShareParser.buildGoogleMapsLaunchUri(target)
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                  setPackage("com.google.android.apps.maps")
                }
                val fallback = Intent(Intent.ACTION_VIEW, uri)
                runCatching { context.startActivity(intent) }
                  .onFailure { runCatching { context.startActivity(fallback) } }
              },
              modifier = Modifier
                .weight(1f)
                .testTag("open_google_maps_btn"),
            ) {
              Icon(Icons.Rounded.Map, contentDescription = stringResource(R.string.cd_open_maps), modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Google Maps", maxLines = 1)
            }
            FilledTonalButton(
              onClick = {
                val launch = context.packageManager.getLaunchIntentForPackage("com.gofa.mobile")
                if (launch != null) {
                  launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                  runCatching { context.startActivity(launch) }
                } else {
                  val storeIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=com.gofa.mobile"),
                  )
                  runCatching { context.startActivity(storeIntent) }
                }
              },
              modifier = Modifier
                .weight(1f)
                .testTag("open_gofa_btn"),
            ) {
              Icon(Icons.Rounded.Navigation, contentDescription = stringResource(R.string.cd_open_gofa), modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Mở Gofa", maxLines = 1)
            }
          }
          Spacer(Modifier.height(8.dp))
          OutlinedButton(
            onClick = { viewModel.pushHudNow(silent = false) },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("push_hud_btn"),
          ) {
            Icon(Icons.Rounded.Send, contentDescription = stringResource(R.string.cd_push_hud), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Gửi ngay tới ESP32")
          }
        }
      }

      // Full GOFA Adaptive Sign & Camera Simulator Card
      item {
        GofaSimulatorCard(
          hud = hud,
          autoCycleActive = gofaAutoCycleActive,
          onApplyPreset = viewModel::applySimPreset,
          onToggleAutoCycle = viewModel::toggleGofaAutoCycle,
          onStopSimulation = viewModel::stopGofaSimulation,
          onSetSimSpeed = viewModel::setSimSpeed,
          onSetSimSpeedLimit = viewModel::setSimSpeedLimit,
          onToggleRightSign = viewModel::toggleSimRightSign,
          onToggleLeftCamera = viewModel::toggleSimLeftCamera,
        )
      }

      // Auto-read Google Maps, VietMap Live, Gofa & WYN Notifications Card
      item {
        val listenerLive = hasNotifAccess && listenerStatus.serviceConnected
        CockpitCard {
          SectionHeader(
            title = "Tự động đọc Maps, VietMap, Gofa & WYN",
            icon = Icons.Rounded.NotificationsActive,
            trailing = {
              StatusPill(
                text = when {
                  listenerLive -> "Đang lắng nghe"
                  hasNotifAccess -> "Đang kết nối"
                  else -> "Chưa cấp quyền"
                },
                color = when {
                  listenerLive -> MaterialTheme.colorScheme.secondary
                  else -> MaterialTheme.colorScheme.tertiary
                },
                backgroundColor = when {
                  listenerLive -> MaterialTheme.colorScheme.secondaryContainer
                  else -> MaterialTheme.colorScheme.tertiaryContainer
                },
                contentDesc = "Trạng thái quyền đọc thông báo dẫn đường",
              )
            },
          )
          Spacer(Modifier.height(8.dp))
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "KHÔNG CẦN nhấn Chia sẻ! Sau khi cấp quyền đọc thông báo, bạn chỉ cần mở Google Maps, VietMap Live, Gofa hoặc WYN rồi bấm Bắt đầu dẫn đường — app sẽ tự động đọc và đẩy mũi tên, khoảng cách, tốc độ tối đa & biển báo qua Bluetooth sang ESP32.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(10.dp),
            )
          }
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Tự động đẩy qua Bluetooth sang ESP32",
                style = MaterialTheme.typography.bodyMedium,
              )
              Text(
                text = "Chỉ đọc thông báo từ 4 app dẫn đường trên máy (không gửi đi đâu)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = appSettings.autoReadNotifications,
              onCheckedChange = viewModel::updateAutoReadNotifications,
              modifier = Modifier.testTag("auto_read_notifs_switch"),
            )
          }
          Spacer(Modifier.height(10.dp))
          Button(
            onClick = {
              runCatching {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
              }
            },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("open_notif_listener_settings_btn"),
          ) {
            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (hasNotifAccess) "Quản lý quyền đọc thông báo" else "Cấp quyền đọc thông báo")
          }
          if (hasNotifAccess && !listenerStatus.serviceConnected) {
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
              onClick = { NavigationNotificationHub.tryRebind(context) },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("rebind_notif_listener_btn"),
            ) {
              Text("Kết nối lại dịch vụ đọc thông báo")
            }
          }
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = {
                dumpTitle = "Dữ liệu com.gofa.mobile"
                gofaDumpCopied = false
                gofaDumpText = NavigationNotificationHub.captureGofaFullDump(context)
              },
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("dump_gofa_btn"),
            ) {
              Icon(Icons.Rounded.DataObject, contentDescription = "Đọc hết dữ liệu Gofa", modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Đọc Gofa", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
              onClick = {
                dumpTitle = "Dữ liệu VietMap Live"
                gofaDumpCopied = false
                gofaDumpText = NavigationNotificationHub.captureVietMapFullDump(context)
              },
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("dump_vietmap_btn"),
            ) {
              Icon(Icons.Rounded.DataObject, contentDescription = "Đọc hết dữ liệu VietMap Live", modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Đọc VietMap", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
          }
          Spacer(Modifier.height(10.dp))
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              LiveNotifRow(
                badge = "MAPS",
                content = listenerStatus.lastMapsUpdate?.let { "${it.timestamp} • ${it.rawSummary}" }
                  ?: "Đang chờ thông báo dẫn đường từ Google Maps...",
                active = listenerStatus.lastMapsUpdate != null,
              )
              LiveNotifRow(
                badge = listenerStatus.lastGofaUpdate?.appLabel?.uppercase() ?: "CẢNH BÁO",
                content = listenerStatus.lastGofaUpdate?.let { "${it.timestamp} • ${it.rawSummary}" }
                  ?: "Đang chờ biển báo / tốc độ từ VietMap Live, Gofa hoặc WYN...",
                active = listenerStatus.lastGofaUpdate != null,
              )
              Text(
                text = listenerStatus.lastRawDiagnostic?.let { "Thông báo gần nhất: $it" }
                  ?: "Thông báo gần nhất: chưa có",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      // Display Hardware Control Card
      item {
        CockpitCard {
          SectionHeader(title = "Tùy chỉnh màn hình ESP32-2432S028", icon = Icons.Rounded.Brightness6)
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            HudThemePreset.entries.forEach { preset ->
              val sel = hud.themePreset == preset
              Column(
                modifier = Modifier
                  .weight(1f)
                  .testTag("hud_theme_${preset.label.lowercase()}")
                  .clip(RoundedCornerShape(12.dp))
                  .background(preset.surface)
                  .border(
                    width = if (sel) 2.dp else 1.dp,
                    color = if (sel) preset.primary else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(12.dp),
                  )
                  .clickable { viewModel.setHudTheme(preset) }
                  .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Box(
                  modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(preset.primary),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                  text = preset.label,
                  style = MaterialTheme.typography.labelMedium,
                  color = preset.textMain,
                )
              }
            }
          }
          Spacer(Modifier.height(14.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Độ sáng đèn nền (GPIO 21)", style = MaterialTheme.typography.bodyMedium)
            Text(
              text = "${hud.brightness}%",
              fontFamily = JetBrainsMonoFont,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Slider(
            value = hud.brightness.toFloat(),
            onValueChange = { viewModel.setHudBrightness(it.roundToInt()) },
            valueRange = 10f..100f,
            modifier = Modifier.testTag("brightness_slider"),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Tự động giảm sáng (LDR GPIO 34)", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "Cảm biến quang trở trên bo CYD",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = hud.autoDimLdr,
              onCheckedChange = viewModel::setAutoDimLdr,
              modifier = Modifier.testTag("auto_dim_switch"),
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Cảm ứng màn hình ESP32", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = if (hud.touchEnabled) {
                  "Đang bật • Chạm màn hình để mở cài đặt"
                } else {
                  "Đã khóa • Tránh chạm nhầm hoặc nước mưa"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = hud.touchEnabled,
              onCheckedChange = viewModel::setHudTouchEnabled,
              modifier = Modifier.testTag("touch_enabled_switch"),
            )
          }
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Column {
              Text("Nền REPINAV", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "Đồng bộ ngay giữa điện thoại và màn hình ESP32",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              RepinavBgMode.entries.forEach { mode ->
                val selected = hud.repinavBg == mode
                Surface(
                  onClick = { viewModel.setRepinavBg(mode) },
                  shape = RoundedCornerShape(12.dp),
                  color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                  } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                  },
                  border = BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) {
                      MaterialTheme.colorScheme.primary
                    } else {
                      MaterialTheme.colorScheme.outlineVariant
                    },
                  ),
                  modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("repinav_bg_${mode.code}"),
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                  ) {
                    Box(
                      modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(mode.swatch)
                        .border(
                          width = 1.dp,
                          color = if (selected) {
                            MaterialTheme.colorScheme.primary
                          } else {
                            MaterialTheme.colorScheme.outline
                          },
                          shape = CircleShape,
                        ),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                      text = mode.label,
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                      color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                      } else {
                        MaterialTheme.colorScheme.onSurface
                      },
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Policy Transparency Banner
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
          ) {
            Icon(
              imageVector = Icons.Rounded.Info,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
              text = "Bản dùng cá nhân: ứng dụng chỉ đọc thông báo dẫn đường từ Google Maps, VietMap Live, Gofa và WYN ngay trên máy để truyền qua Bluetooth BLE sang ESP32-2432S028 (không gửi dữ liệu ra ngoài).",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    GofaAlertPopupOverlay(
      event = simulatedPopup,
      hud = hud,
      onDismiss = viewModel::dismissSimulatedPopup,
    )
  }

  val currentDump = gofaDumpText
  if (currentDump != null) {
    AlertDialog(
      onDismissRequest = { gofaDumpText = null },
      title = {
        Text(
          text = dumpTitle,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
      },
      text = {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp),
        ) {
          Box(
            modifier = Modifier
              .verticalScroll(rememberScrollState())
              .horizontalScroll(rememberScrollState())
              .padding(10.dp),
          ) {
            Text(
              text = currentDump,
              fontFamily = JetBrainsMonoFont,
              fontSize = 11.sp,
              lineHeight = 15.sp,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      },
      confirmButton = {
        FilledTonalButton(
          onClick = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("gofa_dump", currentDump))
            gofaDumpCopied = true
          },
          modifier = Modifier.testTag("copy_gofa_dump_btn"),
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text(if (gofaDumpCopied) "Đã sao chép" else "Sao chép")
        }
      },
      dismissButton = {
        TextButton(
          onClick = { gofaDumpText = null },
          modifier = Modifier.testTag("close_gofa_dump_btn"),
        ) {
          Text("Đóng")
        }
      },
    )
  }
}

@Composable
private fun SpeedOffsetField(
  label: String,
  value: Int,
  modifier: Modifier = Modifier,
  onChange: (Int) -> Unit,
) {
  var text by remember(value) { mutableStateOf(value.toString()) }
  OutlinedTextField(
    value = text,
    onValueChange = { input ->
      if (input.matches(Regex("-?\\d{0,2}"))) {
        text = input
        input.toIntOrNull()?.let(onChange)
      }
    },
    label = { Text(label, maxLines = 1) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    modifier = modifier,
  )
}

@Composable
private fun TelemetryTile(
  label: String,
  value: String,
  unit: String,
  icon: ImageVector,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Row(verticalAlignment = Alignment.Bottom) {
        Text(
          text = value,
          fontFamily = SpaceGroteskFont,
          fontWeight = FontWeight.Bold,
          fontSize = 20.sp,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(3.dp))
        Text(
          text = unit,
          fontFamily = JetBrainsMonoFont,
          fontSize = 10.sp,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(bottom = 3.dp),
        )
      }
    }
  }
}

@Composable
private fun LiveNotifRow(
  badge: String,
  content: String,
  active: Boolean,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(6.dp),
      color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
      Text(
        text = badge,
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        color = if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
      )
    }
    Text(
      text = content,
      style = MaterialTheme.typography.bodySmall,
      color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
  }
}

private fun cardinalLabel(deg: Float): String {
  val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
  return dirs[(((deg % 360f) + 360f) % 360f / 45f).roundToInt() and 7]
}
