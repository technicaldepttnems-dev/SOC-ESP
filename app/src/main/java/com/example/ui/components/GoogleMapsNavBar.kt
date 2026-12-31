package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ManeuverType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val ROAD_SHIELD_REGEX = Regex(
  pattern = """\b((?:ĐT|DT|QL|CT|TL|AH)\s?-?\s?\d{1,3}[A-Z]?)\b""",
  option = RegexOption.IGNORE_CASE,
)

/**
 * Detects Vietnamese highway/provincial/national route codes (e.g. DT601, ĐT 601, QL1A, CT01, TL768)
 * and returns a compact normalized badge string like "DT601" or "QL1A", or null if regular street.
 */
fun parseVietnameseRoadShield(rawStreet: String): String? {
  if (rawStreet.isBlank()) return null
  val match = ROAD_SHIELD_REGEX.find(rawStreet.trim()) ?: return null
  return match.groupValues[1]
    .replace("ĐT", "DT", ignoreCase = true)
    .replace("đt", "DT")
    .replace(" ", "")
    .replace("-", "")
    .uppercase(Locale.US)
}

/** Formats turn distance in Google Maps Vietnamese style (e.g. "3,1 km", "12 km", "250 m"). */
fun formatGoogleNavDistance(meters: Int): String {
  val safe = meters.coerceAtLeast(0)
  return when {
    safe >= 10_000 -> "${(safe / 1000.0).roundToInt()} km"
    safe >= 1_000 -> {
      val km = safe / 1000.0
      String.format(Locale.US, "%.1f km", km).replace('.', ',')
    }
    safe >= 10 -> "${safe} m"
    else -> "0 m"
  }
}

/** Computes real clock arrival time (e.g. "17:33") from remaining route duration in seconds. */
fun formatArrivalClock(durationSeconds: Double): String {
  val etaMs = System.currentTimeMillis() + (durationSeconds.coerceAtLeast(60.0) * 1000.0).toLong()
  return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(etaMs))
}

/**
 * Google Maps-inspired deep teal navigation bar:
 * Left: crisp bold white curved turn arrow + distance below (e.g. "3,1 km").
 * Right: blue rounded highway shield (e.g. "DT601") or bold Vietnamese street name,
 *        plus muted light teal arrival clock time ("17:33") below.
 */
