package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.runtime.HudRuntime
import com.example.service.AccessibilityAutoEnable
import com.example.service.NavigationNotificationHub
import com.example.service.RepinavBubble
import com.example.ui.theme.JetBrainsMonoFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private data class InstalledAppEntry(
  val packageName: String,
  val label: String,
  val icon: ImageBitmap?,
)

@Composable
fun BubbleSettingsCard() {
  val context = LocalContext.current
  val hud by HudRuntime.hudState.collectAsStateWithLifecycle()
  val listenerStatus by NavigationNotificationHub.status.collectAsStateWithLifecycle()
  val a11yConnected = listenerStatus.accessibilityConnected

  var enabled by remember { mutableStateOf(RepinavBubble.isEnabled(context)) }
  var sizeDp by remember { mutableIntStateOf(RepinavBubble.getSizeDp(context)) }
  var excludedPkgs by remember { mutableStateOf(RepinavBubble.getExcludedPackages(context)) }
  var autoA11y by remember { mutableStateOf(AccessibilityAutoEnable.isOn(context)) }
  var showAppsDialog by remember { mutableStateOf(false) }

  val hasOverlay = remember(showAppsDialog, enabled) { Settings.canDrawOverlays(context) }

  CockpitCard {
    SectionHeader(
      title = "Bong bóng tốc độ khi chạy ẩn",
      icon = Icons.Rounded.PictureInPictureAlt,
    )
    Spacer(Modifier.height(10.dp))

    // Enable switch row
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
        Text("Hiện bong bóng nổi", style = MaterialTheme.typography.bodyMedium)
        Text(
          text = if (hasOverlay) {
            "Kéo để di chuyển, chạm để mở lại app"
          } else {
            "Chưa cấp quyền hiển thị trên ứng dụng khác"
          },
          style = MaterialTheme.typography.labelSmall,
          color = if (hasOverlay) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
      }
      Switch(
        checked = enabled,
        onCheckedChange = {
          enabled = it
          RepinavBubble.setEnabled(context, it)
        },
        modifier = Modifier.testTag("bubble_enabled_switch"),
      )
    }

    Spacer(Modifier.height(12.dp))

    // Live preview area
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(16.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 120.dp, max = 212.dp)
          .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
      ) {
        CompactSpeedBubble(
          hud = hud,
          sizeDp = sizeDp.dp,
          samplePreview = true,
        )
      }
    }

    Spacer(Modifier.height(12.dp))

    // Size slider
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text("Kích thước bong bóng", style = MaterialTheme.typography.bodyMedium)
      Text(
        text = "$sizeDp dp",
        fontFamily = JetBrainsMonoFont,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    Slider(
      value = sizeDp.toFloat(),
      onValueChange = { raw ->
        val snapped = raw.roundToInt().coerceIn(RepinavBubble.MIN_SIZE_DP, RepinavBubble.MAX_SIZE_DP)
        sizeDp = snapped
        RepinavBubble.setSizeDp(context, snapped)
      },
      valueRange = RepinavBubble.MIN_SIZE_DP.toFloat()..RepinavBubble.MAX_SIZE_DP.toFloat(),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("bubble_size_slider"),
    )

    // Quick size preset buttons
    val presets = listOf(72 to "Rất nhỏ", 92 to "Nhỏ", 116 to "Vừa", 148 to "Lớn")
    SingleChoiceSegmentedButtonRow(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp),
    ) {
      presets.forEachIndexed { idx, (presetDp, label) ->
        SegmentedButton(
          selected = sizeDp in (presetDp - 4)..(presetDp + 4),
          onClick = {
            sizeDp = presetDp
            RepinavBubble.setSizeDp(context, presetDp)
          },
          shape = SegmentedButtonDefaults.itemShape(idx, presets.size),
          icon = {},
          modifier = Modifier.testTag("bubble_size_preset_$presetDp"),
        ) {
          Text(
            text = label,
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.labelSmall,
          )
        }
      }
    }

    Spacer(Modifier.height(12.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    Spacer(Modifier.height(12.dp))

    // Excluded apps picker row
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .clip(RoundedCornerShape(14.dp))
        .clickable { showAppsDialog = true }
        .testTag("bubble_excluded_apps_button"),
      shape = RoundedCornerShape(14.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Rounded.VisibilityOff,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Ứng dụng không hiện bong bóng",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
          )
          Text(
            text = when {
              excludedPkgs.isEmpty() -> "Đang hiện trên tất cả ứng dụng"
              else -> "Đang ẩn trên ${excludedPkgs.size} ứng dụng"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (excludedPkgs.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
          )
          if (!a11yConnected && excludedPkgs.isNotEmpty()) {
            Text(
              text = "Bật dịch vụ Trợ năng để tự động nhận diện ứng dụng đang mở",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
          contentDescription = "Chọn ứng dụng",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(Modifier.height(10.dp))

    // Existing AccessibilityAutoEnable switch
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
        Text(
          text = "Tự bật lại Trợ năng",
          style = MaterialTheme.typography.bodyMedium,
        )
        Text(
          text = if (AccessibilityAutoEnable.hasPermission(context)) {
            "Đã cấp quyền tự bật lại khi bị tắt"
          } else {
            "Chưa cấp quyền bằng adb"
          },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Switch(
        checked = autoA11y,
        onCheckedChange = {
          autoA11y = it
          AccessibilityAutoEnable.setOn(context, it)
        },
        modifier = Modifier.testTag("auto_a11y_switch"),
      )
    }

    Spacer(Modifier.height(4.dp))

    TextButton(
      onClick = {
        runCatching {
          context.startActivity(
            Intent(
              Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
              Uri.parse("package:" + context.packageName),
            )
          )
        }
      },
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag("overlay_permission_button"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Cấp quyền hiển thị trên ứng dụng khác")
      }
    }

    TextButton(
      onClick = {
        runCatching {
          context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
      },
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag("battery_optimization_button"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Tắt tối ưu pin (giữ Trợ năng không bị ngắt)")
      }
    }
  }

  if (showAppsDialog) {
    ExcludedAppsDialog(
      initialExcluded = excludedPkgs,
      onUpdateExcluded = { next ->
        excludedPkgs = next
        RepinavBubble.setExcludedPackages(context, next)
      },
      onDismiss = { showAppsDialog = false },
    )
  }
}

@Composable
private fun ExcludedAppsDialog(
  initialExcluded: Set<String>,
  onUpdateExcluded: (Set<String>) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  var apps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }
  var loading by remember { mutableStateOf(true) }
  var query by remember { mutableStateOf("") }
  var selected by remember { mutableStateOf(initialExcluded) }

  LaunchedEffect(Unit) {
    apps = withContext(Dispatchers.IO) {
      loadLaunchableApps(context, initialExcluded)
    }
    loading = false
  }

  val filtered = remember(apps, query, selected) {
    val q = query.trim()
    val base = if (q.isEmpty()) {
      apps
    } else {
      apps.filter {
        it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
      }
    }
    base.sortedWith(
      compareByDescending<InstalledAppEntry> { it.packageName in selected }
        .thenBy { it.label.lowercase() }
    )
  }

  val allFilteredSelected = remember(filtered, selected) {
    filtered.isNotEmpty() && filtered.all { it.packageName in selected }
  }

  val toggleSelectAllFiltered = {
    val visiblePkgs = filtered.map { it.packageName }.toSet()
    val next = if (allFilteredSelected) selected - visiblePkgs else selected + visiblePkgs
    selected = next
    onUpdateExcluded(next)
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 24.dp),
      shape = RoundedCornerShape(24.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      tonalElevation = 4.dp,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 580.dp)
          .padding(16.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
              imageVector = Icons.Rounded.Apps,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Column {
              Text(
                text = "Ẩn bong bóng trên ứng dụng",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = if (!loading && apps.isNotEmpty()) {
                  "Đã chọn ${selected.size}/${apps.size} ứng dụng"
                } else {
                  "Đã chọn ${selected.size} ứng dụng"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "Đóng")
          }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("excluded_apps_search_input"),
          placeholder = { Text("Tìm tên hoặc gói ứng dụng") },
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
          trailingIcon = {
            if (query.isNotEmpty()) {
              IconButton(onClick = { query = "" }) {
                Icon(Icons.Rounded.Close, contentDescription = "Xóa từ khóa")
              }
            }
          },
          singleLine = true,
          shape = RoundedCornerShape(14.dp),
        )

        Spacer(Modifier.height(6.dp))

        if (!loading && filtered.isNotEmpty()) {
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .clip(RoundedCornerShape(12.dp))
              .clickable(onClick = toggleSelectAllFiltered)
              .testTag("excluded_apps_select_all_row"),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = if (query.trim().isEmpty()) {
                  "Chọn tất cả (${filtered.size})"
                } else {
                  "Chọn tất cả kết quả (${filtered.size})"
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
              )
              Checkbox(
                checked = allFilteredSelected,
                onCheckedChange = { toggleSelectAllFiltered() },
                modifier = Modifier.testTag("excluded_apps_select_all_checkbox"),
              )
            }
          }
          Spacer(Modifier.height(6.dp))
        }

        Box(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = true),
        ) {
          when {
            loading -> {
              Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
              }
            }
            filtered.isEmpty() -> {
              Box(modifier = Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                Text(
                  text = "Không tìm thấy ứng dụng phù hợp",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            else -> {
              LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                items(filtered, key = { it.packageName }) { entry ->
                  val checked = entry.packageName in selected
                  val toggle = {
                    val next = if (checked) selected - entry.packageName else selected + entry.packageName
                    selected = next
                    onUpdateExcluded(next)
                  }
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .heightIn(min = 56.dp)
                      .clip(RoundedCornerShape(12.dp))
                      .clickable(onClick = toggle)
                      .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    if (entry.icon != null) {
                      Image(
                        bitmap = entry.icon,
                        contentDescription = entry.label,
                        modifier = Modifier
                          .size(36.dp)
                          .clip(RoundedCornerShape(9.dp)),
                      )
                    } else {
                      Surface(
                        modifier = Modifier.size(36.dp),
                        shape = RoundedCornerShape(9.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                      ) {
                        Box(contentAlignment = Alignment.Center) {
                          Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = entry.label,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                          )
                        }
                      }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = entry.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      Text(
                        text = entry.packageName,
                        fontFamily = JetBrainsMonoFont,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                    Checkbox(
                      checked = checked,
                      onCheckedChange = { toggle() },
                    )
                  }
                }
              }
            }
          }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TextButton(
            onClick = {
              selected = emptySet()
              onUpdateExcluded(emptySet())
            },
            enabled = selected.isNotEmpty(),
            modifier = Modifier.heightIn(min = 48.dp).testTag("excluded_apps_clear_button"),
          ) {
            Text("Bỏ chọn hết")
          }
          TextButton(
            onClick = onDismiss,
            modifier = Modifier.heightIn(min = 48.dp).testTag("excluded_apps_done_button"),
          ) {
            Text("Xong", fontWeight = FontWeight.SemiBold)
          }
        }
      }
    }
  }
}

private fun loadLaunchableApps(context: Context, alreadyExcluded: Set<String>): List<InstalledAppEntry> {
  val pm = context.packageManager
  val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
  @Suppress("DEPRECATION")
  val resolved = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
  val byPkg = linkedMapOf<String, InstalledAppEntry>()

  for (info in resolved) {
    val pkg = info.activityInfo?.packageName ?: continue
    if (pkg == context.packageName || byPkg.containsKey(pkg)) continue
    val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg).ifBlank { pkg }
    val icon = runCatching { drawableToImageBitmap(info.loadIcon(pm)) }.getOrNull()
    byPkg[pkg] = InstalledAppEntry(packageName = pkg, label = label, icon = icon)
  }

  for (pkg in alreadyExcluded) {
    if (pkg == context.packageName || byPkg.containsKey(pkg)) continue
    val label = runCatching {
      val appInfo = pm.getApplicationInfo(pkg, PackageManager.MATCH_DEFAULT_ONLY)
      pm.getApplicationLabel(appInfo).toString()
    }.getOrDefault(pkg)
    val icon = runCatching { drawableToImageBitmap(pm.getApplicationIcon(pkg)) }.getOrNull()
    byPkg[pkg] = InstalledAppEntry(packageName = pkg, label = label, icon = icon)
  }

  return byPkg.values.toList()
}

private fun drawableToImageBitmap(drawable: Drawable, sizePx: Int = 96): ImageBitmap {
  val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(bitmap)
  drawable.setBounds(0, 0, sizePx, sizePx)
  drawable.draw(canvas)
  return bitmap.asImageBitmap()
}
