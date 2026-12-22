package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CydTouchPage
import com.example.model.Esp32Protocol
import com.example.model.HudState
import com.example.model.HudThemePreset
import com.example.model.ManeuverType
import com.example.ui.theme.BezelFrame
import com.example.ui.theme.BezelHighlight
import com.example.ui.theme.GoldPin
import com.example.ui.theme.JetBrainsMonoFont
import com.example.ui.theme.PcbDarkGreen
import com.example.ui.theme.SpaceGroteskFont
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun CydDisplayPreview(
  hud: HudState,
  page: CydTouchPage,
  bleConnected: Boolean,
  wifiConnected: Boolean,
  onSelectPage: (CydTouchPage) -> Unit,
  onToggleBlePreview: () -> Unit,
  onSetWifiModePreview: (Int) -> Unit,
  onSelectTheme: (HudThemePreset) -> Unit,
  onAdjustBrightness: (Int) -> Unit,
  onToggleAutoDim: () -> Unit,
  onRotate: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val landscape = hud.isLandscape()
  val ledColor = when {
    bleConnected -> Color(0xFF10B981)
    wifiConnected -> Color(0xFF22D3EE)
    else -> Color(0xFFFB7185)
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    // Hardware PCB bezel frame mimicking ESP32-2432S028 (Cheap Yellow Display)
    Box(
      modifier = Modifier
        .widthIn(max = if (landscape) 380.dp else 282.dp)
        .fillMaxWidth()
        .shadow(18.dp, RoundedCornerShape(22.dp), spotColor = hud.themePreset.primary.copy(alpha = 0.28f))
        .clip(RoundedCornerShape(22.dp))
        .background(
          Brush.linearGradient(
            listOf(PcbDarkGreen, BezelFrame, Color(0xFF0A121C))
          )
        )
        .border(1.5.dp, BezelHighlight, RoundedCornerShape(22.dp))
        .padding(12.dp),
    ) {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // PCB silkscreen header bar
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(ledColor),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = "ESP32-2432S028 • ${if (landscape) "320×240" else "240×320"}",
              fontFamily = JetBrainsMonoFont,
              fontSize = 9.sp,
              color = Color(0xFF8CA0BC),
            )
          }
          // Mini gold header pins
          Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(5) {
              Box(
                modifier = Modifier
                  .size(4.dp)
                  .clip(CircleShape)
                  .background(GoldPin),
              )
            }
          }
        }

        Spacer(Modifier.height(6.dp))

        // Inner TFT LCD Glass Screen (dimmed realistically according to brightness slider)
        val dimAlpha = 0.55f + (hud.brightness / 100f) * 0.45f
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (landscape) 4f / 3f else 3f / 4f)
            .clip(RoundedCornerShape(12.dp))
            .background(hud.themePreset.bg)
            .border(1.dp, hud.themePreset.border, RoundedCornerShape(12.dp))
            .alpha(dimAlpha),
        ) {
          AnimatedContent(
            targetState = page,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
            label = "cyd_page",
          ) { current ->
            when (current) {
              CydTouchPage.HUD -> CydHudContent(
                hud = hud,
                bleConnected = bleConnected,
                wifiConnected = wifiConnected,
                landscape = landscape,
                onOpenSettings = { onSelectPage(CydTouchPage.SETTINGS) },
              )
              else -> CydTouchSettingsOverlay(
                page = current,
                hud = hud,
                bleConnected = bleConnected,
                wifiConnected = wifiConnected,
                onSelectPage = onSelectPage,
                onToggleBlePreview = onToggleBlePreview,
                onSetWifiModePreview = onSetWifiModePreview,
                onSelectTheme = onSelectTheme,
                onAdjustBrightness = onAdjustBrightness,
                onToggleAutoDim = onToggleAutoDim,
                onRotate = onRotate,
              )
            }
          }
        }

        Spacer(Modifier.height(6.dp))
        Text(
          text = "Chạm biểu tượng bánh răng trên màn hình để mở Cài đặt cảm ứng CYD",
          style = MaterialTheme.typography.labelSmall,
          color = Color(0xFF7D93B2),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun CydHudContent(
  hud: HudState,
  bleConnected: Boolean,
  wifiConnected: Boolean,
  landscape: Boolean,
  onOpenSettings: () -> Unit,
) {
  val th = hud.themePreset
  Column(modifier = Modifier.fillMaxSize()) {
    // Glass Status Bar
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(28.dp)
        .background(th.surface)
        .padding(horizontal = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        MiniDotLabel("BLE", if (bleConnected) th.primary else th.textMuted)
        MiniDotLabel("WF", if (wifiConnected) th.secondary else th.textMuted)
        MiniDotLabel("GPS", if (hud.gpsLive) th.secondary else th.warning)
      }
      Text(
        text = hud.clockText,
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        color = th.textMain,
      )
      Box(
        modifier = Modifier
          .testTag("cyd_preview_settings_btn")
          .minimumInteractiveComponentSize()
          .size(width = 34.dp, height = 22.dp)
          .clip(RoundedCornerShape(6.dp))
          .background(th.surfaceAlt)
          .border(0.8.dp, th.border, RoundedCornerShape(6.dp))
          .clickable(onClick = onOpenSettings)
          .semantics { contentDescription = "Mở cài đặt cảm ứng ESP32" },
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Rounded.Settings,
          contentDescription = stringResource(R.string.cd_open_touch_settings),
          tint = th.primary,
          modifier = Modifier.size(14.dp),
        )
      }
    }
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(1.dp)
        .background(th.border),
    )

    if (landscape) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
      ) {
        // Hero Next-Turn Widget
        NextTurnWidget(
          hud = hud,
          modifier = Modifier
            .fillMaxWidth()
            .weight(0.42f),
        )
        // Bottom Row: Speedometer + Smooth Digital Compass
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .weight(0.58f),
          horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
          SpeedometerCard(
            hud = hud,
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight(),
          )
          CompassEtaCard(
            hud = hud,
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight(),
          )
        }
      }
    } else {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
      ) {
        NextTurnWidget(
          hud = hud,
          modifier = Modifier
            .fillMaxWidth()
            .weight(0.36f),
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .weight(0.5f),
          horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
          SpeedometerCard(
            hud = hud,
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight(),
          )
          CompassEtaCard(
            hud = hud,
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight(),
          )
        }
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .weight(0.14f)
            .clip(RoundedCornerShape(10.dp))
            .background(th.surface)
            .border(1.dp, th.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "ETA ${hud.etaText}",
            fontFamily = SpaceGroteskFont,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = th.secondary,
          )
          Text(
            text = hud.remainingText,
            fontFamily = SpaceGroteskFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = th.textMain,
          )
        }
      }
    }
  }
}