@Composable
fun GoogleMapsNavBar(
  maneuver: ManeuverType,
  distanceMeters: Int,
  streetText: String,
  etaClockText: String,
  modifier: Modifier = Modifier,
) {
  val tealBg = Color(0xFF056969)
  val tealBorder = Color(0xFF0E8080)
  val shieldBlue = Color(0xFF2B6FD6)
  val etaColor = Color(0xFFBDDCDC)
  val shieldCode = parseVietnameseRoadShield(streetText)

  Column(
    modifier = modifier
      .fillMaxWidth()
      .background(tealBg)
      .testTag("google_maps_nav_bar"),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(1.dp)
        .background(tealBorder),
    )
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      // Left: turn arrow + distance below
      Column(
        modifier = Modifier.widthIn(min = 60.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        GoogleTurnArrowGlyph(
          maneuver = maneuver,
          color = Color.White,
          modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.height(1.dp))
        Text(
          text = formatGoogleNavDistance(distanceMeters),
          color = Color.White,
          fontSize = 11.5.sp,
          fontWeight = FontWeight.Medium,
          lineHeight = 13.sp,
          maxLines = 1,
        )
      }

      Spacer(Modifier.width(10.dp))

      // Right: highway shield OR street name + ETA clock time below
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.Center,
      ) {
        if (shieldCode != null) {
          Surface(
            shape = RoundedCornerShape(5.dp),
            color = shieldBlue,
            border = BorderStroke(1.5.dp, Color.White),
          ) {
            Text(
              text = shieldCode,
              color = Color.White,
              fontSize = 15.sp,
              fontWeight = FontWeight.Bold,
              letterSpacing = 0.3.sp,
              maxLines = 1,
              modifier = Modifier.padding(horizontal = 9.dp, vertical = 1.dp),
            )
          }
        } else {
          Text(
            text = streetText.ifBlank { "Tiếp tục đi thẳng" },
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
          )
        }
        Spacer(Modifier.height(1.dp))
        Text(
          text = etaClockText.ifBlank { "--:--" },
          color = etaColor,
          fontSize = 12.sp,
          fontWeight = FontWeight.Normal,
          lineHeight = 14.sp,
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun GoogleTurnArrowGlyph(
  maneuver: ManeuverType,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val strokeW = (w * 0.145f).coerceAtLeast(3f)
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
      ManeuverType.RIGHT -> {
        val shaft = Path().apply {
          moveTo(w * 0.30f, h * 0.88f)
          lineTo(w * 0.30f, h * 0.50f)
          quadraticTo(w * 0.30f, h * 0.30f, w * 0.50f, h * 0.30f)
          lineTo(w * 0.68f, h * 0.30f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(
          tip = Offset(w * 0.88f, h * 0.30f),
          backLeft = Offset(w * 0.62f, h * 0.12f),
          backRight = Offset(w * 0.62f, h * 0.48f),
        )
      }
      ManeuverType.LEFT -> {
        val shaft = Path().apply {
          moveTo(w * 0.70f, h * 0.88f)
          lineTo(w * 0.70f, h * 0.50f)
          quadraticTo(w * 0.70f, h * 0.30f, w * 0.50f, h * 0.30f)
          lineTo(w * 0.32f, h * 0.30f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(
          tip = Offset(w * 0.12f, h * 0.30f),
          backLeft = Offset(w * 0.38f, h * 0.12f),
          backRight = Offset(w * 0.38f, h * 0.48f),
        )
      }
      ManeuverType.SLIGHT_RIGHT -> {
        val shaft = Path().apply {
          moveTo(w * 0.36f, h * 0.88f)
          lineTo(w * 0.36f, h * 0.56f)
          lineTo(w * 0.68f, h * 0.24f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(
          tip = Offset(w * 0.82f, h * 0.10f),
          backLeft = Offset(w * 0.53f, h * 0.13f),
          backRight = Offset(w * 0.79f, h * 0.39f),
        )
      }
      ManeuverType.SLIGHT_LEFT -> {
        val shaft = Path().apply {
          moveTo(w * 0.64f, h * 0.88f)
          lineTo(w * 0.64f, h * 0.56f)
          lineTo(w * 0.32f, h * 0.24f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(
          tip = Offset(w * 0.18f, h * 0.10f),
          backLeft = Offset(w * 0.47f, h * 0.13f),
          backRight = Offset(w * 0.21f, h * 0.39f),
        )
      }
      ManeuverType.SHARP_RIGHT -> {
        val shaft = Path().apply {
          moveTo(w * 0.30f, h * 0.86f)
          lineTo(w * 0.30f, h * 0.28f)
          quadraticTo(w * 0.30f, h * 0.16f, w * 0.44f, h * 0.24f)
          lineTo(w * 0.70f, h * 0.48f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(
          tip = Offset(w * 0.84f, h * 0.62f),
          backLeft = Offset(w * 0.76f, h * 0.34f),
          backRight = Offset(w * 0.54f, h * 0.56f),
        )
      }
      ManeuverType.SHARP_LEFT -> {
        val shaft = Path().apply {
          moveTo(w * 0.70f, h * 0.86f)
          lineTo(w * 0.70f, h * 0.28f)
          quadraticTo(w * 0.70f, h * 0.16f, w * 0.56f, h * 0.24f)
          lineTo(w * 0.30f, h * 0.48f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(
          tip = Offset(w * 0.16f, h * 0.62f),
          backLeft = Offset(w * 0.24f, h * 0.34f),
          backRight = Offset(w * 0.46f, h * 0.56f),
        )
      }
      ManeuverType.UTURN -> {
        val shaft = Path().apply {
          moveTo(w * 0.66f, h * 0.86f)
          lineTo(w * 0.66f, h * 0.36f)
          cubicTo(w * 0.66f, h * 0.12f, w * 0.30f, h * 0.12f, w * 0.30f, h * 0.36f)
          lineTo(w * 0.30f, h * 0.60f)
        }
        drawPath(shaft, color = color, style = shaftStroke)
        drawHead(
          tip = Offset(w * 0.30f, h * 0.84f),
          backLeft = Offset(w * 0.12f, h * 0.58f),
          backRight = Offset(w * 0.48f, h * 0.58f),
        )
      }
      ManeuverType.ROUNDABOUT -> {
        drawCircle(
          color = color,
          radius = w * 0.18f,
          center = Offset(w * 0.48f, h * 0.54f),
          style = Stroke(width = strokeW * 0.85f),
        )
        drawLine(
          color = color,
          start = Offset(w * 0.48f, h * 0.90f),
          end = Offset(w * 0.48f, h * 0.72f),
          strokeWidth = strokeW,
          cap = StrokeCap.Round,
        )
        drawLine(
          color = color,
          start = Offset(w * 0.62f, h * 0.42f),
          end = Offset(w * 0.78f, h * 0.26f),
          strokeWidth = strokeW,
          cap = StrokeCap.Round,
        )
        drawHead(
          tip = Offset(w * 0.88f, h * 0.16f),
          backLeft = Offset(w * 0.62f, h * 0.17f),
          backRight = Offset(w * 0.83f, h * 0.38f),
        )
      }
      else -> {
        // STRAIGHT / ARRIVE
        drawLine(
          color = color,
          start = Offset(w * 0.50f, h * 0.88f),
          end = Offset(w * 0.50f, h * 0.32f),
          strokeWidth = strokeW,
          cap = StrokeCap.Round,
        )
        drawHead(
          tip = Offset(w * 0.50f, h * 0.10f),
          backLeft = Offset(w * 0.28f, h * 0.38f),
          backRight = Offset(w * 0.72f, h * 0.38f),
        )
      }
    }
  }
}
