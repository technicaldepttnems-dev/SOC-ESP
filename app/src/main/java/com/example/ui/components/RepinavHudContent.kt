package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.HudState
import com.example.model.RepinavBgMode
import com.example.model.RoadSignType
import com.example.ui.theme.BeVietnamProFont
import kotlinx.coroutines.delay

private val RepinavGreen = Color(0xFF0F8A4D)
private val RepinavRed = Color(0xFFD62828)

private data class RepinavPalette(
  val bg: Color,
  val halo: Color,
  val speedNum: Color,
  val textMain: Color,
  val textMuted: Color,
  val btnBg: Color,
  val btnBorder: Color,
  val iconColor: Color,
  val laneMain: Color,
  val lanePale: Color,
  val dash: Color,
)

private fun repinavPalette(mode: RepinavBgMode): RepinavPalette = when (mode) {
  RepinavBgMode.WHITE -> RepinavPalette(
    bg = Color.White,
    halo = Color(0xFFE8EDF2),
    speedNum = Color(0xFF0B1320),
    textMain = Color(0xFF1E293B),
    textMuted = Color(0xFF5B6777),
    btnBg = Color(0xFFF1F5F9),
    btnBorder = Color(0xFFE2E8F0),
    iconColor = Color(0xFF334155),
    laneMain = Color(0xFF2998E8),
    lanePale = Color(0xFFDCF2FE),
    dash = Color(0xFF8FD0F8),
  )
  RepinavBgMode.CYAN_LIGHT -> RepinavPalette(
    bg = Color(0xFFDDF8FC),
    halo = Color(0xFFBCECF2),
    speedNum = Color(0xFF06323E),
    textMain = Color(0xFF0D3B48),
    textMuted = Color(0xFF356270),
    btnBg = Color(0xFFC5F0F6),
    btnBorder = Color(0xFF9CE0EA),
    iconColor = Color(0xFF0E4A5A),
    laneMain = Color(0xFF0891B2),
    lanePale = Color(0xFF99E6F2),
    dash = Color(0xFF38BDD1),
  )
  RepinavBgMode.CYAN_DARK -> RepinavPalette(
    bg = Color(0xFF062C36),
    halo = Color(0xFF0E4D5C),
    speedNum = Color(0xFFE6FCFF),
    textMain = Color(0xFFF0FDFF),
    textMuted = Color(0xFF8AD8E6),
    btnBg = Color(0xFF0D4755),
    btnBorder = Color(0xFF17697C),
    iconColor = Color(0xFFCCF4FA),
    laneMain = Color(0xFF22D3EE),
    lanePale = Color(0xFF0E4E5C),
    dash = Color(0xFF67E8F9),
  )
}

/**
 * Pixel-faithful REPINAV scooter HUD UI matching both the user reference
 * screenshot and the 16-bit RGB565 ESP32-2432S028 firmware renderer.
 */
