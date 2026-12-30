package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.map.DownloadProgress
import com.example.map.MapLayerMode
import com.example.map.OfflineCacheStats
import com.example.map.OfflineRegionPreset
import com.example.map.OfflineVietnamPresets
import com.example.ui.theme.JetBrainsMonoFont

@Composable
fun OfflineMapManagerCard(
  layerMode: MapLayerMode,
  cacheStats: OfflineCacheStats,
  progress: DownloadProgress,
  statusNote: String?,
  onDownloadPreset: (OfflineRegionPreset) -> Unit,
  onCancelDownload: () -> Unit,
  onClearCache: () -> Unit,
  isExportingSd: Boolean = false,
  exportNote: String? = null,
  onExportSdZip: () -> Unit = {},
) {
  CockpitCard(borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)) {
    SectionHeader(
      title = "Tải offline bản đồ Việt Nam",
      icon = Icons.Rounded.OfflinePin,
      trailing = {
        StatusPill(
          text = String.format(java.util.Locale.US, "%d ô • %.1f MB", cacheStats.tileCount, cacheStats.sizeMb),
          color = MaterialTheme.colorScheme.secondary,
          backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
          contentDesc = "Dung lượng bản đồ offline đã lưu trong điện thoại",
        )
      },
    )
    Spacer(Modifier.height(6.dp))
    Text(
      text = "Mọi ô bản đồ đã xem hoặc tải sẽ lưu thẳng trong máy (lớp hiện tại: ${layerMode.label}). Khi tắt mạng vẫn xem được bình thường.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))

    if (progress.active) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Đang tải: ${progress.label}",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = onCancelDownload,
              modifier = Modifier.testTag("offline_download_cancel_btn"),
            ) {
              Icon(Icons.Rounded.Close, contentDescription = "Hủy tải bản đồ")
            }
          }
          LinearProgressIndicator(
            progress = {
              if (progress.total > 0) progress.done.toFloat() / progress.total.toFloat() else 0f
            },
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text = "${progress.done}/${progress.total} ô • Có sẵn: ${progress.skipped} • Lỗi: ${progress.failed}",
            fontFamily = JetBrainsMonoFont,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Spacer(Modifier.height(10.dp))
    } else if (!statusNote.isNullOrBlank()) {
      Text(
        text = statusNote,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.secondary,
      )
      Spacer(Modifier.height(8.dp))
    }

    // Highlighted whole-Vietnam overview download button
    Button(
      onClick = { onDownloadPreset(OfflineVietnamPresets.VIETNAM_OVERVIEW) },
      enabled = !progress.active,
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag("download_vn_overview_btn"),
    ) {
      Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text("Tải toàn Việt Nam (Z5–Z9 • ${layerMode.label})", maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    Spacer(Modifier.height(8.dp))

    // Current viewport + major Vietnamese cities (detailed street level Z13-Z16)
    val detailPresets = listOf(
      OfflineVietnamPresets.CURRENT_AREA,
      OfflineVietnamPresets.HCMC,
      OfflineVietnamPresets.HANOI,
      OfflineVietnamPresets.DANANG,
      OfflineVietnamPresets.CANTHO,
    )
    detailPresets.chunked(2).forEach { pair ->
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        pair.forEach { preset ->
          FilledTonalButton(
            onClick = { onDownloadPreset(preset) },
            enabled = !progress.active,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp)
              .testTag("download_preset_${preset.id}"),
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = preset.label.substringBefore(" ("),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "Z${preset.minZoom}–Z${preset.maxZoom}",
                fontFamily = JetBrainsMonoFont,
                fontSize = 9.sp,
                maxLines = 1,
              )
            }
          }
        }
        if (pair.size == 1) {
          OutlinedButton(
            onClick = onClearCache,
            enabled = !progress.active && cacheStats.tileCount > 0,
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp)
              .testTag("clear_offline_map_btn"),
          ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Xóa cache", maxLines = 1)
          }
        }
      }
      Spacer(Modifier.height(6.dp))
    }

    Spacer(Modifier.height(4.dp))
    OutlinedButton(
      onClick = onExportSdZip,
      enabled = !progress.active && !isExportingSd && cacheStats.tileCount > 0,
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag("export_sd_rgb565_zip_btn"),
    ) {
      Icon(Icons.Rounded.SdStorage, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text(
        text = if (isExportingSd) "Đang đóng gói RGB565..." else "Xuất ZIP thẻ SD (${layerMode.label} RGB565)",
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    if (!exportNote.isNullOrBlank()) {
      Spacer(Modifier.height(6.dp))
      Text(
        text = exportNote,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    Spacer(Modifier.height(6.dp))
    Text(
      text = "Giải nén thư mục tiles/ từ ZIP vào gốc thẻ MicroSD (FAT32) cắm vào khe SD của ESP32 CYD. Lưu ý: tắt cảm ứng (Touch OFF) vì thẻ SD và cảm ứng dùng chung VSPI.",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