@Composable
private fun MiniDotLabel(label: String, color: Color) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(
      modifier = Modifier
        .size(5.dp)
        .clip(CircleShape)
        .background(color),
    )
    Spacer(Modifier.width(3.dp))
    Text(
      text = label,
      fontFamily = JetBrainsMonoFont,
      fontSize = 8.sp,
      fontWeight = FontWeight.SemiBold,
      color = color,
    )
  }
}

@Composable
private fun NextTurnWidget(hud: HudState, modifier: Modifier = Modifier) {
  val th = hud.themePreset
  val progress by animateFloatAsState(
    targetValue = hud.distanceProgress.coerceIn(0f, 1f),
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "turn_progress",
  )

  Row(
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .background(th.surface)
      .border(1.dp, th.border, RoundedCornerShape(12.dp))
      .padding(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .size(56.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(th.surfaceAlt)
        .border(1.2.dp, th.primary.copy(alpha = 0.7f), RoundedCornerShape(10.dp)),
      contentAlignment = Alignment.Center,
    ) {
      ManeuverArrowCanvas(
        maneuver = hud.maneuver,
        color = th.primary,
        bgColor = th.surfaceAlt,
        size = 38.dp,
      )
    }
    Spacer(Modifier.width(10.dp))
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.Center,
    ) {
      Row(verticalAlignment = Alignment.Bottom) {
        Text(
          text = if (hud.distanceValue > 0) "${hud.distanceValue}" else "--",
          fontFamily = SpaceGroteskFont,
          fontWeight = FontWeight.Bold,
          fontSize = 24.sp,
          lineHeight = 25.sp,
          color = th.textMain,
        )
        Spacer(Modifier.width(4.dp))
        Text(
          text = hud.distanceUnit,
          fontFamily = SpaceGroteskFont,
          fontWeight = FontWeight.SemiBold,
          fontSize = 13.sp,
          color = th.primary,
          modifier = Modifier.padding(bottom = 2.dp),
        )
      }
      Text(
        text = hud.streetLabel,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = th.textMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(Modifier.height(5.dp))
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(5.dp)
          .clip(RoundedCornerShape(50))
          .background(th.surfaceAlt),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(progress.coerceAtLeast(0.06f))
            .fillMaxHeight()
            .clip(RoundedCornerShape(50))
            .background(
              Brush.horizontalGradient(listOf(th.primary, th.secondary))
            ),
        )
      }
    }
  }
}