@Composable
fun RepinavHudContent(
  hud: HudState,
  bleConnected: Boolean,
  wifiConnected: Boolean,
  landscape: Boolean,
  fullScreen: Boolean = false,
  onToggleLayout: () -> Unit,
  onToggleMute: () -> Unit,
  onOpenMaps: () -> Unit,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isMoving = hud.speedValue > 2
  val transition = rememberInfiniteTransition(label = "repinav_lane")
  val dashProgress by transition.animateFloat(
    initialValue = 0f,
    targetValue = if (isMoving) 1f else 0f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 1200, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "lane_dash",
  )

  val activeNav = hud.distanceValue > 0
  val alertLevel = speedAlertLevel(hud.speedValue, hud.speedLimit)
  var roadBlinkOn by remember { mutableStateOf(false) }
  LaunchedEffect(alertLevel) {
    if (alertLevel == SpeedAlertLevel.NONE) {
      roadBlinkOn = false
      return@LaunchedEffect
    }
    val intervalMs = alertBlinkIntervalMs(alertLevel)
    while (true) {
      roadBlinkOn = true
      delay(intervalMs)
      roadBlinkOn = false
      delay(intervalMs)
    }
  }

  val pal = repinavPalette(hud.repinavBg)
  val scale = if (fullScreen) 1.45f else 1f
  val circleSize = if (landscape) 58.dp else (74.dp * scale)
  val sideBtnSize = if (landscape) 30.dp else (34.dp * scale)
  val bottomBtnSize = if (landscape) 30.dp else (34.dp * scale)
  val speedFont = if (landscape) 36.sp else (42.sp * scale)

  Box(
    modifier = modifier
      .fillMaxSize()
      .background(pal.bg),
  ) {
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = if (fullScreen) 18.dp else 10.dp, vertical = if (fullScreen) 16.dp else 8.dp),
    ) {
    Column(
      modifier = Modifier.fillMaxSize(),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      // Top Header: green/red connection dot (above speed limit) + centered clock
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = if (fullScreen) 2.dp else 0.dp),
      ) {
        val dotSize = if (fullScreen) 14.dp else 9.dp
        val dotHalo = if (fullScreen) 3.dp else 2.dp
        Box(
          modifier = Modifier
            .align(Alignment.CenterStart)
            .padding(start = (circleSize - (dotSize + dotHalo * 2)) / 2)
            .size(dotSize + dotHalo * 2)
            .clip(CircleShape)
            .background(pal.halo)
            .semantics {
              contentDescription = if (bleConnected) "Đã kết nối" else "Chưa kết nối"
            },
          contentAlignment = Alignment.Center,
        ) {
          Box(
            modifier = Modifier
              .size(dotSize)
              .clip(CircleShape)
              .background(if (bleConnected) Color(0xFF22C55E) else Color(0xFFEF4444)),
          )
        }
        Text(
          text = hud.clockText,
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Medium,
          fontSize = if (fullScreen) 16.sp else 11.sp,
          color = pal.textMain,
          modifier = Modifier.align(Alignment.Center),
        )
      }

      // Top Widget Row: Solid Red Speed Limit Circle | Big Speed | Layers + Volume
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = if (landscape) 0.dp else (4.dp * scale)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        // Left: biển tốc độ tối đa giống Gofa (dự phòng: vòng tròn đỏ cũ)
        val limitIcon = com.example.model.GofaIcons.speedIcon(hud.speedLimit)
        if (limitIcon >= 0) GofaIconImage(limitIcon, circleSize) else Box(
          modifier = Modifier
            .size(circleSize)
            .shadow(elevation = 6.dp, shape = CircleShape, spotColor = Color.Black.copy(alpha = 0.16f))
            .clip(CircleShape)
            .background(Color.White)
            .padding(2.dp)
            .clip(CircleShape)
            .background(RepinavRed)
            .semantics {
              contentDescription = if (hud.speedLimit > 0) {
                "Tốc độ tối đa ${hud.speedLimit}"
              } else {
                "Chưa có giới hạn tốc độ"
              }
            },
          contentAlignment = Alignment.Center,
        ) {
          if (hud.speedLimit <= 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(if (fullScreen) 8.dp else 5.dp)) {
              Box(
                modifier = Modifier
                  .size(width = if (fullScreen) 18.dp else 11.dp, height = if (fullScreen) 4.5.dp else 3.dp)
                  .clip(RoundedCornerShape(2.dp))
                  .background(Color.White),
              )
              Box(
                modifier = Modifier
                  .size(width = if (fullScreen) 18.dp else 11.dp, height = if (fullScreen) 4.5.dp else 3.dp)
                  .clip(RoundedCornerShape(2.dp))
                  .background(Color.White),
              )
            }
          } else {
            Text(
              text = "${hud.speedLimit}",
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Bold,
              fontSize = if (hud.speedLimit >= 100) (if (fullScreen) 24.sp else 18.sp) else (if (fullScreen) 30.sp else 22.sp),
              color = Color.White,
            )
          }
        }

        // Center: Giant Speed Numeral + Unit
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            text = "${hud.speedValue}",
            fontFamily = BeVietnamProFont,
            fontWeight = FontWeight.Normal,
            fontSize = speedFont,
            lineHeight = speedFont,
            color = pal.speedNum,
          )
          Text(
            text = hud.speedUnit,
            fontFamily = BeVietnamProFont,
            fontWeight = FontWeight.Medium,
            fontSize = if (fullScreen) 16.sp else 11.sp,
            color = pal.textMain,
          )
        }

        // Right: Stacked Green Layers Button + Gray Speaker Button
        Column(verticalArrangement = Arrangement.spacedBy(if (fullScreen) 10.dp else 6.dp)) {
          Box(
            modifier = Modifier
              .testTag(if (fullScreen) "repinav_fs_layers_btn" else "repinav_layers_btn")
              .minimumInteractiveComponentSize()
              .size(sideBtnSize)
              .clip(RoundedCornerShape(if (fullScreen) 12.dp else 8.dp))
              .background(RepinavGreen)
              .clickable(onClick = onToggleLayout)
              .semantics { contentDescription = "Chuyển giao diện Classic HUD / REPINAV" },
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.Layers,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(sideBtnSize * 0.56f),
            )
          }
          Box(
            modifier = Modifier
              .testTag(if (fullScreen) "repinav_fs_mute_btn" else "repinav_mute_btn")
              .minimumInteractiveComponentSize()
              .size(sideBtnSize)
            .clip(RoundedCornerShape(if (fullScreen) 12.dp else 8.dp))
            .background(pal.btnBg)
            .clickable(onClick = onToggleMute)
            .semantics { contentDescription = if (hud.voiceMuted) "Bật âm thanh cảnh báo" else "Tắt tiếng cảnh báo" },
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = if (hud.voiceMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
              contentDescription = null,
              tint = if (hud.voiceMuted) RepinavRed else RepinavGreen,
              modifier = Modifier.size(sideBtnSize * 0.56f),
            )
          }
        }
      }

      // Center Perspective Sky-Blue Highway Lane + Exact Rear-View Scooter
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f)
          .padding(vertical = if (landscape) 2.dp else (6.dp * scale)),
        contentAlignment = Alignment.BottomCenter,
      ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          val w = size.width
          val h = size.height
          val topY = h * 0.06f
          val botY = h * 0.98f
          val topLeftX = if (landscape) w * 0.36f else w * 0.34f
          val botLeftX = if (landscape) w * 0.16f else w * 0.06f
          val topRightX = w - topLeftX
          val botRightX = w - botLeftX
          val strokeW = if (fullScreen) 12f else 6.5f

          val alertBaseColor = speedAlertColor(alertLevel)
          if (alertLevel != SpeedAlertLevel.NONE && alertBaseColor != null) {
            val roadPath = Path().apply {
              moveTo(topLeftX, topY)
              lineTo(topRightX, topY)
              lineTo(botRightX, botY)
              lineTo(botLeftX, botY)
              close()
            }
            val topAlpha = if (roadBlinkOn) 0.18f else 0.07f
            val midAlpha = if (roadBlinkOn) 0.36f else 0.18f
            val botAlpha = if (roadBlinkOn) 0.50f else 0.28f
            val roadBrush = Brush.verticalGradient(
              0f to alertBaseColor.copy(alpha = topAlpha),
              0.55f to alertBaseColor.copy(alpha = midAlpha),
              1f to alertBaseColor.copy(alpha = botAlpha),
              startY = topY,
              endY = botY,
            )
            drawPath(path = roadPath, brush = roadBrush)
          }

          val laneBrush = when (alertLevel) {
            SpeedAlertLevel.YELLOW -> Brush.verticalGradient(
              0f to Color(0xFFFEF08A),
              0.55f to Color(0xFFEAB308),
              0.85f to Color(0xFFEAB308),
              1f to Color(0xFFFEF08A),
              startY = topY,
              endY = botY,
            )
            SpeedAlertLevel.ORANGE -> Brush.verticalGradient(
              0f to Color(0xFFFED7AA),
              0.55f to Color(0xFFFF7A00),
              0.85f to Color(0xFFFF7A00),
              1f to Color(0xFFFED7AA),
              startY = topY,
              endY = botY,
            )
            SpeedAlertLevel.RED -> Brush.verticalGradient(
              0f to Color(0xFFFFB3BC),
              0.55f to Color(0xFFFF172E),
              0.85f to Color(0xFFFF172E),
              1f to Color(0xFFFFB3BC),
              startY = topY,
              endY = botY,
            )
            SpeedAlertLevel.NONE -> Brush.verticalGradient(
              0f to pal.lanePale,
              0.55f to pal.laneMain,
              0.85f to pal.laneMain,
              1f to pal.lanePale,
              startY = topY,
              endY = botY,
            )
          }

          drawLine(laneBrush, Offset(topLeftX, topY), Offset(botLeftX, botY), strokeWidth = strokeW, cap = StrokeCap.Round)
          drawLine(laneBrush, Offset(topRightX, topY), Offset(botRightX, botY), strokeWidth = strokeW, cap = StrokeCap.Round)

          // Inner subtle perspective dashes (static screenshot positions when stopped)
          val dashColor = when (alertLevel) {
            SpeedAlertLevel.YELLOW -> Color(0xFFFEF9C3)
            SpeedAlertLevel.ORANGE -> Color(0xFFFFEDD5)
            SpeedAlertLevel.RED -> Color(0xFFFFD6DC)
            SpeedAlertLevel.NONE -> pal.dash
          }
          listOf(0.24f, 0.72f).forEach { base ->
            val tStart = if (isMoving) (base + dashProgress) % 0.88f else base
            val tEnd = (tStart + 0.11f).coerceAtMost(0.96f)
            val y0 = topY + (botY - topY) * tStart
            val y1 = topY + (botY - topY) * tEnd
            val inset = if (fullScreen) 24f else 13f
            val lx0 = topLeftX + (botLeftX - topLeftX) * tStart + inset
            val lx1 = topLeftX + (botLeftX - topLeftX) * tEnd + inset * 1.15f
            val rx0 = topRightX + (botRightX - topRightX) * tStart - inset
            val rx1 = topRightX + (botRightX - topRightX) * tEnd - inset * 1.15f
            drawLine(dashColor, Offset(lx0, y0), Offset(lx1, y1), strokeWidth = strokeW * 0.42f, cap = StrokeCap.Round)
            drawLine(dashColor, Offset(rx0, y0), Offset(rx1, y1), strokeWidth = strokeW * 0.42f, cap = StrokeCap.Round)
          }
        }

        Image(
          painter = painterResource(R.drawable.img_repinav_scooter),
          contentDescription = "Xe máy nhìn từ phía sau",
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .fillMaxSize(if (landscape) 0.88f else 0.82f)
            .padding(top = if (landscape) 8.dp else 18.dp),
        )

        // LEFT (under red speed limit): Camera / traffic-light alert with distance pill BELOW icon
        if (hud.camIcon >= 0) {
          GofaSlot(hud.camIcon, hud.cameraDistanceMeters, fullScreen, pal.textMain, Modifier.align(Alignment.TopStart))
        } else if (hud.cameraAlert.isCameraAlert()) {
          val camSize = if (landscape) 48.dp else if (fullScreen) 68.dp else 46.dp
          CameraAlertBadge(
            sign = hud.cameraAlert,
            distanceMeters = hud.cameraDistanceMeters,
            badgeSize = camSize,
            primary = pal.laneMain,
            secondary = RepinavGreen,
            surfaceAlt = pal.btnBg,
            pillBelow = true,
            modifier = Modifier
              .align(Alignment.TopStart)
              .padding(start = if (fullScreen) 2.dp else 0.dp, top = if (landscape) 0.dp else 2.dp)
              .semantics {
                contentDescription = "Cảnh báo ${hud.cameraAlert.labelVi} ${hud.cameraDistanceMeters} mét"
              },
          )
        }
        // RIGHT (under speaker icon, enlarged): All other road signs with distance pill BELOW icon
        if (hud.signIcon >= 0) {
          GofaSlot(hud.signIcon, hud.signDistanceMeters, fullScreen, pal.textMain, Modifier.align(Alignment.TopEnd))
        } else if (hud.roadSign != RoadSignType.NONE && !hud.roadSign.isCameraAlert()) {
          val signSize = if (landscape) 54.dp else if (fullScreen) 80.dp else 52.dp
          RoadSignAlertBadge(
            sign = hud.roadSign,
            distanceMeters = hud.signDistanceMeters,
            badgeSize = signSize,
            primary = pal.laneMain,
            secondary = RepinavGreen,
            surfaceAlt = pal.btnBg,
            pillBelow = true,
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(end = if (fullScreen) 2.dp else 0.dp, top = if (landscape) 0.dp else 2.dp)
              .semantics {
                contentDescription = "Biển báo ${hud.roadSign.labelVi} ${hud.signDistanceMeters} mét"
              },
          )
        }
      }

      // Bottom Row: Green Add-Location Pin | Vietnamese Live Map Status | Gray Gear
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Box(
          modifier = Modifier
            .testTag(if (fullScreen) "repinav_fs_pin_btn" else "repinav_pin_btn")
            .minimumInteractiveComponentSize()
            .size(bottomBtnSize)
            .clip(CircleShape)
            .background(RepinavGreen)
            .clickable(onClick = onOpenMaps)
            .semantics { contentDescription = "Hướng dẫn đường: ${hud.maneuver.labelVi}" },
          contentAlignment = Alignment.Center,
        ) {
          ManeuverArrowCanvas(
            maneuver = hud.maneuver,
            color = Color.White,
            bgColor = RepinavGreen,
            size = bottomBtnSize * 0.62f,
          )
        }

        val streetText = hud.streetLabel.trim().takeIf {
          it.isNotBlank() && it != "Chưa chọn điểm đến"
        }
        Column(
          modifier = Modifier
            .weight(1f)
            .padding(horizontal = if (fullScreen) 10.dp else 6.dp),
          horizontalAlignment = if (activeNav || streetText != null) Alignment.Start else Alignment.CenterHorizontally,
        ) {
          if (!activeNav && streetText == null) {
            Text(
              text = "Connect app & ESP32",
              fontFamily = BeVietnamProFont,
              fontSize = if (fullScreen) 14.sp else 9.sp,
              color = pal.textMain,
              textAlign = TextAlign.Center,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = when {
                bleConnected -> "Live Map • BLE"
                wifiConnected -> "Live Map • Wi-Fi"
                else -> "Live Map"
              },
              fontFamily = BeVietnamProFont,
              fontSize = if (fullScreen) 13.sp else 8.5.sp,
              color = pal.textMuted,
              textAlign = TextAlign.Center,
              maxLines = 1,
            )
          } else if (activeNav && streetText != null) {
            Text(
              text = "${hud.distanceValue} ${hud.distanceUnit}",
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Medium,
              fontSize = if (fullScreen) 16.sp else 11.sp,
              lineHeight = if (fullScreen) 19.sp else 13.sp,
              color = pal.textMain,
              maxLines = 1,
            )
            Text(
              text = streetText,
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Medium,
              fontSize = if (fullScreen) 16.sp else 11.sp,
              lineHeight = if (fullScreen) 19.sp else 13.sp,
              color = pal.textMain,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          } else if (activeNav) {
            Text(
              text = "${hud.distanceValue} ${hud.distanceUnit}",
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Medium,
              fontSize = if (fullScreen) 16.sp else 11.sp,
              color = pal.textMain,
              maxLines = 1,
            )
          } else if (streetText != null) {
            Text(
              text = streetText,
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Medium,
              fontSize = if (fullScreen) 17.sp else 11.5.sp,
              color = pal.textMain,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Box(
          modifier = Modifier
            .testTag(if (fullScreen) "repinav_fs_settings_btn" else "repinav_settings_btn")
            .minimumInteractiveComponentSize()
            .size(bottomBtnSize)
            .clip(CircleShape)
            .background(pal.btnBg)
            .border(0.5.dp, pal.btnBorder, CircleShape)
            .clickable(onClick = onOpenSettings)
            .semantics { contentDescription = "Mở cài đặt cảm ứng ESP32" },
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = null,
            tint = pal.iconColor,
            modifier = Modifier.size(bottomBtnSize * 0.56f),
          )
        }
      }
    }
    }
    GofaAlertPopup(
      hud = hud,
      iconSize = if (fullScreen) 190.dp else 110.dp,
      modifier = Modifier.align(Alignment.Center),
    )
    if (fullScreen) {
      OverspeedFlashBorder(
        level = alertLevel,
        strokeWidth = 8.dp,
        cornerRadius = 0.dp,
        modifier = Modifier.matchParentSize(),
      )
    }
  }
}

