package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.GofaIcons
import com.example.model.RoadSignType
import com.example.ui.theme.BeVietnamProFont

val GofaRingRed = Color(0xFFF3425E)
val GofaSignBlue = Color(0xFF3584F7)
private val GofaAiBlue = Color(0xFF2E6DA4)
private val GofaInk = Color(0xFF0B0D10)
private val GofaAmber = Color(0xFFFACC15)
private val GofaGreen = Color(0xFF16A34A)
private val GofaSlashRed = Color(0xFFEF233C)

fun gofaSignTitle(id: Int): String {
  val name = GofaIcons.NAMES.getOrNull(id) ?: return "Cảnh báo"
  if (name.startsWith("speed_")) {
    return "Tốc độ tối đa ${name.removePrefix("speed_")}"
  }
  return when (name) {
    "no_overtaking" -> "Cấm vượt"
    "end_no_overtaking" -> "Hết cấm vượt"
    "urban_start" -> "Vào khu dân cư"
    "urban_end" -> "Hết khu dân cư"
    "no_parking" -> "Cấm đỗ xe"
    "no_stopping" -> "Cấm dừng và đỗ"
    "no_parking_odd" -> "Cấm đỗ ngày lẻ"
    "no_parking_even" -> "Cấm đỗ ngày chẵn"
    "no_left" -> "Cấm rẽ trái"
    "no_right" -> "Cấm rẽ phải"
    "no_uturn_left" -> "Cấm quay đầu trái"
    "no_uturn_right" -> "Cấm quay đầu phải"
    "no_left_uturn" -> "Cấm rẽ trái & quay đầu"
    "no_right_uturn" -> "Cấm rẽ phải & quay đầu"
    "cam" -> "Camera phạt nguội"
    "cam_speed" -> "Camera tốc độ"
    "cam_redlight" -> "Camera đèn đỏ"
    "cam_ai" -> "Camera AI"
    else -> "Biển báo"
  }
}

fun gofaSignAccentColor(id: Int): Color {
  val name = GofaIcons.NAMES.getOrNull(id) ?: return GofaRingRed
  return when (name) {
    "urban_start" -> GofaSignBlue
    "urban_end" -> Color(0xFF475569)
    "end_no_overtaking" -> Color(0xFF475569)
    "cam_ai" -> GofaAiBlue
    else -> GofaRingRed
  }
}

fun gofaFallbackIconId(sign: RoadSignType): Int = when (sign) {
  RoadSignType.SPEED_CAM -> GofaIcons.NAMES.indexOf("cam_speed")
  RoadSignType.RED_LIGHT_CAM -> GofaIcons.NAMES.indexOf("cam_redlight")
  RoadSignType.RESIDENTIAL_IN -> GofaIcons.NAMES.indexOf("urban_start")
  RoadSignType.RESIDENTIAL_OUT -> GofaIcons.NAMES.indexOf("urban_end")
  RoadSignType.NO_OVERTAKE -> GofaIcons.NAMES.indexOf("no_overtaking")
  RoadSignType.END_NO_OVERTAKE -> GofaIcons.NAMES.indexOf("end_no_overtaking")
  RoadSignType.NO_LEFT_TURN -> GofaIcons.NAMES.indexOf("no_left")
  RoadSignType.NO_RIGHT_TURN -> GofaIcons.NAMES.indexOf("no_right")
  RoadSignType.NO_UTURN -> GofaIcons.NAMES.indexOf("no_uturn_left")
  RoadSignType.NO_PARKING -> GofaIcons.NAMES.indexOf("no_parking")
  else -> -1
}

/**
 * Razor-sharp vector reproduction of all 27 Gofa road signs, cameras, and speed limits.
 * Matches Gofa's exact coral-red ring (#F3425E), royal blue (#3584F7), and crisp black glyphs.
 */