@Composable
private fun SpeedometerCard(hud: HudState, modifier: Modifier = Modifier) {
  val th = hud.themePreset
  val maxSpeed = if (hud.speedUnit == "mph") 90f else 140f
  val animatedFrac by animateFloatAsState(
    targetValue = (hud.speedValue / maxSpeed).coerceIn(0f, 1f),
    animationSpec = spring(stiffness = Spring.StiffnessLow),
    label = "speed_arc",
  )

  Box(
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .background(th.surface)
      .border(1.dp, th.border, RoundedCornerShape(12.dp))
      .padding(6.dp),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val diameter = minOf(size.width, size.height) * 0.86f
      val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f + 4f)
      val arcSize = Size(diameter, diameter)
      val strokeW = diameter * 0.085f
      val startAngle = 140f
      val sweep = 260f

      // Track
      drawArc(
        color = th.surfaceAlt,
        startAngle = startAngle,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = Stroke(width = strokeW, cap = StrokeCap.Round),
      )
      // Active multi-stop arc
      if (animatedFrac > 0.01f) {
        drawArc(
          brush = Brush.sweepGradient(
            listOf(th.primary, th.secondary, th.warning, th.primary)
          ),
          startAngle = startAngle,
          sweepAngle = sweep * animatedFrac,
          useCenter = false,
          topLeft = topLeft,
          size = arcSize,
          style = Stroke(width = strokeW, cap = StrokeCap.Round),
        )
      }
      // Subtle tick marks
      val cx = size.width / 2f
      val cy = topLeft.y + diameter / 2f
      val rIn = diameter * 0.36f
      val rOut = diameter * 0.42f
      for (i in 0..8) {
        val a = ((startAngle + sweep * i / 8f) * PI / 180.0)
        drawLine(
          color = if (i % 2 == 0) th.textMuted else th.border,
          start = Offset(cx + (cos(a) * rIn).toFloat(), cy + (sin(a) * rIn).toFloat()),
          end = Offset(cx + (cos(a) * rOut).toFloat(), cy + (sin(a) * rOut).toFloat()),
          strokeWidth = if (i % 2 == 0) 2.2f else 1.3f,
          cap = StrokeCap.Round,
        )
      }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Text(
        text = "${hud.speedValue}",
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 29.sp,
        color = th.textMain,
      )
      Text(
        text = hud.speedUnit,
        fontFamily = JetBrainsMonoFont,
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        color = th.primary,
      )
    }
  }
}

