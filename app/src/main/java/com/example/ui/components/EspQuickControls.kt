package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

@Composable
fun EspQuickControlsRow(
  espMapMode: Int,
  bleConnected: Boolean,
  onToggleMapRepinav: () -> Unit,
  onConfirmResetEsp: () -> Unit,
  modifier: Modifier = Modifier,
  toggleTestTag: String = "esp_toggle_map_repinav_btn",
  resetTestTag: String = "esp_reset_btn",
) {
  var showResetDialog by remember { mutableStateOf(false) }
  val isMapActive = espMapMode > 0

  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Button(
      onClick = onToggleMapRepinav,
      colors = ButtonDefaults.buttonColors(
        containerColor = if (isMapActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
        contentColor = if (isMapActive) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary,
      ),
      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
      modifier = Modifier
        .weight(1.35f)
        .heightIn(min = 48.dp)
        .testTag(toggleTestTag),
    ) {
      Icon(
        imageVector = if (isMapActive) Icons.Rounded.Navigation else Icons.Rounded.Map,
        contentDescription = if (isMapActive) "Chuyển ESP32 về REPINAV" else "Chuyển ESP32 sang Bản đồ",
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = if (isMapActive) "Về REPINAV" else "Bản đồ ESP",
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        fontWeight = FontWeight.SemiBold,
      )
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
      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
      modifier = Modifier
        .weight(1f)
        .heightIn(min = 48.dp)
        .testTag(resetTestTag),
    ) {
      Icon(
        imageVector = Icons.Rounded.RestartAlt,
        contentDescription = "Khởi động lại ESP32",
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(4.dp))
      Text(
        text = "Reset ESP",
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