@Composable
private fun GofaSlot(id: Int, distance: Int, fullScreen: Boolean, textColor: Color, modifier: Modifier) {
  Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    GofaIconImage(id, if (fullScreen) 72.dp else 46.dp)
    if (distance > 0) {
      Text(
        text = formatGofaDistance(distance),
        fontFamily = BeVietnamProFont,
        fontWeight = FontWeight.Medium,
        fontSize = if (fullScreen) 16.sp else 11.sp,
        color = textColor,
      )
    }
  }
}

enum class SpeedAlertLevel {
  NONE,
  YELLOW, // 3..5 km/h below speed limit
  ORANGE, // 0..2 km/h below speed limit (including exact limit)
  RED,    // Exceeding speed limit
}

fun speedAlertLevel(speed: Int, limit: Int): SpeedAlertLevel {
  if (limit <= 0) return SpeedAlertLevel.NONE
  return when {
    speed > limit -> SpeedAlertLevel.RED
    speed >= limit - 2 -> SpeedAlertLevel.ORANGE
    speed >= limit - 5 -> SpeedAlertLevel.YELLOW
    else -> SpeedAlertLevel.NONE
  }
}

private fun speedAlertColor(level: SpeedAlertLevel): Color? = when (level) {
  SpeedAlertLevel.YELLOW -> Color(0xFFFACC15)
  SpeedAlertLevel.ORANGE -> Color(0xFFFF7A00)
  SpeedAlertLevel.RED -> Color(0xFFFF172E)
  SpeedAlertLevel.NONE -> null
}