@Composable
private fun CompassEtaCard(hud: HudState, modifier: Modifier = Modifier) {
  val th = hud.themePreset
  // Continuous unwrapped heading so compass smoothly glides across 359° -> 0°
  var unwrappedHeading by remember { mutableFloatStateOf(hud.headingDeg) }
  val delta = ((hud.headingDeg - unwrappedHeading + 540f) % 360f) - 180f
  if (kotlin.math.abs(delta) > 0.1f) {
    unwrappedHeading += delta
  }
  val smoothDeg by animateFloatAsState(
    targetValue = unwrappedHeading,
    animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow),
    label = "compass_angle",
  )
  val normalizedDeg = ((smoothDeg % 360f) + 360f) % 360f
  val cardinal = remember(normalizedDeg) {
    val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    dirs[((normalizedDeg / 45f).roundToInt()) and 7]
  }

  Column(
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .background(th.surface)
      .border(1.dp, th.border, RoundedCornerShape(12.dp))
      .padding(6.dp)
      .semantics { contentDescription = "La bàn số hướng $cardinal ${normalizedDeg.roundToInt()} độ" },
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.SpaceBetween,
  ) {
    Box(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth(),
      contentAlignment = Alignment.Center,
    ) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        val r = minOf(size.width, size.height) * 0.44f
        val cx = size.width / 2f
        val cy = size.height / 2f

        // Bezel ring
        drawCircle(color = th.surfaceAlt, radius = r + 3f, center = Offset(cx, cy))
        drawCircle(color = th.border, radius = r + 3f, center = Offset(cx, cy), style = Stroke(2f))
        drawCircle(color = th.bg, radius = r - 1f, center = Offset(cx, cy))

        // Rotating ticks
        for (deg in 0 until 360 step 15) {
          val a = ((deg - smoothDeg - 90f) * PI / 180.0)
          val major = deg % 90 == 0
          val mid = deg % 45 == 0
          val rOut = r - 2f
          val rIn = r - if (major) 9f else if (mid) 6f else 4f
          drawLine(
            color = when {
              deg == 0 -> th.danger
              major -> th.textMain
              else -> th.border
            },
            start = Offset(cx + (cos(a) * rIn).toFloat(), cy + (sin(a) * rIn).toFloat()),
            end = Offset(cx + (cos(a) * rOut).toFloat(), cy + (sin(a) * rOut).toFloat()),
            strokeWidth = if (major) 2.5f else 1.2f,
            cap = StrokeCap.Round,
          )
        }

        // Destination bearing pip (cyan diamond)
        if (hud.bearingDeg >= 0f) {
          val ba = ((hud.bearingDeg - smoothDeg - 90f) * PI / 180.0)
          val bx = cx + (cos(ba) * r).toFloat()
          val by = cy + (sin(ba) * r).toFloat()
          drawCircle(color = th.primary, radius = 5f, center = Offset(bx, by))
          drawCircle(color = th.textMain, radius = 5f, center = Offset(bx, by), style = Stroke(1.5f))
        }

        // Fixed forward lubber triangle at top
        val lubber = Path().apply {
          moveTo(cx, cy - r - 6f)
          lineTo(cx - 5f, cy - r + 2f)
          lineTo(cx + 5f, cy - r + 2f)
          close()
        }
        drawPath(lubber, color = th.primary)

        // Smooth rotating North/South compass needle
        val na = ((-smoothDeg - 90f) * PI / 180.0)
        val nLen = r * 0.68f
        val sLen = r * 0.56f
        val perp = r * 0.16f
        val nx = cx + (cos(na) * nLen).toFloat()
        val ny = cy + (sin(na) * nLen).toFloat()
        val sx = cx - (cos(na) * sLen).toFloat()
        val sy = cy - (sin(na) * sLen).toFloat()
        val px = (-sin(na) * perp).toFloat()
        val py = (cos(na) * perp).toFloat()

        val northPath = Path().apply {
          moveTo(nx, ny)
          lineTo(cx + px, cy + py)
          lineTo(cx - px, cy - py)
          close()
        }
        val southPath = Path().apply {
          moveTo(sx, sy)
          lineTo(cx + px, cy + py)
          lineTo(cx - px, cy - py)
          close()
        }
        drawPath(northPath, color = th.danger)
        drawPath(southPath, color = th.textMuted)
        drawCircle(color = th.surface, radius = 4.5f, center = Offset(cx, cy))
        drawCircle(color = th.textMain, radius = 4.5f, center = Offset(cx, cy), style = Stroke(1.5f))
      }
    }
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 4.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        shape = RoundedCornerShape(6.dp),
        color = th.surfaceAlt,
        border = BorderStroke(0.8.dp, th.border),
      ) {
        Text(
          text = "$cardinal ${normalizedDeg.roundToInt().toString().padStart(3, '0')}°",
          fontFamily = JetBrainsMonoFont,
          fontSize = 9.sp,
          fontWeight = FontWeight.Bold,
          color = th.primary,
          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
      }
      Text(
        text = hud.etaText,
        fontFamily = SpaceGroteskFont,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = th.secondary,
      )
    }
  }
}

