package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.GofaIcons
import com.example.model.HudState
import com.example.ui.theme.SpaceGroteskFont
import kotlin.math.roundToInt

/**
 * Full GOFA simulation deck allowing instant testing of all 27 GOFA signs,
 * 9 speed-limit circles, 4 camera/traffic-light warnings, live speed, and
 * adaptive 1 / 2 / 3 multi-sign layouts on both phone preview and ESP32.
 */
@Composable
fun GofaSimulatorCard(
  hud: HudState,
  autoCycleActive: Boolean,
  onApplyPreset: (Int) -> Unit,
  onToggleAutoCycle: () -> Unit,
  onStopSimulation: () -> Unit,
  onSetSimSpeed: (Int) -> Unit,
  onSetSimSpeedLimit: (Int) -> Unit,
  onToggleRightSign: (Int) -> Unit,
  onToggleLeftCamera: (Int) -> Unit,
) {
  val speedSigns = (0..8).toList() // 30..120
  val trafficSigns = (9..22).toList() // 14 GOFA traffic signs
  val cameraSigns = (23..26).toList() // 4 GOFA cameras / traffic light

  CockpitCard {
    SectionHeader(
      title = "Mô phỏng GOFA (27 biển báo)",
      icon = Icons.Rounded.Science,
      trailing = {
        StatusPill(
          text = if (hud.gofaSimActive || autoCycleActive) "ĐANG MÔ PHỎNG" else "GOFA THỰC",
          color = if (hud.gofaSimActive || autoCycleActive) {
            MaterialTheme.colorScheme.tertiary
          } else {
            MaterialTheme.colorScheme.secondary
          },
          backgroundColor = if (hud.gofaSimActive || autoCycleActive) {
            MaterialTheme.colorScheme.tertiaryContainer
          } else {
            MaterialTheme.colorScheme.secondaryContainer
          },
          contentDesc = "Trạng thái mô phỏng GOFA",
        )
      },
    )

    Spacer(Modifier.height(10.dp))

    // 1-tap Layout Presets (1 big, 2 medium, 3 compact)
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      listOf(1 to "1 biển to", 2 to "2 biển", 3 to "3 biển").forEach { (preset, label) ->
        FilledTonalButton(
          onClick = { onApplyPreset(preset) },
          contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .testTag("sim_preset_$preset"),
        ) {
          Text(
            text = label,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }

    Spacer(Modifier.height(6.dp))

    // Auto-cycle all 27 GOFA signs + Stop Simulation button
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Button(
        onClick = onToggleAutoCycle,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        colors = if (autoCycleActive) {
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          )
        } else {
          ButtonDefaults.buttonColors()
        },
        modifier = Modifier
          .weight(1.3f)
          .heightIn(min = 48.dp)
          .testTag("sim_auto_cycle_btn"),
      ) {
        Icon(
          imageVector = if (autoCycleActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
          text = if (autoCycleActive) "Dừng vòng 27 biển" else "Chạy vòng 27 biển",
          fontSize = 12.sp,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      OutlinedButton(
        onClick = onStopSimulation,
        enabled = hud.gofaSimActive || autoCycleActive,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        modifier = Modifier
          .weight(0.9f)
          .heightIn(min = 48.dp)
          .testTag("sim_stop_btn"),
      ) {
        Text(
          text = "Tắt MP",
          fontSize = 12.sp,
          maxLines = 1,
          softWrap = false,
        )
      }
    }

    Spacer(Modifier.height(12.dp))

    // Simulated GOFA Speed Slider + Quick Chips
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "Tốc độ GOFA mô phỏng",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        text = "${hud.speedValue} ${hud.speedUnit}",
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    Slider(
      value = hud.speedValue.toFloat().coerceIn(0f, 130f),
      onValueChange = { onSetSimSpeed(it.roundToInt()) },
      valueRange = 0f..130f,
      modifier = Modifier.testTag("sim_speed_slider"),
    )
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      listOf(0, 35, 48, 56, 62, 75, 92, 124).forEach { spd ->
        val sel = hud.gofaSimActive && hud.speedValue == spd
        Surface(
          onClick = { onSetSimSpeed(spd) },
          shape = RoundedCornerShape(10.dp),
          color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(
            1.dp,
            if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
          ),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("sim_speed_$spd"),
        ) {
          Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = "$spd",
              fontFamily = SpaceGroteskFont,
              fontWeight = FontWeight.Bold,
              color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }

    Spacer(Modifier.height(12.dp))

    // Top-left ENLARGED speed limit sign selector (all 9 GOFA speed limits + Off)
    Text(
      text = "Ô tốc độ tối đa góc trái (đã phóng to)",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      speedSigns.forEach { id ->
        val lim = GofaIcons.speedOf(id) ?: return@forEach
        val sel = hud.speedLimit == lim
        Surface(
          onClick = { onSetSimSpeedLimit(lim) },
          shape = RoundedCornerShape(14.dp),
          color = if (sel) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(
            if (sel) 2.dp else 1.dp,
            if (sel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
          ),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("sim_limit_$lim"),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            GofaVectorSign(id = id, size = 34.dp)
            Text(
              text = "$lim",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
              color = if (sel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    Spacer(Modifier.height(12.dp))

    // Left Green Zone: All 4 GOFA cameras / red-light cameras (select up to 2)
    Text(
      text = "Camera / Đèn giao thông (vùng xanh lá • chọn 1–2)",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      cameraSigns.forEach { id ->
        val orderIdx = hud.leftCameras.indexOfFirst { it.iconId == id }
        val sel = orderIdx >= 0
        Surface(
          onClick = { onToggleLeftCamera(id) },
          shape = RoundedCornerShape(14.dp),
          color = if (sel) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(
            if (sel) 2.dp else 1.dp,
            if (sel) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant,
          ),
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .testTag("sim_cam_$id"),
        ) {
          Box(modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)) {
            Column(
              modifier = Modifier.fillMaxWidth(),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              GofaVectorSign(id = id, size = 34.dp)
              Spacer(Modifier.height(4.dp))
              Text(
                text = when (id) {
                  23 -> "Phạt nguội"
                  24 -> "Cam TĐ"
                  25 -> "Đèn đỏ"
                  else -> "Cam AI"
                },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
              )
            }
            if (sel) {
              Box(
                modifier = Modifier
                  .align(Alignment.TopEnd)
                  .size(18.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.tertiary),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = "${orderIdx + 1}",
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = Color.White,
                )
              }
            }
          }
        }
      }
    }

    Spacer(Modifier.height(12.dp))

    // Right Column: ALL 14 GOFA traffic signs + 9 speed signs (select 1-3 simultaneously)
    Text(
      text = "Biển báo cột phải (chọn 1–3 cùng lúc • đang chọn ${hud.rightSigns.size}/3)",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Text(
      text = "Biển giao thông GOFA (14 biển)",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(4.dp))
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      trafficSigns.forEach { id ->
        val orderIdx = hud.rightSigns.indexOfFirst { it.iconId == id }
        val sel = orderIdx >= 0
        GofaSelectableSignChip(
          id = id,
          label = shortGofaLabel(id),
          selectedOrder = if (sel) orderIdx + 1 else null,
          onClick = { onToggleRightSign(id) },
          tag = "sim_rsign_$id",
        )
      }
    }

    Spacer(Modifier.height(8.dp))
    Text(
      text = "Biển tốc độ GOFA ở cột phải (9 biển)",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(4.dp))
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      speedSigns.forEach { id ->
        val orderIdx = hud.rightSigns.indexOfFirst { it.iconId == id }
        val sel = orderIdx >= 0
        GofaSelectableSignChip(
          id = id,
          label = "${GofaIcons.speedOf(id)}",
          selectedOrder = if (sel) orderIdx + 1 else null,
          onClick = { onToggleRightSign(id) },
          tag = "sim_rsign_$id",
        )
      }
    }
  }
}

@Composable
private fun GofaSelectableSignChip(
  id: Int,
  label: String,
  selectedOrder: Int?,
  onClick: () -> Unit,
  tag: String,
) {
  val sel = selectedOrder != null
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(14.dp),
    color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(
      if (sel) 2.dp else 1.dp,
      if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
    ),
    modifier = Modifier
      .heightIn(min = 48.dp)
      .testTag(tag),
  ) {
    Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
      ) {
        GofaVectorSign(id = id, size = 34.dp)
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
          color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
      }
      if (selectedOrder != null) {
        Box(
          modifier = Modifier
            .align(Alignment.TopEnd)
            .size(16.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = "$selectedOrder",
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
          )
        }
      }
    }
  }
}

private fun shortGofaLabel(id: Int): String = when (id) {
  9 -> "Cấm vượt"
  10 -> "Hết CV"
  11 -> "Vào KDC"
  12 -> "Hết KDC"
  13 -> "Cấm đỗ"
  14 -> "Cấm dừng"
  15 -> "Đỗ lẻ"
  16 -> "Đỗ chẵn"
  17 -> "Cấm trái"
  18 -> "Cấm phải"
  19 -> "QĐ trái"
  20 -> "QĐ phải"
  21 -> "Trái&QĐ"
  22 -> "Phải&QĐ"
  else -> gofaSignTitle(id)
}