@Composable
fun GofaVectorSign(
  id: Int,
  size: Dp,
  modifier: Modifier = Modifier,
) {
  val name = GofaIcons.NAMES.getOrNull(id) ?: return
  val desc = gofaSignTitle(id)

  if (name.startsWith("speed_")) {
    val speedStr = name.removePrefix("speed_")
    val isThreeDigits = speedStr.length >= 3
    val fontSizeSp = with(LocalDensity.current) {
      val px = size.toPx()
      (px * (if (isThreeDigits) 0.34f else 0.44f)).toSp()
    }
    Box(
      modifier = modifier
        .size(size)
        .semantics { contentDescription = desc },
      contentAlignment = Alignment.Center,
    ) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        drawRedRingBase(fill = Color.White)
      }
      Text(
        text = speedStr,
        fontFamily = BeVietnamProFont,
        fontWeight = FontWeight.Bold,
        fontSize = fontSizeSp,
        lineHeight = fontSizeSp,
        letterSpacing = if (isThreeDigits) (-1.5).sp else (-0.5).sp,
        color = GofaInk,
        maxLines = 1,
        textAlign = TextAlign.Center,
      )
    }
    return
  }

  Box(
    modifier = modifier
      .size(size)
      .semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      when (name) {
        "cam" -> {
          drawRedRingBase(Color.White)
          drawGofaCctv(centerX = this.size.width * 0.50f, centerY = this.size.height * 0.50f, scale = this.size.width * 0.0086f, withAntenna = true)
        }
        "cam_speed" -> {
          drawRedRingBase(Color.White)
          drawGofaCctv(centerX = this.size.width * 0.46f, centerY = this.size.height * 0.36f, scale = this.size.width * 0.0067f, withAntenna = false)
          drawRoadBaseline()
          drawSpeedingCar(cx = this.size.width * 0.41f, bottomY = this.size.height * 0.78f, scale = this.size.width * 0.0056f)
          drawMiniSpeedSign(cx = this.size.width * 0.72f, bottomY = this.size.height * 0.78f, r = this.size.width * 0.105f)
        }
        "cam_redlight" -> {
          drawRedRingBase(Color.White)
          drawGofaCctv(centerX = this.size.width * 0.48f, centerY = this.size.height * 0.32f, scale = this.size.width * 0.0062f, withAntenna = false)
          drawTrafficLightGlyph(cx = this.size.width * 0.33f, topY = this.size.height * 0.50f, bottomY = this.size.height * 0.87f, w = this.size.width * 0.11f)
          drawRoadBaseline(startRatio = 0.44f, endRatio = 0.82f, yRatio = 0.76f)
          drawSpeedingCar(cx = this.size.width * 0.63f, bottomY = this.size.height * 0.755f, scale = this.size.width * 0.0050f)
        }
        "cam_ai" -> {
          drawRedRingBase(Color.White)
          drawGofaCctv(centerX = this.size.width * 0.49f, centerY = this.size.height * 0.33f, scale = this.size.width * 0.0061f, withAntenna = false)
          drawAiLettersGlyph(cx = this.size.width * 0.58f, cy = this.size.height * 0.66f, h = this.size.height * 0.25f)
        }
        "no_overtaking" -> {
          drawRedRingBase(Color.White)
          drawFrontCar(cx = this.size.width * 0.355f, cy = this.size.height * 0.51f, w = this.size.width * 0.25f, color = GofaRingRed)
          drawFrontCar(cx = this.size.width * 0.645f, cy = this.size.height * 0.51f, w = this.size.width * 0.25f, color = GofaInk)
        }
        "end_no_overtaking" -> {
          drawRedRingBase(Color.White)
          drawFrontCar(cx = this.size.width * 0.355f, cy = this.size.height * 0.51f, w = this.size.width * 0.25f, color = GofaRingRed)
          drawFrontCar(cx = this.size.width * 0.645f, cy = this.size.height * 0.51f, w = this.size.width * 0.25f, color = GofaInk)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
        "urban_start" -> drawUrbanSign(withSlash = false)
        "urban_end" -> drawUrbanSign(withSlash = true)
        "no_parking" -> {
          drawRedRingBase(GofaSignBlue)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.088f)
        }
        "no_stopping" -> {
          drawRedRingBase(GofaSignBlue)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.088f)
          drawSlash(topLeftToBottomRight = false, widthRatio = 0.088f)
        }
        "no_parking_odd" -> {
          drawRedRingBase(GofaSignBlue)
          val bw = this.size.width * 0.115f
          val bh = this.size.height * 0.56f
          drawRect(Color.White, Offset((this.size.width - bw) / 2f, (this.size.height - bh) / 2f), Size(bw, bh))
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
        "no_parking_even" -> {
          drawRedRingBase(GofaSignBlue)
          val bw = this.size.width * 0.095f
          val bh = this.size.height * 0.56f
          val gap = this.size.width * 0.068f
          val top = (this.size.height - bh) / 2f
          drawRect(Color.White, Offset(this.size.width / 2f - gap / 2f - bw, top), Size(bw, bh))
          drawRect(Color.White, Offset(this.size.width / 2f + gap / 2f, top), Size(bw, bh))
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
        "no_left" -> {
          drawRedRingBase(Color.White)
          drawTurnArrow(turnRight = false)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
        "no_right" -> {
          drawRedRingBase(Color.White)
          drawTurnArrow(turnRight = true)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
        "no_uturn_left" -> {
          drawRedRingBase(Color.White)
          drawUturnArrow(mirrorRight = false)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
        "no_uturn_right" -> {
          drawRedRingBase(Color.White)
          drawUturnArrow(mirrorRight = true)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
        "no_left_uturn" -> {
          drawRedRingBase(Color.White)
          drawTurnAndUturnArrow(mirrorRight = false)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
        "no_right_uturn" -> {
          drawRedRingBase(Color.White)
          drawTurnAndUturnArrow(mirrorRight = true)
          drawSlash(topLeftToBottomRight = true, widthRatio = 0.082f)
        }
      }
    }
    if (name == "cam_speed") {
      // Crisp "60" centered inside the mini speed limit sign on bottom-right
      val miniTextSp = with(LocalDensity.current) { (size.toPx() * 0.108f).toSp() }
      val signSize = size * 0.21f
      Box(
        modifier = Modifier
          .align(Alignment.Center)
          .size(signSize)
          .offset(x = size * 0.22f, y = size * 0.07f),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = "60",
          fontFamily = BeVietnamProFont,
          fontWeight = FontWeight.Bold,
          fontSize = miniTextSp,
          lineHeight = miniTextSp,
          letterSpacing = (-0.5).sp,
          color = GofaInk,
          maxLines = 1,
          textAlign = TextAlign.Center,
        )
      }
    }
  }
}

private fun DrawScope.drawRedRingBase(fill: Color) {
  val d = minOf(size.width, size.height)
  val r = d * 0.49f
  val ringW = d * 0.112f
  val c = Offset(size.width / 2f, size.height / 2f)
  drawCircle(color = fill, radius = r - ringW * 0.35f, center = c)
  drawCircle(color = GofaRingRed, radius = r - ringW / 2f, center = c, style = Stroke(width = ringW))
}

private fun DrawScope.drawSlash(topLeftToBottomRight: Boolean, widthRatio: Float) {
  val d = minOf(size.width, size.height)
  val c = Offset(size.width / 2f, size.height / 2f)
  val r = d * 0.41f
  val offset = r * 0.7071f
  val start = if (topLeftToBottomRight) Offset(c.x - offset, c.y - offset) else Offset(c.x - offset, c.y + offset)
  val end = if (topLeftToBottomRight) Offset(c.x + offset, c.y + offset) else Offset(c.x + offset, c.y - offset)
  drawLine(
    color = GofaRingRed,
    start = start,
    end = end,
    strokeWidth = d * widthRatio,
    cap = StrokeCap.Butt,
  )
}

private fun DrawScope.drawGofaCctv(centerX: Float, centerY: Float, scale: Float, withAntenna: Boolean) {
  val s = scale
  // Wall bracket on the left
  drawRoundRect(
    color = GofaInk,
    topLeft = Offset(centerX - 31f * s, centerY + 1f * s),
    size = Size(5.2f * s, 21f * s),
    cornerRadius = CornerRadius(2.2f * s, 2.2f * s),
  )
  // Horizontal strut + ball joint
  drawLine(GofaInk, Offset(centerX - 27f * s, centerY + 11.5f * s), Offset(centerX - 16f * s, centerY + 11.5f * s), strokeWidth = 4.2f * s)
  drawCircle(GofaInk, radius = 5.4f * s, center = Offset(centerX - 13.5f * s, centerY + 11.5f * s))
  // Elbow arm rising to camera housing
  drawLine(GofaInk, Offset(centerX - 12f * s, centerY + 10.5f * s), Offset(centerX - 2f * s, centerY + 0.5f * s), strokeWidth = 4.8f * s, cap = StrokeCap.Round)

  // Tilted CCTV housing body
  withTransform({
    rotate(degrees = 19f, pivot = Offset(centerX + 5f * s, centerY - 6f * s))
  }) {
    if (withAntenna) {
      drawLine(GofaInk, Offset(centerX - 18f * s, centerY - 14f * s), Offset(centerX - 23f * s, centerY - 31f * s), strokeWidth = 2.0f * s, cap = StrokeCap.Round)
      drawCircle(GofaInk, radius = 3.0f * s, center = Offset(centerX - 17.5f * s, centerY - 13f * s))
    }
    val housing = Path().apply {
      moveTo(centerX - 21f * s, centerY - 14f * s)
      lineTo(centerX + 20f * s, centerY - 13f * s)
      lineTo(centerX + 18f * s, centerY + 2f * s)
      lineTo(centerX - 21f * s, centerY + 2f * s)
      close()
    }
    drawPath(housing, GofaInk)
    // Crisp white separator line along lower lip
    drawLine(Color.White, Offset(centerX - 19f * s, centerY - 0.8f * s), Offset(centerX + 17f * s, centerY - 0.8f * s), strokeWidth = 1.6f * s)
    // Lens hood sticking out front-right
    drawRect(GofaInk, topLeft = Offset(centerX + 19.5f * s, centerY - 8.5f * s), size = Size(8.5f * s, 9.0f * s))
  }
}

private fun DrawScope.drawRoadBaseline(startRatio: Float = 0.21f, endRatio: Float = 0.79f, yRatio: Float = 0.79f) {
  drawLine(
    color = GofaInk,
    start = Offset(size.width * startRatio, size.height * yRatio),
    end = Offset(size.width * endRatio, size.height * yRatio),
    strokeWidth = size.height * 0.018f,
    cap = StrokeCap.Round,
  )
}

private fun DrawScope.drawSpeedingCar(cx: Float, bottomY: Float, scale: Float) {
  val s = scale
  // Speed lines behind car
  drawLine(GofaInk, Offset(cx - 32f * s, bottomY - 13f * s), Offset(cx - 21f * s, bottomY - 13f * s), strokeWidth = 2.0f * s, cap = StrokeCap.Round)
  drawLine(GofaInk, Offset(cx - 37f * s, bottomY - 9f * s), Offset(cx - 23f * s, bottomY - 9f * s), strokeWidth = 2.0f * s, cap = StrokeCap.Round)
  // Car silhouette
  val car = Path().apply {
    moveTo(cx - 21f * s, bottomY - 4f * s)
    lineTo(cx - 20f * s, bottomY - 11f * s)
    lineTo(cx - 12f * s, bottomY - 12f * s)
    lineTo(cx - 6f * s, bottomY - 19f * s)
    lineTo(cx + 8f * s, bottomY - 19f * s)
    lineTo(cx + 16f * s, bottomY - 11f * s)
    lineTo(cx + 23f * s, bottomY - 10f * s)
    lineTo(cx + 23f * s, bottomY - 4f * s)
    close()
  }
  drawPath(car, GofaInk)
  // Windows cutout
  val rearWin = Path().apply {
    moveTo(cx - 10f * s, bottomY - 12f * s)
    lineTo(cx - 5.5f * s, bottomY - 17f * s)
    lineTo(cx + 0.5f * s, bottomY - 17f * s)
    lineTo(cx + 0.5f * s, bottomY - 12f * s)
    close()
  }
  drawPath(rearWin, Color.White)
  val frontWin = Path().apply {
    moveTo(cx + 2.8f * s, bottomY - 12f * s)
    lineTo(cx + 2.8f * s, bottomY - 17f * s)
    lineTo(cx + 7.5f * s, bottomY - 17f * s)
    lineTo(cx + 13f * s, bottomY - 12f * s)
    close()
  }
  drawPath(frontWin, Color.White)
  // Wheels
  listOf(cx - 11.5f * s, cx + 13f * s).forEach { wx ->
    drawCircle(GofaInk, radius = 4.6f * s, center = Offset(wx, bottomY - 4.5f * s))
    drawCircle(Color.White, radius = 2.0f * s, center = Offset(wx, bottomY - 4.5f * s))
  }
}

private fun DrawScope.drawMiniSpeedSign(cx: Float, bottomY: Float, r: Float) {
  // Striped red/white pole
  val poleW = r * 0.32f
  val poleTop = bottomY - r * 1.15f
  val poleH = bottomY - poleTop
  drawRect(Color.White, Offset(cx - poleW / 2f, poleTop), Size(poleW, poleH))
  for (i in 0 until 3) {
    drawRect(
      color = GofaRingRed,
      topLeft = Offset(cx - poleW / 2f, poleTop + i * (poleH / 3f)),
      size = Size(poleW, poleH / 6f),
    )
  }
  drawRect(GofaRingRed, Offset(cx - poleW / 2f, poleTop), Size(poleW, poleH), style = Stroke(width = r * 0.06f))
  // Mini red-ring circle
  val sc = Offset(cx, poleTop - r * 0.85f)
  drawCircle(Color.White, radius = r, center = sc)
  drawCircle(GofaRingRed, radius = r - r * 0.14f, center = sc, style = Stroke(width = r * 0.24f))
}

private fun DrawScope.drawTrafficLightGlyph(cx: Float, topY: Float, bottomY: Float, w: Float) {
  val bodyH = (bottomY - topY) * 0.65f
  drawLine(GofaInk, Offset(cx, topY + bodyH - 2f), Offset(cx, bottomY), strokeWidth = w * 0.28f, cap = StrokeCap.Round)
  drawRoundRect(
    color = GofaInk,
    topLeft = Offset(cx - w / 2f, topY),
    size = Size(w, bodyH),
    cornerRadius = CornerRadius(w * 0.35f, w * 0.35f),
  )
  // Small side visors
  listOf(0.20f, 0.50f, 0.80f).forEach { f ->
    val ly = topY + bodyH * f
    drawLine(GofaInk, Offset(cx - w * 0.85f, ly - w * 0.08f), Offset(cx - w * 0.4f, ly - w * 0.08f), strokeWidth = w * 0.14f, cap = StrokeCap.Round)
    drawLine(GofaInk, Offset(cx + w * 0.4f, ly - w * 0.08f), Offset(cx + w * 0.85f, ly - w * 0.08f), strokeWidth = w * 0.14f, cap = StrokeCap.Round)
  }
  val dotR = w * 0.24f
  drawCircle(GofaSlashRed, dotR, Offset(cx, topY + bodyH * 0.22f))
  drawCircle(GofaAmber, dotR, Offset(cx, topY + bodyH * 0.50f))
  drawCircle(GofaGreen, dotR, Offset(cx, topY + bodyH * 0.78f))
}

private fun DrawScope.drawAiLettersGlyph(cx: Float, cy: Float, h: Float) {
  val stroke = Stroke(width = h * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
  val top = cy - h / 2f
  val bot = cy + h / 2f
  val aLeft = cx - h * 0.72f
  val aMid = cx - h * 0.34f
  val aRight = cx + h * 0.04f
  val aPath = Path().apply {
    moveTo(aLeft, bot)
    lineTo(aMid, top)
    lineTo(aRight, bot)
    moveTo(aLeft + h * 0.14f, cy + h * 0.16f)
    lineTo(aRight - h * 0.14f, cy + h * 0.16f)
  }
  drawPath(aPath, GofaAiBlue, style = stroke)
  // Crisp "I"
  val iX = cx + h * 0.36f
  drawLine(GofaAiBlue, Offset(iX, top), Offset(iX, bot), strokeWidth = h * 0.13f, cap = StrokeCap.Round)
}

private fun DrawScope.drawFrontCar(cx: Float, cy: Float, w: Float, color: Color) {
  val h = w * 0.96f
  val left = cx - w / 2f
  val top = cy - h / 2f
  // Roof & cabin outline
  val cabin = Path().apply {
    moveTo(left + w * 0.16f, top + h * 0.42f)
    lineTo(left + w * 0.24f, top + h * 0.10f)
    quadraticTo(cx, top + h * 0.06f, left + w * 0.76f, top + h * 0.10f)
    lineTo(left + w * 0.84f, top + h * 0.42f)
    close()
  }
  drawPath(cabin, color, style = Stroke(width = w * 0.09f, join = StrokeJoin.Round))
  // Lower bumper body
  drawRoundRect(
    color = color,
    topLeft = Offset(left + w * 0.06f, top + h * 0.42f),
    size = Size(w * 0.88f, h * 0.38f),
    cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
  )
  // Tires
  drawRoundRect(color, Offset(left + w * 0.12f, top + h * 0.74f), Size(w * 0.20f, h * 0.22f), CornerRadius(w * 0.06f))
  drawRoundRect(color, Offset(left + w * 0.68f, top + h * 0.74f), Size(w * 0.20f, h * 0.22f), CornerRadius(w * 0.06f))
  // Headlights
  drawCircle(Color.White, radius = w * 0.075f, center = Offset(left + w * 0.21f, top + h * 0.59f))
  drawCircle(Color.White, radius = w * 0.075f, center = Offset(left + w * 0.79f, top + h * 0.59f))
  // Grille bars
  drawLine(Color.White, Offset(left + w * 0.34f, top + h * 0.56f), Offset(left + w * 0.66f, top + h * 0.56f), strokeWidth = w * 0.045f)
  drawLine(Color.White, Offset(left + w * 0.34f, top + h * 0.64f), Offset(left + w * 0.66f, top + h * 0.64f), strokeWidth = w * 0.045f)
}

private fun DrawScope.drawUrbanSign(withSlash: Boolean) {
  val w = size.width
  val h = size.height
  val top = h * 0.11f
  val rectH = h * 0.78f
  val rectW = w * 0.94f
  val left = (w - rectW) / 2f
  val cr = CornerRadius(w * 0.045f, w * 0.045f)

  drawRoundRect(GofaSignBlue, Offset(left, top), Size(rectW, rectH), cr)
  drawRoundRect(Color(0xFF1E3A5F), Offset(left, top), Size(rectW, rectH), cr, style = Stroke(width = w * 0.018f))
  drawRoundRect(Color.White, Offset(left + w * 0.032f, top + h * 0.032f), Size(rectW - w * 0.064f, rectH - h * 0.064f), cr, style = Stroke(width = w * 0.022f))

  // City skyline silhouette matching Gofa urban_start / urban_end
  val base = top + rectH * 0.78f
  val sky = Path().apply {
    moveTo(left + rectW * 0.09f, base)
    lineTo(left + rectW * 0.09f, base - rectH * 0.19f)
    lineTo(left + rectW * 0.16f, base - rectH * 0.29f)
    lineTo(left + rectW * 0.23f, base - rectH * 0.19f)
    lineTo(left + rectW * 0.23f, base - rectH * 0.09f)
    lineTo(left + rectW * 0.26f, base - rectH * 0.09f)
    lineTo(left + rectW * 0.26f, base - rectH * 0.41f)
    lineTo(left + rectW * 0.315f, base - rectH * 0.56f)
    lineTo(left + rectW * 0.37f, base - rectH * 0.41f)
    lineTo(left + rectW * 0.37f, base - rectH * 0.16f)
    lineTo(left + rectW * 0.43f, base - rectH * 0.23f)
    lineTo(left + rectW * 0.52f, base - rectH * 0.16f)
    lineTo(left + rectW * 0.52f, base - rectH * 0.49f)
    lineTo(left + rectW * 0.625f, base - rectH * 0.49f)
    lineTo(left + rectW * 0.625f, base - rectH * 0.14f)
    lineTo(left + rectW * 0.67f, base - rectH * 0.14f)
    lineTo(left + rectW * 0.67f, base - rectH * 0.31f)
    lineTo(left + rectW * 0.745f, base - rectH * 0.40f)
    lineTo(left + rectW * 0.82f, base - rectH * 0.31f)
    lineTo(left + rectW * 0.82f, base - rectH * 0.18f)
    lineTo(left + rectW * 0.87f, base - rectH * 0.25f)
    lineTo(left + rectW * 0.92f, base - rectH * 0.18f)
    lineTo(left + rectW * 0.92f, base)
    close()
  }
  drawPath(sky, Color.White)

  if (withSlash) {
    drawLine(
      color = GofaRingRed,
      start = Offset(left + w * 0.03f, top + rectH - h * 0.03f),
      end = Offset(left + rectW - w * 0.03f, top + h * 0.03f),
      strokeWidth = w * 0.072f,
      cap = StrokeCap.Butt,
    )
  }
}

private fun DrawScope.drawTurnArrow(turnRight: Boolean) {
  val d = minOf(size.width, size.height)
  val cx = size.width / 2f
  val cy = size.height / 2f
  withTransform({
    if (turnRight) scale(-1f, 1f, pivot = Offset(cx, cy))
  }) {
    val sw = d * 0.092f
    val shaft = Path().apply {
      moveTo(cx + d * 0.14f, cy + d * 0.26f)
      lineTo(cx + d * 0.14f, cy - d * 0.05f)
      quadraticTo(cx + d * 0.14f, cy - d * 0.15f, cx + d * 0.04f, cy - d * 0.15f)
      lineTo(cx - d * 0.15f, cy - d * 0.15f)
    }
    drawPath(shaft, GofaInk, style = Stroke(width = sw, cap = StrokeCap.Butt, join = StrokeJoin.Round))
    val head = Path().apply {
      moveTo(cx - d * 0.28f, cy - d * 0.15f)
      lineTo(cx - d * 0.11f, cy - d * 0.27f)
      lineTo(cx - d * 0.11f, cy - d * 0.03f)
      close()
    }
    drawPath(head, GofaInk)
  }
}

private fun DrawScope.drawUturnArrow(mirrorRight: Boolean) {
  val d = minOf(size.width, size.height)
  val cx = size.width / 2f
  val cy = size.height / 2f
  withTransform({
    if (mirrorRight) scale(-1f, 1f, pivot = Offset(cx, cy))
  }) {
    val sw = d * 0.092f
    val shaft = Path().apply {
      moveTo(cx + d * 0.11f, cy + d * 0.27f)
      lineTo(cx + d * 0.11f, cy - d * 0.07f)
      arcTo(
        rect = Rect(cx - d * 0.11f, cy - d * 0.26f, cx + d * 0.11f, cy - d * 0.04f),
        startAngleDegrees = 0f,
        sweepAngleDegrees = -180f,
        forceMoveTo = false,
      )
      lineTo(cx - d * 0.11f, cy + d * 0.11f)
    }
    drawPath(shaft, GofaInk, style = Stroke(width = sw, cap = StrokeCap.Butt, join = StrokeJoin.Round))
    val head = Path().apply {
      moveTo(cx - d * 0.11f, cy + d * 0.25f)
      lineTo(cx - d * 0.22f, cy + d * 0.06f)
      lineTo(cx, cy + d * 0.06f)
      close()
    }
    drawPath(head, GofaInk)
  }
}

private fun DrawScope.drawTurnAndUturnArrow(mirrorRight: Boolean) {
  val d = minOf(size.width, size.height)
  val cx = size.width / 2f
  val cy = size.height / 2f
  withTransform({
    if (mirrorRight) scale(-1f, 1f, pivot = Offset(cx, cy))
  }) {
    val sw = d * 0.078f
    // U-turn loop
    val uturn = Path().apply {
      moveTo(cx + d * 0.16f, cy + d * 0.27f)
      lineTo(cx + d * 0.16f, cy - d * 0.05f)
      arcTo(
        rect = Rect(cx - d * 0.05f, cy - d * 0.22f, cx + d * 0.16f, cy - d * 0.01f),
        startAngleDegrees = 0f,
        sweepAngleDegrees = -180f,
        forceMoveTo = false,
      )
      lineTo(cx - d * 0.05f, cy + d * 0.12f)
    }
    drawPath(uturn, GofaInk, style = Stroke(width = sw, cap = StrokeCap.Butt, join = StrokeJoin.Round))
    // Left turn branch
    drawLine(
      GofaInk,
      Offset(cx + d * 0.06f, cy - d * 0.115f),
      Offset(cx - d * 0.20f, cy - d * 0.115f),
      strokeWidth = sw,
      cap = StrokeCap.Butt,
    )
    // U-turn head
    val uHead = Path().apply {
      moveTo(cx - d * 0.05f, cy + d * 0.26f)
      lineTo(cx - d * 0.15f, cy + d * 0.10f)
      lineTo(cx + d * 0.05f, cy + d * 0.10f)
      close()
    }
    drawPath(uHead, GofaInk)
    // Left arrow head
    val lHead = Path().apply {
      moveTo(cx - d * 0.31f, cy - d * 0.115f)
      lineTo(cx - d * 0.17f, cy - d * 0.22f)
      lineTo(cx - d * 0.17f, cy - d * 0.01f)
      close()
    }
    drawPath(lHead, GofaInk)
  }
}
