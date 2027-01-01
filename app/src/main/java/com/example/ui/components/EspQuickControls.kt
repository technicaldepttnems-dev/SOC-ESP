package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.HudLayoutMode
import com.example.model.VehicleMode

@Composable
fun EspQuickControlsRow(
  espMapMode: Int,
  bleConnected: Boolean,
  onToggleMapRepinav: () -> Unit,
  onConfirmResetEsp: () -> Unit,
  modifier: Modifier = Modifier,
  currentLayoutMode: HudLayoutMode? = null,
  onSelectLayoutMode: ((HudLayoutMode) -> Unit)? = null,
  toggleTestTag: String = "esp_toggle_map_repinav_btn",
  resetTestTag: String = "esp_reset_btn",
) {
  var showResetDialog by remember { mutableStateOf(false) }
  val activeMode = currentLayoutMode ?: when (espMapMode) {
    2 -> HudLayoutMode.MAP
    1 -> HudLayoutMode.CLASSIC
    else -> HudLayoutMode.REPINAV
  }
  val modeItems = listOf(
    Triple(HudLayoutMode.REPINAV, "REPINAV", Icons.Rounded.Navigation),
    Triple(HudLayoutMode.CLASSIC, "Classic", Icons.Rounded.Speed),
    Triple(HudLayoutMode.MAP, "Map", Icons.Rounded.Map),
  )

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    SingleChoiceSegmentedButtonRow(
      modifier = Modifier
        .fillMaxWidth()
        .testTag(toggleTestTag),
    ) {
      modeItems.forEachIndexed { idx, (mode, label, icon) ->
        SegmentedButton(
          selected = activeMode == mode,
          onClick = {
            if (onSelectLayoutMode != null) {
              onSelectLayoutMode(mode)
            } else {
              onToggleMapRepinav()
            }
          },
          shape = SegmentedButtonDefaults.itemShape(idx, modeItems.size),
          icon = {
            Icon(
              imageVector = icon,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          },
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("${toggleTestTag}_${mode.name.lowercase()}"),
        ) {
          Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }

    OutlinedButton(
      onClick = {
        if (bleConnected) {
          showResetDialog = true
        } else {
          onConfirmResetEsp() // Triggers friendly BLE-disconnected toast
        }
      },
      border = BorderStroke(
        1.dp,
        if (bleConnected) MaterialTheme.colorScheme.error.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline,
      ),
      colors = ButtonDefaults.outlinedButtonColors(
        contentColor = if (bleConnected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
      ),
      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag(resetTestTag),
    ) {
      Icon(
        imageVector = Icons.Rounded.RestartAlt,
        contentDescription = "Khởi động lại ESP32",
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = "Reset ESP32",
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        fontWeight = FontWeight.Medium,
      )
    }
  }

  if (showResetDialog) {
    AlertDialog(
      onDismissRequest = { showResetDialog = false },
      icon = {
        Icon(
          imageVector = Icons.Rounded.RestartAlt,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
        )
      },
      title = {
        Text(
          text = "Khởi động lại ESP32?",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
      },
      text = {
        Text(
          text = "Màn hình CYD sẽ khởi động lại trong khoảng 2–3 giây rồi tự kết nối lại Bluetooth nếu đang bật tự động kết nối.",
          style = MaterialTheme.typography.bodyMedium,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showResetDialog = false
            onConfirmResetEsp()
          },
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          ),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("${resetTestTag}_confirm"),
        ) {
          Text("Reset ngay")
        }
      },
      dismissButton = {
        TextButton(
          onClick = { showResetDialog = false },
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("${resetTestTag}_cancel"),
        ) {
          Text("Hủy")
        }
      },
    )
  }
}

@Composable
fun VehicleModeToggleCard(
  vehicleMode: VehicleMode,
  rawSpeedLimit: Int,
  effectiveSpeedLimit: Int,
  onSelectMode: (VehicleMode) -> Unit,
  modifier: Modifier = Modifier,
  testTagPrefix: String = "vehicle_mode",
) {
  val isMoto = vehicleMode == VehicleMode.MOTORCYCLE
  CockpitCard(
    borderColor = if (isMoto) {
      MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
    } else {
      MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
    },
    modifier = modifier,
  ) {
    SingleChoiceSegmentedButtonRow(
      modifier = Modifier.fillMaxWidth(),
    ) {
      VehicleMode.entries.forEachIndexed { idx, mode ->
        SegmentedButton(
          selected = vehicleMode == mode,
          onClick = { onSelectMode(mode) },
          shape = SegmentedButtonDefaults.itemShape(
            index = idx,
            count = VehicleMode.entries.size,
          ),
          icon = {
            Icon(
              imageVector = if (mode == VehicleMode.MOTORCYCLE) {
                Icons.Rounded.TwoWheeler
              } else {
                Icons.Rounded.DirectionsCar
              },
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
          },
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("${testTagPrefix}_${mode.name.lowercase()}"),
        ) {
          Text(
            text = mode.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }
    Spacer(Modifier.height(6.dp))
    val subtitle = when {
      isMoto && rawSpeedLimit > 0 && effectiveSpeedLimit != rawSpeedLimit ->
        "GOFA báo $rawSpeedLimit → giới hạn Xe máy $effectiveSpeedLimit km/h (TT 38/2024)"
      isMoto ->
        "Quy định Xe máy VN (TT 38/2024): ≤70 giữ nguyên • 80→60 • ≥90→70 km/h"
      else ->
        "Chế độ Ô tô: lấy nguyên tốc độ tối đa như GOFA hiển thị"
    }
    Text(
      text = subtitle,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
