package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditLocationAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.hardware.GpsTelemetryEngine
import com.example.model.CustomAlertCategory
import com.example.model.CustomAlertPoint
import com.example.model.GpsTelemetry
import com.example.model.RoadSignType
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun CustomAlertsCard(
  alerts: List<CustomAlertPoint>,
  enabled: Boolean,
  gps: GpsTelemetry,
  onToggleEnabled: (Boolean) -> Unit,
  onAddAlert: (CustomAlertPoint) -> Unit,
  onRemoveAlert: (String) -> Unit,
) {
  var showDialog by remember { mutableStateOf(false) }

  CockpitCard {
    SectionHeader(
      title = "Điểm cảnh báo tự ghim",
      icon = Icons.Rounded.AddLocationAlt,
      trailing = {
        StatusPill(
          text = "${alerts.size} điểm",
          color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          backgroundColor = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
          contentDesc = "Số điểm cảnh báo đã ghim",
        )
      },
    )
    Spacer(Modifier.height(8.dp))
    Text(
      text = "Tự ghim tốc độ tối đa, camera phạt nguội, đèn đỏ hoặc biển báo trên quãng đường hay đi. Hoạt động 100% khi khóa màn hình và tự báo theo GPS kể cả khi bạn rẽ sang đường khác.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "Bật cảnh báo tự ghim offline",
          style = MaterialTheme.typography.bodyMedium,
        )
        Text(
          text = "Tự ưu tiên khi khóa màn hình hoặc Gofa không báo",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Switch(
        checked = enabled,
        onCheckedChange = onToggleEnabled,
        modifier = Modifier.testTag("custom_alerts_switch"),
      )
    }
    Spacer(Modifier.height(10.dp))
    Button(
      onClick = { showDialog = true },
      modifier = Modifier
        .fillMaxWidth()
        .testTag("pin_custom_alert_btn"),
    ) {
      Icon(Icons.Rounded.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text("Ghim biển báo tại vị trí này")
    }

    if (alerts.isNotEmpty()) {
      Spacer(Modifier.height(12.dp))
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          alerts.forEachIndexed { idx, pt ->
            if (idx > 0) {
              HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            }
            val liveDistText = if (gps.hasFix && gps.latitude != null && gps.longitude != null) {
              val (d, _) = GpsTelemetryEngine.distanceAndBearing(gps.latitude, gps.longitude, pt.latitude, pt.longitude)
              if (d >= 1000f) String.format(Locale.US, "Cách %.1f km", d / 1000f)
              else "Cách ${d.roundToInt()} m"
            } else {
              String.format(Locale.US, "%.4f, %.4f", pt.latitude, pt.longitude)
            }
            val icon = when (pt.category) {
              CustomAlertCategory.SPEED_LIMIT -> Icons.Rounded.Speed
              CustomAlertCategory.CAMERA -> Icons.Rounded.Videocam
              CustomAlertCategory.TRAFFIC_LIGHT -> Icons.Rounded.Traffic
              CustomAlertCategory.ROAD_SIGN -> Icons.Rounded.EditLocationAlt
            }
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = icon,
                contentDescription = pt.category.label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = pt.label,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "${pt.summaryText()} • Bán kính ${pt.radiusMeters}m • $liveDistText",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              IconButton(
                onClick = { onRemoveAlert(pt.id) },
                modifier = Modifier.testTag("delete_custom_alert_${idx}"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.DeleteOutline,
                  contentDescription = "Xóa điểm ${pt.label}",
                  tint = MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }
      }
    }
  }

  if (showDialog) {
    AddCustomAlertDialog(
      gps = gps,
      onDismiss = { showDialog = false },
      onSave = { point ->
        onAddAlert(point)
        showDialog = false
      },
    )
  }
}

@Composable
private fun AddCustomAlertDialog(
  gps: GpsTelemetry,
  onDismiss: () -> Unit,
  onSave: (CustomAlertPoint) -> Unit,
) {
  val speedChoices = remember { listOf(30, 40, 50, 60, 70, 80, 90, 100, 110, 120) }
  val signChoices = remember {
    RoadSignType.entries.filter {
      it != RoadSignType.NONE && it != RoadSignType.SPEED_CAM && it != RoadSignType.RED_LIGHT_CAM
    }
  }
  val radiusChoices = remember { listOf(150, 300, 500, 800) }

  var category by remember { mutableStateOf(CustomAlertCategory.CAMERA) }
  var selectedLimit by remember { mutableIntStateOf(50) }
  var selectedSign by remember { mutableStateOf(RoadSignType.RESIDENTIAL_IN) }
  var selectedRadius by remember { mutableIntStateOf(300) }
  var label by remember { mutableStateOf("") }
  var latInput by remember {
    mutableStateOf(gps.latitude?.let { String.format(Locale.US, "%.6f", it) } ?: "")
  }
  var lngInput by remember {
    mutableStateOf(gps.longitude?.let { String.format(Locale.US, "%.6f", it) } ?: "")
  }
  var errorText by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Ghim điểm cảnh báo") },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("Loại cảnh báo", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          CustomAlertCategory.entries.forEach { cat ->
            FilterChip(
              selected = category == cat,
              onClick = { category = cat },
              label = { Text(cat.label, maxLines = 1) },
            )
          }
        }

        if (category == CustomAlertCategory.SPEED_LIMIT) {
          Text("Giới hạn tốc độ (km/h)", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            speedChoices.forEach { limit ->
              FilterChip(
                selected = selectedLimit == limit,
                onClick = { selectedLimit = limit },
                label = { Text("$limit") },
              )
            }
          }
        }

        if (category == CustomAlertCategory.ROAD_SIGN) {
          Text("Chọn biển báo", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            signChoices.forEach { sign ->
              FilterChip(
                selected = selectedSign == sign,
                onClick = { selectedSign = sign },
                label = { Text(sign.labelVi, maxLines = 1) },
              )
            }
          }
        }

        Text("Bán kính báo trước", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          radiusChoices.forEach { rad ->
            FilterChip(
              selected = selectedRadius == rad,
              onClick = { selectedRadius = rad },
              label = { Text("${rad}m") },
            )
          }
        }

        OutlinedTextField(
          value = label,
          onValueChange = { label = it },
          label = { Text("Tên gợi nhớ (tùy chọn)") },
          placeholder = { Text("VD: Ngã 4 Hàng Xanh") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = latInput,
            onValueChange = { latInput = it; errorText = null },
            label = { Text("Vĩ độ (Lat)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = lngInput,
            onValueChange = { lngInput = it; errorText = null },
            label = { Text("Kinh độ (Lng)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }

        Text(
          text = if (gps.hasFix) {
            "Đã tự điền tọa độ GPS hiện tại (có thể sửa tay nếu muốn ghim điểm khác)."
          } else {
            "Chưa có tín hiệu GPS — hãy bật GPS ngoài trời hoặc dán vĩ độ/kinh độ từ Google Maps."
          },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (errorText != null) {
          Text(
            text = errorText!!,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val lat = latInput.trim().replace(',', '.').toDoubleOrNull()
          val lng = lngInput.trim().replace(',', '.').toDoubleOrNull()
          if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
            errorText = "Vui lòng nhập tọa độ Lat/Lng hợp lệ (vd: 10.776889, 106.700806)."
            return@Button
          }
          val finalLabel = label.trim().ifBlank {
            when (category) {
              CustomAlertCategory.SPEED_LIMIT -> "Biển $selectedLimit km/h"
              CustomAlertCategory.CAMERA -> "Camera phạt nguội"
              CustomAlertCategory.TRAFFIC_LIGHT -> "Camera đèn đỏ"
              CustomAlertCategory.ROAD_SIGN -> selectedSign.labelVi
            }
          }
          onSave(
            CustomAlertPoint(
              id = UUID.randomUUID().toString(),
              label = finalLabel,
              latitude = lat,
              longitude = lng,
              category = category,
              speedLimit = selectedLimit,
              roadSign = selectedSign,
              radiusMeters = selectedRadius,
            )
          )
        },
        modifier = Modifier.testTag("save_custom_alert_btn"),
      ) {
        Text("Lưu điểm")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Hủy")
      }
    },
  )
}
