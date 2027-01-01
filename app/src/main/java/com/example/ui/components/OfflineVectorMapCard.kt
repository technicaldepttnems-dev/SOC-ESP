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
import androidx.compose.material.icons.rounded.LocationCity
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
import com.example.map.OfflineVectorPreset
import com.example.map.OfflineVectorPresets
import com.example.map.VectorCacheStats
import com.example.map.VectorDownloadProgress
import com.example.ui.theme.JetBrainsMonoFont
import java.util.Locale

@Composable
fun OfflineVectorMapCard(
  cacheStats: VectorCacheStats,
  progress: VectorDownloadProgress,
  statusNote: String?,
  isVector25dActive: Boolean,
  onEnableVector25d: () -> Unit,
  onDownloadPreset: (OfflineVectorPreset) -> Unit,
  onCancelDownload: () -> Unit,
  onClearCache: () -> Unit,
) {
  CockpitCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)) {
    SectionHeader(
      title = "Bản đồ Vector 2.5D Offline (trong APK)",
      icon = Icons.Rounded.LocationCity,
      trailing = {
        StatusPill(
          text = String.format(Locale.US, "%d vùng • %.1f MB", cacheStats.cellCount, cacheStats.sizeMb),
          color = MaterialTheme.colorScheme.primary,
          backgroundColor = MaterialTheme.colorScheme.primaryContainer,
          contentDesc = "Dung lượng bản đồ vector 2.5D đã tải trong máy",
        )
      },
    )
    Spacer(Modifier.height(6.dp))
    Text(
      text = "Tải đường phố, tên đường tiếng Việt, sông ngòi, công viên và nhà 2.5D (OpenStreetMap) về lưu sẵn trong điện thoại. Khi dẫn đường sẽ hiển thị 2.5D mượt ngay cả khi không có mạng.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (cacheStats.cellCount > 0) {
      Spacer(Modifier.height(6.dp))
      Text(
        text = "Đã lưu: ${cacheStats.roadCount} đoạn đường • ${cacheStats.buildingCount} tòa nhà 2.5D",
        fontFamily = JetBrainsMonoFont,
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.secondary,
        fontWeight = FontWeight.SemiBold,
      )
    }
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
              text = "Đang tải Vector 2.5D: ${progress.label}",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = onCancelDownload,
              modifier = Modifier.testTag("vector_download_cancel_btn"),
            ) {
              Icon(Icons.Rounded.Close, contentDescription = "Hủy tải vector")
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
            text = "${progress.done}/${progress.total} vùng • Có sẵn: ${progress.skipped} • Lỗi: ${progress.failed}",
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

    // Primary download action: current map area
    Button(
      onClick = { onDownloadPreset(OfflineVectorPresets.CURRENT_AREA) },
      enabled = !progress.active,
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag("download_vector_current_btn"),
    ) {
      Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text("Tải Vector 2.5D vùng đang xem (~2.7×2.7 km)", maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    Spacer(Modifier.height(8.dp))

    // Major Vietnamese city presets + Clear button
    val cityPresets = listOf(
      OfflineVectorPresets.HCMC,
      OfflineVectorPresets.HANOI,
      OfflineVectorPresets.DANANG,
      OfflineVectorPresets.CANTHO,
    )
    cityPresets.chunked(2).forEach { pair ->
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
              .testTag("download_vector_${preset.id}"),
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = preset.label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "Vector 2.5D",
                fontFamily = JetBrainsMonoFont,
                fontSize = 9.sp,
                maxLines = 1,
              )
            }
          }
        }
      }
      Spacer(Modifier.height(6.dp))
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      FilledTonalButton(
        onClick = onEnableVector25d,
        enabled = !isVector25dActive,
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .testTag("activate_vector_25d_btn"),
      ) {
        Text(
          text = if (isVector25dActive) "Đang xem Vector 2.5D" else "Bật xem 2.5D ngay",
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      OutlinedButton(
        onClick = onClearCache,
        enabled = !progress.active && cacheStats.cellCount > 0,
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("clear_vector_cache_btn"),
      ) {
        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("Xóa", maxLines = 1)
      }
    }
  }
}
