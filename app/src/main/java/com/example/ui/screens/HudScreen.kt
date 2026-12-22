package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TouchApp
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
import androidx.compose.runtime.Composable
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.GoogleMapsShareParser
import com.example.model.CydTouchPage
import com.example.model.DestinationTarget
import com.example.model.EspConnectionState
import com.example.model.HudThemePreset
import com.example.model.ManeuverType
import com.example.ui.components.CockpitCard
import com.example.ui.components.CydDisplayPreview
import com.example.ui.components.ManeuverArrowCanvas
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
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
  val wifiState by viewModel.wifiConnectionState.collectAsStateWithLifecycle()
  val touchPage by viewModel.touchPreviewPage.collectAsStateWithLifecycle()

  val bleConnected = bleState is EspConnectionState.Connected
  val wifiConnected = wifiState is EspConnectionState.Connected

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

  var streetInput by remember(hud.streetLabel) { mutableStateOf(hud.streetLabel) }
  var distInput by remember { mutableStateOf(if (hud.distanceValue > 0) hud.distanceValue.toString() else "450") }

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
              text = "ESP32-2432S028 • Phản chiếu GPS & La bàn số",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusPill(
            text = when {
              bleConnected -> "BLE"
              wifiConnected -> "Wi-Fi"
              else -> "Chưa nối"
            },
            color = when {
              bleConnected || wifiConnected -> MaterialTheme.colorScheme.secondary
              else -> MaterialTheme.colorScheme.tertiary
            },
            backgroundColor = when {
              bleConnected || wifiConnected -> MaterialTheme.colorScheme.secondaryContainer
              else -> MaterialTheme.colorScheme.tertiaryContainer
            },
            onClick = onNavigateDevices,
            modifier = Modifier.testTag("header_connection_pill"),
            contentDesc = "Trạng thái kết nối ESP32",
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
          onSetWifiModePreview = viewModel::setCydWifiModePreview,
          onSelectTheme = viewModel::setHudTheme,
          onAdjustBrightness = viewModel::setHudBrightness,
          onToggleAutoDim = { viewModel.setAutoDimLdr(!hud.autoDimLdr) },
          onRotate = viewModel::setHudRotation,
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

      // Live Telemetry Row (Speed / Heading / GPS Accuracy)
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
            label = "La bàn số",
            value = "${hud.headingDeg.roundToInt()}°",
            unit = cardinalLabel(hud.headingDeg),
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

      // GPS Permission / Destination Card (Google Maps Share compliant)
      item {
        CockpitCard {
          SectionHeader(
            title = "Điểm đến & Google Maps",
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
              "Đang dẫn tới: ${it.label}$coords"
            } ?: "Mở Google Maps → chọn Chia sẻ địa điểm → gửi vào CYD MapHUD để tự động tính khoảng cách, góc hướng la bàn và ETA.",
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
              Text("Mở Google Maps")
            }
            OutlinedButton(
              onClick = { viewModel.pushHudNow(silent = false) },
              modifier = Modifier.testTag("push_hud_btn"),
            ) {
              Icon(Icons.Rounded.Send, contentDescription = stringResource(R.string.cd_push_hud), modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Gửi")
            }
          }
        }
      }

      // Quick Turn-by-Turn Controller Card
      item {
        CockpitCard {
          SectionHeader(title = "Điều khiển mũi tên & Ngã rẽ", icon = Icons.Rounded.Navigation)
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            ManeuverType.entries.forEach { m ->
              val selected = hud.maneuver == m
              Surface(
                modifier = Modifier
                  .testTag("maneuver_chip_${m.shortCode.lowercase()}")
                  .clip(RoundedCornerShape(14.dp))
                  .clickable { viewModel.setManualManeuver(m) },
                shape = RoundedCornerShape(14.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                  1.dp,
                  if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                ),
              ) {
                Column(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  ManeuverArrowCanvas(
                    maneuver = m,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    bgColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    size = 24.dp,
                  )
                  Spacer(Modifier.height(4.dp))
                  Text(
                    text = m.labelVi,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
          Spacer(Modifier.height(12.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = streetInput,
              onValueChange = { streetInput = it },
              label = { Text("Tên đường / điểm rẽ") },
              singleLine = true,
              modifier = Modifier
                .weight(1.6f)
                .testTag("street_label_input"),
            )
            OutlinedTextField(
              value = distInput,
              onValueChange = { distInput = it.filter(Char::isDigit).take(5) },
              label = { Text(hud.distanceUnit) },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier
                .weight(0.7f)
                .testTag("distance_input"),
            )
            IconButton(
              onClick = {
                val dist = distInput.toIntOrNull() ?: 0
                val prog = (1f - (dist / 1000f).coerceIn(0f, 1f)).coerceIn(0.1f, 1f)
                viewModel.setManualTurnInfo(streetInput, dist, prog)
              },
              modifier = Modifier
                .testTag("apply_turn_btn")
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primary),
            ) {
              Icon(
                imageVector = Icons.Rounded.Send,
                contentDescription = stringResource(R.string.cd_push_hud),
                tint = MaterialTheme.colorScheme.onPrimary,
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
              text = "Chế độ tương thích chính sách Google Play: nhận địa điểm qua Chia sẻ từ Google Maps, định vị GPS trực tiếp & truyền khung hình HUD tới ESP32 qua BLE/Wi-Fi mà không chặn thông báo hệ thống.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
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

private fun cardinalLabel(deg: Float): String {
  val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
  return dirs[(((deg % 360f) + 360f) % 360f / 45f).roundToInt() and 7]
}
