package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.Esp32Protocol
import com.example.model.EspConnectionState
import com.example.ui.components.CockpitCard
import com.example.ui.components.EspQuickControlsRow
import com.example.ui.components.SectionHeader
import com.example.ui.components.SignalBars
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFont
import com.example.viewmodel.MainViewModel

@Composable
fun DevicesScreen(viewModel: MainViewModel) {
  val context = LocalContext.current
  val bleDevices by viewModel.bleDevices.collectAsStateWithLifecycle()
  val bleState by viewModel.bleConnectionState.collectAsStateWithLifecycle()
  val bgRunning by viewModel.bgServiceRunning.collectAsStateWithLifecycle()
  val autoReconnect by viewModel.autoReconnectBle.collectAsStateWithLifecycle()
  val logs by viewModel.packetLog.collectAsStateWithLifecycle()
  val espMapMode by viewModel.espMapMode.collectAsStateWithLifecycle()
  val hud by viewModel.hudState.collectAsStateWithLifecycle()

  var showAllBle by remember { mutableStateOf(false) }

  val requiredBlePermissions = remember {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
      arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
  }

  val blePermLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { res ->
    if (res.values.all { it }) {
      viewModel.bleClient.startScan()
    }
  }

  var pendingConnectDevice by remember { mutableStateOf<com.example.model.BleDeviceItem?>(null) }

  val notifPermLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { _ ->
    val dev = pendingConnectDevice
    pendingConnectDevice = null
    if (dev != null) {
      viewModel.connectBleDevice(dev)
    } else {
      viewModel.startBackgroundService(context)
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
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        Column {
          Text(
            text = "Kết nối Bluetooth ESP32",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = "Truyền trực tiếp qua BLE GATT • Ổn định, tự kết nối lại & hỗ trợ chạy nền",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // Current BLE Connection Banner
      item {
        val (statusText, statusColor, statusBg) = when (val st = bleState) {
          is EspConnectionState.Connected -> Triple(
            "Đã kết nối • ${st.name}",
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.secondaryContainer,
          )
          is EspConnectionState.Connecting -> Triple(
            "Đang kết nối ${st.target}",
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
          )
          is EspConnectionState.Scanning -> Triple(
            "Đang quét BLE...",
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
          )
          is EspConnectionState.Error -> Triple(
            st.message,
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer,
          )
          EspConnectionState.Disconnected -> Triple(
            "Chưa kết nối thiết bị",
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceContainer,
          )
        }
        CockpitCard(borderColor = statusColor.copy(alpha = 0.5f)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              StatusPill(text = statusText, color = statusColor, backgroundColor = statusBg)
              val conn = bleState as? EspConnectionState.Connected
              if (conn != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                  text = "Địa chỉ: ${conn.address}" + (conn.rssi?.let { " • RSSI $it dBm" } ?: ""),
                  fontFamily = JetBrainsMonoFont,
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            if (bleState is EspConnectionState.Connected || bleState is EspConnectionState.Connecting) {
              OutlinedButton(
                onClick = viewModel::disconnectActive,
                modifier = Modifier.testTag("disconnect_btn"),
              ) {
                Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Ngắt")
              }
            }
          }
          Spacer(Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Tự động kết nối lại Bluetooth", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "Tự ghép nối lại khi mất sóng tạm thời",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = autoReconnect,
              onCheckedChange = viewModel::setAutoReconnectBle,
              modifier = Modifier.testTag("auto_reconnect_ble_switch"),
            )
          }
          Spacer(Modifier.height(10.dp))
          EspQuickControlsRow(
            espMapMode = espMapMode,
            bleConnected = bleState is EspConnectionState.Connected,
            currentLayoutMode = hud.layoutMode,
            onSelectLayoutMode = viewModel::setEspDisplayMode,
            onToggleMapRepinav = viewModel::toggleEspMapRepinav,
            onConfirmResetEsp = viewModel::rebootEsp32,
            toggleTestTag = "devices_toggle_map_repinav_btn",
            resetTestTag = "devices_reset_esp_btn",
          )
        }
      }

      // Background Foreground Service Card (keeps streaming even with screen off!)
      item {
        CockpitCard(
          borderColor = if (bgRunning) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
          else MaterialTheme.colorScheme.outline,
        ) {
          SectionHeader(
            title = "Chạy nền khi tắt màn hình",
            icon = Icons.Rounded.Sync,
            trailing = {
              StatusPill(
                text = if (bgRunning) "Đang chạy" else "Đã tắt",
                color = if (bgRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                backgroundColor = if (bgRunning) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
              )
            },
          )
          Spacer(Modifier.height(8.dp))
          Text(
            text = "Giữ kết nối Bluetooth & GPS hoạt động ngay cả khi khóa màn hình hoặc mở Google Maps, VietMap Live, Gofa, WYN. Thanh thông báo có sẵn nút \"Dừng\" để tắt nhanh.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(10.dp))
          Button(
            onClick = {
              if (bgRunning) {
                viewModel.stopBackgroundService(context, disconnectBle = false)
              } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
              ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
              } else {
                viewModel.startBackgroundService(context)
              }
            },
            colors = if (bgRunning) {
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.error,
              )
            } else {
              ButtonDefaults.buttonColors()
            },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("toggle_bg_service_btn"),
          ) {
            Icon(
              imageVector = if (bgRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(if (bgRunning) "Dừng chạy nền" else "Bật chạy nền Bluetooth")
          }
        }
      }

      // BLE Scanner Card
      item {
        CockpitCard {
          SectionHeader(
            title = "Quét Bluetooth LE",
            icon = Icons.Rounded.BluetoothSearching,
            trailing = {
              Button(
                onClick = {
                  val allGranted = requiredBlePermissions.all {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                  }
                  if (allGranted) {
                    if (bleState is EspConnectionState.Scanning) viewModel.bleClient.stopScan()
                    else viewModel.bleClient.startScan()
                  } else {
                    blePermLauncher.launch(requiredBlePermissions)
                  }
                },
                modifier = Modifier.testTag("scan_ble_btn"),
              ) {
                if (bleState is EspConnectionState.Scanning) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                  )
                  Spacer(Modifier.width(6.dp))
                  Text("Dừng")
                } else {
                  Icon(Icons.Rounded.BluetoothSearching, contentDescription = stringResource(R.string.cd_scan_ble), modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Quét")
                }
              }
            },
          )
          Spacer(Modifier.height(6.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Hiện tất cả thiết bị BLE xung quanh", style = MaterialTheme.typography.bodyMedium)
            Switch(
              checked = showAllBle,
              onCheckedChange = { showAllBle = it },
              modifier = Modifier.testTag("show_all_ble_switch"),
            )
          }
          Spacer(Modifier.height(8.dp))
          val visible = bleDevices.filter { showAllBle || it.isMapHud }
          if (visible.isEmpty()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Icon(
                  Icons.Rounded.Bluetooth,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(30.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                  text = "Chưa tìm thấy ${Esp32Protocol.BLE_DEVICE_NAME}",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Đảm bảo ESP32-2432S028 đã nạp firmware BLE v2.3 và bật Bluetooth.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              visible.forEach { dev ->
                Surface(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                      ) {
                        pendingConnectDevice = dev
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                      } else {
                        viewModel.connectBleDevice(dev)
                      }
                    },
                  shape = RoundedCornerShape(14.dp),
                  color = MaterialTheme.colorScheme.surfaceContainer,
                  border = BorderStroke(
                    1.dp,
                    if (dev.isMapHud) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outline,
                  ),
                ) {
                  Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                      Icon(
                        imageVector = if (dev.isMapHud) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        tint = if (dev.isMapHud) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                      Spacer(Modifier.width(10.dp))
                      Column {
                        Text(dev.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                          text = "${dev.address} • ${dev.rssi} dBm",
                          fontFamily = JetBrainsMonoFont,
                          fontSize = 10.sp,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                    SignalBars(rssi = dev.rssi)
                  }
                }
              }
            }
          }
          Spacer(Modifier.height(10.dp))
          Text(
            text = "UUID: ${Esp32Protocol.SERVICE_UUID}",
            fontFamily = JetBrainsMonoFont,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // Live Packet Inspector Console
      item {
        CockpitCard {
          SectionHeader(
            title = "Nhật ký gói tin BLE (Live Console)",
            icon = Icons.Rounded.Terminal,
            trailing = {
              IconButton(
                onClick = viewModel::clearPacketLog,
                modifier = Modifier.testTag("clear_log_btn"),
              ) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = "Xóa nhật ký")
              }
            },
          )
          Spacer(Modifier.height(6.dp))
          if (logs.isEmpty()) {
            Text(
              text = "Chưa có khung dữ liệu nào được truyền. Nhấn Gửi ở tab HUD hoặc kết nối BLE để xem JSON trực tiếp.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLowest,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                logs.take(8).forEach { entry ->
                  Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                      text = "${entry.timestamp} [${entry.transport}/${entry.direction}] ",
                      fontFamily = JetBrainsMonoFont,
                      fontSize = 10.sp,
                      color = if (entry.ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                      fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                      text = entry.payload,
                      fontFamily = JetBrainsMonoFont,
                      fontSize = 10.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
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
}