private fun alertBlinkIntervalMs(level: SpeedAlertLevel): Long = when (level) {
  SpeedAlertLevel.YELLOW -> 480L
  SpeedAlertLevel.ORANGE -> 340L
  SpeedAlertLevel.RED -> 280L
  SpeedAlertLevel.NONE -> 500L
}

/**
 * Color-coded flashing border around the full HUD screen perimeter:
 * Yellow (-5..-3 km/h), Orange (-2..0 km/h), Red (> limit).
 */
@Composable
fun OverspeedFlashBorder(
  level: SpeedAlertLevel,
  strokeWidth: Dp,
  cornerRadius: Dp,
  modifier: Modifier = Modifier,
) {
  var blinkOn by remember { mutableStateOf(false) }
  LaunchedEffect(level) {
    if (level == SpeedAlertLevel.NONE) {
      blinkOn = false
      return@LaunchedEffect
    }
    val intervalMs = alertBlinkIntervalMs(level)
    while (true) {
      blinkOn = true
      delay(intervalMs)
      blinkOn = false
      delay(intervalMs)
    }
  }
  val alertColor = speedAlertColor(level)
  if (alertColor != null && blinkOn) {
    Box(
      modifier = modifier
        .border(
          width = strokeWidth,
          color = alertColor,
          shape = RoundedCornerShape(cornerRadius),
        )
        .background(
          color = alertColor.copy(alpha = 0.08f),
          shape = RoundedCornerShape(cornerRadius),
        ),
    )
  }
}