@Composable
fun ManeuverArrowCanvas(
  maneuver: ManeuverType,
  color: Color,
  bgColor: Color,
  size: Dp,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val cx = w / 2f
    val cy = h / 2f
    val stroke = w * 0.14f

    fun drawHead(tip: Offset, angleDeg: Float, len: Float = w * 0.28f) {
      val a1 = (angleDeg + 145f) * PI / 180.0
      val a2 = (angleDeg - 145f) * PI / 180.0
      val p = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(tip.x + (cos(a1) * len).toFloat(), tip.y + (sin(a1) * len).toFloat())
        lineTo(tip.x + (cos(a2) * len).toFloat(), tip.y + (sin(a2) * len).toFloat())
        close()
      }
      drawPath(p, color = color)
    }

    when (maneuver) {
      ManeuverType.STRAIGHT -> {
        drawLine(color, Offset(cx, h * 0.88f), Offset(cx, h * 0.22f), stroke, StrokeCap.Round)
        drawHead(Offset(cx, h * 0.10f), -90f)
      }
      ManeuverType.SLIGHT_LEFT -> {
        drawLine(color, Offset(cx + w * 0.16f, h * 0.88f), Offset(cx + w * 0.16f, cy), stroke, StrokeCap.Round)
        drawLine(color, Offset(cx + w * 0.16f, cy), Offset(w * 0.26f, h * 0.24f), stroke, StrokeCap.Round)
        drawHead(Offset(w * 0.18f, h * 0.16f), -135f)
      }
      ManeuverType.LEFT -> {
        drawLine(color, Offset(cx + w * 0.18f, h * 0.88f), Offset(cx + w * 0.18f, h * 0.36f), stroke, StrokeCap.Round)
        drawLine(color, Offset(cx + w * 0.18f, h * 0.36f), Offset(w * 0.26f, h * 0.36f), stroke, StrokeCap.Round)
        drawHead(Offset(w * 0.12f, h * 0.36f), 180f)
      }
      ManeuverType.SHARP_LEFT -> {
        drawLine(color, Offset(cx + w * 0.22f, h * 0.86f), Offset(cx + w * 0.22f, h * 0.26f), stroke, StrokeCap.Round)
        drawLine(color, Offset(cx + w * 0.22f, h * 0.26f), Offset(w * 0.22f, h * 0.60f), stroke, StrokeCap.Round)
        drawHead(Offset(w * 0.14f, h * 0.68f), 135f)
      }
      ManeuverType.SLIGHT_RIGHT -> {
        drawLine(color, Offset(cx - w * 0.16f, h * 0.88f), Offset(cx - w * 0.16f, cy), stroke, StrokeCap.Round)
        drawLine(color, Offset(cx - w * 0.16f, cy), Offset(w * 0.74f, h * 0.24f), stroke, StrokeCap.Round)
        drawHead(Offset(w * 0.82f, h * 0.16f), -45f)
      }
      ManeuverType.RIGHT -> {
        drawLine(color, Offset(cx - w * 0.18f, h * 0.88f), Offset(cx - w * 0.18f, h * 0.36f), stroke, StrokeCap.Round)
        drawLine(color, Offset(cx - w * 0.18f, h * 0.36f), Offset(w * 0.74f, h * 0.36f), stroke, StrokeCap.Round)
        drawHead(Offset(w * 0.88f, h * 0.36f), 0f)
      }
      ManeuverType.SHARP_RIGHT -> {
        drawLine(color, Offset(cx - w * 0.22f, h * 0.86f), Offset(cx - w * 0.22f, h * 0.26f), stroke, StrokeCap.Round)
        drawLine(color, Offset(cx - w * 0.22f, h * 0.26f), Offset(w * 0.78f, h * 0.60f), stroke, StrokeCap.Round)
        drawHead(Offset(w * 0.86f, h * 0.68f), 45f)
      }
      ManeuverType.UTURN -> {
        drawLine(color, Offset(cx + w * 0.22f, h * 0.86f), Offset(cx + w * 0.22f, h * 0.38f), stroke, StrokeCap.Round)
        drawArc(
          color = color,
          startAngle = 180f,
          sweepAngle = 180f,
          useCenter = false,
          topLeft = Offset(cx - w * 0.22f, h * 0.16f),
          size = Size(w * 0.44f, h * 0.44f),
          style = Stroke(stroke, cap = StrokeCap.Round),
        )
        drawLine(color, Offset(cx - w * 0.22f, h * 0.38f), Offset(cx - w * 0.22f, h * 0.62f), stroke, StrokeCap.Round)
        drawHead(Offset(cx - w * 0.22f, h * 0.76f), 90f)
      }
      ManeuverType.ROUNDABOUT -> {
        drawLine(color, Offset(cx, h * 0.90f), Offset(cx, h * 0.66f), stroke, StrokeCap.Round)
        drawCircle(color, radius = w * 0.22f, center = Offset(cx, cy - h * 0.04f), style = Stroke(stroke * 0.9f))
        drawLine(color, Offset(cx + w * 0.16f, cy - h * 0.18f), Offset(w * 0.78f, h * 0.20f), stroke * 0.9f, StrokeCap.Round)
        drawHead(Offset(w * 0.86f, h * 0.12f), -45f, w * 0.24f)
      }
      ManeuverType.ARRIVE -> {
        drawCircle(color, radius = w * 0.28f, center = Offset(cx, h * 0.38f))
        drawCircle(bgColor, radius = w * 0.12f, center = Offset(cx, h * 0.38f))
        val pin = Path().apply {
          moveTo(cx - w * 0.22f, h * 0.50f)
          lineTo(cx + w * 0.22f, h * 0.50f)
          lineTo(cx, h * 0.88f)
          close()
        }
        drawPath(pin, color = color)
      }
    }
  }
}

