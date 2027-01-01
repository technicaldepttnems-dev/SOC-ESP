package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.GofaIcons
import com.example.model.HudState
import com.example.model.ManeuverType
import com.example.model.VehicleMode
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.SpaceGroteskFont
import kotlin.math.roundToInt

/** Formats remaining duration cleanly like "12 phút" or "1 giờ 25 phút". */
fun formatCompactDurationVi(durationSeconds: Double): String {
  val totalMin = (durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
  return if (totalMin >= 60) {
    val h = totalMin / 60
    val m = totalMin % 60
    if (m == 0) "$h giờ" else "$h giờ $m phút"
  } else {
    "$totalMin phút"
  }
}

/**
 * Android Auto / Google Maps style top rounded deep-teal navigation banner:
 * Left: crisp bold white curved turn arrow.
 * Right top: bold distance ("140 m").
 * Right bottom: outlined highway shield ("QL52") + bold Vietnamese street name ("Võ Nguyên Giáp / XLHN").
 */
@Composable
fun AndroidAutoTurnBanner(
  maneuver: ManeuverType,
  distanceMeters: Int,
  streetText: String,
  modifier: Modifier = Modifier,
  compact: Boolean = false,
) {
  val bannerBg = Color(0xFF0A6650)
  val bannerBorder = Color(0xFF288E76)
  val shieldCode = parseVietnameseRoadShield(streetText)

  Surface(
    shape = RoundedCornerShape(if (compact) 11.dp else 14.dp),
    color = bannerBg.copy(alpha = 0.96f),
    border = BorderStroke(1.dp, bannerBorder.copy(alpha = 0.7f)),
    shadowElevation = 4.dp,
    modifier = modifier
      .fillMaxWidth()
      .testTag("android_auto_turn_banner"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier
        .fillMaxWidth()
        .padding(
          horizontal = if (compact) 10.dp else 12.dp,
          vertical = if (compact) 7.dp else 9.dp,
        ),
    ) {
      TurnBannerArrowGlyph(
        maneuver = maneuver,
        color = Color.White,
        modifier = Modifier.size(if (compact) 28.dp else 34.dp),
      )
      Spacer(Modifier.width(if (compact) 10.dp else 12.dp))
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.Center,
      ) {
        Text(
          text = if (distanceMeters > 0) formatGoogleNavDistance(distanceMeters) else "Đi thẳng",
          color = Color.White,
          fontFamily = SpaceGroteskFont,
          fontWeight = FontWeight.Bold,
          fontSize = if (compact) 16.sp else 20.sp,
          lineHeight = if (compact) 18.sp else 22.sp,
          maxLines = 1,
        )
        Spacer(Modifier.height(if (compact) 2.dp else 3.dp))
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (shieldCode != null) {
            Surface(
              shape = RoundedCornerShape(4.dp),
              color = Color.Transparent,
              border = BorderStroke(1.2.dp, Color(0xCCEEFBF7)),
            ) {
              Text(
                text = shieldCode,
                color = Color.White,
                fontFamily = SpaceGroteskFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 10.sp else 11.sp,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
              )
            }
          }
          Text(
            text = streetText.ifBlank { "Đang chờ lộ trình..." },
            color = Color(0xFFEBFBF7),
            fontWeight = FontWeight.Medium,
            fontSize = if (compact) 12.sp else 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

/**
 * Floating white circular speed pill anchored bottom-left (matches reference photo: "8 km/h").
 */
@Composable
fun FloatingSpeedCircle(
  speedKmh: Int,
  overSpeed: Boolean,
  modifier: Modifier = Modifier,
  size: Dp = 50.dp,
) {
  Surface(
    shape = CircleShape,
    color = if (overSpeed) Color(0xFFE53935) else Color(0xF5F4F7F5),
    border = BorderStroke(
      width = if (overSpeed) 2.dp else 1.2.dp,
      color = if (overSpeed) Color(0xFFFFCDD2) else Color(0xFFB8C4BE),
    ),
    shadowElevation = 4.dp,
    modifier = modifier
      .size(size)
      .testTag("map_floating_speed_circle"),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Text(
        text = "$speedKmh",
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = (size.value * 0.36f).sp,
        lineHeight = (size.value * 0.38f).sp,
        color = if (overSpeed) Color.White else Color(0xFF1F2933),
        maxLines = 1,
      )
      Text(
        text = if (overSpeed) "QUÁ" else "km/h",
        fontFamily = JetBrainsMonoFont,
        fontSize = (size.value * 0.16f).sp,
        lineHeight = (size.value * 0.18f).sp,
        color = if (overSpeed) Color(0xFFFFEBEE) else Color(0xFF52606D),
        fontWeight = FontWeight.Medium,
        maxLines = 1,
      )
    }
  }
}

/**
 * Light frosted rounded bottom ETA bar ("×  12 phút · 4,2 km · 15:22") matching the photo.
 */
@Composable
fun AndroidAutoBottomEtaBar(
  summaryText: String,
  onClose: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
  compact: Boolean = false,
) {
  Surface(
    shape = RoundedCornerShape(if (compact) 10.dp else 13.dp),
    color = Color(0xEBEDF2EE),
    border = BorderStroke(1.dp, Color(0xCCD0DBD4)),
    shadowElevation = 3.dp,
    modifier = modifier
      .fillMaxWidth()
      .testTag("android_auto_bottom_bar"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 5.dp else 8.dp),
    ) {
      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
          .size(if (compact) 24.dp else 30.dp)
          .let { m -> if (onClose != null) m.clickable(onClick = onClose) else m },
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = "Thoát chế độ Map",
          tint = Color(0xFF1F2933),
          modifier = Modifier.size(if (compact) 16.dp else 20.dp),
        )
      }
      Spacer(Modifier.width(4.dp))
      Text(
        text = summaryText,
        color = Color(0xFF1F2933),
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Medium,
        fontSize = if (compact) 11.5.sp else 13.5.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
    }
  }
}

/**
 * Pixel-matched 320x240 landscape preview of the new ESP32 `Map 2.5D` mode (uiStyle = 2)
 * used inside CydDisplayPreview so users see exactly what renders on the 2.8" CYD screen.
 */
@Composable
fun MapHudPreviewContent(
  hud: HudState,
  onExitMap: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val distMeters = if (hud.distanceUnit.equals("km", ignoreCase = true)) hud.distanceValue * 1000 else hud.distanceValue
  val overSpeed = hud.speedLimit > 0 && hud.speedValue > hud.speedLimit
  val shieldCode = parseVietnameseRoadShield(hud.streetLabel)
  val etaSummary = buildString {
    if (hud.remainingText.isNotBlank() && hud.remainingText != "--") {
      append(hud.remainingText)
    } else {
      append("-- km")
    }
    append("  •  ")
    append(if (hud.etaText.isNotBlank() && hud.etaText != "--:--") hud.etaText else hud.clockText)
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color(0xFFDCE6DB)),
  ) {
    // 2.5D perspective road canvas matching ESP32 map_hud_ui.h & user's reference photo
    Canvas(modifier = Modifier.fillMaxSize()) {
      val w = size.width
      val h = size.height
      drawRect(
        brush = Brush.verticalGradient(
          colors = listOf(Color(0xFFEAF0EC), Color(0xFFD7E3D8), Color(0xFFCDE0D1)),
          startY = 0f,
          endY = h,
        )
      )
      // Subtle side streets in 2.5D perspective
      val roadCase = Color(0xFFB5C1B9)
      val roadFill = Color(0xFFEFF4F0)
      val hz = h * 0.28f
      fun drawPerspRoad(xTop: Float, xBot: Float, width: Float) {
        drawLine(roadCase, Offset(xTop, hz), Offset(xBot, h), strokeWidth = width + 3f)
        drawLine(roadFill, Offset(xTop, hz), Offset(xBot, h), strokeWidth = width)
      }
      drawPerspRoad(w * 0.22f, -w * 0.08f, 10f)
      drawPerspRoad(w * 0.78f, w * 1.08f, 10f)
      drawLine(roadCase, Offset(0f, h * 0.50f), Offset(w, h * 0.44f), strokeWidth = 10f)
      drawLine(roadFill, Offset(0f, h * 0.50f), Offset(w, h * 0.44f), strokeWidth = 7f)
      drawLine(roadCase, Offset(0f, h * 0.67f), Offset(w, h * 0.63f), strokeWidth = 11f)
      drawLine(roadFill, Offset(0f, h * 0.67f), Offset(w, h * 0.63f), strokeWidth = 8f)

      // Central avenue + bold royal-blue route ribbon
      drawPerspRoad(w * 0.52f, w * 0.50f, 24f)
      val routePath = Path().apply {
        moveTo(w * 0.50f, h * 0.90f)
        lineTo(w * 0.515f, h * 0.56f)
        quadraticTo(w * 0.52f, h * 0.44f, w * 0.56f, hz)
      }
      drawPath(routePath, Color(0xFF0F2C6B), style = Stroke(width = 14f, cap = StrokeCap.Round, join = StrokeJoin.Round))
      drawPath(routePath, Color(0xFF2563EB), style = Stroke(width = 9.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))

      // Vehicle avatar (car or scooter matching vehicleMode)
      val vx = w * 0.50f
      val vy = h * 0.74f
      drawOval(Color(0x44000000), topLeft = Offset(vx - 12f, vy + 9f), size = Size(24f, 8f))
      if (hud.vehicleMode == VehicleMode.CAR) {
        drawRoundRect(Color(0xFF64748B), Offset(vx - 10f, vy - 15f), Size(20f, 28f), CornerRadius(6f, 6f))
        drawRoundRect(Color(0xFFF8FAFC), Offset(vx - 8.5f, vy - 13.5f), Size(17f, 25f), CornerRadius(5f, 5f))
        drawRoundRect(Color(0xFF334155), Offset(vx - 6f, vy - 6f), Size(12f, 8f), CornerRadius(2f, 2f))
        drawRoundRect(Color(0xFF334155), Offset(vx - 6f, vy + 5f), Size(12f, 5f), CornerRadius(2f, 2f))
      } else {
        drawCircle(Color.White, radius = 13f, center = Offset(vx, vy))
        drawCircle(Color(0xFFCBD5E1), radius = 13f, center = Offset(vx, vy), style = Stroke(width = 1.4f))
        val dart = Path().apply {
          moveTo(vx, vy - 9f)
          lineTo(vx + 7f, vy + 6f)
          lineTo(vx, vy + 2.5f)
          lineTo(vx - 7f, vy + 6f)
          close()
        }
        drawPath(dart, Color(0xFF1D4ED8))
      }
    }

    // Floating highway shield badge beside the blue route (matches photo!)
    if (shieldCode != null) {
      Surface(
        shape = RoundedCornerShape(5.dp),
        color = Color(0xFF2563EB),
        border = BorderStroke(1.2.dp, Color.White),
        shadowElevation = 2.dp,
        modifier = Modifier
          .align(Alignment.Center)
          .padding(start = 74.dp, bottom = 12.dp),
      ) {
        Text(
          text = shieldCode,
          color = Color.White,
          fontSize = 10.sp,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
      }
    }

    // Top deep-teal rounded banner (tap left arrow area to open settings)
    AndroidAutoTurnBanner(
      maneuver = hud.maneuver,
      distanceMeters = distMeters,
      streetText = hud.streetLabel,
      compact = true,
      modifier = Modifier
        .align(Alignment.TopCenter)
        .padding(horizontal = 8.dp, vertical = 6.dp)
        .clickable(onClick = onOpenSettings),
    )

    // Bottom-left floating white circular speed pill
    FloatingSpeedCircle(
      speedKmh = hud.speedValue,
      overSpeed = overSpeed,
      size = 44.dp,
      modifier = Modifier
        .align(Alignment.BottomStart)
        .padding(start = 10.dp, bottom = 46.dp),
    )

    // Bottom-right prominent GOFA speed-limit ring
    val limitIconId = GofaIcons.speedIcon(hud.speedLimit)
    if (limitIconId >= 0) {
      Box(
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .padding(end = 8.dp, bottom = 46.dp),
      ) {
        GofaVectorSign(id = limitIconId, size = 56.dp)
      }
    }

    // Bottom frosted ETA bar (tap X to return to REPINAV)
    AndroidAutoBottomEtaBar(
      summaryText = etaSummary,
      onClose = onExitMap,
      compact = true,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .padding(horizontal = 8.dp, vertical = 6.dp),
    )
  }
}

@Composable
private fun TurnBannerArrowGlyph(
  maneuver: ManeuverType,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val strokeW = (w * 0.145f).coerceAtLeast(3.2f)
    val shaftStroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun drawHead(tip: Offset, backLeft: Offset, backRight: Offset) {
      val head = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(backLeft.x, backLeft.y)
        lineTo(backRight.x, backRight.y)
        close()
      }
      drawPath(head, color = color)
    }

    when (maneuver) {
      ManeuverType.LEFT, ManeuverType.SLIGHT_LEFT, ManeuverType.SHARP_LEFT -> {
        val shaft = Path().apply {
          moveTo(w * 0.66f, h * 0.88f)
          lineTo(w * 0.66f, h * 0.50f)
          quadraticTo(w * 0.66f, h * 0.28f, w * 0.44f, h * 0.28f)
          lineTo(w * 0.30f, h * 0.28f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.12f, h * 0.28f), Offset(w * 0.38f, h * 0.11f), Offset(w * 0.38f, h * 0.45f))
      }
      ManeuverType.RIGHT, ManeuverType.SLIGHT_RIGHT, ManeuverType.SHARP_RIGHT -> {
        val shaft = Path().apply {
          moveTo(w * 0.34f, h * 0.88f)
          lineTo(w * 0.34f, h * 0.50f)
          quadraticTo(w * 0.34f, h * 0.28f, w * 0.56f, h * 0.28f)
          lineTo(w * 0.70f, h * 0.28f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.88f, h * 0.28f), Offset(w * 0.62f, h * 0.11f), Offset(w * 0.62f, h * 0.45f))
      }
      ManeuverType.UTURN -> {
        val shaft = Path().apply {
          moveTo(w * 0.66f, h * 0.86f)
          lineTo(w * 0.66f, h * 0.36f)
          cubicTo(w * 0.66f, h * 0.12f, w * 0.30f, h * 0.12f, w * 0.30f, h * 0.36f)
          lineTo(w * 0.30f, h * 0.60f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(Offset(w * 0.30f, h * 0.84f), Offset(w * 0.12f, h * 0.58f), Offset(w * 0.48f, h * 0.58f))
      }
      ManeuverType.ROUNDABOUT -> {
        drawCircle(color, radius = w * 0.18f, center = Offset(w * 0.48f, h * 0.54f), style = Stroke(width = strokeW * 0.85f))
        drawLine(color, Offset(w * 0.48f, h * 0.90f), Offset(w * 0.48f, h * 0.72f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.62f, h * 0.42f), Offset(w * 0.78f, h * 0.26f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawHead(Offset(w * 0.88f, h * 0.16f), Offset(w * 0.62f, h * 0.17f), Offset(w * 0.83f, h * 0.38f))
      }
      else -> {
        drawLine(color, Offset(w * 0.50f, h * 0.88f), Offset(w * 0.50f, h * 0.30f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawHead(Offset(w * 0.50f, h * 0.10f), Offset(w * 0.28f, h * 0.38f), Offset(w * 0.72f, h * 0.38f))
      }
    }
  }
}
