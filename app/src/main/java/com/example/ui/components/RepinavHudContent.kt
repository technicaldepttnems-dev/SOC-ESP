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
import com.example.model.RoadSignType
import com.example.ui.theme.BeVietnamProFont
import kotlinx.coroutines.delay

private val RepinavGreen = Color(0xFF0F8A4D)
private val RepinavRed = Color(0xFFD62828)
private val RepinavNavy = Color(0xFF0B1320)
private val RepinavSlate = Color(0xFF5B6777)
private val RepinavTextDark = Color(0xFF1E293B)
private val RepinavBtnGray = Color(0xFFF1F5F9)
private val RepinavIconGray = Color(0xFF334155)
private val RepinavLaneBlue = Color(0xFF2998E8)
private val RepinavLanePale = Color(0xFFDCF2FE)
private val RepinavDashBlue = Color(0xFF8FD0F8)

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
  val overSpeed = hud.speedLimit > 0 && hud.speedValue > hud.speedLimit
  var roadBlinkOn by remember { mutableStateOf(false) }
  LaunchedEffect(overSpeed) {
    if (!overSpeed) {
      roadBlinkOn = false
      return@LaunchedEffect
    }
    while (true) {
      roadBlinkOn = true
      delay(280L)
      roadBlinkOn = false
      delay(280L)
    }
  }

  val scale = if (fullScreen) 1.45f else 1f
  val circleSize = if (landscape) 58.dp else (74.dp * scale)
  val sideBtnSize = if (landscape) 30.dp else (34.dp * scale)
  val bottomBtnSize = if (landscape) 30.dp else (34.dp * scale)
  val speedFont = if (landscape) 36.sp else (42.sp * scale)

  Box(
    modifier = modifier
      .fillMaxSize()
      .background(Color.White),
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
      // Top Header: clock only (REPINAV wordmark removed)
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = if (fullScreen) 2.dp else 0.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = hud.clockText,
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Medium,
          fontSize = if (fullScreen) 18.sp else 12.sp,
          color = RepinavSlate,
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
        // Left: Solid Crimson Red Speed Limit Badge ("--" or number)
        Box(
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

        // Center: Giant Navy Speed Numeral + Unit
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            text = "${hud.speedValue}",
            fontFamily = BeVietnamProFont,
            fontWeight = FontWeight.Normal,
            fontSize = speedFont,
            lineHeight = speedFont,
            color = RepinavNavy,
          )
          Text(
            text = hud.speedUnit,
            fontFamily = BeVietnamProFont,
            fontWeight = FontWeight.Normal,
            fontSize = if (landscape) 10.sp else (11.sp * scale),
            color = RepinavSlate,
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
              .background(RepinavBtnGray)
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

          if (overSpeed) {
            val roadPath = Path().apply {
              moveTo(topLeftX, topY)
              lineTo(topRightX, topY)
              lineTo(botRightX, botY)
              lineTo(botLeftX, botY)
              close()
            }
            val topAlpha = if (roadBlinkOn) 0.16f else 0.08f
            val midAlpha = if (roadBlinkOn) 0.34f else 0.22f
            val botAlpha = if (roadBlinkOn) 0.48f else 0.32f
            val roadBrush = Brush.verticalGradient(
              0f to Color(0xFFFF172E).copy(alpha = topAlpha),
              0.55f to Color(0xFFFF172E).copy(alpha = midAlpha),
              1f to Color(0xFFFF172E).copy(alpha = botAlpha),
              startY = topY,
              endY = botY,
            )
            drawPath(path = roadPath, brush = roadBrush)
          }

          val laneBrush = if (overSpeed) {
            Brush.verticalGradient(
              0f to Color(0xFFFFB3BC),
              0.55f to Color(0xFFFF172E),
              0.85f to Color(0xFFFF172E),
              1f to Color(0xFFFFB3BC),
              startY = topY,
              endY = botY,
            )
          } else {
            Brush.verticalGradient(
              0f to RepinavLanePale,
              0.55f to RepinavLaneBlue,
              0.85f to RepinavLaneBlue,
              1f to RepinavLanePale,
              startY = topY,
              endY = botY,
            )
          }

          drawLine(laneBrush, Offset(topLeftX, topY), Offset(botLeftX, botY), strokeWidth = strokeW, cap = StrokeCap.Round)
          drawLine(laneBrush, Offset(topRightX, topY), Offset(botRightX, botY), strokeWidth = strokeW, cap = StrokeCap.Round)

          // Inner subtle perspective dashes (static screenshot positions when stopped)
          val dashColor = if (overSpeed) Color(0xFFFFD6DC) else RepinavDashBlue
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
        if (hud.cameraAlert.isCameraAlert()) {
          val camSize = if (landscape) 48.dp else if (fullScreen) 68.dp else 46.dp
          CameraAlertBadge(
            sign = hud.cameraAlert,
            distanceMeters = hud.cameraDistanceMeters,
            badgeSize = camSize,
            primary = RepinavLaneBlue,
            secondary = RepinavGreen,
            surfaceAlt = RepinavBtnGray,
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
        if (hud.roadSign != RoadSignType.NONE && !hud.roadSign.isCameraAlert()) {
          val signSize = if (landscape) 54.dp else if (fullScreen) 80.dp else 52.dp
          RoadSignAlertBadge(
            sign = hud.roadSign,
            distanceMeters = hud.signDistanceMeters,
            badgeSize = signSize,
            primary = RepinavLaneBlue,
            secondary = RepinavGreen,
            surfaceAlt = RepinavBtnGray,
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

        Column(
          modifier = Modifier
            .weight(1f)
            .padding(horizontal = 6.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          if (!activeNav) {
            Text(
              text = "Connect app & ESP32",
              fontFamily = BeVietnamProFont,
              fontSize = if (fullScreen) 14.sp else 9.sp,
              color = RepinavTextDark,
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
              color = RepinavSlate,
              textAlign = TextAlign.Center,
              maxLines = 1,
            )
          } else {
            Text(
              text = "${hud.distanceValue} ${hud.distanceUnit}",
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Bold,
              fontSize = if (fullScreen) 26.sp else 18.sp,
              color = RepinavNavy,
              textAlign = TextAlign.Center,
              maxLines = 1,
            )
          }
        }

        Box(
          modifier = Modifier
            .testTag(if (fullScreen) "repinav_fs_settings_btn" else "repinav_settings_btn")
            .minimumInteractiveComponentSize()
            .size(bottomBtnSize)
            .clip(CircleShape)
            .background(RepinavBtnGray)
            .border(0.5.dp, Color(0xFFE2E8F0), CircleShape)
            .clickable(onClick = onOpenSettings)
            .semantics { contentDescription = "Mở cài đặt cảm ứng ESP32" },
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = null,
            tint = RepinavIconGray,
            modifier = Modifier.size(bottomBtnSize * 0.56f),
          )
        }
      }
    }
    }
    if (fullScreen) {
      OverspeedFlashBorder(
        active = overSpeed,
        strokeWidth = 8.dp,
        cornerRadius = 0.dp,
        modifier = Modifier.matchParentSize(),
      )
    }
  }
}

/**
 * Bright vivid red flashing border around the full HUD screen perimeter
 * when current speed exceeds the active speed limit.
 */
@Composable
fun OverspeedFlashBorder(
  active: Boolean,
  strokeWidth: Dp,
  cornerRadius: Dp,
  modifier: Modifier = Modifier,
) {
  var blinkOn by remember { mutableStateOf(false) }
  LaunchedEffect(active) {
    if (!active) {
      blinkOn = false
      return@LaunchedEffect
    }
    while (true) {
      blinkOn = true
      delay(280L)
      blinkOn = false
      delay(280L)
    }
  }
  if (active && blinkOn) {
    val brightRed = Color(0xFFFF172E)
    Box(
      modifier = modifier
        .border(
          width = strokeWidth,
          color = brightRed,
          shape = RoundedCornerShape(cornerRadius),
        )
        .background(
          color = brightRed.copy(alpha = 0.08f),
          shape = RoundedCornerShape(cornerRadius),
        ),
    )
  }
}