@Composable
private fun CydTouchSettingsOverlay(
  page: CydTouchPage,
  hud: HudState,
  bleConnected: Boolean,
  wifiConnected: Boolean,
  onSelectPage: (CydTouchPage) -> Unit,
  onToggleBlePreview: () -> Unit,
  onSetWifiModePreview: (Int) -> Unit,
  onSelectTheme: (HudThemePreset) -> Unit,
  onAdjustBrightness: (Int) -> Unit,
  onToggleAutoDim: () -> Unit,
  onRotate: (Int) -> Unit,
) {
  val th = hud.themePreset
  val title = when (page) {
    CydTouchPage.SETTINGS -> "CÀI ĐẶT CẢM ỨNG"
    CydTouchPage.BLE_PAIR -> "BLUETOOTH BLE"
    CydTouchPage.WIFI_SETUP -> "WI-FI CẤU HÌNH"
    CydTouchPage.DISPLAY -> "MÀN HÌNH & MÀU"
    else -> "HUD"
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(th.bg),
  ) {
    // Header with Back button
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(34.dp)
        .background(th.surface)
        .padding(horizontal = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier
          .testTag("cyd_touch_back_btn")
          .clip(RoundedCornerShape(6.dp))
          .background(th.surfaceAlt)
          .border(0.8.dp, th.border, RoundedCornerShape(6.dp))
          .clickable {
            onSelectPage(if (page == CydTouchPage.SETTINGS) CydTouchPage.HUD else CydTouchPage.SETTINGS)
          }
          .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescription = stringResource(R.string.cd_back_to_hud),
          tint = th.primary,
          modifier = Modifier.size(12.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text("Back", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = th.primary)
      }
      Spacer(Modifier.width(8.dp))
      Text(
        text = title,
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        color = th.textMain,
      )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(th.border))

    when (page) {
      CydTouchPage.SETTINGS -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TouchMenuTile(
              title = "Bluetooth",
              subtitle = if (bleConnected) "Đã ghép nối" else if (hud.bleEnabledOnCyd) "Đang phát..." else "Đã tắt",
              icon = Icons.Rounded.Bluetooth,
              accent = th.primary,
              th = th,
              onClick = { onSelectPage(CydTouchPage.BLE_PAIR) },
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            TouchMenuTile(
              title = "Wi-Fi",
              subtitle = hud.cydIp,
              icon = Icons.Rounded.Wifi,
              accent = th.secondary,
              th = th,
              onClick = { onSelectPage(CydTouchPage.WIFI_SETUP) },
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
          }
          Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TouchMenuTile(
              title = "Màn hình",
              subtitle = "${th.label} • ${hud.brightness}%",
              icon = Icons.Rounded.Palette,
              accent = th.warning,
              th = th,
              onClick = { onSelectPage(CydTouchPage.DISPLAY) },
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            TouchMenuTile(
              title = "Về HUD",
              subtitle = "Dẫn đường trực tiếp",
              icon = Icons.Rounded.BrightnessMedium,
              accent = th.primary,
              th = th,
              onClick = { onSelectPage(CydTouchPage.HUD) },
              modifier = Modifier.weight(1f).fillMaxHeight(),
            )
          }
        }
      }

      CydTouchPage.BLE_PAIR -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(th.surface)
              .border(1.dp, if (bleConnected) th.secondary else th.primary, RoundedCornerShape(10.dp))
              .padding(10.dp),
          ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("Thiết bị:", fontSize = 9.sp, color = th.textMuted)
              Text("PIN: 243208", fontFamily = JetBrainsMonoFont, fontSize = 9.sp, color = th.textMain)
            }
            Text(
              text = Esp32Protocol.BLE_DEVICE_NAME,
              fontFamily = SpaceGroteskFont,
              fontWeight = FontWeight.Bold,
              fontSize = 18.sp,
              color = th.primary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
              text = when {
                bleConnected -> "TRẠNG THÁI: ĐÃ GHÉP NỐI"
                hud.bleEnabledOnCyd -> "SẴN SÀNG GHÉP NỐI QUA APP"
                else -> "ĐÃ TẮT BLUETOOTH"
              },
              fontFamily = JetBrainsMonoFont,
              fontSize = 8.sp,
              color = if (bleConnected) th.secondary else th.warning,
            )
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
              modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (hud.bleEnabledOnCyd) th.primary else th.surfaceAlt)
                .clickable(onClick = onToggleBlePreview),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = if (hud.bleEnabledOnCyd) "TẮT BLE" else "BẬT BLE",
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                color = if (hud.bleEnabledOnCyd) th.bg else th.textMain,
              )
            }
            Box(
              modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(th.surfaceAlt)
                .border(1.dp, th.danger, RoundedCornerShape(8.dp))
                .clickable { onSelectPage(CydTouchPage.HUD) },
              contentAlignment = Alignment.Center,
            ) {
              Text("XONG", fontWeight = FontWeight.Bold, fontSize = 10.sp, color = th.danger)
            }
          }
          Text(
            text = "Mở tab Kết nối → Quét BLE để ghép nối tự động",
            fontSize = 8.sp,
            color = th.textMuted,
          )
        }
      }

      CydTouchPage.WIFI_SETUP -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
          verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("OFF", "AP Mode", "STA").forEachIndexed { idx, label ->
              val sel = hud.wifiModeOnCyd == idx
              Box(
                modifier = Modifier
                  .weight(1f)
                  .height(28.dp)
                  .clip(RoundedCornerShape(7.dp))
                  .background(if (sel) th.secondary else th.surfaceAlt)
                  .clickable { onSetWifiModePreview(idx) },
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = label,
                  fontSize = 9.sp,
                  fontWeight = FontWeight.Bold,
                  color = if (sel) th.bg else th.textMain,
                )
              }
            }
          }
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(th.surface)
              .border(1.dp, th.border, RoundedCornerShape(10.dp))
              .padding(8.dp),
          ) {
            Text(
              text = if (hud.wifiModeOnCyd == 1) "SSID: CYD-MapHUD  •  Pass: 12345678" else "Chế độ: ${if (wifiConnected) "Đã kết nối" else "Chờ mạng"}",
              fontSize = 9.sp,
              color = th.textMuted,
            )
            Spacer(Modifier.height(2.dp))
            Text(
              text = "IP: ${hud.cydIp}",
              fontFamily = JetBrainsMonoFont,
              fontWeight = FontWeight.Bold,
              fontSize = 13.sp,
              color = th.primary,
            )
          }
          Text(
            text = "Trên bo mạch thật: chạm mạng Wi-Fi để mở bàn phím mini ngay trên TFT 2.8\" hoặc vào http://192.168.4.1",
            fontSize = 8.sp,
            color = th.textMuted,
            lineHeight = 11.sp,
          )
        }
      }

      CydTouchPage.DISPLAY -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(th.surface)
              .border(1.dp, th.border, RoundedCornerShape(8.dp))
              .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Sáng ${hud.brightness}%", fontSize = 10.sp, color = th.textMain, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              MiniKey("−", th) { onAdjustBrightness((hud.brightness - 10).coerceAtLeast(10)) }
              MiniKey("+", th) { onAdjustBrightness((hud.brightness + 10).coerceAtMost(100)) }
              MiniKey(if (hud.autoDimLdr) "LDR ON" else "LDR", th, active = hud.autoDimLdr) { onToggleAutoDim() }
            }
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            HudThemePreset.entries.forEach { preset ->
              val sel = hud.themePreset == preset
              Column(
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(8.dp))
                  .background(preset.surface)
                  .border(if (sel) 1.5.dp else 0.8.dp, if (sel) preset.primary else th.border, RoundedCornerShape(8.dp))
                  .clickable { onSelectTheme(preset) }
                  .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(preset.primary))
                Spacer(Modifier.height(2.dp))
                Text(preset.label, fontSize = 8.sp, color = preset.textMain)
              }
            }
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("0°", "90°", "180°", "270°").forEachIndexed { idx, deg ->
              val sel = hud.rotation == idx
              Box(
                modifier = Modifier
                  .weight(1f)
                  .height(28.dp)
                  .clip(RoundedCornerShape(7.dp))
                  .background(if (sel) th.primary else th.surfaceAlt)
                  .clickable { onRotate(idx) },
                contentAlignment = Alignment.Center,
              ) {
                Text(deg, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (sel) th.bg else th.textMain)
              }
            }
          }
        }
      }
      else -> Unit
    }
  }
}

@Composable
private fun TouchMenuTile(
  title: String,
  subtitle: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  accent: Color,
  th: HudThemePreset,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(10.dp))
      .background(th.surface)
      .border(1.dp, th.border, RoundedCornerShape(10.dp))
      .clickable(onClick = onClick)
      .padding(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .size(28.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(accent.copy(alpha = 0.16f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
    }
    Spacer(Modifier.width(7.dp))
    Column {
      Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = th.textMain, maxLines = 1)
      Text(subtitle, fontSize = 8.sp, color = th.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@Composable
private fun MiniKey(
  label: String,
  th: HudThemePreset,
  active: Boolean = false,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(6.dp))
      .background(if (active) th.secondary else th.surfaceAlt)
      .clickable(onClick = onClick)
      .padding(horizontal = 8.dp, vertical = 4.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (active) th.bg else th.primary)
  }
}
