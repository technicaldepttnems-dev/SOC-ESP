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
 * Sleek dark rounded bottom turn pill matching the user's video: "[↱]  814 m  Lê Lợi".
 */
@Composable
fun DarkMapTurnBottomPill(
  maneuver: ManeuverType,
  distanceMeters: Int,
  streetText: String,
  onClose: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
  compact: Boolean = false,
) {
  Surface(
    shape = RoundedCornerShape(if (compact) 11.dp else 14.dp),
    color = Color(0xEB0B1526),
    border = BorderStroke(1.2.dp, Color(0xFF2A5B85)),
    shadowElevation = 6.dp,
    modifier = modifier
      .fillMaxWidth()
      .testTag("dark_map_turn_pill"),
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
        color = Color(0xFF47CFFF),
        modifier = Modifier.size(if (compact) 22.dp else 26.dp),
      )
      Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
      if (distanceMeters > 0) {
        Text(
          text = formatGoogleNavDistance(distanceMeters),
          color = Color.White,
          fontFamily = SpaceGroteskFont,
          fontWeight = FontWeight.Bold,
          fontSize = if (compact) 14.sp else 16.sp,
          maxLines = 1,
        )
        Spacer(Modifier.width(if (compact) 7.dp else 9.dp))
      }
      Text(
        text = streetText.ifBlank { "Đang chờ lộ trình..." },
        color = Color(0xFFDDECF8),
        fontWeight = FontWeight.Medium,
        fontSize = if (compact) 12.5.sp else 14.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (onClose != null) {
        Spacer(Modifier.width(4.dp))
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(if (compact) 24.dp else 28.dp)
            .clickable(onClick = onClose),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Thoát",
            tint = Color(0xFF94A3B8),
            modifier = Modifier.size(if (compact) 15.dp else 18.dp),
          )
        }
      }
    }
  }
}

/**
 * Top-right compact vertical alert stack matching the video (icon + distance right below).
 */
