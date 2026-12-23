package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.Esp32Protocol
import com.example.model.EspConnectionState
import com.example.model.TransportMode
import com.example.ui.components.CockpitCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.SignalBars
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFont
import com.example.viewmodel.MainViewModel

@Composable
fun DevicesScreen(viewModel: MainViewModel) {
  val context = LocalContext.current
  val mode by viewModel.transportMode.collectAsStateWithLifecycle()
  val bleDevices by viewModel.bleDevices.collectAsStateWithLifecycle()
  val bleState by viewModel.bleConnectionState.collectAsStateWithLifecycle()
  val wifiState by viewModel.wifiConnectionState.collectAsStateWithLifecycle()
  val wifiLatency by viewModel.wifiLatencyMs.collectAsStateWithLifecycle()
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val hud by viewModel.hudState.collectAsStateWithLifecycle()
  val espWifiStatusText by viewModel.espWifiStatusText.collectAsStateWithLifecycle()
  val espScannedNetworks by viewModel.espScannedNetworks.collectAsStateWithLifecycle()
  val espWifiScanning by viewModel.espWifiScanning.collectAsStateWithLifecycle()
  val logs by viewModel.packetLog.collectAsStateWithLifecycle()

  var showAllBle by remember { mutableStateOf(false) }
  var ipInput by remember(settings.espWifiIp) { mutableStateOf(settings.espWifiIp) }
  var portInput by remember(settings.espWifiPort) { mutableStateOf(settings.espWifiPort.toString()) }
  var bleWifiSsid by remember { mutableStateOf("") }
  var bleWifiPass by remember { mutableStateOf("") }
  var showBleWifiPass by remember { mutableStateOf(false) }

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

  val activeState = if (mode == TransportMode.BLE) bleState else wifiState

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
            text = "Kết nối ESP32-2432S028",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = "Ghép nối không dây BLE GATT hoặc Wi-Fi nội bộ",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // Transport Mode Selector
      item {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          TransportMode.entries.forEachIndexed { idx, tm ->
            SegmentedButton(
              selected = mode == tm,
              onClick = { viewModel.setTransportMode(tm) },
              shape = SegmentedButtonDefaults.itemShape(idx, TransportMode.entries.size),
              icon = {
                Icon(
                  imageVector = if (tm == TransportMode.BLE) Icons.Rounded.Bluetooth else Icons.Rounded.Wifi,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
              },
              modifier = Modifier.testTag("transport_${tm.name.lowercase()}"),
            ) {
              Text(tm.label)
            }
          }
        }
      }

      // Current Connection Banner
      item {
        val (statusText, statusColor, statusBg) = when (activeState) {
          is EspConnectionState.Connected -> Triple(
            "Đã kết nối • ${activeState.name}",
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.secondaryContainer,
          )
          is EspConnectionState.Connecting -> Triple(
            "Đang kết nối ${activeState.target}...",
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
          )
          is EspConnectionState.Scanning -> Triple(
            "Đang quét BLE...",
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
          )
          is EspConnectionState.Error -> Triple(
            activeState.message,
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
              if (activeState is EspConnectionState.Connected) {
                Spacer(Modifier.height(6.dp))
                Text(
                  text = "Địa chỉ: ${activeState.address}" +
                    (activeState.rssi?.let { " • RSSI $it dBm" } ?: "") +
                    (wifiLatency?.takeIf { activeState.transport == TransportMode.WIFI }?.let { " • Ping ${it}ms" } ?: ""),
                  fontFamily = JetBrainsMonoFont,
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            if (activeState is EspConnectionState.Connected) {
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
        }
      }

      if (mode == TransportMode.BLE) {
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
                    text = "Đảm bảo ESP32-2432S028 đã nạp firmware và bật BLE trên màn hình cảm ứng.",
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
                      .clickable { viewModel.connectBleDevice(dev) },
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

        // Configure Wi-Fi / 4G Hotspot on ESP32 directly over BLE
        item {
          val bleConnected = bleState is EspConnectionState.Connected
          CockpitCard {
            SectionHeader(
              title = "Cấu hình Wi-Fi / 4G Hotspot qua Bluetooth",
              icon = Icons.Rounded.Wifi,
              trailing = {
                FilledTonalButton(
                  onClick = viewModel::requestEspWifiScanOverBle,
                  enabled = bleConnected && !espWifiScanning,
                  modifier = Modifier.testTag("ble_wifi_scan_btn"),
                ) {
                  if (espWifiScanning) {
                    CircularProgressIndicator(
                      modifier = Modifier.size(14.dp),
                      strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Đang quét")
                  } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Quét từ ESP32")
                  }
                }
              },
            )
            Spacer(Modifier.height(6.dp))
            Text(
              text = "ESP32 chỉ hỗ trợ băng tần 2.4GHz. Khi phát 4G từ điện thoại, hãy bật chế độ 2.4GHz / Tối đa hóa khả năng tương thích.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (espScannedNetworks.isNotEmpty()) {
              Spacer(Modifier.height(8.dp))
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                espScannedNetworks.forEach { net ->
                  AssistChip(
                    onClick = { bleWifiSsid = net.ssid },
                    label = { Text("${net.ssid} (${net.rssi})") },
                    modifier = Modifier.testTag("ble_wifi_chip_${net.ssid.take(10)}"),
                  )
                }
              }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
              value = bleWifiSsid,
              onValueChange = { bleWifiSsid = it },
              label = { Text("Tên Wi-Fi / Hotspot 4G (SSID)") },
              singleLine = true,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("ble_wifi_ssid_input"),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
              value = bleWifiPass,
              onValueChange = { bleWifiPass = it },
              label = { Text("Mật khẩu Wi-Fi / Hotspot") },
              singleLine = true,
              visualTransformation = if (showBleWifiPass) VisualTransformation.None else PasswordVisualTransformation(),
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
              trailingIcon = {
                IconButton(
                  onClick = { showBleWifiPass = !showBleWifiPass },
                  modifier = Modifier.testTag("ble_wifi_pass_toggle"),
                ) {
                  Icon(
                    imageVector = if (showBleWifiPass) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (showBleWifiPass) "Ẩn mật khẩu" else "Hiện mật khẩu",
                  )
                }
              },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("ble_wifi_pass_input"),
            )
            Spacer(Modifier.height(10.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = { viewModel.configureEspWifiOverBle(bleWifiSsid, bleWifiPass, 2) },
                enabled = bleConnected,
                modifier = Modifier
                  .weight(1.7f)
                  .testTag("ble_wifi_connect_btn"),
              ) {
                Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Gửi & Kết nối 4G/WF", maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
              OutlinedButton(
                onClick = { viewModel.configureEspWifiOverBle(bleWifiSsid, bleWifiPass, 1) },
                enabled = bleConnected,
                modifier = Modifier
                  .weight(0.65f)
                  .testTag("ble_wifi_ap_btn"),
              ) {
                Text("AP")
              }
              OutlinedButton(
                onClick = { viewModel.configureEspWifiOverBle("", "", 0) },
                enabled = bleConnected,
                modifier = Modifier
                  .weight(0.65f)
                  .testTag("ble_wifi_off_btn"),
              ) {
                Text("Tắt")
              }
            }
            Spacer(Modifier.height(10.dp))
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.surfaceContainer,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Trạng thái ESP32: $espWifiStatusText",
                    fontFamily = JetBrainsMonoFont,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = "IP hiện tại: ${hud.cydIp}",
                    fontFamily = JetBrainsMonoFont,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                if (hud.cydIp.isNotBlank() && hud.cydIp != "OFF") {
                  FilledTonalButton(
                    onClick = { viewModel.updateWifiEndpointFromBle(hud.cydIp) },
                    modifier = Modifier.testTag("ble_wifi_use_ip_btn"),
                  ) {
                    Text("Dùng IP")
                  }
                }
              }
            }
          }
        }
      } else {
        item {
          CockpitCard {
            SectionHeader(title = "Kết nối Wi-Fi HTTP trực tiếp", icon = Icons.Rounded.Wifi)
            Spacer(Modifier.height(8.dp))
            Text(
              text = "SoftAP mặc định: SSID CYD-MapHUD (Pass: 12345678) • IP 192.168.4.1\nLưu ý: ESP32 chỉ hỗ trợ Wi-Fi 2.4GHz (không hỗ trợ 5GHz). App đã tự định tuyến qua Wi-Fi ngay cả khi đang bật 4G/5G.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = ipInput,
                onValueChange = { ipInput = it },
                label = { Text("IP ESP32") },
                singleLine = true,
                modifier = Modifier
                  .weight(1.7f)
                  .testTag("wifi_ip_input"),
              )
              OutlinedTextField(
                value = portInput,
                onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                label = { Text("Port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                  .weight(0.7f)
                  .testTag("wifi_port_input"),
              )
            }
            Spacer(Modifier.height(10.dp))
            Button(
              onClick = { viewModel.testWifiConnection(ipInput, portInput.toIntOrNull() ?: 80) },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("wifi_ping_btn"),
            ) {
              Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Kiểm tra & Kết nối /api/status")
            }
          }
        }
      }

      // Live Packet Inspector Console
      item {
        CockpitCard {
          SectionHeader(
            title = "Nhật ký gói tin (Live Console)",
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
              text = "Chưa có khung dữ liệu nào được truyền. Nhấn Gửi ở tab HUD hoặc kết nối thiết bị để xem JSON trực tiếp.",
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
