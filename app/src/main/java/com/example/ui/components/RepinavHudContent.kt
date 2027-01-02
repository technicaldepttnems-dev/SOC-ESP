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
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.model.GofaIcons
import com.example.model.GofaSimBadge
import com.example.model.HudState
import com.example.model.RepinavBgMode
import com.example.model.RoadSignType
import com.example.ui.theme.BeVietnamProFont
import com.example.ui.theme.JetBrainsMonoFont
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

fun repinavPillColor(iconId: Int): Color = when {
  iconId in 23..26 -> Color(0xFFEA580C) // Camera / traffic-light
  iconId == 11 -> Color(0xFF2563EB)     // urban_start
  iconId == 10 || iconId == 12 -> Color(0xFF475569) // end of restriction / urban_end
  else -> Color(0xFFD62828)             // speed limit & bans
}

/**
 * Pixel-matched 3-column REPINAV scooter HUD matching ESP32-2432S028 ST7789 firmware:
 * - Left: GOFA dot + enlarged speed limit circle + adaptive 1-2 Camera/Traffic-light zone + green turn arrow
 * - Center: Clock + speed + animated highway + scooter + turn distance / street name
 * - Right (reclaimed layers/speaker/gear space): adaptive 1-3 GOFA signs (1 big, 2 medium, 3 compact)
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

  val activeNav = hud.distanceValue > 0 || hud.distanceText.isNotBlank()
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
  val scale = if (fullScreen) 1.42f else 1f
  val limitCircleSize = if (landscape) 68.dp else (82.dp * scale)
  val bottomBtnSize = if (landscape) 28.dp else (34.dp * scale)
  val speedFont = if (landscape) 36.sp else (42.sp * scale)
  val sideColWidth = if (landscape) 74.dp else (88.dp * scale)
  val rightColWidth = if (landscape) 66.dp else (78.dp * scale)

  // Effective adaptive badge lists (prefer multi-badge arrays, fall back to legacy single slots)
  val effectiveCams: List<GofaSimBadge> = when {
    hud.leftCameras.isNotEmpty() -> hud.leftCameras.take(2)
    hud.camIcon >= 0 -> listOf(GofaSimBadge(hud.camIcon, hud.cameraDistanceMeters))
    hud.cameraAlert.isCameraAlert() -> {
      val id = gofaFallbackIconId(hud.cameraAlert)
      if (id >= 0) listOf(GofaSimBadge(id, hud.cameraDistanceMeters)) else emptyList()
    }
    else -> emptyList()
  }

  val effectiveRightSigns: List<GofaSimBadge> = when {
    hud.rightSigns.isNotEmpty() -> hud.rightSigns.take(3)
    hud.signIcon >= 0 -> listOf(GofaSimBadge(hud.signIcon, hud.signDistanceMeters))
    hud.roadSign != RoadSignType.NONE && !hud.roadSign.isCameraAlert() -> {
      val id = gofaFallbackIconId(hud.roadSign)
      if (id >= 0) listOf(GofaSimBadge(id, hud.signDistanceMeters)) else emptyList()
    }
    else -> emptyList()
  }

  Box(
    modifier = modifier
      .fillMaxSize()
      .background(pal.bg),
  ) {
    Row(
      modifier = Modifier
        .fillMaxSize()
        .padding(
          horizontal = if (fullScreen) 12.dp else 6.dp,
          vertical = if (fullScreen) 12.dp else 5.dp,
        ),
    ) {
      // ===== LEFT COLUMN: Dot + Enlarged Speed Limit + Adaptive 1-2 Cameras + Turn Circle =====
      Column(
        modifier = Modifier
          .width(sideColWidth)
          .fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(if (fullScreen) 4.dp else 2.dp),
        ) {
          val dotSize = if (fullScreen) 12.dp else 9.dp
          val dotHalo = if (fullScreen) 3.dp else 2.dp
          Box(
            modifier = Modifier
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

          // Enlarged GOFA max speed limit circle
          val limitIcon = GofaIcons.speedIcon(hud.speedLimit)
          if (limitIcon >= 0) {
            GofaIconImage(limitIcon, limitCircleSize)
          } else {
            Box(
              modifier = Modifier
                .size(limitCircleSize)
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
                      .size(width = if (fullScreen) 18.dp else 12.dp, height = if (fullScreen) 4.5.dp else 3.dp)
                      .clip(RoundedCornerShape(2.dp))
                      .background(Color.White),
                  )
                  Box(
                    modifier = Modifier
                      .size(width = if (fullScreen) 18.dp else 12.dp, height = if (fullScreen) 4.5.dp else 3.dp)
                      .clip(RoundedCornerShape(2.dp))
                      .background(Color.White),
                  )
                }
              } else {
                Text(
                  text = "${hud.speedLimit}",
                  fontFamily = BeVietnamProFont,
                  fontWeight = FontWeight.Bold,
                  fontSize = if (hud.speedLimit >= 100) (if (fullScreen) 26.sp else 20.sp) else (if (fullScreen) 34.sp else 26.sp),
                  color = Color.White,
                )
              }
            }
          }
        }

        // Green Rectangle Zone: Adaptive Camera / Traffic-Light alerts (1 big or 2 compact)
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          contentAlignment = Alignment.Center,
        ) {
          when {
            effectiveCams.size == 1 -> {
              val cam = effectiveCams[0]
              val camSize = if (landscape) 46.dp else (58.dp * scale)
              GofaAdaptiveBadge(
                badge = cam,
                iconSize = camSize,
                fontSize = if (fullScreen) 12.sp else 8.5.sp,
                pillHPad = if (fullScreen) 8.dp else 6.dp,
              )
            }
            effectiveCams.size >= 2 -> {
              if (landscape) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceEvenly,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  effectiveCams.take(2).forEach { cam ->
                    GofaAdaptiveBadge(
                      badge = cam,
                      iconSize = 31.dp,
                      fontSize = 7.sp,
                      pillHPad = 3.dp,
                    )
                  }
                }
              } else {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(if (fullScreen) 10.dp else 6.dp),
                ) {
                  effectiveCams.take(2).forEach { cam ->
                    GofaAdaptiveBadge(
                      badge = cam,
                      iconSize = 44.dp * scale,
                      fontSize = if (fullScreen) 11.sp else 8.sp,
                      pillHPad = 5.dp,
                    )
                  }
                }
              }
            }
          }
        }

        // Bottom-left rounded green square: Turn-by-turn arrow matching Classic HUD
        Box(
          modifier = Modifier
            .align(Alignment.Start)
            .padding(start = if (fullScreen) 4.dp else 2.dp)
            .testTag(if (fullScreen) "repinav_fs_pin_btn" else "repinav_pin_btn")
            .minimumInteractiveComponentSize()
            .size(bottomBtnSize)
            .clip(RoundedCornerShape(if (fullScreen) 10.dp else 8.dp))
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
      }

      // ===== CENTER COLUMN: Clock + Speed + Animated Road/Scooter + Bottom Nav Text =====
      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxHeight()
          .padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = hud.clockText,
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Medium,
          fontSize = if (fullScreen) 15.sp else 10.5.sp,
          color = pal.textMain,
        )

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
            fontSize = if (fullScreen) 15.sp else 10.sp,
            color = pal.textMain,
          )
        }

        // Animated perspective lane + rear-view scooter
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .padding(vertical = 2.dp),
          contentAlignment = Alignment.BottomCenter,
        ) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val topY = h * 0.06f
            val botY = h * 0.98f
            val topLeftX = w * 0.30f
            val botLeftX = w * 0.02f
            val topRightX = w - topLeftX
            val botRightX = w - botLeftX
            val strokeW = if (fullScreen) 11f else 5.5f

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
              drawPath(
                path = roadPath,
                brush = Brush.verticalGradient(
                  0f to alertBaseColor.copy(alpha = topAlpha),
                  0.55f to alertBaseColor.copy(alpha = midAlpha),
                  1f to alertBaseColor.copy(alpha = botAlpha),
                  startY = topY,
                  endY = botY,
                ),
              )
            }

            val laneBrush = when (alertLevel) {
              SpeedAlertLevel.YELLOW -> Brush.verticalGradient(
                0f to Color(0xFFFEF08A), 0.55f to Color(0xFFEAB308), 0.85f to Color(0xFFEAB308), 1f to Color(0xFFFEF08A),
                startY = topY, endY = botY,
              )
              SpeedAlertLevel.ORANGE -> Brush.verticalGradient(
                0f to Color(0xFFFED7AA), 0.55f to Color(0xFFFF7A00), 0.85f to Color(0xFFFF7A00), 1f to Color(0xFFFED7AA),
                startY = topY, endY = botY,
              )
              SpeedAlertLevel.RED -> Brush.verticalGradient(
                0f to Color(0xFFFFB3BC), 0.55f to Color(0xFFFF172E), 0.85f to Color(0xFFFF172E), 1f to Color(0xFFFFB3BC),
                startY = topY, endY = botY,
              )
              SpeedAlertLevel.NONE -> Brush.verticalGradient(
                0f to pal.lanePale, 0.55f to pal.laneMain, 0.85f to pal.laneMain, 1f to pal.lanePale,
                startY = topY, endY = botY,
              )
            }

            drawLine(laneBrush, Offset(topLeftX, topY), Offset(botLeftX, botY), strokeWidth = strokeW, cap = StrokeCap.Round)
            drawLine(laneBrush, Offset(topRightX, topY), Offset(botRightX, botY), strokeWidth = strokeW, cap = StrokeCap.Round)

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
              val inset = if (fullScreen) 20f else 11f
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
              .padding(top = if (landscape) 6.dp else 14.dp),
          )
        }

        // Bottom live map text strictly inside center column (with ETA & remaining km matching Classic!)
        val streetText = hud.streetLabel.trim().takeIf {
          it.isNotBlank() && it != "Chưa chọn điểm đến"
        }
        val hasEta = hud.etaText.isNotBlank() && hud.etaText != "--:--" && hud.etaText != "00:00"
        val rightTime = if (hasEta) hud.etaText else hud.clockText
        val rightRemain = hud.remainingText.takeIf { it.isNotBlank() && it != "--" }?.replace('.', ',').orEmpty()
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.Start,
          ) {
            if (!activeNav && streetText == null) {
              Text(
                text = "Connect app & ESP32",
                fontFamily = BeVietnamProFont,
                fontSize = if (fullScreen) 13.sp else 8.5.sp,
                color = pal.textMain,
                textAlign = TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
              )
              Text(
                text = when {
                  bleConnected -> "Live Map • BLE"
                  wifiConnected -> "Live Map • Wi-Fi"
                  else -> "Live Map"
                },
                fontFamily = BeVietnamProFont,
                fontSize = if (fullScreen) 12.sp else 8.sp,
                color = pal.textMuted,
                textAlign = TextAlign.Start,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth(),
              )
            } else {
              val navBottomSize = if (fullScreen) 14.5.sp else 9.8.sp
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (fullScreen) 6.dp else 4.dp),
              ) {
                Text(
                  text = hud.formattedDistanceVi(),
                  fontFamily = BeVietnamProFont,
                  fontWeight = FontWeight.Bold,
                  fontSize = navBottomSize,
                  color = pal.textMain,
                  maxLines = 1,
                )
                Text(
                  text = hud.maneuver.labelVi,
                  fontFamily = BeVietnamProFont,
                  fontWeight = FontWeight.Medium,
                  fontSize = if (fullScreen) 13.sp else 8.8.sp,
                  color = pal.textMuted,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Text(
                text = streetText ?: "Đi theo lộ trình",
                fontFamily = BeVietnamProFont,
                fontWeight = FontWeight.Bold,
                fontSize = navBottomSize,
                color = pal.textMain,
                maxLines = 1,
                modifier = Modifier
                  .fillMaxWidth()
                  .basicMarquee(iterations = Int.MAX_VALUE),
              )
            }
          }
        }
      }

      // ===== RIGHT COLUMN (Reclaimed layers, speaker & gear buttons): Adaptive 1-3 GOFA Signs + Bottom-Right ETA/Remain =====
      Column(
        modifier = Modifier
          .width(rightColWidth)
          .fillMaxHeight()
          .padding(top = if (fullScreen) 6.dp else 2.dp, bottom = if (fullScreen) 6.dp else 2.dp, end = if (fullScreen) 6.dp else 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Column(
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.SpaceEvenly,
        ) {
          if (effectiveRightSigns.isNotEmpty()) {
            val n = effectiveRightSigns.size
            val signSize = when (n) {
              1 -> if (landscape) 54.dp else (66.dp * scale)
              2 -> if (landscape) 42.dp else (50.dp * scale)
              else -> if (landscape) 32.dp else (40.dp * scale)
            }
            val fontSz = when (n) {
              1 -> if (fullScreen) 12.sp else 8.5.sp
              2 -> if (fullScreen) 10.5.sp else 7.5.sp
              else -> if (fullScreen) 9.5.sp else 7.sp
            }
            effectiveRightSigns.forEach { badge ->
              GofaAdaptiveBadge(
                badge = badge,
                iconSize = signSize,
                fontSize = fontSz,
                pillHPad = if (n >= 3) 4.dp else 6.dp,
              )
            }
          }
        }
        val rightEta = hud.etaText.takeIf { it.isNotBlank() && it != "--:--" && it != "00:00" } ?: hud.clockText
        val rightRem = hud.remainingText.takeIf { it.isNotBlank() && it != "--" }?.replace('.', ',').orEmpty()
        if (rightEta.isNotBlank() || rightRem.isNotBlank()) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(end = if (fullScreen) 2.dp else 1.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Center,
          ) {
            if (rightEta.isNotBlank()) {
              Text(
                text = rightEta,
                fontFamily = JetBrainsMonoFont,
                fontWeight = FontWeight.Bold,
                fontSize = if (fullScreen) 12.5.sp else 9.sp,
                color = pal.textMain,
                maxLines = 1,
              )
            }
            if (rightRem.isNotBlank()) {
              Text(
                text = rightRem,
                fontFamily = JetBrainsMonoFont,
                fontWeight = FontWeight.Medium,
                fontSize = if (fullScreen) 11.5.sp else 8.sp,
                color = pal.textMuted,
                maxLines = 1,
              )
            }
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
private fun GofaAdaptiveBadge(
  badge: GofaSimBadge,
  iconSize: Dp,
  fontSize: androidx.compose.ui.unit.TextUnit,
  pillHPad: Dp,
) {
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    GofaIconImage(badge.iconId, iconSize)
    if (badge.distanceMeters > 0) {
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(50))
          .background(repinavPillColor(badge.iconId))
          .padding(horizontal = pillHPad, vertical = 1.dp),
      ) {
        Text(
          text = formatGofaDistance(badge.distanceMeters),
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Bold,
          fontSize = fontSize,
          lineHeight = fontSize,
          color = Color.White,
          maxLines = 1,
        )
      }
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
