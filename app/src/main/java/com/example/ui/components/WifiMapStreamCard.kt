package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFont
import java.util.Locale

@Composable
fun WifiMapStreamCard(
  enabled: Boolean,
  savedSsid: String,
  savedPassword: String,
  connState: Int, // 0=off/idle, 1=connecting, 2=connected
  espIp: String,
  framesSent: Int,
  lastKb: Float,
  rssiDbm: Int,
  heapKb: Int,
  fwAckReceived: Boolean,
  lastError: String?,
  bleConnected: Boolean,
  onSaveAndToggle: (enabled: Boolean, ssid: String, password: String) -> Unit,
  onRefreshStatus: () -> Unit,
  onSetManualIp: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var ssidDraft by remember { mutableStateOf(savedSsid) }
  var passDraft by remember { mutableStateOf(savedPassword) }
  var ipDraft by remember { mutableStateOf(espIp) }
  var showPass by remember { mutableStateOf(false) }

  LaunchedEffect(savedSsid) {
    if (ssidDraft.isBlank() && savedSsid.isNotBlank()) ssidDraft = savedSsid
  }
  LaunchedEffect(savedPassword) {
    if (passDraft.isBlank() && savedPassword.isNotBlank()) passDraft = savedPassword
  }
  LaunchedEffect(espIp) {
    if (espIp.isNotBlank()) ipDraft = espIp
  }

  val statusLabel = when {
    !enabled -> "Đang tắt"
    connState == 2 && espIp.isNotBlank() -> "Đã nối $espIp"
    connState == 1 -> "Đang chờ IP..."
    else -> "Sẵn sàng"
  }
  val statusColor = when {
    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
    connState == 2 && lastError == null -> MaterialTheme.colorScheme.secondary
    connState == 1 && lastError == null -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.error
  }

  CockpitCard(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Rounded.Wifi,
          contentDescription = null,
          tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column {
          Text(
            text = "Bản đồ Wi-Fi (không cần thẻ nhớ)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Phát ảnh 320×240 chạy ngầm cả khi tắt màn hình",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Spacer(Modifier.width(8.dp))
      Switch(
        checked = enabled,
        onCheckedChange = { next ->
          onSaveAndToggle(next, ssidDraft.trim(), passDraft)
        },
        modifier = Modifier.testTag("wifi_map_enable_switch"),
      )
    }

    Spacer(Modifier.height(8.dp))
    Surface(
      shape = RoundedCornerShape(10.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = statusLabel,
            fontFamily = JetBrainsMonoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = statusColor,
          )
          if (enabled && (framesSent > 0 || rssiDbm != 0 || heapKb > 0)) {
            val parts = buildList {
              if (framesSent > 0) add(String.format(Locale.US, "%d khung • %.1fKB", framesSent, lastKb))
              if (rssiDbm != 0) add("${rssiDbm}dBm")
              if (heapKb > 0) add("${heapKb}K")
            }
            Text(
              text = parts.joinToString(" • "),
              fontFamily = JetBrainsMonoFont,
              fontSize = 9.5.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        if (enabled && lastError != null) {
          Spacer(Modifier.height(4.dp))
          Text(
            text = lastError,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
          )
        } else if (enabled && bleConnected && !fwAckReceived && espIp.isBlank()) {
          Spacer(Modifier.height(4.dp))
          Text(
            text = "Đang đợi firmware ESP32 xác nhận lệnh Wi-Fi Live (nếu màn ESP32 vẫn hiện SIM SAT thì cần nạp lại firmware mới).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }

    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
      value = ssidDraft,
      onValueChange = { ssidDraft = it },
      label = { Text("Tên Wi-Fi phát sóng (Hotspot)") },
      placeholder = { Text("Ví dụ: Xiaomi 15T") },
      singleLine = true,
      modifier = Modifier
        .fillMaxWidth()
        .testTag("wifi_map_ssid_input"),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
      value = passDraft,
      onValueChange = { passDraft = it },
      label = { Text("Mật khẩu Wi-Fi") },
      singleLine = true,
      visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
      trailingIcon = {
        IconButton(
          onClick = { showPass = !showPass },
          modifier = Modifier.testTag("wifi_map_toggle_pass_visibility"),
        ) {
          Icon(
            imageVector = if (showPass) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = if (showPass) "Ẩn mật khẩu" else "Hiện mật khẩu",
          )
        }
      },
      modifier = Modifier
        .fillMaxWidth()
        .testTag("wifi_map_password_input"),
    )

    Spacer(Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Button(
        onClick = { onSaveAndToggle(true, ssidDraft.trim(), passDraft) },
        enabled = ssidDraft.trim().isNotEmpty(),
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .testTag("wifi_map_save_connect_btn"),
      ) {
        Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
          text = if (bleConnected) "Lưu & Gửi ESP32" else "Lưu Wi-Fi",
          maxLines = 1,
        )
      }
      OutlinedButton(
        onClick = onRefreshStatus,
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("wifi_map_check_status_btn"),
      ) {
        Icon(Icons.Rounded.Refresh, contentDescription = "Kiểm tra kết nối Wi-Fi ESP32", modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Kiểm tra", maxLines = 1)
      }
    }

    AnimatedVisibility(visible = enabled) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = ipDraft,
          onValueChange = { ipDraft = it },
          label = { Text("IP ESP32 (tự điền / thủ công)") },
          placeholder = { Text("VD: 192.168.43.120") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
          modifier = Modifier
            .weight(1f)
            .testTag("wifi_map_manual_ip_input"),
        )
        OutlinedButton(
          onClick = { onSetManualIp(ipDraft.trim()) },
          enabled = ipDraft.trim().isNotEmpty(),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("wifi_map_apply_ip_btn"),
        ) {
          Text("Dùng IP", maxLines = 1)
        }
      }
    }

    Text(
      text = "Mẹo Xiaomi 15T: bật Hotspot băng tần 2.4 GHz, tắt tự tắt điểm phát sóng, đặt Pin của app là \"Không hạn chế\". Nếu đổi sang Wi-Fi Live thì không chọn Mô phỏng Vệ tinh (SIM SAT).",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(top = 8.dp),
    )
  }
}