@Composable
fun DarkAlertBadgeColumn(
  badges: List<com.example.model.GofaSimBadge>,
  iconSize: Dp = 32.dp,
  modifier: Modifier = Modifier,
) {
  if (badges.isEmpty()) return
  Column(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(5.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    badges.take(3).forEach { badge ->
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xD90B1526),
        border = BorderStroke(1.dp, Color(0xFF24496B)),
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
        ) {
          GofaVectorSign(id = badge.iconId, size = iconSize)
          if (badge.distanceMeters > 0) {
            Spacer(Modifier.height(1.dp))
            Text(
              text = formatGofaDistance(badge.distanceMeters),
              fontFamily = JetBrainsMonoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color = Color.White,
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}

/**
 * Compact dark speed pill tucked right beneath the large top-left GOFA speed-limit sign.
 */
@Composable
fun DarkCompactSpeedChip(
  speedKmh: Int,
  overSpeed: Boolean,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(9.dp),
    color = if (overSpeed) Color(0xE6DC2626) else Color(0xE60B1526),
    border = BorderStroke(1.dp, if (overSpeed) Color(0xFFFCA5A5) else Color(0xFF2A5B85)),
    shadowElevation = 3.dp,
    modifier = modifier.testTag("map_dark_speed_chip"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
      Text(
        text = "$speedKmh",
        color = Color.White,
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        maxLines = 1,
      )
      Spacer(Modifier.width(3.dp))
      Text(
        text = "km/h",
        color = if (overSpeed) Color(0xFFFFE4E6) else Color(0xFF93C5FD),
        fontFamily = JetBrainsMonoFont,
        fontSize = 9.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
      )
    }
  }
}

/**
 * Pixel-matched 320x240 landscape preview of the ESP32 `Map 2.5D` dark navigation mode (uiStyle = 2)
 * matching the user's video: midnight navy 2.5D map, glowing electric cyan-blue route ribbon,
 * red/white nav arrow, large top-left speed-limit sign, top-right alert stack, and bottom turn pill.
 */
@Composable
fun MapHudPreviewContent(
  hud: HudState,
  onExitMap: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val distMeters = if (hud.distanceUnit.equals("km", ignoreCase = true)) hud.distanceValue * 1000 else hud.distanceValue
  val overSpeed = hud.speedLimit > 0 && hud.speedValue > hud.speedLimit
  val limitIconId = GofaIcons.speedIcon(hud.speedLimit)

  val alertBadges = buildList {
    if (hud.leftCameras.isNotEmpty()) {
      addAll(hud.leftCameras.take(2))
    } else if (hud.camIcon >= 0) {
      add(com.example.model.GofaSimBadge(hud.camIcon, hud.cameraDistanceMeters))
    }
    if (hud.rightSigns.isNotEmpty()) {
      addAll(hud.rightSigns.take((3 - size).coerceAtLeast(0)))
    } else if (hud.signIcon >= 0 && size < 3) {
      add(com.example.model.GofaSimBadge(hud.signIcon, hud.signDistanceMeters))
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color(0xFF0B1220)),
  ) {
    // Crisp flat 2D top-down dark vector map matching ESP32 map_hud_ui.h & user's video
    Canvas(modifier = Modifier.fillMaxSize()) {
      val w = size.width
      val h = size.height
      drawRect(color = Color(0xFF060D1A), size = size)

      // Flat clean city block rectangles (subtle contrast, zero clutter)
      val blockFill = Color(0xFF0D1C31)
      val blockEdge = Color(0xFF1A315A)
      listOf(
        Pair(Offset(w * 0.04f, h * 0.14f), Size(w * 0.24f, h * 0.24f)),
        Pair(Offset(w * 0.34f, h * 0.08f), Size(w * 0.12f, h * 0.30f)),
        Pair(Offset(w * 0.56f, h * 0.10f), Size(w * 0.20f, h * 0.28f)),
        Pair(Offset(w * 0.04f, h * 0.48f), Size(w * 0.24f, h * 0.28f)),
        Pair(Offset(w * 0.56f, h * 0.48f), Size(w * 0.22f, h * 0.28f)),
        Pair(Offset(w * 0.82f, h * 0.48f), Size(w * 0.15f, h * 0.28f)),
      ).forEach { (tl, sz) ->
        drawRoundRect(blockFill, tl, sz, CornerRadius(6f, 6f))
        drawRoundRect(blockEdge, tl, sz, CornerRadius(6f, 6f), style = Stroke(width = 1f))
      }

      // High-contrast crisp 2D slate-blue street network
      val roadCase = Color(0xFF122449)
      val roadMinor = Color(0xFF2A4B82)
      val roadFill = Color(0xFF34629A)
      val roadMain = Color(0xFF4377B5)
      fun road(a: Offset, b: Offset, width: Float, fill: Color = roadFill) {
        drawLine(roadCase, a, b, strokeWidth = width + 3f, cap = StrokeCap.Round)
        drawLine(fill, a, b, strokeWidth = width, cap = StrokeCap.Round)
      }
      // Side vertical streets
      road(Offset(w * 0.30f, 0f), Offset(w * 0.30f, h), 8f, roadMinor)
      road(Offset(w * 0.79f, 0f), Offset(w * 0.79f, h), 8f, roadMinor)
      // Cross streets
      road(Offset(0f, h * 0.43f), Offset(w, h * 0.43f), 11f, roadFill)
      road(Offset(0f, h * 0.79f), Offset(w, h * 0.79f), 9f, roadMinor)
      // Diagonal boulevard for natural city feel
      road(Offset(0f, h * 0.26f), Offset(w * 0.50f, h * 0.43f), 7f, roadMinor)
      // Main central avenue
      road(Offset(w * 0.50f, 0f), Offset(w * 0.50f, h), 18f, roadMain)

      // Crisp constant-width glowing electric cyan-blue 2D route polyline
      val routePath = Path().apply {
        moveTo(w * 0.50f, h * 0.90f)
        lineTo(w * 0.50f, h * 0.43f)
        lineTo(w * 0.80f, h * 0.43f)
      }
      drawPath(routePath, Color(0x5500A8FF), style = Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
      drawPath(routePath, Color(0xFF007BFF), style = Stroke(width = 10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
      drawPath(routePath, Color(0xFF33D5FF), style = Stroke(width = 5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
      drawPath(routePath, Color(0xFFE8FFFF), style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))

      // Red/white camera pin dot directly on the road ahead
      if (hud.camIcon >= 0 || hud.leftCameras.isNotEmpty()) {
        drawCircle(Color.White, radius = 6.5f, center = Offset(w * 0.50f, h * 0.43f))
        drawCircle(Color(0xFFF22038), radius = 4.6f, center = Offset(w * 0.50f, h * 0.43f))
        drawCircle(Color.White, radius = 1.6f, center = Offset(w * 0.50f, h * 0.43f))
      }

      // Red & white 2D navigation chevron arrow at bottom-center
      val vx = w * 0.50f
      val vy = h * 0.70f
      drawOval(Color(0x66000000), topLeft = Offset(vx - 14f, vy + 9f), size = Size(28f, 8f))
      val arrow = Path().apply {
        moveTo(vx, vy - 16f)
        lineTo(vx + 14f, vy + 12f)
        lineTo(vx, vy + 5.5f)
        lineTo(vx - 14f, vy + 12f)
        close()
      }
      drawPath(arrow, Color.White, style = Stroke(width = 5f, join = StrokeJoin.Round, cap = StrokeCap.Round))
      drawPath(arrow, Color(0xFFF22038))
      val arrowRight = Path().apply {
        moveTo(vx, vy - 16f)
        lineTo(vx + 14f, vy + 12f)
        lineTo(vx, vy + 5.5f)
        close()
      }
      drawPath(arrowRight, Color(0xFFC81228))
    }

    // Top-left: LARGE crisp GOFA speed-limit ring + compact speed chip (tap to open settings)
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(5.dp),
      modifier = Modifier
        .align(Alignment.TopStart)
        .padding(start = 8.dp, top = 8.dp)
        .clickable(onClick = onOpenSettings),
    ) {
      if (limitIconId >= 0) {
        GofaVectorSign(id = limitIconId, size = 58.dp)
      }
      DarkCompactSpeedChip(speedKmh = hud.speedValue, overSpeed = overSpeed)
    }

    // Top-right: floating camera / warning icon stack with distances underneath
    DarkAlertBadgeColumn(
      badges = alertBadges,
      iconSize = 28.dp,
      modifier = Modifier
        .align(Alignment.TopEnd)
        .padding(end = 8.dp, top = 8.dp),
    )

    // Bottom: sleek dark rounded turn pill ("↱  814 m  Lê Lợi")
    DarkMapTurnBottomPill(
      maneuver = hud.maneuver,
      distanceMeters = distMeters,
      streetText = hud.streetLabel,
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
