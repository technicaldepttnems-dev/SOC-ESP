package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.map.GeoPoint
import com.example.map.PlaceSearchResult
import com.example.map.RouteStep
import com.example.map.WebMercator
import com.example.ui.theme.JetBrainsMonoFont
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun MapSearchCard(
  query: String,
  onQueryChange: (String) -> Unit,
  onSearchSubmit: () -> Unit,
  isSearching: Boolean,
  isRouting: Boolean,
  results: List<PlaceSearchResult>,
  searchError: String?,
  vehiclePoint: GeoPoint,
  selectedDestLabel: String?,
  onSelectResult: (PlaceSearchResult) -> Unit,
  onFetchRouteFromInput: () -> Unit,
  onOpenGoogleMapsNav: () -> Unit,
  autoLinkGoogleMaps: Boolean,
  onToggleAutoLinkGoogleMaps: (Boolean) -> Unit,
  onClearQuery: () -> Unit,
) {
  CockpitCard {
    OutlinedTextField(
      value = query,
      onValueChange = onQueryChange,
      placeholder = {
        Text(
          text = "Nhập nơi đến hoặc dán link Google Maps...",
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      },
      leadingIcon = {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
      },
      trailingIcon = {
        if (isSearching || isRouting) {
          CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        } else if (query.isNotEmpty()) {
          IconButton(onClick = onClearQuery, modifier = Modifier.testTag("map_search_clear_btn")) {
            Icon(Icons.Rounded.Close, contentDescription = "Xóa tìm kiếm")
          }
        }
      },
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
      keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
      modifier = Modifier.fillMaxWidth().testTag("map_search_input"),
    )

    if (!searchError.isNullOrBlank()) {
      Spacer(Modifier.height(6.dp))
      Text(
        text = searchError,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    // Live autocomplete suggestions list
    AnimatedVisibility(visible = results.isNotEmpty()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
      ) {
        Column {
          results.forEachIndexed { idx, item ->
            val distM = WebMercator.haversineMeters(vehiclePoint, item.point)
            val distText = if (distM >= 1000.0) {
              String.format(Locale.US, "%.1f km", distM / 1000.0)
            } else {
              "${distM.roundToInt()} m"
            }
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable { onSelectResult(item) }
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("map_search_result_$idx"),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.LocationOn,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.name,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = item.subtitle,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Spacer(Modifier.width(8.dp))
              Text(
                text = distText,
                fontFamily = JetBrainsMonoFont,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            if (idx < results.lastIndex) {
              HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            }
          }
        }
      }
    }

    Spacer(Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Button(
        onClick = onFetchRouteFromInput,
        enabled = !isSearching && !isRouting && (query.trim().length >= 2 || !selectedDestLabel.isNullOrBlank()),
        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("map_fetch_route_btn"),
      ) {
        Icon(Icons.Rounded.AltRoute, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        val label = when {
          isSearching || isRouting -> "Đang tìm..."
          query.contains("http", ignoreCase = true) -> "Lấy link"
          !selectedDestLabel.isNullOrBlank() && query.isBlank() -> "Vẽ tuyến 2.5D"
          else -> "Vẽ tuyến 2.5D"
        }
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      FilledTonalButton(
        onClick = onOpenGoogleMapsNav,
        enabled = query.trim().length >= 2 || !selectedDestLabel.isNullOrBlank(),
        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("map_open_gmaps_btn"),
      ) {
        Icon(Icons.Rounded.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Google Maps", maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }

    Spacer(Modifier.height(8.dp))
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = if (autoLinkGoogleMaps) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
      } else {
        MaterialTheme.colorScheme.surfaceContainer
      },
      border = BorderStroke(
        1.dp,
        if (autoLinkGoogleMaps) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
      ),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Tự liên kết Google Maps khi chọn điểm",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Tự chọn đường trên Google Maps & tự tính lại khi đi lệch (Vector 2.5D + ESP32 vẫn chạy song song).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
          checked = autoLinkGoogleMaps,
          onCheckedChange = onToggleAutoLinkGoogleMaps,
          modifier = Modifier.testTag("map_auto_link_gmaps_switch"),
        )
      }
    }
    Spacer(Modifier.height(4.dp))
    Text(
      text = "Nhập tên nơi đến hoặc dán link Google Maps — khi đi lệch >35m, tuyến đường sẽ tự động chỉnh lại.",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
fun RouteStepsList(steps: List<RouteStep>) {
  if (steps.isEmpty()) return
  var expanded by remember { mutableStateOf(false) }
  val visibleSteps = if (expanded) steps else steps.take(3)

  Spacer(Modifier.height(10.dp))
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
      visibleSteps.forEachIndexed { idx, step ->
        val distText = if (step.distanceMeters >= 1000.0) {
          String.format(Locale.US, "%.1f km", step.distanceMeters / 1000.0)
        } else if (step.distanceMeters >= 1.0) {
          "${step.distanceMeters.roundToInt()} m"
        } else {
          ""
        }
        Row(
          modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = maneuverIcon(step.maneuverType, step.modifier),
            contentDescription = null,
            tint = if (step.maneuverType == "arrive") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
          Spacer(Modifier.width(10.dp))
          Text(
            text = step.instruction,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
          )
          if (distText.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
              text = distText,
              fontFamily = JetBrainsMonoFont,
              fontSize = 10.sp,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        if (idx < visibleSteps.lastIndex) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
        }
      }
      if (steps.size > 3) {
        TextButton(
          onClick = { expanded = !expanded },
          modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).testTag("map_steps_expand_btn"),
        ) {
          Text(if (expanded) "Thu gọn hướng dẫn" else "Xem tất cả ${steps.size} bước rẽ")
          Spacer(Modifier.width(4.dp))
          Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

private fun maneuverIcon(type: String, modifier: String): ImageVector = when {
  type == "arrive" -> Icons.Rounded.Flag
  type == "roundabout" || type == "rotary" || type == "exit roundabout" -> Icons.Rounded.RoundaboutRight
  modifier == "uturn" -> Icons.Rounded.UTurnLeft
  modifier == "sharp left" -> Icons.Rounded.TurnSharpLeft
  modifier == "left" -> Icons.Rounded.TurnLeft
  modifier == "slight left" -> Icons.Rounded.TurnSlightLeft
  modifier == "sharp right" -> Icons.Rounded.TurnSharpRight
  modifier == "right" -> Icons.Rounded.TurnRight
  modifier == "slight right" -> Icons.Rounded.TurnSlightRight
  else -> Icons.Rounded.Straight
}
