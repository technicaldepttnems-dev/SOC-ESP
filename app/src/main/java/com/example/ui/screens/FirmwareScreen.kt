package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.CydHardwareVariant
import com.example.model.Esp32Protocol
import com.example.ui.components.CockpitCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.JetBrainsMonoFont
import com.example.viewmodel.MainViewModel

@Composable
fun FirmwareScreen(viewModel: MainViewModel) {
  val context = LocalContext.current
  val variant by viewModel.selectedVariant.collectAsStateWithLifecycle()
  val files by viewModel.firmwareFiles.collectAsStateWithLifecycle()
  val selectedIdx by viewModel.selectedFileIndex.collectAsStateWithLifecycle()
  val activeFile = files.getOrNull(selectedIdx)
  val pinout = remember(variant) { viewModel.pinoutRows() }
  val mergeCmd = remember { viewModel.mergeCommand() }

  var pendingExportContent by remember { mutableStateOf("") }
  val saveDocLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("text/plain")
  ) { uri ->
    if (uri != null && pendingExportContent.isNotEmpty()) {
      runCatching {
        context.contentResolver.openOutputStream(uri)?.use { out ->
          out.write(pendingExportContent.toByteArray(Charsets.UTF_8))
        }
        Toast.makeText(context, "Đã lưu tệp firmware", Toast.LENGTH_SHORT).show()
      }.onFailure {
        Toast.makeText(context, "Lưu tệp thất bại", Toast.LENGTH_SHORT).show()
      }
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
      // Hero Hardware Banner
      item {
        Surface(
          shape = RoundedCornerShape(22.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          modifier = Modifier
            .fillMaxWidth()
            .height(172.dp),
        ) {
          Box {
            Image(
              painter = painterResource(id = R.drawable.img_esp32_cyd_hero_1797957358002),
              contentDescription = stringResource(R.string.cd_esp32_hero),
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize(),
            )
            Box(
              modifier = Modifier
                .fillMaxSize()
                .background(
                  Brush.verticalGradient(
                    listOf(Color.Transparent, Color(0xCC060B12))
                  )
                ),
            )
            Column(
              modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            ) {
              Text(
                text = "Firmware ESP32-2432S028 v2.0",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
              )
              Text(
                text = "HUD tốc độ • Ngã rẽ • La bàn mượt • Cài đặt cảm ứng BLE/Wi-Fi",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF9ADCF0),
              )
            }
          }
        }
      }

      // Flash via esptool-js (0x0) Card
      item {
        CockpitCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) {
          SectionHeader(title = "Nạp BIN tại địa chỉ 0x0 qua Web", icon = Icons.Rounded.Usb)
          Spacer(Modifier.height(8.dp))
          FlashStepRow("1", "Tải bộ mã nguồn bên dưới (hoặc dùng workflow GitHub Actions) để build thành 1 file CYD_MapMirror_0x0.bin.")
          FlashStepRow("2", "Cắm bo ESP32-2432S028 vào máy tính qua cáp USB truyền dữ liệu (driver CH340/CP2102).")
          FlashStepRow("3", "Mở esptool-js bằng Chrome/Edge → Connect → Chọn tốc độ 921600 baud.")
          FlashStepRow("4", "Nhập Flash Address: 0x0 → Chọn file CYD_MapMirror_0x0.bin → Nhấn Program!")

          Spacer(Modifier.height(10.dp))
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = mergeCmd,
                fontFamily = JetBrainsMonoFont,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
              )
              IconButton(
                onClick = { copyToClipboard(context, "esptool merge command", mergeCmd) },
                modifier = Modifier.testTag("copy_merge_cmd_btn"),
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.cd_copy_code))
              }
            }
          }
          Spacer(Modifier.height(10.dp))
          Button(
            onClick = {
              val intent = Intent(Intent.ACTION_VIEW, Uri.parse(Esp32Protocol.ESPTOOL_JS_URL))
              runCatching { context.startActivity(intent) }
            },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("open_esptool_js_btn"),
          ) {
            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Mở espressif.github.io/esptool-js/")
          }
          Spacer(Modifier.height(6.dp))
          Text(
            text = "Lưu ý: Trình build Android không có trình biên dịch Xtensa ESP32, nên ứng dụng đính kèm đầy đủ mã nguồn C++ + script gộp 0x0 + GitHub Actions để tạo file .bin thật 100%.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // Hardware Variant Selector
      item {
        CockpitCard {
          SectionHeader(title = "Phiên bản phần cứng CYD 2.8\"", icon = Icons.Rounded.Memory)
          Spacer(Modifier.height(8.dp))
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            CydHardwareVariant.entries.forEachIndexed { idx, v ->
              SegmentedButton(
                selected = variant == v,
                onClick = { viewModel.selectVariant(v) },
                shape = SegmentedButtonDefaults.itemShape(idx, CydHardwareVariant.entries.size),
                modifier = Modifier.testTag("variant_${idx}"),
              ) {
                Text(if (idx == 0) "ILI9341 (1 USB)" else "ST7789 (2 USB)")
              }
            }
          }
          Spacer(Modifier.height(6.dp))
          Text(
            text = "${variant.title} • ${variant.usbLabel} • Flag: -D${variant.driver}=1",
            fontFamily = JetBrainsMonoFont,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      // Embedded Firmware Source Code Browser
      item {
        CockpitCard {
          SectionHeader(title = "Bộ mã nguồn Firmware đầy đủ", icon = Icons.Rounded.Code)
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            files.forEachIndexed { idx, file ->
              val sel = idx == selectedIdx
              Surface(
                modifier = Modifier
                  .testTag("fw_file_${file.fileName}")
                  .clip(RoundedCornerShape(10.dp))
                  .clickable { viewModel.selectFirmwareFile(idx) },
                shape = RoundedCornerShape(10.dp),
                color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                  1.dp,
                  if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                ),
              ) {
                Text(
                  text = file.fileName,
                  fontFamily = JetBrainsMonoFont,
                  fontSize = 11.sp,
                  fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                  color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
              }
            }
          }
          if (activeFile != null) {
            Spacer(Modifier.height(10.dp))
            Text(activeFile.title, style = MaterialTheme.typography.titleSmall)
            Text(
              text = activeFile.subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilledTonalButton(
                onClick = { copyToClipboard(context, activeFile.fileName, activeFile.content) },
                modifier = Modifier
                  .weight(1f)
                  .testTag("copy_fw_code_btn"),
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.cd_copy_code), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Sao chép")
              }
              OutlinedButton(
                onClick = {
                  pendingExportContent = activeFile.content
                  saveDocLauncher.launch(activeFile.fileName)
                },
                modifier = Modifier
                  .weight(1f)
                  .testTag("export_fw_file_btn"),
              ) {
                Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.cd_export_file), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Lưu tệp")
              }
              IconButton(
                onClick = {
                  val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, activeFile.fileName)
                    putExtra(Intent.EXTRA_TEXT, activeFile.content)
                  }
                  context.startActivity(Intent.createChooser(send, "Chia sẻ ${activeFile.fileName}"))
                },
                modifier = Modifier.testTag("share_fw_file_btn"),
              ) {
                Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.cd_share_file))
              }
            }
            Spacer(Modifier.height(8.dp))
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = Color(0xFF060B12),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
              modifier = Modifier
                .fillMaxWidth()
                .height(300.dp),
            ) {
              Box(
                modifier = Modifier
                  .horizontalScroll(rememberScrollState())
                  .padding(12.dp),
              ) {
                Text(
                  text = activeFile.content.lines().take(180).joinToString("\n") +
                    if (activeFile.content.lines().size > 180) "\n\n// ... (${activeFile.content.lines().size} dòng — nhấn Sao chép / Lưu tệp để lấy toàn bộ)" else "",
                  fontFamily = JetBrainsMonoFont,
                  fontSize = 10.sp,
                  lineHeight = 14.sp,
                  color = Color(0xFFD5E3F5),
                )
              }
            }
          }
        }
      }

      // Pinout Reference Table
      item {
        CockpitCard {
          SectionHeader(title = "Sơ đồ chân GPIO ESP32-2432S028", icon = Icons.Rounded.Memory)
          Spacer(Modifier.height(8.dp))
          pinout.forEach { row ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1.3f)) {
                Text("${row.subsystem} • ${row.signal}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(row.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
              ) {
                Text(
                  text = row.gpio,
                  fontFamily = JetBrainsMonoFont,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun FlashStepRow(step: String, text: String) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 4.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Box(
      modifier = Modifier
        .size(22.dp)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.primaryContainer),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = step,
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    Spacer(Modifier.width(10.dp))
    Text(
      text = text,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f),
    )
  }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
  cm?.setPrimaryClip(ClipData.newPlainText(label, text))
  Toast.makeText(context, "Đã sao chép $label", Toast.LENGTH_SHORT).show()
}
