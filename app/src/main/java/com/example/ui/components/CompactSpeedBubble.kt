package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.GofaIcons
import com.example.model.HudState
import com.example.model.RoadSignType
import com.example.ui.theme.BeVietnamProFont
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val COMPACT_BUBBLE_BASE_DP = 180f

private val BubbleBgTop = Color(0xFF1F2227)
private val BubbleBgBottom = Color(0xFF17191D)
private val BubbleBorder = Color(0xFF434852)
private val BubbleDivider = Color(0xFF343942)
private val LimitRed = Color(0xFFEF2A23)
private val CameraAmber = Color(0xFFFFA000)
private val CameraRedOrange = Color(0xFFF05123)
private val InactiveSurface = Color(0xFF2B3038)
private val InactiveTint = Color(0xFF646C79)
private val AlertYellow = Color(0xFFFACC15)
private val AlertOrange = Color(0xFFFF7A00)
private val AlertRed = Color(0xFFFF2436)

/**
 * Compact dark square floating widget styled after the reference speed/sign/camera bubble:
 * - Top row: red-ring speed limit sign (left) | bold current speed + unit (right)
 * - Middle: subtle horizontal divider
 * - Bottom row: upcoming road sign + distance (left) | camera alert circle + distance (right)
 */
@Composable
fun CompactSpeedBubble(
  hud: HudState,
  sizeDp: Dp,
  modifier: Modifier = Modifier,
  samplePreview: Boolean = false,
) {
  val baseDensity = LocalDensity.current
  val scale = (sizeDp.value / COMPACT_BUBBLE_BASE_DP).coerceIn(0.32f, 1.5f)
  val scaledDensity = Density(density = baseDensity.density * scale, fontScale = 1f)

  val speedLimit = if (samplePreview && hud.speedLimit <= 0) 60 else hud.speedLimit
  val speedValue = if (samplePreview) hud.speedValue else hud.speedValue
  val speedText = if (speedValue < 100) String.format(Locale.US, "%02d", speedValue.coerceAtLeast(0)) else "$speedValue"

  val alertLevel = speedAlertLevel(speedValue, speedLimit)
  val borderColor = when (alertLevel) {
    SpeedAlertLevel.RED -> AlertRed
    SpeedAlertLevel.ORANGE -> AlertOrange
    SpeedAlertLevel.YELLOW -> AlertYellow
    SpeedAlertLevel.NONE -> BubbleBorder
  }
  val borderWidth = if (alertLevel == SpeedAlertLevel.NONE) 1.75.dp else 3.dp

  // Upcoming road sign (left slot)
  val hasRealSignIcon = hud.signIcon >= 0
  val hasRealRoadSign = hud.roadSign != RoadSignType.NONE && !hud.roadSign.isCameraAlert()
  val showSampleSign = samplePreview && !hasRealSignIcon && !hasRealRoadSign
  val signDistance = when {
    hasRealSignIcon || hasRealRoadSign -> hud.signDistanceMeters
    showSampleSign -> 200
    else -> 0
  }

  // Camera alert (right slot)
  val hasRealCamIcon = hud.camIcon >= 0
  val hasRealCam = hud.cameraAlert.isCameraAlert()
  val isRedLightCam = (hasRealCamIcon && GofaIcons.NAMES.getOrNull(hud.camIcon) == "cam_redlight") ||
    hud.cameraAlert == RoadSignType.RED_LIGHT_CAM
  val showSampleCam = samplePreview && !hasRealCamIcon && !hasRealCam
  val camActive = hasRealCamIcon || hasRealCam || showSampleCam
  val camDistance = when {
    hasRealCamIcon || hasRealCam -> hud.cameraDistanceMeters
    showSampleCam -> 400
    else -> 0
  }

  CompositionLocalProvider(LocalDensity provides scaledDensity) {
    val cardShape = RoundedCornerShape(34.dp)
    Box(
      modifier = modifier
        .size(COMPACT_BUBBLE_BASE_DP.dp)
        .clip(cardShape)
        .background(
          Brush.verticalGradient(listOf(BubbleBgTop, BubbleBgBottom)),
          shape = cardShape,
        )
        .border(borderWidth, borderColor, cardShape)
        .semantics {
          contentDescription = "Tốc độ $speedValue ${hud.speedUnit}, giới hạn $speedLimit"
        },
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        // TOP HALF: speed limit circle + current speed & unit
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1.03f)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          SpeedLimitRing(limit = speedLimit, size = 66.dp)

          Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Text(
              text = speedText,
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Bold,
              fontSize = if (speedValue >= 100) 29.sp else 35.sp,
              lineHeight = if (speedValue >= 100) 31.sp else 36.sp,
              color = Color.White,
              maxLines = 1,
              textAlign = TextAlign.Center,
            )
            Text(
              text = hud.speedUnit,
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Normal,
              fontSize = 15.sp,
              lineHeight = 16.sp,
              color = Color.White.copy(alpha = 0.94f),
              maxLines = 1,
              textAlign = TextAlign.Center,
            )
          }
        }

        // DIVIDER
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .height(1.dp)
            .background(BubbleDivider),
        )

        // BOTTOM HALF: 2 columns — upcoming sign | camera alert
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .weight(0.97f)
            .padding(horizontal = 8.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // Left: upcoming sign + distance
          Column(
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            when {
              hasRealSignIcon -> GofaIconImage(hud.signIcon, 46.dp)
              hasRealRoadSign -> RoadSignCanvas(
                sign = hud.roadSign,
                primary = Color(0xFF2998E8),
                secondary = Color(0xFF0F8A4D),
                surfaceAlt = InactiveSurface,
                size = 46.dp,
              )
              showSampleSign -> SpeedLimitRing(limit = 80, size = 46.dp, ringRatio = 0.135f)
              else -> InactiveSignPlaceholder(size = 46.dp)
            }
            Spacer(Modifier.height(3.dp))
            Text(
              text = if (signDistance > 0) formatGofaDistance(signDistance) else "--",
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Medium,
              fontSize = 16.sp,
              lineHeight = 18.sp,
              color = if (signDistance > 0 || showSampleSign) Color.White else InactiveTint,
              maxLines = 1,
            )
          }

          // Right: camera badge + distance
          Column(
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            CameraAlertCircle(
              active = camActive,
              redLight = isRedLightCam,
              size = 46.dp,
            )
            Spacer(Modifier.height(3.dp))
            Text(
              text = if (camDistance > 0) formatGofaDistance(camDistance) else "--",
              fontFamily = BeVietnamProFont,
              fontWeight = FontWeight.Medium,
              fontSize = 16.sp,
              lineHeight = 18.sp,
              color = if (camDistance > 0 || showSampleCam) Color.White else InactiveTint,
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SpeedLimitRing(
  limit: Int,
  size: Dp,
  ringRatio: Float = 0.13f,
) {
  val ringWidth = size * ringRatio
  val hasLimit = limit > 0
  Box(
    modifier = Modifier
      .size(size)
      .clip(CircleShape)
      .background(if (hasLimit) Color.White else InactiveSurface)
      .border(
        width = ringWidth,
        color = if (hasLimit) LimitRed else InactiveTint,
        shape = CircleShape,
      ),
    contentAlignment = Alignment.Center,
  ) {
    if (hasLimit) {
      val fontSizeSp = when {
        limit >= 100 -> size.value * 0.34f
        else -> size.value * 0.43f
      }
      Text(
        text = "$limit",
        fontFamily = BeVietnamProFont,
        fontWeight = FontWeight.Bold,
        fontSize = fontSizeSp.sp,
        lineHeight = fontSizeSp.sp,
        color = Color(0xFF0E1013),
        maxLines = 1,
        textAlign = TextAlign.Center,
      )
    } else {
      Text(
        text = "--",
        fontFamily = BeVietnamProFont,
        fontWeight = FontWeight.Bold,
        fontSize = (size.value * 0.34f).sp,
        color = InactiveTint,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun InactiveSignPlaceholder(size: Dp) {
  Box(
    modifier = Modifier
      .size(size)
      .clip(CircleShape)
      .background(InactiveSurface)
      .border(width = size * 0.10f, color = Color(0xFF3E4550), shape = CircleShape),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .width(size * 0.36f)
        .height(size * 0.08f)
        .clip(RoundedCornerShape(2.dp))
        .background(InactiveTint),
    )
  }
}

@Composable
private fun CameraAlertCircle(
  active: Boolean,
  redLight: Boolean,
  size: Dp,
) {
  val bg = when {
    !active -> InactiveSurface
    redLight -> CameraRedOrange
    else -> CameraAmber
  }
  val fg = if (active) Color.White else InactiveTint

  Canvas(modifier = Modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val cx = w / 2f
    val cy = h / 2f
    val r = minOf(w, h) / 2f
    drawCircle(color = bg, radius = r, center = Offset(cx, cy))

    if (active && redLight) {
      // Clean white traffic-light glyph
      val bodyW = r * 0.62f
      val bodyH = r * 1.18f
      drawRoundRect(
        color = fg,
        topLeft = Offset(cx - bodyW / 2f, cy - bodyH / 2f),
        size = Size(bodyW, bodyH),
        cornerRadius = CornerRadius(r * 0.18f, r * 0.18f),
      )
      val dotR = r * 0.14f
      drawCircle(Color(0xFFEF2A23), dotR, Offset(cx, cy - r * 0.33f))
      drawCircle(Color(0xFFFACC15), dotR, Offset(cx, cy))
      drawCircle(Color(0xFF22C55E), dotR, Offset(cx, cy + r * 0.33f))
      return@Canvas
    }

    // Crisp white CCTV camera silhouette matching reference bubble
    val s = r / 24f
    val rad = 22.0 * PI / 180.0
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    fun pt(lx: Float, ly: Float) = Offset(
      cx + (lx * cosA - ly * sinA) * s,
      cy + (lx * sinA + ly * cosA) * s,
    )

    // Camera housing body
    val body = Path().apply {
      val p0 = pt(-9.5f, -7.5f)
      val p1 = pt(9.5f, -7.5f)
      val p2 = pt(8.5f, 3.8f)
      val p3 = pt(-9.5f, 3.8f)
      moveTo(p0.x, p0.y)
      lineTo(p1.x, p1.y)
      lineTo(p2.x, p2.y)
      lineTo(p3.x, p3.y)
      close()
    }
    drawPath(body, fg)
    drawPath(body, fg, style = Stroke(width = 1.6f * s, join = StrokeJoin.Round))

    // Lower rear base / hood lip under camera body
    val lower = Path().apply {
      val q0 = pt(-4.0f, 3.2f)
      val q1 = pt(6.5f, 3.2f)
      val q2 = pt(5.5f, 6.2f)
      val q3 = pt(-4.0f, 6.2f)
      moveTo(q0.x, q0.y)
      lineTo(q1.x, q1.y)
      lineTo(q2.x, q2.y)
      lineTo(q3.x, q3.y)
      close()
    }
    drawPath(lower, fg)

    // Top-right angled lens hood visor
    val lens = Path().apply {
      val l0 = pt(9.2f, -6.2f)
      val l1 = pt(12.8f, -5.2f)
      val l2 = pt(11.0f, 1.8f)
      val l3 = pt(8.2f, 1.4f)
      moveTo(l0.x, l0.y)
      lineTo(l1.x, l1.y)
      lineTo(l2.x, l2.y)
      lineTo(l3.x, l3.y)
      close()
    }
    drawPath(lens, fg)

    // Wall-mount vertical plate on left
    val plateLeft = cx - 13.8f * s
    drawRoundRect(
      color = fg,
      topLeft = Offset(plateLeft, cy + 3.0f * s),
      size = Size(2.8f * s, 9.2f * s),
      cornerRadius = CornerRadius(1.2f * s, 1.2f * s),
    )

    // Elbow arm connecting mount plate to bottom of camera
    val arm = Path().apply {
      moveTo(plateLeft + 1.8f * s, cy + 7.6f * s)
      lineTo(cx - 5.2f * s, cy + 7.6f * s)
      lineTo(cx - 2.6f * s, cy + 3.2f * s)
    }
    drawPath(
      path = arm,
      color = fg,
      style = Stroke(width = 3.0f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
  }
}
