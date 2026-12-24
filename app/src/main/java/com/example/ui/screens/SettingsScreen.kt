package com.example.ui.screens

import androidx.compose.runtime.setValue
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.CockpitCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.JetBrainsMonoFont
import com.example.viewmodel.MainViewModel

@Composable
fun SettingsScreen(
  viewModel: MainViewModel,
  onDestinationPicked: () -> Unit,
) {
  val settings by viewModel.settings.collectAsStateWithLifecycle()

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
            text = "Cài đặt",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = "Giao diện, đơn vị đo, tần số đồng bộ ESP32 & điểm đến đã lưu",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      item { BubbleCard() }
      item {
        CockpitCard {
          SectionHeader(title = "Giao diện ứng dụng", icon = Icons.Rounded.Palette)
          Spacer(Modifier.height(10.dp))
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            AppThemeMode.entries.forEachIndexed { idx, mode ->
              SegmentedButton(
                selected = settings.themeMode == mode,
                onClick = { viewModel.updateAppTheme(mode) },
                shape = SegmentedButtonDefaults.itemShape(idx, AppThemeMode.entries.size),
                modifier = Modifier.testTag("app_theme_${mode.name.lowercase()}"),
              ) {
                Text(mode.label, maxLines = 1)
              }
            }
          }
        }
      }

      item {
        CockpitCard {
          SectionHeader(title = "Đơn vị đo lường", icon = Icons.Rounded.Speed)
          Spacer(Modifier.height(8.dp))
          ToggleRow(
            title = "Tốc độ theo dặm/giờ (mph)",
            subtitle = "Tắt để dùng km/h (Việt Nam)",
            checked = settings.useMph,
            onCheckedChange = { viewModel.updateUnits(it, settings.useImperialDist) },
            testTag = "unit_mph_switch",
          )
          ToggleRow(
            title = "Khoảng cách hệ Anh (ft / mi)",
            subtitle = "Tắt để dùng mét (m) / km",
            checked = settings.useImperialDist,
            onCheckedChange = { viewModel.updateUnits(settings.useMph, it) },
            testTag = "unit_imperial_switch",
          )
        }
      }

      item {
        CockpitCard {
          SectionHeader(title = "Đồng bộ HUD tới ESP32", icon = Icons.Rounded.Sync)
          Spacer(Modifier.height(8.dp))
          ToggleRow(
            title = "Tự động đẩy dữ liệu định kỳ",
            subtitle = "Gửi tốc độ, ngã rẽ, biển báo qua Bluetooth BLE",
            checked = settings.autoSync,
            onCheckedChange = viewModel::updateAutoSync,
            testTag = "auto_sync_switch",
          )
          ToggleRow(
            title = "Giữ sáng màn hình điện thoại",
            subtitle = "Tránh tắt màn hình khi đang gắn giá đỡ dẫn đường",
            checked = settings.keepScreenAwake,
            onCheckedChange = viewModel::updateKeepAwake,
            testTag = "keep_awake_switch",
          )
          Spacer(Modifier.height(8.dp))
          Text("Chu kỳ cập nhật gói tin", style = MaterialTheme.typography.bodyMedium)
          Spacer(Modifier.height(6.dp))
          val intervals = listOf(250, 500, 1000)
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            intervals.forEachIndexed { idx, ms ->
              SegmentedButton(
                selected = settings.refreshIntervalMs == ms,
                onClick = { viewModel.updateRefreshInterval(ms) },
                shape = SegmentedButtonDefaults.itemShape(idx, intervals.size),
              ) {
                Text("${ms} ms", fontFamily = JetBrainsMonoFont)
              }
            }
          }
        }
      }

      item {
        CockpitCard {
          SectionHeader(title = "Điểm đến đã chia sẻ gần đây", icon = Icons.Rounded.History)
          Spacer(Modifier.height(8.dp))
          if (settings.recentDestinations.isEmpty()) {
            Text(
              text = "Chưa có điểm đến nào. Chia sẻ một địa điểm từ Google Maps vào CYD MapHUD để lưu tại đây.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              settings.recentDestinations.forEach { dest ->
                Surface(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                      viewModel.setDestination(dest, saveRecent = false)
                      onDestinationPicked()
                    },
                  shape = RoundedCornerShape(12.dp),
                  color = MaterialTheme.colorScheme.surfaceContainer,
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(dest.label, style = MaterialTheme.typography.bodyMedium)
                      if (dest.latitude != null && dest.longitude != null) {
                        Text(
                          text = String.format(java.util.Locale.US, "%.4f, %.4f", dest.latitude, dest.longitude),
                          fontFamily = JetBrainsMonoFont,
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                    IconButton(onClick = { viewModel.removeRecentDestination(dest) }) {
                      Icon(Icons.Rounded.DeleteOutline, contentDescription = "Xóa điểm đến")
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
}

@Composable
private fun ToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title, style = MaterialTheme.typography.bodyMedium)
      Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(testTag),
    )
  }
}

@androidx.compose.runtime.Composable
private fun BubbleCard() {
  val context = androidx.compose.ui.platform.LocalContext.current
  var enabled by androidx.compose.runtime.remember {
    androidx.compose.runtime.mutableStateOf(com.example.service.RepinavBubble.isEnabled(context))
  }
  CockpitCard {
    androidx.compose.foundation.layout.Column {
      androidx.compose.material3.Text("Bong bóng Repinav khi app chạy ẩn")
      androidx.compose.material3.Switch(
        checked = enabled,
        onCheckedChange = {
          enabled = it
          com.example.service.RepinavBubble.setEnabled(context, it)
        },
      )
      var autoA11y by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(com.example.service.AccessibilityAutoEnable.isOn(context))
      }
      androidx.compose.material3.Text(
        if (com.example.service.AccessibilityAutoEnable.hasPermission(context)) "Tự bật lại Trợ năng"
        else "Tự bật lại Trợ năng (chưa cấp quyền bằng adb)"
      )
      androidx.compose.material3.Switch(
        checked = autoA11y,
        onCheckedChange = {
          autoA11y = it
          com.example.service.AccessibilityAutoEnable.setOn(context, it)
        },
      )
      androidx.compose.material3.TextButton(onClick = {
        context.startActivity(
          android.content.Intent(
            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            android.net.Uri.parse("package:" + context.packageName),
          )
        )
      }) { androidx.compose.material3.Text("Cấp quyền hiển thị trên ứng dụng khác") }
      androidx.compose.material3.TextButton(onClick = {
        runCatching {
          context.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
          )
        }
      }) { androidx.compose.material3.Text("Tắt tối ưu pin (giữ Trợ năng không bị ngắt)") }
    }
  }
}
